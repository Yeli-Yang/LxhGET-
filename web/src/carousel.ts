import { IssueItem } from './api';
import { GallerySlot } from './solarTerms';

export interface CardPose {
  translateX: number;
  translateZ: number;
  scale: number;
  rotateY: number;
  opacity: number;
  zIndex: number;
}

export interface CardMetrics {
  width: number;
  height: number;
}

/**
 * Computes the dominant published artwork aspect ratio so locked/upcoming
 * placeholder slots harmonize with real artworks instead of dwarfing narrow posters.
 */
export function resolveReferenceAspect(items: readonly GallerySlot[]): number {
  const published = items
    .filter((it) => it.issue)
    .map((it) => it.issue!.display.w / Math.max(1, it.issue!.display.h))
    .sort((a, b) => a - b);
  if (published.length === 0) return 0.75;
  return published[Math.floor(published.length / 2)];
}

/**
 * Sizes a gallery card to fill the carousel stage generously (94% height fill)
 * without ever overflowing stage bounds or slicing rounded corners.
 */
export function computeCardMetrics(stageW: number, stageH: number, aspect: number): CardMetrics {
  const safeH = stageH > 0 ? stageH : 400;
  const safeW = stageW > 0 ? stageW : 1000;
  const maxH = Math.max(220, Math.round(safeH * 0.94));
  const maxW =
    safeW < 640
      ? Math.round(Math.min(safeW * 0.78, 340))
      : Math.round(Math.min(safeW * 0.42, 480));

  let cardH = maxH;
  let cardW = cardH * aspect;
  if (cardW > maxW) {
    cardW = maxW;
    cardH = cardW / aspect;
  }
  return {
    width: Math.round(cardW),
    height: Math.round(cardH),
  };
}

/**
 * Adapts horizontal carousel step spacing to the actual rendered card width
 * so tall 9:19 posters stay cozily grouped while wide artworks never collide.
 */
export function computeCarouselSpacing(stageW: number, referenceCardW: number): number {
  const safeW = stageW > 0 ? stageW : 1000;
  if (safeW < 520) {
    return Math.max(175, Math.min(Math.round(safeW * 0.68), Math.round(referenceCardW * 0.9)));
  }
  return Math.max(185, Math.min(Math.round(safeW * 0.3), Math.round(referenceCardW * 1.02)));
}

export function wrapIndex(index: number, length: number): number {
  if (length <= 0) return 0;
  return ((index % length) + length) % length;
}

/**
 * Reconciles a fixed-size DOM card pool against the newly needed logical indices.
 * Any logicalIndex still visible keeps its exact same DOM slot (zero <img> src overwrite,
 * zero old-photo ghosting); only off-screen slots are recycled for newly entering far edges.
 */
export function reconcilePoolSlots(
  currentLogical: ReadonlyArray<number | null>,
  neededLogical: readonly number[],
): number[] {
  const neededSet = new Set(neededLogical);
  const assigned = new Set<number>();
  const result: Array<number | null> = new Array(neededLogical.length).fill(null);

  for (let i = 0; i < result.length; i++) {
    const cur = currentLogical[i];
    if (cur !== null && cur !== undefined && neededSet.has(cur) && !assigned.has(cur)) {
      result[i] = cur;
      assigned.add(cur);
    }
  }

  let missPtr = 0;
  const missing = neededLogical.filter((idx) => !assigned.has(idx));
  for (let i = 0; i < result.length; i++) {
    if (result[i] === null) {
      result[i] = missing[missPtr++];
    }
  }

  return result as number[];
}

/** Apple Designing Fluid Interfaces exponential momentum projection. */
export function projectMomentum(velocityPxPerSec: number, decelerationRate = 0.992): number {
  if (velocityPxPerSec === 0) return 0;
  return (velocityPxPerSec / 1000) * (decelerationRate / (1 - decelerationRate));
}

