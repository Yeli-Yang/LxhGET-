import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  fetchManifest,
  fetchOptionalAppRelease,
  formatBytes,
  getAppReleaseCacheKey,
  getFriendlyApkFilename,
  getManifestCacheKey,
  manifestFingerprint,
  mergeAppRelease,
  parseAppReleaseDocument,
  parseManifest,
  parseYearArchive,
  safeExternalUrl,
} from '../api';

const VALID_MANIFEST = {
  schema_version: 1,
  generated_at: '2026-12-22T09:30:00Z',
  site_url: 'https://lxh.yeliyang.cn',
  latest_issue_id: '2026-12-22-dongzhi',
  next_expected: {
    date: '2027-01-05',
    window_start: '2027-01-04T00:00:00Z',
    window_end: '2027-01-07T15:00:00Z',
    label: '小寒',
  },
  poll: {
    window_interval_min: 45,
    idle_interval_hours: 24,
    jitter_min: 15,
    quiet_hours_local: [23, 8],
    min_interval_min: 30,
  },
  notice: null,
  app_release: null,
  issues: [
    {
      id: '2026-12-22-dongzhi',
      date: '2026-12-22',
      title: '冬至',
      tags: { term_key: 'dongzhi', term_name_zh: '冬至' },
      rev: 1,
      published_at: '2026-12-22T09:30:00Z',
      source_credit: '官方',
      source_url: 'javascript:alert(1)',
      subject_box: { x: 0.3, y: 0.3, w: 0.4, h: 0.4 },
      thumb: { url: '/assets/issues/2026-12-22-dongzhi/thumb.12345678.webp', w: 640, h: 640, mime: 'image/webp', size_bytes: 1000, sha256: 'a'.repeat(64) },
      display: { url: '/assets/issues/2026-12-22-dongzhi/display.12345678.jpg', w: 2000, h: 2000, mime: 'image/jpeg', size_bytes: 5000, sha256: 'b'.repeat(64) },
      orig: { url: '/assets/issues/2026-12-22-dongzhi/orig.12345678.png', w: 2000, h: 2000, mime: 'image/png', size_bytes: 9000, sha256: 'c'.repeat(64) },
    },
  ],
};

