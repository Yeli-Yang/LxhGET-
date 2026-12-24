"""Astronomical 24 Solar Terms schedule calculation (UTC+8 China Standard Time)."""

from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
import math
from typing import Any

CST = timezone(timedelta(hours=8))

# Ordered by Gregorian calendar year (01 Xiaohan in Jan -> 24 Dongzhi in Dec)
# Each tuple: (term_key, name_zh, target_apparent_solar_longitude_deg, approx_month, approx_day)
SOLAR_TERMS: tuple[tuple[str, str, float, int, int], ...] = (
    ("xiaohan", "小寒", 285.0, 1, 5),
    ("dahan", "大寒", 300.0, 1, 20),
    ("lichun", "立春", 315.0, 2, 4),
    ("yushui", "雨水", 330.0, 2, 19),
    ("jingzhe", "惊蛰", 345.0, 3, 5),
    ("chunfen", "春分", 0.0, 3, 20),
    ("qingming", "清明", 15.0, 4, 5),
    ("guyu", "谷雨", 30.0, 4, 20),
    ("lixia", "立夏", 45.0, 5, 5),
    ("xiaoman", "小满", 60.0, 5, 21),
    ("mangzhong", "芒种", 75.0, 6, 5),
    ("xiazhi", "夏至", 90.0, 6, 21),
    ("xiaoshu", "小暑", 105.0, 7, 7),
    ("dashu", "大暑", 120.0, 7, 23),
    ("liqiu", "立秋", 135.0, 8, 7),
    ("chushu", "处暑", 150.0, 8, 23),
    ("bailu", "白露", 165.0, 9, 7),
    ("qiufen", "秋分", 180.0, 9, 23),
    ("hanlu", "寒露", 195.0, 10, 8),
    ("shuangjiang", "霜降", 210.0, 10, 23),
    ("lidong", "立冬", 225.0, 11, 7),
    ("xiaoxue", "小雪", 240.0, 11, 22),
    ("daxue", "大雪", 255.0, 12, 7),
    ("dongzhi", "冬至", 270.0, 12, 22),
)

_TERM_BY_KEY: dict[str, dict[str, Any]] = {
    key: {"key": key, "name_zh": name_zh, "longitude": lon, "index": idx + 1}
    for idx, (key, name_zh, lon, _, _) in enumerate(SOLAR_TERMS)
}

_J2000_UTC = datetime(2000, 1, 1, 12, 0, 0, tzinfo=timezone.utc)


def get_solar_term_by_key(term_key: str) -> dict[str, Any] | None:
    return _TERM_BY_KEY.get(term_key.strip().lower())


def _lichun_cst_date(year: int) -> date:
    """Return exact Beijing (CST) calendar date of Lichun for a Gregorian year."""
    dt_utc = _solve_term_utc(year, 315.0, 2, 4)
    return dt_utc.astimezone(CST).date()


def current_solar_term_year(today_cst: date | None = None) -> int:
    """Return the active official solar-term series year (Lichun -> next year's Dahan)."""
    anchor = today_cst or datetime.now(CST).date()
    if anchor < _lichun_cst_date(anchor.year):
        return anchor.year - 1
    return anchor.year


def solar_term_year_for_issue(
    issue_date: date,
    term_key: str | None = None,
    grouping: str = "solar_term_year",
) -> int:
    """Classify an issue into its official solar-term series year (or Gregorian year)."""
    if grouping == "calendar_year":
        return issue_date.year
    norm_key = term_key.strip().lower() if isinstance(term_key, str) else ""
    if norm_key in ("xiaohan", "dahan"):
        return issue_date.year - 1
    if norm_key and norm_key in _TERM_BY_KEY:
        return issue_date.year
    return issue_date.year - 1 if issue_date < _lichun_cst_date(issue_date.year) else issue_date.year


