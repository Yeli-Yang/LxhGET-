"""Stage whitelist-only static deployment bundle (dist/) from private archive + web build."""

from __future__ import annotations

import calendar
from datetime import date, datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import shutil
from typing import Any
import jsonschema
from PIL import Image

from lxh_tool.register import sha256_file
from lxh_tool.schedule import compute_next_expected

DISPLAY_MAX_EDGE = 2560
THUMB_MAX_EDGE = 640

MIME_BY_EXT = {
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".png": "image/png",
    ".webp": "image/webp",
}

FORBIDDEN_STAGE_NAMES = {"qa", "keys", ".env"}


def _subtract_months(d: date, months: int) -> date:
    total = d.year * 12 + (d.month - 1) - months
    year = total // 12
    month = (total % 12) + 1
    day = min(d.day, calendar.monthrange(year, month)[1])
    return date(year, month, day)


def _resize_proportional(im: Image.Image, max_edge: int) -> Image.Image:
    w, h = im.size
    longest = max(w, h)
    if longest <= max_edge:
        return im.copy()
    scale = max_edge / float(longest)
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    return im.resize((new_w, new_h), Image.Resampling.LANCZOS)


def _to_rgb_for_jpeg(im: Image.Image) -> Image.Image:
    if im.mode == "RGB":
        return im
    if im.mode in ("RGBA", "LA") or (im.mode == "P" and "transparency" in im.info):
        rgba = im.convert("RGBA")
        bg = Image.new("RGB", rgba.size, (255, 255, 255))
        bg.paste(rgba, mask=rgba.split()[-1])
        return bg
    return im.convert("RGB")


def _encode_variant_bytes(im: Image.Image, fmt: str, quality: int) -> tuple[bytes, int, int]:
    buf = io.BytesIO()
    if fmt == "JPEG":
        rgb = _to_rgb_for_jpeg(im)
        rgb.save(buf, format="JPEG", quality=quality, optimize=True, progressive=True)
        return buf.getvalue(), rgb.width, rgb.height
    if fmt == "WEBP":
        out_im = im.convert("RGB") if im.mode not in ("RGB", "RGBA") else im
        out_im.save(buf, format="WEBP", quality=quality, method=6)
        return buf.getvalue(), out_im.width, out_im.height
    raise ValueError(f"Unsupported format: {fmt}")


def _copy_web_dist(web_dist: Path, out_dist: Path) -> None:
    if not web_dist.exists() or not web_dist.is_dir():
        raise FileNotFoundError(f"web_dist directory not found: {web_dist}")
    for src in web_dist.rglob("*"):
        rel = src.relative_to(web_dist)
        if any(part.startswith("qa_") or part in FORBIDDEN_STAGE_NAMES for part in rel.parts):
            continue
        dst = out_dist / rel
        if src.is_dir():
            dst.mkdir(parents=True, exist_ok=True)
        else:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)


