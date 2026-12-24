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

function setGlassPointer(el: HTMLElement, clientX: number, clientY: number): void {
  const rect = el.getBoundingClientRect();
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

function clearGlassPointer(el: HTMLElement | null): void {
  if (!el) return;
  el.style.setProperty('--g-active', '0');
}

export function installLiquidGlassPointerTracking(): void {
  if (installed || typeof window === 'undefined') return;
  installed = true;

  window.addEventListener(
    'pointermove',
    (ev: PointerEvent) => {
      const target = (ev.target as Element | null)?.closest(LIQUID_SELECTOR) as HTMLElement | null;
      if (target !== activeTarget) {
        clearGlassPointer(activeTarget);
        activeTarget = target;
      }
      if (target) {
        setGlassPointer(target, ev.clientX, ev.clientY);
      }
    },
    { passive: true },
  );

  window.addEventListener(
    'pointerdown',
    (ev: PointerEvent) => {
      const target = (ev.target as Element | null)?.closest(LIQUID_SELECTOR) as HTMLElement | null;
      if (target) {
        if (activeTarget && activeTarget !== target) {
          clearGlassPointer(activeTarget);
        }
        activeTarget = target;
        setGlassPointer(target, ev.clientX, ev.clientY);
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
            clearGlassPointer(el);
            activeTarget = null;
          }
        }, 160);
      }
    },
    { passive: true },
  );

  window.addEventListener(
    'pointercancel',
    () => {
      clearGlassPointer(activeTarget);
      activeTarget = null;
    },
    { passive: true },
  );

  document.addEventListener(
    'mouseleave',
    () => {
      clearGlassPointer(activeTarget);
      activeTarget = null;
    },
    { passive: true },
  );
}
