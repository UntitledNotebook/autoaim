from __future__ import annotations

import argparse
import json
from pathlib import Path

from PIL import Image


PROJECTED_LABEL_SOURCES = {
    "projected_oracle_aabb",
    "minecraft_game_renderer_projected_aabb",
}


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate an AutoAim capture session.")
    parser.add_argument("session", type=Path, help="Path to data/sessions/<session_id>")
    args = parser.parse_args()

    metadata_path = args.session / "frames.jsonl"
    if not metadata_path.exists():
        raise SystemExit(f"missing metadata file: {metadata_path}")

    rows = [json.loads(line) for line in metadata_path.read_text().splitlines() if line.strip()]
    if not rows:
        raise SystemExit(f"metadata file has no rows: {metadata_path}")

    for row in rows:
        image_path = args.session / row["image_path"]
        if not image_path.exists():
            raise SystemExit(f"missing image referenced by metadata: {image_path}")
        with Image.open(image_path) as image:
            width, height = image.size
        if width != row["width"] or height != row["height"]:
            raise SystemExit(
                f"dimension mismatch for {image_path}: image={width}x{height}, "
                f"json={row['width']}x{row['height']}"
            )
        label = row["label_2d"]
        if label["source"] in PROJECTED_LABEL_SOURCES:
            if row.get("oracle_target") is None:
                raise SystemExit("projected label requires oracle_target")
            if not label["visible"]:
                raise SystemExit("projected label is marked invisible")
            if label["width"] <= 1 or label["height"] <= 1:
                raise SystemExit(f"projected label is too small: {label}")
        elif label["source"] != "none":
            raise SystemExit(f"unexpected label source: {label['source']}")

        if row.get("capture_reason") == "sparkyrage_inworld":
            target = row.get("oracle_target") or {}
            if target.get("name") != "sparkyrage":
                raise SystemExit(f"expected sparkyrage target, got: {target.get('name')}")

    print(f"validated {len(rows)} frame(s) in {args.session}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
