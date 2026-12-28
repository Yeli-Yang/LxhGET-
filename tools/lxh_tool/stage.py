"""Stage whitelist-only static deployment bundle (dist/) from private archive + web build."""

from __future__ import annotations

import calendar
from datetime import date, datetime, timezone
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
from typing import Any
import jsonschema
from PIL import Image, ImageOps

from lxh_tool.palette import extract_palette_from_image
from lxh_tool.register import ISSUE_ID_RE, sha256_file
from lxh_tool.schedule import CST, compute_next_expected, solar_term_year_for_issue

DISPLAY_MAX_EDGE = 2560
THUMB_MAX_EDGE = 640
VARIANT_CACHE_VERSION = 2
VALID_STAGE_MODES = ("full", "site", "content")

CONTENT_HEADERS = """/v1/*
  Cache-Control: public, max-age=300, s-maxage=300, stale-while-revalidate=600

/v1/years/*
  ! Cache-Control
  Cache-Control: public, max-age=31536000, immutable

/assets/issues/*
  Cache-Control: public, max-age=31536000, immutable

/*
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
"""

SAFE_APK_FILENAME_RE = re.compile(r"^[a-zA-Z0-9][a-zA-Z0-9._-]*\.apk$")
DANGEROUS_OUT_MARKERS = {".git", "issues", "keys", "src"}
DANGEROUS_OUT_NAMES = {".git", "issues", "keys", "src"}

MIME_BY_EXT = {
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".png": "image/png",
    ".webp": "image/webp",
}

FORBIDDEN_STAGE_NAMES = {"qa", "keys", ".env", ".cache"}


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


def _encode_variant_bytes(
    im: Image.Image,
    fmt: str,
    quality: int,
    icc_profile: bytes | None = None,
) -> tuple[bytes, int, int]:
    buf = io.BytesIO()
    profile = icc_profile if icc_profile is not None else im.info.get("icc_profile")
    if fmt == "JPEG":
        rgb = _to_rgb_for_jpeg(im)
        save_kwargs: dict[str, Any] = {
            "format": "JPEG",
            "quality": quality,
            "optimize": True,
            "progressive": True,
        }
        if profile:
            save_kwargs["icc_profile"] = profile
        rgb.save(buf, **save_kwargs)
        return buf.getvalue(), rgb.width, rgb.height
    if fmt == "WEBP":
        out_im = im.convert("RGB") if im.mode not in ("RGB", "RGBA") else im
        save_kwargs = {"format": "WEBP", "quality": quality, "method": 6}
        if profile:
            save_kwargs["icc_profile"] = profile
        out_im.save(buf, **save_kwargs)
        return buf.getvalue(), out_im.width, out_im.height
    raise ValueError(f"Unsupported format: {fmt}")


def _is_same_or_parent(candidate: Path, target: Path) -> bool:
    return candidate == target or candidate in target.parents


def _validate_out_dist_safe(
    out_dist: Path,
    *,
    private_dir: Path,
    web_dist: Path | None,
    config_path: Path,
) -> None:
    resolved_out = out_dist.resolve()
    if resolved_out == resolved_out.parent:
        raise ValueError(f"Refusing to clear filesystem root as out_dist: {resolved_out}")
    if resolved_out.name.lower() in DANGEROUS_OUT_NAMES:
        raise ValueError(f"Refusing to clear protected directory name as out_dist: {resolved_out}")

    repo_root = Path(__file__).resolve().parents[2]
    protected_targets: list[tuple[str, Path]] = [
        ("repository root", repo_root),
        ("private_dir", private_dir.resolve()),
        ("config_path", config_path.resolve()),
        ("current working directory", Path.cwd().resolve()),
    ]
    if web_dist is not None:
        protected_targets.append(("web_dist", web_dist.resolve()))
    for label, target in protected_targets:
        if _is_same_or_parent(resolved_out, target):
            raise ValueError(
                f"Refusing to clear out_dist ({resolved_out}) because it is or contains {label} ({target})"
            )

    if resolved_out.exists():
        if not resolved_out.is_dir():
            raise ValueError(f"out_dist exists and is not a directory: {resolved_out}")
        for marker in sorted(DANGEROUS_OUT_MARKERS):
            if (resolved_out / marker).exists():
                raise ValueError(
                    f"Refusing to clear out_dist ({resolved_out}) because it contains protected entry '{marker}'"
                )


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


