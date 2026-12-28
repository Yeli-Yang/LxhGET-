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

    # APK staged with content-hashed filename and matching SHA-256
    apk_sha = hashlib.sha256(apk_bytes).hexdigest()
    assert manifest["app_release"]["sha256"] == apk_sha
    assert manifest["app_release"]["apk_url"] == f"/downloads/app/lxh-1.0.0.{apk_sha[:8]}.apk"
    assert (out_dist / "downloads" / "app" / f"lxh-1.0.0.{apk_sha[:8]}.apk").exists()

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


def test_exif_transpose_icc_passthrough_and_apk_hash_dedup(tmp_path):
    from PIL import ImageCms

    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    out_dist = tmp_path / "dist"

    # Build a 400x800 JPEG with EXIF Orientation=6 (visual 800x400) and embedded ICC profile
    srgb_profile = ImageCms.ImageCmsProfile(ImageCms.createProfile("sRGB")).tobytes()
    raw_jpg = tmp_path / "rotated_icc.jpg"
    im = Image.new("RGB", (400, 800), (190, 90, 60))
    exif = Image.Exif()
    exif[274] = 6
    im.save(raw_jpg, format="JPEG", exif=exif.tobytes(), icc_profile=srgb_profile)

    c_reg, out_reg = run_cli([
        "register",
        "--input", str(raw_jpg),
        "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22",
        "--title", "冬至",
        "--term-key", "dongzhi",
        "--box", "0.25,0.25,0.5,0.5",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert c_reg == 0, out_reg
    assert out_reg["data"]["orig_size"] == [800, 400]

    # Pre-hashed APK filename must NOT double-append hash
    rel_dir = private_dir / "releases"
    rel_dir.mkdir(parents=True, exist_ok=True)
    apk_bytes = b"PK\x03\x04ALREADY_HASHED_APK" * 64
    apk_sha = hashlib.sha256(apk_bytes).hexdigest()
    prehashed_name = f"lxh-1.2.0.{apk_sha[:8]}.apk"
    (rel_dir / prehashed_name).write_bytes(apk_bytes)
    (rel_dir / "release.json").write_text(json.dumps({
        "version_code": 3,
        "version_name": "1.2.0",
        "apk_filename": prehashed_name,
        "min_sdk": 26,
        "notes": "Prehashed",
    }), encoding="utf-8")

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
    assert manifest["app_release"]["apk_url"] == f"/downloads/app/{prehashed_name}"

    issue = manifest["issues"][0]
    assert (issue["orig"]["w"], issue["orig"]["h"]) == (800, 400)
    assert (issue["display"]["w"], issue["display"]["h"]) == (800, 400)
    assert (issue["thumb"]["w"], issue["thumb"]["h"]) == (640, 320)

    # Display JPEG and Thumb WebP both preserve ICC profile and have transposed pixel geometry
    with Image.open(out_dist / issue["display"]["url"].lstrip("/")) as disp_im:
        assert disp_im.size == (800, 400)
        assert disp_im.info.get("icc_profile") == srgb_profile
    with Image.open(out_dist / issue["thumb"]["url"].lstrip("/")) as thumb_im:
        assert thumb_im.size == (640, 320)
        assert thumb_im.info.get("icc_profile") == srgb_profile

    # Verify passes cleanly even when orig retains EXIF rotation tag
    c_ver, out_ver = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_ver == 0, out_ver


def test_register_guards_size_traversal_and_atomic_extension_switch(tmp_path):
    private_dir = tmp_path / "private"

    # Reject >25 MiB image at register entry
    huge_png = tmp_path / "huge.png"
    with huge_png.open("wb") as f:
        f.seek(25 * 1024 * 1024 + 10)
        f.write(b"\x00")
    c_big, out_big = run_cli([
        "register",
        "--input", str(huge_png),
        "--issue", "2026-12-22-huge",
        "--date", "2026-12-22",
        "--title", "超大图",
        "--box", "0.2,0.2,0.5,0.5",
        "--source-credit", "官方",
        "--private-dir", str(private_dir),
    ])
    assert c_big == 2
    assert any("25" in e for e in out_big["errors"])

    # Reject path traversal on remove
    c_rm_bad, out_rm_bad = run_cli([
        "remove", "--issue", "../escape", "--private-dir", str(private_dir)
    ])
    assert c_rm_bad == 2
    assert out_rm_bad["ok"] is False

    # Atomic revise switching extension (.png -> .jpg) leaves no .tmp and cleans old .png
    img_png = tmp_path / "v1.png"
    img_jpg = tmp_path / "v2.jpg"
    generate_fixture(img_png, 800, 800, seed=41, label="v1")
    generate_fixture(img_jpg, 800, 800, seed=42, label="v2")
    assert run_cli([
        "register", "--input", str(img_png), "--issue", "2026-12-22-ext",
        "--date", "2026-12-22", "--title", "冬至", "--box", "0.2,0.2,0.5,0.5",
        "--source-credit", "官方", "--private-dir", str(private_dir),
    ])[0] == 0
    assert (private_dir / "issues" / "2026-12-22-ext" / "orig.png").exists()

    assert run_cli([
        "register", "--input", str(img_jpg), "--issue", "2026-12-22-ext",
        "--date", "2026-12-22", "--title", "冬至", "--box", "0.2,0.2,0.5,0.5",
        "--source-credit", "官方", "--private-dir", str(private_dir), "--revise",
    ])[0] == 0
    issue_dir = private_dir / "issues" / "2026-12-22-ext"
    assert (issue_dir / "orig.jpg").exists()
    assert not (issue_dir / "orig.png").exists()
    assert not list(issue_dir.glob("*.tmp"))


def test_stage_guards_tampered_orig_unsafe_apk_and_dangerous_out_dist(tmp_path):
    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    out_dist = tmp_path / "dist"

    img = tmp_path / "clean.png"
    generate_fixture(img, 800, 800, seed=51, label="Clean")
    assert run_cli([
        "register", "--input", str(img), "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22", "--title", "冬至", "--term-key", "dongzhi",
        "--box", "0.2,0.2,0.5,0.5", "--source-credit", "官方", "--private-dir", str(private_dir),
    ])[0] == 0

    # 1. Dangerous out_dist guardrails: contains .git / issues / keys / src or equals private_dir
    for marker in (".git", "issues", "keys", "src"):
        danger_dir = tmp_path / f"danger_{marker.lstrip('.')}"
        (danger_dir / marker).mkdir(parents=True)
        sentinel = danger_dir / marker / "keep.txt"
        sentinel.write_text("do not delete", encoding="utf-8")
        c_d, out_d = run_cli([
            "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
            "--web-dist", str(web_dist), "--private-dir", str(private_dir),
            "--out", str(danger_dir), "--today", "2026-12-22",
        ])
        assert c_d == 2, out_d
        assert sentinel.exists(), f"Guardrail failed to protect {danger_dir}"

    c_priv, _ = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(private_dir), "--today", "2026-12-22",
    ])
    assert c_priv == 2
    assert (private_dir / "issues" / "2026-12-22-dongzhi" / "issue.json").exists()

    # 2. Unsafe apk_filename in release.json (path traversal) rejected
    rel_dir = private_dir / "releases"
    rel_dir.mkdir(parents=True, exist_ok=True)
    (rel_dir / "release.json").write_text(json.dumps({
        "version_code": 1,
        "version_name": "1.0.0",
        "apk_filename": "../evil.apk",
        "min_sdk": 26,
        "notes": "bad",
    }), encoding="utf-8")
    c_apk, out_apk = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist), "--today", "2026-12-22",
    ])
    assert c_apk == 2
    assert any("apk_filename" in e for e in out_apk["errors"])
    (rel_dir / "release.json").unlink()

    # 3. Tampered orig on disk vs issue.json orig_sha256 rejected
    orig_disk = private_dir / "issues" / "2026-12-22-dongzhi" / "orig.png"
    orig_backup = orig_disk.read_bytes()
    orig_disk.write_bytes(orig_backup + b"CORRUPT")
    c_sha, out_sha = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist), "--today", "2026-12-22",
    ])
    assert c_sha == 2
    assert any("sha-256" in e.lower() for e in out_sha["errors"])
    orig_disk.write_bytes(orig_backup)

    # 4. Invalid issue.json rejected by issue-meta.schema.json
    meta_file = private_dir / "issues" / "2026-12-22-dongzhi" / "issue.json"
    meta_data = json.loads(meta_file.read_text(encoding="utf-8"))
    meta_data["unexpected_field"] = "boom"
    meta_file.write_text(json.dumps(meta_data), encoding="utf-8")
    c_schema, out_schema = run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist), "--today", "2026-12-22",
    ])
    assert c_schema == 3, out_schema


