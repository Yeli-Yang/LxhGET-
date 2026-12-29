import {
  ArchiveYearEntry,
  fetchYearArchive,
  getCachedYearArchive,
  getFriendlyApkFilename,
  IssueItem,
  Manifest,
  safeExternalUrl,
  YearArchive,
} from './api';
import { CarouselHandle, mountCircularGallery } from './carousel';
import { ProjectConfig } from './config';
import { installLiquidGlassPointerTracking } from './liquidGlass';
import { buildAndroidSubpage, buildIosSubpage } from './pages';
import {
  buildRecentSolarSlots,
  buildYearSolarSlots,
  filterIssuesForYear,
  formatGanzhiYear,
  formatLunarDateCst,
  GallerySlot,
  getTodayCstIso,
  YearGrouping,
} from './solarTerms';
import {
  applyTheme,
  ColorScheme,
  DEFAULT_PALETTE,
  extractPaletteFromImage,
  getLocalSunTimes,
  loadSavedSchemeMode,
  PaletteSeed,
  resolveSchemeForMode,
  saveSchemeMode,
  SchemeMode,
} from './theme';
import { detectInAppBrowser, isIosUserAgent } from './ua';
import { closeArtworkViewer, openArtworkViewer } from './viewer';

export type ParsedRoute =
  | { kind: 'home'; termKey?: string; viewIssueId?: string }
  | { kind: 'year'; year: number; viewIssueId?: string }
  | { kind: 'android' }
  | { kind: 'ios' };

function el<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

