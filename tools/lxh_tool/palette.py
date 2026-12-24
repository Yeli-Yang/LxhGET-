"""Build-time artwork theme palette extraction (matches Web theme.ts HSL bucket algorithm)."""

from __future__ import annotations

import math
from typing import Any
from PIL import Image

DEFAULT_PALETTE: dict[str, int] = {
    "ambient_hue": 158,
    "accent_hue": 156,
    "accent_sat": 58,
}


def _js_round(value: float) -> int:
    """Half-up rounding matching JS Math.round for non-negative values."""
    return int(math.floor(value + 0.5))


def _rgb_to_hsl(r: int, g: int, b: int) -> tuple[float, float, float]:
    rf = r / 255.0
    gf = g / 255.0
    bf = b / 255.0
    mx = max(rf, gf, bf)
    mn = min(rf, gf, bf)
    l = (mx + mn) / 2.0
    if mx == mn:
        return 0.0, 0.0, l
    d = mx - mn
    s = d / (2.0 - mx - mn) if l > 0.5 else d / (mx + mn)
    if mx == rf:
        h = ((gf - bf) / d + (6.0 if gf < bf else 0.0)) * 60.0
    elif mx == gf:
        h = ((bf - rf) / d + 2.0) * 60.0
    else:
        h = ((rf - gf) / d + 4.0) * 60.0
    return h, s, l


def extract_palette_from_image(im: Image.Image) -> dict[str, int]:
    """Sample a 48x48 thumbnail and extract dominant ambient hue & expressive accent."""
    sample = im.convert("RGBA").resize((48, 48), Image.Resampling.BILINEAR)
    raw = sample.tobytes()

    buckets = 24
    bucket_deg = 360.0 / buckets
    accent_weights = [0.0] * buckets
    ambient_weights = [0.0] * buckets
    sat_sums = [0.0] * buckets

    for i in range(0, len(raw), 4):
        a = raw[i + 3]
        if a < 128:
            continue
        h, s, l = _rgb_to_hsl(raw[i], raw[i + 1], raw[i + 2])
        if l < 0.08 or l > 0.94:
            continue

        bucket = int((((h % 360.0) + 360.0) % 360.0) // bucket_deg) % buckets
        mid_light_weight = 1.0 - abs(l - 0.52) * 1.4
        if mid_light_weight <= 0.0:
            continue

        if s > 0.1:
            ambient_weights[bucket] += (0.25 + s) * mid_light_weight
        if s > 0.22:
            w = (s ** 1.35) * mid_light_weight
            accent_weights[bucket] += w
            sat_sums[bucket] += s * w

    best_accent = -1
    best_accent_w = 0.0
    best_ambient = -1
    best_ambient_w = 0.0

    for b in range(buckets):
        if accent_weights[b] > best_accent_w:
            best_accent_w = accent_weights[b]
            best_accent = b
        if ambient_weights[b] > best_ambient_w:
            best_ambient_w = ambient_weights[b]
            best_ambient = b

    if best_accent == -1 and best_ambient == -1:
        return dict(DEFAULT_PALETTE)

    chosen_accent = best_accent if best_accent != -1 else best_ambient
    chosen_ambient = best_ambient if best_ambient != -1 else chosen_accent
    accent_hue = _js_round((chosen_accent + 0.5) * bucket_deg) % 360
    ambient_hue = _js_round((chosen_ambient + 0.5) * bucket_deg) % 360
    avg_sat = (
        _js_round((sat_sums[best_accent] / best_accent_w) * 100.0)
        if best_accent != -1 and best_accent_w > 0.0
        else 54
    )

    return {
        "ambient_hue": ambient_hue,
        "accent_hue": accent_hue,
        "accent_sat": max(38, min(82, avg_sat)),
    }
