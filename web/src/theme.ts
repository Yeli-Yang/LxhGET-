export type ColorScheme = 'day' | 'night';
export type SchemeMode = 'auto' | 'day' | 'night';

export interface GeoLocation {
  lat: number;
  lon: number;
  label: string;
  source: 'geolocation' | 'timezone' | 'fallback';
}

export interface SunTimes {
  sunriseMinutes: number;
  sunsetMinutes: number;
  sunriseText: string;
  sunsetText: string;
  polarState: 'normal' | 'polar_day' | 'polar_night';
  location: GeoLocation;
}

export type BeijingSunTimes = SunTimes;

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

export const BEIJING_LOCATION: GeoLocation = {
  lat: 39.9042,
  lon: 116.4074,
  label: '北京',
  source: 'timezone',
};

const CST_OFFSET_MIN = 8 * 60;
const MS_PER_DAY = 86_400_000;
const DEG_TO_RAD = Math.PI / 180;
const RAD_TO_DEG = 180 / Math.PI;
const OFFICIAL_ZENITH_RAD = 90.833 * DEG_TO_RAD;
const SCHEME_STORAGE_KEY = 'lxh_scheme_mode';
const GEO_STORAGE_KEY = 'lxh_geo_coords';
const GEO_CACHE_TTL_MS = 7 * MS_PER_DAY;

/** Representative city coordinates for major IANA timezones (zero-permission instant fallback). */
const TIMEZONE_COORDS: Readonly<Record<string, readonly [number, number, string]>> = {
  // Greater China & East Asia
  'Asia/Shanghai': [39.9042, 116.4074, '东八区'],
  'Asia/Chongqing': [29.563, 106.5516, '重庆'],
  'Asia/Harbin': [45.8038, 126.535, '哈尔滨'],
  'Asia/Urumqi': [43.8256, 87.6168, '乌鲁木齐'],
  'Asia/Hong_Kong': [22.3193, 114.1694, '香港'],
  'Asia/Macau': [22.1987, 113.5439, '澳门'],
  'Asia/Taipei': [25.033, 121.5654, '台北'],
  'Asia/Tokyo': [35.6762, 139.6503, '东京'],
  'Asia/Seoul': [37.5665, 126.978, '首尔'],
  // Southeast, South & West Asia
  'Asia/Singapore': [1.3521, 103.8198, '新加坡'],
  'Asia/Kuala_Lumpur': [3.139, 101.6869, '吉隆坡'],
  'Asia/Bangkok': [13.7563, 100.5018, '曼谷'],
  'Asia/Ho_Chi_Minh': [10.8231, 106.6297, '胡志明市'],
  'Asia/Saigon': [10.8231, 106.6297, '胡志明市'],
  'Asia/Jakarta': [-6.2088, 106.8456, '雅加达'],
  'Asia/Manila': [14.5995, 120.9842, '马尼拉'],
  'Asia/Kolkata': [28.6139, 77.209, '新德里'],
  'Asia/Calcutta': [28.6139, 77.209, '新德里'],
  'Asia/Karachi': [24.8607, 67.0011, '卡拉奇'],
  'Asia/Dubai': [25.2048, 55.2708, '迪拜'],
  'Asia/Riyadh': [24.7136, 46.6753, '利雅得'],
  'Asia/Jerusalem': [31.7683, 35.2137, '耶路撒冷'],
  'Asia/Almaty': [43.222, 76.8512, '阿拉木图'],
  // Europe
  'Europe/London': [51.5074, -0.1278, '伦敦'],
  'Europe/Dublin': [53.3498, -6.2603, '都柏林'],
  'Europe/Lisbon': [38.7223, -9.1393, '里斯本'],
  'Europe/Paris': [48.8566, 2.3522, '巴黎'],
  'Europe/Berlin': [52.52, 13.405, '柏林'],
  'Europe/Amsterdam': [52.3676, 4.9041, '阿姆斯特丹'],
  'Europe/Brussels': [50.8503, 4.3517, '布鲁塞尔'],
  'Europe/Zurich': [47.3769, 8.5417, '苏黎世'],
  'Europe/Vienna': [48.2082, 16.3738, '维也纳'],
  'Europe/Rome': [41.9028, 12.4964, '罗马'],
  'Europe/Madrid': [40.4168, -3.7038, '马德里'],
  'Europe/Stockholm': [59.3293, 18.0686, '斯德哥尔摩'],
  'Europe/Oslo': [59.9139, 10.7522, '奥斯陆'],
  'Europe/Copenhagen': [55.6761, 12.5683, '哥本哈根'],
  'Europe/Helsinki': [60.1699, 24.9384, '赫尔辛基'],
  'Europe/Warsaw': [52.2297, 21.0122, '华沙'],
  'Europe/Prague': [50.0755, 14.4378, '布拉格'],
  'Europe/Athens': [37.9838, 23.7275, '雅典'],
  'Europe/Istanbul': [41.0082, 28.9784, '伊斯坦布尔'],
  'Europe/Moscow': [55.7558, 37.6173, '莫斯科'],
  'Europe/Kyiv': [50.4501, 30.5234, '基辅'],
  // Americas
  'America/New_York': [40.7128, -74.006, '纽约'],
  'America/Toronto': [43.6532, -79.3832, '多伦多'],
  'America/Detroit': [42.3314, -83.0458, '底特律'],
  'America/Chicago': [41.8781, -87.6298, '芝加哥'],
  'America/Mexico_City': [19.4326, -99.1332, '墨西哥城'],
  'America/Denver': [39.7392, -104.9903, '丹佛'],
  'America/Phoenix': [33.4484, -112.074, '凤凰城'],
  'America/Los_Angeles': [34.0522, -118.2437, '洛杉矶'],
  'America/Vancouver': [49.2827, -123.1207, '温哥华'],
  'America/Anchorage': [61.2181, -149.9003, '安克雷奇'],
  'Pacific/Honolulu': [21.3069, -157.8583, '檀香山'],
  'America/Sao_Paulo': [-23.5505, -46.6333, '圣保罗'],
  'America/Argentina/Buenos_Aires': [-34.6037, -58.3816, '布宜诺斯艾利斯'],
  'America/Santiago': [-33.4489, -70.6693, '圣地亚哥'],
  'America/Bogota': [4.711, -74.0721, '波哥大'],
  'America/Lima': [-12.0464, -77.0428, '利马'],
  // Oceania & Africa
  'Australia/Sydney': [-33.8688, 151.2093, '悉尼'],
  'Australia/Melbourne': [-37.8136, 144.9631, '墨尔本'],
  'Australia/Brisbane': [-27.4698, 153.0251, '布里斯班'],
  'Australia/Adelaide': [-34.9285, 138.6007, '阿德莱德'],
  'Australia/Perth': [-31.9505, 115.8605, '珀斯'],
  'Pacific/Auckland': [-36.8485, 174.7633, '奥克兰'],
  'Africa/Cairo': [30.0444, 31.2357, '开罗'],
  'Africa/Johannesburg': [-26.2041, 28.0473, '约翰内斯堡'],
  'Africa/Lagos': [6.5244, 3.3792, '拉各斯'],
  'Africa/Nairobi': [-1.2921, 36.8219, '内罗毕'],
};

