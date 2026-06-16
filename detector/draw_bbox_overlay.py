from __future__ import annotations

import argparse
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


PROJECTED_LABEL_SOURCES = {
    "projected_oracle_aabb",
    "minecraft_game_renderer_projected_aabb",
}


def load_rows(session: Path) -> list[dict]:
    metadata_path = session / "frames.jsonl"
    if not metadata_path.exists():
        raise SystemExit(f"missing metadata file: {metadata_path}")
    rows = [json.loads(line) for line in metadata_path.read_text().splitlines() if line.strip()]
    if not rows:
        raise SystemExit(f"metadata file has no rows: {metadata_path}")
    return rows


def draw_overlay(session: Path, row: dict, output: Path | None) -> Path:
    image_path = session / row["image_path"]
    if not image_path.exists():
        raise SystemExit(f"missing image referenced by metadata: {image_path}")

    label = row.get("label_2d") or {}
    if label.get("source") not in PROJECTED_LABEL_SOURCES or not label.get("visible"):
        raise SystemExit(f"row does not contain a visible projected bbox: {label}")

    bbox = label.get("bbox_xyxy")
    if not bbox or len(bbox) != 4:
        raise SystemExit(f"missing bbox_xyxy in label: {label}")

    with Image.open(image_path) as image:
        overlay = image.convert("RGB")

    width, height = overlay.size
    x1, y1, x2, y2 = bbox
    x1 = max(0, min(width - 1, int(round(x1))))
    y1 = max(0, min(height - 1, int(round(y1))))
    x2 = max(0, min(width - 1, int(round(x2))))
    y2 = max(0, min(height - 1, int(round(y2))))

    draw = ImageDraw.Draw(overlay)
    for inset in range(4):
        draw.rectangle((x1 - inset, y1 - inset, x2 + inset, y2 + inset), outline=(255, 36, 36))
    for inset in range(1, 3):
        draw.rectangle((x1 + inset, y1 + inset, x2 - inset, y2 - inset), outline=(255, 235, 59))

    target = row.get("oracle_target") or {}
    label_text = target.get("name") or row.get("target_name") or "target"
    label_text = f"{label_text} {label.get('confidence', 1.0):.2f}"
    font = ImageFont.load_default()
    text_bbox = draw.textbbox((0, 0), label_text, font=font)
    text_width = text_bbox[2] - text_bbox[0]
    text_height = text_bbox[3] - text_bbox[1]
    text_x = max(0, min(x1, width - text_width - 8))
    text_y = max(0, y1 - text_height - 8)
    draw.rectangle((text_x, text_y, text_x + text_width + 7, text_y + text_height + 5), fill=(255, 36, 36))
    draw.text((text_x + 3, text_y + 2), label_text, fill=(255, 255, 255), font=font)

    if output is None:
        output_dir = session / "overlays"
        output_dir.mkdir(parents=True, exist_ok=True)
        output = output_dir / f"{image_path.stem}_bbox.png"
    else:
        output.parent.mkdir(parents=True, exist_ok=True)

    overlay.save(output)
    return output


def main() -> int:
    parser = argparse.ArgumentParser(description="Draw the projected AutoAim bbox over a session frame.")
    parser.add_argument("session", type=Path, help="Path to data/sessions/<session_id>")
    parser.add_argument("--index", type=int, default=-1, help="JSONL row index to render, default: last row")
    parser.add_argument("--output", type=Path, help="Output PNG path, default: <session>/overlays/<frame>_bbox.png")
    args = parser.parse_args()

    rows = load_rows(args.session)
    try:
        row = rows[args.index]
    except IndexError as exc:
        raise SystemExit(f"row index out of range: {args.index}") from exc

    output = draw_overlay(args.session, row, args.output)
    print(output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
