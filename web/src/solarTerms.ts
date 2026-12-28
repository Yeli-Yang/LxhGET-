import { IssueItem } from './api';

export interface SolarTermInfo {
  index: number; // 1..24
  key: string;
  nameZh: string;
  date: string; // YYYY-MM-DD (UTC+8 CST)
}

export type GallerySlotStatus = 'published' | 'upcoming' | 'missing';
export type YearGrouping = 'solar_term_year' | 'calendar_year';

export interface GallerySlot {
  key: string;
  title: string;
  date: string;
  status: GallerySlotStatus;
  daysUntil: number; // > 0 when upcoming, 0 otherwise
  issue: IssueItem | null;
  termIndex: number | null; // 1..24 when cadence is solar_terms
}

const SOLAR_TERMS_DEF: ReadonlyArray<readonly [string, string, number, number, number]> = [
  ['xiaohan', '小寒', 285, 1, 5],
  ['dahan', '大寒', 300, 1, 20],
  ['lichun', '立春', 315, 2, 4],
  ['yushui', '雨水', 330, 2, 19],
  ['jingzhe', '惊蛰', 345, 3, 5],
  ['chunfen', '春分', 0, 3, 20],
  ['qingming', '清明', 15, 4, 5],
  ['guyu', '谷雨', 30, 4, 20],
  ['lixia', '立夏', 45, 5, 5],
  ['xiaoman', '小满', 60, 5, 21],
  ['mangzhong', '芒种', 75, 6, 5],
  ['xiazhi', '夏至', 90, 6, 21],
  ['xiaoshu', '小暑', 105, 7, 7],
  ['dashu', '大暑', 120, 7, 23],
  ['liqiu', '立秋', 135, 8, 7],
  ['chushu', '处暑', 150, 8, 23],
  ['bailu', '白露', 165, 9, 7],
  ['qiufen', '秋分', 180, 9, 23],
  ['hanlu', '寒露', 195, 10, 8],
  ['shuangjiang', '霜降', 210, 10, 23],
  ['lidong', '立冬', 225, 11, 7],
  ['xiaoxue', '小雪', 240, 11, 22],
  ['daxue', '大雪', 255, 12, 7],
  ['dongzhi', '冬至', 270, 12, 22],
];

const SOLAR_TERM_KEYS = new Set(SOLAR_TERMS_DEF.map(([key]) => key));

const J2000_MS = Date.UTC(2000, 0, 1, 12, 0, 0);
const MS_PER_DAY = 86_400_000;
const CST_OFFSET_MS = 8 * 3600 * 1000;

function apparentSolarLongitudeDeg(utcMs: number): number {
  const days = (utcMs - J2000_MS) / MS_PER_DAY;
  const t = days / 36525;
  const l0 = (((280.46646 + 36000.76983 * t + 0.0003032 * t * t) % 360) + 360) % 360;
  const m = (((357.52911 + 35999.05029 * t - 0.0001537 * t * t) % 360) + 360) % 360;
  const mRad = (m * Math.PI) / 180;
  const c =
    (1.914602 - 0.004817 * t - 0.000014 * t * t) * Math.sin(mRad) +
    (0.019993 - 0.000101 * t) * Math.sin(2 * mRad) +
    0.000289 * Math.sin(3 * mRad);
  const trueLon = l0 + c;
  const omega = 125.04 - 1934.136 * t;
  const apparent = trueLon - 0.00569 - 0.00478 * Math.sin((omega * Math.PI) / 180);
  return ((apparent % 360) + 360) % 360;
}

function angularDiffDeg(current: number, target: number): number {
  return ((((target - current + 180) % 360) + 360) % 360) - 180;
}

