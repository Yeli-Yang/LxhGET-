"""Public repository hygiene scanner: whitelist-only images, zero secrets/keys/qa leaks."""

from __future__ import annotations

from pathlib import Path
import subprocess
from typing import Any

IGNORED_DIRS = {
    ".git",
    ".venv",
    "node_modules",
    "dist",
    ".gradle",
    "build",
    ".pytest_cache",
    "__pycache__",
    ".wrangler",
    ".superpowers",
}

FORBIDDEN_EXTS = {".jks", ".keystore", ".p12", ".pfx", ".pem", ".key", ".apk"}
FORBIDDEN_FILENAMES = {
    ".env",
    ".dev.vars",
    "google-services.json",
    "local.properties",
    "issue.json",
    "release.json",
}

IMAGE_EXTS = {
    ".jpg",
    ".jpeg",
    ".png",
    ".webp",
    ".gif",
    ".bmp",
    ".ico",
    ".avif",
    ".svg",
    ".heic",
    ".heif",
    ".tiff",
    ".tif",
    ".psd",
}

# Strict allowlist of public repo image paths (SVG icons only; zero raster artwork)
ALLOWED_IMAGE_PREFIXES = (
    "web/public/",
)
ALLOWED_IMAGE_EXTS_IN_PREFIX = {".svg"}


def _collect_repo_files(repo_root: Path) -> list[Path]:
    """Use git ls-files (tracked + unignored untracked) when inside a Git repo, else rglob."""
    if (repo_root / ".git").exists():
        try:
            tracked = subprocess.run(
                ["git", "ls-files", "-z"],
                cwd=repo_root,
                check=True,
                capture_output=True,
            ).stdout
            untracked = subprocess.run(
                ["git", "ls-files", "--others", "--exclude-standard", "-z"],
                cwd=repo_root,
                check=True,
                capture_output=True,
            ).stdout
            rel_names = {
                raw.decode("utf-8", errors="replace")
                for raw in (tracked + untracked).split(b"\x00")
                if raw
            }
            files = []
            for rel_s in sorted(rel_names):
                p = repo_root / rel_s
                if p.exists() and p.is_file():
                    files.append(p)
            return files
        except (OSError, subprocess.CalledProcessError):
            pass

    files = []
    for path in sorted(repo_root.rglob("*")):
        rel = path.relative_to(repo_root)
        if any(part in IGNORED_DIRS for part in rel.parts):
            continue
        if path.is_file():
            files.append(path)
    return files


def check_repo_hygiene(repo_root: Path) -> tuple[dict[str, Any], list[str], list[str]]:
    """Scan repo_root for secrets, keystores, QA previews, or non-allowlisted image files."""
    errors: list[str] = []
    warnings: list[str] = []
    scanned = 0

    if not repo_root.exists() or not repo_root.is_dir():
        return {}, warnings, [f"Repository root not found: {repo_root}"]

    for path in _collect_repo_files(repo_root):
        rel = path.relative_to(repo_root)

        scanned += 1
        rel_posix = rel.as_posix()
        name_lower = path.name.lower()
        ext_lower = path.suffix.lower()

        if any(part.lower() == "qa" for part in rel.parts[:-1]) or name_lower.startswith("qa_"):
            errors.append(f"Forbidden QA preview file in public repo: {rel_posix}")
            continue

        if (
            ext_lower in FORBIDDEN_EXTS
            or name_lower in FORBIDDEN_FILENAMES
            or name_lower.startswith(".env.")
            or name_lower.startswith(".dev.vars")
        ):
            errors.append(f"Forbidden secret/key/env/private file in public repo: {rel_posix}")
            continue

        if ext_lower in IMAGE_EXTS:
            allowed = (
                any(rel_posix.startswith(prefix) for prefix in ALLOWED_IMAGE_PREFIXES)
                and ext_lower in ALLOWED_IMAGE_EXTS_IN_PREFIX
            )
            if not allowed:
                errors.append(
                    f"Non-allowlisted image file in public repo (only SVG under web/public/ allowed): {rel_posix}"
                )

    return {"repo": str(repo_root.resolve()), "scanned_files": scanned}, warnings, errors
