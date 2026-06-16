from __future__ import annotations

import argparse
import json
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Any


PROJECTED_LABEL_SOURCES = {
    "projected_oracle_aabb",
    "minecraft_game_renderer_projected_aabb",
}

DEFAULT_GROUND_Y = -60.0
DEFAULT_PLAYER_WIDTH = 0.6
DEFAULT_PLAYER_HEIGHT = 1.8
DEFAULT_FOCAL_SCALE = 0.9


@dataclass(frozen=True)
class Vec3:
    x: float
    y: float
    z: float

    def __add__(self, other: Vec3) -> Vec3:
        return Vec3(self.x + other.x, self.y + other.y, self.z + other.z)

    def __sub__(self, other: Vec3) -> Vec3:
        return Vec3(self.x - other.x, self.y - other.y, self.z - other.z)

    def __mul__(self, scalar: float) -> Vec3:
        return Vec3(self.x * scalar, self.y * scalar, self.z * scalar)

    def dot(self, other: Vec3) -> float:
        return self.x * other.x + self.y * other.y + self.z * other.z

    def norm(self) -> float:
        return math.sqrt(self.dot(self))

    def normalized(self) -> Vec3:
        length = self.norm()
        if length <= 0.0:
            raise ValueError("cannot normalize zero-length vector")
        return self * (1.0 / length)

    def to_tuple(self) -> tuple[float, float, float]:
        return (self.x, self.y, self.z)


@dataclass(frozen=True)
class CameraBasis:
    right: Vec3
    up: Vec3
    forward: Vec3


@dataclass(frozen=True)
class Projection:
    focal_x: float
    focal_y: float
    center_x: float
    center_y: float
    source: str

    def scaled(self, scale: float) -> Projection:
        return Projection(
            focal_x=self.focal_x * scale,
            focal_y=self.focal_y * scale,
            center_x=self.center_x,
            center_y=self.center_y,
            source=self.source,
        )


@dataclass(frozen=True)
class ObservedBox:
    center_x: float
    center_y: float
    area: float


@dataclass(frozen=True)
class PredictedBox:
    x_min: float
    y_min: float
    x_max: float
    y_max: float

    @property
    def center_x(self) -> float:
        return (self.x_min + self.x_max) * 0.5

    @property
    def center_y(self) -> float:
        return (self.y_min + self.y_max) * 0.5

    @property
    def area(self) -> float:
        return max(0.0, self.x_max - self.x_min) * max(0.0, self.y_max - self.y_min)


@dataclass(frozen=True)
class Estimate:
    pos: Vec3
    projection: Projection
    focal_scale: float
    predicted_box: PredictedBox
    loss: float


def load_rows(session: Path) -> list[dict[str, Any]]:
    metadata_path = session / "frames.jsonl"
    if not metadata_path.exists():
        raise SystemExit(f"missing metadata file: {metadata_path}")
    rows = [json.loads(line) for line in metadata_path.read_text().splitlines() if line.strip()]
    if not rows:
        raise SystemExit(f"metadata file has no rows: {metadata_path}")
    return rows


def camera_origin(row: dict[str, Any]) -> Vec3:
    camera = row.get("camera")
    if not camera:
        raise ValueError("row has no camera snapshot")
    x, y, z = camera["pos"]
    return Vec3(float(x), float(y), float(z))


def camera_basis(row: dict[str, Any]) -> CameraBasis:
    camera = row.get("camera")
    if not camera:
        raise ValueError("row has no camera snapshot")
    yaw = math.radians(float(camera["yaw_deg"]))
    pitch = math.radians(float(camera["pitch_deg"]))
    forward = Vec3(
        -math.sin(yaw) * math.cos(pitch),
        -math.sin(pitch),
        math.cos(yaw) * math.cos(pitch),
    ).normalized()
    right = Vec3(-math.cos(yaw), 0.0, -math.sin(yaw)).normalized()
    up = cross(right, forward).normalized()
    return CameraBasis(right=right, up=up, forward=forward)


def cross(a: Vec3, b: Vec3) -> Vec3:
    return Vec3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x,
    )


