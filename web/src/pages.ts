import { formatBytes, getFriendlyApkFilename, Manifest, safeExternalUrl } from './api';
import { ProjectConfig } from './config';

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

async function copyValue(value: string, button: HTMLButtonElement, label: string): Promise<void> {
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
    button.textContent = label;
    button.disabled = false;
  }, 1600);
}

function buildBackRow(config: ProjectConfig, onBack: () => void): HTMLElement {
  const bar = el('div', 'subpage-nav');
  const label = config.cadence === 'solar_terms' ? '返回节气画廊' : '返回作品画廊';
  const btn = el('button', 'btn-glass back-btn', label);
  btn.type = 'button';
  btn.addEventListener('click', onBack);
  bar.append(btn);
  return bar;
}

export function buildAndroidSubpage(
  manifest: Manifest | null,
  config: ProjectConfig,
  onBack: () => void,
): HTMLElement {
  const page = el('section', 'subpage');
  page.append(buildBackRow(config, onBack));

  const card = el('div', 'subpage-card');
  card.append(
    el('h1', 'subpage-title', 'Android 客户端下载与校验'),
    el(
      'p',
      'subpage-lead',
      '极简原生客户端，首次启动一次性配齐生效范围、通知与后台保活后即可安静自动追更。默认使用高清展示版省流量，设置内可选官方原图与仅 Wi-Fi 下载。',
    ),
  );

  const rel = manifest?.app_release ?? null;
  const repoUrl = safeExternalUrl(config.github_repo_url);

  if (rel) {
    const metaRow = el('div', 'subpage-meta-row');
    metaRow.append(
      el('span', 'meta-pill', `版本 v${rel.version_name}`),
      el('span', 'meta-pill', formatBytes(rel.size_bytes)),
      el('span', 'meta-pill', `Android ${rel.min_sdk >= 26 ? '8.0' : rel.min_sdk}+`),
    );
    card.append(metaRow);

    const actions = el('div', 'subpage-actions');
    const dl = el('a', 'btn-accent', `下载安装包 v${rel.version_name}`);
    dl.href = rel.apk_url;
    dl.download = getFriendlyApkFilename(rel.apk_url);
    actions.append(dl);

    if (repoUrl) {
      const gh = el('a', 'btn-glass', '前往 GitHub Releases 核对');
      gh.href = `${repoUrl.replace(/\/$/, '')}/releases`;
      gh.target = '_blank';
      gh.rel = 'noopener noreferrer';
      actions.append(gh);
    }
    card.append(actions);

    if (rel.notes) {
      card.append(el('p', 'subpage-notes', `本版更新：${rel.notes}`));
    }

    const hashPanel = el('div', 'hash-panel');
    const addHash = (label: string, val: string, copyLabel: string) => {
      const block = el('div', 'hash-block');
      const head = el('div', 'hash-head');
      head.append(el('span', 'hash-label', label));
      const btn = el('button', 'btn-chip', copyLabel);
      btn.type = 'button';
      btn.addEventListener('click', () => void copyValue(val, btn, copyLabel));
      head.append(btn);
      block.append(head, el('code', 'mono-block', val));
      hashPanel.append(block);
    };

    if (config.signing_cert_sha256) {
      addHash('签名证书 SHA-256 指纹（跨版本永久不变）', config.signing_cert_sha256, '复制证书指纹');
    } else {
      hashPanel.append(
        el('p', 'hash-faded', '正式签名证书指纹将在首版正式签名包发布后公示于此，并与 GitHub Release 双渠道对照。'),
      );
    }
    addHash('当前 APK 文件 SHA-256 校验值', rel.sha256, '复制校验值');
    card.append(hashPanel);
  } else {
    card.append(
      el('p', 'subpage-notes', '安装包尚未随本批内容一同发布。你也可以前往公开 GitHub 仓库自行编译。'),
    );
    if (repoUrl) {
      const gh = el('a', 'btn-accent', '打开 GitHub 开源仓库');
      gh.href = repoUrl;
      gh.target = '_blank';
      gh.rel = 'noopener noreferrer';
      card.append(gh);
    }
  }

  const guide = el('div', 'guide-block');
  guide.append(el('h2', 'guide-title', '侧载安装与国产机型提示'));
  const ol = el('ol', 'guide-steps');
  ol.append(
    el('li', undefined, '若从应用内置浏览器点开，先点右上角「···」选择「在浏览器打开」，再用系统浏览器下载 APK。'),
    el('li', undefined, '安装时若提示未知来源应用，选择「允许来自此浏览器的应用」即可（本应用零存储权限、零广告、零统计 SDK）。'),
    el('li', undefined, '首次打开应用时，按界面指引一次选好壁纸范围、通知、电池白名单及厂商自启动（小米/澎湃 OS 建议同时关闭系统「锁屏画报」）。'),
  );
  guide.append(ol);
  card.append(guide);

  page.append(card);
  return page;
}

