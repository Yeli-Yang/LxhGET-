import { describe, expect, it } from 'vitest';
import {
  buildAnnualSolarSlots,
  buildRecentSolarSlots,
  buildYearSolarSlots,
  formatLunarDateCst,
  getCurrentSolarTermYear,
  getSolarTermYearTerms,
  getYearSolarTerms,
} from '../solarTerms';
import { IssueItem } from '../api';

function makeIssue(id: string, date: string, title: string, termKey: string): IssueItem {
  return {
    id,
    date,
    title,
    tags: { term_key: termKey, term_name_zh: title },
    rev: 1,
    published_at: `${date}T09:00:00Z`,
    source_credit: '官方',
    source_url: null,
    subject_box: { x: 0.3, y: 0.3, w: 0.4, h: 0.4 },
    thumb: { url: `/assets/issues/${id}/thumb.12345678.webp`, w: 640, h: 640, mime: 'image/webp', size_bytes: 1000, sha256: 'a'.repeat(64) },
    display: { url: `/assets/issues/${id}/display.12345678.jpg`, w: 1600, h: 1600, mime: 'image/jpeg', size_bytes: 5000, sha256: 'b'.repeat(64) },
    orig: { url: `/assets/issues/${id}/orig.12345678.png`, w: 1600, h: 1600, mime: 'image/png', size_bytes: 9000, sha256: 'c'.repeat(64) },
  };
}

describe('2026 annual 24 solar term slots and countdown', () => {
  it('computes all 24 solar terms of 2026 in chronological order', () => {
    const terms = getYearSolarTerms(2026);
    expect(terms).toHaveLength(24);
    expect(terms[0]).toMatchObject({ key: 'xiaohan', nameZh: '小寒', date: '2026-01-05' });
    expect(terms[2]).toMatchObject({ key: 'lichun', nameZh: '立春', date: '2026-02-04' });
    expect(terms[6]).toMatchObject({ key: 'qingming', nameZh: '清明', date: '2026-04-05' });
    expect(terms[7]).toMatchObject({ key: 'guyu', nameZh: '谷雨', date: '2026-04-20' });
    expect(terms[23]).toMatchObject({ key: 'dongzhi', nameZh: '冬至', date: '2026-12-22' });
  });

  it('fills published issues, reserves future terms with day countdown, and centers latest published', () => {
    const issues = [
      makeIssue('2026-04-05-qingming', '2026-04-05', '清明', 'qingming'),
      makeIssue('2026-03-20-chunfen', '2026-03-20', '春分', 'chunfen'),
    ];
    // Anchor on 2026-04-10: 清明 (index 6) is published & latest; 谷雨 (2026-04-20, index 7) is 10 days away!
    const { slots, initialIndex } = buildAnnualSolarSlots(2026, issues, '2026-04-10', '2026-04-05-qingming');
    expect(slots).toHaveLength(24);
    expect(initialIndex).toBe(6);

    expect(slots[6].status).toBe('published');
    expect(slots[6].issue?.id).toBe('2026-04-05-qingming');
    expect(slots[6].daysUntil).toBe(0);

    expect(slots[7].status).toBe('upcoming');
    expect(slots[7].issue).toBeNull();
    expect(slots[7].daysUntil).toBe(10);

    // Past unpublished term (e.g. 小寒 2026-01-05) marked as missing, non-clickable
    expect(slots[0].status).toBe('missing');
    expect(slots[0].issue).toBeNull();
  });

  it('formats Beijing time dates into traditional Chinese lunar calendar text', () => {
    expect(formatLunarDateCst(new Date('2026-12-24T12:00:00+08:00'))).toBe('丙午年冬月十六');
    expect(formatLunarDateCst(new Date('2026-12-22T12:00:00+08:00'))).toBe('丙午年冬月十四');
    expect(formatLunarDateCst(new Date('2026-02-17T12:00:00+08:00'))).toBe('丙午年正月初一');
    expect(formatLunarDateCst(new Date('2025-07-25T12:00:00+08:00'))).toBe('乙巳年闰六月初一');
    expect(formatLunarDateCst(new Date('2026-02-26T12:00:00+08:00'))).toBe('丙午年正月初十');
    expect(formatLunarDateCst(new Date('2026-03-08T12:00:00+08:00'))).toBe('丙午年正月二十');
  });

  it('computes official solar-term year (Lichun -> next Dahan), builds recent and historical slots, and preserves term_key across year switches', () => {
    expect(getCurrentSolarTermYear('2026-12-25')).toBe(2026);
    expect(getCurrentSolarTermYear('2027-01-20')).toBe(2026);
    expect(getCurrentSolarTermYear('2027-02-04')).toBe(2027);

    const series2026 = getSolarTermYearTerms(2026);
    expect(series2026).toHaveLength(24);
    expect(series2026[0]).toMatchObject({ index: 1, key: 'lichun', nameZh: '立春', date: '2026-02-04' });
    expect(series2026[21]).toMatchObject({ index: 22, key: 'dongzhi', nameZh: '冬至', date: '2026-12-22' });
    expect(series2026[22]).toMatchObject({ index: 23, key: 'xiaohan', nameZh: '小寒', date: '2027-01-05' });
    expect(series2026[23]).toMatchObject({ index: 24, key: 'dahan', nameZh: '大寒', date: '2027-01-20' });

    // Recent rolling mode ("近一年") on 2026-12-25: 24 slots starting Lichun, Dongzhi at index 21, Xiaohan 11 days away
    const recentIssues = [
      makeIssue('2026-12-22-dongzhi', '2026-12-22', '冬至', 'dongzhi'),
      makeIssue('2026-02-04-lichun', '2026-02-04', '立春', 'lichun'),
    ];
    const recent = buildRecentSolarSlots(recentIssues, '2026-12-25', '2026-12-22-dongzhi');
    expect(recent.slots).toHaveLength(24);
    expect(recent.initialIndex).toBe(21);
    expect(recent.slots[22]).toMatchObject({ key: 'xiaohan', status: 'upcoming', daysUntil: 11 });

    // Historical incomplete year (2016 with only 3 issues): ZERO empty placeholders, ordered Lichun -> Dahan, preserves preferredTermKey
    const hist2016 = [
      makeIssue('2017-01-05-xiaohan', '2017-01-05', '小寒', 'xiaohan'),
      makeIssue('2016-12-21-dongzhi', '2016-12-21', '冬至', 'dongzhi'),
      makeIssue('2016-02-04-lichun', '2016-02-04', '立春', 'lichun'),
    ];
    const histMatch = buildYearSolarSlots(2016, hist2016, '2026-12-25', 'dongzhi');
    expect(histMatch.slots).toHaveLength(3);
    expect(histMatch.slots.map((s) => s.key)).toEqual(['lichun', 'dongzhi', 'xiaohan']);
    expect(histMatch.initialIndex).toBe(1); // stayed on dongzhi!

    // If preferredTermKey is absent in that historical year, falls back to latest published issue in that year (xiaohan, index 2)
    const histFallback = buildYearSolarSlots(2016, hist2016, '2026-12-25', 'qingming');
    expect(histFallback.initialIndex).toBe(2);
  });
});
