import json
from pathlib import Path
from PIL import Image

from lxh_tool.cli import run_cli
from lxh_tool.fixtures import generate_fixture

REPO_ROOT = Path(__file__).resolve().parents[2]
CLI_SCHEMA = json.loads((REPO_ROOT / "schema" / "cli-output.schema.json").read_text(encoding="utf-8"))


def test_preview_generates_qa_sheet_and_detects_clip_and_clock_overlap(tmp_path):
    import jsonschema

    private_dir = tmp_path / "private"
    raw_img = tmp_path / "raw_square.png"
    generate_fixture(raw_img, 2000, 2000, seed=1, label="Dongzhi")

    # Wide subject box near top triggers BOTH clipped (on 21:9/20:9) and clock_overlap
    code, payload = run_cli([
        "preview",
        "--input", str(raw_img),
        "--issue", "2026-12-22-dongzhi",
        "--box", "0.10,0.08,0.80,0.40",
        "--private-dir", str(private_dir),
    ])
    assert code == 0
    jsonschema.validate(payload, CLI_SCHEMA)
    assert payload["ok"] is True
    qa_sheet = Path(payload["data"]["qa_sheet_path"])
    assert qa_sheet.exists()
    assert qa_sheet.parent.name == "qa"

    with Image.open(qa_sheet) as im:
        assert im.width >= 1200
        assert im.height >= 600

    profiles = payload["data"]["profiles"]
    assert set(profiles.keys()) == {
        "android_20_9",
        "android_21_9",
        "ios_19_5_9",
        "foldable_inner",
        "tablet_landscape",
    }
    assert profiles["android_21_9"]["clipped"] is True
    assert profiles["android_20_9"]["clock_overlap"] is True
    assert any("clipped" in w for w in payload["warnings"])
    assert any("clock_overlap" in w for w in payload["warnings"])


def test_preview_clean_box_has_no_overlap_on_portrait_phones(tmp_path):
    private_dir = tmp_path / "private"
    raw_img = tmp_path / "raw_3_4.jpg"
    generate_fixture(raw_img, 1500, 2000, seed=2, label="Xiaohan")

    # Centered subject safely below top clock zone (y=0.42..0.82) and narrow enough (w=0.36)
    code, payload = run_cli([
        "preview",
        "--input", str(raw_img),
        "--issue", "2027-01-05-xiaohan",
        "--box", "0.32,0.42,0.36,0.40",
        "--private-dir", str(private_dir),
    ])
    assert code == 0
    profiles = payload["data"]["profiles"]
    assert profiles["android_20_9"]["clipped"] is False
    assert profiles["android_20_9"]["clock_overlap"] is False
    assert profiles["ios_19_5_9"]["clipped"] is False
    assert profiles["ios_19_5_9"]["clock_overlap"] is False


def test_preview_rejects_path_traversal_issue_id_and_applies_exif_transpose(tmp_path):
    private_dir = tmp_path / "private"
    raw_img = tmp_path / "exif_rot.jpg"

    # Build a 400x800 JPEG tagged with EXIF Orientation=6 (90 deg CW -> visual 800x400)
    im = Image.new("RGB", (400, 800), (40, 120, 90))
    exif = Image.Exif()
    exif[274] = 6  # Orientation = Rotate 90 CW
    im.save(raw_img, format="JPEG", exif=exif.tobytes())

    # Traversal issue id must fail with exit 2 and never write outside private_dir/issues
    code_bad, out_bad = run_cli([
        "preview",
        "--input", str(raw_img),
        "--issue", "../../escape",
        "--box", "0.2,0.2,0.5,0.5",
        "--private-dir", str(private_dir),
    ])
    assert code_bad == 2
    assert out_bad["ok"] is False
    assert not (tmp_path / "escape").exists()

    # Valid preview respects EXIF orientation -> reports 800x400
    code_ok, out_ok = run_cli([
        "preview",
        "--input", str(raw_img),
        "--issue", "2026-12-22-exiftest",
        "--box", "0.25,0.25,0.5,0.5",
        "--private-dir", str(private_dir),
    ])
    assert code_ok == 0, out_ok
    assert out_ok["data"]["orig_size"] == [800, 400]
