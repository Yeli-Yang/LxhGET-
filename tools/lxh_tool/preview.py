"""Generate local-only multi-device lockscreen QA preview sheet for content review."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Any
from PIL import Image, ImageDraw, ImageOps

from lxh_tool.crop import SubjectBox, compute_crop
from lxh_tool.register import ISSUE_ID_RE


@dataclass(frozen=True)
class DeviceProfile:
    key: str
    label: str
    width: int
    height: int
    # Normalized clock region inside the cropped viewport (x, y, w, h)
    clock_zone: tuple[float, float, float, float]
    center_crop_only: bool = False


DEVICE_PROFILES: tuple[DeviceProfile, ...] = (
    DeviceProfile("android_20_9", "Android 20:9", 1080, 2400, (0.15, 0.06, 0.70, 0.22)),
    DeviceProfile("android_21_9", "Android 21:9", 1080, 2520, (0.15, 0.06, 0.70, 0.22)),
    DeviceProfile("ios_19_5_9", "iOS 19.5:9", 1170, 2532, (0.12, 0.07, 0.76, 0.21), center_crop_only=True),
    DeviceProfile("foldable_inner", "Foldable Inner", 1812, 2176, (0.20, 0.06, 0.60, 0.19)),
    DeviceProfile("tablet_landscape", "Tablet 16:10", 2560, 1600, (0.25, 0.08, 0.50, 0.22)),
)


def _rects_overlap(a: tuple[float, float, float, float], b: tuple[float, float, float, float]) -> bool:
    ax0, ay0, ax1, ay1 = a
    bx0, by0, bx1, by1 = b
    return ax0 < bx1 and ax1 > bx0 and ay0 < by1 and ay1 > by0


def _draw_dashed_rect(
    draw: ImageDraw.ImageDraw,
    box: tuple[int, int, int, int],
    color: tuple[int, int, int],
    width: int = 2,
    dash: int = 8,
) -> None:
    x0, y0, x1, y1 = box
    for x in range(x0, x1, dash * 2):
        draw.line([(x, y0), (min(x + dash, x1), y0)], fill=color, width=width)
        draw.line([(x, y1), (min(x + dash, x1), y1)], fill=color, width=width)
    for y in range(y0, y1, dash * 2):
        draw.line([(x0, y), (x0, min(y + dash, y1))], fill=color, width=width)
        draw.line([(x1, y), (x1, min(y + dash, y1))], fill=color, width=width)


def generate_qa_preview(
    input_path: Path,
    issue_id: str,
    box: SubjectBox,
    private_dir: Path,
) -> tuple[dict[str, Any], list[str]]:
    """Render a 5-device QA contact sheet into <private_dir>/issues/<issue_id>/qa/qa_sheet.png."""
    if not ISSUE_ID_RE.match(issue_id):
        raise ValueError(f"Invalid issue id {issue_id!r}; expected ^[a-z0-9][a-z0-9-]{{2,63}}$")

    qa_dir = private_dir / "issues" / issue_id / "qa"
    qa_dir.mkdir(parents=True, exist_ok=True)
    sheet_path = qa_dir / "qa_sheet.png"

    warnings: list[str] = []
    profiles_out: dict[str, Any] = {}

    with Image.open(input_path) as src_im:
        transposed = ImageOps.exif_transpose(src_im)
        rgb = transposed.convert("RGB")
        src_w, src_h = rgb.size

        tile_h = 560
        pad = 24
        header_h = 64
        footer_h = 62
        rendered_tiles: list[tuple[DeviceProfile, Image.Image, dict[str, Any]]] = []

        for prof in DEVICE_PROFILES:
            effective_box = SubjectBox(0.25, 0.25, 0.5, 0.5) if prof.center_crop_only else box
            crop_res = compute_crop(src_w, src_h, prof.width, prof.height, effective_box)

            # Evaluate clipping against the REAL subject_box even for center-crop iOS
            sb_left = box.x * src_w
            sb_top = box.y * src_h
            sb_right = (box.x + box.w) * src_w
            sb_bottom = (box.y + box.h) * src_h
            real_clipped = (
                sb_left < crop_res.x - 1.0
                or sb_top < crop_res.y - 1.0
                or sb_right > crop_res.x + crop_res.w + 1.0
                or sb_bottom > crop_res.y + crop_res.h + 1.0
            )

            # Project subject_box into cropped viewport normalized coordinates
            proj_x0 = max(0.0, min(1.0, (sb_left - crop_res.x) / crop_res.w))
            proj_y0 = max(0.0, min(1.0, (sb_top - crop_res.y) / crop_res.h))
            proj_x1 = max(0.0, min(1.0, (sb_right - crop_res.x) / crop_res.w))
            proj_y1 = max(0.0, min(1.0, (sb_bottom - crop_res.y) / crop_res.h))

            cz = prof.clock_zone
            clock_rect = (cz[0], cz[1], cz[0] + cz[2], cz[1] + cz[3])
            clock_overlap = _rects_overlap((proj_x0, proj_y0, proj_x1, proj_y1), clock_rect)

            if real_clipped:
                warnings.append(f"{prof.key}: subject_box clipped on {prof.label}")
            if clock_overlap:
                warnings.append(f"{prof.key}: subject_box clock_overlap on {prof.label}")

            info = {
                "label": prof.label,
                "target": [prof.width, prof.height],
                "crop": crop_res.to_dict(),
                "clipped": real_clipped,
                "clock_overlap": clock_overlap,
            }
            profiles_out[prof.key] = info

            # Render visual mockup tile
            scale_factor = tile_h / prof.height
            tile_w = max(180, int(round(prof.width * scale_factor)))
            cropped = rgb.crop((crop_res.x, crop_res.y, crop_res.x + crop_res.w, crop_res.y + crop_res.h))
            resized = cropped.resize((tile_w, tile_h), Image.Resampling.LANCZOS).convert("RGBA")

            overlay = Image.new("RGBA", (tile_w, tile_h), (0, 0, 0, 0))
            odraw = ImageDraw.Draw(overlay)

            # Clock zone translucent band + simulated time text
            cx0 = int(cz[0] * tile_w)
            cy0 = int(cz[1] * tile_h)
            cx1 = int((cz[0] + cz[2]) * tile_w)
            cy1 = int((cz[1] + cz[3]) * tile_h)
            clock_fill = (210, 60, 48, 70) if clock_overlap else (20, 26, 24, 65)
            odraw.rectangle([cx0, cy0, cx1, cy1], fill=clock_fill)
            _draw_dashed_rect(odraw, (cx0, cy0, cx1, cy1), (255, 220, 120) if clock_overlap else (235, 245, 240), width=2)
            odraw.text((cx0 + 10, cy0 + 10), "09:41", fill=(255, 255, 255, 235))
            odraw.text((cx0 + 10, cy0 + 28), "LOCK CLOCK", fill=(235, 242, 238, 210))

            # Subject box outline mapped into viewport
            sx0 = int(proj_x0 * tile_w)
            sy0 = int(proj_y0 * tile_h)
            sx1 = int(proj_x1 * tile_w)
            sy1 = int(proj_y1 * tile_h)
            sb_color = (255, 92, 92) if real_clipped else (72, 224, 168)
            _draw_dashed_rect(odraw, (sx0, sy0, sx1, sy1), sb_color, width=2)

            composed = Image.alpha_composite(resized, overlay).convert("RGB")
            rendered_tiles.append((prof, composed, info))

        total_w = pad + sum(tile.width + pad for _, tile, _ in rendered_tiles)
        total_h = header_h + tile_h + footer_h + pad
        sheet = Image.new("RGB", (total_w, total_h), (18, 22, 21))
        sdraw = ImageDraw.Draw(sheet)

        sdraw.text(
            (pad, 18),
            f"LOCAL QA ONLY (NEVER DEPLOY) | issue={issue_id} | orig={src_w}x{src_h} | box=({box.x:.3f},{box.y:.3f},{box.w:.3f},{box.h:.3f})",
            fill=(235, 244, 238),
        )

        cursor_x = pad
        for prof, tile_img, info in rendered_tiles:
            sheet.paste(tile_img, (cursor_x, header_h))
            status_parts = []
            if info["clipped"]:
                status_parts.append("CLIP")
            if info["clock_overlap"]:
                status_parts.append("CLOCK")
            status = " / ".join(status_parts) if status_parts else "OK"
            color = (255, 118, 102) if status_parts else (106, 224, 174)
            sdraw.text((cursor_x, header_h + tile_h + 10), f"{prof.label} [{status}]", fill=color)
            sdraw.text(
                (cursor_x, header_h + tile_h + 30),
                f"crop=({info['crop']['x']},{info['crop']['y']},{info['crop']['w']}x{info['crop']['h']})",
                fill=(176, 190, 184),
            )
            cursor_x += tile_img.width + pad

        sheet.save(sheet_path, format="PNG")

    return (
        {
            "issue_id": issue_id,
            "qa_sheet_path": str(sheet_path.resolve()),
            "orig_size": [src_w, src_h],
            "subject_box": box.to_dict(),
            "profiles": profiles_out,
        },
        warnings,
    )
