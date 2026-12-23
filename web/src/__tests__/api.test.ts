import { describe, expect, it } from 'vitest';
import { formatBytes, parseManifest, safeExternalUrl } from '../api';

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
});