export function parseHashRoute(rawHash: string): ParsedRoute {
  const hash = rawHash.replace(/^#\/?/, '').trim().toLowerCase();
  if (hash === 'android') return { kind: 'android' };
  if (hash === 'ios') return { kind: 'ios' };
  const termViewMatch = hash.match(
    /^term\/([a-z0-9][a-z0-9-]{2,63})\/view\/([a-z0-9][a-z0-9-]{2,63})$/,
  );
  if (termViewMatch) {
    return { kind: 'home', termKey: termViewMatch[1], viewIssueId: termViewMatch[2] };
  }
  const termMatch = hash.match(/^term\/([a-z0-9][a-z0-9-]{2,63})$/);
  if (termMatch) {
    return { kind: 'home', termKey: termMatch[1] };
  }
  const homeViewMatch = hash.match(/^view\/([a-z0-9][a-z0-9-]{2,63})$/);
  if (homeViewMatch) {
    return { kind: 'home', viewIssueId: homeViewMatch[1] };
  }
  const yearViewMatch = hash.match(/^year\/(\d{4})\/view\/([a-z0-9][a-z0-9-]{2,63})$/);
  if (yearViewMatch) {
    const yr = Number(yearViewMatch[1]);
    if (yr >= 1900 && yr <= 2200) {
      return { kind: 'year', year: yr, viewIssueId: yearViewMatch[2] };
    }
  }
  const yearMatch = hash.match(/^year\/(\d{4})$/);
  if (yearMatch) {
    const yr = Number(yearMatch[1]);
    if (yr >= 1900 && yr <= 2200) return { kind: 'year', year: yr };
  }
  return { kind: 'home' };
}

function isRootHomeRoute(route: ParsedRoute): boolean {
  return route.kind === 'home' && !route.termKey && !route.viewIssueId;
}

function parseCurrentRoute(): ParsedRoute {
  return parseHashRoute(window.location.hash);
}

function navigateToHash(targetHash: string, replace = false): void {
  if (window.location.hash === targetHash) return;
  if (replace && typeof window.history?.replaceState === 'function') {
    const base = `${window.location.pathname}${window.location.search}`;
    try {
      window.history.replaceState(null, '', `${base}${targetHash}`);
      return;
    } catch {
      // Fall through if Safari history rate limit rejects replaceState
    }
  }
  window.location.hash = targetHash;
}

const SVG_NS = 'http://www.w3.org/2000/svg';

const HEI_GLYPH_PATH =
  'M3.8,5.19L3.8,4.71L3.8,4.71L4.69,5.19L7.43,5.19L7.43,5.75L4.6,5.75L4.6,15.62Q4.6,15.66 4.5,15.73Q4.41,15.81 4.27,15.86Q4.13,15.92 3.95,15.92L3.8,15.92ZM7.12,5.19L6.95,5.19L7.49,4.62L8.66,5.54Q8.58,5.63 8.39,5.74Q8.19,5.84 7.93,5.88L7.93,14.81Q7.93,14.86 7.81,14.96Q7.69,15.05 7.53,15.11Q7.38,15.18 7.23,15.18L7.12,15.18ZM4.17,13.4L7.34,13.4L7.34,13.96L4.17,13.96ZM10.23,16.42L10.56,16.44Q10.66,17.35 10.42,18.03Q10.19,18.72 9.82,19.16Q9.45,19.61 9.1,19.85Q8.91,19.98 8.68,20.06Q8.45,20.14 8.26,20.14Q8.06,20.13 7.95,19.98Q7.86,19.79 7.96,19.58Q8.06,19.37 8.28,19.24Q8.69,19.03 9.1,18.62Q9.51,18.2 9.82,17.63Q10.14,17.07 10.23,16.42ZM12.38,16.42Q12.84,16.96 13.07,17.44Q13.31,17.92 13.38,18.33Q13.45,18.74 13.41,19.04Q13.36,19.35 13.22,19.51Q13.08,19.66 12.91,19.66Q12.73,19.66 12.55,19.46Q12.58,18.75 12.44,17.91Q12.31,17.07 12.1,16.49ZM14.59,16.35Q15.25,16.81 15.65,17.27Q16.05,17.74 16.23,18.14Q16.4,18.55 16.41,18.87Q16.42,19.18 16.31,19.38Q16.2,19.57 16.01,19.59Q15.83,19.61 15.62,19.42Q15.59,18.96 15.37,18.41Q15.16,17.87 14.88,17.35Q14.6,16.83 14.33,16.46ZM11.29,5.82Q11.95,6.38 12.29,6.9Q12.62,7.43 12.7,7.85Q12.79,8.27 12.69,8.53Q12.58,8.8 12.39,8.86Q12.19,8.91 11.97,8.69Q11.95,8.04 11.66,7.25Q11.36,6.45 11.03,5.91ZM17.14,16.27Q18.11,16.77 18.73,17.28Q19.35,17.79 19.67,18.25Q20.0,18.72 20.1,19.1Q20.2,19.48 20.12,19.71Q20.03,19.94 19.84,20.0Q19.64,20.05 19.38,19.88Q19.22,19.35 18.8,18.71Q18.38,18.07 17.88,17.46Q17.38,16.85 16.92,16.42ZM9.88,9.64L18.46,9.64L18.46,10.19L9.88,10.19ZM17.99,4.43L17.83,4.43L18.35,3.86L19.53,4.76Q19.46,4.86 19.25,4.96Q19.05,5.06 18.81,5.1L18.81,10.69Q18.81,10.73 18.69,10.81Q18.57,10.9 18.41,10.96Q18.25,11.03 18.11,11.03L17.99,11.03ZM9.49,4.43L9.49,3.95L9.49,3.95L10.4,4.43L18.5,4.43L18.5,4.97L10.3,4.97L10.3,11.03Q10.3,11.06 10.21,11.14Q10.12,11.21 9.97,11.27Q9.82,11.32 9.64,11.32L9.49,11.32ZM13.71,4.43L14.53,4.43L14.53,15.34L13.71,15.34ZM9.58,12.4L17.14,12.4L17.87,11.53Q17.87,11.53 18.1,11.7Q18.33,11.88 18.65,12.14Q18.98,12.4 19.24,12.66Q19.16,12.95 18.77,12.95L9.73,12.95ZM8.17,14.96L18.03,14.96L18.77,14.08Q18.77,14.08 18.9,14.19Q19.03,14.29 19.25,14.46Q19.46,14.62 19.69,14.83Q19.92,15.03 20.11,15.22Q20.03,15.51 19.64,15.51L8.32,15.51ZM16.29,5.75L17.61,6.3Q17.57,6.43 17.44,6.49Q17.31,6.54 16.99,6.52Q16.81,6.82 16.54,7.27Q16.27,7.73 15.98,8.19Q15.7,8.66 15.46,9.03L15.23,8.86Q15.42,8.41 15.61,7.84Q15.81,7.27 15.99,6.7Q16.18,6.13 16.29,5.75Z';

function createBrandMarkSvg(): SVGSVGElement {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.classList.add('brand-icon');
  const path = document.createElementNS(SVG_NS, 'path');
  path.setAttribute('d', HEI_GLYPH_PATH);
  path.setAttribute('fill', 'currentColor');
  path.setAttribute('stroke', 'currentColor');
  path.setAttribute('stroke-width', '0.48');
  path.setAttribute('stroke-linejoin', 'round');
  svg.append(path);
  return svg;
}

export function createBrandMark(config: Pick<ProjectConfig, 'project_id' | 'short_name' | 'display_name'>): Element {
  if (config.project_id === 'lxh-solar-terms') {
    return createBrandMarkSvg();
  }
  const source = (config.short_name || config.display_name || '').trim();
  const initial = Array.from(source)[0] ?? '图';
  const glyph = el('span', 'brand-glyph', initial);
  glyph.setAttribute('aria-hidden', 'true');
  return glyph;
}

function createChevronSvg(): SVGSVGElement {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 14 14');
  svg.setAttribute('width', '12');
  svg.setAttribute('height', '12');
  svg.setAttribute('fill', 'none');
  svg.setAttribute('stroke', 'currentColor');
  svg.setAttribute('stroke-width', '1.9');
  svg.setAttribute('stroke-linecap', 'round');
  svg.setAttribute('stroke-linejoin', 'round');
  svg.setAttribute('aria-hidden', 'true');
  svg.classList.add('year-chevron');

  const path = document.createElementNS(SVG_NS, 'path');
  path.setAttribute('d', 'M3.2 5.2L7 9l3.8-3.8');
  svg.append(path);
  return svg;
}

function createSchemeSvg(kind: 'sun' | 'moon'): SVGSVGElement {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 18 18');
  svg.setAttribute('width', '14');
  svg.setAttribute('height', '14');
  svg.setAttribute('fill', 'none');
  svg.setAttribute('stroke', 'currentColor');
  svg.setAttribute('stroke-width', '1.75');
  svg.setAttribute('stroke-linecap', 'round');
  svg.setAttribute('stroke-linejoin', 'round');
  svg.setAttribute('aria-hidden', 'true');
  svg.classList.add('scheme-icon');

  if (kind === 'sun') {
    const core = document.createElementNS(SVG_NS, 'circle');
    core.setAttribute('cx', '9');
    core.setAttribute('cy', '9');
    core.setAttribute('r', '3.3');
    svg.append(core);

    const rays: ReadonlyArray<readonly [number, number, number, number]> = [
      [9, 1.8, 9, 3.4],
      [9, 14.6, 9, 16.2],
      [1.8, 9, 3.4, 9],
      [14.6, 9, 16.2, 9],
      [3.9, 3.9, 5.05, 5.05],
      [12.95, 12.95, 14.1, 14.1],
      [14.1, 3.9, 12.95, 5.05],
      [5.05, 12.95, 3.9, 14.1],
    ];
    for (const [x1, y1, x2, y2] of rays) {
      const line = document.createElementNS(SVG_NS, 'line');
      line.setAttribute('x1', String(x1));
      line.setAttribute('y1', String(y1));
      line.setAttribute('x2', String(x2));
      line.setAttribute('y2', String(y2));
      svg.append(line);
    }
    return svg;
  }

  const moon = document.createElementNS(SVG_NS, 'path');
  moon.setAttribute('d', 'M14.6 10.7A5.8 5.8 0 0 1 7.3 3.4a5.9 5.9 0 1 0 7.3 7.3Z');
  svg.append(moon);
  return svg;
}

const SCHEME_MODES: readonly SchemeMode[] = ['auto', 'day', 'night'];

export class AppShell {
  private carousel: CarouselHandle | null = null;
  private schemeMode: SchemeMode;
  private scheme: ColorScheme;
  private palette: PaletteSeed = DEFAULT_PALETTE;
  private activeSlotIndex: number | null = null;
  private activeTermKey: string | null = null;
  private selectedYear: number | null = null; // null = "近一年" rolling view
  private loadedYearArchive: YearArchive | null = null;
  private loadingYear: number | null = null;
  private yearSwitchError: string | null = null;
  private yearMenuOpen = false;
  private switchRequestId = 0;
  private historyHasHomeBelow = false;
  private lastRouteKind: ParsedRoute['kind'] = 'home';
  private activeViewerIssueId: string | null = null;
  private viewerHasHistoryEntry = false;
  private homeSlots: GallerySlot[] = [];
  private homeDefaultSlotIndex = 0;
  private homeDefaultTermKey: string | null = null;
  private homeTermHashTimer = 0;
  private suppressTermHashTargetKey: string | null = null;
  private suppressTermHashTimer = 0;

  constructor(
    private readonly root: HTMLElement,
    private readonly config: ProjectConfig,
    private manifest: Manifest | null,
    private errorMsg: string | null,
    private readonly onRetry: () => void,
    private isLoadingManifest = false,
  ) {
    this.schemeMode = loadSavedSchemeMode(this.config.project_id);
    this.scheme = resolveSchemeForMode(this.schemeMode);

    // Pre-apply precomputed palette immediately if cached manifest already has a latest issue
    const initLatest = this.findLatestIssue(manifest);
    if (initLatest?.palette) {
      this.palette = initLatest.palette;
    }
    applyTheme(this.palette, this.scheme);
    installLiquidGlassPointerTracking();

    window.addEventListener('hashchange', () => this.onHashChange());
    document.addEventListener('pointerdown', (ev) => {
      if (!this.yearMenuOpen) return;
      const target = ev.target as Element | null;
      if (!target?.closest('.year-dropdown')) {
        this.setYearMenuOpen(false);
      }
    });
    document.addEventListener('keydown', (ev) => {
      if (!this.yearMenuOpen) return;
      if (ev.key === 'Escape') {
        ev.preventDefault();
        this.setYearMenuOpen(false);
        (this.root.querySelector('.year-dropdown-btn') as HTMLButtonElement | null)?.focus();
      }
    });

    // Refresh automatic local sunrise/sunset state every minute while tab stays open
    window.setInterval(() => this.refreshAutoScheme(), 60_000);

    // Sync initial hash route & render immediately (0ms cached paint or cold skeleton)
    this.syncFromRoute(false);
    this.render();
    if (this.manifest && this.selectedYear !== null && !this.hasCompleteLocalYearIssues(this.selectedYear)) {
      void this.ensureYearLoaded(this.selectedYear);
    }
  }

  private isSolarTermsMode(): boolean {
    return this.config.cadence === 'solar_terms';
  }

  private getYearGrouping(): YearGrouping {
    return (
      this.config.year_grouping ??
      (this.isSolarTermsMode() ? 'solar_term_year' : 'calendar_year')
    );
  }

  private hasCompleteLocalYearIssues(year: number): boolean {
    if (!this.manifest) return false;
    const entry = this.findArchiveYearEntry(year);
    if (!entry) return true;
    const localIssues = filterIssuesForYear(
      this.manifest.issues,
      year,
      this.getYearGrouping(),
    );
    return localIssues.length >= entry.count;
  }

  private findLatestIssue(m: Manifest | null) {
    if (!m || m.issues.length === 0) return null;
    if (m.latest_issue_id) {
      const found = m.issues.find((i) => i.id === m.latest_issue_id);
      if (found) return found;
    }
    return m.issues[0];
  }

  private refreshAutoScheme(): void {
    if (this.schemeMode === 'auto') {
      const next = resolveSchemeForMode('auto');
      if (next !== this.scheme) {
        this.scheme = next;
        applyTheme(this.palette, this.scheme);
      }
    }
    this.syncSchemeControl();
    if (this.isSolarTermsMode()) {
      const lunarEl = this.root.querySelector('.today-lunar');
      if (lunarEl) {
        const lunar = formatLunarDateCst();
        lunarEl.textContent = lunar ? `今日 · ${lunar}` : '';
      }
    }
  }

  updateData(manifest: Manifest | null, errorMsg: string | null): void {
    this.manifest = manifest;
    this.errorMsg = errorMsg;
    this.isLoadingManifest = false;

    const latest = this.findLatestIssue(manifest);
    if (latest?.palette && this.selectedYear === null) {
      this.palette = latest.palette;
      applyTheme(this.palette, this.scheme);
    }

    this.syncFromRoute(false);
    if (this.manifest && this.selectedYear !== null) {
      const entry = this.findArchiveYearEntry(this.selectedYear);
      if (!entry) {
        this.selectedYear = null;
        this.loadedYearArchive = null;
        this.activeSlotIndex = null;
      } else if (!this.hasCompleteLocalYearIssues(this.selectedYear)) {
        const cached = getCachedYearArchive(entry.url);
        if (cached) {
          this.loadedYearArchive = cached;
        } else {
          this.render();
          void this.ensureYearLoaded(this.selectedYear);
          return;
        }
      }
    } else {
      this.activeSlotIndex = null;
    }

    this.render();
    this.syncViewerWithRoute(parseCurrentRoute());
  }

  private findIssueById(issueId: string): IssueItem | null {
    const fromArchive = this.loadedYearArchive?.issues.find((i) => i.id === issueId);
    if (fromArchive) return fromArchive;
    const fromManifest = this.manifest?.issues.find((i) => i.id === issueId);
    return fromManifest ?? null;
  }

  private clearHomeTermHashTimer(): void {
    if (this.homeTermHashTimer && typeof window.clearTimeout === 'function') {
      window.clearTimeout(this.homeTermHashTimer);
    }
    this.homeTermHashTimer = 0;
  }

  private clearSuppressTermHashSync(): void {
    if (this.suppressTermHashTimer && typeof window.clearTimeout === 'function') {
      window.clearTimeout(this.suppressTermHashTimer);
    }
    this.suppressTermHashTimer = 0;
    this.suppressTermHashTargetKey = null;
  }

  private getDefaultHomeSlot(): { index: number; key: string } | null {
    if (!this.manifest) return null;
    const todayIso = getTodayCstIso();
    const recentIssues = this.manifest.issues;
    if (this.isSolarTermsMode()) {
      const { slots, initialIndex } = buildRecentSolarSlots(
        recentIssues,
        todayIso,
        this.manifest.latest_issue_id ?? null,
        null,
        this.getYearGrouping(),
      );
      const slot = slots[initialIndex];
      return slot ? { index: initialIndex, key: slot.key } : null;
    }
    if (recentIssues.length === 0) return null;
    const idx = Math.max(
      0,
      recentIssues.findIndex((i) => i.id === this.manifest?.latest_issue_id),
    );
    return { index: idx, key: recentIssues[idx].id };
  }

  private getActiveHomeNonDefaultTermKey(): string | null {
    if (this.selectedYear !== null) return null;
    const route = parseCurrentRoute();
    const key =
      this.activeTermKey ?? (route.kind === 'home' ? (route.termKey ?? null) : null);
    if (!key || key === this.homeDefaultTermKey) return null;
    return key;
  }

  private buildGalleryBaseHash(year: number | null = this.selectedYear): string {
    if (year !== null) return `#/year/${year}`;
    const termKey = this.getActiveHomeNonDefaultTermKey();
    return termKey ? `#/term/${termKey}` : '#/';
  }

  private buildViewerHash(issueId: string, year: number | null = this.selectedYear): string {
    if (year !== null) return `#/year/${year}/view/${issueId}`;
    const termKey = this.getActiveHomeNonDefaultTermKey();
    return termKey ? `#/term/${termKey}/view/${issueId}` : `#/view/${issueId}`;
  }

  private flushPendingHomeTermHash(): void {
    this.clearHomeTermHashTimer();
    if (this.selectedYear !== null || this.activeViewerIssueId !== null) return;
    const route = parseCurrentRoute();
    if (route.kind !== 'home' || route.viewIssueId) return;
    const termKey = this.getActiveHomeNonDefaultTermKey();
    if (termKey) {
      const targetHash = `#/term/${termKey}`;
      if (isRootHomeRoute(route)) {
        this.historyHasHomeBelow = true;
        navigateToHash(targetHash, false);
      } else if (window.location.hash !== targetHash) {
        navigateToHash(targetHash, true);
      }
    }
  }

  private syncHomeTermHash(slotKey: string): void {
    if (this.selectedYear !== null || this.activeViewerIssueId !== null) return;
    if (this.suppressTermHashTargetKey !== null) {
      if (slotKey === this.suppressTermHashTargetKey) {
        this.clearSuppressTermHashSync();
      }
      return;
    }

    const route = parseCurrentRoute();
    if (route.kind !== 'home' || route.viewIssueId) return;

    const defaultKey = this.homeDefaultTermKey;
    if (!defaultKey) return;

    this.clearHomeTermHashTimer();

    if (slotKey !== defaultKey) {
      const targetHash = `#/term/${slotKey}`;
      if (isRootHomeRoute(route)) {
        // Push exactly ONE Depth-1 history entry when leaving the default current-term
        // card in "近一年", so pressing Back/swipe-back returns directly to default home.
        this.historyHasHomeBelow = true;
        navigateToHash(targetHash, false);
      } else if (window.location.hash !== targetHash) {
        // Debounce replaceState across rapid flicks to avoid browser history rate limits.
        if (typeof window.setTimeout === 'function') {
          this.homeTermHashTimer = window.setTimeout(() => {
            this.homeTermHashTimer = 0;
            if (this.selectedYear !== null || this.activeViewerIssueId !== null) return;
            const live = parseCurrentRoute();
            if (live.kind !== 'home' || live.viewIssueId || !live.termKey) return;
            if (this.activeTermKey && this.activeTermKey !== this.homeDefaultTermKey) {
              navigateToHash(`#/term/${this.activeTermKey}`, true);
            }
          }, 140);
        } else {
          navigateToHash(targetHash, true);
        }
      }
      return;
    }

    // User manually swiped back onto the default current-term card while on #/term/<...>:
    // wait briefly for flicks passing through to settle, then collapse cleanly to #/.
    if (route.termKey) {
      const collapseToRoot = () => {
        this.homeTermHashTimer = 0;
        if (this.selectedYear !== null || this.activeViewerIssueId !== null) return;
        if (this.activeTermKey !== this.homeDefaultTermKey) return;
        const live = parseCurrentRoute();
        if (live.kind !== 'home' || live.viewIssueId || !live.termKey) return;
        if (this.historyHasHomeBelow && typeof window.history?.back === 'function') {
          this.historyHasHomeBelow = false;
          window.history.back();
        } else {
          navigateToHash('#/', true);
        }
      };
      if (typeof window.setTimeout === 'function') {
        this.homeTermHashTimer = window.setTimeout(collapseToRoot, 220);
      } else {
        collapseToRoot();
      }
    }
  }

  private jumpHomeCarouselToTarget(targetIdx: number, targetKey: string | null, animate = true): void {
    if (!this.carousel) return;
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    if (targetKey && this.activeTermKey !== targetKey) {
      this.suppressTermHashTargetKey = targetKey;
      if (typeof window.setTimeout === 'function') {
        this.suppressTermHashTimer = window.setTimeout(() => {
          this.clearSuppressTermHashSync();
        }, 1200);
      }
    }
    this.carousel.jumpTo(targetIdx, animate);
  }

  private openIssueViewer(issue: IssueItem, sourceImgEl: HTMLImageElement | null): void {
    this.flushPendingHomeTermHash();
    const targetHash = this.buildViewerHash(issue.id);
    this.activeViewerIssueId = issue.id;
    this.viewerHasHistoryEntry = window.location.hash !== targetHash;
    openArtworkViewer(issue, sourceImgEl, {
      onRequestClose: () => this.requestCloseViewer(),
    });
    if (window.location.hash !== targetHash) {
      // Real hash navigation guarantees identical behavior between mobile swipe-back
      // gestures and browser Back (←) across iOS Safari, Chrome, and Android WebViews.
      navigateToHash(targetHash, false);
    }
  }

  private requestCloseViewer(): void {
    if (!this.activeViewerIssueId) {
      closeArtworkViewer(true);
      return;
    }
    if (this.viewerHasHistoryEntry && typeof window.history?.back === 'function') {
      this.viewerHasHistoryEntry = false;
      window.history.back();
      return;
    }
    this.activeViewerIssueId = null;
    this.viewerHasHistoryEntry = false;
    closeArtworkViewer(true);
    const baseHash = this.buildGalleryBaseHash();
    if (window.location.hash !== baseHash) {
      navigateToHash(baseHash, true);
    }
  }

  private syncViewerWithRoute(route: ParsedRoute): void {
    const routeViewId =
      route.kind === 'home' || route.kind === 'year' ? (route.viewIssueId ?? null) : null;
    if (!routeViewId) {
      if (this.activeViewerIssueId !== null) {
        this.activeViewerIssueId = null;
        this.viewerHasHistoryEntry = false;
        closeArtworkViewer(true);
      }
      return;
    }
    if (this.activeViewerIssueId === routeViewId) return;
    const issue = this.findIssueById(routeViewId);
    if (!issue) return;
    this.activeViewerIssueId = issue.id;
    this.viewerHasHistoryEntry = false;
    openArtworkViewer(issue, null, {
      onRequestClose: () => this.requestCloseViewer(),
    });
  }

  private findArchiveYearEntry(year: number): ArchiveYearEntry | null {
    return this.manifest?.archive_years.find((y) => y.year === year) ?? null;
  }

  private navigateSubroute(targetHash: string): void {
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    const current = parseCurrentRoute();
    if (isRootHomeRoute(current)) {
      this.historyHasHomeBelow = true;
      navigateToHash(targetHash, false);
    } else {
      navigateToHash(targetHash, true);
      this.onHashChange();
    }
  }

  private returnToHomeRoute(): void {
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    const route = parseCurrentRoute();

    if (
      route.kind === 'home' &&
      !route.viewIssueId &&
      this.selectedYear === null &&
      this.carousel
    ) {
      if (route.termKey && this.historyHasHomeBelow && typeof window.history?.back === 'function') {
        this.historyHasHomeBelow = false;
        window.history.back();
        return;
      }
      if (window.location.hash !== '#/' && window.location.hash !== '') {
        navigateToHash('#/', true);
      }
      this.historyHasHomeBelow = false;
      this.jumpHomeCarouselToTarget(this.homeDefaultSlotIndex, this.homeDefaultTermKey, true);
      this.syncYearDropdownUi();
      return;
    }

    this.selectedYear = null;
    this.loadedYearArchive = null;
    this.loadingYear = null;
    this.yearSwitchError = null;
    this.activeSlotIndex = null;
    this.activeTermKey = null;

    if (this.historyHasHomeBelow && typeof window.history?.back === 'function') {
      this.historyHasHomeBelow = false;
      window.history.back();
      return;
    }

    if (window.location.hash !== '#/' && window.location.hash !== '') {
      navigateToHash('#/', true);
    }
    this.lastRouteKind = 'home';
    this.render();
  }

  private syncFromRoute(triggerLoad: boolean): void {
    const route = parseCurrentRoute();
    const prevKind = this.lastRouteKind;
    this.lastRouteKind = route.kind;

    if (route.kind === 'year') {
      if (!this.manifest) {
        this.selectedYear = route.year;
        return;
      }
      const entry = this.findArchiveYearEntry(route.year);
      if (entry) {
        if (this.selectedYear !== route.year) {
          this.selectedYear = route.year;
          this.activeSlotIndex = null;
          this.yearSwitchError = null;
          if (this.hasCompleteLocalYearIssues(route.year)) {
            this.loadedYearArchive = null;
            this.loadingYear = null;
          } else {
            const cached = getCachedYearArchive(entry.url);
            if (cached) {
              this.loadedYearArchive = cached;
              this.loadingYear = null;
            } else if (triggerLoad) {
              void this.ensureYearLoaded(route.year);
            }
          }
        }
      } else {
        // Unknown or unavailable year hash falls back calmly to default active year
        this.selectedYear = null;
        this.loadedYearArchive = null;
        this.loadingYear = null;
      }
    } else if (route.kind === 'home') {
      if (isRootHomeRoute(route)) {
        this.historyHasHomeBelow = false;
      }
      if (this.selectedYear !== null || prevKind !== 'home') {
        this.selectedYear = null;
        this.loadedYearArchive = null;
        this.loadingYear = null;
        this.yearSwitchError = null;
        this.activeSlotIndex = null;
        this.activeTermKey = route.termKey ?? null;
      } else if (route.termKey) {
        this.activeTermKey = route.termKey;
      }
    }
  }

  private onHashChange(): void {
    this.setYearMenuOpen(false);
    this.clearHomeTermHashTimer();
    const route = parseCurrentRoute();
    const sameGalleryBase =
      (route.kind === 'home' && this.lastRouteKind === 'home' && this.selectedYear === null) ||
      (route.kind === 'year' && this.lastRouteKind === 'year' && this.selectedYear === route.year);

    if (sameGalleryBase) {
      // 1. Reconcile full-screen viewer smoothly without rebuilding the carousel.
      const routeViewId = route.viewIssueId ?? null;
      if (!routeViewId && this.activeViewerIssueId !== null) {
        this.activeViewerIssueId = null;
        this.viewerHasHistoryEntry = false;
        closeArtworkViewer(true);
      } else if (routeViewId && routeViewId !== this.activeViewerIssueId) {
        const issue = this.findIssueById(routeViewId);
        if (issue) {
          this.activeViewerIssueId = issue.id;
          this.viewerHasHistoryEntry = true;
          openArtworkViewer(issue, null, {
            onRequestClose: () => this.requestCloseViewer(),
          });
        }
      }

      // 2. Reconcile #/ <-> #/term/<key> on the mounted "近一年" carousel with a smooth glide.
      if (route.kind === 'home' && this.selectedYear === null && this.carousel) {
        if (!route.termKey) {
          if (!routeViewId) {
            this.historyHasHomeBelow = false;
          }
          if (this.homeDefaultTermKey && this.activeTermKey !== this.homeDefaultTermKey) {
            this.jumpHomeCarouselToTarget(
              this.homeDefaultSlotIndex,
              this.homeDefaultTermKey,
              !routeViewId,
            );
          }
        } else if (route.termKey !== this.activeTermKey) {
          const targetIdx = this.homeSlots.findIndex((s) => s.key === route.termKey);
          if (targetIdx >= 0) {
            this.historyHasHomeBelow = true;
            this.jumpHomeCarouselToTarget(targetIdx, route.termKey, !routeViewId);
          }
        }
      }
      return;
    }

    this.clearSuppressTermHashSync();
    this.activeViewerIssueId = null;
    this.viewerHasHistoryEntry = false;
    closeArtworkViewer(false);
    this.syncFromRoute(true);
    this.render();
    this.syncViewerWithRoute(route);
  }

  /**
   * Clicking 「嘿·节气」 always returns cleanly to the default home state:
   * closes overlays/menus, exits subpages or historical years, clears any
   * previously browsed term offset, and smoothly snaps back to the latest term.
   */
  private resetToDefaultHome(): void {
    this.setYearMenuOpen(false);
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    this.activeViewerIssueId = null;
    this.viewerHasHistoryEntry = false;
    closeArtworkViewer(false);
    this.switchRequestId++;
    this.loadingYear = null;
    this.yearSwitchError = null;

    const route = parseCurrentRoute();
    if (route.kind === 'home' && !route.viewIssueId && this.selectedYear === null && this.carousel) {
      if (route.termKey) {
        this.returnToHomeRoute();
        return;
      }
      this.activeSlotIndex = null;
      this.activeTermKey = null;
      this.jumpHomeCarouselToTarget(this.homeDefaultSlotIndex, this.homeDefaultTermKey, true);
      this.syncYearDropdownUi();
      return;
    }

    this.activeSlotIndex = null;
    this.activeTermKey = null;
    this.returnToHomeRoute();
  }

  private selectYearView(year: number | null): void {
    this.setYearMenuOpen(false);
    if (year === null) {
      this.switchRequestId++;
      this.returnToHomeRoute();
      return;
    }

    const entry = this.findArchiveYearEntry(year);
    if (!entry) return;
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    this.yearSwitchError = null;
    const targetHash = `#/year/${year}`;
    const currentRoute = parseCurrentRoute();

    // Push only ONE Depth-1 history entry above root home (#/) so pressing Back
    // from ANY year or term always jumps directly back to default current-term home.
    if (isRootHomeRoute(currentRoute)) {
      this.historyHasHomeBelow = true;
      if (window.location.hash !== targetHash) {
        navigateToHash(targetHash, false);
        return;
      }
    } else if (window.location.hash !== targetHash) {
      navigateToHash(targetHash, true);
    }

    this.lastRouteKind = 'year';
    this.selectedYear = year;
    this.activeSlotIndex = null;
    if (this.hasCompleteLocalYearIssues(year)) {
      this.loadedYearArchive = null;
      this.loadingYear = null;
      this.render();
      return;
    }
    const cached = getCachedYearArchive(entry.url);
    if (cached) {
      this.loadedYearArchive = cached;
      this.loadingYear = null;
      this.render();
    } else {
      void this.ensureYearLoaded(year);
    }
  }

  private async ensureYearLoaded(year: number): Promise<void> {
    const entry = this.findArchiveYearEntry(year);
    if (!entry) return;

    const cached = getCachedYearArchive(entry.url);
    if (cached) {
      this.loadedYearArchive = cached;
      this.loadingYear = null;
      this.yearSwitchError = null;
      this.activeSlotIndex = null;
      this.render();
      return;
    }

    const reqId = ++this.switchRequestId;
    this.loadingYear = year;
    this.yearSwitchError = null;
    this.syncYearDropdownUi();

    try {
      const archive = await fetchYearArchive(entry);
      if (reqId !== this.switchRequestId) return; // stale rapid click discarded
      this.selectedYear = year;
      this.loadedYearArchive = archive;
      this.loadingYear = null;
      this.activeSlotIndex = null;
      this.render();
      this.syncViewerWithRoute(parseCurrentRoute());
    } catch (err) {
      if (reqId !== this.switchRequestId) return;
      this.loadingYear = null;
      this.yearSwitchError = err instanceof Error ? err.message : `加载 ${year} 年归档失败`;
      // Keep previous rendered gallery visible instead of breaking view
      this.syncYearDropdownUi();
    }
  }

  private setYearMenuOpen(open: boolean): void {
    this.yearMenuOpen = open;
    const wrap = this.root.querySelector('.year-dropdown') as HTMLElement | null;
    if (!wrap) return;
    wrap.classList.toggle('is-open', open);
    const btn = wrap.querySelector('.year-dropdown-btn') as HTMLButtonElement | null;
    const menu = wrap.querySelector('.year-dropdown-menu') as HTMLElement | null;
    btn?.setAttribute('aria-expanded', String(open));
    if (menu) {
      menu.hidden = !open;
      if (open) {
        const activeOpt = menu.querySelector('.year-option.is-active') as HTMLElement | null;
        activeOpt?.scrollIntoView?.({ block: 'nearest' });
      }
    }
  }

  private usesLunarYearLabels(): boolean {
    return this.isSolarTermsMode() && this.getYearGrouping() === 'solar_term_year';
  }

  private formatYearTriggerLabel(year: number, entry?: ArchiveYearEntry | null): string {
    if (this.usesLunarYearLabels()) {
      return formatGanzhiYear(year);
    }
    return `${entry?.label ?? year} 年`;
  }

  private formatYearMenuLabel(entry: ArchiveYearEntry): string {
    if (this.usesLunarYearLabels()) {
      return `${formatGanzhiYear(entry.year)} · ${entry.label}`;
    }
    return `${entry.label} 年`;
  }

  private formatSelectedYearLabel(): string {
    if (this.loadingYear !== null) {
      return `${this.formatYearTriggerLabel(this.loadingYear)}…`;
    }
    if (this.selectedYear === null) return '近一年';
    return this.formatYearTriggerLabel(this.selectedYear, this.findArchiveYearEntry(this.selectedYear));
  }

  private syncYearDropdownUi(): void {
    const wrap = this.root.querySelector('.year-dropdown') as HTMLElement | null;
    if (!wrap) return;
    const btn = wrap.querySelector('.year-dropdown-btn') as HTMLButtonElement | null;
    const labelEl = wrap.querySelector('.year-dropdown-label') as HTMLElement | null;
    if (labelEl) {
      labelEl.textContent = this.formatSelectedYearLabel();
    }
    if (btn) {
      btn.setAttribute('aria-busy', String(this.loadingYear !== null));
      btn.setAttribute('aria-expanded', String(this.yearMenuOpen));
    }

    const opts = wrap.querySelectorAll<HTMLButtonElement>('.year-option');
    opts.forEach((opt) => {
      const raw = opt.dataset.year;
      const yr = raw === 'recent' ? null : Number(raw);
      const isSelected = yr === this.selectedYear && this.loadingYear === null;
      const isBusy = yr !== null && yr === this.loadingYear;
      opt.classList.toggle('is-active', isSelected || isBusy);
      opt.setAttribute('aria-selected', String(isSelected));
    });

    const errNode = wrap.querySelector('.year-error-hint') as HTMLElement | null;
    if (errNode) {
      errNode.textContent = this.yearSwitchError ?? '';
      errNode.hidden = !this.yearSwitchError;
    }
  }

  private buildYearDropdown(): HTMLElement | null {
    const years = this.manifest?.archive_years ?? [];
    if (years.length < 2) return null;

    const isSolar = this.isSolarTermsMode();
    const wrap = el('div', 'year-dropdown');
    wrap.classList.toggle('is-open', this.yearMenuOpen);

    const trigger = el('button', 'year-dropdown-btn');
    trigger.type = 'button';
    trigger.setAttribute('aria-haspopup', 'listbox');
    trigger.setAttribute('aria-expanded', String(this.yearMenuOpen));
    trigger.setAttribute('aria-busy', String(this.loadingYear !== null));
    trigger.setAttribute('aria-label', isSolar ? '选择节气年份' : '选择归档年份');

    const labelSpan = el('span', 'year-dropdown-label', this.formatSelectedYearLabel());
    trigger.append(labelSpan, createChevronSvg());
    trigger.addEventListener('click', (ev) => {
      ev.stopPropagation();
      this.setYearMenuOpen(!this.yearMenuOpen);
    });

    const menu = el('div', 'year-dropdown-menu');
    menu.setAttribute('role', 'listbox');
    menu.setAttribute('aria-label', isSolar ? '按节气年切换画廊' : '按年份切换画廊');
    menu.hidden = !this.yearMenuOpen;

    const addOption = (primaryText: string, subText: string, year: number | null) => {
      const opt = el('button', 'year-option');
      opt.type = 'button';
      opt.setAttribute('role', 'option');
      opt.dataset.year = year === null ? 'recent' : String(year);
      const isActive = year === this.selectedYear && this.loadingYear === null;
      opt.classList.toggle('is-active', isActive);
      opt.setAttribute('aria-selected', String(isActive));

      opt.append(
        el('span', 'year-option-label', primaryText),
        el('span', 'year-option-meta', subText),
      );
      opt.addEventListener('click', () => this.selectYearView(year));
      menu.append(opt);
    };

    addOption('近一年', '滚动一年', null);
    for (const entry of years) {
      addOption(this.formatYearMenuLabel(entry), `${entry.count} 期`, entry.year);
    }

    menu.addEventListener('keydown', (ev) => {
      const items = Array.from(menu.querySelectorAll<HTMLButtonElement>('.year-option'));
      if (items.length === 0) return;
      const idx = items.indexOf(document.activeElement as HTMLButtonElement);
      if (ev.key === 'ArrowDown') {
        ev.preventDefault();
        items[(idx + 1 + items.length) % items.length].focus();
      } else if (ev.key === 'ArrowUp') {
        ev.preventDefault();
        items[(idx - 1 + items.length) % items.length].focus();
      }
    });

    const errHint = el('div', 'year-error-hint', this.yearSwitchError ?? '');
    errHint.setAttribute('role', 'status');
    errHint.hidden = !this.yearSwitchError;

    wrap.append(trigger, menu, errHint);
    return wrap;
  }

  private setSchemeMode(mode: SchemeMode): void {
    this.schemeMode = mode;
    saveSchemeMode(mode, this.config.project_id);
    this.scheme = resolveSchemeForMode(mode);
    applyTheme(this.palette, this.scheme);
    this.syncSchemeControl();
  }

  private buildSchemeControl(): HTMLElement {
    const group = el('div', 'scheme-control');
    group.setAttribute('role', 'radiogroup');
    group.setAttribute('aria-label', '外观模式');

    const thumb = el('span', 'scheme-thumb');
    thumb.setAttribute('aria-hidden', 'true');
    group.append(thumb);

    for (const mode of SCHEME_MODES) {
      const btn = el('button', 'scheme-opt');
      btn.type = 'button';
      btn.dataset.mode = mode;
      btn.setAttribute('role', 'radio');
      if (mode === 'auto') {
        const letter = el('span', 'scheme-letter', 'A');
        letter.setAttribute('aria-hidden', 'true');
        btn.append(letter);
      } else if (mode === 'day') {
        btn.append(createSchemeSvg('sun'));
        btn.setAttribute('aria-label', '日间亮色');
        btn.title = '日间亮色';
      } else {
        btn.append(createSchemeSvg('moon'));
        btn.setAttribute('aria-label', '夜间暗色');
        btn.title = '夜间暗色';
      }
      btn.addEventListener('click', () => this.setSchemeMode(mode));
      group.append(btn);
    }

    this.syncSchemeControl(group);
    return group;
  }

  private syncSchemeControl(target?: HTMLElement | null): void {
    const group = target ?? (this.root.querySelector('.scheme-control') as HTMLElement | null);
    if (!group) return;

    const idx = Math.max(0, SCHEME_MODES.indexOf(this.schemeMode));
    group.style.setProperty('--active-idx', String(idx));

    const sun = getLocalSunTimes();
    const loc = sun.location;
    let autoLabel: string;
    if (sun.polarState === 'polar_day') {
      autoLabel = `自动 · ${loc.label}极昼（日间）`;
    } else if (sun.polarState === 'polar_night') {
      autoLabel = `自动 · ${loc.label}极夜（夜间）`;
    } else {
      autoLabel = `自动 · ${loc.label}日出 ${sun.sunriseText} / 日落 ${sun.sunsetText}`;
    }

    const buttons = group.querySelectorAll<HTMLButtonElement>('.scheme-opt');
    buttons.forEach((btn) => {
      const mode = btn.dataset.mode as SchemeMode | undefined;
      const isSelected = mode === this.schemeMode;
      btn.classList.toggle('is-active', isSelected);
      btn.setAttribute('aria-checked', String(isSelected));
      if (mode === 'auto') {
        btn.setAttribute('aria-label', autoLabel);
        btn.title = autoLabel;
      }
    });
  }

  private applyPaletteFromSlot(slot: GallerySlot, img: HTMLImageElement | null): void {
    if (slot.issue?.palette) {
      const p = slot.issue.palette;
      if (
        p.ambientHue !== this.palette.ambientHue ||
        p.accentHue !== this.palette.accentHue ||
        p.accentSat !== this.palette.accentSat
      ) {
        this.palette = p;
        applyTheme(this.palette, this.scheme);
      }
      return;
    }
    if (!img) return;
    const extracted = extractPaletteFromImage(img);
    if (extracted) {
      this.palette = extracted;
      applyTheme(this.palette, this.scheme);
    }
  }

  private buildGallerySlots(): { slots: GallerySlot[]; initialIndex: number } {
    const todayIso = getTodayCstIso();
    const isSpecificYear = this.selectedYear !== null;

    if (!isSpecificYear) {
      const recentIssues = this.manifest?.issues ?? [];
      if (this.isSolarTermsMode()) {
        return buildRecentSolarSlots(
          recentIssues,
          todayIso,
          this.manifest?.latest_issue_id ?? null,
          this.activeTermKey,
          this.getYearGrouping(),
        );
      }
      const generic: GallerySlot[] = recentIssues.map((issue) => ({
        key: issue.id,
        title: issue.title,
        date: issue.date,
        status: 'published',
        daysUntil: 0,
        issue,
        termIndex: null,
      }));
      const preferredIdx = this.activeTermKey
        ? generic.findIndex((s) => s.key === this.activeTermKey)
        : -1;
      const idx =
        preferredIdx >= 0
          ? preferredIdx
          : Math.max(
              0,
              generic.findIndex((s) => s.issue?.id === this.manifest?.latest_issue_id),
            );
      return { slots: generic, initialIndex: idx };
    }

    const targetYear = this.selectedYear!;
    const hasLoadedArchive =
      this.loadedYearArchive !== null &&
      this.loadedYearArchive.year === targetYear;
    const grouping = hasLoadedArchive
      ? this.loadedYearArchive!.grouping
      : this.getYearGrouping();

    const yearIssues = hasLoadedArchive
      ? this.loadedYearArchive!.issues
      : filterIssuesForYear(this.manifest?.issues ?? [], targetYear, grouping);

    if (this.isSolarTermsMode()) {
      return buildYearSolarSlots(
        targetYear,
        yearIssues,
        todayIso,
        this.activeTermKey,
        this.manifest?.latest_issue_id ?? null,
        grouping,
      );
    }

    const generic: GallerySlot[] = yearIssues.map((issue) => ({
      key: issue.id,
      title: issue.title,
      date: issue.date,
      status: 'published',
      daysUntil: 0,
      issue,
      termIndex: null,
    }));
    const idx = Math.max(
      0,
      generic.findIndex((s) => s.issue?.id === this.manifest?.latest_issue_id),
    );
    return { slots: generic, initialIndex: idx };
  }

  render(): void {
    document.title = this.config.display_name;
    this.yearMenuOpen = false;
    this.clearHomeTermHashTimer();
    this.clearSuppressTermHashSync();
    this.homeSlots = [];
    this.homeDefaultTermKey = null;
    this.carousel?.destroy();
    this.carousel = null;
    this.root.textContent = '';

    const route = parseCurrentRoute();
    const isGalleryRoute = route.kind === 'home' || route.kind === 'year';

    // Ambient full-bleed color glow + blurred artwork wash so Liquid Glass buttons visibly refract real light
    const ambient = el('div', 'ambient-backdrop');
    ambient.setAttribute('aria-hidden', 'true');
    const artWash = el('img', 'ambient-art-wash');
    artWash.alt = '';
    artWash.decoding = 'async';
    ambient.append(
      artWash,
      el('div', 'ambient-orb orb-a'),
      el('div', 'ambient-orb orb-b'),
      el('div', 'ambient-orb orb-c'),
    );
    this.root.append(ambient);

    const inApp = detectInAppBrowser(navigator.userAgent);
    const isIos = isIosUserAgent(navigator.userAgent);
    if (inApp && !isIos) {
      const tip = el('aside', 'inapp-pill');
      tip.append(
        el('span', undefined, '当前在应用内置浏览器中，下载安装包请点右上角「···」选「在浏览器打开」'),
      );
      const dismiss = el('button', 'inapp-dismiss', '知道了');
      dismiss.type = 'button';
      dismiss.addEventListener('click', () => tip.remove());
      tip.append(dismiss);
      this.root.append(tip);
    }

    const noticeText = this.manifest?.notice ?? this.config.notice;
    if (noticeText) {
      const notice = el('div', 'notice-pill', noticeText);
      notice.setAttribute('role', 'status');
      this.root.append(notice);
    }

    // Minimal clean header: dynamic brand emblem + title (+ lunar date in solar_terms mode) on left;
    // Liquid Glass year dropdown + A/Sun/Moon pill on right.
    const header = el('header', 'top-chrome');
    const brand = el('a', 'brand-link');
    brand.href = '#/';
    brand.setAttribute('aria-label', `${this.config.display_name}，返回默认主界面`);
    brand.addEventListener('click', (ev) => {
      ev.preventDefault();
      this.resetToDefaultHome();
    });

    const iconWrap = el('span', 'brand-icon-wrap');
    iconWrap.append(createBrandMark(this.config));

    const brandText = el('span', 'brand-text-stack');
    brandText.append(el('span', 'brand-title', this.config.display_name));

    if (this.isSolarTermsMode()) {
      const todayLunar = formatLunarDateCst();
      if (todayLunar) {
        const lunarEl = el('span', 'today-lunar', `今日 · ${todayLunar}`);
        lunarEl.setAttribute('aria-label', `今日农历${todayLunar}`);
        brandText.append(lunarEl);
      }
    }

    brand.append(iconWrap, brandText);

    const controls = el('div', 'header-controls');
    if (isGalleryRoute) {
      const yearDropdown = this.buildYearDropdown();
      if (yearDropdown) {
        controls.append(yearDropdown);
      }
    }
    controls.append(this.buildSchemeControl());

    header.append(brand, controls);
    this.root.append(header);

    const main = el('main', isGalleryRoute ? 'home-stage' : 'subpage-stage');
    // Attach main & footer to live DOM before mounting the carousel so stageEl has real layout dimensions on frame 1
    this.root.append(main, this.buildFooter());

    if (route.kind === 'android') {
      main.append(buildAndroidSubpage(this.manifest, this.config, () => this.resetToDefaultHome()));
    } else if (route.kind === 'ios') {
      main.append(buildIosSubpage(this.config, () => this.resetToDefaultHome()));
    } else {
      this.renderHome(main, inApp);
    }
  }

  private renderHome(main: HTMLElement, inApp: boolean): void {
    const isSolar = this.isSolarTermsMode();
    let pendingCarouselMount: (() => void) | null = null;

    if (this.errorMsg) {
      const panel = el('div', 'empty-center');
      panel.append(
        el('h1', 'active-title', this.config.display_name),
        el('p', 'active-sub', this.errorMsg),
      );
      const retry = el('button', 'btn-accent', '重新加载');
      retry.type = 'button';
      retry.addEventListener('click', this.onRetry);
      panel.append(retry);
      main.append(panel);
    } else if (this.isLoadingManifest && !this.manifest) {
      // Cold-load frosted skeleton instead of blank page
      const galleryWrap = el('section', 'gallery-showcase');
      const stage = el('div', 'carousel-stage');
      const skel = el('div', 'gallery-skeleton');
      skel.setAttribute('aria-label', isSolar ? '正在加载节气画廊' : '正在加载作品画廊');
      stage.append(skel);
      const caption = el('div', 'active-caption');
      caption.append(
        el('h1', 'active-title', '正在加载…'),
        el('div', 'caption-meta-line'),
      );
      galleryWrap.append(stage, caption);
      main.append(galleryWrap);
    } else {
      const { slots, initialIndex } = this.buildGallerySlots();
      if (this.selectedYear === null && slots.length > 0) {
        const defaultHome = this.getDefaultHomeSlot();
        this.homeSlots = slots;
        this.homeDefaultSlotIndex = defaultHome?.index ?? initialIndex;
        this.homeDefaultTermKey = defaultHome?.key ?? slots[initialIndex]?.key ?? null;
      }
      if (slots.length === 0) {
        const panel = el('div', 'empty-center');
        panel.append(
          el('h1', 'active-title', this.config.display_name),
          el(
            'p',
            'active-sub',
            isSolar
              ? '首期官方节气图尚未发布，安装下方小工具后即可自动追更。'
              : '首期官方作品尚未发布，安装下方小工具后即可自动追更。',
          ),
        );
        main.append(panel);
      } else {
        const startIdx = this.activeSlotIndex ?? initialIndex;
        const galleryWrap = el('section', 'gallery-showcase');
        galleryWrap.setAttribute('aria-label', isSolar ? '年度节气画廊' : '年度作品画廊');

        const stage = el('div', 'carousel-stage');
        stage.setAttribute('role', 'region');
        stage.setAttribute('aria-label', isSolar ? '左右滑动浏览节气画廊' : '左右滑动浏览作品画廊');

        const caption = el('div', 'active-caption');
        const titleRow = el('div', 'caption-row');
        const titleEl = el('h1', 'active-title');

        if (slots.length > 1) {
          const prevBtn = el('button', 'caption-arrow', '‹');
          prevBtn.type = 'button';
          prevBtn.setAttribute('aria-label', isSolar ? '上一个节气' : '上一个作品');
          prevBtn.addEventListener('click', () => {
            this.clearSuppressTermHashSync();
            this.carousel?.step(-1);
          });

          const nextBtn = el('button', 'caption-arrow', '›');
          nextBtn.type = 'button';
          nextBtn.setAttribute('aria-label', isSolar ? '下一个节气' : '下一个作品');
          nextBtn.addEventListener('click', () => {
            this.clearSuppressTermHashSync();
            this.carousel?.step(1);
          });

          titleRow.append(prevBtn, titleEl, nextBtn);
        } else {
          titleRow.append(titleEl);
        }

        const metaRow = el('div', 'caption-meta-line');
        const metaEl = el('span', 'active-sub');
        const indexEl = el('span', 'active-counter');
        metaRow.append(metaEl, indexEl);
        caption.append(titleRow, metaRow);

        galleryWrap.append(stage, caption);
        main.append(galleryWrap);

        const updateCaption = (slot: GallerySlot, idx: number, imgEl: HTMLImageElement | null) => {
          this.activeSlotIndex = idx;
          this.activeTermKey = slot.key;
          titleEl.textContent = slot.title;
          if (slot.status === 'published' && slot.issue) {
            const isCurrentLatest = slot.issue.id === this.manifest?.latest_issue_id;
            metaEl.textContent = isCurrentLatest ? `${slot.date} · 本期最新` : slot.date;
          } else if (slot.status === 'upcoming') {
            const waitText = slot.daysUntil === 1 ? '明天到来' : `还有 ${slot.daysUntil} 天`;
            metaEl.textContent = `${slot.date} · ${waitText}`;
          } else {
            metaEl.textContent = `${slot.date} · 暂未收录`;
          }
          indexEl.textContent = `${idx + 1} / ${slots.length}`;
          this.applyPaletteFromSlot(slot, imgEl);
          const wash = this.root.querySelector('.ambient-art-wash') as HTMLImageElement | null;
          if (wash) {
            if (slot.issue) {
              const nextSrc = slot.issue.thumb.url;
              if (wash.getAttribute('src') !== nextSrc) {
                wash.src = nextSrc;
              }
              wash.classList.add('is-visible');
            } else {
              wash.classList.remove('is-visible');
            }
          }
          this.syncHomeTermHash(slot.key);
        };

        // Any direct user interaction cancels programmatic jump suppression so
        // interrupting a Back-to-home glide immediately resumes normal hash syncing.
        const onManualCarouselInteract = () => {
          if (this.suppressTermHashTargetKey !== null) {
            this.clearSuppressTermHashSync();
            if (this.activeTermKey) {
              this.syncHomeTermHash(this.activeTermKey);
            }
          }
        };
        stage.addEventListener('pointerdown', onManualCarouselInteract);
        stage.addEventListener('wheel', onManualCarouselInteract, { passive: true });
        stage.addEventListener('keydown', onManualCarouselInteract);

        pendingCarouselMount = () => {
          this.carousel = mountCircularGallery(stage, slots, {
            initialIndex: startIdx,
            cadence: this.config.cadence,
            onActiveChange: updateCaption,
            onSelectCenter: (issue, imgEl) => this.openIssueViewer(issue, imgEl),
          });
        };
      }
    }

    // Strictly TWO symmetrical primary buttons — zero extra subtitle links here
    const dock = el('section', 'client-dock');
    dock.setAttribute('aria-label', '客户端入口');

    const btnRow = el('div', 'dock-buttons');
    const rel = this.manifest?.app_release ?? null;

    if (rel && !inApp) {
      const apkBtn = el('a', 'btn-accent dock-btn', '下载 Android 版');
      apkBtn.href = rel.apk_url;
      apkBtn.download = getFriendlyApkFilename(rel.apk_url);
      apkBtn.setAttribute('aria-label', '下载 Android 安装包');
      btnRow.append(apkBtn);
    } else {
      const apkGuideBtn = el('a', 'btn-accent dock-btn', '下载 Android 版');
      apkGuideBtn.href = '#/android';
      apkGuideBtn.setAttribute('aria-label', '下载 Android 安装包');
      apkGuideBtn.addEventListener('click', (ev) => {
        ev.preventDefault();
        this.navigateSubroute('#/android');
      });
      btnRow.append(apkGuideBtn);
    }

    const iosBtn = el('a', 'btn-glass dock-btn', 'iPhone 快捷指令');
    iosBtn.href = '#/ios';
    iosBtn.setAttribute('aria-label', '查看 iPhone 快捷指令指南');
    iosBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      this.navigateSubroute('#/ios');
    });
    btnRow.append(iosBtn);
    dock.append(btnRow);

    main.append(dock);
    pendingCarouselMount?.();
  }

  private buildFooter(): HTMLElement {
    const footer = el('footer', 'quiet-footer');
    const links = el('div', 'footer-nav');

    const repoUrl = safeExternalUrl(this.config.github_repo_url);
    if (repoUrl) {
      const gh = el('a', 'footer-link', 'GitHub 开源仓库');
      gh.href = repoUrl;
      gh.target = '_blank';
      gh.rel = 'noopener noreferrer';
      links.append(gh);
    }

    const rel = this.manifest?.app_release ?? null;
    const androidLabel = rel
      ? `Android v${rel.version_name} · 签名指纹与安装说明`
      : 'Android 校验与安装说明';
    const androidLink = el('a', 'footer-link', androidLabel);
    androidLink.href = '#/android';
    androidLink.addEventListener('click', (ev) => {
      ev.preventDefault();
      this.navigateSubroute('#/android');
    });
    links.append(androidLink);

    const copyright = el('p', 'footer-copyright', this.config.copyright_notice);
    footer.append(links, copyright);
    return footer;
  }
}
