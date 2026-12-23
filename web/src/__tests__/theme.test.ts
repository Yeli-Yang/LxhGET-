import { describe, expect, it } from 'vitest';
import {
  buildThemeTokens,
  extractHueAccentFromRgba,
  resolveAutoScheme,
} from '../theme';

describe('dynamic artwork theme and day/night auto switching', () => {
  it('switches automatically between day (06:00-18:59) and night (19:00-05:59)', () => {
    expect(resolveAutoScheme(new Date(2026, 11, 24, 5, 59))).toBe('night');
    expect(resolveAutoScheme(new Date(2026, 11, 24, 6, 0))).toBe('day');
    expect(resolveAutoScheme(new Date(2026, 11, 24, 14, 30))).toBe('day');
    expect(resolveAutoScheme(new Date(2026, 11, 24, 18, 59))).toBe('day');
    expect(resolveAutoScheme(new Date(2026, 11, 24, 19, 0))).toBe('night');
    expect(resolveAutoScheme(new Date(2026, 11, 24, 23, 45))).toBe('night');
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