def _build_or_load_cached_variants(
    orig_path: Path,
    orig_sha: str,
    cache_root: Path,
) -> tuple[dict[str, Any], Path, Path, bool]:
    """Return (meta_dict, cached_disp_path, cached_thumb_path, cache_hit) keyed by orig_sha."""
    entry_dir = cache_root / orig_sha
    meta_path = entry_dir / "meta.json"
    disp_cache = entry_dir / "display.jpg"
    thumb_cache = entry_dir / "thumb.webp"

    if meta_path.exists() and disp_cache.exists() and thumb_cache.exists():
        try:
            cached = json.loads(meta_path.read_text(encoding="utf-8"))
            if (
                cached.get("cache_version") == VARIANT_CACHE_VERSION
                and cached.get("orig_sha256") == orig_sha
                and disp_cache.stat().st_size == cached.get("disp_size")
                and thumb_cache.stat().st_size == cached.get("thumb_size")
                and isinstance(cached.get("palette"), dict)
            ):
                return cached, disp_cache, thumb_cache, True
        except Exception:
            pass

    with Image.open(orig_path) as raw_im:
        icc_profile = raw_im.info.get("icc_profile")
        im = ImageOps.exif_transpose(raw_im)
        if not icc_profile:
            icc_profile = im.info.get("icc_profile")
        orig_w, orig_h = im.size
        palette = extract_palette_from_image(im)

        disp_im = _resize_proportional(im, DISPLAY_MAX_EDGE)
        disp_bytes, disp_w, disp_h = _encode_variant_bytes(
            disp_im, "JPEG", quality=90, icc_profile=icc_profile
        )
        disp_sha = hashlib.sha256(disp_bytes).hexdigest()

        thumb_im = _resize_proportional(im, THUMB_MAX_EDGE)
        thumb_bytes, thumb_w, thumb_h = _encode_variant_bytes(
            thumb_im, "WEBP", quality=82, icc_profile=icc_profile
        )
        thumb_sha = hashlib.sha256(thumb_bytes).hexdigest()

    entry_dir.mkdir(parents=True, exist_ok=True)
    tmp_disp = entry_dir / "display.jpg.tmp"
    tmp_thumb = entry_dir / "thumb.webp.tmp"
    tmp_meta = entry_dir / "meta.json.tmp"

    tmp_disp.write_bytes(disp_bytes)
    tmp_thumb.write_bytes(thumb_bytes)
    cached_meta = {
        "cache_version": VARIANT_CACHE_VERSION,
        "orig_sha256": orig_sha,
        "orig_w": orig_w,
        "orig_h": orig_h,
        "disp_w": disp_w,
        "disp_h": disp_h,
        "disp_size": len(disp_bytes),
        "disp_sha": disp_sha,
        "thumb_w": thumb_w,
        "thumb_h": thumb_h,
        "thumb_size": len(thumb_bytes),
        "thumb_sha": thumb_sha,
        "palette": palette,
    }
    tmp_meta.write_text(json.dumps(cached_meta, ensure_ascii=False) + "\n", encoding="utf-8")

    tmp_disp.replace(disp_cache)
    tmp_thumb.replace(thumb_cache)
    tmp_meta.replace(meta_path)
    return cached_meta, disp_cache, thumb_cache, False


