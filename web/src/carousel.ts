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

export function wrapIndex(index: number, length: number): number {
  if (length <= 0) return 0;
  return ((index % length) + length) % length;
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
  onActiveChange: (slot: GallerySlot, activeIdx: number, imgEl: HTMLImageElement | null) => void;
  onSelectCenter: (issue: IssueItem, imgEl: HTMLImageElement) => void;
}

export interface CarouselHandle {
  destroy: () => void;
  step: (delta: number) => void;
}

interface SlotView {
  offset: number;
  el: HTMLElement;
  img: HTMLImageElement;
  sheen: HTMLElement;
  badge: HTMLElement;
  placeholder: HTMLElement;
  phSeq: HTMLElement;
  phTitle: HTMLElement;
  phStatus: HTMLElement;
  phDate: HTMLElement;
  boundSlotKey: string;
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

  const slotOffsets = count === 1 ? [0] : [-3, -2, -1, 0, 1, 2, 3];
  const slots: SlotView[] = slotOffsets.map((offset) => {
    const card = document.createElement('article');
    card.className = 'gallery-card';
    card.setAttribute('tabindex', offset === 0 ? '0' : '-1');

    const img = document.createElement('img');
    img.className = 'gallery-card-img';
    img.draggable = false;
    img.decoding = 'async';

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

    card.append(img, sheen, badge, placeholder);
    track.append(card);
    return {
      offset,
      el: card,
      img,
      sheen,
      badge,
      placeholder,
      phSeq,
      phTitle,
      phStatus,
      phDate,
      boundSlotKey: '',
    };
  });

  let position = opts.initialIndex;
  let target = opts.initialIndex;
  let velocity = 0;
  let rafId = 0;
  let lastTs = 0;
  let lastReportedIdx = -1;

  let dragging = false;
  let dragMoved = false;
  let activePointerId: number | null = null;
  let dragStartX = 0;
  let dragStartPos = 0;
  let downSlotOffset: number | null = null;
  const history: Array<{ x: number; t: number }> = [];

  function getSpacingPx(): number {
    const w = stageEl.clientWidth || 1000;
    if (w < 460) return Math.max(210, Math.round(w * 0.68));
    if (w < 640) return Math.round(w * 0.56);
    if (w < 920) return Math.round(w * 0.39);
    return Math.min(340, Math.round(w * 0.29));
  }

  function applyCardAspectFrame(view: SlotView, item: GallerySlot): void {
    const stageH = stageEl.clientHeight || 400;
    const stageW = stageEl.clientWidth || 1000;
    const maxH = Math.max(220, Math.round(stageH * 0.86));
    const maxW = stageW < 600
      ? Math.round(Math.min(stageW * 0.72, 300))
      : Math.round(Math.min(stageW * 0.34, 380));

    // Published artwork uses true aspect ratio; reserved empty solar-term slots use 3:4 portrait mat
    const aspect = item.issue
      ? item.issue.display.w / Math.max(1, item.issue.display.h)
      : 0.75;

    let cardH = maxH;
    let cardW = cardH * aspect;
    if (cardW > maxW) {
      cardW = maxW;
      cardH = cardW / aspect;
    }
    const rw = Math.round(cardW);
    const rh = Math.round(cardH);
    view.el.style.width = `${rw}px`;
    view.el.style.height = `${rh}px`;
    view.el.style.marginLeft = `${Math.round(-rw / 2)}px`;
    view.el.style.marginTop = `${Math.round(-rh / 2)}px`;
  }

