import { formatBytes, IssueItem, Manifest, safeExternalUrl } from './api';
import { ProjectConfig } from './config';
import { detectInAppBrowser } from './ua';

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

async function copyText(value: string, button: HTMLButtonElement, defaultLabel: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(value);
  } catch {
    const ta = document.createElement('textarea');
    ta.value = value;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    document.body.removeChild(ta);
  }
  button.textContent = '已复制';
  button.disabled = true;
  window.setTimeout(() => {
    button.textContent = defaultLabel;
    button.disabled = false;
  }, 1600);
}

function createBrandMark(): SVGSVGElement {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 32 32');
  svg.setAttribute('width', '24');
  svg.setAttribute('height', '24');
  svg.setAttribute('aria-hidden', 'true');

  const rect = document.createElementNS(ns, 'rect');
  rect.setAttribute('width', '32');
  rect.setAttribute('height', '32');
  rect.setAttribute('rx', '8');
  rect.setAttribute('fill', '#111916');

  const head = document.createElementNS(ns, 'path');
  head.setAttribute('d', 'M8 21V11l5 4h6l5-4v10c0 3.5-3 6-8 6s-8-2.5-8-6Z');
  head.setAttribute('fill', '#15734E');

  const eyeL = document.createElementNS(ns, 'circle');
  eyeL.setAttribute('cx', '13');
  eyeL.setAttribute('cy', '18.5');
  eyeL.setAttribute('r', '1.5');
  eyeL.setAttribute('fill', '#F2F5F2');

  const eyeR = document.createElementNS(ns, 'circle');
  eyeR.setAttribute('cx', '19');
  eyeR.setAttribute('cy', '18.5');
  eyeR.setAttribute('r', '1.5');
  eyeR.setAttribute('fill', '#F2F5F2');

  svg.append(rect, head, eyeL, eyeR);
  return svg;
}

function buildInAppBanner(appName: string): HTMLElement {
  const banner = el('aside', 'inapp-banner');
  banner.setAttribute('role', 'region');
  banner.setAttribute('aria-label', '内置浏览器下载提示');

  const inner = el('div', 'inapp-inner');
  const copy = el('div', 'inapp-copy');
  copy.append(
    el('strong', 'inapp-title', `当前在${appName}内置浏览器中，无法直接下载 Android 安装包`),
    el('p', 'inapp-desc', '请点击右上角菜单「···」，选择「在浏览器打开」即可正常下载。浏览图库与长按保存原图不受影响。'),
  );
  const dismiss = el('button', 'btn-quiet', '先看图库');
  dismiss.type = 'button';
  dismiss.addEventListener('click', () => banner.remove());

  inner.append(copy, dismiss);
  banner.append(inner);
  return banner;
}

function buildLightbox(): { dialog: HTMLDialogElement; open: (issue: IssueItem) => void } {
  const dialog = el('dialog', 'lightbox');
  dialog.setAttribute('aria-label', '原图预览');

  const frame = el('div', 'lightbox-shell');
  const top = el('div', 'lightbox-head');
  const titleWrap = el('div');
  const titleEl = el('h3', 'lightbox-title');
  const metaEl = el('p', 'lightbox-meta');
  titleWrap.append(titleEl, metaEl);

  const closeBtn = el('button', 'btn-quiet', '关闭');
  closeBtn.type = 'button';
  closeBtn.addEventListener('click', () => dialog.close());
  top.append(titleWrap, closeBtn);

  const imgWrap = el('div', 'lightbox-stage');
  const imgEl = el('img', 'lightbox-img');
  imgEl.decoding = 'async';
  imgWrap.append(imgEl);

  const foot = el('div', 'lightbox-foot');
  const creditEl = el('div', 'lightbox-credit');
  const dlLink = el('a', 'btn-primary', '下载官方原图');
  dlLink.setAttribute('download', '');
  foot.append(creditEl, dlLink);

  frame.append(top, imgWrap, foot);
  dialog.append(frame);

  dialog.addEventListener('click', (ev) => {
    if (ev.target === dialog) dialog.close();
  });

  const open = (issue: IssueItem) => {
    titleEl.textContent = issue.title;
    metaEl.textContent = `${issue.date}  原图 ${issue.orig.w}×${issue.orig.h}（${formatBytes(issue.orig.size_bytes)}）`;
    imgEl.src = issue.display.url;
    imgEl.alt = `${issue.title} 壁纸预览`;
    dlLink.href = issue.orig.url;
    dlLink.download = `${issue.id}${issue.orig.url.slice(issue.orig.url.lastIndexOf('.'))}`;

    creditEl.textContent = '';
    if (issue.source_url) {
      const link = el('a', 'text-link', `来源：${issue.source_credit}`);
      link.href = issue.source_url;
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      creditEl.append(link);
    } else {
      creditEl.textContent = `来源：${issue.source_credit}`;
    }

    if (typeof dialog.showModal === 'function') {
      dialog.showModal();
    } else {
      dialog.setAttribute('open', 'open');
    }
  };

  return { dialog, open };
}