const SOUTHERN_TZ_PREFIXES = [
  'Australia/',
  'Antarctica/',
  'Pacific/Auckland',
  'America/Argentina',
  'America/Santiago',
  'America/Sao_Paulo',
  'Africa/Johannesburg',
];

const paletteCache = new Map<string, PaletteSeed>();

export function formatMinutesHHMM(totalMinutes: number): string {
  const rounded = ((Math.round(totalMinutes) % 1440) + 1440) % 1440;
  const hh = String(Math.floor(rounded / 60)).padStart(2, '0');
  const mm = String(rounded % 60).padStart(2, '0');
  return `${hh}:${mm}`;
}

export function resolveGeoLocationForTimezone(
  timeZone: string | undefined,
  utcOffsetMinutes: number,
): GeoLocation {
  if (timeZone && timeZone in TIMEZONE_COORDS) {
    const [lat, lon, label] = TIMEZONE_COORDS[timeZone];
    return { lat, lon, label, source: 'timezone' };
  }

  const rawLon = (utcOffsetMinutes / 60) * 15;
  const lon = ((((rawLon + 180) % 360) + 360) % 360) - 180;
  const isSouth = Boolean(timeZone && SOUTHERN_TZ_PREFIXES.some((p) => timeZone.startsWith(p)));
  return {
    lat: isSouth ? -30 : 35,
    lon: Math.round(lon * 10) / 10,
    label: '当地时区',
    source: 'fallback',
  };
}

