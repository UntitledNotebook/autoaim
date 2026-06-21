from __future__ import annotations

import argparse
import json
import socket
import struct
import time
from pathlib import Path
from typing import Any

from PIL import Image


def read_exact(conn: socket.socket, size: int) -> bytes:
    chunks: list[bytes] = []
    remaining = size
    while remaining > 0:
        chunk = conn.recv(remaining)
        if not chunk:
            raise ConnectionError("client disconnected")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def require_cuda_device(device: str) -> None:
    normalized = device.strip().lower()
    if normalized == "cpu":
        raise SystemExit("live CV detector must use a CUDA device; refusing --device cpu")

    try:
        import torch
    except ImportError as exc:
        raise SystemExit("PyTorch is required for YOLO CUDA inference") from exc

    if not torch.cuda.is_available():
        raise SystemExit("CUDA is not available; live CV detector will not fall back to CPU")

    index = cuda_device_index(normalized)
    if index is not None and index >= torch.cuda.device_count():
        raise SystemExit(
            f"requested CUDA device {index}, but only {torch.cuda.device_count()} device(s) are visible"
        )


def cuda_device_index(device: str) -> int | None:
    if device.isdigit():
        return int(device)
    if device.startswith("cuda:") and device[5:].isdigit():
        return int(device[5:])
    return None


def rgb_image(rgb_bytes: bytes, width: int, height: int) -> Image.Image:
    expected = width * height * 3
    if len(rgb_bytes) != expected:
        raise ValueError(f"rgb payload has {len(rgb_bytes)} bytes; expected {expected}")
    return Image.frombytes("RGB", (width, height), rgb_bytes)


def clamp(value: float, lower: float, upper: float) -> float:
    return max(lower, min(upper, value))


def class_name(names: Any, class_id: int) -> str:
    if isinstance(names, dict):
        return str(names.get(class_id, "player_body"))
    if isinstance(names, list) and 0 <= class_id < len(names):
        return str(names[class_id])
    return "player_body"


def result_boxes(result: Any, width: int, height: int, names: Any) -> list[dict[str, Any]]:
    boxes = getattr(result, "boxes", None)
    if boxes is None or len(boxes) == 0:
        return []

    xyxy = boxes.xyxy.detach().cpu().tolist()
    confidences = boxes.conf.detach().cpu().tolist()
    classes = boxes.cls.detach().cpu().tolist() if boxes.cls is not None else [0.0] * len(xyxy)
    parsed: list[dict[str, Any]] = []
    for coords, confidence, class_value in zip(xyxy, confidences, classes, strict=True):
        x_min, y_min, x_max, y_max = (float(value) for value in coords)
        x_min = clamp(x_min, 0.0, width - 1.0)
        y_min = clamp(y_min, 0.0, height - 1.0)
        x_max = clamp(x_max, 0.0, width - 1.0)
        y_max = clamp(y_max, 0.0, height - 1.0)
        class_id = int(class_value)
        parsed.append({
            "xyxy": [x_min, y_min, x_max, y_max],
            "confidence": float(confidence),
            "class_id": class_id,
            "class_name": class_name(names, class_id),
        })
    return parsed


def response_for_frame(frame: dict[str, Any], rgb_bytes: bytes, detector: Any, args: argparse.Namespace) -> bytes:
    width = int(frame["width"])
    height = int(frame["height"])
    image = rgb_image(rgb_bytes, width, height)
    started = time.perf_counter()
    results = detector.predict(
        source=image,
        conf=args.conf,
        imgsz=args.imgsz,
        device=args.device,
        verbose=False,
        save=False,
    )
    inference_ms = (time.perf_counter() - started) * 1000.0
    first_result = results[0] if results else None
    names = getattr(detector, "names", {}) or {}
    boxes = [] if first_result is None else result_boxes(first_result, width, height, names)

    response = {
        "frame_id": frame["frame_id"],
        "client_tick": frame["client_tick"],
        "world_tick": frame["world_tick"],
        "capture_nano_time": frame["capture_nano_time"],
        "inference_ms": inference_ms,
        "boxes": boxes,
    }
    data = json.dumps(response, separators=(",", ":")).encode("utf-8")
    return struct.pack(">I", len(data)) + data


def handle_client(conn: socket.socket, detector: Any, args: argparse.Namespace) -> None:
    with conn:
        while True:
            header = read_exact(conn, 8)
            header_len, rgb_len = struct.unpack(">II", header)
            if header_len <= 0 or header_len > 16 * 1024 * 1024:
                raise ValueError(f"invalid frame header length: {header_len}")
            if rgb_len <= 0 or rgb_len > 128 * 1024 * 1024:
                raise ValueError(f"invalid RGB payload length: {rgb_len}")
            payload = read_exact(conn, header_len)
            rgb_bytes = read_exact(conn, rgb_len)
            frame = json.loads(payload.decode("utf-8"))
            conn.sendall(response_for_frame(frame, rgb_bytes, detector, args))


def main() -> int:
    parser = argparse.ArgumentParser(description="YOLO-backed AutoAim socket detector.")
    parser.add_argument("--model", type=Path, default=Path("runs/detect/runs/detect/autoaim_yolo26n/weights/best.pt"))
    parser.add_argument("--device", default="0", help="CUDA device for Ultralytics, for example 0 or cuda:0.")
    parser.add_argument("--conf", type=float, default=0.50)
    parser.add_argument("--imgsz", type=int, default=640)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=47651)
    args = parser.parse_args()

    if not args.model.exists():
        raise SystemExit(f"missing model checkpoint: {args.model}")
    require_cuda_device(args.device)

    from ultralytics import YOLO

    detector = YOLO(str(args.model))
    with socket.create_server((args.host, args.port)) as server:
        print(
            f"YOLO AutoAim detector listening on {args.host}:{args.port} "
            f"model={args.model} device={args.device} conf={args.conf}",
            flush=True,
        )
        while True:
            conn, address = server.accept()
            print(f"client connected: {address}", flush=True)
            try:
                handle_client(conn, detector, args)
            except (ConnectionError, ValueError) as exc:
                print(exc, flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
