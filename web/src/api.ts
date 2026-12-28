import { getStorageKey } from './config';

export interface ImageVariant {
  url: string;
  w: number;
  h: number;
  mime: string;
  size_bytes: number;
  sha256: string;
}

export interface SubjectBox {
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface IssuePalette {
  ambientHue: number;
  accentHue: number;
  accentSat: number;
}

export interface IssueItem {
  id: string;
  date: string;
  title: string;
  tags: Record<string, string>;
  rev: number;
  published_at: string;
  source_credit: string;
  source_url: string | null;
  subject_box: SubjectBox;
  thumb: ImageVariant;
  display: ImageVariant;
  orig: ImageVariant;
  palette?: IssuePalette | null;
}

export interface ArchiveYearEntry {
  year: number;
  label: string;
  count: number;
  url: string;
  sha256: string;
}

export interface YearArchive {
  schema_version: number;
  year: number;
  grouping: 'solar_term_year' | 'calendar_year';
  issues: IssueItem[];
}

export interface AppRelease {
  version_code: number;
  version_name: string;
  apk_url: string;
  sha256: string;
  size_bytes: number;
  min_sdk: number;
  notes: string;
  published_at?: string;
}

export interface NextExpected {
  date: string;
  window_start: string;
  window_end: string;
  label?: string;
}

export interface Manifest {
  schema_version: number;
  generated_at: string;
  site_url: string;
  latest_issue_id: string | null;
  next_expected: NextExpected | null;
  notice: string | null;
  app_release: AppRelease | null;
  archive_years: ArchiveYearEntry[];
  issues: IssueItem[];
}

export type AppReleaseFetchResult =
  | { ok: true; release: AppRelease | null }
  | { ok: false };

const yearArchiveMemoryCache = new Map<string, YearArchive>();

export function getManifestCacheKey(projectId?: string): string {
  return getStorageKey('manifest_cache_v1', projectId);
}

export function getAppReleaseCacheKey(projectId?: string): string {
  return getStorageKey('app_release_cache_v1', projectId);
}

export function getFriendlyApkFilename(apkUrl: string): string {
  const cleanUrl = apkUrl.split(/[?#]/, 1)[0];
  const basename = cleanUrl.slice(cleanUrl.lastIndexOf('/') + 1);
  if (!basename) return '';
  return basename.replace(/\.[0-9a-f]{8}(?=\.apk$)/i, '');
}

export function safeExternalUrl(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (!trimmed.startsWith('https://')) return null;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === 'https:' ? parsed.toString() : null;
  } catch {
    return null;
  }
}

export function safeAssetPath(raw: unknown, prefix: string): string {
  if (typeof raw !== 'string' || !raw.startsWith(prefix) || raw.includes('..')) {
    throw new Error(`Invalid asset path: ${String(raw)}`);
  }
  return raw;
}

function parseVariant(raw: unknown): ImageVariant {
  if (!raw || typeof raw !== 'object') throw new Error('Invalid image variant');
  const v = raw as Record<string, unknown>;
  const url = safeAssetPath(v.url, '/assets/issues/');
  if (typeof v.w !== 'number' || typeof v.h !== 'number' || typeof v.size_bytes !== 'number') {
    throw new Error('Invalid image dimensions or size');
  }
  if (typeof v.mime !== 'string' || typeof v.sha256 !== 'string') {
    throw new Error('Invalid image mime or sha256');
  }
  return {
    url,
    w: v.w,
    h: v.h,
    mime: v.mime,
    size_bytes: v.size_bytes,
    sha256: v.sha256,
  };
}

function parsePalette(raw: unknown): IssuePalette | null {
  if (!raw || typeof raw !== 'object') return null;
  const p = raw as Record<string, unknown>;
  const ambientHue = Number(p.ambient_hue);
  const accentHue = Number(p.accent_hue);
  const accentSat = Number(p.accent_sat);
  if (
    !Number.isFinite(ambientHue) ||
    !Number.isFinite(accentHue) ||
    !Number.isFinite(accentSat)
  ) {
    return null;
  }
  return {
    ambientHue: ((Math.round(ambientHue) % 360) + 360) % 360,
    accentHue: ((Math.round(accentHue) % 360) + 360) % 360,
    accentSat: Math.max(0, Math.min(100, Math.round(accentSat))),
  };
}

function parseIssue(raw: unknown): IssueItem {
  if (!raw || typeof raw !== 'object') throw new Error('Invalid issue');
  const o = raw as Record<string, unknown>;
  if (typeof o.id !== 'string' || typeof o.date !== 'string' || typeof o.title !== 'string') {
    throw new Error('Missing required issue fields');
  }
  const sb = o.subject_box as Record<string, unknown>;
  if (
    !sb ||
    typeof sb.x !== 'number' ||
    typeof sb.y !== 'number' ||
    typeof sb.w !== 'number' ||
    typeof sb.h !== 'number'
  ) {
    throw new Error('Invalid subject_box');
  }
  const palette = parsePalette(o.palette);
  return {
    id: o.id,
    date: o.date,
    title: o.title,
    tags: typeof o.tags === 'object' && o.tags !== null ? (o.tags as Record<string, string>) : {},
    rev: typeof o.rev === 'number' ? o.rev : 1,
    published_at: typeof o.published_at === 'string' ? o.published_at : '',
    source_credit: typeof o.source_credit === 'string' ? o.source_credit : '',
    source_url: safeExternalUrl(o.source_url),
    subject_box: { x: sb.x, y: sb.y, w: sb.w, h: sb.h },
    thumb: parseVariant(o.thumb),
    display: parseVariant(o.display),
    orig: parseVariant(o.orig),
    ...(palette ? { palette } : {}),
  };
}

function parseArchiveYearEntry(raw: unknown): ArchiveYearEntry {
  if (!raw || typeof raw !== 'object') throw new Error('Invalid archive year entry');
  const o = raw as Record<string, unknown>;
  const year = Number(o.year);
  const count = Number(o.count);
  if (!Number.isInteger(year) || year < 1900 || year > 2200) {
    throw new Error(`Invalid archive year: ${String(o.year)}`);
  }
  if (!Number.isInteger(count) || count < 1) {
    throw new Error(`Invalid archive year count: ${String(o.count)}`);
  }
  const url = safeAssetPath(o.url, '/v1/years/');
  if (typeof o.sha256 !== 'string' || !/^[0-9a-f]{64}$/i.test(o.sha256)) {
    throw new Error('Invalid archive year sha256');
  }
  return {
    year,
    label: typeof o.label === 'string' && o.label.trim() ? o.label.trim() : String(year),
    count,
    url,
    sha256: o.sha256.toLowerCase(),
  };
}

function parseAppRelease(raw: unknown): AppRelease | null {
  if (raw === null || raw === undefined) return null;
  if (typeof raw !== 'object') throw new Error('Invalid app_release');
  const o = raw as Record<string, unknown>;
  return {
    version_code: Number(o.version_code),
    version_name: String(o.version_name ?? ''),
    apk_url: safeAssetPath(o.apk_url, '/downloads/app/'),
    sha256: String(o.sha256 ?? ''),
    size_bytes: Number(o.size_bytes),
    min_sdk: Number(o.min_sdk ?? 26),
    notes: String(o.notes ?? ''),
    published_at: typeof o.published_at === 'string' ? o.published_at : undefined,
  };
}

export function parseManifest(raw: unknown): Manifest {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Manifest response is not a JSON object');
  }
  const obj = raw as Record<string, unknown>;
  if (obj.schema_version !== 1) {
    throw new Error(`Unsupported schema_version: ${String(obj.schema_version)}`);
  }
  if (!Array.isArray(obj.issues)) {
    throw new Error('Manifest issues field must be an array');
  }
  const nextRaw = obj.next_expected;
  let nextExpected: NextExpected | null = null;
  if (nextRaw && typeof nextRaw === 'object') {
    const n = nextRaw as Record<string, unknown>;
    if (
      typeof n.date === 'string' &&
      typeof n.window_start === 'string' &&
      typeof n.window_end === 'string'
    ) {
      nextExpected = {
        date: n.date,
        window_start: n.window_start,
        window_end: n.window_end,
        label: typeof n.label === 'string' ? n.label : undefined,
      };
    }
  }

  const archiveYearsRaw = obj.archive_years;
  const archiveYears: ArchiveYearEntry[] = Array.isArray(archiveYearsRaw)
    ? archiveYearsRaw.map(parseArchiveYearEntry).sort((a, b) => b.year - a.year)
    : [];

  return {
    schema_version: 1,
    generated_at: typeof obj.generated_at === 'string' ? obj.generated_at : '',
    site_url: typeof obj.site_url === 'string' ? obj.site_url : '',
    latest_issue_id: typeof obj.latest_issue_id === 'string' ? obj.latest_issue_id : null,
    next_expected: nextExpected,
    notice: typeof obj.notice === 'string' ? obj.notice : null,
    app_release: parseAppRelease(obj.app_release),
    archive_years: archiveYears,
    issues: obj.issues.map(parseIssue),
  };
}

export function parseYearArchive(raw: unknown): YearArchive {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Year archive response is not a JSON object');
  }
  const obj = raw as Record<string, unknown>;
  if (obj.schema_version !== 1) {
    throw new Error(`Unsupported year archive schema_version: ${String(obj.schema_version)}`);
  }
  const year = Number(obj.year);
  if (!Number.isInteger(year) || year < 1900 || year > 2200) {
    throw new Error(`Invalid year archive year: ${String(obj.year)}`);
  }
  if (!Array.isArray(obj.issues)) {
    throw new Error('Year archive issues field must be an array');
  }
  const grouping = obj.grouping === 'calendar_year' ? 'calendar_year' : 'solar_term_year';
  return {
    schema_version: 1,
    year,
    grouping,
    issues: obj.issues.map(parseIssue),
  };
}

