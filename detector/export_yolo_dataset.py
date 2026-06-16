from __future__ import annotations

import argparse
import json
import random
import shutil
from dataclasses import dataclass
from pathlib import Path
from typing import Any


PROJECTED_LABEL_SOURCES = {
    "projected_oracle_aabb",
    "minecraft_game_renderer_projected_aabb",
}


@dataclass(frozen=True)
class ExportSample:
    session: Path
    row: dict[str, Any]
    image_path: Path
    output_stem: str
    yolo_label: str


def expand_sessions(paths: list[Path]) -> list[Path]:
    sessions: list[Path] = []
    for path in paths:
        if (path / "frames.jsonl").exists():
            sessions.append(path)
            continue
        child_sessions = sorted(child for child in path.iterdir() if (child / "frames.jsonl").exists())
        if child_sessions:
            sessions.extend(child_sessions)
            continue
        raise SystemExit(f"not a session or session root: {path}")
    return sorted(set(sessions))


def load_rows(session: Path) -> list[dict[str, Any]]:
    metadata_path = session / "frames.jsonl"
    rows: list[dict[str, Any]] = []
    for line_no, line in enumerate(metadata_path.read_text().splitlines(), start=1):
        if not line.strip():
            continue
        try:
            rows.append(json.loads(line))
        except json.JSONDecodeError as exc:
            raise SystemExit(f"{metadata_path}:{line_no}: invalid JSON: {exc}") from exc
    return rows


def yolo_label_from_row(row: dict[str, Any], min_box_px: float) -> str | None:
    label = row.get("label_2d") or {}
    if label.get("source") not in PROJECTED_LABEL_SOURCES or not label.get("visible"):
        return None

    bbox = label.get("bbox_xyxy")
    if not isinstance(bbox, list) or len(bbox) != 4:
        return None

    image_width = float(row["width"])
    image_height = float(row["height"])
    x1, y1, x2, y2 = (float(value) for value in bbox)
    x1 = clamp(x1, 0.0, image_width - 1.0)
    y1 = clamp(y1, 0.0, image_height - 1.0)
    x2 = clamp(x2, 0.0, image_width - 1.0)
    y2 = clamp(y2, 0.0, image_height - 1.0)

    box_width = x2 - x1
    box_height = y2 - y1
    if box_width < min_box_px or box_height < min_box_px:
        return None

    x_center = ((x1 + x2) * 0.5) / image_width
    y_center = ((y1 + y2) * 0.5) / image_height
    norm_width = box_width / image_width
    norm_height = box_height / image_height
    class_id = int(label.get("class_id", 0))
    return (
        f"{class_id} {x_center:.6f} {y_center:.6f} "
        f"{norm_width:.6f} {norm_height:.6f}"
    )


def collect_samples(sessions: list[Path], min_box_px: float) -> list[ExportSample]:
    samples: list[ExportSample] = []
    for session in sessions:
        for row in load_rows(session):
            image_rel = row.get("image_path")
            if not image_rel:
                continue
            image_path = session / image_rel
            if not image_path.exists():
                raise SystemExit(f"missing image referenced by metadata: {image_path}")
            yolo_label = yolo_label_from_row(row, min_box_px)
            if yolo_label is None:
                continue
            frame_id = str(row.get("frame_id") or image_path.stem)
            samples.append(ExportSample(
                session=session,
                row=row,
                image_path=image_path,
                output_stem=f"{session.name}__{frame_id}",
                yolo_label=yolo_label,
            ))
    return samples


def split_sessions(
    sessions: list[Path],
    val_ratio: float,
    test_ratio: float,
    seed: int,
) -> dict[Path, str]:
    shuffled = list(sessions)
    random.Random(seed).shuffle(shuffled)
    if len(shuffled) == 1:
        return {shuffled[0]: "train"}

    test_count = rounded_split_count(len(shuffled), test_ratio)
    val_count = rounded_split_count(len(shuffled) - test_count, val_ratio)
    if val_ratio > 0.0 and val_count == 0 and len(shuffled) - test_count > 1:
        val_count = 1

    while len(shuffled) - test_count - val_count < 1:
        if test_count > 0:
            test_count -= 1
        elif val_count > 0:
            val_count -= 1
        else:
            break

    split_for_session: dict[Path, str] = {}
    for session in shuffled[:test_count]:
        split_for_session[session] = "test"
    for session in shuffled[test_count:test_count + val_count]:
        split_for_session[session] = "val"
    for session in shuffled[test_count + val_count:]:
        split_for_session[session] = "train"
    return split_for_session


def rounded_split_count(total: int, ratio: float) -> int:
    if ratio <= 0.0:
        return 0
    return min(total, max(0, round(total * ratio)))