def _apparent_solar_longitude_deg(dt_utc: datetime) -> float:
    """Jean Meeus low-precision apparent solar ecliptic longitude (~0.01 deg accuracy)."""
    days = (dt_utc - _J2000_UTC).total_seconds() / 86400.0
    t = days / 36525.0  # Julian centuries since J2000.0

    l0 = (280.46646 + 36000.76983 * t + 0.0003032 * t * t) % 360.0
    m = (357.52911 + 35999.05029 * t - 0.0001537 * t * t) % 360.0
    m_rad = math.radians(m)

    c = (
        (1.914602 - 0.004817 * t - 0.000014 * t * t) * math.sin(m_rad)
        + (0.019993 - 0.000101 * t) * math.sin(2.0 * m_rad)
        + 0.000289 * math.sin(3.0 * m_rad)
    )
    true_lon = l0 + c
    omega = 125.04 - 1934.136 * t
    apparent = true_lon - 0.00569 - 0.00478 * math.sin(math.radians(omega))
    return apparent % 360.0


def _angular_diff_deg(current: float, target: float) -> float:
    diff = (target - current + 180.0) % 360.0 - 180.0
    return diff


def _solve_term_utc(year: int, target_lon: float, approx_month: int, approx_day: int) -> datetime:
    """Newton-style iteration to find UTC instant when Sun reaches target_lon."""
    # ~1 day = 0.9856 deg solar motion; converges to < 1 second in 5 iterations
    dt = datetime(year, approx_month, approx_day, 12, 0, 0, tzinfo=timezone.utc)
    for _ in range(8):
        lon = _apparent_solar_longitude_deg(dt)
        diff = _angular_diff_deg(lon, target_lon)
        if abs(diff) < 1e-6:
            break
        dt += timedelta(days=diff / 0.985647)
    return dt


def solar_terms_for_year(year: int) -> list[dict[str, Any]]:
    """Return all 24 solar terms for a Gregorian year with exact CST dates."""
    entries: list[dict[str, Any]] = []
    for idx, (key, name_zh, target_lon, approx_month, approx_day) in enumerate(SOLAR_TERMS):
        dt_utc = _solve_term_utc(year, target_lon, approx_month, approx_day)
        dt_cst = dt_utc.astimezone(CST)
        term_date = dt_cst.date()
        # Window: [term_date - 1d 08:00 CST, term_date + 2d 23:00 CST]
        win_start_cst = datetime(
            term_date.year, term_date.month, term_date.day, 8, 0, 0, tzinfo=CST
        ) - timedelta(days=1)
        win_end_cst = datetime(
            term_date.year, term_date.month, term_date.day, 23, 0, 0, tzinfo=CST
        ) + timedelta(days=2)

        entries.append(
            {
                "index": idx + 1,
                "key": key,
                "name_zh": name_zh,
                "date": term_date.isoformat(),
                "exact_utc": dt_utc.strftime("%Y-%m-%dT%H:%M:%SZ"),
                "window_start": win_start_cst.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
                "window_end": win_end_cst.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            }
        )
    return entries


def compute_next_expected(
    cadence: str,
    from_date: date | None = None,
    latest_issue_date: date | None = None,
) -> dict[str, str] | None:
    """Compute the next expected release date and polling window."""
    if cadence == "none":
        return None
    if cadence != "solar_terms":
        raise ValueError(f"Unsupported cadence: {cadence!r}")

    anchor = from_date or datetime.now(CST).date()
    # Consider current year and next year so December crosses cleanly into January Xiaohan
    candidates = solar_terms_for_year(anchor.year) + solar_terms_for_year(anchor.year + 1)

    for entry in candidates:
        term_d = date.fromisoformat(entry["date"])
        if latest_issue_date is not None:
            # Keep an unpublished solar term eligible while still inside its [term-1d, term+2d] window
            if term_d <= latest_issue_date:
                continue
            if term_d + timedelta(days=2) < anchor:
                continue
        else:
            if term_d < anchor:
                continue
        return {
            "date": entry["date"],
            "window_start": entry["window_start"],
            "window_end": entry["window_end"],
            "label": entry["name_zh"],
        }

    return None