def test_verify_checks_ios_latest_consistency_and_reverse_orphans(tmp_path):
    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    out_dist = tmp_path / "dist"

    img = tmp_path / "sample.png"
    generate_fixture(img, 900, 1200, seed=61, label="Dongzhi")
    assert run_cli([
        "register", "--input", str(img), "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22", "--title", "冬至", "--term-key", "dongzhi",
        "--box", "0.25,0.25,0.5,0.5", "--source-credit", "官方", "--private-dir", str(private_dir),
    ])[0] == 0

    assert run_cli([
        "stage", "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(out_dist), "--today", "2026-12-22",
    ])[0] == 0

    assert run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])[0] == 0

    # 1. Tamper v1/ios/latest.json while keeping valid schema -> verify MUST reject mismatch
    ios_path = out_dist / "v1" / "ios" / "latest.json"
    ios_backup = ios_path.read_text(encoding="utf-8")
    ios_bad = json.loads(ios_backup)
    ios_bad["title"] = "错误标题"
    ios_bad["sha256"] = "0" * 64
    ios_path.write_text(json.dumps(ios_bad, ensure_ascii=False), encoding="utf-8")
    c_ios, out_ios = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
    assert c_ios == 3
    assert any("latest.json" in e and "title" in e for e in out_ios["errors"])
    assert any("latest.json" in e and "sha256" in e for e in out_ios["errors"])
    ios_path.write_text(ios_backup, encoding="utf-8")

    # 2. Reverse orphan scan under dist/assets/issues/, dist/v1/years/, dist/downloads/app/
    orphans = [
        out_dist / "assets" / "issues" / "2020-01-01-orphan" / "display.deadbeef.jpg",
        out_dist / "v1" / "years" / "1999.deadbeef.json",
        out_dist / "downloads" / "app" / "stray-1.0.0.apk",
    ]
    for orphan in orphans:
        orphan.parent.mkdir(parents=True, exist_ok=True)
        orphan.write_bytes(b"orphan")
        c_orp, out_orp = run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])
        assert c_orp == 3, f"Expected orphan {orphan} to fail verify"
        assert any("orphan" in e.lower() for e in out_orp["errors"]), out_orp["errors"]
        orphan.unlink()

    # Clean again after removing orphans
    assert run_cli(["verify", "--dist", str(out_dist), "--schema-dir", str(REPO_ROOT / "schema")])[0] == 0