export function loadCachedGeoLocation(nowMs: number = Date.now()): GeoLocation | null {
  try {
    const raw = window.localStorage.getItem(GEO_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { lat?: unknown; lon?: unknown; savedAt?: unknown };
    if (
      typeof parsed.lat === 'number' &&
      typeof parsed.lon === 'number' &&
      typeof parsed.savedAt === 'number' &&
      Math.abs(parsed.lat) <= 90 &&
      Math.abs(parsed.lon) <= 180 &&
      nowMs - parsed.savedAt <= GEO_CACHE_TTL_MS
    ) {
      return {
        lat: parsed.lat,
        lon: parsed.lon,
        label: '当地',
        source: 'geolocation',
      };
    }
  } catch {
    // Ignore invalid/blocked storage
  }
  return null;
}

export function saveCachedGeoLocation(lat: number, lon: number, nowMs: number = Date.now()): GeoLocation {
  // Round to 0.1 deg (~11 km) for privacy while keeping sunrise/sunset within ~30 seconds
  const roundedLat = Math.round(Math.max(-90, Math.min(90, lat)) * 10) / 10;
  const roundedLon = Math.round(Math.max(-180, Math.min(180, lon)) * 10) / 10;
  try {
    window.localStorage.setItem(
      GEO_STORAGE_KEY,
      JSON.stringify({ lat: roundedLat, lon: roundedLon, savedAt: nowMs }),
    );
  } catch {
    // Ignore storage errors
  }
  return {
    lat: roundedLat,
    lon: roundedLon,
    label: '当地',
    source: 'geolocation',
  };
}

export function resolveLocalGeoLocation(now: Date = new Date()): GeoLocation {
  if (typeof window !== 'undefined') {
    const cached = loadCachedGeoLocation(now.getTime());
    if (cached) return cached;
  }

  let tz: string | undefined;
  try {
    tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
  } catch {
    tz = undefined;
  }
  return resolveGeoLocationForTimezone(tz, -now.getTimezoneOffset());
}

/**
 * Computes astronomical sunrise & sunset for any geographic location & timezone offset
 * using NOAA solar position equations (official zenith 90.833°, ~1 min accuracy).
 */
export function getSunTimesForLocation(
  location: GeoLocation,
  now: Date = new Date(),
  utcOffsetMinutes?: number,
): SunTimes {
  const offsetMin = utcOffsetMinutes ?? -now.getTimezoneOffset();
  const local = new Date(now.getTime() + offsetMin * 60_000);
  const year = local.getUTCFullYear();
  const month = local.getUTCMonth() + 1;
  const day = local.getUTCDate();

  // Local standard noon expressed in UTC milliseconds
  const noonUtcMs = Date.UTC(year, month - 1, day, 12, 0, 0) - offsetMin * 60_000;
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

  // Clamp latitude slightly away from ±90° to avoid tan(±90°) singularity
  const clampedLat = Math.max(-89.9, Math.min(89.9, location.lat));
  const latRad = clampedLat * DEG_TO_RAD;
  const cosHa =
    Math.cos(OFFICIAL_ZENITH_RAD) / (Math.cos(latRad) * Math.cos(declRad)) -
    Math.tan(latRad) * Math.tan(declRad);

  if (cosHa < -1) {
    return {
      sunriseMinutes: 0,
      sunsetMinutes: 1440,
      sunriseText: '00:00',
      sunsetText: '24:00',
      polarState: 'polar_day',
      location,
    };
  }
  if (cosHa > 1) {
    return {
      sunriseMinutes: 720,
      sunsetMinutes: 720,
      sunriseText: '--:--',
      sunsetText: '--:--',
      polarState: 'polar_night',
      location,
    };
  }

  const haDeg = Math.acos(cosHa) * RAD_TO_DEG;
  const solarNoonMin = 720 - 4 * location.lon - eqTimeMin + offsetMin;
  const sunriseMinutes = solarNoonMin - 4 * haDeg;
  const sunsetMinutes = solarNoonMin + 4 * haDeg;

  return {
    sunriseMinutes,
    sunsetMinutes,
    sunriseText: formatMinutesHHMM(sunriseMinutes),
    sunsetText: formatMinutesHHMM(sunsetMinutes),
    polarState: 'normal',
    location,
  };
}

export function getBeijingSunTimes(now: Date = new Date()): SunTimes {
  return getSunTimesForLocation(BEIJING_LOCATION, now, CST_OFFSET_MIN);
}

export function getLocalSunTimes(now: Date = new Date()): SunTimes {
  return getSunTimesForLocation(resolveLocalGeoLocation(now), now);
}

/** Automatically selects light palette between local sunrise and sunset, dark palette outside. */
export function resolveAutoScheme(
  now: Date = new Date(),
  location?: GeoLocation,
  utcOffsetMinutes?: number,
): ColorScheme {
  const loc = location ?? resolveLocalGeoLocation(now);
  const offsetMin = utcOffsetMinutes ?? -now.getTimezoneOffset();
  const sun = getSunTimesForLocation(loc, now, offsetMin);
  if (sun.polarState === 'polar_day') return 'day';
  if (sun.polarState === 'polar_night') return 'night';

  const local = new Date(now.getTime() + offsetMin * 60_000);
  const localMinutes = local.getUTCHours() * 60 + local.getUTCMinutes() + local.getUTCSeconds() / 60;
  const inDay =
    (localMinutes >= sun.sunriseMinutes && localMinutes < sun.sunsetMinutes) ||
    (sun.sunsetMinutes > 1440 && localMinutes + 1440 < sun.sunsetMinutes) ||
    (sun.sunriseMinutes < 0 && localMinutes - 1440 >= sun.sunriseMinutes);
  return inDay ? 'day' : 'night';
}

export function resolveSchemeForMode(
  mode: SchemeMode,
  now: Date = new Date(),
  location?: GeoLocation,
  utcOffsetMinutes?: number,
): ColorScheme {
  return mode === 'auto' ? resolveAutoScheme(now, location, utcOffsetMinutes) : mode;
}

/** Silently refreshes coarse coordinates ONLY if browser geolocation was already granted (zero prompt). */
export function refreshGeoSilentlyIfGranted(onUpdate: (loc: GeoLocation) => void): void {
  if (typeof navigator === 'undefined' || !navigator.geolocation || !navigator.permissions?.query) {
    return;
  }
  navigator.permissions
    .query({ name: 'geolocation' })
    .then((status) => {
      if (status.state !== 'granted') return;
      navigator.geolocation.getCurrentPosition(
        (pos) => {
          const saved = saveCachedGeoLocation(pos.coords.latitude, pos.coords.longitude);
          onUpdate(saved);
        },
        () => {
          // Silently keep timezone estimation
        },
        { enableHighAccuracy: false, maximumAge: 6 * 3600 * 1000, timeout: 5000 },
      );
    })
    .catch(() => {
      // Permissions API unavailable or blocked; silently ignore
    });
}

/** Opt-in coarse geolocation request (called only on explicit second click of active A mode). */
export function requestCoarseGeoLocation(
  onUpdate: (loc: GeoLocation) => void,
  onDone?: () => void,
): void {
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    onDone?.();
    return;
  }
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      const saved = saveCachedGeoLocation(pos.coords.latitude, pos.coords.longitude);
      onUpdate(saved);
      onDone?.();
    },
    () => {
      onDone?.();
    },
    { enableHighAccuracy: false, maximumAge: 6 * 3600 * 1000, timeout: 8000 },
  );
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
      '--bg': `hsl(${h}, 26%, 92.5%)`,
      '--bg-glow-1': `hsla(${ah}, 82%, 64%, 0.54)`,
      '--bg-glow-2': `hsla(${h}, 70%, 66%, 0.46)`,
      '--bg-glow-3': `hsla(${(ah + 28) % 360}, 78%, 68%, 0.42)`,
      '--surface': `hsla(${h}, 30%, 100%, 0.34)`,
      '--surface-strong': `hsla(${h}, 26%, 100%, 0.64)`,
      '--surface-border': `hsla(${h}, 22%, 14%, 0.13)`,
      '--surface-highlight': `rgba(255, 255, 255, 0.90)`,
      '--seg-track': `rgba(255, 255, 255, 0.16)`,
      '--seg-thumb': `rgba(255, 255, 255, 0.46)`,
      '--glass-accent-top': `hsla(${ah}, ${Math.min(86, btnSat + 10)}%, 42%, 0.44)`,
      '--glass-accent-mid': `hsla(${ah}, ${Math.min(84, btnSat + 4)}%, 33%, 0.34)`,
      '--glass-accent-bot': `hsla(${ah}, ${Math.min(86, btnSat + 8)}%, 26%, 0.48)`,
      '--glass-accent-rim': `rgba(255, 255, 255, 0.86)`,
      '--glass-accent-shadow': `0 16px 36px -12px hsla(${ah}, ${btnSat}%, 26%, 0.44), 0 0 0 1px hsla(${ah}, 40%, 18%, 0.18), 0 4px 12px -4px hsla(${ah}, 44%, 16%, 0.18)`,
      '--glass-clear-top': `rgba(255, 255, 255, 0.20)`,
      '--glass-clear-bot': `rgba(255, 255, 255, 0.06)`,
      '--glass-clear-hover': `rgba(255, 255, 255, 0.28)`,
      '--glass-rim': `rgba(255, 255, 255, 0.96)`,
      '--glass-rim-soft': `hsla(${h}, 24%, 18%, 0.16)`,
      '--glass-rim-outer': `hsla(${h}, 24%, 14%, 0.16)`,
      '--glass-specular': `rgba(255, 255, 255, 0.44)`,
      '--glass-caustic': `hsla(${ah}, 86%, 48%, 0.46)`,
      '--glass-caustic-soft': `hsla(${ah}, 80%, 54%, 0.28)`,
      '--glass-shadow': `0 14px 30px -12px hsla(${h}, 38%, 14%, 0.26), 0 0 0 1px hsla(${h}, 24%, 14%, 0.11), 0 2px 8px -2px hsla(${h}, 24%, 12%, 0.10)`,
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
    '--bg-glow-1': `hsla(${ah}, 78%, 54%, 0.38)`,
    '--bg-glow-2': `hsla(${h}, 62%, 38%, 0.32)`,
    '--bg-glow-3': `hsla(${(ah + 28) % 360}, 70%, 44%, 0.28)`,
    '--surface': `hsla(${h}, 24%, 18%, 0.42)`,
    '--surface-strong': `hsla(${h}, 22%, 16%, 0.72)`,
    '--surface-border': `rgba(255, 255, 255, 0.15)`,
    '--surface-highlight': `rgba(255, 255, 255, 0.26)`,
    '--seg-track': `rgba(255, 255, 255, 0.08)`,
    '--seg-thumb': `rgba(255, 255, 255, 0.22)`,
    '--glass-accent-top': `hsla(${ah}, ${Math.min(90, nightSat + 10)}%, 56%, 0.44)`,
    '--glass-accent-mid': `hsla(${ah}, ${nightSat}%, 46%, 0.34)`,
    '--glass-accent-bot': `hsla(${ah}, ${Math.min(88, nightSat + 6)}%, 38%, 0.46)`,
    '--glass-accent-rim': `hsla(${ah}, 95%, 88%, 0.68)`,
    '--glass-accent-shadow': `0 18px 40px -10px hsla(${ah}, ${nightSat}%, 44%, 0.46), 0 4px 14px -4px rgba(0, 0, 0, 0.52)`,
    '--glass-clear-top': `rgba(255, 255, 255, 0.16)`,
    '--glass-clear-bot': `rgba(255, 255, 255, 0.05)`,
    '--glass-clear-hover': `rgba(255, 255, 255, 0.24)`,
    '--glass-rim': `rgba(255, 255, 255, 0.62)`,
    '--glass-rim-soft': `rgba(255, 255, 255, 0.12)`,
    '--glass-rim-outer': `rgba(255, 255, 255, 0.18)`,
    '--glass-specular': `rgba(255, 255, 255, 0.44)`,
    '--glass-caustic': `hsla(${ah}, 92%, 72%, 0.44)`,
    '--glass-caustic-soft': `hsla(${ah}, 84%, 66%, 0.28)`,
    '--glass-shadow': `0 18px 38px -12px rgba(0, 0, 0, 0.66), 0 0 22px -6px hsla(${ah}, 72%, 54%, 0.22)`,
    '--ink': `hsl(${h}, 18%, 95%)`,
    '--ink-soft': `hsl(${h}, 12%, 68%)`,
    '--ink-faint': `hsl(${h}, 10%, 50%)`,
    '--accent': `hsl(${ah}, ${nightSat}%, 64%)`,
    '--accent-hover': `hsl(${ah}, ${Math.min(86, nightSat + 4)}%, 72%)`,
    '--accent-soft': `hsla(${ah}, ${nightSat}%, 60%, 0.20)`,
    '--accent-fg': '#FFFFFF',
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
