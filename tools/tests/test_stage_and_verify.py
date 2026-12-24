import hashlib
import json
from pathlib import Path
from PIL import Image
import jsonschema

from lxh_tool.cli import run_cli
from lxh_tool.fixtures import generate_fixture

REPO_ROOT = Path(__file__).resolve().parents[2]
MANIFEST_SCHEMA = json.loads((REPO_ROOT / "schema" / "manifest.schema.json").read_text(encoding="utf-8"))
IOS_SCHEMA = json.loads((REPO_ROOT / "schema" / "ios-latest.schema.json").read_text(encoding="utf-8"))
CLI_SCHEMA = json.loads((REPO_ROOT / "schema" / "cli-output.schema.json").read_text(encoding="utf-8"))


def _make_web_dist(tmp_path: Path) -> Path:
    web_dist = tmp_path / "web_dist"
    web_dist.mkdir(parents=True, exist_ok=True)
    (web_dist / "index.html").write_text("<!doctype html><html><body>OK</body></html>", encoding="utf-8")
    (web_dist / "_headers").write_text("/v1/*\n  Cache-Control: public, max-age=300\n", encoding="utf-8")
    return web_dist


def test_register_duplicate_sha_and_revise_flow(tmp_path):
    private_dir = tmp_path / "private"
    img1 = tmp_path / "img1.png"
    img2 = tmp_path / "img2.png"
    generate_fixture(img1, 1600, 1600, seed=10, label="Dongzhi v1")
    generate_fixture(img2, 1600, 1600, seed=11, label="Dongzhi v2")

    code, out = run_cli([
        "register",
        "--input", str(img1),
        "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22",
        "--title", "冬至",
        "--term-key", "dongzhi",
        "--box", "0.3,0.3,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert code == 0
    jsonschema.validate(out, CLI_SCHEMA)
    assert out["data"]["rev"] == 1

    # Duplicate image bytes under different issue id -> exit 4
    code_dup, out_dup = run_cli([
        "register",
        "--input", str(img1),
        "--issue", "2027-01-05-xiaohan",
        "--date", "2027-01-05",
        "--title", "小寒",
        "--box", "0.3,0.3,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert code_dup == 4
    assert out_dup["ok"] is False

    # Same issue id without --revise -> exit 4
    code_conflict, _ = run_cli([
        "register",
        "--input", str(img2),
        "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22",
        "--title", "冬至",
        "--box", "0.3,0.3,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert code_conflict == 4

    # Same issue id WITH --revise -> rev becomes 2
    code_rev, out_rev = run_cli([
        "register",
        "--input", str(img2),
        "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22",
        "--title", "冬至",
        "--term-key", "dongzhi",
        "--box", "0.25,0.3,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
        "--revise",
    ])
    assert code_rev == 0
    assert out_rev["data"]["rev"] == 2

    # Revise IN PLACE using the archived orig.png as --input (must NOT delete source before copying!)
    archived_orig = private_dir / "issues" / "2026-12-22-dongzhi" / "orig.png"
    assert archived_orig.exists()
    code_inplace, out_inplace = run_cli([
        "register",
        "--input", str(archived_orig),
        "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22",
        "--title", "冬至（微调框）",
        "--term-key", "dongzhi",
        "--box", "0.28,0.32,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
        "--revise",
    ])
    assert code_inplace == 0, out_inplace
    assert out_inplace["data"]["rev"] == 3
    assert archived_orig.exists()

    # Impossible calendar date rejected with exit 2
    code_bad_date, _ = run_cli([
        "register",
        "--input", str(img2),
        "--issue", "2026-02-30-bad",
        "--date", "2026-02-30",
        "--title", "非法日期",
        "--box", "0.3,0.3,0.4,0.4",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert code_bad_date == 2


def test_stage_variants_retention_remove_apk_and_verify(tmp_path):
    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    out_dist = tmp_path / "dist"

    # 1. Large image (3200x4000) -> display should downscale to long edge 2560
    img_large = tmp_path / "large.png"
    generate_fixture(img_large, 3200, 4000, seed=21, label="Dongzhi Large")

    # 2. Small image (1200x1200) -> display must NOT upscale beyond 1200
    img_small = tmp_path / "small.jpg"
    generate_fixture(img_small, 1200, 1200, seed=22, label="Daxue Small")

    # 3. Old image (>12 months old) -> must be pruned by rolling 12-month window
    img_old = tmp_path / "old.jpg"
    generate_fixture(img_old, 1000, 1000, seed=23, label="Old 2025")

    # 4. Removed image -> must be excluded from dist while original stays in private
    img_removed = tmp_path / "removed.jpg"
    generate_fixture(img_removed, 1000, 1000, seed=24, label="Removed")

    for args in [
        ["register", "--input", str(img_large), "--issue", "2026-12-22-dongzhi", "--date", "2026-12-22", "--title", "冬至", "--term-key", "dongzhi", "--box", "0.3,0.3,0.4,0.4", "--source-credit", "官方", "--private-dir", str(private_dir)],
        ["register", "--input", str(img_small), "--issue", "2026-12-07-daxue", "--date", "2026-12-07", "--title", "大雪", "--term-key", "daxue", "--box", "0.3,0.3,0.4,0.4", "--source-credit", "官方", "--private-dir", str(private_dir)],
        ["register", "--input", str(img_old), "--issue", "2025-11-07-lidong", "--date", "2025-11-07", "--title", "立冬", "--term-key", "lidong", "--box", "0.3,0.3,0.4,0.4", "--source-credit", "官方", "--private-dir", str(private_dir)],
        ["register", "--input", str(img_removed), "--issue", "2026-11-22-xiaoxue", "--date", "2026-11-22", "--title", "小雪", "--term-key", "xiaoxue", "--box", "0.3,0.3,0.4,0.4", "--source-credit", "官方", "--private-dir", str(private_dir)],
    ]:
        c, _ = run_cli(args)
        assert c == 0

    # Generate QA preview for dongzhi + plant private key to verify NEVER leaked
    c_prev, _ = run_cli([
        "preview", "--input", str(img_large), "--issue", "2026-12-22-dongzhi",
        "--box", "0.3,0.3,0.4,0.4", "--private-dir", str(private_dir),
    ])
    assert c_prev == 0
    (private_dir / "keys").mkdir(parents=True, exist_ok=True)
    (private_dir / "keys" / "release.keystore").write_bytes(b"SECRET_KEYSTORE")

    # Remove xiaoxue
    c_rm, _ = run_cli(["remove", "--issue", "2026-11-22-xiaoxue", "--private-dir", str(private_dir)])
    assert c_rm == 0
    assert (private_dir / "issues" / "2026-11-22-xiaoxue" / "orig.jpg").exists()

    # Add optional APK release
    rel_dir = private_dir / "releases"
    rel_dir.mkdir(parents=True, exist_ok=True)
    apk_bytes = b"PK\x03\x04FAKE_APK_BINARY_CONTENT" * 100
    (rel_dir / "lxh-1.0.0.apk").write_bytes(apk_bytes)
    (rel_dir / "release.json").write_text(json.dumps({
        "version_code": 1,
        "version_name": "1.0.0",
        "apk_filename": "lxh-1.0.0.apk",
        "min_sdk": 26,
        "notes": "Initial release",
        "published_at": "2026-12-22T08:00:00Z",
    }), encoding="utf-8")

    # Stage
    c_stage, out_stage = run_cli([
        "stage",
        "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist),
        "--private-dir", str(private_dir),
        "--out", str(out_dist),
        "--today", "2026-12-22",
    ])
    assert c_stage == 0, out_stage

    manifest = json.loads((out_dist / "v1" / "manifest.json").read_text(encoding="utf-8"))
    ios_latest = json.loads((out_dist / "v1" / "ios" / "latest.json").read_text(encoding="utf-8"))
    jsonschema.validate(manifest, MANIFEST_SCHEMA)
    jsonschema.validate(ios_latest, IOS_SCHEMA)

    # Check ordering, retention, removal
    ids = [i["id"] for i in manifest["issues"]]
    assert ids == ["2026-12-22-dongzhi", "2026-12-07-daxue"]
    assert manifest["latest_issue_id"] == "2026-12-22-dongzhi"
    assert manifest["next_expected"]["date"] == "2027-01-05"

    # Large image: orig preserved 3200x4000, display downscaled to max edge 2560, thumb <= 640
    dongzhi = manifest["issues"][0]
    assert dongzhi["orig"]["w"] == 3200 and dongzhi["orig"]["h"] == 4000
    assert max(dongzhi["display"]["w"], dongzhi["display"]["h"]) == 2560
    assert max(dongzhi["thumb"]["w"], dongzhi["thumb"]["h"]) <= 640

    # Small image: display NOT upscaled
    daxue = manifest["issues"][1]
    assert daxue["display"]["w"] == 1200 and daxue["display"]["h"] == 1200

    # APK staged with matching SHA-256
    assert manifest["app_release"]["sha256"] == hashlib.sha256(apk_bytes).hexdigest()

    # iOS latest points to absolute URLs
    assert ios_latest["issue_id"] == "2026-12-22-dongzhi"
    assert ios_latest["display_url"].startswith("https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/display.")
    assert ios_latest["orig_url"].startswith("https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/orig.")

    # Verify passes cleanly
    c_ver, out_ver = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_ver == 0, out_ver

    # Verify rejects qa_* leakage
    (out_dist / "qa_sheet.png").write_bytes(b"leak")
    c_leak, out_leak = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_leak == 3
    assert any("qa_" in e for e in out_leak["errors"])
    (out_dist / "qa_sheet.png").unlink()

    # Verify rejects tampered SHA-256
    orig_rel = dongzhi["orig"]["url"].lstrip("/")
    orig_staged = out_dist / orig_rel
    orig_backup = orig_staged.read_bytes()
    orig_staged.write_bytes(orig_backup + b"TAMPER")
    c_sha, out_sha = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_sha == 3
    assert any("sha256" in e.lower() for e in out_sha["errors"])
    orig_staged.write_bytes(orig_backup)

    # Verify rejects >25 MiB file
    oversize = out_dist / "downloads" / "huge.bin"
    oversize.parent.mkdir(parents=True, exist_ok=True)
    with oversize.open("wb") as f:
        f.seek(25 * 1024 * 1024 + 1)
        f.write(b"\x00")
    c_big, out_big = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_big == 3
    assert any("25" in e or "size" in e.lower() for e in out_big["errors"])


def test_multi_year_solar_term_archive_cache_and_verify(tmp_path):
    from lxh_tool.palette import extract_palette_from_image

    year_schema = json.loads((REPO_ROOT / "schema" / "year-archive.schema.json").read_text(encoding="utf-8"))
    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    out_dist1 = tmp_path / "dist1"
    out_dist2 = tmp_path / "dist2"

    # Quick palette check on a warm orange test image
    warm_img = tmp_path / "warm.png"
    Image.new("RGB", (120, 240), (220, 120, 40)).save(warm_img)
    with Image.open(warm_img) as im:
        pal = extract_palette_from_image(im)
    assert 0 <= pal["ambient_hue"] <= 359
    assert 0 <= pal["accent_hue"] <= 359
    assert 38 <= pal["accent_sat"] <= 82

    # Register issues across 3 solar-term years:
    # - 2027-01-05 xiaohan -> belongs to 2026 solar-term year!
    # - 2026-12-22 dongzhi -> 2026 solar-term year
    # - 2026-01-05 xiaohan -> belongs to 2025 solar-term year! (and rolling dedup drops old xiaohan from manifest.issues)
    # - 2025-12-21 dongzhi -> 2025 solar-term year
    # - 2024-02-04 lichun  -> 2024 solar-term year (>12 months old, still archived in /v1/years/2024.*.json!)
    entries = [
        ("2027-01-05-xiaohan", "2027-01-05", "小寒", "xiaohan", 31),
        ("2026-12-22-dongzhi", "2026-12-22", "冬至", "dongzhi", 32),
        ("2026-01-05-xiaohan", "2026-01-05", "小寒", "xiaohan", 33),
        ("2025-12-21-dongzhi", "2025-12-21", "冬至", "dongzhi", 34),
        ("2024-02-04-lichun", "2024-02-04", "立春", "lichun", 35),
    ]
    for iid, dstr, title, tkey, seed in entries:
        p = tmp_path / f"{iid}.png"
        generate_fixture(p, 900, 1900, seed=seed, label=iid)
        c, out = run_cli([
            "register", "--input", str(p), "--issue", iid, "--date", dstr,
            "--title", title, "--term-key", tkey, "--box", "0.25,0.3,0.5,0.4",
            "--source-credit", "官方", "--private-dir", str(private_dir),
        ])
        assert c == 0, out

    # First stage (cold variant cache)
    c1, out1 = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist1), "--today", "2027-01-05",
    ])
    assert c1 == 0, out1
    assert out1["data"]["archived_year_count"] == 3
    assert out1["data"]["cache_misses"] == 5
    assert out1["data"]["cache_hits"] == 0

    m1 = json.loads((out_dist1 / "v1" / "manifest.json").read_text(encoding="utf-8"))
    jsonschema.validate(m1, MANIFEST_SCHEMA)

    # Rolling recent feed keeps newest per term_key (2027 xiaohan + 2026 dongzhi; old 2026 xiaohan deduplicated!)
    recent_ids = [i["id"] for i in m1["issues"]]
    assert recent_ids == ["2027-01-05-xiaohan", "2026-12-22-dongzhi"]
    assert "palette" in m1["issues"][0]

    # archive_years lists 2026, 2025, 2024 descending
    years_meta = m1["archive_years"]
    assert [y["year"] for y in years_meta] == [2026, 2025, 2024]
    assert [y["count"] for y in years_meta] == [2, 2, 1]

    # Verify each year JSON matches schema & solar-term year grouping
    for ym in years_meta:
        yfile = out_dist1 / ym["url"].lstrip("/")
        assert yfile.exists()
        assert hashlib.sha256(yfile.read_bytes()).hexdigest() == ym["sha256"]
        ydata = json.loads(yfile.read_text(encoding="utf-8"))
        jsonschema.validate(ydata, year_schema)
        if ym["year"] == 2026:
            assert [i["id"] for i in ydata["issues"]] == ["2027-01-05-xiaohan", "2026-12-22-dongzhi"]
        elif ym["year"] == 2025:
            assert [i["id"] for i in ydata["issues"]] == ["2026-01-05-xiaohan", "2025-12-21-dongzhi"]
        elif ym["year"] == 2024:
            assert [i["id"] for i in ydata["issues"]] == ["2024-02-04-lichun"]

    # Second stage on a later date -> 100% cache hits AND deterministic identical historical year URLs/hashes!
    c2, out2 = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist2), "--today", "2027-01-10",
    ])
    assert c2 == 0, out2
    assert out2["data"]["cache_hits"] == 5
    assert out2["data"]["cache_misses"] == 0
    m2 = json.loads((out_dist2 / "v1" / "manifest.json").read_text(encoding="utf-8"))
    assert m2["archive_years"] == m1["archive_years"]

    # Verify passes cleanly across all archived years
    cv, outv = run_cli(["verify", "--dist", str(out_dist1), "--schema-dir", str(REPO_ROOT / "schema")])
    assert cv == 0, outv
    assert outv["data"]["checked_assets"] == 15  # 5 unique issues * 3 variants (deduplicated)

    # Verify rejects tampered year archive JSON
    y2024_path = out_dist1 / years_meta[2]["url"].lstrip("/")
    y2024_backup = y2024_path.read_bytes()
    y2024_path.write_bytes(y2024_backup + b" ")
    ctamp, out_tamp = run_cli(["verify", "--dist", str(out_dist1), "--schema-dir", str(REPO_ROOT / "schema")])
    assert ctamp == 3
    assert any("sha256" in e.lower() for e in out_tamp["errors"])
    y2024_path.write_bytes(y2024_backup)

    # Verify rejects leaked .cache directory inside dist
    leaked_cache = out_dist1 / ".cache" / "junk.txt"
    leaked_cache.parent.mkdir(parents=True, exist_ok=True)
    leaked_cache.write_text("oops", encoding="utf-8")
    ccache, out_cache = run_cli(["verify", "--dist", str(out_dist1), "--schema-dir", str(REPO_ROOT / "schema")])
    assert ccache == 3
    assert any(".cache" in e for e in out_cache["errors"])