def _stage_single_issue(
    meta: dict[str, Any],
    issue_dir: Path,
    out_dist: Path,
    cache_root: Path,
) -> tuple[dict[str, Any], bool]:
    issue_id = meta["id"]
    orig_path = issue_dir / meta["orig_filename"]
    if not orig_path.exists():
        raise FileNotFoundError(f"Original image missing for {issue_id}: {orig_path}")

    orig_sha = sha256_file(orig_path)
    expected_orig_sha = meta.get("orig_sha256")
    if orig_sha != expected_orig_sha:
        raise ValueError(
            f"Original image SHA-256 mismatch for {issue_id}: "
            f"issue.json declares {expected_orig_sha}, disk file has {orig_sha}"
        )
    orig_size = orig_path.stat().st_size
    orig_ext = orig_path.suffix.lower()
    orig_mime = MIME_BY_EXT[orig_ext]
    orig_name = f"orig.{orig_sha[:8]}{orig_ext}"

    var_meta, disp_cache, thumb_cache, cache_hit = _build_or_load_cached_variants(
        orig_path=orig_path,
        orig_sha=orig_sha,
        cache_root=cache_root,
    )

    disp_name = f"display.{var_meta['disp_sha'][:8]}.jpg"
    thumb_name = f"thumb.{var_meta['thumb_sha'][:8]}.webp"

    asset_dir = out_dist / "assets" / "issues" / issue_id
    asset_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(orig_path, asset_dir / orig_name)
    shutil.copy2(disp_cache, asset_dir / disp_name)
    shutil.copy2(thumb_cache, asset_dir / thumb_name)

    staged = {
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
            "w": int(var_meta["thumb_w"]),
            "h": int(var_meta["thumb_h"]),
            "mime": "image/webp",
            "size_bytes": int(var_meta["thumb_size"]),
            "sha256": var_meta["thumb_sha"],
        },
        "display": {
            "url": f"/assets/issues/{issue_id}/{disp_name}",
            "w": int(var_meta["disp_w"]),
            "h": int(var_meta["disp_h"]),
            "mime": "image/jpeg",
            "size_bytes": int(var_meta["disp_size"]),
            "sha256": var_meta["disp_sha"],
        },
        "orig": {
            "url": f"/assets/issues/{issue_id}/{orig_name}",
            "w": int(var_meta["orig_w"]),
            "h": int(var_meta["orig_h"]),
            "mime": orig_mime,
            "size_bytes": int(orig_size),
            "sha256": orig_sha,
        },
        "palette": var_meta["palette"],
    }
    return staged, cache_hit


def _stage_app_release(
    private_dir: Path,
    out_dist: Path,
    warnings: list[str],
) -> dict[str, Any] | None:
    release_meta_path = private_dir / "releases" / "release.json"
    if not release_meta_path.exists():
        warnings.append("No private/releases/release.json found; app_release set to null")
        return None

    rel = json.loads(release_meta_path.read_text(encoding="utf-8"))
    apk_filename = rel.get("apk_filename")
    if (
        not isinstance(apk_filename, str)
        or ".." in apk_filename
        or "/" in apk_filename
        or "\\" in apk_filename
        or not SAFE_APK_FILENAME_RE.match(apk_filename)
    ):
        raise ValueError(f"Unsafe apk_filename in release.json: {apk_filename!r}")
    releases_dir = (private_dir / "releases").resolve()
    apk_src = (releases_dir / apk_filename).resolve()
    if apk_src.parent != releases_dir:
        raise ValueError(f"APK path escapes releases directory: {apk_filename!r}")
    if not apk_src.exists() or not apk_src.is_file():
        raise FileNotFoundError(f"APK declared in release.json not found: {apk_src}")

    apk_sha = sha256_file(apk_src)
    hash_suffix = f".{apk_sha[:8]}.apk"
    if apk_filename.endswith(hash_suffix):
        staged_apk_name = apk_filename
    else:
        staged_apk_name = f"{apk_filename[:-4]}{hash_suffix}"

    dl_dir = out_dist / "downloads" / "app"
    dl_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(apk_src, dl_dir / staged_apk_name)
    app_release: dict[str, Any] = {
        "version_code": int(rel["version_code"]),
        "version_name": str(rel["version_name"]),
        "apk_url": f"/downloads/app/{staged_apk_name}",
        "sha256": apk_sha,
        "size_bytes": apk_src.stat().st_size,
        "min_sdk": int(rel.get("min_sdk", 26)),
        "notes": str(rel.get("notes", "")),
    }
    if rel.get("published_at"):
        app_release["published_at"] = rel["published_at"]
    return app_release


