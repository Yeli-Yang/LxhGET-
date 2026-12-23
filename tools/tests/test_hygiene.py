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
