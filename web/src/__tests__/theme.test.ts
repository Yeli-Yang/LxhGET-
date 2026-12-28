import { describe, expect, it } from 'vitest';
import {
  BEIJING_LOCATION,
  buildThemeTokens,
  extractHueAccentFromRgba,
  formatMinutesHHMM,
  getBeijingSunTimes,
  getSchemeStorageKey,
  getSunTimesForLocation,
  resolveAutoScheme,
  resolveGeoLocationForTimezone,
  resolveLocalGeoLocation,
  resolveSchemeForMode,
} from '../theme';

describe('dynamic artwork theme and local sunrise/sunset auto switching', () => {
  it('computes accurate sunrise and sunset across Beijing four seasons', () => {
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

  it('computes accurate local sunrise/sunset for global cities including southern hemisphere and polar extremes', () => {
    // Tokyo (UTC+9) winter Dec 24: sunrise ~06:48, sunset ~16:33 JST
    const tokyoLoc = resolveGeoLocationForTimezone('Asia/Tokyo', 540);
    expect(tokyoLoc.source).toBe('timezone');
    const tokyo = getSunTimesForLocation(tokyoLoc, new Date('2026-12-24T12:00:00+09:00'), 540);
    expect(tokyo.sunriseMinutes).toBeGreaterThanOrEqual(6 * 60 + 43);
    expect(tokyo.sunriseMinutes).toBeLessThanOrEqual(6 * 60 + 53);
    expect(tokyo.sunsetMinutes).toBeGreaterThanOrEqual(16 * 60 + 28);
    expect(tokyo.sunsetMinutes).toBeLessThanOrEqual(16 * 60 + 38);

    // New York (UTC-5) winter Dec 24: sunrise ~07:18, sunset ~16:33 EST
    const nyLoc = resolveGeoLocationForTimezone('America/New_York', -300);
    const ny = getSunTimesForLocation(nyLoc, new Date('2026-12-24T12:00:00-05:00'), -300);
    expect(ny.sunriseMinutes).toBeGreaterThanOrEqual(7 * 60 + 13);
    expect(ny.sunriseMinutes).toBeLessThanOrEqual(7 * 60 + 23);
    expect(ny.sunsetMinutes).toBeGreaterThanOrEqual(16 * 60 + 28);
    expect(ny.sunsetMinutes).toBeLessThanOrEqual(16 * 60 + 38);

    // Sydney (UTC+11) Dec 24 is summer: sunrise ~05:41, sunset ~20:07 AEDT
    const sydLoc = resolveGeoLocationForTimezone('Australia/Sydney', 660);
    const syd = getSunTimesForLocation(sydLoc, new Date('2026-12-24T12:00:00+11:00'), 660);
    expect(syd.sunriseMinutes).toBeGreaterThanOrEqual(5 * 60 + 35);
    expect(syd.sunriseMinutes).toBeLessThanOrEqual(5 * 60 + 47);
    expect(syd.sunsetMinutes).toBeGreaterThanOrEqual(20 * 60 + 1);
    expect(syd.sunsetMinutes).toBeLessThanOrEqual(20 * 60 + 13);

    // Unlisted timezone falls back cleanly to UTC meridian estimation
    const unknownLoc = resolveGeoLocationForTimezone('Etc/Unknown_Test', -420);
    expect(unknownLoc.source).toBe('fallback');
    expect(unknownLoc.lon).toBeCloseTo(-105, 1);

    // Arctic polar day & polar night (Longyearbyen 78.22°N)
    const arctic = { lat: 78.22, lon: 15.63, label: '北极', source: 'fallback' as const };
    expect(resolveAutoScheme(new Date('2026-06-21T02:00:00+02:00'), arctic, 120)).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-22T12:00:00+01:00'), arctic, 60)).toBe('night');
  });

  it('switches automatically using real local sunrise/sunset boundaries', () => {
    // Beijing Winter (Dec 24): sunrise ~07:35, sunset ~16:54 CST
    expect(resolveAutoScheme(new Date('2026-12-24T07:00:00+08:00'), BEIJING_LOCATION, 480)).toBe('night');
    expect(resolveAutoScheme(new Date('2026-12-24T07:45:00+08:00'), BEIJING_LOCATION, 480)).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-24T16:40:00+08:00'), BEIJING_LOCATION, 480)).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-24T17:10:00+08:00'), BEIJING_LOCATION, 480)).toBe('night');

    // Chengdu (30.57°N, 104.07°E, UTC+8) Dec 24: sunrise ~07:57, sunset ~18:04 CST
    const chengdu = { lat: 30.57, lon: 104.07, label: '成都', source: 'timezone' as const };
    expect(resolveAutoScheme(new Date('2026-12-24T17:30:00+08:00'), chengdu, 480)).toBe('day');
    expect(resolveAutoScheme(new Date('2026-12-24T18:20:00+08:00'), chengdu, 480)).toBe('night');
  });

  it('resolves zero-permission timezone location and namespaces scheme storage key', () => {
    const loc = resolveLocalGeoLocation(new Date('2026-12-24T12:00:00Z'));
    expect(['timezone', 'fallback']).toContain(loc.source);
    expect(getSchemeStorageKey('lxh-solar-terms')).toBe('lxh-solar-terms_scheme_mode');
    expect(getSchemeStorageKey('custom-gallery')).toBe('custom-gallery_scheme_mode');
  });

  it('resolves explicit day/night overrides and auto mode consistently', () => {
    const winterEvening = new Date('2026-12-24T18:00:00+08:00');
    expect(resolveSchemeForMode('auto', winterEvening, BEIJING_LOCATION, 480)).toBe('night');
    expect(resolveSchemeForMode('day', winterEvening, BEIJING_LOCATION, 480)).toBe('day');
    expect(resolveSchemeForMode('night', winterEvening, BEIJING_LOCATION, 480)).toBe('night');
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

  it('builds genuinely translucent Liquid Glass tokens for day and night', () => {
    const seed = { ambientHue: 156, accentHue: 156, accentSat: 62 };
    const day = buildThemeTokens(seed, 'day');
    const night = buildThemeTokens(seed, 'night');

    expect(day['--bg']).toContain('92.5%');
    expect(night['--bg']).toContain('7.5%');
    expect(day['--accent-fg']).toBe('#FFFFFF');
    expect(night['--accent-fg']).toBe('#FFFFFF');
    // True translucent Liquid Glass alpha (< 0.50), never opaque paint
    expect(day['--glass-clear-bot']).toContain('0.06');
    expect(night['--glass-clear-bot']).toContain('0.05');
    expect(day['--glass-accent-mid']).toContain('0.34');
    expect(night['--glass-accent-mid']).toContain('0.34');
  });
});
