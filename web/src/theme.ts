export type ColorScheme = 'day' | 'night';

export interface PaletteSeed {
  ambientHue: number;
  accentHue: number;
  accentSat: number;
}

export const DEFAULT_PALETTE: PaletteSeed = {
  ambientHue: 158,
  accentHue: 156,
  accentSat: 58,
};

const paletteCache = new Map<string, PaletteSeed>();

/** Automatically selects light palette during daytime (06:00–18:59) and dark palette at night. */
export function resolveAutoScheme(now: Date = new Date()): ColorScheme {
  const hour = now.getHours();
  return hour >= 6 && hour < 19 ? 'day' : 'night';
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rf = r / 255;
  const gf = g / 255;
  const bf = b / 255;
  const max = Math.max(rf, gf, bf);
  const min = Math.min(rf, gf, bf);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h = 0;
  if (max === rf) h = ((gf - bf) / d + (gf < bf ? 6 : 0)) * 60;
  else if (max === gf) h = ((bf - rf) / d + 2) * 60;
  else h = ((rf - gf) / d + 4) * 60;
  return [h, s, l];
}

/**
 * Extracts dominant ambient hue and expressive vibrant accent color directly
 * from sampled artwork RGBA bytes while filtering out neutral white/black margins.
 */
export function extractHueAccentFromRgba(rgba: Uint8ClampedArray): PaletteSeed {
  const buckets = 24;
  const accentWeights = new Float64Array(buckets);
  const ambientWeights = new Float64Array(buckets);
  const satSums = new Float64Array(buckets);

  for (let i = 0; i < rgba.length; i += 4) {
    const a = rgba[i + 3];
    if (a < 128) continue;
    const [h, s, l] = rgbToHsl(rgba[i], rgba[i + 1], rgba[i + 2]);
    if (l < 0.08 || l > 0.94) continue;

    const bucket = Math.floor(((h % 360) + 360) % 360 / (360 / buckets)) % buckets;
    const midLightWeight = 1 - Math.abs(l - 0.52) * 1.4;
    if (midLightWeight <= 0) continue;

    if (s > 0.1) {
      ambientWeights[bucket] += (0.25 + s) * midLightWeight;
    }
    if (s > 0.22) {
      const w = Math.pow(s, 1.35) * midLightWeight;
      accentWeights[bucket] += w;
      satSums[bucket] += s * w;
    }
  }

  let bestAccent = -1;
  let bestAccentW = 0;
  let bestAmbient = -1;
  let bestAmbientW = 0;

  for (let b = 0; b < buckets; b++) {
    if (accentWeights[b] > bestAccentW) {
      bestAccentW = accentWeights[b];
      bestAccent = b;
    }
    if (ambientWeights[b] > bestAmbientW) {
      bestAmbientW = ambientWeights[b];
      bestAmbient = b;
    }
  }

  if (bestAccent === -1 && bestAmbient === -1) {
    return DEFAULT_PALETTE;
  }

  const chosenAccent = bestAccent !== -1 ? bestAccent : bestAmbient;
  const chosenAmbient = bestAmbient !== -1 ? bestAmbient : chosenAccent;
  const accentHue = Math.round((chosenAccent + 0.5) * (360 / buckets)) % 360;
  const ambientHue = Math.round((chosenAmbient + 0.5) * (360 / buckets)) % 360;
  const avgSat =
    bestAccent !== -1 && bestAccentW > 0
      ? Math.round((satSums[bestAccent] / bestAccentW) * 100)
      : 54;

  return {
    ambientHue,
    accentHue,
    accentSat: Math.max(38, Math.min(82, avgSat)),
  };
}

export function extractPaletteFromImage(img: HTMLImageElement): PaletteSeed | null {
  const key = img.currentSrc || img.src;
  if (!key) return null;
  const cached = paletteCache.get(key);
  if (cached) return cached;
  if (!img.complete || img.naturalWidth === 0) return null;

  try {
    const canvas = document.createElement('canvas');
    const size = 48;
    canvas.width = size;
    canvas.height = size;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return null;
    ctx.drawImage(img, 0, 0, size, size);
    const data = ctx.getImageData(0, 0, size, size).data;
    const seed = extractHueAccentFromRgba(data);
    paletteCache.set(key, seed);
    return seed;
  } catch {
    return null;
  }
}