def prepare_output(output: Path, clean: bool) -> None:
    if clean:
        for name in ("images", "labels"):
            path = output / name
            if path.exists():
                shutil.rmtree(path)
        for name in ("dataset.yaml", "manifest.jsonl"):
            path = output / name
            if path.exists():
                path.unlink()

    for split in ("train", "val", "test"):
        (output / "images" / split).mkdir(parents=True, exist_ok=True)
        (output / "labels" / split).mkdir(parents=True, exist_ok=True)


def copy_image(source: Path, destination: Path, mode: str) -> None:
    if destination.exists():
        destination.unlink()
    if mode == "copy":
        shutil.copy2(source, destination)
    elif mode == "hardlink":
        try:
            destination.hardlink_to(source)
        except OSError:
            shutil.copy2(source, destination)
    elif mode == "symlink":
        destination.symlink_to(source.resolve())
    else:
        raise ValueError(f"unknown copy mode: {mode}")


def write_dataset_yaml(output: Path, class_name: str, include_test: bool) -> None:
    lines = [
        f"path: {json.dumps(str(output.resolve()))}",
        "train: images/train",
        "val: images/val",
    ]
    if include_test:
        lines.append("test: images/test")
    lines.extend([
        "names:",
        f"  0: {json.dumps(class_name)}",
        "",
    ])
    (output / "dataset.yaml").write_text("\n".join(lines))


def export_samples(
    samples: list[ExportSample],
    split_for_session: dict[Path, str],
    output: Path,
    copy_mode: str,
) -> dict[str, int]:
    counts = {"train": 0, "val": 0, "test": 0}
    manifest_path = output / "manifest.jsonl"
    with manifest_path.open("w", encoding="utf-8") as manifest:
        for sample in samples:
            split = split_for_session[sample.session]
            image_ext = sample.image_path.suffix.lower() or ".png"
            output_image = output / "images" / split / f"{sample.output_stem}{image_ext}"
            output_label = output / "labels" / split / f"{sample.output_stem}.txt"
            copy_image(sample.image_path, output_image, copy_mode)
            output_label.write_text(sample.yolo_label + "\n", encoding="utf-8")
            counts[split] += 1
            manifest.write(json.dumps({
                "split": split,
                "session": sample.session.name,
                "frame_id": sample.row.get("frame_id"),
                "source_image": str(sample.image_path),
                "image": str(output_image.relative_to(output)),
                "label": str(output_label.relative_to(output)),
                "capture_reason": sample.row.get("capture_reason"),
            }, sort_keys=True) + "\n")
    return counts


def clamp(value: float, min_value: float, max_value: float) -> float:
    return max(min_value, min(max_value, value))


def ratio(value: str) -> float:
    parsed = float(value)
    if not 0.0 <= parsed < 1.0:
        raise argparse.ArgumentTypeError("ratio must be in [0, 1)")
    return parsed


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Export AutoAim capture sessions to an Ultralytics YOLO dataset."
    )
    parser.add_argument(
        "sessions",
        type=Path,
        nargs="+",
        help="Session directories, or a parent directory containing session directories.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("data/yolo/autoaim_player"),
        help="Output dataset directory.",
    )
    parser.add_argument("--class-name", default="player_body", help="Class 0 name for dataset.yaml.")
    parser.add_argument("--val-ratio", type=ratio, default=0.2, help="Validation session ratio.")
    parser.add_argument("--test-ratio", type=ratio, default=0.0, help="Test session ratio.")
    parser.add_argument("--seed", type=int, default=1337, help="Session split RNG seed.")
    parser.add_argument("--min-box-px", type=float, default=2.0, help="Skip boxes smaller than this.")
    parser.add_argument(
        "--copy-mode",
        choices=("copy", "hardlink", "symlink"),
        default="copy",
        help="How to materialize images in the YOLO dataset.",
    )
    parser.add_argument("--clean", action="store_true", help="Remove previous images/labels in output first.")
    args = parser.parse_args()

    sessions = expand_sessions(args.sessions)
    samples = collect_samples(sessions, args.min_box_px)
    if not samples:
        raise SystemExit("no visible projected labels found")

    sessions_with_labels = sorted({sample.session for sample in samples})
    split_for_session = split_sessions(sessions_with_labels, args.val_ratio, args.test_ratio, args.seed)
    prepare_output(args.output, args.clean)
    counts = export_samples(samples, split_for_session, args.output, args.copy_mode)
    write_dataset_yaml(args.output, args.class_name, counts["test"] > 0)

    split_sessions_summary = {
        split: sum(1 for session_split in split_for_session.values() if session_split == split)
        for split in ("train", "val", "test")
    }
    print(json.dumps({
        "output": str(args.output),
        "sessions": len(sessions),
        "sessions_with_labels": len(sessions_with_labels),
        "session_splits": split_sessions_summary,
        "images": counts,
        "dataset_yaml": str(args.output / "dataset.yaml"),
    }, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
