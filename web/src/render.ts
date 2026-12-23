import { Manifest, safeExternalUrl } from './api';
import { CarouselHandle, mountCircularGallery } from './carousel';
import { ProjectConfig } from './config';
import { buildAndroidSubpage, buildIosSubpage } from './pages';
import { buildAnnualSolarSlots, GallerySlot, getTodayCstIso } from './solarTerms';
import {
  applyTheme,
  ColorScheme,
  DEFAULT_PALETTE,
  extractPaletteFromImage,
  PaletteSeed,
  resolveAutoScheme,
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

export class AppShell {
  private carousel: CarouselHandle | null = null;
  private scheme: ColorScheme;
  private palette: PaletteSeed = DEFAULT_PALETTE;
  private activeSlotIndex: number | null = null;

  constructor(
    private readonly root: HTMLElement,
    private readonly config: ProjectConfig,
    private manifest: Manifest | null,
    private errorMsg: string | null,
    private readonly onRetry: () => void,
  ) {
    this.scheme = resolveAutoScheme();
    applyTheme(this.palette, this.scheme);
    window.addEventListener('hashchange', () => this.render());
  }

  updateData(manifest: Manifest | null, errorMsg: string | null): void {
    this.manifest = manifest;
    this.errorMsg = errorMsg;
    this.activeSlotIndex = null;
    this.render();
  }

  private toggleScheme(): void {
    this.scheme = this.scheme === 'day' ? 'night' : 'day';
    applyTheme(this.palette, this.scheme);
    const btn = this.root.querySelector('.scheme-toggle') as HTMLButtonElement | null;
    if (btn) this.syncSchemeButton(btn);
  }

  private syncSchemeButton(btn: HTMLButtonElement): void {
    btn.textContent = this.scheme === 'day' ? '☀ 日间' : '☾ 夜间';
    btn.setAttribute('aria-label', this.scheme === 'day' ? '切换为夜间暗色' : '切换为日间亮色');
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

    // Ambient full-bleed color glow layer synced with active artwork
    const ambient = el('div', 'ambient-backdrop');
    ambient.setAttribute('aria-hidden', 'true');
    ambient.append(el('div', 'ambient-orb orb-a'), el('div', 'ambient-orb orb-b'));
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

    // Minimal clean header: typography brand on left (zero ugly icon), day/night toggle on right
    const header = el('header', 'top-chrome');
    const brand = el('a', 'brand-link');
    brand.href = '#/';
    brand.addEventListener('click', (ev) => {
      ev.preventDefault();
      navigateTo('home');
    });
    brand.append(el('span', 'brand-title', this.config.display_name));

    const schemeBtn = el('button', 'scheme-toggle');
    schemeBtn.type = 'button';
    this.syncSchemeButton(schemeBtn);
    schemeBtn.addEventListener('click', () => this.toggleScheme());

    header.append(brand, schemeBtn);
    this.root.append(header);

    const route = currentRoute();
    const main = el('main', route === 'home' ? 'home-stage' : 'subpage-stage');

    if (route === 'android') {
      main.append(buildAndroidSubpage(this.manifest, this.config, () => navigateTo('home')));
    } else if (route === 'ios') {
      main.append(buildIosSubpage(this.config, () => navigateTo('home')));
    } else {
      this.renderHome(main, inApp);
    }

    this.root.append(main, this.buildFooter());
  }

  private renderHome(main: HTMLElement, inApp: string | null): void {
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
        };

        this.carousel = mountCircularGallery(stage, slots, {
          initialIndex: startIdx,
          onActiveChange: updateCaption,
          onSelectCenter: (issue, imgEl) => openArtworkViewer(issue, imgEl),
        });
      }
    }

    // Strictly TWO symmetrical primary buttons — zero extra subtitle links here
    const dock = el('section', 'client-dock');
    dock.setAttribute('aria-label', '客户端入口');

    const btnRow = el('div', 'dock-buttons');
    const rel = this.manifest?.app_release ?? null;

    if (rel && !inApp) {
      const apkBtn = el('a', 'btn-accent dock-btn', '下载 Android 安装包');
      apkBtn.href = rel.apk_url;
      apkBtn.download = '';
      btnRow.append(apkBtn);
    } else {
      const apkGuideBtn = el('a', 'btn-accent dock-btn', '下载 Android 安装包');
      apkGuideBtn.href = '#/android';
      apkGuideBtn.addEventListener('click', (ev) => {
        ev.preventDefault();
        navigateTo('android');
      });
      btnRow.append(apkGuideBtn);
    }

    const iosBtn = el('a', 'btn-glass dock-btn', 'iPhone 快捷指令指南');
    iosBtn.href = '#/ios';
    iosBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      navigateTo('ios');
    });
    btnRow.append(iosBtn);
    dock.append(btnRow);

    main.append(dock);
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