describe('manifest parsing and sanitization', () => {
  it('parses valid manifest, tolerates null app_release, and strips javascript source_url', () => {
    const parsed = parseManifest(VALID_MANIFEST);
    expect(parsed.latest_issue_id).toBe('2026-12-22-dongzhi');
    expect(parsed.app_release).toBeNull();
    expect(parsed.issues).toHaveLength(1);
    expect(parsed.issues[0].source_url).toBeNull();
  });

  it('rejects non-object or wrong schema_version payloads', () => {
    expect(() => parseManifest('<html>challenge</html>')).toThrow();
    expect(() => parseManifest({ schema_version: 99, issues: [] })).toThrow();
  });

  it('only permits https URLs in safeExternalUrl', () => {
    expect(safeExternalUrl('https://weibo.com/u/123')).toBe('https://weibo.com/u/123');
    expect(safeExternalUrl('javascript:alert(1)')).toBeNull();
    expect(safeExternalUrl('http://insecure.example')).toBeNull();
    expect(safeExternalUrl(null)).toBeNull();
  });

  it('formats byte sizes cleanly', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(1536)).toBe('1.5 KB');
    expect(formatBytes(3_145_728)).toBe('3.00 MB');
  });

  it('parses archive_years, precomputed palette, year archive payloads, and manifest fingerprints', () => {
    const withArchive = {
      ...VALID_MANIFEST,
      archive_years: [
        {
          year: 2026,
          label: '2026',
          count: 22,
          url: '/v1/years/2026.a1b2c3d4.json',
          sha256: 'd'.repeat(64),
        },
        {
          year: 2025,
          label: '2025',
          count: 24,
          url: '/v1/years/2025.e5f60718.json',
          sha256: 'e'.repeat(64),
        },
      ],
      issues: [
        {
          ...VALID_MANIFEST.issues[0],
          palette: { ambient_hue: 36, accent_hue: 38, accent_sat: 66 },
        },
      ],
    };

    const parsed = parseManifest(withArchive);
    expect(parsed.archive_years).toHaveLength(2);
    expect(parsed.archive_years[0]).toMatchObject({ year: 2026, count: 22 });
    expect(parsed.issues[0].palette).toEqual({ ambientHue: 36, accentHue: 38, accentSat: 66 });

    const fp1 = manifestFingerprint(parsed);
    const fp2 = manifestFingerprint({ ...parsed, generated_at: '2026-12-23T09:30:00Z' });
    expect(fp1).not.toBe(fp2);

    const yr = parseYearArchive({
      schema_version: 1,
      year: 2025,
      grouping: 'solar_term_year',
      issues: withArchive.issues,
    });
    expect(yr.year).toBe(2025);
    expect(yr.issues).toHaveLength(1);
    expect(yr.issues[0].palette).toEqual({ ambientHue: 36, accentHue: 38, accentSat: 66 });

    expect(() =>
      parseManifest({
        ...withArchive,
        archive_years: [{ year: 2025, label: '2025', count: 1, url: '../evil.json', sha256: 'e'.repeat(64) }],
      }),
    ).toThrow();
  });

  it('derives friendly APK download filenames by stripping content hash suffixes', () => {
    expect(getFriendlyApkFilename('/downloads/app/lxh-wallpaper-v1.2.0.a1b2c3d4.apk')).toBe(
      'lxh-wallpaper-v1.2.0.apk',
    );
    expect(getFriendlyApkFilename('/downloads/app/lxh-wallpaper-v1.2.0.ABCDEF01.apk?t=1')).toBe(
      'lxh-wallpaper-v1.2.0.apk',
    );
    expect(getFriendlyApkFilename('/downloads/app/lxh-wallpaper-v1.2.0.apk')).toBe(
      'lxh-wallpaper-v1.2.0.apk',
    );
  });

  it('namespaces manifest localStorage cache key by project_id', () => {
    expect(getManifestCacheKey('lxh-solar-terms')).toBe('lxh-solar-terms_manifest_cache_v1');
    expect(getManifestCacheKey('my-art-fork')).toBe('my-art-fork_manifest_cache_v1');
  });

  it('fetches /v1/manifest.json without redundant Accept header so link preload matches', async () => {
    const fetchMock = vi.fn(async () => ({
      ok: true,
      status: 200,
      headers: { get: (k: string) => (k.toLowerCase() === 'content-type' ? 'application/json' : null) },
      json: async () => VALID_MANIFEST,
    }));
    vi.stubGlobal('fetch', fetchMock);
    try {
      const parsed = await fetchManifest('lxh-solar-terms');
      expect(parsed.latest_issue_id).toBe('2026-12-22-dongzhi');
      expect(fetchMock).toHaveBeenCalledTimes(1);
      expect(fetchMock).toHaveBeenCalledWith('/v1/manifest.json');
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('fetches optional /v1/app-release.json, overrides manifest.app_release, and falls back cleanly on 404', async () => {
    expect(getAppReleaseCacheKey('lxh-solar-terms')).toBe('lxh-solar-terms_app_release_cache_v1');

    const releaseDoc = {
      schema_version: 1,
      generated_at: '2026-12-28T08:00:00Z',
      site_url: 'https://lxh.yeliyang.cn',
      app_release: {
        version_code: 5,
        version_name: '1.2.2',
        apk_url: '/downloads/app/lxh-wallpaper-1.2.2.a1b2c3d4.apk',
        sha256: 'f'.repeat(64),
        size_bytes: 2_300_000,
        min_sdk: 26,
        notes: 'Split worker site release',
      },
    };
    const parsedDoc = parseAppReleaseDocument(releaseDoc);
    expect(parsedDoc?.version_name).toBe('1.2.2');

    const baseManifest = parseManifest(VALID_MANIFEST);
    expect(baseManifest.app_release).toBeNull();

    const fetchOk = vi.fn(async () => ({
      ok: true,
      status: 200,
      headers: { get: (k: string) => (k.toLowerCase() === 'content-type' ? 'application/json; charset=utf-8' : null) },
      json: async () => releaseDoc,
    }));
    vi.stubGlobal('fetch', fetchOk);
    try {
      const res = await fetchOptionalAppRelease('lxh-solar-terms');
      expect(res.ok).toBe(true);
      const merged = mergeAppRelease(baseManifest, res);
      expect(merged.app_release?.version_name).toBe('1.2.2');
    } finally {
      vi.unstubAllGlobals();
    }

    const fetch404 = vi.fn(async () => ({
      ok: false,
      status: 404,
      headers: { get: () => 'text/plain' },
    }));
    vi.stubGlobal('fetch', fetch404);
    try {
      const res404 = await fetchOptionalAppRelease('lxh-solar-terms');
      expect(res404.ok).toBe(false);
      const manifestWithRel = parseManifest({
        ...VALID_MANIFEST,
        app_release: releaseDoc.app_release,
      });
      expect(mergeAppRelease(manifestWithRel, res404).app_release?.version_name).toBe('1.2.2');
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

afterEach(() => {
  vi.unstubAllGlobals();
});