export function parseAppReleaseDocument(raw: unknown): AppRelease | null {
  if (!raw || typeof raw !== 'object') {
    throw new Error('App release response is not a JSON object');
  }
  const obj = raw as Record<string, unknown>;
  if (obj.schema_version !== 1) {
    throw new Error(`Unsupported app-release schema_version: ${String(obj.schema_version)}`);
  }
  return parseAppRelease(obj.app_release);
}

export function mergeAppRelease(
  manifest: Manifest,
  releaseResult: AppReleaseFetchResult,
): Manifest {
  if (!releaseResult.ok) return manifest;
  return {
    ...manifest,
    app_release: releaseResult.release,
  };
}

export function manifestFingerprint(m: Manifest): string {
  const yearsSig = m.archive_years.map((y) => `${y.year}:${y.sha256.slice(0, 8)}`).join(',');
  const relSig = m.app_release ? `${m.app_release.version_code}:${m.app_release.sha256.slice(0, 8)}` : '';
  return `${m.generated_at}|${m.latest_issue_id ?? ''}|${m.issues.length}|${yearsSig}|${relSig}|${m.notice ?? ''}`;
}

export function loadCachedManifest(projectId?: string): Manifest | null {
  const cacheKey = getManifestCacheKey(projectId);
  try {
    if (typeof window === 'undefined' || !window.localStorage) return null;
    const raw = window.localStorage.getItem(cacheKey);
    if (!raw) return null;
    return parseManifest(JSON.parse(raw));
  } catch {
    try {
      window.localStorage.removeItem(cacheKey);
    } catch {
      // ignore
    }
    return null;
  }
}

