/**
 * Real-time pointer-driven optical specular + Fresnel rim + opposite-side lens caustic
 * controller for Liquid Glass interactive elements.
 *
 * Updates lightweight CSS custom properties (--gx, --gy, --gox, --goy, --g-active, --g-angle)
 * via a single delegated pointer listener with zero layout thrash.
 */

const LIQUID_SELECTOR =
  '.btn-accent, .btn-glass, .btn-chip, .zoom-close, .caption-arrow, .scheme-control, .year-dropdown-btn, .inapp-dismiss';

let installed = false;
let activeTarget: HTMLElement | null = null;
let cachedRect: DOMRect | null = null;
let pendingRafId = 0;
let pendingX = 0;
let pendingY = 0;

function applyGlassPointer(el: HTMLElement, rect: DOMRect, clientX: number, clientY: number): void {
  if (rect.width <= 0 || rect.height <= 0) return;

  const x = Math.max(0, Math.min(rect.width, clientX - rect.left));
  const y = Math.max(0, Math.min(rect.height, clientY - rect.top));
  const px = (x / rect.width) * 100;
  const py = (y / rect.height) * 100;

  // Convex lens physics: light entering at (px, py) refracts caustic out the opposite side
  const ox = 100 - px;
  const oy = 100 - py;

  const dx = px - 50;
  const dy = py - 50;
  const angle = Math.round((Math.atan2(dy, dx) * 180) / Math.PI + 90);

  el.style.setProperty('--gx', `${px.toFixed(1)}%`);
  el.style.setProperty('--gy', `${py.toFixed(1)}%`);
  el.style.setProperty('--gox', `${ox.toFixed(1)}%`);
  el.style.setProperty('--goy', `${oy.toFixed(1)}%`);
  el.style.setProperty('--g-angle', `${angle}deg`);
  el.style.setProperty('--g-active', '1');
}

function cancelPendingFrame(): void {
  if (pendingRafId && typeof cancelAnimationFrame === 'function') {
    cancelAnimationFrame(pendingRafId);
  }
  pendingRafId = 0;
}

function clearGlassPointer(el: HTMLElement | null): void {
  if (!el) return;
  el.style.setProperty('--g-active', '0');
}

function resetActiveTarget(): void {
  cancelPendingFrame();
  clearGlassPointer(activeTarget);
  activeTarget = null;
  cachedRect = null;
}

function schedulePointerUpdate(): void {
  if (pendingRafId || !activeTarget) return;
  if (typeof requestAnimationFrame !== 'function') {
    if (!cachedRect) cachedRect = activeTarget.getBoundingClientRect();
    applyGlassPointer(activeTarget, cachedRect, pendingX, pendingY);
    return;
  }
  pendingRafId = requestAnimationFrame(() => {
    pendingRafId = 0;
    if (!activeTarget) return;
    if (!cachedRect) {
      cachedRect = activeTarget.getBoundingClientRect();
    }
    applyGlassPointer(activeTarget, cachedRect, pendingX, pendingY);
  });
}

export function resetLiquidGlassTrackingForTests(): void {
  resetActiveTarget();
  installed = false;
}

export function installLiquidGlassPointerTracking(): void {
  if (installed || typeof window === 'undefined') return;
  installed = true;

  const invalidateRect = () => {
    cachedRect = null;
  };

  window.addEventListener(
    'pointermove',
    (ev: PointerEvent) => {
      const target = (ev.target as Element | null)?.closest(LIQUID_SELECTOR) as HTMLElement | null;
      if (target !== activeTarget) {
        cancelPendingFrame();
        clearGlassPointer(activeTarget);
        activeTarget = target;
        cachedRect = target ? target.getBoundingClientRect() : null;
      }
      if (target) {
        pendingX = ev.clientX;
        pendingY = ev.clientY;
        schedulePointerUpdate();
      }
    },
    { passive: true },
  );

  window.addEventListener(
    'pointerdown',
    (ev: PointerEvent) => {
      const target = (ev.target as Element | null)?.closest(LIQUID_SELECTOR) as HTMLElement | null;
      if (target) {
        cancelPendingFrame();
        if (activeTarget && activeTarget !== target) {
          clearGlassPointer(activeTarget);
        }
        if (activeTarget !== target || !cachedRect) {
          activeTarget = target;
          cachedRect = target.getBoundingClientRect();
        }
        applyGlassPointer(target, cachedRect, ev.clientX, ev.clientY);
      }
    },
    { passive: true },
  );

  window.addEventListener(
    'pointerup',
    (ev: PointerEvent) => {
      if (ev.pointerType === 'touch' && activeTarget) {
        const el = activeTarget;
        window.setTimeout(() => {
          if (activeTarget === el) {
            resetActiveTarget();
          }
        }, 160);
      }
    },
    { passive: true },
  );

  window.addEventListener('pointercancel', resetActiveTarget, { passive: true });
  window.addEventListener('resize', invalidateRect, { passive: true });
  window.addEventListener('scroll', invalidateRect, { passive: true, capture: true });
  document.addEventListener('mouseleave', resetActiveTarget, { passive: true });
}
