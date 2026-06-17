from __future__ import annotations

import argparse
import json
import socket
import struct
import time
from typing import Any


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


def handle_client(conn: socket.socket, args: argparse.Namespace) -> None:
    with conn:
        while True:
            header = read_exact(conn, 8)
            header_len, rgb_len = struct.unpack(">II", header)
            payload = read_exact(conn, header_len)
            read_exact(conn, rgb_len)
            frame = json.loads(payload.decode("utf-8"))
            if args.delay_ms > 0:
                time.sleep(args.delay_ms / 1000.0)

            width = int(frame["width"])
            height = int(frame["height"])
            box_width = width * args.box_width_ratio
            box_height = height * args.box_height_ratio
            center_x = width * args.box_center_x_ratio
            center_y = height * args.box_center_y_ratio
            response: dict[str, Any] = {
                "frame_id": frame["frame_id"],
                "client_tick": frame["client_tick"],
                "world_tick": frame["world_tick"],
                "capture_nano_time": frame["capture_nano_time"],
                "inference_ms": float(args.delay_ms),
                "boxes": [
                    {
                        "xyxy": [
                            center_x - box_width * 0.5,
                            center_y - box_height * 0.5,
                            center_x + box_width * 0.5,
                            center_y + box_height * 0.5,
                        ],
                        "confidence": 0.99,
                        "class_name": "player_body",
                    }
                ],
            }
            data = json.dumps(response, separators=(",", ":")).encode("utf-8")
            conn.sendall(struct.pack(">I", len(data)) + data)


def main() -> int:
    parser = argparse.ArgumentParser(description="Fake AutoAim socket detector for CV aim smoke tests.")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=47651)
    parser.add_argument("--delay-ms", type=int, default=120)
    parser.add_argument("--box-center-x-ratio", type=float, default=0.5)
    parser.add_argument("--box-center-y-ratio", type=float, default=0.55)
    parser.add_argument("--box-width-ratio", type=float, default=0.08)
    parser.add_argument("--box-height-ratio", type=float, default=0.24)
    args = parser.parse_args()

    with socket.create_server((args.host, args.port)) as server:
        print(f"fake AutoAim detector listening on {args.host}:{args.port}", flush=True)
        while True:
            conn, address = server.accept()
            print(f"client connected: {address}", flush=True)
            try:
                handle_client(conn, args)
            except ConnectionError as exc:
                print(exc, flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
