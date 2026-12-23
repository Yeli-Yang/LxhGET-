export type ColorScheme = 'day' | 'night';
export type SchemeMode = 'auto' | 'day' | 'night';

export interface BeijingSunTimes {
  sunriseMinutes: number;
  sunsetMinutes: number;
  sunriseText: string;
  sunsetText: string;
}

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

const BEIJING_LAT_DEG = 39.9042;
const BEIJING_LON_DEG = 116.4074;
const CST_OFFSET_MIN = 8 * 60;
const CST_OFFSET_MS = CST_OFFSET_MIN * 60 * 1000;
const MS_PER_DAY = 86_400_000;
const DEG_TO_RAD = Math.PI / 180;
const RAD_TO_DEG = 180 / Math.PI;
const OFFICIAL_ZENITH_RAD = 90.833 * DEG_TO_RAD;
const SCHEME_STORAGE_KEY = 'lxh_scheme_mode';

const paletteCache = new Map<string, PaletteSeed>();

export function formatMinutesHHMM(totalMinutes: number): string {
  const rounded = ((Math.round(totalMinutes) % 1440) + 1440) % 1440;
  const hh = String(Math.floor(rounded / 60)).padStart(2, '0');
  const mm = String(rounded % 60).padStart(2, '0');
  return `${hh}:${mm}`;
}

/**
 * Computes Beijing (39.9042°N, 116.4074°E, UTC+8) astronomical sunrise & sunset
 * using NOAA solar position equations (official zenith 90.833°, ~1 min accuracy).
 */
export function getBeijingSunTimes(now: Date = new Date()): BeijingSunTimes {
  const cst = new Date(now.getTime() + CST_OFFSET_MS);
  const year = cst.getUTCFullYear();
  const month = cst.getUTCMonth() + 1;
  const day = cst.getUTCDate();

  // Beijing local noon (12:00 UTC+8 = 04:00 UTC)
  const noonUtcMs = Date.UTC(year, month - 1, day, 4, 0, 0);
  const jd = noonUtcMs / MS_PER_DAY + 2440587.5;
  const jc = (jd - 2451545) / 36525;

  const l0Deg = (((280.46646 + jc * (36000.76983 + jc * 0.0003032)) % 360) + 360) % 360;
  const mDeg = 357.52911 + jc * (35999.05029 - 0.0001537 * jc);
  const mRad = mDeg * DEG_TO_RAD;
  const l0Rad = l0Deg * DEG_TO_RAD;
  const e = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc);

  const cDeg =
    Math.sin(mRad) * (1.914602 - jc * (0.004817 + 0.000014 * jc)) +
    Math.sin(2 * mRad) * (0.019993 - 0.000101 * jc) +
    Math.sin(3 * mRad) * 0.000289;
  const sunTrueLon = l0Deg + cDeg;
  const omegaRad = (125.04 - 1934.136 * jc) * DEG_TO_RAD;
  const sunAppLonRad = (sunTrueLon - 0.00569 - 0.00478 * Math.sin(omegaRad)) * DEG_TO_RAD;

  const meanObliqDeg =
    23 + (26 + (21.448 - jc * (46.815 + jc * (0.00059 - jc * 0.001813))) / 60) / 60;
  const obliqCorrRad = (meanObliqDeg + 0.00256 * Math.cos(omegaRad)) * DEG_TO_RAD;

  const declRad = Math.asin(Math.sin(obliqCorrRad) * Math.sin(sunAppLonRad));

  const y = Math.tan(obliqCorrRad / 2) ** 2;
  const eqTimeMin =
    4 *
    RAD_TO_DEG *
    (y * Math.sin(2 * l0Rad) -
      2 * e * Math.sin(mRad) +
      4 * e * y * Math.sin(mRad) * Math.cos(2 * l0Rad) -
      0.5 * y * y * Math.sin(4 * l0Rad) -
      1.25 * e * e * Math.sin(2 * mRad));

  const latRad = BEIJING_LAT_DEG * DEG_TO_RAD;
  const cosHa =
    Math.cos(OFFICIAL_ZENITH_RAD) / (Math.cos(latRad) * Math.cos(declRad)) -
    Math.tan(latRad) * Math.tan(declRad);
  const haDeg = Math.acos(Math.max(-1, Math.min(1, cosHa))) * RAD_TO_DEG;

  const solarNoonMin = 720 - 4 * BEIJING_LON_DEG - eqTimeMin + CST_OFFSET_MIN;
  const sunriseMinutes = solarNoonMin - 4 * haDeg;
  const sunsetMinutes = solarNoonMin + 4 * haDeg;

  return {
    sunriseMinutes,
    sunsetMinutes,
    sunriseText: formatMinutesHHMM(sunriseMinutes),
    sunsetText: formatMinutesHHMM(sunsetMinutes),
  };
}

/** Automatically selects light palette between Beijing sunrise and sunset, dark palette outside. */
export function resolveAutoScheme(now: Date = new Date()): ColorScheme {
  const cst = new Date(now.getTime() + CST_OFFSET_MS);
  const cstMinutes = cst.getUTCHours() * 60 + cst.getUTCMinutes() + cst.getUTCSeconds() / 60;
  const { sunriseMinutes, sunsetMinutes } = getBeijingSunTimes(now);
  return cstMinutes >= sunriseMinutes && cstMinutes < sunsetMinutes ? 'day' : 'night';
}

export function resolveSchemeForMode(mode: SchemeMode, now: Date = new Date()): ColorScheme {
  return mode === 'auto' ? resolveAutoScheme(now) : mode;
}

export function loadSavedSchemeMode(): SchemeMode {
  try {
    const raw = window.localStorage.getItem(SCHEME_STORAGE_KEY);
    if (raw === 'auto' || raw === 'day' || raw === 'night') {
      return raw;
    }
  } catch {
    // Ignore storage access errors in private browsing
  }
  return 'auto';
}

export function saveSchemeMode(mode: SchemeMode): void {
  try {
    window.localStorage.setItem(SCHEME_STORAGE_KEY, mode);
  } catch {
    // Ignore storage access errors
  }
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
      '--seg-track': `hsla(${h}, 20%, 16%, 0.065)`,
      '--seg-thumb': `hsla(${h}, 30%, 100%, 0.96)`,
      '--ink': `hsl(${h}, 26%, 11%)`,
      '--ink-soft': `hsl(${h}, 14%, 42%)`,
      '--ink-faint': `hsl(${h}, 10%, 56%)`,
      '--accent': `hsl(${ah}, ${btnSat}%, 36%)`,
      '--accent-hover': `hsl(${ah}, ${Math.min(78, btnSat + 4)}%, 29%)`,
      '--accent-soft': `hsla(${ah}, ${btnSat}%, 42%, 0.12)`,
      '--accent-fg': '#FFFFFF',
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
    '--seg-track': `hsla(${h}, 24%, 10%, 0.78)`,
    '--seg-thumb': `hsla(${h}, 22%, 28%, 0.92)`,
    '--ink': `hsl(${h}, 18%, 94%)`,
    '--ink-soft': `hsl(${h}, 12%, 64%)`,
    '--ink-faint': `hsl(${h}, 10%, 46%)`,
    '--accent': `hsl(${ah}, ${nightSat}%, 62%)`,
    '--accent-hover': `hsl(${ah}, ${Math.min(86, nightSat + 4)}%, 70%)`,
    '--accent-soft': `hsla(${ah}, ${nightSat}%, 60%, 0.18)`,
    '--accent-fg': `hsl(${ah}, 36%, 8%)`,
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
