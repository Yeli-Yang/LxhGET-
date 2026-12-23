"""Subject-box driven crop calculation shared across Python and Android."""

from __future__ import annotations

from dataclasses import dataclass
import math

CLIP_EPSILON_PX = 1.0


@dataclass(frozen=True)
class SubjectBox:
    x: float
    y: float
    w: float
    h: float

    def __post_init__(self) -> None:
        for name, val in (("x", self.x), ("y", self.y), ("w", self.w), ("h", self.h)):
            if not math.isfinite(val):
                raise ValueError(f"subject_box.{name} must be finite, got {val}")
        if not (0.0 <= self.x <= 1.0) or not (0.0 <= self.y <= 1.0):
            raise ValueError(f"subject_box origin out of [0, 1]: ({self.x}, {self.y})")
        if not (0.0 < self.w <= 1.0) or not (0.0 < self.h <= 1.0):
            raise ValueError(f"subject_box size out of (0, 1]: ({self.w}, {self.h})")
        if self.x + self.w > 1.0 + 1e-6 or self.y + self.h > 1.0 + 1e-6:
            raise ValueError(
                f"subject_box exceeds [0, 1] bounds: x+w={self.x + self.w}, y+h={self.y + self.h}"
            )

    def to_dict(self) -> dict[str, float]:
        return {
            "x": round(self.x, 6),
            "y": round(self.y, 6),
            "w": round(self.w, 6),
            "h": round(self.h, 6),
        }


@dataclass(frozen=True)
class CropResult:
    x: int
    y: int
    w: int
    h: int
    clipped: bool

    def to_dict(self) -> dict[str, int | bool]:
        return {
            "x": self.x,
            "y": self.y,
            "w": self.w,
            "h": self.h,
            "clipped": self.clipped,
        }


def _round_half_up(value: float) -> int:
    return int(math.floor(value + 0.5))


def _clamp_float(value: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, value))


def _clamp_int(value: int, lo: int, hi: int) -> int:
    return max(lo, min(hi, value))


def parse_subject_box(raw: str) -> SubjectBox:
    parts = [p.strip() for p in raw.split(",")]
    if len(parts) != 4:
        raise ValueError(f"Expected 4 comma-separated floats 'x,y,w,h', got: {raw!r}")
    try:
        x, y, w, h = (float(p) for p in parts)
    except ValueError as exc:
        raise ValueError(f"Invalid float in subject box: {raw!r}") from exc
    return SubjectBox(x=x, y=y, w=w, h=h)


def compute_crop(
    src_w: int,
    src_h: int,
    dst_w: int,
    dst_h: int,
    box: SubjectBox,
) -> CropResult:
    """Compute exact integer crop rectangle centered on subject_box inside (src_w, src_h).

    Matches Android's CropCalculator.computeCrop pixel-for-pixel using half-up rounding
    and never normalizes dst_w/dst_h orientation so tablets and foldables crop accurately.
    """
    if src_w <= 0 or src_h <= 0:
        raise ValueError(f"Invalid source dimensions: {src_w}x{src_h}")
    if dst_w <= 0 or dst_h <= 0:
        raise ValueError(f"Invalid target dimensions: {dst_w}x{dst_h}")

    target_ratio = float(dst_w) / float(dst_h)
    src_ratio = float(src_w) / float(src_h)

    if src_ratio > target_ratio:
        ch = float(src_h)
        cw = float(src_h) * target_ratio
    else:
        cw = float(src_w)
        ch = float(src_w) / target_ratio

    cx = (box.x + box.w / 2.0) * float(src_w)
    cy = (box.y + box.h / 2.0) * float(src_h)

    left_f = _clamp_float(cx - cw / 2.0, 0.0, max(0.0, float(src_w) - cw))
    top_f = _clamp_float(cy - ch / 2.0, 0.0, max(0.0, float(src_h) - ch))

    x = _clamp_int(_round_half_up(left_f), 0, src_w - 1)
    y = _clamp_int(_round_half_up(top_f), 0, src_h - 1)
    w = _clamp_int(_round_half_up(cw), 1, src_w - x)
    h = _clamp_int(_round_half_up(ch), 1, src_h - y)

    sb_left = box.x * float(src_w)
    sb_top = box.y * float(src_h)
    sb_right = (box.x + box.w) * float(src_w)
    sb_bottom = (box.y + box.h) * float(src_h)

    clipped = (
        sb_left < x - CLIP_EPSILON_PX
        or sb_top < y - CLIP_EPSILON_PX
        or sb_right > x + w + CLIP_EPSILON_PX
        or sb_bottom > y + h + CLIP_EPSILON_PX
    )

    return CropResult(x=x, y=y, w=w, h=h, clipped=clipped)