function buildHero(
  manifest: Manifest | null,
  errorMsg: string | null,
  config: ProjectConfig,
  onRetry: () => void,
  onOpenLightbox: (issue: IssueItem) => void,
): HTMLElement {
  const section = el('section', 'hero');
  section.id = 'latest';

  if (errorMsg) {
    const empty = el('div', 'state-panel');
    empty.append(
      el('h1', 'hero-title', config.display_name),
      el('p', 'state-reason', errorMsg),
    );
    const retry = el('button', 'btn-primary', '重新加载');
    retry.type = 'button';
    retry.addEventListener('click', onRetry);
    empty.append(retry);
    section.append(empty);
    return section;
  }

  const latest =
    manifest?.issues.find((i) => i.id === manifest.latest_issue_id) ?? manifest?.issues[0] ?? null;

  if (!latest) {
    const empty = el('div', 'state-panel');
    empty.append(
      el('h1', 'hero-title', config.display_name),
      el('p', 'state-reason', '当前还没有已发布的节气壁纸。安装下方客户端后，下一期官方新图上线时将自动同步。'),
    );
    const jump = el('a', 'btn-primary', '获取自动换壁纸工具');
    jump.href = '#install';
    empty.append(jump);
    section.append(empty);
    return section;
  }

  const grid = el('div', 'hero-grid');

  const mat = el('figure', 'hero-mat');
  const trigger = el('button', 'mat-button');
  trigger.type = 'button';
  trigger.setAttribute('aria-label', `查看大图：${latest.title}`);
  const img = el('img', 'hero-artwork');
  img.src = latest.display.url;
  img.alt = `${latest.title} 官方节气图`;
  img.width = latest.display.w;
  img.height = latest.display.h;
  img.loading = 'eager';
  trigger.append(img);
  trigger.addEventListener('click', () => onOpenLightbox(latest));
  mat.append(trigger);

  const aside = el('div', 'hero-aside');
  const seal = el('span', 'season-seal', latest.tags.term_name_zh ? `本期节气` : '最新一期');
  const title = el('h1', 'hero-title', latest.title);
  const dateLine = el('p', 'hero-date', latest.date);
  const lead = el('p', 'hero-lead', config.tagline);

  const specs = el('dl', 'spec-list');
  const addSpec = (label: string, value: string, linkUrl?: string | null) => {
    const row = el('div', 'spec-row');
    row.append(el('dt', undefined, label));
    const dd = el('dd');
    if (linkUrl) {
      const a = el('a', 'text-link', value);
      a.href = linkUrl;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      dd.append(a);
    } else {
      dd.textContent = value;
    }
    row.append(dd);
    specs.append(row);
  };
  addSpec('原图规格', `${latest.orig.w} × ${latest.orig.h}（${formatBytes(latest.orig.size_bytes)}）`);
  addSpec('插画来源', latest.source_credit, latest.source_url);
  if (manifest?.next_expected) {
    const lbl = manifest.next_expected.label ? ` ${manifest.next_expected.label}` : '';
    addSpec('预计下期', `${manifest.next_expected.date}${lbl}`);
  }

  const actions = el('div', 'hero-actions');
  const downloadOrig = el('a', 'btn-primary', '下载官方原图');
  downloadOrig.href = latest.orig.url;
  downloadOrig.download = `${latest.id}${latest.orig.url.slice(latest.orig.url.lastIndexOf('.'))}`;

  const toInstall = el('a', 'btn-secondary', '获取自动换壁纸工具');
  toInstall.href = '#install';
  actions.append(downloadOrig, toInstall);

  aside.append(seal, title, dateLine, lead, specs, actions);
  grid.append(mat, aside);
  section.append(grid);
  return section;
}

