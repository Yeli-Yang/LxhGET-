from datetime import date
import pytest

from lxh_tool.schedule import (
    compute_next_expected,
    current_solar_term_year,
    get_solar_term_by_key,
    solar_term_year_for_issue,
)


def test_next_expected_cross_year_dongzhi_to_xiaohan():
    # On 2026-12-22 (Dongzhi already published), next expected should be 2027-01-05 Xiaohan
    nxt = compute_next_expected("solar_terms", from_date=date(2026, 12, 23))
    assert nxt is not None
    assert nxt["date"] == "2027-01-05"
    assert nxt["label"] == "小寒"
    # Window starts 1 day before at 08:00 CST (00:00 UTC), ends 2 days after at 23:00 CST (15:00 UTC)
    assert nxt["window_start"] == "2027-01-04T00:00:00Z"
    assert nxt["window_end"] == "2027-01-07T15:00:00Z"


def test_next_expected_on_term_day_returns_current_if_not_yet_published():
    # On 2026-12-22 itself with no issue yet on that date, returns 2026-12-22 Dongzhi
    nxt = compute_next_expected("solar_terms", from_date=date(2026, 12, 22))
    assert nxt is not None
    assert nxt["date"] == "2026-12-22"
    assert nxt["label"] == "冬至"


def test_next_expected_skips_already_published_latest_date():
    # Even on 2026-12-22, if latest published issue already has date=2026-12-22, advance to 2027-01-05
    nxt = compute_next_expected(
        "solar_terms",
        from_date=date(2026, 12, 22),
        latest_issue_date=date(2026, 12, 22),
    )
    assert nxt is not None
    assert nxt["date"] == "2027-01-05"
    assert nxt["label"] == "小寒"


def test_next_expected_cadence_none_returns_none():
    assert compute_next_expected("none", from_date=date(2026, 12, 22)) is None


def test_next_expected_covers_2025_to_2045():
    first = compute_next_expected("solar_terms", from_date=date(2025, 1, 1))
    assert first is not None and first["date"] == "2025-01-05"
    last = compute_next_expected("solar_terms", from_date=date(2040, 12, 15))
    assert last is not None and last["date"] == "2040-12-21"
    future = compute_next_expected("solar_terms", from_date=date(2045, 1, 1))
    assert future is not None and future["date"] == "2045-01-05"


def test_solar_term_lookup():
    term = get_solar_term_by_key("dongzhi")
    assert term is not None
    assert term["name_zh"] == "冬至"
    assert get_solar_term_by_key("nonexistent") is None


def test_next_expected_keeps_delayed_term_while_inside_window():
    # On 2026-12-23 (term_date + 1, still inside Dongzhi's [Dec 21 08:00 CST, Dec 24 23:00 CST] window),
    # if latest published issue is still Daxue (2026-12-07), keep Dongzhi active instead of jumping to Jan 5!
    nxt = compute_next_expected(
        "solar_terms",
        from_date=date(2026, 12, 23),
        latest_issue_date=date(2026, 12, 7),
    )
    assert nxt is not None
    assert nxt["date"] == "2026-12-22"
    assert nxt["label"] == "冬至"

    # Once past window end (2026-12-25), advance cleanly to 2027-01-05 Xiaohan
    after_win = compute_next_expected(
        "solar_terms",
        from_date=date(2026, 12, 25),
        latest_issue_date=date(2026, 12, 7),
    )
    assert after_win is not None
    assert after_win["date"] == "2027-01-05"


def test_solar_term_year_boundaries_lichun_to_next_dahan():
    # Official Luo Xiaohei series year runs Lichun (Feb) -> next Jan Dahan
    assert solar_term_year_for_issue(date(2026, 2, 4), "lichun") == 2026
    assert solar_term_year_for_issue(date(2026, 12, 22), "dongzhi") == 2026
    assert solar_term_year_for_issue(date(2027, 1, 5), "xiaohan") == 2026
    assert solar_term_year_for_issue(date(2027, 1, 20), "dahan") == 2026
    assert solar_term_year_for_issue(date(2027, 2, 4), "lichun") == 2027

    # Fallback without term_key uses exact CST Lichun boundary
    assert solar_term_year_for_issue(date(2027, 2, 3), None) == 2026
    assert solar_term_year_for_issue(date(2027, 2, 4), None) == 2027

    # Calendar year grouping mode keeps literal Gregorian year
    assert solar_term_year_for_issue(date(2027, 1, 5), "xiaohan", grouping="calendar_year") == 2027

    # Current solar-term year helper
    assert current_solar_term_year(date(2026, 12, 25)) == 2026
    assert current_solar_term_year(date(2027, 1, 25)) == 2026
    assert current_solar_term_year(date(2027, 2, 4)) == 2027
