import { IssueItem } from './api';

export interface SolarTermInfo {
  index: number; // 1..24
  key: string;
  nameZh: string;
  date: string; // YYYY-MM-DD (UTC+8 CST)
}

export type GallerySlotStatus = 'published' | 'upcoming' | 'missing';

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

const J2000_MS = Date.UTC(2000, 0, 1, 12, 0, 0);
const MS_PER_DAY = 86_400_000;
const CST_OFFSET_MS = 8 * 3600 * 1000;

function apparentSolarLongitudeDeg(utcMs: number): number {
  const days = (utcMs - J2000_MS) / MS_PER_DAY;
  const t = days / 36525;
  const l0 = ((280.46646 + 36000.76983 * t + 0.0003032 * t * t) % 360 + 360) % 360;
  const m = ((357.52911 + 35999.05029 * t - 0.0001537 * t * t) % 360 + 360) % 360;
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

/** Exact astronomical 24 solar terms for a Gregorian year (UTC+8 CST calendar dates). */
export function getYearSolarTerms(year: number): SolarTermInfo[] {
  return SOLAR_TERMS_DEF.map(([key, nameZh, targetLon, approxMonth, approxDay], idx) => {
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
}

/**
 * Builds the full 24-slot annual solar-term circular gallery:
 * - Published terms display their real artwork (clickable to zoom/download)
 * - Upcoming terms reserve their slot with live day countdown (non-clickable)
 * - Past unpublished terms reserve their slot calmly (non-clickable)
 */
export function buildAnnualSolarSlots(
  year: number,
  issues: IssueItem[],
  todayIso: string,
  latestIssueId: string | null,
): { slots: GallerySlot[]; initialIndex: number } {
  const yearTerms = getYearSolarTerms(year);
  const nextYearTerms = getYearSolarTerms(year + 1);

  // Index newest published issue per term_key
  const issueByTermKey = new Map<string, IssueItem>();
  for (const issue of issues) {
    const tKey = issue.tags.term_key?.trim().toLowerCase();
    if (tKey && !issueByTermKey.has(tKey)) {
      issueByTermKey.set(tKey, issue);
    }
  }

  // Fallback match by title if tags.term_key wasn't set
  const issueByTitle = new Map<string, IssueItem>();
  for (const issue of issues) {
    if (!issueByTitle.has(issue.title)) {
      issueByTitle.set(issue.title, issue);
    }
  }

  const slots: GallerySlot[] = yearTerms.map((term, idx) => {
    const matched = issueByTermKey.get(term.key) ?? issueByTitle.get(term.nameZh) ?? null;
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

    const daysToThisYear = diffDays(todayIso, term.date);
    if (daysToThisYear > 0) {
      return {
        key: term.key,
        title: term.nameZh,
        date: term.date,
        status: 'upcoming',
        daysUntil: daysToThisYear,
        issue: null,
        termIndex: term.index,
      };
    }

    // Near year-end (e.g. late December after Dongzhi), wrap upcoming January terms into live countdown
    const nextTerm = nextYearTerms[idx];
    const daysToNextYear = diffDays(todayIso, nextTerm.date);
    if (daysToNextYear > 0 && daysToNextYear <= 35) {
      return {
        key: term.key,
        title: nextTerm.nameZh,
        date: nextTerm.date,
        status: 'upcoming',
        daysUntil: daysToNextYear,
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

  // Initial focus: latest published issue -> otherwise nearest current/upcoming solar term
  let initialIndex = -1;
  if (latestIssueId) {
    initialIndex = slots.findIndex((s) => s.issue?.id === latestIssueId);
  }
  if (initialIndex === -1) {
    initialIndex = slots.findIndex((s) => s.status === 'published');
  }
  if (initialIndex === -1) {
    initialIndex = slots.findIndex((s) => s.status === 'upcoming');
  }
  if (initialIndex === -1) {
    initialIndex = 0;
  }

  return { slots, initialIndex };
}