def stage_site(
    config_path: Path,
    web_dist: Path,
    private_dir: Path,
    out_dist: Path,
    schema_dir: Path | None = None,
    today: date | None = None,
) -> tuple[dict[str, Any], list[str]]:
    """Build clean static Cloudflare Workers Static Assets dist/ directory."""
    warnings: list[str] = []
    config = json.loads(config_path.read_text(encoding="utf-8"))

    if schema_dir is not None:
        cfg_schema = json.loads((schema_dir / "project-config.schema.json").read_text(encoding="utf-8"))
        jsonschema.validate(config, cfg_schema)

    if out_dist.exists():
        shutil.rmtree(out_dist)
    out_dist.mkdir(parents=True, exist_ok=True)

    _copy_web_dist(web_dist, out_dist)

    # Load all active issues from private_dir/issues/*/issue.json
    issues_root = private_dir / "issues"
    active_meta: list[tuple[dict[str, Any], Path]] = []
    if issues_root.exists():
        for meta_file in sorted(issues_root.glob("*/issue.json")):
            meta = json.loads(meta_file.read_text(encoding="utf-8"))
            if meta.get("removed"):
                continue
            active_meta.append((meta, meta_file.parent))

    # Sort descending by (date, id)
    active_meta.sort(key=lambda pair: (pair[0]["date"], pair[0]["id"]), reverse=True)

    anchor_today = today or datetime.now(timezone.utc).date()
    cutoff = _subtract_months(anchor_today, int(config["retention_months"]))
    max_issues = int(config["max_issues"])

    retained: list[tuple[dict[str, Any], Path]] = []
    pruned_ids: list[str] = []
    for meta, issue_dir in active_meta:
        issue_d = date.fromisoformat(meta["date"])
        if issue_d < cutoff or len(retained) >= max_issues:
            pruned_ids.append(meta["id"])
            continue
        retained.append((meta, issue_dir))

    site_url = config["site_url"].rstrip("/")
    staged_issues: list[dict[str, Any]] = []

    for meta, issue_dir in retained:
        issue_id = meta["id"]
        orig_path = issue_dir / meta["orig_filename"]
        if not orig_path.exists():
            raise FileNotFoundError(f"Original image missing for {issue_id}: {orig_path}")

        orig_bytes = orig_path.read_bytes()
        orig_sha = hashlib.sha256(orig_bytes).hexdigest()
        orig_ext = orig_path.suffix.lower()
        orig_mime = MIME_BY_EXT[orig_ext]
        orig_name = f"orig.{orig_sha[:8]}{orig_ext}"

        asset_dir = out_dist / "assets" / "issues" / issue_id
        asset_dir.mkdir(parents=True, exist_ok=True)
        (asset_dir / orig_name).write_bytes(orig_bytes)

        with Image.open(orig_path) as im:
            orig_w, orig_h = im.size

            # Display variant: max edge 2560, never upscales
            disp_im = _resize_proportional(im, DISPLAY_MAX_EDGE)
            disp_bytes, disp_w, disp_h = _encode_variant_bytes(disp_im, "JPEG", quality=90)
            disp_sha = hashlib.sha256(disp_bytes).hexdigest()
            disp_name = f"display.{disp_sha[:8]}.jpg"
            (asset_dir / disp_name).write_bytes(disp_bytes)

            # Thumb variant: max edge 640 WebP, never upscales
            thumb_im = _resize_proportional(im, THUMB_MAX_EDGE)
            thumb_bytes, thumb_w, thumb_h = _encode_variant_bytes(thumb_im, "WEBP", quality=82)
            thumb_sha = hashlib.sha256(thumb_bytes).hexdigest()
            thumb_name = f"thumb.{thumb_sha[:8]}.webp"
            (asset_dir / thumb_name).write_bytes(thumb_bytes)

        staged_issues.append(
            {
                "id": issue_id,
                "date": meta["date"],
                "title": meta["title"],
                "tags": meta.get("tags", {}),
                "rev": int(meta["rev"]),
                "published_at": meta["published_at"],
                "source_credit": meta["source_credit"],
                "source_url": meta.get("source_url"),
                "subject_box": meta["subject_box"],
                "thumb": {
                    "url": f"/assets/issues/{issue_id}/{thumb_name}",
                    "w": thumb_w,
                    "h": thumb_h,
                    "mime": "image/webp",
                    "size_bytes": len(thumb_bytes),
                    "sha256": thumb_sha,
                },
                "display": {
                    "url": f"/assets/issues/{issue_id}/{disp_name}",
                    "w": disp_w,
                    "h": disp_h,
                    "mime": "image/jpeg",
                    "size_bytes": len(disp_bytes),
                    "sha256": disp_sha,
                },
                "orig": {
                    "url": f"/assets/issues/{issue_id}/{orig_name}",
                    "w": orig_w,
                    "h": orig_h,
                    "mime": orig_mime,
                    "size_bytes": len(orig_bytes),
                    "sha256": orig_sha,
                },
            }
        )

    # Optional Android APK release
    app_release: dict[str, Any] | None = None
    release_meta_path = private_dir / "releases" / "release.json"
    if release_meta_path.exists():
        rel = json.loads(release_meta_path.read_text(encoding="utf-8"))
        apk_filename = rel["apk_filename"]
        apk_src = private_dir / "releases" / apk_filename
        if not apk_src.exists():
            raise FileNotFoundError(f"APK declared in release.json not found: {apk_src}")
        dl_dir = out_dist / "downloads" / "app"
        dl_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(apk_src, dl_dir / apk_filename)
        apk_sha = sha256_file(apk_src)
        app_release = {
            "version_code": int(rel["version_code"]),
            "version_name": str(rel["version_name"]),
            "apk_url": f"/downloads/app/{apk_filename}",
            "sha256": apk_sha,
            "size_bytes": apk_src.stat().st_size,
            "min_sdk": int(rel.get("min_sdk", 26)),
            "notes": str(rel.get("notes", "")),
        }
        if rel.get("published_at"):
            app_release["published_at"] = rel["published_at"]
    else:
        warnings.append("No private/releases/release.json found; app_release set to null")

    latest = staged_issues[0] if staged_issues else None
    latest_date = date.fromisoformat(latest["date"]) if latest else None
    next_exp = compute_next_expected(
        config["cadence"],
        from_date=anchor_today,
        latest_issue_date=latest_date,
    )

    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    manifest = {
        "schema_version": 1,
        "generated_at": now_iso,
        "site_url": site_url,
        "latest_issue_id": latest["id"] if latest else None,
        "next_expected": next_exp,
        "poll": config["poll"],
        "notice": config.get("notice"),
        "app_release": app_release,
        "issues": staged_issues,
    }

    ios_latest = {
        "schema_version": 1,
        "issue_id": latest["id"] if latest else None,
        "rev": latest["rev"] if latest else 0,
        "date": latest["date"] if latest else None,
        "title": latest["title"] if latest else "",
        "display_url": f"{site_url}{latest['display']['url']}" if latest else None,
        "orig_url": f"{site_url}{latest['orig']['url']}" if latest else None,
        "sha256": latest["display"]["sha256"] if latest else None,
    }

    v1_dir = out_dist / "v1"
    ios_dir = v1_dir / "ios"
    ios_dir.mkdir(parents=True, exist_ok=True)
    (v1_dir / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    (ios_dir / "latest.json").write_text(
        json.dumps(ios_latest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    return (
        {
            "out_dist": str(out_dist.resolve()),
            "staged_issue_count": len(staged_issues),
            "pruned_issue_ids": pruned_ids,
            "latest_issue_id": manifest["latest_issue_id"],
            "has_app_release": app_release is not None,
            "next_expected": next_exp,
        },
        warnings,
    )