def projection_from_row(row: dict[str, Any], focal_scale: float) -> Projection:
    projection = row.get("projection")
    if projection and projection.get("focal_px") and projection.get("principal_px"):
        focal_x, focal_y = projection["focal_px"]
        center_x, center_y = projection["principal_px"]
        return Projection(
            focal_x=float(focal_x),
            focal_y=float(focal_y),
            center_x=float(center_x),
            center_y=float(center_y),
            source=str(projection.get("source") or "metadata"),
        )

    fov_deg = float(row.get("fov_deg", 70.0))
    focal = row["height"] / (2.0 * math.tan(math.radians(fov_deg) * 0.5))
    return Projection(
        focal_x=focal * focal_scale,
        focal_y=focal * focal_scale,
        center_x=row["width"] * 0.5,
        center_y=row["height"] * 0.5,
        source="fov_deg_fallback",
    )


def observed_box(row: dict[str, Any]) -> ObservedBox:
    label = row.get("label_2d") or {}
    if label.get("source") not in PROJECTED_LABEL_SOURCES or not label.get("visible"):
        raise ValueError(f"row does not contain a visible projected bbox: {label}")

    if "x_center" in label and "y_center" in label:
        center_x = float(label["x_center"])
        center_y = float(label["y_center"])
    else:
        x_min, y_min, x_max, y_max = label["bbox_xyxy"]
        center_x = (float(x_min) + float(x_max)) * 0.5
        center_y = (float(y_min) + float(y_max)) * 0.5

    if "width" in label and "height" in label:
        area = float(label["width"]) * float(label["height"])
    else:
        x_min, y_min, x_max, y_max = label["bbox_xyxy"]
        area = max(0.0, float(x_max) - float(x_min)) * max(0.0, float(y_max) - float(y_min))

    if area <= 1.0:
        raise ValueError(f"bbox area is too small: {area}")
    return ObservedBox(center_x=center_x, center_y=center_y, area=area)


def project_player_bbox(
    row: dict[str, Any],
    pos: Vec3,
    projection: Projection,
    player_width: float,
    player_height: float,
) -> PredictedBox | None:
    origin = camera_origin(row)
    basis = camera_basis(row)
    half_width = player_width * 0.5
    xs = (pos.x - half_width, pos.x + half_width)
    ys = (pos.y, pos.y + player_height)
    zs = (pos.z - half_width, pos.z + half_width)
    screen_points: list[tuple[float, float]] = []

    for x in xs:
        for y in ys:
            for z in zs:
                rel = Vec3(x, y, z) - origin
                camera_x = rel.dot(basis.right)
                camera_y = rel.dot(basis.up)
                depth = rel.dot(basis.forward)
                if depth <= 0.05:
                    return None
                screen_x = projection.center_x + projection.focal_x * camera_x / depth
                screen_y = projection.center_y - projection.focal_y * camera_y / depth
                if not math.isfinite(screen_x) or not math.isfinite(screen_y):
                    return None
                screen_points.append((screen_x, screen_y))

    x_values = [point[0] for point in screen_points]
    y_values = [point[1] for point in screen_points]
    x_min = clamp(min(x_values), 0.0, row["width"] - 1.0)
    y_min = clamp(min(y_values), 0.0, row["height"] - 1.0)
    x_max = clamp(max(x_values), 0.0, row["width"] - 1.0)
    y_max = clamp(max(y_values), 0.0, row["height"] - 1.0)
    if x_max - x_min <= 1.0 or y_max - y_min <= 1.0:
        return None
    return PredictedBox(x_min=x_min, y_min=y_min, x_max=x_max, y_max=y_max)


def initial_positions(
    row: dict[str, Any],
    observed: ObservedBox,
    projection: Projection,
    ground_y: float,
    player_width: float,
    player_height: float,
) -> list[Vec3]:
    origin = camera_origin(row)
    basis = camera_basis(row)
    guesses: list[Vec3] = []

    depth = math.sqrt(projection.focal_x * projection.focal_y * player_width * player_height / observed.area)
    camera_x = (observed.center_x - projection.center_x) * depth / projection.focal_x
    camera_y = (projection.center_y - observed.center_y) * depth / projection.focal_y
    center = origin + basis.right * camera_x + basis.up * camera_y + basis.forward * depth
    guesses.append(Vec3(center.x, ground_y, center.z))

    ray_camera_x = (observed.center_x - projection.center_x) / projection.focal_x
    ray_camera_y = (projection.center_y - observed.center_y) / projection.focal_y
    ray = (basis.right * ray_camera_x + basis.up * ray_camera_y + basis.forward).normalized()
    center_y = ground_y + player_height * 0.5
    if abs(ray.y) > 1e-6:
        distance = (center_y - origin.y) / ray.y
        if distance > 0.0:
            point = origin + ray * distance
            guesses.append(Vec3(point.x, ground_y, point.z))

    return guesses