export function saveCachedManifest(rawObj: unknown, projectId?: string): void {
  const cacheKey = getManifestCacheKey(projectId);
  try {
    if (typeof window === 'undefined' || !window.localStorage) return;
    window.localStorage.setItem(cacheKey, JSON.stringify(rawObj));
  } catch {
    // ignore storage quota/private mode errors
  }
}

export function loadCachedAppRelease(projectId?: string): AppReleaseFetchResult {
  const cacheKey = getAppReleaseCacheKey(projectId);
  try {
    if (typeof window === 'undefined' || !window.localStorage) return { ok: false };
    const raw = window.localStorage.getItem(cacheKey);
    if (!raw) return { ok: false };
    return { ok: true, release: parseAppReleaseDocument(JSON.parse(raw)) };
  } catch {
    try {
      window.localStorage.removeItem(cacheKey);
    } catch {
      // ignore
    }
    return { ok: false };
  }
}

export function saveCachedAppRelease(rawObj: unknown, projectId?: string): void {
  const cacheKey = getAppReleaseCacheKey(projectId);
  try {
    if (typeof window === 'undefined' || !window.localStorage) return;
    window.localStorage.setItem(cacheKey, JSON.stringify(rawObj));
  } catch {
    // ignore storage quota/private mode errors
  }
}

export async function fetchManifest(projectId?: string): Promise<Manifest> {
  const resp = await fetch('/v1/manifest.json');
  const contentType = resp.headers.get('content-type') ?? '';
  if (!resp.ok) {
    throw new Error(`加载清单失败（HTTP ${resp.status}）`);
  }
  if (!contentType.toLowerCase().includes('application/json')) {
    throw new Error('站点当前返回了非 JSON 内容（可能触发了安全验证），请刷新重试');
  }
  const data: unknown = await resp.json();
  const parsed = parseManifest(data);
  saveCachedManifest(data, projectId);
  return parsed;
}

export async function fetchOptionalAppRelease(projectId?: string): Promise<AppReleaseFetchResult> {
  try {
    const resp = await fetch('/v1/app-release.json', {
      headers: { Accept: 'application/json' },
    });
    if (!resp.ok) return { ok: false };
    const contentType = resp.headers.get('content-type') ?? '';
    if (!contentType.toLowerCase().includes('application/json')) return { ok: false };
    const data: unknown = await resp.json();
    const release = parseAppReleaseDocument(data);
    saveCachedAppRelease(data, projectId);
    return { ok: true, release };
  } catch {
    return { ok: false };
  }
}

export function getCachedYearArchive(url: string): YearArchive | null {
  return yearArchiveMemoryCache.get(url) ?? null;
}

export async function fetchYearArchive(entry: ArchiveYearEntry): Promise<YearArchive> {
  const cached = yearArchiveMemoryCache.get(entry.url);
  if (cached) return cached;

  const safeUrl = safeAssetPath(entry.url, '/v1/years/');
  const resp = await fetch(safeUrl, {
    headers: { Accept: 'application/json' },
  });
  const contentType = resp.headers.get('content-type') ?? '';
  if (!resp.ok) {
    throw new Error(`加载 ${entry.label} 年归档失败（HTTP ${resp.status}）`);
  }
  if (!contentType.toLowerCase().includes('application/json')) {
    throw new Error('站点返回了非 JSON 内容，请稍后重试');
  }
  const data: unknown = await resp.json();
  const parsed = parseYearArchive(data);
  if (parsed.year !== entry.year) {
    throw new Error(`归档年份不匹配（预期 ${entry.year}，实际 ${parsed.year}）`);
  }
  yearArchiveMemoryCache.set(entry.url, parsed);
  return parsed;
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