function buildInstallSection(manifest: Manifest | null, config: ProjectConfig): HTMLElement {
  const section = el('section', 'install-section');
  section.id = 'install';

  const header = el('div', 'section-head');
  header.append(
    el('h2', 'section-title', '自动换壁纸'),
    el('p', 'section-sub', '装好后只在首次选一次生效范围，此后每逢官方更新自动同步。无广告、不收费、源码公开。'),
  );

  const split = el('div', 'install-split');

  // Column 1: Android APK
  const androidCol = el('div', 'install-pane');
  androidCol.append(el('h3', 'pane-title', 'Android 客户端'));
  const rel = manifest?.app_release ?? null;
  const repoUrl = safeExternalUrl(config.github_repo_url);

  if (rel) {
    androidCol.append(
      el(
        'p',
        'pane-lead',
        `按本机屏幕比例端侧裁切，默认使用高清展示版省流量，可在设置内开启原图与仅 Wi-Fi 下载。当前版本 v${rel.version_name}（${formatBytes(rel.size_bytes)}），支持 Android ${rel.min_sdk >= 26 ? '8.0' : rel.min_sdk} 及以上。`,
      ),
    );
    const dlRow = el('div', 'pane-actions');
    const dlBtn = el('a', 'btn-primary', `下载安装包 v${rel.version_name}`);
    dlBtn.href = rel.apk_url;
    dlBtn.download = '';
    dlRow.append(dlBtn);
    if (repoUrl) {
      const ghLink = el('a', 'btn-secondary', '前往 GitHub 核对发布页');
      ghLink.href = `${repoUrl.replace(/\/$/, '')}/releases`;
      ghLink.target = '_blank';
      ghLink.rel = 'noopener noreferrer';
      dlRow.append(ghLink);
    }
    androidCol.append(dlRow);

    if (rel.notes) {
      androidCol.append(el('p', 'release-notes', `更新说明：${rel.notes}`));
    }

    const checksumBox = el('div', 'checksum-box');
    const addHashRow = (label: string, hash: string, btnLabel: string) => {
      const row = el('div', 'hash-row');
      const head = el('div', 'hash-head');
      head.append(el('span', 'hash-label', label));
      const copyBtn = el('button', 'btn-micro', btnLabel);
      copyBtn.type = 'button';
      copyBtn.addEventListener('click', () => void copyText(hash, copyBtn, btnLabel));
      head.append(copyBtn);
      const code = el('code', 'hash-code', hash);
      row.append(head, code);
      checksumBox.append(row);
    };

    if (config.signing_cert_sha256) {
      addHashRow('签名证书 SHA-256 指纹（跨版本固定）', config.signing_cert_sha256, '复制证书指纹');
    } else {
      checksumBox.append(
        el('p', 'hash-note', '正式签名证书指纹将在首版正式包发布后公示于此，并与 GitHub Release 同步校验。'),
      );
    }
    addHashRow('当前 APK 文件 SHA-256', rel.sha256, '复制文件校验值');
    androidCol.append(checksumBox);
  } else {
    androidCol.append(
      el('p', 'pane-lead', 'Android 安装包尚未随本批静态内容一同发布。你也可以直接通过公开仓库源码自行编译，或稍后回访下载签名版。'),
    );
    if (repoUrl) {
      const ghLink = el('a', 'btn-secondary', '查看开源仓库与构建说明');
      ghLink.href = repoUrl;
      ghLink.target = '_blank';
      ghLink.rel = 'noopener noreferrer';
      androidCol.append(ghLink);
    }
  }

  const installGuide = el('details', 'guide-details');
  installGuide.append(el('summary', 'guide-summary', '首次侧载安装步骤（允许安装未知来源应用）'));
  const installSteps = el('ol', 'step-list');
  installSteps.append(
    el('li', undefined, '若从小红书或微信点开，先点右上角「···」选择「在浏览器打开」，再用系统浏览器下载 APK。'),
    el('li', undefined, '点击下载完成的安装包，系统提示风险时选择「允许来自此浏览器的应用」（小米/澎湃 OS 可在纯净模式提示中选单次授权）。'),
    el('li', undefined, '首次打开应用时，按屏幕引导一次性选好壁纸生效范围、通知权限与后台保活白名单，后续即可自动换图。'),
  );
  installGuide.append(installSteps);
  androidCol.append(installGuide);

  // Column 2: iOS Shortcuts
  const iosCol = el('div', 'install-pane');
  iosCol.append(el('h3', 'pane-title', 'iPhone 快捷指令'));
  iosCol.append(
    el(
      'p',
      'pane-lead',
      '受 iOS 系统限制，快捷指令无法后台监听推送，也无法导入未签名文件。通过「个人自动化」每天定时查一次接口，只在出现新一期或修正版时换图，不会覆盖你手动换好的壁纸。',
    ),
  );

  const shortcutUrl = safeExternalUrl(config.ios_shortcut_url);
  const iosEndpoint = `${config.site_url.replace(/\/$/, '')}/v1/ios/latest.json`;

  const iosActions = el('div', 'pane-actions');
  if (shortcutUrl) {
    const icloudBtn = el('a', 'btn-primary', '一键导入 iCloud 快捷指令');
    icloudBtn.href = shortcutUrl;
    icloudBtn.target = '_blank';
    icloudBtn.rel = 'noopener noreferrer';
    iosActions.append(icloudBtn);
  }
  const copyEp = el('button', shortcutUrl ? 'btn-secondary' : 'btn-primary', '复制 iOS 接口地址');
  copyEp.type = 'button';
  copyEp.addEventListener('click', () => void copyText(iosEndpoint, copyEp, '复制 iOS 接口地址'));
  iosActions.append(copyEp);
  iosCol.append(iosActions);

  const epRow = el('code', 'endpoint-code', iosEndpoint);
  iosCol.append(epRow);

  const steps = el('ol', 'step-list');
  steps.append(
    el('li', undefined, '在「快捷指令」新建指令：添加「获取 URL 内容」填入上方接口地址，再用「获取词典值」分别取出 issue_id、rev 与 display_url（想用原图则取 orig_url）。'),
    el('li', undefined, '将「issue_id@rev」与 iCloud Drive 文件中保存的上一期标记比对；相同则直接停止，避免覆盖你自己手动换的壁纸。'),
    el('li', undefined, '若不同，对取出的图片 URL 再执行一次「获取 URL 内容」，接「设定墙纸照片」，点选你正在使用的照片类锁屏，并展开关闭「显示预览」。最后把新标记写回文件。'),
    el('li', undefined, '在「自动化」新建「特定时间」自动化（如每天 12:30），选「立即运行」并关闭「运行时通知」，绑定刚才的快捷指令即可。'),
  );
  iosCol.append(steps);

  split.append(androidCol, iosCol);
  section.append(header, split);
  return section;
}