def solve_position(
    row: dict[str, Any],
    ground_y: float,
    player_width: float,
    player_height: float,
    focal_scale: float,
    fit_focal: bool,
) -> Estimate:
    observed = observed_box(row)
    base_projection = projection_from_row(row, focal_scale)

    guesses = initial_positions(row, observed, base_projection, ground_y, player_width, player_height)
    if not guesses:
        guesses = [Vec3(0.0, ground_y, 5.0)]

    best: Estimate | None = None
    for guess in guesses:
        candidate = refine_position(
            row=row,
            observed=observed,
            initial_pos=guess,
            base_projection=base_projection,
            player_width=player_width,
            player_height=player_height,
            fit_focal=fit_focal,
        )
        if best is None or candidate.loss < best.loss:
            best = candidate

    if best is None:
        raise ValueError("could not solve bbox position")
    return best


def refine_position(
    row: dict[str, Any],
    observed: ObservedBox,
    initial_pos: Vec3,
    base_projection: Projection,
    player_width: float,
    player_height: float,
    fit_focal: bool,
) -> Estimate:
    x = initial_pos.x
    z = initial_pos.z
    focal_scale = 1.0
    best_loss = position_loss(
        row, observed, Vec3(x, initial_pos.y, z), base_projection.scaled(focal_scale),
        player_width, player_height
    )

    step_x = 3.0
    step_z = 3.0
    step_focal = 0.25
    for _ in range(240):
        improved = False
        for axis in ("x", "z", "focal"):
            if axis == "focal" and not fit_focal:
                continue
            step = {"x": step_x, "z": step_z, "focal": step_focal}[axis]
            for sign in (1.0, -1.0):
                next_x = x + sign * step if axis == "x" else x
                next_z = z + sign * step if axis == "z" else z
                next_focal_scale = focal_scale
                if axis == "focal":
                    next_focal_scale = clamp(focal_scale + sign * step, 0.5, 1.5)
                loss = position_loss(
                    row,
                    observed,
                    Vec3(next_x, initial_pos.y, next_z),
                    base_projection.scaled(next_focal_scale),
                    player_width,
                    player_height,
                )
                if loss < best_loss:
                    x = next_x
                    z = next_z
                    focal_scale = next_focal_scale
                    best_loss = loss
                    improved = True
        if not improved:
            step_x *= 0.5
            step_z *= 0.5
            step_focal *= 0.5
            if max(step_x, step_z) < 1e-4 and step_focal < 1e-5:
                break

    pos = Vec3(x, initial_pos.y, z)
    projection = base_projection.scaled(focal_scale)
    predicted = project_player_bbox(row, pos, projection, player_width, player_height)
    if predicted is None:
        raise ValueError("best position no longer projects to a valid bbox")
    return Estimate(
        pos=pos,
        projection=projection,
        focal_scale=focal_scale,
        predicted_box=predicted,
        loss=best_loss,
    )


def position_loss(
    row: dict[str, Any],
    observed: ObservedBox,
    pos: Vec3,
    projection: Projection,
    player_width: float,
    player_height: float,
) -> float:
    predicted = project_player_bbox(row, pos, projection, player_width, player_height)
    if predicted is None or predicted.area <= 0.0:
        return 1e99
    center_loss = ((predicted.center_x - observed.center_x) / 2.0) ** 2
    center_loss += ((predicted.center_y - observed.center_y) / 2.0) ** 2
    area_loss = (math.log(predicted.area / observed.area) / 0.02) ** 2
    return center_loss + area_loss


def clamp(value: float, lower: float, upper: float) -> float:
    return max(lower, min(upper, value))