function formatIsoDateFromUtcMs(ms: number): string {
  const d = new Date(ms);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  const day = String(d.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function getTodayCstIso(now: Date = new Date()): string {
  return formatIsoDateFromUtcMs(now.getTime() + CST_OFFSET_MS);
}

const HEAVENLY_STEMS = ['甲', '乙', '丙', '丁', '戊', '己', '庚', '辛', '壬', '癸'] as const;
const EARTHLY_BRANCHES = ['子', '丑', '寅', '卯', '辰', '巳', '午', '未', '申', '酉', '戌', '亥'] as const;
const LUNAR_MONTHS = ['正月', '二月', '三月', '四月', '五月', '六月', '七月', '八月', '九月', '十月', '冬月', '腊月'] as const;
const LUNAR_DAY_DIGITS = ['十', '一', '二', '三', '四', '五', '六', '七', '八', '九'] as const;

function formatLunarDayZh(day: number): string {
  if (day === 10) return '初十';
  if (day === 20) return '二十';
  if (day === 30) return '三十';
  if (day >= 1 && day <= 9) return `初${LUNAR_DAY_DIGITS[day]}`;
  if (day >= 11 && day <= 19) return `十${LUNAR_DAY_DIGITS[day - 10]}`;
  if (day >= 21 && day <= 29) return `廿${LUNAR_DAY_DIGITS[day - 20]}`;
  return String(day);
}

function normalizeLunarMonthZh(rawMonth: string): string {
  const isLeap = rawMonth.startsWith('闰');
  const core = isLeap ? rawMonth.slice(1) : rawMonth;
  const numMatch = core.match(/^(\d+)/);
  let normalized = core;
  if (numMatch) {
    const idx = Number(numMatch[1]) - 1;
    if (idx >= 0 && idx < 12) normalized = LUNAR_MONTHS[idx];
  } else if (core === '一月') {
    normalized = '正月';
  } else if (core === '十一月') {
    normalized = '冬月';
  } else if (core === '十二月') {
    normalized = '腊月';
  }
  return isLeap ? `闰${normalized}` : normalized;
}

export function formatGanzhiYear(year: number): string {
  const idx = (((year - 4) % 60) + 60) % 60;
  return `${HEAVENLY_STEMS[idx % 10]}${EARTHLY_BRANCHES[idx % 12]}年`;
}

/**
 * Formats any instant in Beijing time (UTC+8) into traditional Chinese lunar calendar text,
 * e.g. "丙午年冬月十六" or "乙巳年闰六月初一", with zero external dependencies.
 */
export function formatLunarDateCst(now: Date = new Date()): string {
  try {
    const fmt = new Intl.DateTimeFormat('zh-CN-u-ca-chinese', {
      timeZone: 'Asia/Shanghai',
      year: 'numeric',
      month: 'long',
      day: 'numeric',
    });
    const parts = fmt.formatToParts(now);
    const findPart = (name: string): string =>
      parts.find((p) => (p.type as string) === name)?.value ?? '';
    let yearName = findPart('yearName');
    const relatedYear = Number(findPart('relatedYear') || NaN);
    if (!yearName && Number.isFinite(relatedYear)) {
      const idx = (((relatedYear - 4) % 60) + 60) % 60;
      yearName = `${HEAVENLY_STEMS[idx % 10]}${EARTHLY_BRANCHES[idx % 12]}`;
    }

    const rawMonth = findPart('month');
    const rawDay = findPart('day');
    if (!rawMonth || !rawDay) return '';

    const monthZh = normalizeLunarMonthZh(rawMonth);
    const dayNum = Number(rawDay);
    const dayZh = Number.isFinite(dayNum) ? formatLunarDayZh(dayNum) : rawDay;
    return yearName ? `${yearName}年${monthZh}${dayZh}` : `${monthZh}${dayZh}`;
  } catch {
    return '';
  }
}

function parseIsoDayNumber(iso: string): number {
  const [y, m, d] = iso.split('-').map(Number);
  return Math.floor(Date.UTC(y, m - 1, d) / MS_PER_DAY);
}

export function diffDays(fromIso: string, toIso: string): number {
  return parseIsoDayNumber(toIso) - parseIsoDayNumber(fromIso);
}

const yearTermsCache = new Map<number, SolarTermInfo[]>();

/** Exact astronomical 24 solar terms for a Gregorian year (UTC+8 CST calendar dates). */
export function getYearSolarTerms(year: number): SolarTermInfo[] {
  const cached = yearTermsCache.get(year);
  if (cached) return cached;
  const computed = SOLAR_TERMS_DEF.map(([key, nameZh, targetLon, approxMonth, approxDay], idx) => {
    let ms = Date.UTC(year, approxMonth - 1, approxDay, 12, 0, 0);
    for (let i = 0; i < 8; i++) {
      const lon = apparentSolarLongitudeDeg(ms);
      const diff = angularDiffDeg(lon, targetLon);
      if (Math.abs(diff) < 1e-6) break;
      ms += (diff / 0.985647) * MS_PER_DAY;
    }
    const cstDate = formatIsoDateFromUtcMs(ms + CST_OFFSET_MS);
    return { index: idx + 1, key, nameZh, date: cstDate };
  });
  yearTermsCache.set(year, computed);
  return computed;
}

/**
 * Returns the active official solar-term series year (Lichun -> next year's Dahan)
 * for any CST ISO date (YYYY-MM-DD).
 */
export function getCurrentSolarTermYear(todayIso: string): number {
  const gregorianYear = Number(todayIso.slice(0, 4));
  const lichun = getYearSolarTerms(gregorianYear)[2]; // index 2 = lichun
  return todayIso < lichun.date ? gregorianYear - 1 : gregorianYear;
}

/**
 * Returns the active series year for any CST ISO date (YYYY-MM-DD),
 * respecting either solar-term year (Lichun -> next Dahan) or Gregorian calendar year.
 */
export function getActiveYear(todayIso: string, grouping: YearGrouping = 'solar_term_year'): number {
  if (grouping === 'calendar_year') {
    return Number(todayIso.slice(0, 4));
  }
  return getCurrentSolarTermYear(todayIso);
}

/**
 * Classifies an issue into its official solar-term series year or Gregorian calendar year.
 * Matches tools/lxh_tool/schedule.py solar_term_year_for_issue() 1:1.
 */
export function getIssueYear(
  issue: Pick<IssueItem, 'date' | 'tags'>,
  grouping: YearGrouping = 'solar_term_year',
): number {
  const gregorianYear = Number(issue.date.slice(0, 4));
  if (!Number.isFinite(gregorianYear)) return 0;
  if (grouping === 'calendar_year') {
    return gregorianYear;
  }
  const normKey = issue.tags.term_key?.trim().toLowerCase() ?? '';
  if (normKey === 'xiaohan' || normKey === 'dahan') {
    return gregorianYear - 1;
  }
  if (normKey && SOLAR_TERM_KEYS.has(normKey)) {
    return gregorianYear;
  }
  const lichun = getYearSolarTerms(gregorianYear)[2];
  return issue.date < lichun.date ? gregorianYear - 1 : gregorianYear;
}

export function filterIssuesForYear(
  issues: readonly IssueItem[],
  year: number,
  grouping: YearGrouping = 'solar_term_year',
): IssueItem[] {
  return issues.filter((issue) => getIssueYear(issue, grouping) === year);
}

/**
 * Returns the 24 solar terms for an official solar-term series year Y:
 * 1..22 = Lichun(Y) .. Dongzhi(Y), 23..24 = Xiaohan(Y+1), Dahan(Y+1).
 */
export function getSolarTermYearTerms(seriesYear: number): SolarTermInfo[] {
  const cur = getYearSolarTerms(seriesYear);
  const next = getYearSolarTerms(seriesYear + 1);
  const ordered = [...cur.slice(2), ...next.slice(0, 2)];
  return ordered.map((t, i) => ({
    index: i + 1,
    key: t.key,
    nameZh: t.nameZh,
    date: t.date,
  }));
}

function indexIssuesByTerm(issues: IssueItem[]): {
  byKey: Map<string, IssueItem>;
  byTitle: Map<string, IssueItem>;
} {
  const byKey = new Map<string, IssueItem>();
  const byTitle = new Map<string, IssueItem>();
  for (const issue of issues) {
    const tKey = issue.tags.term_key?.trim().toLowerCase();
    if (tKey && !byKey.has(tKey)) {
      byKey.set(tKey, issue);
    }
    if (!byTitle.has(issue.title)) {
      byTitle.set(issue.title, issue);
    }
  }
  return { byKey, byTitle };
}

function resolveInitialFocusIndex(
  slots: GallerySlot[],
  preferredTermKey: string | null | undefined,
  latestIssueId: string | null | undefined,
  preferLastPublished = false,
): number {
  if (slots.length === 0) return 0;
  const normPref = preferredTermKey?.trim().toLowerCase();
  if (normPref) {
    const idx = slots.findIndex((s) => s.key === normPref);
    if (idx !== -1) return idx;
  }
  if (latestIssueId) {
    const idx = slots.findIndex((s) => s.issue?.id === latestIssueId);
    if (idx !== -1) return idx;
  }
  if (preferLastPublished) {
    let bestIdx = -1;
    let bestDate = '';
    for (let i = 0; i < slots.length; i++) {
      const s = slots[i];
      if (s.status === 'published' && s.date >= bestDate) {
        bestDate = s.date;
        bestIdx = i;
      }
    }
    if (bestIdx !== -1) return bestIdx;
  }
  const firstPub = slots.findIndex((s) => s.status === 'published');
  if (firstPub !== -1) return firstPub;
  const firstUp = slots.findIndex((s) => s.status === 'upcoming');
  if (firstUp !== -1) return firstUp;
  return 0;
}

/**
 * Builds the rolling "近一年" 24-slot circular gallery ordered by the active year
 * (Lichun -> next Dahan for solar_term_year, or Xiaohan -> Dongzhi for calendar_year),
 * filling all 24 slots from the rolling 12-month feed without cross-year gaps.
 */
export function buildRecentSolarSlots(
  issues: IssueItem[],
  todayIso: string,
  latestIssueId: string | null,
  preferredTermKey?: string | null,
  grouping: YearGrouping = 'solar_term_year',
): { slots: GallerySlot[]; initialIndex: number } {
  const activeYear = getActiveYear(todayIso, grouping);
  const terms =
    grouping === 'calendar_year'
      ? getYearSolarTerms(activeYear)
      : getSolarTermYearTerms(activeYear);
  const { byKey, byTitle } = indexIssuesByTerm(issues);

  const slots: GallerySlot[] = terms.map((term) => {
    const matched = byKey.get(term.key) ?? byTitle.get(term.nameZh) ?? null;
    if (matched) {
      return {
        key: term.key,
        title: matched.title || term.nameZh,
        date: matched.date,
        status: 'published',
        daysUntil: 0,
        issue: matched,
        termIndex: term.index,
      };
    }
    const days = diffDays(todayIso, term.date);
    if (days > 0) {
      return {
        key: term.key,
        title: term.nameZh,
        date: term.date,
        status: 'upcoming',
        daysUntil: days,
        issue: null,
        termIndex: term.index,
      };
    }
    return {
      key: term.key,
      title: term.nameZh,
      date: term.date,
      status: 'missing',
      daysUntil: 0,
      issue: null,
      termIndex: term.index,
    };
  });

  const initialIndex = resolveInitialFocusIndex(slots, preferredTermKey, latestIssueId);
  return { slots, initialIndex };
}

/**
 * Builds gallery slots for a specific year (solar-term series year or Gregorian calendar year):
 * - Current/future year: full 24 slots with upcoming countdowns; filters issues to the target year
 *   so prior-year rolling issues never swallow upcoming countdowns right after Lichun / New Year.
 * - Past historical year: published issues ONLY in chronological term order (zero empty placeholders).
 */
export function buildYearSolarSlots(
  seriesYear: number,
  issues: IssueItem[],
  todayIso: string,
  preferredTermKey?: string | null,
  latestIssueId?: string | null,
  grouping: YearGrouping = 'solar_term_year',
): { slots: GallerySlot[]; initialIndex: number } {
  const currentYear = getActiveYear(todayIso, grouping);
  const terms =
    grouping === 'calendar_year'
      ? getYearSolarTerms(seriesYear)
      : getSolarTermYearTerms(seriesYear);
  const yearIssues = filterIssuesForYear(issues, seriesYear, grouping);
  const { byKey, byTitle } = indexIssuesByTerm(yearIssues);

  if (seriesYear < currentYear) {
    const usedIds = new Set<string>();
    const slots: GallerySlot[] = [];

    for (const term of terms) {
      const matched = byKey.get(term.key) ?? byTitle.get(term.nameZh) ?? null;
      if (matched && !usedIds.has(matched.id)) {
        usedIds.add(matched.id);
        slots.push({
          key: term.key,
          title: matched.title || term.nameZh,
          date: matched.date,
          status: 'published',
          daysUntil: 0,
          issue: matched,
          termIndex: term.index,
        });
      }
    }

    // Include any historical issues without a standard term_key in chronological order
    const extras = yearIssues
      .filter((i) => !usedIds.has(i.id))
      .sort((a, b) => a.date.localeCompare(b.date));
    for (const extra of extras) {
      slots.push({
        key: extra.tags.term_key?.trim().toLowerCase() || extra.id,
        title: extra.title,
        date: extra.date,
        status: 'published',
        daysUntil: 0,
        issue: extra,
        termIndex: null,
      });
    }

    const initialIndex = resolveInitialFocusIndex(slots, preferredTermKey, latestIssueId, true);
    return { slots, initialIndex };
  }

  // Active current year: full 24 slots with upcoming countdowns
  const slots: GallerySlot[] = terms.map((term) => {
    const matched = byKey.get(term.key) ?? byTitle.get(term.nameZh) ?? null;
    if (matched) {
      return {
        key: term.key,
        title: matched.title || term.nameZh,
        date: matched.date,
        status: 'published',
        daysUntil: 0,
        issue: matched,
        termIndex: term.index,
      };
    }
    const days = diffDays(todayIso, term.date);
    if (days > 0) {
      return {
        key: term.key,
        title: term.nameZh,
        date: term.date,
        status: 'upcoming',
        daysUntil: days,
        issue: null,
        termIndex: term.index,
      };
    }
    return {
      key: term.key,
      title: term.nameZh,
      date: term.date,
      status: 'missing',
      daysUntil: 0,
      issue: null,
      termIndex: term.index,
    };
  });

  const initialIndex = resolveInitialFocusIndex(slots, preferredTermKey, latestIssueId, true);
  return { slots, initialIndex };
}