function buildGallery(
  manifest: Manifest | null,
  config: ProjectConfig,
  onOpenLightbox: (issue: IssueItem) => void,
): HTMLElement {
  const section = el('section', 'gallery-section');
  section.id = 'gallery';

  const count = manifest?.issues.length ?? 0;
  const header = el('div', 'section-head');
  header.append(
    el('h2', 'section-title', `近 ${config.retention_months} 个月图库`),
    el('p', 'section-sub', count > 0 ? `共收录 ${count} 期官方节气图，点击任意一幅可查看大图并下载无损原图。` : '等待首期作品收录。'),
  );
  section.append(header);

  if (!manifest || manifest.issues.length === 0) {
    return section;
  }

  const grid = el('div', 'gallery-grid');
  for (const issue of manifest.issues) {
    const item = el('article', 'print-item');
    const btn = el('button', 'print-button');
    btn.type = 'button';
    btn.setAttribute('aria-label', `查看 ${issue.title}（${issue.date}）`);

    const frame = el('div', 'print-frame');
    const img = el('img', 'print-thumb');
    img.src = issue.thumb.url;
    img.alt = `${issue.title} 节气图缩略图`;
    img.width = issue.thumb.w;
    img.height = issue.thumb.h;
    img.loading = 'lazy';
    img.decoding = 'async';
    frame.append(img);

    const caption = el('div', 'print-caption');
    caption.append(
      el('span', 'print-title', issue.title),
      el('time', 'print-date', issue.date),
    );

    btn.append(frame, caption);
    btn.addEventListener('click', () => onOpenLightbox(issue));
    item.append(btn);
    grid.append(item);
  }

  section.append(grid);
  return section;
}