export function computeCardPose(signedDistance: number, spacingPx: number): CardPose {
  const absD = Math.abs(signedDistance);
  if (absD >= 3.0) {
    return {
      translateX: signedDistance * spacingPx * 0.8,
      translateZ: -220,
      scale: 0.62,
      rotateY: signedDistance > 0 ? -24 : 24,
      opacity: 0,
      zIndex: 1,
    };
  }
  const compression = 1 - 0.09 * Math.min(absD, 2.5);
  const translateX = signedDistance * spacingPx * compression;
  const scale = Math.max(0.66, 1 - 0.165 * absD);
  const translateZ = -absD * 68;
  const rotateY = Math.max(-22, Math.min(22, -signedDistance * 10.5));
  const opacity = Math.max(0, Math.min(1, 1 - 0.35 * absD));
  const zIndex = 100 - Math.round(absD * 20);
  return { translateX, translateZ, scale, rotateY, opacity, zIndex };
}

export interface CarouselOptions {
  initialIndex: number;
  cadence?: 'solar_terms' | 'none';
  onActiveChange: (slot: GallerySlot, activeIdx: number, imgEl: HTMLImageElement | null) => void;
  onSelectCenter: (issue: IssueItem, imgEl: HTMLImageElement) => void;
}

export interface CarouselHandle {
  destroy: () => void;
  step: (delta: number) => void;
  jumpTo: (targetIndex: number, animate?: boolean) => void;
}

interface SlotView {
  el: HTMLElement;
  thumbImg: HTMLImageElement;
  displayImg: HTMLImageElement;
  sheen: HTMLElement;
  badge: HTMLElement;
  placeholder: HTMLElement;
  phSeq: HTMLElement;
  phTitle: HTMLElement;
  phStatus: HTMLElement;
  phDate: HTMLElement;
  logicalIndex: number | null;
  boundSlotKey: string;
  boundIssueId: string | null;
  framedStageW: number;
  framedStageH: number;
}

