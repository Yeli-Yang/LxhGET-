import { describe, expect, it } from 'vitest';
import {
  buildThemeTokens,
  extractHueAccentFromRgba,
  formatMinutesHHMM,
  getBeijingSunTimes,
  resolveAutoScheme,
  resolveSchemeForMode,
} from '../theme';

describe('dynamic artwork theme and Beijing sunrise/sunset auto switching', () => {
  it('computes accurate Beijing sunrise and sunset across all four seasons', () => {
    const winter = getBeijingSunTimes(new Date('2026-12-22T12:00:00+08:00'));
    expect(winter.sunriseMinutes).toBeGreaterThanOrEqual(7 * 60 + 30);
    expect(winter.sunriseMinutes).toBeLessThanOrEqual(7 * 60 + 40);
    expect(winter.sunsetMinutes).toBeGreaterThanOrEqual(16 * 60 + 48);
    expect(winter.sunsetMinutes).toBeLessThanOrEqual(16 * 60 + 58);

    const summer = getBeijingSunTimes(new Date('2026-06-21T12:00:00+08:00'));
    expect(summer.sunriseMinutes).toBeGreaterThanOrEqual(4 * 60 + 42);
    expect(summer.sunriseMinutes).toBeLessThanOrEqual(4 * 60 + 52);
    expect(summer.sunsetMinutes).toBeGreaterThanOrEqual(19 * 60 + 42);
    expect(summer.sunsetMinutes).toBeLessThanOrEqual(19 * 60 + 52);

    const spring = getBeijingSunTimes(new Date('2026-03-20T12:00:00+08:00'));
    expect(spring.sunriseMinutes).toBeGreaterThanOrEqual(6 * 60 + 13);
    expect(spring.sunriseMinutes).toBeLessThanOrEqual(6 * 60 + 23);
    expect(spring.sunsetMinutes).toBeGreaterThanOrEqual(18 * 60 + 20);
    expect(spring.sunsetMinutes).toBeLessThanOrEqual(18 * 60 + 30);

    const autumn = getBeijingSunTimes(new Date('2026-09-23T12:00:00+08:00'));
    expect(autumn.sunriseMinutes).toBeGreaterThanOrEqual(5 * 60 + 57);
    expect(autumn.sunriseMinutes).toBeLessThanOrEqual(6 * 60 + 7);
    expect(autumn.sunsetMinutes).toBeGreaterThanOrEqual(18 * 60 + 5);
    expect(autumn.sunsetMinutes).toBeLessThanOrEqual(18 * 60 + 15);
  });

  it('switches automatically using real Beijing sunrise/sunset rather than fixed 6-19 hours', () => {
    // Winter (Dec 24): sunrise ~07:35, sunset ~16:54 CST
    expect(resolveAutoScheme(new Date('2026-12-24T07:00:00+08:00'))).toBe('night');
    expect(resolveAutoScheme(new Date('2026-12-24T07:45:00+08:00'))).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-24T16:40:00+08:00'))).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-24T17:10:00+08:00'))).toBe('night');

    // Summer (Jun 21): sunrise ~04:46, sunset ~19:46 CST
    expect(resolveAutoScheme(new Date('2026-06-21T04:30:00+08:00'))).toBe('night');
    expect(resolveAutoScheme(new Date('2026-06-21T05:00:00+08:00'))).toBe('day');
    expect(resolveAutoScheme(new Date('2026-06-21T19:30:00+08:00'))).toBe('day');
    expect(resolveAutoScheme(new Date('2026-06-21T20:00:00+08:00'))).toBe('night');
  });

  it('resolves explicit day/night overrides and auto mode consistently', () => {
    const winterEvening = new Date('2026-12-24T18:00:00+08:00');
    expect(resolveSchemeForMode('auto', winterEvening)).toBe('night');
    expect(resolveSchemeForMode('day', winterEvening)).toBe('day');
    expect(resolveSchemeForMode('night', winterEvening)).toBe('night');
    expect(formatMinutesHHMM(7 * 60 + 35)).toBe('07:35');
    expect(formatMinutesHHMM(16 * 60 + 54)).toBe('16:54');
  });

  it('extracts vibrant artwork hue while ignoring neutral black/white margins', () => {
    // 80 pixels of pure white + 40 pixels of rich emerald green (rgb 24, 168, 108 -> hue ~155 deg)
    const total = 120;
    const buf = new Uint8ClampedArray(total * 4);
    for (let i = 0; i < 80; i++) {
      buf[i * 4] = 250;
      buf[i * 4 + 1] = 250;
      buf[i * 4 + 2] = 250;
      buf[i * 4 + 3] = 255;
    }
    for (let i = 80; i < total; i++) {
      buf[i * 4] = 24;
      buf[i * 4 + 1] = 168;
      buf[i * 4 + 2] = 108;
      buf[i * 4 + 3] = 255;
    }
    const seed = extractHueAccentFromRgba(buf);
    expect(seed.accentHue).toBeGreaterThanOrEqual(140);
    expect(seed.accentHue).toBeLessThanOrEqual(170);
    expect(seed.accentSat).toBeGreaterThan(40);
  });

  it('builds readable light tokens for day and deep velvet tokens for night', () => {
    const seed = { ambientHue: 156, accentHue: 156, accentSat: 62 };
    const day = buildThemeTokens(seed, 'day');
    const night = buildThemeTokens(seed, 'night');

    expect(day['--bg']).toContain('95');
    expect(night['--bg']).toContain('7.5%');
    expect(day['--accent-fg']).toBe('#FFFFFF');
    expect(night['--accent-fg']).toContain('8%');
  });
});
