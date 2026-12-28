from pathlib import Path
from lxh_tool.cli import run_cli


def test_hygiene_passes_clean_repo_and_rejects_secrets_and_unlisted_images(tmp_path):
    repo = tmp_path / "repo"
    (repo / "web" / "public").mkdir(parents=True)
    (repo / "web" / "public" / "favicon.svg").write_text("<svg></svg>", encoding="utf-8")
    (repo / "README.md").write_text("# Clean", encoding="utf-8")

    code, out = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code == 0, out

    # Secret keystore triggers failure
    (repo / "release.keystore").write_bytes(b"secret")
    code_sec, out_sec = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_sec == 3
    assert any("release.keystore" in e for e in out_sec["errors"])
    (repo / "release.keystore").unlink()

    # Unauthorized jpg outside allowlist triggers failure
    (repo / "web" / "public" / "official_art.jpg").write_bytes(b"\xff\xd8\xff\xd9")
    code_img, out_img = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_img == 3
    assert any("official_art.jpg" in e for e in out_img["errors"])
    (repo / "web" / "public" / "official_art.jpg").unlink()

    # QA preview file triggers failure
    (repo / "qa_sheet.png").write_bytes(b"fake")
    code_qa, out_qa = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_qa == 3
    assert any("qa_sheet.png" in e for e in out_qa["errors"])


def test_hygiene_ignores_gitignored_local_properties_but_blocks_unignored_leaks(tmp_path):
    import subprocess

    repo = tmp_path / "git_repo"
    repo.mkdir()
    subprocess.run(["git", "init", "-b", "main"], cwd=repo, check=True, capture_output=True)
    (repo / ".gitignore").write_text("local.properties\n", encoding="utf-8")
    (repo / "android").mkdir()
    (repo / "android" / "local.properties").write_text("sdk.dir=C:\\\\Sdk\n", encoding="utf-8")
    (repo / "README.md").write_text("# Clean\n", encoding="utf-8")
    subprocess.run(["git", "add", ".gitignore", "README.md"], cwd=repo, check=True, capture_output=True)

    # Gitignored local.properties must NOT fail check-hygiene
    code, out = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code == 0, out

    # Unignored secret file in working tree MUST still fail check-hygiene
    (repo / "leak.keystore").write_bytes(b"secret")
    code_leak, out_leak = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_leak == 3
    assert any("leak.keystore" in e for e in out_leak["errors"])


def test_hygiene_blocks_force_tracked_dist_and_new_secret_or_raw_formats(tmp_path):
    import subprocess

    repo = tmp_path / "git_repo_strict"
    repo.mkdir()
    subprocess.run(["git", "init", "-b", "main"], cwd=repo, check=True, capture_output=True)
    (repo / ".gitignore").write_text("dist/\nbuild/\n", encoding="utf-8")
    (repo / "README.md").write_text("# Clean\n", encoding="utf-8")
    subprocess.run(["git", "add", ".gitignore", "README.md"], cwd=repo, check=True, capture_output=True)

    # Untracked gitignored dist/orig.png is ignored normally
    (repo / "dist").mkdir()
    (repo / "dist" / "orig.png").write_bytes(b"\x89PNG\r\n\x1a\n")
    code_ok, out_ok = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_ok == 0, out_ok

    # Force-tracked dist/orig.png MUST NOT skip IGNORED_DIRS and MUST fail
    subprocess.run(["git", "add", "-f", "dist/orig.png"], cwd=repo, check=True, capture_output=True)
    code_dist, out_dist = run_cli(["check-hygiene", "--repo", str(repo)])
    assert code_dist == 3
    assert any("dist/orig.png" in e for e in out_dist["errors"])
    subprocess.run(["git", "rm", "--cached", "dist/orig.png"], cwd=repo, check=True, capture_output=True)

    # New forbidden secret/private/binary/raw-image filenames and extensions
    forbidden_samples = [
        ".dev.vars",
        ".dev.vars.local",
        "cert.pfx",
        "release.apk",
        "issue.json",
        "release.json",
        "photo.heic",
        "photo.heif",
        "scan.tiff",
        "scan.tif",
        "artwork.psd",
    ]
    for fname in forbidden_samples:
        p = repo / fname
        p.write_bytes(b"forbidden")
        code_f, out_f = run_cli(["check-hygiene", "--repo", str(repo)])
        assert code_f == 3, f"Expected {fname} to fail hygiene: {out_f}"
        assert any(fname in e for e in out_f["errors"]), f"Missing {fname} in {out_f['errors']}"
        p.unlink()
