"""Hard pre-deploy verification gate for staged Cloudflare Workers Static Assets dist/."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any
import jsonschema
from PIL import Image, ImageOps

from lxh_tool.register import sha256_file

MAX_CF_ASSET_BYTES = 25 * 1024 * 1024  # 25 MiB Cloudflare Workers Static Assets ceiling
WARN_CF_FREE_FILES = 16_000
MAX_CF_FREE_FILES = 20_000
VALID_VERIFY_MODES = ("full", "site", "content")

FORBIDDEN_DIRS = {"qa", "keys", ".cache"}
FORBIDDEN_EXTS = {".jks", ".keystore", ".p12", ".pfx", ".pem", ".key"}
FORBIDDEN_NAMES = {
    ".env",
    ".dev.vars",
    "google-services.json",
    "local.properties",
    "release.json",
    "issue.json",
}


def _verify_issue_assets(
    issues: list[dict[str, Any]],
    dist_dir: Path,
    checked_paths: set[str],
    errors: list[str],
) -> None:
    for issue in issues:
        for variant_key in ("thumb", "display", "orig"):
            var = issue.get(variant_key)
            if not isinstance(var, dict):
                continue
            rel_url = var["url"].lstrip("/")
            if rel_url in checked_paths:
                continue
            checked_paths.add(rel_url)

            asset_file = dist_dir / rel_url
            if not asset_file.exists():
                errors.append(f"Missing staged asset for {issue['id']}.{variant_key}: {rel_url}")
                continue
            actual_size = asset_file.stat().st_size
            if actual_size != var["size_bytes"]:
                errors.append(
                    f"Size mismatch for {rel_url}: expected {var['size_bytes']}, got {actual_size}"
                )
            actual_sha = sha256_file(asset_file)
            if actual_sha != var["sha256"]:
                errors.append(
                    f"SHA256 mismatch for {rel_url}: expected {var['sha256']}, got {actual_sha}"
                )
            try:
                with Image.open(asset_file) as raw_im:
                    im = ImageOps.exif_transpose(raw_im)
                    w, h = im.size
                    im.load()
                if (w, h) != (var["w"], var["h"]):
                    errors.append(
                        f"Dimension mismatch for {rel_url}: expected {var['w']}x{var['h']}, got {w}x{h}"
                    )
            except Exception as exc:
                errors.append(f"Image decode failed for {rel_url}: {exc}")


def _verify_ios_latest_consistency(
    manifest: dict[str, Any],
    ios_latest: dict[str, Any],
    errors: list[str],
) -> None:
    site_url = str(manifest.get("site_url", "")).rstrip("/")
    issues = manifest.get("issues", [])
    latest = issues[0] if issues else None

    expected_latest_id = latest["id"] if latest else None
    if manifest.get("latest_issue_id") != expected_latest_id:
        errors.append(
            f"manifest.json latest_issue_id mismatch: expected {expected_latest_id!r}, got {manifest.get('latest_issue_id')!r}"
        )

    if latest is None:
        expected = {
            "issue_id": None,
            "rev": 0,
            "date": None,
            "title": "",
            "display_url": None,
            "orig_url": None,
            "sha256": None,
        }
    else:
        expected = {
            "issue_id": latest["id"],
            "rev": latest["rev"],
            "date": latest["date"],
            "title": latest["title"],
            "display_url": f"{site_url}{latest['display']['url']}",
            "orig_url": f"{site_url}{latest['orig']['url']}",
            "sha256": latest["display"]["sha256"],
        }

    for field, exp_val in expected.items():
        actual_val = ios_latest.get(field)
        if actual_val != exp_val:
            errors.append(
                f"v1/ios/latest.json mismatch for '{field}': expected {exp_val!r}, got {actual_val!r}"
            )


def _verify_app_release_asset(
    app_rel: Any,
    dist_dir: Path,
    referenced_apk_files: set[str],
    errors: list[str],
) -> None:
    if not isinstance(app_rel, dict):
        return
    apk_rel = app_rel["apk_url"].lstrip("/")
    referenced_apk_files.add(apk_rel)
    apk_file = dist_dir / apk_rel
    if not apk_file.exists():
        errors.append(f"Missing staged APK: {apk_rel}")
        return
    actual_size = apk_file.stat().st_size
    if actual_size != app_rel["size_bytes"]:
        errors.append(f"APK size mismatch for {apk_rel}")
    actual_sha = sha256_file(apk_file)
    if actual_sha != app_rel["sha256"]:
        errors.append(f"APK SHA256 mismatch for {apk_rel}")


def _load_and_validate_app_release_doc(
    app_release_path: Path,
    schema_dir: Path,
    errors: list[str],
) -> dict[str, Any] | None:
    try:
        doc = json.loads(app_release_path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"v1/app-release.json JSON parse failed: {exc}")
        return None
    app_rel_schema_path = schema_dir / "app-release.schema.json"
    if app_rel_schema_path.exists():
        app_rel_schema = json.loads(app_rel_schema_path.read_text(encoding="utf-8"))
        try:
            jsonschema.validate(doc, app_rel_schema)
        except jsonschema.ValidationError as exc:
            errors.append(f"v1/app-release.json schema validation failed: {exc.message}")
    return doc


def verify_dist(
    dist_dir: Path,
    schema_dir: Path,
    mode: str = "full",
) -> tuple[dict[str, Any], list[str], list[str]]:
    """Verify staged dist/ integrity, schemas, hashes, image decodability, size limits, and zero leaks."""
    if mode not in VALID_VERIFY_MODES:
        raise ValueError(f"Invalid verify mode {mode!r}; expected one of {VALID_VERIFY_MODES}")

    errors: list[str] = []
    warnings: list[str] = []

    if not dist_dir.exists() or not dist_dir.is_dir():
        return {}, warnings, [f"dist directory not found: {dist_dir}"]

    file_count = 0
    all_dist_files: list[str] = []
    for path in sorted(dist_dir.rglob("*")):
        if path.is_dir():
            if path.name.lower() in FORBIDDEN_DIRS:
                errors.append(f"Forbidden directory leaked into dist: {path.relative_to(dist_dir)}")
            continue
        file_count += 1
        rel = path.relative_to(dist_dir).as_posix()
        all_dist_files.append(rel)
        name_lower = path.name.lower()

        if name_lower.startswith("qa_") or "/qa/" in f"/{rel.lower()}/":
            errors.append(f"QA preview file leaked into dist: {rel}")
        if "/.cache/" in f"/{rel.lower()}/":
            errors.append(f"Build cache file leaked into dist: {rel}")
        if (
            path.suffix.lower() in FORBIDDEN_EXTS
            or name_lower in FORBIDDEN_NAMES
            or name_lower.startswith(".env.")
            or name_lower.startswith(".dev.vars")
        ):
            errors.append(f"Sensitive/private file leaked into dist: {rel}")

        size = path.stat().st_size
        if size > MAX_CF_ASSET_BYTES:
            errors.append(
                f"File exceeds Cloudflare 25 MiB static asset size limit ({size} bytes): {rel}"
            )

    if file_count > MAX_CF_FREE_FILES:
        errors.append(
            f"Staged dist file count ({file_count}) exceeds Cloudflare Workers Free 20,000 file limit"
        )
    elif file_count > WARN_CF_FREE_FILES:
        warnings.append(
            f"Staged dist file count ({file_count}) is approaching Cloudflare Workers Free 20,000 file limit"
        )

    referenced_apk_files: set[str] = set()

    if mode == "site":
        if not (dist_dir / "index.html").exists():
            errors.append("Missing required site shell file: index.html")

        app_release_path = dist_dir / "v1" / "app-release.json"
        app_rel_obj: dict[str, Any] | None = None
        if not app_release_path.exists():
            errors.append("Missing required file: v1/app-release.json")
        else:
            doc = _load_and_validate_app_release_doc(app_release_path, schema_dir, errors)
            if isinstance(doc, dict):
                app_rel_obj = doc.get("app_release")
                _verify_app_release_asset(app_rel_obj, dist_dir, referenced_apk_files, errors)

        for rel in all_dist_files:
            if (
                rel.startswith("assets/issues/")
                or rel == "v1/manifest.json"
                or rel.startswith("v1/years/")
                or rel.startswith("v1/ios/")
            ):
                errors.append(f"Content-worker file leaked into site dist: {rel}")
            elif rel.startswith("downloads/app/") and rel not in referenced_apk_files:
                errors.append(f"Orphan file in dist/downloads/app not referenced by v1/app-release.json: {rel}")

        return (
            {
                "mode": mode,
                "dist": str(dist_dir.resolve()),
                "file_count": file_count,
                "has_app_release": isinstance(app_rel_obj, dict),
                "checked_assets": len(referenced_apk_files),
            },
            warnings,
            errors,
        )

    if mode == "content":
        if not (dist_dir / "_headers").exists():
            errors.append("Missing required content headers file: _headers")
        for rel in all_dist_files:
            if (
                rel == "index.html"
                or rel == "v1/app-release.json"
                or rel.startswith("downloads/app/")
            ):
                errors.append(f"Site-worker file leaked into content dist: {rel}")

    manifest_path = dist_dir / "v1" / "manifest.json"
    ios_path = dist_dir / "v1" / "ios" / "latest.json"

    if not manifest_path.exists():
        errors.append("Missing required file: v1/manifest.json")
        return {"mode": mode, "file_count": file_count}, warnings, errors

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest_schema = json.loads((schema_dir / "manifest.schema.json").read_text(encoding="utf-8"))
    try:
        jsonschema.validate(manifest, manifest_schema)
    except jsonschema.ValidationError as exc:
        errors.append(f"manifest.json schema validation failed: {exc.message}")

    if not ios_path.exists():
        errors.append("Missing required file: v1/ios/latest.json")
    else:
        ios_latest = json.loads(ios_path.read_text(encoding="utf-8"))
        ios_schema = json.loads((schema_dir / "ios-latest.schema.json").read_text(encoding="utf-8"))
        try:
            jsonschema.validate(ios_latest, ios_schema)
        except jsonschema.ValidationError as exc:
            errors.append(f"v1/ios/latest.json schema validation failed: {exc.message}")
        _verify_ios_latest_consistency(manifest, ios_latest, errors)

    checked_paths: set[str] = set()
    referenced_year_files: set[str] = set()
    _verify_issue_assets(manifest.get("issues", []), dist_dir, checked_paths, errors)

    # Verify per-year archive JSON files and all referenced historical assets
    year_schema_path = schema_dir / "year-archive.schema.json"
    year_schema = (
        json.loads(year_schema_path.read_text(encoding="utf-8")) if year_schema_path.exists() else None
    )
    archived_year_count = 0
    for yr_entry in manifest.get("archive_years", []):
        yr_rel = yr_entry["url"].lstrip("/")
        referenced_year_files.add(yr_rel)
        yr_file = dist_dir / yr_rel
        if not yr_file.exists():
            errors.append(f"Missing staged year archive: {yr_rel}")
            continue
        archived_year_count += 1
        actual_sha = sha256_file(yr_file)
        if actual_sha != yr_entry["sha256"]:
            errors.append(
                f"Year archive SHA256 mismatch for {yr_rel}: expected {yr_entry['sha256']}, got {actual_sha}"
            )
        try:
            yr_data = json.loads(yr_file.read_text(encoding="utf-8"))
        except Exception as exc:
            errors.append(f"Year archive JSON parse failed for {yr_rel}: {exc}")
            continue
        if year_schema is not None:
            try:
                jsonschema.validate(yr_data, year_schema)
            except jsonschema.ValidationError as exc:
                errors.append(f"{yr_rel} schema validation failed: {exc.message}")
        if yr_data.get("year") != yr_entry["year"]:
            errors.append(f"Year mismatch in {yr_rel}: expected {yr_entry['year']}, got {yr_data.get('year')}")
        if len(yr_data.get("issues", [])) != yr_entry["count"]:
            errors.append(
                f"Issue count mismatch in {yr_rel}: expected {yr_entry['count']}, got {len(yr_data.get('issues', []))}"
            )
        _verify_issue_assets(yr_data.get("issues", []), dist_dir, checked_paths, errors)

    app_rel = manifest.get("app_release")
    if mode == "content":
        if app_rel is not None:
            errors.append(
                "content mode manifest.json must set app_release to null (APK downloads belong to site worker)"
            )
    else:
        _verify_app_release_asset(app_rel, dist_dir, referenced_apk_files, errors)
        app_release_path = dist_dir / "v1" / "app-release.json"
        if app_release_path.exists():
            doc = _load_and_validate_app_release_doc(app_release_path, schema_dir, errors)
            if isinstance(doc, dict) and doc.get("app_release") != app_rel:
                errors.append("v1/app-release.json app_release does not match v1/manifest.json app_release")

    # Reverse orphan scan across managed staged directories
    for rel in all_dist_files:
        if rel.startswith("assets/issues/") and rel not in checked_paths:
            errors.append(f"Orphan file in dist/assets/issues not referenced by manifest: {rel}")
        elif rel.startswith("v1/years/") and rel not in referenced_year_files:
            errors.append(f"Orphan file in dist/v1/years not referenced by manifest.archive_years: {rel}")
        elif mode == "full" and rel.startswith("downloads/app/") and rel not in referenced_apk_files:
            errors.append(f"Orphan file in dist/downloads/app not referenced by manifest.app_release: {rel}")

    return (
        {
            "mode": mode,
            "dist": str(dist_dir.resolve()),
            "file_count": file_count,
            "checked_assets": len(checked_paths),
            "issue_count": len(manifest.get("issues", [])),
            "archived_year_count": archived_year_count,
        },
        warnings,
        errors,
    )