def test_split_site_and_content_modes_stage_and_verify(tmp_path):
    private_dir = tmp_path / "private"
    web_dist = _make_web_dist(tmp_path)
    site_dist = tmp_path / "dist_site"
    content_dist = tmp_path / "dist_content"
    full_dist = tmp_path / "dist_full"

    # Seed one registered issue AND one signed APK release
    img = tmp_path / "sample.png"
    generate_fixture(img, 1000, 1200, seed=77, label="Split Mode")
    assert run_cli([
        "register", "--input", str(img), "--issue", "2026-12-22-dongzhi",
        "--date", "2026-12-22", "--title", "冬至", "--term-key", "dongzhi",
        "--box", "0.25,0.25,0.5,0.5", "--source-credit", "官方", "--private-dir", str(private_dir),
    ])[0] == 0

    rel_dir = private_dir / "releases"
    rel_dir.mkdir(parents=True, exist_ok=True)
    apk_bytes = b"PK\x03\x04fake-signed-apk-v122"
    (rel_dir / "lxh-wallpaper-1.2.2.apk").write_bytes(apk_bytes)
    (rel_dir / "release.json").write_text(json.dumps({
        "version_code": 5,
        "version_name": "1.2.2",
        "apk_filename": "lxh-wallpaper-1.2.2.apk",
        "min_sdk": 26,
        "notes": "双 Worker 路径分治",
        "published_at": "2026-12-28T08:00:00Z",
    }), encoding="utf-8")

    # 1. Site mode: stages web shell + APK + v1/app-release.json, NO issues/manifests
    c_site, out_site = run_cli([
        "stage", "--mode", "site",
        "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(site_dist), "--today", "2026-12-28",
    ])
    assert c_site == 0, out_site
    assert out_site["data"]["mode"] == "site"
    assert out_site["data"]["has_app_release"] is True
    assert (site_dist / "index.html").exists()
    assert (site_dist / "v1" / "app-release.json").exists()
    assert not (site_dist / "v1" / "manifest.json").exists()
    assert not (site_dist / "assets" / "issues").exists()

    app_rel_schema = json.loads((REPO_ROOT / "schema" / "app-release.schema.json").read_text(encoding="utf-8"))
    app_rel_doc = json.loads((site_dist / "v1" / "app-release.json").read_text(encoding="utf-8"))
    jsonschema.validate(app_rel_doc, app_rel_schema)
    assert app_rel_doc["app_release"]["version_name"] == "1.2.2"
    assert app_rel_doc["app_release"]["sha256"] == hashlib.sha256(apk_bytes).hexdigest()

    c_vsite, out_vsite = run_cli([
        "verify", "--mode", "site", "--dist", str(site_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])
    assert c_vsite == 0, out_vsite

    # Site mode rejects leaked content manifest
    (site_dist / "v1" / "manifest.json").write_text("{}", encoding="utf-8")
    c_vsite_bad, out_vsite_bad = run_cli([
        "verify", "--mode", "site", "--dist", str(site_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])
    assert c_vsite_bad == 3
    assert any("leaked into site dist" in e for e in out_vsite_bad["errors"])
    (site_dist / "v1" / "manifest.json").unlink()

    # Site mode requires --web-dist
    c_no_web, _ = run_cli([
        "stage", "--mode", "site",
        "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--private-dir", str(private_dir), "--out", str(tmp_path / "no_web"),
    ])
    assert c_no_web == 2

    # 2. Content mode: does NOT require --web-dist, ignores releases/, emits _headers + manifest(app_release=null)
    c_cont, out_cont = run_cli([
        "stage", "--mode", "content",
        "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--private-dir", str(private_dir),
        "--out", str(content_dist), "--today", "2026-12-28",
    ])
    assert c_cont == 0, out_cont
    assert out_cont["data"]["mode"] == "content"
    assert out_cont["data"]["has_app_release"] is False
    assert (content_dist / "_headers").exists()
    assert (content_dist / "v1" / "manifest.json").exists()
    assert (content_dist / "v1" / "ios" / "latest.json").exists()
    assert not (content_dist / "index.html").exists()
    assert not (content_dist / "v1" / "app-release.json").exists()
    assert not (content_dist / "downloads").exists()

    cont_manifest = json.loads((content_dist / "v1" / "manifest.json").read_text(encoding="utf-8"))
    assert cont_manifest["app_release"] is None

    c_vcont, out_vcont = run_cli([
        "verify", "--mode", "content", "--dist", str(content_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])
    assert c_vcont == 0, out_vcont

    # Content mode rejects leaked index.html
    (content_dist / "index.html").write_text("<html></html>", encoding="utf-8")
    c_vcont_bad, out_vcont_bad = run_cli([
        "verify", "--mode", "content", "--dist", str(content_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])
    assert c_vcont_bad == 3
    assert any("leaked into content dist" in e for e in out_vcont_bad["errors"])
    (content_dist / "index.html").unlink()

    # 3. Full mode writes both manifest.json and v1/app-release.json consistently and catches drift
    assert run_cli([
        "stage", "--mode", "full",
        "--config", str(REPO_ROOT / "config" / "project.config.json"),
        "--web-dist", str(web_dist), "--private-dir", str(private_dir),
        "--out", str(full_dist), "--today", "2026-12-28",
    ])[0] == 0
    assert (full_dist / "v1" / "app-release.json").exists()
    assert run_cli([
        "verify", "--mode", "full", "--dist", str(full_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])[0] == 0

    tampered = json.loads((full_dist / "v1" / "app-release.json").read_text(encoding="utf-8"))
    tampered["app_release"] = None
    (full_dist / "v1" / "app-release.json").write_text(json.dumps(tampered), encoding="utf-8")
    c_drift, out_drift = run_cli([
        "verify", "--mode", "full", "--dist", str(full_dist), "--schema-dir", str(REPO_ROOT / "schema"),
    ])
    assert c_drift == 3
    assert any("app-release.json" in e for e in out_drift["errors"])