export function buildIosSubpage(
  config: ProjectConfig,
  onBack: () => void,
): HTMLElement {
  const page = el('section', 'subpage');
  page.append(buildBackRow(config, onBack));

  const card = el('div', 'subpage-card');
  card.append(
    el('h1', 'subpage-title', 'iPhone 快捷指令自动换壁纸指南'),
    el(
      'p',
      'subpage-lead',
      'iOS 不允许导入未签名的快捷指令文件，也无法后台静默推送换图。通过「个人自动化」每天定时检查一次静态接口，仅在出现新一期或修正版时换图，不会覆盖你手动设好的壁纸。',
    ),
  );

  const endpoint = `${config.site_url.replace(/\/$/, '')}/v1/ios/latest.json`;
  const shortcutUrl = safeExternalUrl(config.ios_shortcut_url);

  const actions = el('div', 'subpage-actions');
  if (shortcutUrl) {
    const icloud = el('a', 'btn-accent', '一键导入 iCloud 快捷指令');
    icloud.href = shortcutUrl;
    icloud.target = '_blank';
    icloud.rel = 'noopener noreferrer';
    actions.append(icloud);
  }
  const copyBtn = el('button', shortcutUrl ? 'btn-glass' : 'btn-accent', '复制 iOS 接口地址');
  copyBtn.type = 'button';
  copyBtn.addEventListener('click', () => void copyValue(endpoint, copyBtn, '复制 iOS 接口地址'));
  actions.append(copyBtn);
  card.append(actions);

  const epBlock = el('div', 'hash-panel');
  epBlock.append(el('span', 'hash-label', 'iOS 静态接口地址'), el('code', 'mono-block', endpoint));
  card.append(epBlock);

  const guide = el('div', 'guide-block');
  guide.append(el('h2', 'guide-title', '四步完成自动换壁纸配置'));
  const ol = el('ol', 'guide-steps');
  ol.append(
    el('li', undefined, '在「快捷指令」新建指令：添加「获取 URL 内容」填入上方接口地址，再用「获取词典值」依次读取 issue_id、rev 与 display_url（若想直接用无损原图，改读 orig_url）。'),
    el('li', undefined, '把「issue_id@rev」与 iCloud Drive 文件中保存的上一期标记比对；如果一致则直接「停止此快捷指令」，绝不覆盖你手动换好的壁纸。'),
    el('li', undefined, '若不一致，对取出的图片链接再执行一次「获取 URL 内容」，接「设定墙纸照片」，点选你正在使用的照片类锁屏，并展开关闭「显示预览」，最后将新标记写回文件。'),
    el('li', undefined, '切到「自动化」新建「特定时间」自动化（如每天 12:30），选「立即运行」并关闭「运行时通知」，绑定刚才建好的快捷指令即可。'),
  );
  guide.append(ol);
  card.append(guide);

  page.append(card);
  return page;
}
