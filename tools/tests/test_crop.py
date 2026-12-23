import json
from pathlib import Path
import pytest

from lxh_tool.crop import SubjectBox, compute_crop, parse_subject_box

REPO_ROOT = Path(__file__).resolve().parents[2]
VECTORS_PATH = REPO_ROOT / "schema" / "crop-golden-vectors.json"


def _load_vectors():
    data = json.loads(VECTORS_PATH.read_text(encoding="utf-8"))
    return data["vectors"]


@pytest.mark.parametrize("vec", _load_vectors(), ids=lambda v: v["name"])
def test_golden_vectors(vec):
    box = SubjectBox(**vec["box"])
    res = compute_crop(
        src_w=vec["src_w"],
        src_h=vec["src_h"],
        dst_w=vec["dst_w"],
        dst_h=vec["dst_h"],
        box=box,
    )
    exp = vec["expected"]
    assert res.x == exp["x"]
    assert res.y == exp["y"]
    assert res.w == exp["w"]
    assert res.h == exp["h"]
    assert res.clipped is exp["clipped"]
    assert 0 <= res.x < vec["src_w"]
    assert 0 <= res.y < vec["src_h"]
    assert res.w >= 1 and res.x + res.w <= vec["src_w"]
    assert res.h >= 1 and res.y + res.h <= vec["src_h"]


def test_parse_subject_box_valid_and_invalid():
    box = parse_subject_box("0.25,0.15,0.5,0.6")
    assert box == SubjectBox(x=0.25, y=0.15, w=0.5, h=0.6)

    with pytest.raises(ValueError):
        parse_subject_box("0.8,0.1,0.3,0.5")  # x + w > 1.0

    with pytest.raises(ValueError):
        parse_subject_box("0.1,0.1,0.0,0.5")  # w == 0

    with pytest.raises(ValueError):
        parse_subject_box("bad")


def test_invalid_dimensions_raise():
    box = SubjectBox(0.2, 0.2, 0.5, 0.5)
    with pytest.raises(ValueError):
        compute_crop(0, 1000, 1080, 2400, box)
    with pytest.raises(ValueError):
        compute_crop(1000, 1000, 1080, 0, box)
