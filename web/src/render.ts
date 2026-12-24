import { Manifest, safeExternalUrl } from './api';
import { CarouselHandle, mountCircularGallery } from './carousel';
import { ProjectConfig } from './config';
import { installLiquidGlassPointerTracking } from './liquidGlass';
import { buildAndroidSubpage, buildIosSubpage } from './pages';
import { buildAnnualSolarSlots, formatLunarDateCst, GallerySlot, getTodayCstIso } from './solarTerms';
import {
  applyTheme,
  ColorScheme,
  DEFAULT_PALETTE,
  extractPaletteFromImage,
  getLocalSunTimes,
  loadSavedSchemeMode,
  PaletteSeed,
  refreshGeoSilentlyIfGranted,
  requestCoarseGeoLocation,
  resolveLocalGeoLocation,
  resolveSchemeForMode,
  saveSchemeMode,
  SchemeMode,
} from './theme';
import { detectInAppBrowser } from './ua';
import { openArtworkViewer } from './viewer';

type Route = 'home' | 'android' | 'ios';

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

function currentRoute(): Route {
  const hash = window.location.hash.replace(/^#\/?/, '').toLowerCase();
  if (hash === 'android') return 'android';
  if (hash === 'ios') return 'ios';
  return 'home';
}

function navigateTo(route: Route): void {
  const targetHash = route === 'home' ? '#/' : `#/${route}`;
  if (window.location.hash !== targetHash) {
    window.location.hash = targetHash;
  }
}

const SVG_NS = 'http://www.w3.org/2000/svg';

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
  private geoPromptAttempted = false;

  constructor(
    private readonly root: HTMLElement,
    private readonly config: ProjectConfig,
    private manifest: Manifest | null,
    private errorMsg: string | null,
    private readonly onRetry: () => void,
  ) {
    this.schemeMode = loadSavedSchemeMode();
    this.scheme = resolveSchemeForMode(this.schemeMode);
    applyTheme(this.palette, this.scheme);
    installLiquidGlassPointerTracking();
    window.addEventListener('hashchange', () => this.render());

    // Silently refresh exact local coordinates only if user previously granted geolocation
    refreshGeoSilentlyIfGranted(() => this.refreshAutoScheme());

    // Refresh automatic local sunrise/sunset state every minute while tab stays open
    window.setInterval(() => this.refreshAutoScheme(), 60_000);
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
    const lunarEl = this.root.querySelector('.today-lunar');
    if (lunarEl) {
      const lunar = formatLunarDateCst();
      lunarEl.textContent = lunar ? `今日 · ${lunar}` : '';
    }
  }

  updateData(manifest: Manifest | null, errorMsg: string | null): void {
    this.manifest = manifest;
    this.errorMsg = errorMsg;
    this.activeSlotIndex = null;
    this.render();
  }

  private setSchemeMode(mode: SchemeMode): void {
    const alreadyAuto = this.schemeMode === 'auto' && mode === 'auto';
    this.schemeMode = mode;
    saveSchemeMode(mode);
    this.scheme = resolveSchemeForMode(mode);
    applyTheme(this.palette, this.scheme);
    this.syncSchemeControl();

    // Optional zero-nag upgrade: clicking A a second time while already in Auto refines via coarse geolocation
    if (alreadyAuto && !this.geoPromptAttempted && resolveLocalGeoLocation().source !== 'geolocation') {
      this.geoPromptAttempted = true;
      requestCoarseGeoLocation(() => this.refreshAutoScheme());
    }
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
    } else if (loc.source === 'geolocation') {
      autoLabel = `自动 · ${loc.label}精准日出 ${sun.sunriseText} / 日落 ${sun.sunsetText}`;
    } else {
      autoLabel = `自动 · ${loc.label}日出 ${sun.sunriseText} / 日落 ${sun.sunsetText}（再点可精确定位）`;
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

  private applyPaletteFromImage(img: HTMLImageElement | null): void {
    if (!img) return;
    const extracted = extractPaletteFromImage(img);
    if (extracted) {
      this.palette = extracted;
      applyTheme(this.palette, this.scheme);
    }
  }

  private buildGallerySlots(): { slots: GallerySlot[]; initialIndex: number } {
    const issues = this.manifest?.issues ?? [];
    if (this.config.cadence === 'solar_terms') {
      const todayIso = getTodayCstIso();
      const year = Number(todayIso.slice(0, 4));
      return buildAnnualSolarSlots(year, issues, todayIso, this.manifest?.latest_issue_id ?? null);
    }

    const generic: GallerySlot[] = issues.map((issue) => ({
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
    this.carousel?.destroy();
    this.carousel = null;
    this.root.textContent = '';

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
    if (inApp) {
      const tip = el('aside', 'inapp-pill');
      tip.append(
        el('span', undefined, `当前在${inApp}内置浏览器中，下载安装包请点右上角「···」选「在浏览器打开」`),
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

    // Minimal clean header: typography brand + quiet today lunar date on left, A/Sun/Moon pill on right
    const header = el('header', 'top-chrome');
    const brandStack = el('div', 'brand-stack');
    const brand = el('a', 'brand-link');
    brand.href = '#/';
    brand.addEventListener('click', (ev) => {
      ev.preventDefault();
      navigateTo('home');
    });
    brand.append(el('span', 'brand-title', this.config.display_name));
    brandStack.append(brand);

    const todayLunar = formatLunarDateCst();
    if (todayLunar) {
      const lunarEl = el('span', 'today-lunar', `今日 · ${todayLunar}`);
      lunarEl.setAttribute('aria-label', `今日农历${todayLunar}`);
      brandStack.append(lunarEl);
    }

    const schemeControl = this.buildSchemeControl();
    header.append(brandStack, schemeControl);
    this.root.append(header);

    const route = currentRoute();
    const main = el('main', route === 'home' ? 'home-stage' : 'subpage-stage');
    // Attach main & footer to live DOM before mounting the carousel so stageEl has real layout dimensions on frame 1
    this.root.append(main, this.buildFooter());

    if (route === 'android') {
      main.append(buildAndroidSubpage(this.manifest, this.config, () => navigateTo('home')));
    } else if (route === 'ios') {
      main.append(buildIosSubpage(this.config, () => navigateTo('home')));
    } else {
      this.renderHome(main, inApp);
    }
  }

  private renderHome(main: HTMLElement, inApp: string | null): void {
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
    } else {
      const { slots, initialIndex } = this.buildGallerySlots();
      if (slots.length === 0) {
        const panel = el('div', 'empty-center');
        panel.append(
          el('h1', 'active-title', this.config.display_name),
          el('p', 'active-sub', '首期官方节气图尚未发布，安装下方小工具后即可自动追更。'),
        );
        main.append(panel);
      } else {
        const startIdx = this.activeSlotIndex ?? initialIndex;
        const galleryWrap = el('section', 'gallery-showcase');
        galleryWrap.setAttribute('aria-label', '年度节气画廊');

        const stage = el('div', 'carousel-stage');
        stage.setAttribute('role', 'region');
        stage.setAttribute('aria-label', '左右滑动浏览年度 24 节气');

        const caption = el('div', 'active-caption');
        const titleRow = el('div', 'caption-row');
        const titleEl = el('h1', 'active-title');

        if (slots.length > 1) {
          const prevBtn = el('button', 'caption-arrow', '‹');
          prevBtn.type = 'button';
          prevBtn.setAttribute('aria-label', '上一个节气');
          prevBtn.addEventListener('click', () => this.carousel?.step(-1));

          const nextBtn = el('button', 'caption-arrow', '›');
          nextBtn.type = 'button';
          nextBtn.setAttribute('aria-label', '下一个节气');
          nextBtn.addEventListener('click', () => this.carousel?.step(1));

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
          this.applyPaletteFromImage(imgEl);
          const wash = this.root.querySelector('.ambient-art-wash') as HTMLImageElement | null;
          if (wash && slot.issue) {
            const nextSrc = slot.issue.thumb.url;
            if (wash.getAttribute('src') !== nextSrc) {
              wash.src = nextSrc;
            }
            wash.classList.add('is-visible');
          }
        };

        pendingCarouselMount = () => {
          this.carousel = mountCircularGallery(stage, slots, {
            initialIndex: startIdx,
            onActiveChange: updateCaption,
            onSelectCenter: (issue, imgEl) => openArtworkViewer(issue, imgEl),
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
      apkBtn.download = '';
      apkBtn.setAttribute('aria-label', '下载 Android 安装包');
      btnRow.append(apkBtn);
    } else {
      const apkGuideBtn = el('a', 'btn-accent dock-btn', '下载 Android 版');
      apkGuideBtn.href = '#/android';
      apkGuideBtn.setAttribute('aria-label', '下载 Android 安装包');
      apkGuideBtn.addEventListener('click', (ev) => {
        ev.preventDefault();
        navigateTo('android');
      });
      btnRow.append(apkGuideBtn);
    }

    const iosBtn = el('a', 'btn-glass dock-btn', 'iPhone 快捷指令');
    iosBtn.href = '#/ios';
    iosBtn.setAttribute('aria-label', '查看 iPhone 快捷指令指南');
    iosBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      navigateTo('ios');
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
      navigateTo('android');
    });
    links.append(androidLink);

    const copyright = el('p', 'footer-copyright', this.config.copyright_notice);
    footer.append(links, copyright);
    return footer;
  }
}