def target_pos(row: dict[str, Any]) -> Vec3 | None:
    target = row.get("oracle_target")
    if not target or "pos" not in target:
        return None
    x, y, z = target["pos"]
    return Vec3(float(x), float(y), float(z))


def format_vec(vec: Vec3) -> str:
    return f"({vec.x:.4f}, {vec.y:.4f}, {vec.z:.4f})"


def validate_session(args: argparse.Namespace, session: Path) -> tuple[int, float]:
    rows = load_rows(session)
    checked = 0
    max_error = 0.0

    for row in rows:
        try:
            estimate = solve_position(
                row=row,
                ground_y=args.ground_y,
                player_width=args.player_width,
                player_height=args.player_height,
                focal_scale=args.focal_scale,
                fit_focal=args.fit_focal,
            )
        except ValueError as exc:
            if args.skip_invalid:
                continue
            raise SystemExit(f"{session}: {row.get('frame_id', '<unknown>')}: {exc}") from exc

        truth = target_pos(row)
        result: dict[str, Any] = {
            "session": str(session),
            "frame_id": row.get("frame_id"),
            "estimated_pos": estimate.pos.to_tuple(),
            "projection_source": estimate.projection.source,
            "focal_px": (estimate.projection.focal_x, estimate.projection.focal_y),
            "focal_scale": estimate.focal_scale,
            "loss": estimate.loss,
            "predicted_center_area": (
                estimate.predicted_box.center_x,
                estimate.predicted_box.center_y,
                estimate.predicted_box.area,
            ),
        }

        error = 0.0
        if truth is not None:
            dx = estimate.pos.x - truth.x
            dy = estimate.pos.y - truth.y
            dz = estimate.pos.z - truth.z
            error = math.sqrt(dx * dx + dy * dy + dz * dz)
            horizontal_error = math.sqrt(dx * dx + dz * dz)
            max_error = max(max_error, error)
            result["truth_pos"] = truth.to_tuple()
            result["error_3d"] = error
            result["error_xz"] = horizontal_error

        checked += 1
        if args.json:
            print(json.dumps(result, sort_keys=True))
        else:
            line = (
                f"{session.name} {row.get('frame_id')}: "
                f"estimated={format_vec(estimate.pos)}"
            )
            if truth is not None:
                line += f" truth={format_vec(truth)} err3d={error:.4f}"
            line += (
                f" focal=({estimate.projection.focal_x:.3f},{estimate.projection.focal_y:.3f})"
                f" scale={estimate.focal_scale:.4f}"
                f" source={estimate.projection.source}"
            )
            print(line)

    if checked == 0:
        raise SystemExit(f"{session}: no valid rows checked")
    return checked, max_error


def main() -> int:
    parser = argparse.ArgumentParser(
        description=(
            "Estimate Minecraft world player position from a generated bbox center and area, "
            "then compare it with oracle_target stats when available."
        )
    )
    parser.add_argument("sessions", type=Path, nargs="+", help="Path(s) to data/sessions/<session_id>")
    parser.add_argument("--ground-y", type=float, default=DEFAULT_GROUND_Y)
    parser.add_argument("--player-width", type=float, default=DEFAULT_PLAYER_WIDTH)
    parser.add_argument("--player-height", type=float, default=DEFAULT_PLAYER_HEIGHT)
    parser.add_argument(
        "--focal-scale",
        type=float,
        default=DEFAULT_FOCAL_SCALE,
        help="Scale applied only when old metadata has no projection.focal_px.",
    )
    parser.add_argument(
        "--fit-focal",
        action="store_true",
        help="Fit a per-frame focal scale from bbox center/area. Useful for old captures without projection metadata.",
    )
    parser.add_argument("--max-error", type=float, default=0.5)
    parser.add_argument("--skip-invalid", action="store_true")
    parser.add_argument("--json", action="store_true", help="Emit JSON lines instead of text rows.")
    args = parser.parse_args()

    total = 0
    max_error = 0.0
    for session in args.sessions:
        checked, session_max_error = validate_session(args, session)
        total += checked
        max_error = max(max_error, session_max_error)

    if not args.json:
        print(f"validated {total} frame(s); max oracle position error: {max_error:.4f} blocks")
    if max_error > args.max_error:
        raise SystemExit(
            f"position error {max_error:.4f} exceeds --max-error {args.max_error:.4f}"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
