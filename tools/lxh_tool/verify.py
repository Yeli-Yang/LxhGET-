"""Hard pre-deploy verification gate for staged Cloudflare Workers Static Assets dist/."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any
import jsonschema
from PIL import Image

from lxh_tool.register import sha256_file

MAX_CF_ASSET_BYTES = 25 * 1024 * 1024  # 25 MiB Cloudflare Workers Static Assets ceiling
WARN_CF_FREE_FILES = 16_000
MAX_CF_FREE_FILES = 20_000

FORBIDDEN_DIRS = {"qa", "keys", ".cache"}
FORBIDDEN_EXTS = {".jks", ".keystore", ".p12", ".pem", ".key"}
FORBIDDEN_NAMES = {".env", "google-services.json", "local.properties", "release.json", "issue.json"}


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
                with Image.open(asset_file) as im:
                    w, h = im.size
                    im.load()
                if (w, h) != (var["w"], var["h"]):
                    errors.append(
                        f"Dimension mismatch for {rel_url}: expected {var['w']}x{var['h']}, got {w}x{h}"
                    )
            except Exception as exc:
                errors.append(f"Image decode failed for {rel_url}: {exc}")


def verify_dist(dist_dir: Path, schema_dir: Path) -> tuple[dict[str, Any], list[str], list[str]]:
    """Verify staged dist/ integrity, schemas, hashes, image decodability, size limits, and zero leaks."""
    errors: list[str] = []
    warnings: list[str] = []

    if not dist_dir.exists() or not dist_dir.is_dir():
        return {}, warnings, [f"dist directory not found: {dist_dir}"]

    file_count = 0
    for path in sorted(dist_dir.rglob("*")):
        if path.is_dir():
            if path.name.lower() in FORBIDDEN_DIRS:
                errors.append(f"Forbidden directory leaked into dist: {path.relative_to(dist_dir)}")
            continue
        file_count += 1
        rel = path.relative_to(dist_dir).as_posix()
        name_lower = path.name.lower()

        if name_lower.startswith("qa_") or "/qa/" in f"/{rel.lower()}/":
            errors.append(f"QA preview file leaked into dist: {rel}")
        if "/.cache/" in f"/{rel.lower()}/":
            errors.append(f"Build cache file leaked into dist: {rel}")
        if path.suffix.lower() in FORBIDDEN_EXTS or name_lower in FORBIDDEN_NAMES or name_lower.startswith(".env."):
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

    manifest_path = dist_dir / "v1" / "manifest.json"
    ios_path = dist_dir / "v1" / "ios" / "latest.json"

    if not manifest_path.exists():
        errors.append("Missing required file: v1/manifest.json")
        return {"file_count": file_count}, warnings, errors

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

    checked_paths: set[str] = set()
    _verify_issue_assets(manifest.get("issues", []), dist_dir, checked_paths, errors)

    # Verify per-year archive JSON files and all referenced historical assets
    year_schema_path = schema_dir / "year-archive.schema.json"
    year_schema = (
        json.loads(year_schema_path.read_text(encoding="utf-8")) if year_schema_path.exists() else None
    )
    archived_year_count = 0
    for yr_entry in manifest.get("archive_years", []):
        yr_rel = yr_entry["url"].lstrip("/")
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

    # Verify optional APK release
    app_rel = manifest.get("app_release")
    if isinstance(app_rel, dict):
        apk_rel = app_rel["apk_url"].lstrip("/")
        apk_file = dist_dir / apk_rel
        if not apk_file.exists():
            errors.append(f"Missing staged APK: {apk_rel}")
        else:
            actual_size = apk_file.stat().st_size
            if actual_size != app_rel["size_bytes"]:
                errors.append(f"APK size mismatch for {apk_rel}")
            actual_sha = sha256_file(apk_file)
            if actual_sha != app_rel["sha256"]:
                errors.append(f"APK SHA256 mismatch for {apk_rel}")

    return (
        {
            "dist": str(dist_dir.resolve()),
            "file_count": file_count,
            "checked_assets": len(checked_paths),
            "issue_count": len(manifest.get("issues", [])),
            "archived_year_count": archived_year_count,
        },
        warnings,
        errors,
    )
