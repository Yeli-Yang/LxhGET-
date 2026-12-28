"""Register and remove issues inside the private working directory."""

from __future__ import annotations

from datetime import date, datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import shutil
from typing import Any
from PIL import Image, ImageOps

from lxh_tool.crop import SubjectBox
from lxh_tool.schedule import get_solar_term_by_key

ISSUE_ID_RE = re.compile(r"^[a-z0-9][a-z0-9-]{2,63}$")
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
ALLOWED_EXTS = {".jpg", ".jpeg", ".png", ".webp"}
MAX_ORIG_BYTES = 25 * 1024 * 1024  # 25 MiB Cloudflare Workers Static Assets ceiling


class ConflictError(Exception):
    """Raised when duplicate image SHA or existing issue without --revise occurs (exit 4)."""


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def register_issue(
    input_path: Path,
    issue_id: str,
    date_str: str,
    title: str,
    box: SubjectBox,
    source_credit: str,
    private_dir: Path,
    source_url: str | None = None,
    term_key: str | None = None,
    revise: bool = False,
) -> dict[str, Any]:
    if not ISSUE_ID_RE.match(issue_id):
        raise ValueError(f"Invalid issue id {issue_id!r}; expected ^[a-z0-9][a-z0-9-]{{2,63}}$")
    if not DATE_RE.match(date_str):
        raise ValueError(f"Invalid date {date_str!r}; expected YYYY-MM-DD")
    try:
        date.fromisoformat(date_str)
    except ValueError as exc:
        raise ValueError(f"Non-existent calendar date {date_str!r}") from exc
    if not title.strip():
        raise ValueError("title must not be empty")
    if not source_credit.strip():
        raise ValueError("source_credit must not be empty")
    if source_url is not None and source_url != "":
        if not source_url.startswith("https://"):
            raise ValueError("source_url must start with https://")
    else:
        source_url = None

    if not input_path.exists() or not input_path.is_file():
        raise FileNotFoundError(f"Input image not found: {input_path}")

    ext = input_path.suffix.lower()
    if ext not in ALLOWED_EXTS:
        raise ValueError(f"Unsupported image extension {ext!r}; allowed: {sorted(ALLOWED_EXTS)}")

    file_size = input_path.stat().st_size
    if file_size > MAX_ORIG_BYTES:
        raise ValueError(
            f"Input image exceeds 25 MiB limit ({file_size} bytes > {MAX_ORIG_BYTES} bytes): {input_path}"
        )

    # Verify image decodes cleanly and inspect EXIF-oriented dimensions
    with Image.open(input_path) as im:
        im.verify()
    with Image.open(input_path) as im:
        transposed = ImageOps.exif_transpose(im)
        orig_w, orig_h = transposed.size

    new_sha = sha256_file(input_path)
    issues_root = private_dir / "issues"
    issues_root.mkdir(parents=True, exist_ok=True)

    # Check duplicate image SHA across other active issues
    for meta_path in sorted(issues_root.glob("*/issue.json")):
        existing = json.loads(meta_path.read_text(encoding="utf-8"))
        if existing.get("removed"):
            continue
        if existing["id"] != issue_id and existing.get("orig_sha256") == new_sha:
            raise ConflictError(
                f"Duplicate image SHA-256 already registered under issue {existing['id']!r}"
            )

    issue_dir = issues_root / issue_id
    meta_file = issue_dir / "issue.json"
    rev = 1
    if meta_file.exists():
        if not revise:
            raise ConflictError(
                f"Issue {issue_id!r} already exists; pass --revise to update and bump rev"
            )
        prev = json.loads(meta_file.read_text(encoding="utf-8"))
        rev = int(prev.get("rev", 1)) + 1

    issue_dir.mkdir(parents=True, exist_ok=True)
    orig_filename = f"orig{ext}"
    dest_orig = issue_dir / orig_filename
    same_file = dest_orig.exists() and input_path.resolve() == dest_orig.resolve()

    if not same_file:
        tmp_orig = issue_dir / f".{orig_filename}.tmp"
        try:
            shutil.copy2(input_path, tmp_orig)
            tmp_orig.replace(dest_orig)
        except Exception:
            tmp_orig.unlink(missing_ok=True)
            raise

    tags: dict[str, str] = {}
    if term_key:
        term = get_solar_term_by_key(term_key)
        tags["term_key"] = term_key.strip().lower()
        if term:
            tags["term_name_zh"] = term["name_zh"]

    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    meta = {
        "schema_version": 1,
        "id": issue_id,
        "date": date_str,
        "title": title.strip(),
        "tags": tags,
        "rev": rev,
        "published_at": now_iso,
        "source_credit": source_credit.strip(),
        "source_url": source_url,
        "subject_box": box.to_dict(),
        "orig_filename": orig_filename,
        "orig_sha256": new_sha,
        "removed": False,
    }
    tmp_meta = issue_dir / ".issue.json.tmp"
    try:
        tmp_meta.write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        tmp_meta.replace(meta_file)
    except Exception:
        tmp_meta.unlink(missing_ok=True)
        raise

    # Clean up old orig.* files with different extensions ONLY after new image & metadata are safely committed
    for old_orig in issue_dir.glob("orig.*"):
        if old_orig.resolve() != dest_orig.resolve():
            old_orig.unlink(missing_ok=True)

    return {
        "id": issue_id,
        "rev": rev,
        "orig_path": str(dest_orig.resolve()),
        "orig_size": [orig_w, orig_h],
        "orig_sha256": new_sha,
        "meta_path": str(meta_file.resolve()),
    }


def remove_issue(issue_id: str, private_dir: Path) -> dict[str, Any]:
    if not ISSUE_ID_RE.match(issue_id):
        raise ValueError(f"Invalid issue id {issue_id!r}; expected ^[a-z0-9][a-z0-9-]{{2,63}}$")
    meta_file = private_dir / "issues" / issue_id / "issue.json"
    if not meta_file.exists():
        raise FileNotFoundError(f"Issue not found: {issue_id}")
    meta = json.loads(meta_file.read_text(encoding="utf-8"))
    meta["removed"] = True
    tmp_meta = meta_file.parent / ".issue.json.tmp"
    try:
        tmp_meta.write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        tmp_meta.replace(meta_file)
    except Exception:
        tmp_meta.unlink(missing_ok=True)
        raise
    return {"id": issue_id, "removed": True, "meta_path": str(meta_file.resolve())}
