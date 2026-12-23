import { IssueItem } from './api';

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
  onActiveChange: (issue: IssueItem, activeIdx: number, imgEl: HTMLImageElement | null) => void;
  onSelectCenter: (issue: IssueItem, imgEl: HTMLImageElement) => void;
}

export interface CarouselHandle {
  destroy: () => void;
  step: (delta: number) => void;
  getActiveImage: () => HTMLImageElement | null;
}

interface SlotView {
  offset: number;
  el: HTMLElement;
  img: HTMLImageElement;
  badge: HTMLElement;
  boundIssueIndex: number;
}

export function mountCircularGallery(
  stageEl: HTMLElement,
  issues: IssueItem[],
  opts: CarouselOptions,
): CarouselHandle {
  const count = issues.length;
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

    card.append(img, sheen, badge);
    track.append(card);
    return { offset, el: card, img, badge, boundIssueIndex: -1 };
  });

  // Physics state (in continuous slide units)
  let position = opts.initialIndex;
  let target = opts.initialIndex;
  let velocity = 0; // slide units per second
  let rafId = 0;
  let lastTs = 0;
  let lastReportedIdx = -1;

  // Pointer drag tracking
  let dragging = false;
  let dragMoved = false;
  let activePointerId: number | null = null;
  let dragStartX = 0;
  let dragStartPos = 0;
  let downSlotOffset: number | null = null;
  const history: Array<{ x: number; t: number }> = [];

  function getSpacingPx(): number {
    const w = stageEl.clientWidth || 1000;
    if (w < 540) return Math.max(200, Math.round(w * 0.62));
    if (w < 900) return Math.round(w * 0.40);
    return Math.min(340, Math.round(w * 0.29));
  }

  function applyCardAspectFrame(slot: SlotView, issue: IssueItem): void {
    const stageH = stageEl.clientHeight || 400;
    const stageW = stageEl.clientWidth || 1000;
    const maxH = Math.max(220, Math.round(stageH * 0.86));
    const maxW = stageW < 540
      ? Math.round(Math.min(stageW * 0.72, 290))
      : Math.round(Math.min(stageW * 0.34, 380));
    const aspect = issue.display.w / Math.max(1, issue.display.h);

    let cardH = maxH;
    let cardW = cardH * aspect;
    if (cardW > maxW) {
      cardW = maxW;
      cardH = cardW / aspect;
    }
    const rw = Math.round(cardW);
    const rh = Math.round(cardH);
    slot.el.style.width = `${rw}px`;
    slot.el.style.height = `${rh}px`;
    slot.el.style.marginLeft = `${Math.round(-rw / 2)}px`;
    slot.el.style.marginTop = `${Math.round(-rh / 2)}px`;
  }

  function bindSlotContent(slot: SlotView, logicalIndex: number): void {
    const issueIdx = wrapIndex(logicalIndex, count);
    const issue = issues[issueIdx];
    applyCardAspectFrame(slot, issue);
    if (slot.boundIssueIndex === issueIdx) return;
    slot.boundIssueIndex = issueIdx;
    const isCenter = logicalIndex === Math.round(position);
    // Load high-clarity display image for center/adjacent, crisp thumb for far edges
    const desiredSrc = isCenter ? issue.display.url : issue.thumb.url;
    if (slot.img.dataset.src !== desiredSrc) {
      slot.img.dataset.src = desiredSrc;
      slot.img.src = desiredSrc;
    }
    slot.img.alt = `${issue.title} 节气图`;
    slot.el.dataset.logicalIndex = String(logicalIndex);
  }

  function renderFrame(): void {
    const spacing = getSpacingPx();
    const baseIndex = Math.round(position);

    for (const slot of slots) {
      const logicalIndex = baseIndex + slot.offset;
      bindSlotContent(slot, logicalIndex);

      const d = logicalIndex - position;
      const pose = computeCardPose(d, spacing);
      const isCenter = Math.abs(d) < 0.32;

      slot.el.style.transform =
        `translate3d(${pose.translateX.toFixed(2)}px, 0, ${pose.translateZ.toFixed(1)}px) ` +
        `scale(${pose.scale.toFixed(4)}) rotateY(${pose.rotateY.toFixed(2)}deg)`;
      slot.el.style.opacity = pose.opacity.toFixed(3);
      slot.el.style.zIndex = String(pose.zIndex);
      slot.el.classList.toggle('is-center', isCenter);
      slot.el.style.pointerEvents = pose.opacity < 0.08 ? 'none' : 'auto';

      // Upgrade centered card to crisp display resolution once settled near center
      if (isCenter) {
        const issue = issues[wrapIndex(logicalIndex, count)];
        if (slot.img.dataset.src !== issue.display.url) {
          slot.img.dataset.src = issue.display.url;
          slot.img.src = issue.display.url;
        }
      }
    }

    const activeIdx = wrapIndex(baseIndex, count);
    if (activeIdx !== lastReportedIdx) {
      lastReportedIdx = activeIdx;
      const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
      opts.onActiveChange(issues[activeIdx], activeIdx, centerSlot?.img ?? null);
    }
  }

  // Trigger palette extraction once center image finishes loading
  for (const slot of slots) {
    slot.img.addEventListener('load', () => {
      const baseIndex = Math.round(position);
      const logicalIndex = Number(slot.el.dataset.logicalIndex);
      if (logicalIndex === baseIndex) {
        const activeIdx = wrapIndex(baseIndex, count);
        opts.onActiveChange(issues[activeIdx], activeIdx, slot.img);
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
        // Spring physics (response ~0.38s, damping ratio ~0.88)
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
    // Ignore clicks on nav arrow buttons inside stage
    if ((ev.target as HTMLElement)?.closest('.carousel-arrow')) return;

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
      // ignore if capture unsupported
    }
    ensureRunning();
  }

  function onPointerMove(ev: PointerEvent): void {
    if (!dragging || ev.pointerId !== activePointerId) return;
    const dx = ev.clientX - dragStartX;
    if (Math.abs(dx) > 7) dragMoved = true;

    const spacing = getSpacingPx();
    if (count === 1) {
      // Soft Apple rubber-banding when only 1 artwork exists
      const rubber = (dx * 0.25) / spacing;
      position = dragStartPos - rubber;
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
      // Tap / Click interaction!
      if (downSlotOffset !== null && downSlotOffset !== 0 && count > 1) {
        target = Math.round(position) + downSlotOffset;
        ensureRunning();
      } else if (downSlotOffset === 0) {
        const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
        const activeIdx = wrapIndex(Math.round(position), count);
        if (centerSlot) {
          opts.onSelectCenter(issues[activeIdx], centerSlot.img);
        }
      }
      return;
    }

    if (count === 1) {
      target = 0;
      ensureRunning();
      return;
    }

    // Compute release velocity from recent pointer samples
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
    // Clamp a single fling to at most 3 slides so it stays controlled and legible
    const clampedDelta = Math.max(-3, Math.min(3, projectedSlideDelta));
    target = Math.round(position + clampedDelta);
    velocity = Math.max(-14, Math.min(14, -vxPxPerSec / spacing));
    ensureRunning();
  }

  // Horizontal mouse wheel / trackpad swipe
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
      const centerSlot = slots.find((s) => s.offset === 0) ?? slots[0];
      if (centerSlot && document.activeElement === centerSlot.el) {
        ev.preventDefault();
        opts.onSelectCenter(issues[activeIdx], centerSlot.img);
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

  // Initial render
  renderFrame();

  return {
    step,
    getActiveImage: () => (slots.find((s) => s.offset === 0) ?? slots[0])?.img ?? null,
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
