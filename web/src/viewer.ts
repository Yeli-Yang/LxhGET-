import { formatBytes, IssueItem } from './api';

let activeViewerCleanup: (() => void) | null = null;
let viewerTokenSeq = 0;

function readViewerToken(state: unknown): string | null {
  if (!state || typeof state !== 'object') return null;
  const val = (state as Record<string, unknown>).__lxhViewer;
  return typeof val === 'string' ? val : null;
}

function stripViewerToken(state: unknown): Record<string, unknown> | null {
  if (!state || typeof state !== 'object') return null;
  const copy = { ...(state as Record<string, unknown>) };
  delete copy.__lxhViewer;
  return Object.keys(copy).length > 0 ? copy : null;
}

/** Immediately closes any open artwork zoom viewer cleanly (used when resetting to home). */
export function closeArtworkViewer(): void {
  if (activeViewerCleanup) {
    const fn = activeViewerCleanup;
    activeViewerCleanup = null;
    fn();
    return;
  }
  const existing = document.querySelector('.zoom-overlay');
  if (existing) existing.remove();
  document.body.classList.remove('modal-open');
}

/**
 * Shared-element FLIP zoom viewer: smoothly expands directly from the clicked
 * gallery card's screen rect into full focus, highlights the artwork & original
 * download button while fading secondary metadata, and zooms symmetrically back on close.
 */
