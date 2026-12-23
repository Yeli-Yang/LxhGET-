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
  issues: IssueItem[];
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

function parseIssue(raw: unknown): IssueItem {
  if (!raw || typeof raw !== 'object') throw new Error('Invalid issue');
  const o = raw as Record<string, unknown>;
  if (typeof o.id !== 'string' || typeof o.date !== 'string' || typeof o.title !== 'string') {
    throw new Error('Missing required issue fields');
  }
  const sb = o.subject_box as Record<string, unknown>;
  if (!sb || typeof sb.x !== 'number' || typeof sb.y !== 'number' || typeof sb.w !== 'number' || typeof sb.h !== 'number') {
    throw new Error('Invalid subject_box');
  }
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
    if (typeof n.date === 'string' && typeof n.window_start === 'string' && typeof n.window_end === 'string') {
      nextExpected = {
        date: n.date,
        window_start: n.window_start,
        window_end: n.window_end,
        label: typeof n.label === 'string' ? n.label : undefined,
      };
    }
  }

  return {
    schema_version: 1,
    generated_at: typeof obj.generated_at === 'string' ? obj.generated_at : '',
    site_url: typeof obj.site_url === 'string' ? obj.site_url : '',
    latest_issue_id: typeof obj.latest_issue_id === 'string' ? obj.latest_issue_id : null,
    next_expected: nextExpected,
    notice: typeof obj.notice === 'string' ? obj.notice : null,
    app_release: parseAppRelease(obj.app_release),
    issues: obj.issues.map(parseIssue),
  };
}

export async function fetchManifest(): Promise<Manifest> {
  const resp = await fetch('/v1/manifest.json', {
    headers: { Accept: 'application/json' },
  });
  const contentType = resp.headers.get('content-type') ?? '';
  if (!resp.ok) {
    throw new Error(`加载清单失败（HTTP ${resp.status}）`);
  }
  if (!contentType.toLowerCase().includes('application/json')) {
    throw new Error('站点当前返回了非 JSON 内容（可能触发了安全验证），请刷新重试');
  }
  const data: unknown = await resp.json();
  return parseManifest(data);
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