export function mountCircularGallery(
  stageEl: HTMLElement,
  items: GallerySlot[],
  opts: CarouselOptions,
): CarouselHandle {
  const count = items.length;
  const prefersReduced =
    typeof window !== 'undefined' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  const track = document.createElement('div');
  track.className = 'carousel-track';
  stageEl.append(track);

  const poolSize = count === 1 ? 1 : 7;
  const slots: SlotView[] = Array.from({ length: poolSize }, () => {
    const card = document.createElement('article');
    card.className = 'gallery-card';
    card.setAttribute('tabindex', '-1');

    // Dual-layer progressive image stack:
    // thumbImg stays visible immediately; displayImg fades smoothly on top once decoded.
    const thumbImg = document.createElement('img');
    thumbImg.className = 'gallery-card-img gallery-card-thumb';
    thumbImg.draggable = false;
    thumbImg.decoding = 'async';

    const displayImg = document.createElement('img');
    displayImg.className = 'gallery-card-img gallery-card-display';
    displayImg.draggable = false;
    displayImg.decoding = 'async';
    displayImg.alt = '';

    const sheen = document.createElement('div');
    sheen.className = 'gallery-card-sheen';

    const badge = document.createElement('span');
    badge.className = 'gallery-card-hint';
    badge.textContent = '点击查看原图';

    // Calm placeholder surface for upcoming (countdown) or not-yet-archived solar terms
    const placeholder = document.createElement('div');
    placeholder.className = 'slot-placeholder';
    const phSeq = document.createElement('span');
    phSeq.className = 'slot-ph-seq';
    const phTitle = document.createElement('span');
    phTitle.className = 'slot-ph-title';
    const phStatus = document.createElement('span');
    phStatus.className = 'slot-ph-countdown';
    const phDate = document.createElement('span');
    phDate.className = 'slot-ph-date';
    placeholder.append(phSeq, phTitle, phStatus, phDate);

    card.append(thumbImg, displayImg, sheen, badge, placeholder);
    track.append(card);
    return {
      el: card,
      thumbImg,
      displayImg,
      sheen,
      badge,
      placeholder,
      phSeq,
      phTitle,
      phStatus,
      phDate,
      logicalIndex: null,
      boundSlotKey: '',
      boundIssueId: null,
      framedStageW: -1,
      framedStageH: -1,
    };
  });

  let position = opts.initialIndex;
  let target = opts.initialIndex;
  let velocity = 0;
  let rafId = 0;
  let layoutRafId = 0;
  let idlePreloadId = 0;
  let lastTs = 0;
  let lastReportedIdx = -1;
  let lastStageW = -1;
  let lastStageH = -1;

  let dragging = false;
  let dragMoved = false;
  let activePointerId: number | null = null;
  let dragStartX = 0;
  let dragStartPos = 0;
  let downLogicalIndex: number | null = null;
  let disarmGhostClick: (() => void) | null = null;
  const history: Array<{ x: number; t: number }> = [];

  /**
   * On mobile touchscreens, opening a full-screen modal synchronously inside `pointerup`
   * causes the browser's trailing synthesized `click` event (~10-300ms later) to hit the
   * newly mounted `.zoom-img` right under the finger, immediately toggling `is-magnified`
   * and hiding the info dock/close button. Absorb that single trailing click while disarming
   * immediately upon any genuinely new `pointerdown` or `keydown`.
   */
  function armGhostClickGuard(): void {
    disarmGhostClick?.();
    if (typeof window === 'undefined') return;
    let active = true;
    let timerId = 0;
    const disarm = () => {
      if (!active) return;
      active = false;
      if (disarmGhostClick === disarm) disarmGhostClick = null;
      if (timerId && typeof window.clearTimeout === 'function') {
        window.clearTimeout(timerId);
      }
      window.removeEventListener('click', swallowClick, true);
      window.removeEventListener('pointerdown', disarm, true);
      window.removeEventListener('keydown', disarm, true);
    };
    const swallowClick = (clickEv: Event) => {
      if (!active) return;
      clickEv.preventDefault();
      clickEv.stopPropagation();
      if (typeof clickEv.stopImmediatePropagation === 'function') {
        clickEv.stopImmediatePropagation();
      }
      disarm();
    };
    disarmGhostClick = disarm;
    window.addEventListener('click', swallowClick, true);
    window.addEventListener('pointerdown', disarm, true);
    window.addEventListener('keydown', disarm, true);
    if (typeof window.setTimeout === 'function') {
      timerId = window.setTimeout(disarm, 450);
    }
  }

  const referenceAspect = resolveReferenceAspect(items);
  const altSuffix = opts.cadence === 'none' ? '作品图' : '节气图';

  function computeSpacingForStage(stageW: number, stageH: number): number {
    const refMetrics = computeCardMetrics(stageW, stageH, referenceAspect);
    return computeCarouselSpacing(stageW, refMetrics.width);
  }

  function getSpacingPx(): number {
    const w = lastStageW >= 0 ? lastStageW : stageEl.clientWidth;
    const h = lastStageH >= 0 ? lastStageH : stageEl.clientHeight;
    return computeSpacingForStage(w, h);
  }

  function getBestLoadedImg(view: SlotView): HTMLImageElement | null {
    if (
      view.displayImg.classList.contains('is-ready') &&
      view.displayImg.complete &&
      view.displayImg.naturalWidth > 0
    ) {
      return view.displayImg;
    }
    if (
      view.thumbImg.classList.contains('is-ready') &&
      view.thumbImg.complete &&
      view.thumbImg.naturalWidth > 0
    ) {
      return view.thumbImg;
    }
    return null;
  }

  function applyCardAspectFrame(
    view: SlotView,
    item: GallerySlot,
    stageW: number,
    stageH: number,
  ): void {
    const aspect = item.issue
      ? item.issue.display.w / Math.max(1, item.issue.display.h)
      : referenceAspect;
    const { width: rw, height: rh } = computeCardMetrics(stageW, stageH, aspect);
    view.el.style.width = `${rw}px`;
    view.el.style.height = `${rh}px`;
    view.el.style.marginLeft = `${Math.round(-rw / 2)}px`;
    view.el.style.marginTop = `${Math.round(-rh / 2)}px`;
    view.framedStageW = stageW;
    view.framedStageH = stageH;
  }

  function clearImageElement(img: HTMLImageElement): void {
    img.classList.remove('is-ready');
    img.removeAttribute('src');
    img.removeAttribute('fetchpriority');
    delete img.dataset.src;
  }

  function ensureThumbLoaded(view: SlotView, item: GallerySlot, isCenter: boolean): void {
    if (!item.issue || view.boundIssueId !== item.issue.id) return;
    const priority = isCenter ? 'high' : 'low';
    view.thumbImg.setAttribute('fetchpriority', priority);
    const thumbUrl = item.issue.thumb.url;
    if (view.thumbImg.dataset.src === thumbUrl) return;

    view.thumbImg.dataset.src = thumbUrl;
    view.thumbImg.alt = `${item.title} ${altSuffix}`;
    view.thumbImg.src = thumbUrl;
    if (view.thumbImg.complete && view.thumbImg.naturalWidth > 0) {
      view.thumbImg.classList.add('is-ready');
      view.el.classList.remove('is-loading');
    }
  }

  function bindSlotContent(
    view: SlotView,
    logicalIndex: number,
    absDistance: number,
    stageW: number,
    stageH: number,
  ): void {
    const idx = wrapIndex(logicalIndex, count);
    const item = items[idx];

    view.logicalIndex = logicalIndex;
    view.el.dataset.logicalIndex = String(logicalIndex);

    const bindKey = `${idx}:${item.status}:${item.issue?.id ?? ''}`;
    const isNearVisible = absDistance <= 2.3;
    const isCenter = absDistance < 0.35;
    const contentChanged = view.boundSlotKey !== bindKey;
    const stageSizeChanged = view.framedStageW !== stageW || view.framedStageH !== stageH;

    if (contentChanged || stageSizeChanged) {
      applyCardAspectFrame(view, item, stageW, stageH);
    }

    if (!contentChanged) {
      if (item.issue && isNearVisible) {
        ensureThumbLoaded(view, item, isCenter);
      }
      return;
    }
    view.boundSlotKey = bindKey;

    if (item.issue) {
      const issueId = item.issue.id;
      const issueChanged = view.boundIssueId !== issueId;
      view.boundIssueId = issueId;

      view.el.classList.remove('is-locked');
      view.thumbImg.style.display = 'block';
      view.displayImg.style.display = 'block';
      view.sheen.style.display = 'block';
      view.badge.style.display = '';
      view.placeholder.style.display = 'none';

      if (issueChanged) {
        // Hide stale decoded bitmap immediately before assigning new URL (prevents old-photo ghosting)
        clearImageElement(view.thumbImg);
        clearImageElement(view.displayImg);
        view.el.classList.add('is-loading');
      }
      if (isNearVisible) {
        ensureThumbLoaded(view, item, isCenter);
      }
      view.el.setAttribute('aria-disabled', 'false');
    } else {
      view.boundIssueId = null;
      view.el.classList.add('is-locked');
      view.el.classList.remove('is-loading');
      view.thumbImg.style.display = 'none';
      view.displayImg.style.display = 'none';
      clearImageElement(view.thumbImg);
      clearImageElement(view.displayImg);
      view.sheen.style.display = 'none';
      view.badge.style.display = 'none';
      view.placeholder.style.display = 'flex';

      view.phSeq.textContent = item.termIndex
        ? `第 ${String(item.termIndex).padStart(2, '0')} 节气`
        : '待发布';
      view.phTitle.textContent = item.title;
      if (item.status === 'upcoming') {
        view.phStatus.textContent = item.daysUntil === 1 ? '明天到来' : `还有 ${item.daysUntil} 天`;
        view.phStatus.classList.add('is-upcoming');
      } else {
        view.phStatus.textContent = '暂未收录';
        view.phStatus.classList.remove('is-upcoming');
      }
      view.phDate.textContent = item.date;
      view.el.setAttribute('aria-disabled', 'true');
    }
  }

  function ensureDisplayLoaded(view: SlotView, item: GallerySlot, isCenter: boolean): void {
    if (!item.issue || view.boundIssueId !== item.issue.id) return;
    view.displayImg.setAttribute('fetchpriority', isCenter ? 'high' : 'low');
    const displayUrl = item.issue.display.url;
    if (view.displayImg.dataset.src === displayUrl) return;

    view.displayImg.classList.remove('is-ready');
    view.displayImg.dataset.src = displayUrl;
    view.displayImg.src = displayUrl;
    if (view.displayImg.complete && view.displayImg.naturalWidth > 0) {
      view.displayImg.classList.add('is-ready');
      view.el.classList.remove('is-loading');
    }
  }

  function scheduleNeighborDisplayPreload(): void {
    if (idlePreloadId) {
      window.clearTimeout(idlePreloadId);
      idlePreloadId = 0;
    }
    if (typeof window === 'undefined' || typeof window.setTimeout !== 'function') return;
    idlePreloadId = window.setTimeout(() => {
      idlePreloadId = 0;
      const baseIndex = Math.round(position);
      for (const view of slots) {
        if (view.logicalIndex === null) continue;
        const absD = Math.abs(view.logicalIndex - baseIndex);
        if (absD === 1) {
          const item = items[wrapIndex(view.logicalIndex, count)];
          if (item.issue) {
            ensureDisplayLoaded(view, item, false);
          }
        }
      }
    }, 120);
  }

  function renderFrame(): void {
    const stageW = stageEl.clientWidth;
    const stageH = stageEl.clientHeight;
    lastStageW = stageW;
    lastStageH = stageH;
    const spacing = computeSpacingForStage(stageW, stageH);
    const baseIndex = Math.round(position);

    const needed =
      poolSize === 1
        ? [0]
        : [
            baseIndex - 3,
            baseIndex - 2,
            baseIndex - 1,
            baseIndex,
            baseIndex + 1,
            baseIndex + 2,
            baseIndex + 3,
          ];
    const reconciled = reconcilePoolSlots(
      slots.map((s) => s.logicalIndex),
      needed,
    );

    let centerSlot: SlotView | null = null;

    for (let i = 0; i < slots.length; i++) {
      const view = slots[i];
      const logicalIndex = reconciled[i];
      const d = logicalIndex - position;
      const absD = Math.abs(d);
      bindSlotContent(view, logicalIndex, absD, stageW, stageH);

      const pose = computeCardPose(d, spacing);
      const isCenter = absD < 0.32;

      view.el.style.transform =
        `translate3d(${pose.translateX.toFixed(2)}px, 0, ${pose.translateZ.toFixed(1)}px) ` +
        `scale(${pose.scale.toFixed(4)}) rotateY(${pose.rotateY.toFixed(2)}deg)`;
      view.el.style.opacity = pose.opacity.toFixed(3);
      view.el.style.zIndex = String(pose.zIndex);
      view.el.classList.toggle('is-center', isCenter);
      view.el.setAttribute('tabindex', logicalIndex === baseIndex ? '0' : '-1');
      view.el.style.pointerEvents = pose.opacity < 0.08 ? 'none' : 'auto';

      const item = items[wrapIndex(logicalIndex, count)];
      // Upgrade ONLY the center card to high-res display once its thumb is ready;
      // neighbors upgrade lazily after center display finishes (no initial 1.5MB contention!).
      if (isCenter && item.issue && view.thumbImg.classList.contains('is-ready')) {
        ensureDisplayLoaded(view, item, true);
      }
      if (logicalIndex === baseIndex) {
        centerSlot = view;
      }
    }

    const activeIdx = wrapIndex(baseIndex, count);
    if (activeIdx !== lastReportedIdx) {
      lastReportedIdx = activeIdx;
      const item = items[activeIdx];
      opts.onActiveChange(item, activeIdx, centerSlot && item.issue ? getBestLoadedImg(centerSlot) : null);
    }
  }

  for (const view of slots) {
    view.thumbImg.addEventListener('load', () => {
      const expectedSrc = view.thumbImg.dataset.src;
      if (!expectedSrc || view.thumbImg.getAttribute('src') !== expectedSrc) return;
      view.thumbImg.classList.add('is-ready');
      view.el.classList.remove('is-loading');

      const baseIndex = Math.round(position);
      if (view.logicalIndex === baseIndex) {
        const activeIdx = wrapIndex(baseIndex, count);
        const item = items[activeIdx];
        if (item.issue && view.boundIssueId === item.issue.id) {
          ensureDisplayLoaded(view, item, true);
          opts.onActiveChange(item, activeIdx, getBestLoadedImg(view));
        }
      }
    });

    view.displayImg.addEventListener('load', () => {
      const expectedSrc = view.displayImg.dataset.src;
      if (!expectedSrc || view.displayImg.getAttribute('src') !== expectedSrc) return;
      view.displayImg.classList.add('is-ready');
      view.el.classList.remove('is-loading');

      const baseIndex = Math.round(position);
      if (view.logicalIndex === baseIndex) {
        const activeIdx = wrapIndex(baseIndex, count);
        const item = items[activeIdx];
        if (item.issue && view.boundIssueId === item.issue.id) {
          opts.onActiveChange(item, activeIdx, view.displayImg);
          scheduleNeighborDisplayPreload();
        }
      }
    });
  }

  function tick(ts: number): void {
    if (!lastTs) lastTs = ts;
    const dt = Math.min(0.05, Math.max(0.001, (ts - lastTs) / 1000));
    lastTs = ts;

    if (!dragging) {
      if (prefersReduced) {
        position = target;
        velocity = 0;
      } else {
        const stiffness = 220;
        const damping = 26;
        const disp = position - target;
        const accel = -stiffness * disp - damping * velocity;
        velocity += accel * dt;
        position += velocity * dt;

        if (Math.abs(disp) < 0.0008 && Math.abs(velocity) < 0.002) {
          position = target;
          velocity = 0;
          renderFrame();
          rafId = 0;
          lastTs = 0;
          return;
        }
      }
    }

    renderFrame();
    if (dragging || position !== target || velocity !== 0) {
      rafId = requestAnimationFrame(tick);
    } else {
      rafId = 0;
      lastTs = 0;
    }
  }

  function ensureRunning(): void {
    if (!rafId) {
      lastTs = 0;
      rafId = requestAnimationFrame(tick);
    }
  }

  function step(delta: number): void {
    if (count <= 1) return;
    target = Math.round(target) + delta;
    ensureRunning();
  }

  function jumpTo(targetIndex: number, animate = true): void {
    if (count <= 0) return;
    const base = Math.round(position);
    const curWrapped = wrapIndex(base, count);
    let delta = wrapIndex(targetIndex, count) - curWrapped;
    if (delta > count / 2) delta -= count;
    if (delta < -count / 2) delta += count;
    const nextLogical = base + delta;
    if (!animate || prefersReduced) {
      if (rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
      target = nextLogical;
      position = nextLogical;
      velocity = 0;
      renderFrame();
      return;
    }
    target = nextLogical;
    ensureRunning();
  }

  function onPointerDown(ev: PointerEvent): void {
    if (ev.button !== 0 && ev.pointerType === 'mouse') return;

    dragging = true;
    dragMoved = false;
    activePointerId = ev.pointerId;
    dragStartX = ev.clientX;
    dragStartPos = position;
    velocity = 0;
    history.length = 0;
    history.push({ x: ev.clientX, t: performance.now() });

    const hitCard = (ev.target as HTMLElement)?.closest('.gallery-card') as HTMLElement | null;
    downLogicalIndex = hitCard && hitCard.dataset.logicalIndex !== undefined
      ? Number(hitCard.dataset.logicalIndex)
      : null;

    stageEl.classList.add('is-dragging');
    try {
      stageEl.setPointerCapture(ev.pointerId);
    } catch {
      // ignore
    }
    ensureRunning();
  }

  function onPointerMove(ev: PointerEvent): void {
    if (!dragging || ev.pointerId !== activePointerId) return;
    const dx = ev.clientX - dragStartX;
    if (Math.abs(dx) > 7) dragMoved = true;

    const spacing = getSpacingPx();
    if (count === 1) {
      position = dragStartPos - (dx * 0.25) / spacing;
    } else {
      position = dragStartPos - dx / spacing;
    }

    const now = performance.now();
    history.push({ x: ev.clientX, t: now });
    while (history.length > 6) history.shift();
  }

  function onPointerUp(ev: PointerEvent): void {
    if (!dragging || ev.pointerId !== activePointerId) return;
    dragging = false;
    activePointerId = null;
    stageEl.classList.remove('is-dragging');
    try {
      stageEl.releasePointerCapture(ev.pointerId);
    } catch {
      // ignore
    }

    if (ev.type === 'pointercancel') {
      target = Math.round(position);
      ensureRunning();
      return;
    }

    if (!dragMoved) {
      const baseIndex = Math.round(position);
      if (downLogicalIndex !== null && downLogicalIndex !== baseIndex && count > 1) {
        // Side card tap smoothly glides that exact card DOM node into focus
        target = downLogicalIndex;
        ensureRunning();
      } else if (downLogicalIndex === baseIndex) {
        const activeIdx = wrapIndex(baseIndex, count);
        const item = items[activeIdx];
        // Upcoming or unpublished slots CANNOT be clicked to open zoom modal
        if (item.issue) {
          const centerSlot = slots.find((s) => s.logicalIndex === baseIndex) ?? slots[0];
          const sourceImg = getBestLoadedImg(centerSlot) ?? centerSlot.thumbImg;
          armGhostClickGuard();
          opts.onSelectCenter(item.issue, sourceImg);
        }
      }
      return;
    }

    if (count === 1) {
      target = 0;
      ensureRunning();
      return;
    }

    let vxPxPerSec = 0;
    if (history.length >= 2) {
      const first = history[0];
      const last = history[history.length - 1];
      const dtSec = Math.max(0.012, (last.t - first.t) / 1000);
      vxPxPerSec = (last.x - first.x) / dtSec;
    }

    const spacing = getSpacingPx();
    const projectedPx = projectMomentum(vxPxPerSec, 0.99);
    const projectedSlideDelta = -projectedPx / spacing;
    const clampedDelta = Math.max(-4, Math.min(4, projectedSlideDelta));
    target = Math.round(position + clampedDelta);
    velocity = Math.max(-14, Math.min(14, -vxPxPerSec / spacing));
    ensureRunning();
  }

  let wheelLockUntil = 0;
  function onWheel(ev: WheelEvent): void {
    if (count <= 1) return;
    const dominant =
      Math.abs(ev.deltaX) > Math.abs(ev.deltaY) ? ev.deltaX : ev.shiftKey ? ev.deltaY : 0;
    if (Math.abs(dominant) < 12) return;
    ev.preventDefault();
    const now = performance.now();
    if (now < wheelLockUntil) return;
    wheelLockUntil = now + 220;
    step(dominant > 0 ? 1 : -1);
  }

  function onKeyDown(ev: KeyboardEvent): void {
    if (ev.key === 'ArrowRight') {
      ev.preventDefault();
      step(1);
    } else if (ev.key === 'ArrowLeft') {
      ev.preventDefault();
      step(-1);
    } else if (ev.key === 'Enter' || ev.key === ' ') {
      const baseIndex = Math.round(position);
      const activeIdx = wrapIndex(baseIndex, count);
      const item = items[activeIdx];
      const centerSlot = slots.find((s) => s.logicalIndex === baseIndex);
      if (item.issue && centerSlot && document.activeElement === centerSlot.el) {
        ev.preventDefault();
        const sourceImg = getBestLoadedImg(centerSlot) ?? centerSlot.thumbImg;
        opts.onSelectCenter(item.issue, sourceImg);
      }
    }
  }

  const onResize = () => renderFrame();

  let resizeObserver: ResizeObserver | null = null;
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => {
      if (stageEl.clientWidth !== lastStageW || stageEl.clientHeight !== lastStageH) {
        renderFrame();
      }
    });
    resizeObserver.observe(stageEl);
  }

  stageEl.addEventListener('pointerdown', onPointerDown);
  stageEl.addEventListener('pointermove', onPointerMove);
  stageEl.addEventListener('pointerup', onPointerUp);
  stageEl.addEventListener('pointercancel', onPointerUp);
  stageEl.addEventListener('wheel', onWheel, { passive: false });
  stageEl.addEventListener('keydown', onKeyDown);
  window.addEventListener('resize', onResize);

  renderFrame();
  if (
    (stageEl.clientWidth === 0 || stageEl.clientHeight === 0) &&
    typeof requestAnimationFrame !== 'undefined'
  ) {
    layoutRafId = requestAnimationFrame(() => {
      layoutRafId = 0;
      if (stageEl.clientWidth !== lastStageW || stageEl.clientHeight !== lastStageH) {
        renderFrame();
      }
    });
  }

  return {
    step,
    jumpTo,
    destroy: () => {
      disarmGhostClick?.();
      if (rafId) cancelAnimationFrame(rafId);
      if (layoutRafId) cancelAnimationFrame(layoutRafId);
      if (idlePreloadId && typeof window !== 'undefined' && typeof window.clearTimeout === 'function') {
        window.clearTimeout(idlePreloadId);
      }
      resizeObserver?.disconnect();
      stageEl.removeEventListener('pointerdown', onPointerDown);
      stageEl.removeEventListener('pointermove', onPointerMove);
      stageEl.removeEventListener('pointerup', onPointerUp);
      stageEl.removeEventListener('pointercancel', onPointerUp);
      stageEl.removeEventListener('wheel', onWheel);
      stageEl.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('resize', onResize);
    },
  };
}