export function openArtworkViewer(
  issue: IssueItem,
  sourceImgEl: HTMLImageElement | null,
): void {
  closeArtworkViewer();

  const triggerEl =
    document.activeElement &&
    typeof (document.activeElement as HTMLElement).focus === 'function'
      ? (document.activeElement as HTMLElement)
      : null;
  const prefersReduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const sourceRect = sourceImgEl?.getBoundingClientRect() ?? null;

  const overlay = document.createElement('div');
  overlay.className = 'zoom-overlay';
  overlay.setAttribute('role', 'dialog');
  overlay.setAttribute('aria-modal', 'true');
  overlay.setAttribute('aria-label', `${issue.title} 原图预览`);

  const backdrop = document.createElement('div');
  backdrop.className = 'zoom-backdrop';

  const closeBtn = document.createElement('button');
  closeBtn.type = 'button';
  closeBtn.className = 'zoom-close';
  closeBtn.setAttribute('aria-label', '关闭预览');
  closeBtn.textContent = '关闭';

  const layout = document.createElement('div');
  layout.className = 'zoom-layout';

  const stage = document.createElement('div');
  stage.className = 'zoom-stage';

  const img = document.createElement('img');
  img.className = 'zoom-img';
  img.alt = `${issue.title} 高清大图`;
  img.title = '点击放大查看细节';
  img.width = issue.display.w;
  img.height = issue.display.h;
  // Show already-decoded source frame immediately so FLIP zoom never flashes empty before display loads
  const instantSrc =
    sourceImgEl && sourceImgEl.complete && sourceImgEl.naturalWidth > 0
      ? sourceImgEl.currentSrc || sourceImgEl.src
      : issue.display.url;
  img.src = instantSrc;
  if (instantSrc !== issue.display.url) {
    const hiRes = new Image();
    hiRes.decoding = 'async';
    hiRes.onload = () => {
      if (img.isConnected) img.src = issue.display.url;
    };
    hiRes.src = issue.display.url;
  }
  img.addEventListener('click', (ev) => {
    ev.stopPropagation();
    const magnified = overlay.classList.toggle('is-magnified');
    img.title = magnified ? '点击还原视图' : '点击放大查看细节';
    if (!magnified) {
      overlay.scrollTop = 0;
    }
  });
  stage.append(img);

  // Clean info bar: prominent title + original download CTA; muted secondary metadata
  const dock = document.createElement('div');
  dock.className = 'zoom-dock';

  const textGroup = document.createElement('div');
  textGroup.className = 'zoom-text';
  const title = document.createElement('h2');
  title.className = 'zoom-title';
  title.textContent = issue.title;

  const meta = document.createElement('p');
  meta.className = 'zoom-meta-faded';
  const parts = [
    issue.date,
    `${issue.orig.w} × ${issue.orig.h}`,
    formatBytes(issue.orig.size_bytes),
  ];
  meta.textContent = parts.join('   ');

  const credit = document.createElement('p');
  credit.className = 'zoom-credit-faded';
  if (issue.source_url) {
    const link = document.createElement('a');
    link.href = issue.source_url;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.className = 'faded-link';
    link.textContent = `插画来源：${issue.source_credit}`;
    credit.append(link);
  } else {
    credit.textContent = `插画来源：${issue.source_credit}`;
  }
  textGroup.append(title, meta, credit);

  const dlBtn = document.createElement('a');
  dlBtn.className = 'btn-accent zoom-download';
  dlBtn.href = issue.orig.url;
  dlBtn.download = `${issue.id}${issue.orig.url.slice(issue.orig.url.lastIndexOf('.'))}`;
  dlBtn.textContent = '下载官方原图';

  const dockActions = document.createElement('div');
  dockActions.className = 'zoom-dock-actions';
  dockActions.append(dlBtn, closeBtn);

  dock.append(textGroup, dockActions);
  layout.append(stage, dock);
  overlay.append(backdrop, layout);
  document.body.append(overlay);
  document.body.classList.add('modal-open');

  // Integrate with browser / mobile hardware Back button so pressing Back closes
  // the artwork viewer cleanly instead of navigating away from the gallery.
  const viewerToken = `lxh_viewer_${++viewerTokenSeq}`;
  let hasHistoryEntry = false;
  if (typeof window.history?.pushState === 'function') {
    try {
      const baseState =
        window.history.state && typeof window.history.state === 'object'
          ? { ...(window.history.state as Record<string, unknown>) }
          : {};
      baseState.__lxhViewer = viewerToken;
      window.history.pushState(baseState, '', window.location?.href);
      hasHistoryEntry = true;
    } catch {
      hasHistoryEntry = false;
    }
  }

  // FLIP enter animation from clicked card rect
  let closing = false;
  if (sourceRect && !prefersReduced) {
    const targetRect = img.getBoundingClientRect();
    if (targetRect.width > 0 && targetRect.height > 0) {
      const dx = sourceRect.left + sourceRect.width / 2 - (targetRect.left + targetRect.width / 2);
      const dy = sourceRect.top + sourceRect.height / 2 - (targetRect.top + targetRect.height / 2);
      const sx = sourceRect.width / targetRect.width;
      const sy = sourceRect.height / targetRect.height;

      img.style.transition = 'none';
      img.style.transform = `translate3d(${dx.toFixed(1)}px, ${dy.toFixed(1)}px, 0) scale(${sx.toFixed(4)}, ${sy.toFixed(4)})`;
      img.style.borderRadius = '24px';
      // Force layout before animating to identity
      void img.offsetWidth;
    }
  }

  requestAnimationFrame(() => {
    overlay.classList.add('is-open');
    img.style.transition = prefersReduced
      ? 'opacity 180ms ease'
      : 'transform 420ms cubic-bezier(0.18, 0.9, 0.22, 1), border-radius 420ms cubic-bezier(0.18, 0.9, 0.22, 1)';
    img.style.transform = 'translate3d(0, 0, 0) scale(1, 1)';
    img.style.borderRadius = '18px';
  });

  function restoreFocus(): void {
    if (triggerEl && triggerEl.isConnected && typeof triggerEl.focus === 'function') {
      triggerEl.focus();
    }
  }

  function onPopState(): void {
    if (closing) return;
    if (readViewerToken(window.history?.state) !== viewerToken) {
      hasHistoryEntry = false;
      close(true);
    }
  }

  function destroyImmediately(): void {
    if (closing) return;
    closing = true;
    activeViewerCleanup = null;
    window.removeEventListener('keydown', onKeyDown);
    window.removeEventListener('popstate', onPopState);
    if (
      hasHistoryEntry &&
      readViewerToken(window.history?.state) === viewerToken &&
      typeof window.history?.replaceState === 'function'
    ) {
      hasHistoryEntry = false;
      try {
        window.history.replaceState(
          stripViewerToken(window.history.state),
          '',
          window.location?.href,
        );
      } catch {
        // ignore
      }
    }
    overlay.remove();
    document.body.classList.remove('modal-open');
    restoreFocus();
  }

  activeViewerCleanup = destroyImmediately;

  function close(fromHistory = false): void {
    if (closing) return;
    closing = true;
    activeViewerCleanup = null;
    window.removeEventListener('keydown', onKeyDown);
    window.removeEventListener('popstate', onPopState);
    overlay.classList.remove('is-magnified');

    if (
      !fromHistory &&
      hasHistoryEntry &&
      readViewerToken(window.history?.state) === viewerToken &&
      typeof window.history?.back === 'function'
    ) {
      hasHistoryEntry = false;
      try {
        window.history.back();
      } catch {
        // ignore
      }
    } else {
      hasHistoryEntry = false;
    }

    const liveSourceRect = sourceImgEl?.getBoundingClientRect() ?? sourceRect;
    const targetRect = img.getBoundingClientRect();

    overlay.classList.remove('is-open');
    restoreFocus();
    if (liveSourceRect && targetRect.width > 0 && targetRect.height > 0 && !prefersReduced) {
      const dx =
        liveSourceRect.left + liveSourceRect.width / 2 - (targetRect.left + targetRect.width / 2);
      const dy =
        liveSourceRect.top + liveSourceRect.height / 2 - (targetRect.top + targetRect.height / 2);
      const sx = liveSourceRect.width / targetRect.width;
      const sy = liveSourceRect.height / targetRect.height;

      img.style.transition = 'transform 300ms cubic-bezier(0.32, 0.72, 0, 1), opacity 260ms ease';
      img.style.transform = `translate3d(${dx.toFixed(1)}px, ${dy.toFixed(1)}px, 0) scale(${sx.toFixed(4)}, ${sy.toFixed(4)})`;
      img.style.opacity = '0.2';
    }

    window.setTimeout(
      () => {
        overlay.remove();
        document.body.classList.remove('modal-open');
      },
      prefersReduced ? 160 : 300,
    );
  }

  function onKeyDown(ev: KeyboardEvent): void {
    if (ev.key === 'Escape') {
      ev.preventDefault();
      close(false);
      return;
    }
    if (ev.key === 'Tab') {
      const focusables = Array.from(
        overlay.querySelectorAll<HTMLElement>(
          'a[href], button:not([disabled]), [tabindex]:not([tabindex="-1"])',
        ),
      );
      if (focusables.length === 0) {
        ev.preventDefault();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement;
      if (ev.shiftKey) {
        if (active === first || !overlay.contains(active)) {
          ev.preventDefault();
          last.focus();
        }
      } else if (active === last || !overlay.contains(active)) {
        ev.preventDefault();
        first.focus();
      }
    }
  }

  backdrop.addEventListener('click', () => close(false));
  closeBtn.addEventListener('click', () => close(false));
  stage.addEventListener('click', (ev) => {
    if (ev.target === stage) close(false);
  });
  window.addEventListener('keydown', onKeyDown);
  window.addEventListener('popstate', onPopState);
  closeBtn.focus();
}
