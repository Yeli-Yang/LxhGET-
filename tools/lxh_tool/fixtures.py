"""Generate copyright-free geometric synthetic test fixtures for development & CI."""

from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw


_PALETTES = [
    ((22, 42, 36), (48, 128, 96), (222, 162, 66), (242, 246, 240)),
    ((28, 36, 52), (72, 118, 152), (235, 198, 110), (244, 247, 250)),
    ((46, 32, 34), (146, 86, 76), (226, 184, 108), (249, 244, 238)),
    ((24, 48, 44), (88, 148, 114), (214, 224, 152), (246, 250, 244)),
]


def generate_fixture(
    out_path: Path,
    width: int,
    height: int,
    seed: int = 1,
    label: str = "SYNTHETIC",
) -> Path:
    """Create a rich, deterministic geometric image (zero copyrighted artwork)."""
    out_path.parent.mkdir(parents=True, exist_ok=True)
    bg_dark, mid, accent, light = _PALETTES[seed % len(_PALETTES)]

    img = Image.new("RGB", (width, height), bg_dark)
    draw = ImageDraw.Draw(img)

    # Vertical atmospheric bands
    steps = 36
    for i in range(steps):
        t = i / max(1, steps - 1)
        r = int(bg_dark[0] * (1 - t) + mid[0] * t)
        g = int(bg_dark[1] * (1 - t) + mid[1] * t)
        b = int(bg_dark[2] * (1 - t) + mid[2] * t)
        y0 = int(height * i / steps)
        y1 = int(height * (i + 1) / steps) + 1
        draw.rectangle([0, y0, width, y1], fill=(r, g, b))

    # Decorative distant hills (pure vector arcs)
    draw.ellipse(
        [-int(width * 0.2), int(height * 0.62), int(width * 0.85), int(height * 1.25)],
        fill=bg_dark,
    )
    draw.ellipse(
        [int(width * 0.3), int(height * 0.68), int(width * 1.25), int(height * 1.3)],
        fill=(max(0, bg_dark[0] - 8), max(0, bg_dark[1] - 6), max(0, bg_dark[2] - 4)),
    )

    # Central geometric focal emblem (moon + minimalist silhouette circles)
    cx = int(width * (0.45 + ((seed % 3) - 1) * 0.06))
    cy = int(height * 0.56)
    rad = max(24, int(min(width, height) * 0.16))
    draw.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], fill=accent)
    inner = int(rad * 0.58)
    draw.ellipse([cx - inner, cy - inner, cx + inner, cy + inner], fill=bg_dark)
    eye = max(4, int(inner * 0.14))
    draw.ellipse([cx - int(inner * 0.38) - eye, cy - eye, cx - int(inner * 0.38) + eye, cy + eye], fill=light)
    draw.ellipse([cx + int(inner * 0.38) - eye, cy - eye, cx + int(inner * 0.38) + eye, cy + eye], fill=light)

    # Subtle framing border & synthetic label in corner
    draw.text((max(16, width // 40), height - max(32, height // 24)), f"FIXTURE:{label} #{seed}", fill=light)

    suffix = out_path.suffix.lower()
    if suffix in (".jpg", ".jpeg"):
        img.save(out_path, format="JPEG", quality=92)
    elif suffix == ".webp":
        img.save(out_path, format="WEBP", quality=90)
    else:
        img.save(out_path, format="PNG")
    return out_path
