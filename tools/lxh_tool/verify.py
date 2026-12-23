"""Hard pre-deploy verification gate for staged Cloudflare Workers Static Assets dist/."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any
import jsonschema
from PIL import Image

from lxh_tool.register import sha256_file

MAX_CF_ASSET_BYTES = 25 * 1024 * 1024  # 25 MiB Cloudflare Workers Static Assets ceiling

FORBIDDEN_EXTS = {".jks", ".keystore", ".p12", ".pem", ".key"}
FORBIDDEN_NAMES = {".env", "google-services.json", "local.properties", "release.json", "issue.json"}


def verify_dist(dist_dir: Path, schema_dir: Path) -> tuple[dict[str, Any], list[str], list[str]]:
    """Verify staged dist/ integrity, schemas, hashes, image decodability, size limits, and zero leaks."""
    errors: list[str] = []
    warnings: list[str] = []

    if not dist_dir.exists() or not dist_dir.is_dir():
        return {}, warnings, [f"dist directory not found: {dist_dir}"]

    file_count = 0
    for path in sorted(dist_dir.rglob("*")):
        if path.is_dir():
            if path.name.lower() in ("qa", "keys"):
                errors.append(f"Forbidden directory leaked into dist: {path.relative_to(dist_dir)}")
            continue
        file_count += 1
        rel = path.relative_to(dist_dir).as_posix()
        name_lower = path.name.lower()

        if name_lower.startswith("qa_") or "/qa/" in f"/{rel.lower()}/":
            errors.append(f"QA preview file leaked into dist: {rel}")
        if path.suffix.lower() in FORBIDDEN_EXTS or name_lower in FORBIDDEN_NAMES or name_lower.startswith(".env."):
            errors.append(f"Sensitive/private file leaked into dist: {rel}")

        size = path.stat().st_size
        if size > MAX_CF_ASSET_BYTES:
            errors.append(
                f"File exceeds Cloudflare 25 MiB static asset size limit ({size} bytes): {rel}"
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

    # Verify every referenced image variant exists, matches size & SHA-256, and decodes cleanly
    checked_assets = 0
    for issue in manifest.get("issues", []):
        for variant_key in ("thumb", "display", "orig"):
            var = issue.get(variant_key)
            if not isinstance(var, dict):
                continue
            rel_url = var["url"].lstrip("/")
            asset_file = dist_dir / rel_url
            if not asset_file.exists():
                errors.append(f"Missing staged asset for {issue['id']}.{variant_key}: {rel_url}")
                continue
            checked_assets += 1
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
            "checked_assets": checked_assets,
            "issue_count": len(manifest.get("issues", [])),
        },
        warnings,
        errors,
    )