  function bindSlotContent(view: SlotView, logicalIndex: number): void {
    const idx = wrapIndex(logicalIndex, count);
    const item = items[idx];
    applyCardAspectFrame(view, item);

    const bindKey = `${idx}:${item.status}:${item.issue?.id ?? ''}`;
    view.el.dataset.logicalIndex = String(logicalIndex);

    if (view.boundSlotKey === bindKey) return;
    view.boundSlotKey = bindKey;

    if (item.issue) {
      view.el.classList.remove('is-locked');
      view.img.style.display = 'block';
      view.sheen.style.display = 'block';
      view.badge.style.display = '';
      view.placeholder.style.display = 'none';

      const isCenter = logicalIndex === Math.round(position);
      const desiredSrc = isCenter ? item.issue.display.url : item.issue.thumb.url;
      if (view.img.dataset.src !== desiredSrc) {
        view.img.dataset.src = desiredSrc;
        view.img.src = desiredSrc;
      }
      view.img.alt = `${item.title} 节气图`;
      view.el.setAttribute('aria-disabled', 'false');
    } else {
      view.el.classList.add('is-locked');
      view.img.style.display = 'none';
      view.img.removeAttribute('src');
      delete view.img.dataset.src;
      view.sheen.style.display = 'none';
      view.badge.style.display = 'none';
      view.placeholder.style.display = 'flex';

      view.phSeq.textContent = item.termIndex ? `第 ${String(item.termIndex).padStart(2, '0')} 节气` : '待发布';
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

  function renderFrame(): void {
    const spacing = getSpacingPx();
    const baseIndex = Math.round(position);

    for (const view of slots) {
      const logicalIndex = baseIndex + view.offset;
      bindSlotContent(view, logicalIndex);

      const d = logicalIndex - position;
      const pose = computeCardPose(d, spacing);
      const isCenter = Math.abs(d) < 0.32;

      view.el.style.transform =
        `translate3d(${pose.translateX.toFixed(2)}px, 0, ${pose.translateZ.toFixed(1)}px) ` +
        `scale(${pose.scale.toFixed(4)}) rotateY(${pose.rotateY.toFixed(2)}deg)`;
      view.el.style.opacity = pose.opacity.toFixed(3);
      view.el.style.zIndex = String(pose.zIndex);
      view.el.classList.toggle('is-center', isCenter);
      view.el.style.pointerEvents = pose.opacity < 0.08 ? 'none' : 'auto';

      const item = items[wrapIndex(logicalIndex, count)];
      if (isCenter && item.issue) {
        if (view.img.dataset.src !== item.issue.display.url) {
          view.img.dataset.src = item.issue.display.url;
          view.img.src = item.issue.display.url;
        }
      }
    }

    const activeIdx = wrapIndex(baseIndex, count);
    if (activeIdx !== lastReportedIdx) {
      lastReportedIdx = activeIdx;
      const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
      const item = items[activeIdx];
      opts.onActiveChange(item, activeIdx, item.issue ? centerSlot.img : null);
    }
  }

  for (const view of slots) {
    view.img.addEventListener('load', () => {
      const baseIndex = Math.round(position);
      const logicalIndex = Number(view.el.dataset.logicalIndex);
      if (logicalIndex === baseIndex) {
        const activeIdx = wrapIndex(baseIndex, count);
        const item = items[activeIdx];
        if (item.issue) {
          opts.onActiveChange(item, activeIdx, view.img);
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
    downSlotOffset = hitCard ? Number(hitCard.dataset.logicalIndex) - Math.round(position) : null;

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

    if (!dragMoved) {
      if (downSlotOffset !== null && downSlotOffset !== 0 && count > 1) {
        // Side card tap smoothly brings that slot into focus so users can browse the 24-term wheel
        target = Math.round(position) + downSlotOffset;
        ensureRunning();
      } else if (downSlotOffset === 0) {
        const activeIdx = wrapIndex(Math.round(position), count);
        const item = items[activeIdx];
        // Upcoming or unpublished slots CANNOT be clicked to open zoom modal
        if (item.issue) {
          const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
          opts.onSelectCenter(item.issue, centerSlot.img);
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
    const dominant = Math.abs(ev.deltaX) > Math.abs(ev.deltaY) ? ev.deltaX : ev.shiftKey ? ev.deltaY : 0;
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
      const activeIdx = wrapIndex(Math.round(position), count);
      const item = items[activeIdx];
      const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
      if (item.issue && centerSlot && document.activeElement === centerSlot.el) {
        ev.preventDefault();
        opts.onSelectCenter(item.issue, centerSlot.img);
      }
    }
  }

  const onResize = () => renderFrame();

  stageEl.addEventListener('pointerdown', onPointerDown);
  stageEl.addEventListener('pointermove', onPointerMove);
  stageEl.addEventListener('pointerup', onPointerUp);
  stageEl.addEventListener('pointercancel', onPointerUp);
  stageEl.addEventListener('wheel', onWheel, { passive: false });
  stageEl.addEventListener('keydown', onKeyDown);
  window.addEventListener('resize', onResize);

  renderFrame();

  return {
    step,
    destroy: () => {
      if (rafId) cancelAnimationFrame(rafId);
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