function buildFooter(config: ProjectConfig): HTMLElement {
  const footer = el('footer', 'site-footer');
  const inner = el('div', 'footer-inner');
  inner.append(el('p', 'footer-copyright', config.copyright_notice));

  const links = el('div', 'footer-links');
  const repoUrl = safeExternalUrl(config.github_repo_url);
  if (repoUrl) {
    const repo = el('a', 'text-link', 'GitHub 开源仓库（支持 Fork 自建其他 IP 壁纸站）');
    repo.href = repoUrl;
    repo.target = '_blank';
    repo.rel = 'noopener noreferrer';
    links.append(repo);
  }
  inner.append(links);
  footer.append(inner);
  return footer;
}

export function renderApp(
  root: HTMLElement,
  config: ProjectConfig,
  manifest: Manifest | null,
  errorMsg: string | null,
  onRetry: () => void,
): void {
  document.title = config.display_name;
  root.textContent = '';

  const inAppName = detectInAppBrowser(navigator.userAgent);
  if (inAppName) {
    root.append(buildInAppBanner(inAppName));
  }

  const noticeText = manifest?.notice ?? config.notice;
  if (noticeText) {
    const notice = el('div', 'site-notice', noticeText);
    notice.setAttribute('role', 'status');
    root.append(notice);
  }

  const topbar = el('header', 'topbar');
  const topInner = el('div', 'topbar-inner');
  const brand = el('a', 'brand');
  brand.href = '#latest';
  brand.append(createBrandMark(), el('span', 'brand-name', config.display_name));

  const nav = el('nav', 'topnav');
  nav.setAttribute('aria-label', '页面导航');
  const mkNav = (href: string, label: string) => {
    const a = el('a', 'nav-link', label);
    a.href = href;
    return a;
  };
  nav.append(mkNav('#latest', '本期节气'), mkNav('#install', '自动换壁纸'), mkNav('#gallery', '往期图库'));
  topInner.append(brand, nav);
  topbar.append(topInner);

  const { dialog, open } = buildLightbox();

  const main = el('main', 'page-main');
  main.append(
    buildHero(manifest, errorMsg, config, onRetry, open),
    buildInstallSection(manifest, config),
    buildGallery(manifest, config, open),
  );

  root.append(topbar, main, buildFooter(config), dialog);
}