export function buildThemeTokens(seed: PaletteSeed, scheme: ColorScheme): Record<string, string> {
  const h = seed.ambientHue;
  const ah = seed.accentHue;
  const as = seed.accentSat;

  if (scheme === 'day') {
    const btnSat = Math.max(44, Math.min(72, as));
    return {
      '--bg': `hsl(${h}, 24%, 95.5%)`,
      '--bg-glow-1': `hsla(${ah}, 68%, 74%, 0.36)`,
      '--bg-glow-2': `hsla(${h}, 50%, 82%, 0.30)`,
      '--surface': `hsla(${h}, 26%, 100%, 0.76)`,
      '--surface-strong': `hsla(${h}, 24%, 100%, 0.92)`,
      '--surface-border': `hsla(${h}, 20%, 14%, 0.09)`,
      '--surface-highlight': `hsla(${h}, 30%, 100%, 0.85)`,
      '--ink': `hsl(${h}, 26%, 11%)`,
      '--ink-soft': `hsl(${h}, 14%, 42%)`,
      '--ink-faint': `hsl(${h}, 10%, 56%)`,
      '--accent': `hsl(${ah}, ${btnSat}%, 36%)`,
      '--accent-hover': `hsl(${ah}, ${Math.min(78, btnSat + 4)}%, 29%)`,
      '--accent-soft': `hsla(${ah}, ${btnSat}%, 42%, 0.12)`,
      '--accent-fg': '#FFFFFF',
      '--heixiu-fill': '#14171A',
      '--heixiu-rim': 'rgba(20, 23, 26, 0.08)',
      '--backdrop': `hsla(${h}, 22%, 94%, 0.84)`,
      '--card-shadow': `0 28px 68px -20px hsla(${h}, 42%, 16%, 0.28), 0 8px 22px -10px hsla(${h}, 28%, 12%, 0.14)`,
      '--card-shadow-side': `0 16px 38px -16px hsla(${h}, 30%, 14%, 0.22)`,
    };
  }

  const nightSat = Math.max(52, Math.min(82, as + 6));
  return {
    '--bg': `hsl(${h}, 26%, 7.5%)`,
    '--bg-glow-1': `hsla(${ah}, 72%, 52%, 0.28)`,
    '--bg-glow-2': `hsla(${h}, 56%, 34%, 0.22)`,
    '--surface': `hsla(${h}, 22%, 15%, 0.74)`,
    '--surface-strong': `hsla(${h}, 22%, 14%, 0.92)`,
    '--surface-border': `hsla(${h}, 35%, 88%, 0.12)`,
    '--surface-highlight': `hsla(${h}, 40%, 92%, 0.16)`,
    '--ink': `hsl(${h}, 18%, 94%)`,
    '--ink-soft': `hsl(${h}, 12%, 64%)`,
    '--ink-faint': `hsl(${h}, 10%, 46%)`,
    '--accent': `hsl(${ah}, ${nightSat}%, 62%)`,
    '--accent-hover': `hsl(${ah}, ${Math.min(86, nightSat + 4)}%, 70%)`,
    '--accent-soft': `hsla(${ah}, ${nightSat}%, 60%, 0.18)`,
    '--accent-fg': `hsl(${ah}, 36%, 8%)`,
    '--heixiu-fill': '#13161A',
    '--heixiu-rim': `hsla(${ah}, 62%, 72%, 0.42)`,
    '--backdrop': `hsla(${h}, 28%, 5%, 0.84)`,
    '--card-shadow': `0 34px 82px -16px rgba(0, 0, 0, 0.74), 0 0 46px -12px hsla(${ah}, 72%, 52%, 0.28)`,
    '--card-shadow-side': `0 20px 44px -14px rgba(0, 0, 0, 0.56)`,
  };
}

export function applyTheme(seed: PaletteSeed, scheme: ColorScheme): void {
  const root = document.documentElement;
  root.dataset.scheme = scheme;
  const tokens = buildThemeTokens(seed, scheme);
  for (const [prop, val] of Object.entries(tokens)) {
    root.style.setProperty(prop, val);
  }
  const themeMeta = document.querySelector('meta[name="theme-color"]');
  if (themeMeta) {
    themeMeta.setAttribute('content', tokens['--bg']);
  }
}