def stage_site(
    config_path: Path,
    web_dist: Path | None,
    private_dir: Path,
    out_dist: Path,
    schema_dir: Path | None = None,
    today: date | None = None,
    mode: str = "full",
) -> tuple[dict[str, Any], list[str]]:
    """Build clean static Cloudflare Workers Static Assets dist/ directory.

    Modes:
      - ``full``: single-Worker bundle containing web shell, APK downloads, app-release.json,
        and all solar-term issues/manifests (default; ideal for single-Worker forks).
      - ``site``: site-shell Worker bundle containing web/dist, APK downloads, and /v1/app-release.json.
      - ``content``: content Worker bundle containing /assets/issues/*, /v1/manifest.json,
        /v1/years/*, /v1/ios/latest.json, and content _headers (no web/dist or APK).
    """
    if mode not in VALID_STAGE_MODES:
        raise ValueError(f"Invalid stage mode {mode!r}; expected one of {VALID_STAGE_MODES}")
    if mode in ("full", "site") and web_dist is None:
        raise ValueError(f"--web-dist is required when staging in '{mode}' mode")

    warnings: list[str] = []
    config = json.loads(config_path.read_text(encoding="utf-8"))

    effective_schema_dir = schema_dir if schema_dir is not None else (Path(__file__).resolve().parents[2] / "schema")
    if schema_dir is not None:
        cfg_schema = json.loads((schema_dir / "project-config.schema.json").read_text(encoding="utf-8"))
        jsonschema.validate(config, cfg_schema)

    _validate_out_dist_safe(
        out_dist,
        private_dir=private_dir,
        web_dist=web_dist,
        config_path=config_path,
    )
    if out_dist.exists():
        shutil.rmtree(out_dist)
    out_dist.mkdir(parents=True, exist_ok=True)

    site_url = config["site_url"].rstrip("/")
    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    v1_dir = out_dist / "v1"
    v1_dir.mkdir(parents=True, exist_ok=True)

    if mode == "site":
        assert web_dist is not None
        _copy_web_dist(web_dist, out_dist)
        app_release = _stage_app_release(private_dir, out_dist, warnings)
        app_release_doc = {
            "schema_version": 1,
            "generated_at": now_iso,
            "site_url": site_url,
            "app_release": app_release,
        }
        (v1_dir / "app-release.json").write_bytes(
            (json.dumps(app_release_doc, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        )
        return (
            {
                "mode": mode,
                "out_dist": str(out_dist.resolve()),
                "has_app_release": app_release is not None,
                "app_release_version_name": app_release["version_name"] if app_release else None,
                "staged_issue_count": 0,
                "total_staged_issue_count": 0,
                "archived_year_count": 0,
            },
            warnings,
        )

    if mode == "full":
        assert web_dist is not None
        _copy_web_dist(web_dist, out_dist)
    else:
        (out_dist / "_headers").write_text(CONTENT_HEADERS, encoding="utf-8")

    issue_schema_path = effective_schema_dir / "issue-meta.schema.json"
    issue_schema = (
        json.loads(issue_schema_path.read_text(encoding="utf-8"))
        if issue_schema_path.exists()
        else None
    )

    # Load all active issues from private_dir/issues/*/issue.json
    issues_root = private_dir / "issues"
    active_meta: list[tuple[dict[str, Any], Path]] = []
    if issues_root.exists():
        for meta_file in sorted(issues_root.glob("*/issue.json")):
            meta = json.loads(meta_file.read_text(encoding="utf-8"))
            if issue_schema is not None:
                jsonschema.validate(meta, issue_schema)
            if not ISSUE_ID_RE.match(meta["id"]) or meta["id"] != meta_file.parent.name:
                raise ValueError(
                    f"Issue id mismatch or invalid id in {meta_file}: "
                    f"id={meta.get('id')!r}, dir={meta_file.parent.name!r}"
                )
            if meta.get("removed"):
                continue
            active_meta.append((meta, meta_file.parent))

    # Sort descending by (date, id)
    active_meta.sort(key=lambda pair: (pair[0]["date"], pair[0]["id"]), reverse=True)

    anchor_today = today or datetime.now(CST).date()
    cutoff = _subtract_months(anchor_today, int(config["retention_months"]))
    max_issues = int(config["max_issues"])
    cadence = config["cadence"]
    archive_all_years = bool(config.get("archive_all_years", False))
    year_grouping = config.get(
        "year_grouping",
        "solar_term_year" if cadence == "solar_terms" else "calendar_year",
    )

    # Determine rolling recent feed (for /v1/manifest.json)
    recent_pairs: list[tuple[dict[str, Any], Path]] = []
    seen_recent_terms: set[str] = set()
    pruned_ids: list[str] = []

    for meta, issue_dir in active_meta:
        issue_d = date.fromisoformat(meta["date"])
        if issue_d < cutoff or len(recent_pairs) >= max_issues:
            pruned_ids.append(meta["id"])
            continue
        if cadence == "solar_terms":
            tkey = str(meta.get("tags", {}).get("term_key", "")).strip().lower()
            if tkey:
                if tkey in seen_recent_terms:
                    pruned_ids.append(meta["id"])
                    continue
                seen_recent_terms.add(tkey)
        recent_pairs.append((meta, issue_dir))

    to_stage_pairs = active_meta if archive_all_years else recent_pairs
    cache_root = private_dir / ".cache" / "variants"
    cache_hits = 0
    cache_misses = 0

    staged_by_id: dict[str, dict[str, Any]] = {}
    for meta, issue_dir in to_stage_pairs:
        staged, hit = _stage_single_issue(meta, issue_dir, out_dist, cache_root)
        staged_by_id[meta["id"]] = staged
        if hit:
            cache_hits += 1
        else:
            cache_misses += 1

    staged_recent_issues = [staged_by_id[meta["id"]] for meta, _ in recent_pairs]

    # Build deterministic content-hashed per-year archive JSON files
    ios_dir = v1_dir / "ios"
    ios_dir.mkdir(parents=True, exist_ok=True)

    archive_years: list[dict[str, Any]] = []
    if archive_all_years and active_meta:
        buckets: dict[int, list[dict[str, Any]]] = {}
        for meta, _ in active_meta:
            issue_d = date.fromisoformat(meta["date"])
            tkey = meta.get("tags", {}).get("term_key")
            yr = solar_term_year_for_issue(issue_d, term_key=tkey, grouping=year_grouping)
            buckets.setdefault(yr, []).append(staged_by_id[meta["id"]])

        years_dir = v1_dir / "years"
        years_dir.mkdir(parents=True, exist_ok=True)
        for yr in sorted(buckets.keys(), reverse=True):
            yr_issues = buckets[yr]
            payload = {
                "schema_version": 1,
                "year": yr,
                "grouping": year_grouping,
                "issues": yr_issues,
            }
            # Canonical LF UTF-8 bytes without dynamic timestamp => 100% stable hash across deploys!
            raw_bytes = (json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
            yr_sha = hashlib.sha256(raw_bytes).hexdigest()
            yr_filename = f"{yr}.{yr_sha[:8]}.json"
            (years_dir / yr_filename).write_bytes(raw_bytes)
            archive_years.append(
                {
                    "year": yr,
                    "label": str(yr),
                    "count": len(yr_issues),
                    "url": f"/v1/years/{yr_filename}",
                    "sha256": yr_sha,
                }
            )

    app_release: dict[str, Any] | None = None
    if mode == "full":
        app_release = _stage_app_release(private_dir, out_dist, warnings)
        app_release_doc = {
            "schema_version": 1,
            "generated_at": now_iso,
            "site_url": site_url,
            "app_release": app_release,
        }
        (v1_dir / "app-release.json").write_bytes(
            (json.dumps(app_release_doc, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        )

    latest = staged_recent_issues[0] if staged_recent_issues else None
    latest_date = date.fromisoformat(latest["date"]) if latest else None
    next_exp = compute_next_expected(
        cadence,
        from_date=anchor_today,
        latest_issue_date=latest_date,
    )

    manifest = {
        "schema_version": 1,
        "generated_at": now_iso,
        "site_url": site_url,
        "latest_issue_id": latest["id"] if latest else None,
        "next_expected": next_exp,
        "poll": config["poll"],
        "notice": config.get("notice"),
        "app_release": app_release,
        "archive_years": archive_years,
        "issues": staged_recent_issues,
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

    (v1_dir / "manifest.json").write_bytes(
        (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )
    (ios_dir / "latest.json").write_bytes(
        (json.dumps(ios_latest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    )

    return (
        {
            "mode": mode,
            "out_dist": str(out_dist.resolve()),
            "staged_issue_count": len(staged_recent_issues),
            "total_staged_issue_count": len(staged_by_id),
            "archived_year_count": len(archive_years),
            "cache_hits": cache_hits,
            "cache_misses": cache_misses,
            "pruned_issue_ids": pruned_ids,
            "latest_issue_id": manifest["latest_issue_id"],
            "has_app_release": app_release is not None,
            "next_expected": next_exp,
        },
        warnings,
    )
