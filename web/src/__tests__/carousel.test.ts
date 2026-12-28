import { afterEach, describe, expect, it } from 'vitest';
import {
  computeCardMetrics,
  computeCardPose,
  computeCarouselSpacing,
  mountCircularGallery,
  projectMomentum,
  reconcilePoolSlots,
  resolveReferenceAspect,
  wrapIndex,
} from '../carousel';
import type { GallerySlot } from '../solarTerms';

interface FakeElement {
  tagName: string;
  className: string;
  style: Record<string, string>;
  dataset: Record<string, string>;
  attributes: Record<string, string>;
  children: FakeElement[];
  textContent: string;
  alt: string;
  src: string;
  draggable: boolean;
  decoding: string;
  complete: boolean;
  naturalWidth: number;
  clientWidth: number;
  clientHeight: number;
  classList: {
    add: (...names: string[]) => void;
    remove: (...names: string[]) => void;
    toggle: (name: string, force?: boolean) => boolean;
    contains: (name: string) => boolean;
  };
  append: (...nodes: FakeElement[]) => void;
  setAttribute: (k: string, v: string) => void;
  getAttribute: (k: string) => string | null;
  removeAttribute: (k: string) => void;
  addEventListener: () => void;
  removeEventListener: () => void;
}

function makeFakeElement(tagName: string): FakeElement {
  const classes = new Set<string>();
  const attrs: Record<string, string> = {};
  const node: FakeElement = {
    tagName: tagName.toUpperCase(),
    className: '',
    style: {},
    dataset: {},
    attributes: attrs,
    children: [],
    textContent: '',
    alt: '',
    src: '',
    draggable: false,
    decoding: '',
    complete: false,
    naturalWidth: 0,
    clientWidth: 0,
    clientHeight: 0,
    classList: {
      add: (...names) => names.forEach((n) => classes.add(n)),
      remove: (...names) => names.forEach((n) => classes.delete(n)),
      toggle: (name, force) => {
        const next = force === undefined ? !classes.has(name) : force;
        if (next) classes.add(name);
        else classes.delete(name);
        return next;
      },
      contains: (name) => classes.has(name),
    },
    append: (...nodes) => {
      node.children.push(...nodes);
    },
    setAttribute: (k, v) => {
      attrs[k] = v;
    },
    getAttribute: (k) => (k in attrs ? attrs[k] : null),
    removeAttribute: (k) => {
      delete attrs[k];
      if (k === 'src') node.src = '';
    },
    addEventListener: () => {},
    removeEventListener: () => {},
  };
  return node;
}

describe('circular coverflow carousel math', () => {
  const originalWindow = globalThis.window;
  const originalDocument = globalThis.document;
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalRaf = globalThis.requestAnimationFrame;
  const originalCancelRaf = globalThis.cancelAnimationFrame;

  afterEach(() => {
    Object.defineProperty(globalThis, 'window', { value: originalWindow, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'document', { value: originalDocument, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'ResizeObserver', { value: originalResizeObserver, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'requestAnimationFrame', { value: originalRaf, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'cancelAnimationFrame', { value: originalCancelRaf, configurable: true, writable: true });
  });

  it('wraps negative and overflow indices seamlessly for circular looping', () => {
    expect(wrapIndex(0, 24)).toBe(0);
    expect(wrapIndex(-1, 24)).toBe(23);
    expect(wrapIndex(24, 24)).toBe(0);
    expect(wrapIndex(-5, 4)).toBe(3);
    expect(wrapIndex(9, 4)).toBe(1);
  });

  it('projects fling momentum in the same sign as velocity', () => {
    expect(projectMomentum(1000)).toBeGreaterThan(50);
    expect(projectMomentum(-1000)).toBeLessThan(-50);
    expect(projectMomentum(0)).toBe(0);
  });

  it('centers active card at full scale and tapers neighbors smoothly', () => {
    const center = computeCardPose(0, 320);
    const right1 = computeCardPose(1, 320);
    const far = computeCardPose(3.2, 320);

    expect(center.scale).toBeCloseTo(1, 4);
    expect(center.opacity).toBeCloseTo(1, 4);
    expect(center.translateX).toBeCloseTo(0, 4);

    expect(right1.scale).toBeLessThan(1);
    expect(right1.scale).toBeGreaterThan(0.75);
    expect(right1.translateX).toBeGreaterThan(200);
    expect(right1.opacity).toBeGreaterThan(0.5);

    expect(far.opacity).toBe(0);
  });

  it('preserves DOM slot identity for visible cards across adjacent swipes to prevent image ghosting', () => {
    // Initial visible window around index 23: [20, 21, 22, 23, 24, 25, 26]
    const initial = [20, 21, 22, 23, 24, 25, 26];
    // Swipe left to index 22: needed window is [19, 20, 21, 22, 23, 24, 25]
    const next = reconcilePoolSlots(initial, [19, 20, 21, 22, 23, 24, 25]);

    // Every still-visible logicalIndex MUST stay in its exact same DOM pool index (zero src overwrite!)
    for (const kept of [20, 21, 22, 23, 24, 25]) {
      expect(next.indexOf(kept)).toBe(initial.indexOf(kept));
    }
    // Only the single off-screen slot (26 at pool index 6) is recycled for the entering edge (19)
    expect(next[6]).toBe(19);
    expect(new Set(next).size).toBe(7);

    // Jumping far reassigns all 7 slots cleanly with zero duplicates
    const jumped = reconcilePoolSlots(next, [100, 101, 102, 103, 104, 105, 106]);
    expect(new Set(jumped)).toEqual(new Set([100, 101, 102, 103, 104, 105, 106]));
  });

  it('re-measures card height automatically when stage layout settles from 0x0 to 846x326 without clicks', () => {
    const observers: Array<{
      cb: ResizeObserverCallback;
      observed: unknown[];
      disconnected: boolean;
    }> = [];

    class MockResizeObserver {
      private record: { cb: ResizeObserverCallback; observed: unknown[]; disconnected: boolean };
      constructor(cb: ResizeObserverCallback) {
        this.record = { cb, observed: [], disconnected: false };
        observers.push(this.record);
      }
      observe(target: unknown): void {
        this.record.observed.push(target);
      }
      unobserve(): void {}
      disconnect(): void {
        this.record.disconnected = true;
      }
    }

    const pendingRafs: Array<() => void> = [];
    Object.defineProperty(globalThis, 'window', {
      value: {
        matchMedia: () => ({ matches: false }),
        addEventListener: () => {},
        removeEventListener: () => {},
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'document', {
      value: {
        createElement: (tag: string) => makeFakeElement(tag),
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'ResizeObserver', {
      value: MockResizeObserver,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'requestAnimationFrame', {
      value: (cb: () => void) => {
        pendingRafs.push(cb);
        return pendingRafs.length;
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'cancelAnimationFrame', {
      value: () => {},
      configurable: true,
      writable: true,
    });

    const stage = makeFakeElement('div');
    // Simulates pre-layout 0x0 size at mount time (before CSS layout resolves)
    stage.clientWidth = 0;
    stage.clientHeight = 0;

    const slots: GallerySlot[] = [
      {
        key: 'dongzhi',
        title: '冬至',
        date: '2026-12-22',
        status: 'published',
        daysUntil: 0,
        termIndex: 24,
        issue: {
          id: '2026-12-22-dongzhi',
          date: '2026-12-22',
          title: '冬至',
          tags: { term_key: 'dongzhi' },
          rev: 1,
          published_at: '2026-12-22T00:00:00Z',
          source_credit: '官方',
          source_url: null,
          subject_box: { x: 0.2, y: 0.2, w: 0.6, h: 0.6 },
          thumb: { url: '/t.webp', w: 303, h: 640, mime: 'image/webp', size_bytes: 1, sha256: 'a' },
          display: { url: '/d.jpg', w: 1213, h: 2560, mime: 'image/jpeg', size_bytes: 1, sha256: 'b' },
          orig: { url: '/o.jpg', w: 1800, h: 3800, mime: 'image/jpeg', size_bytes: 1, sha256: 'c' },
        },
      },
    ];

    const handle = mountCircularGallery(stage as unknown as HTMLElement, slots, {
      initialIndex: 0,
      onActiveChange: () => {},
      onSelectCenter: () => {},
    });

    const card = stage.children[0].children[0];
    // Before layout resolves, fallback stageH=400 gives maxH=376px
    expect(card.style.height).toBe('376px');

    // Stage enters layout at 846x326 (e.g. 846x680 viewport where 48dvh = 326px)
    stage.clientWidth = 846;
    stage.clientHeight = 326;
    observers.forEach((o) => o.cb([], {} as ResizeObserver));
    while (pendingRafs.length > 0) {
      pendingRafs.shift()?.();
    }

    // Must shrink automatically to round(326 * 0.94) = 306px so rounded corners stay intact while maximizing legibility
    expect(card.style.height).toBe('306px');
    expect(observers.length).toBe(1);
    expect(observers[0].observed).toContain(stage);

    handle.destroy();
    expect(observers[0].disconnected).toBe(true);
  });

  it('sizes 9:19 vertical wallpapers generously on desktop and mobile without overflowing stage height', () => {
    const posterAspect = 1213 / 2560; // real 2026 Luo Xiaohei 1800x3800 poster ratio (~0.4738)

    // Desktop 1440x900 (stage ~576px tall)
    const desktop = computeCardMetrics(1440, 576, posterAspect);
    expect(desktop.height).toBeGreaterThanOrEqual(530);
    expect(desktop.height).toBeLessThan(576);
    expect(desktop.width).toBeGreaterThanOrEqual(250);

    // Mobile 390x844 (stage ~532px tall)
    const mobile = computeCardMetrics(390, 532, posterAspect);
    expect(mobile.height).toBeGreaterThanOrEqual(495);
    expect(mobile.height).toBeLessThan(532);
    expect(mobile.width).toBeGreaterThanOrEqual(235);

    // Compact laptop / 846x680 (stage ~435px tall)
    const laptop = computeCardMetrics(846, 435, posterAspect);
    expect(laptop.height).toBeGreaterThanOrEqual(400);
    expect(laptop.height).toBeLessThan(435);
    expect(laptop.width).toBeGreaterThanOrEqual(190);
  });

  it('matches locked placeholder aspect ratio to published artworks and keeps tight spacing for tall posters', () => {
    const posterIssue = {
      id: '2026-12-22-dongzhi',
      date: '2026-12-22',
      title: '冬至',
      tags: { term_key: 'dongzhi' },
      rev: 1,
      published_at: '2026-12-22T00:00:00Z',
      source_credit: '官方',
      source_url: null,
      subject_box: { x: 0.2, y: 0.2, w: 0.6, h: 0.6 },
      thumb: { url: '/t.webp', w: 303, h: 640, mime: 'image/webp', size_bytes: 1, sha256: 'a' },
      display: { url: '/d.jpg', w: 1213, h: 2560, mime: 'image/jpeg', size_bytes: 1, sha256: 'b' },
      orig: { url: '/o.jpg', w: 1800, h: 3800, mime: 'image/jpeg', size_bytes: 1, sha256: 'c' },
    };

    const slots: GallerySlot[] = [
      { key: 'dongzhi', title: '冬至', date: '2026-12-22', status: 'published', daysUntil: 0, termIndex: 24, issue: posterIssue },
      { key: 'xiaohan', title: '小寒', date: '2027-01-05', status: 'upcoming', daysUntil: 12, termIndex: 1, issue: null },
    ];

    const refAspect = resolveReferenceAspect(slots);
    expect(refAspect).toBeCloseTo(1213 / 2560, 3);

    // Empty catalog falls back to 3:4
    expect(resolveReferenceAspect([slots[1]])).toBeCloseTo(0.75, 3);

    // Spacing for 256px-wide poster on 1440px desktop stays cozy (~260px) instead of 340px desert gap
    const desktopSpacing = computeCarouselSpacing(1440, 256);
    expect(desktopSpacing).toBeLessThanOrEqual(280);
    expect(desktopSpacing).toBeGreaterThanOrEqual(235);

    // Spacing on 390px mobile gives generous side-card peeks (~213px)
    const mobileSpacing = computeCarouselSpacing(390, 237);
    expect(mobileSpacing).toBeLessThanOrEqual(230);
    expect(mobileSpacing).toBeGreaterThanOrEqual(195);
  });

  it('prioritizes center hero image loading and defers far invisible slots and neighbor display upgrades', () => {
    Object.defineProperty(globalThis, 'window', {
      value: {
        matchMedia: () => ({ matches: false }),
        addEventListener: () => {},
        removeEventListener: () => {},
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'document', {
      value: {
        createElement: (tag: string) => makeFakeElement(tag),
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'ResizeObserver', {
      value: undefined,
      configurable: true,
      writable: true,
    });

    const stage = makeFakeElement('div');
    stage.clientWidth = 1440;
    stage.clientHeight = 580;

    const slots: GallerySlot[] = Array.from({ length: 10 }, (_, idx) => ({
      key: `term-${idx}`,
      title: `节气${idx}`,
      date: `2026-01-${String(idx + 1).padStart(2, '0')}`,
      status: 'published',
      daysUntil: 0,
      termIndex: idx + 1,
      issue: {
        id: `2026-01-${String(idx + 1).padStart(2, '0')}-t${idx}`,
        date: `2026-01-${String(idx + 1).padStart(2, '0')}`,
        title: `节气${idx}`,
        tags: { term_key: `term-${idx}` },
        rev: 1,
        published_at: '2026-01-01T00:00:00Z',
        source_credit: '官方',
        source_url: null,
        subject_box: { x: 0.2, y: 0.2, w: 0.6, h: 0.6 },
        thumb: { url: `/assets/issues/t${idx}/thumb.12345678.webp`, w: 303, h: 640, mime: 'image/webp', size_bytes: 100, sha256: 'a'.repeat(64) },
        display: { url: `/assets/issues/t${idx}/display.12345678.jpg`, w: 1213, h: 2560, mime: 'image/jpeg', size_bytes: 500, sha256: 'b'.repeat(64) },
        orig: { url: `/assets/issues/t${idx}/orig.12345678.jpg`, w: 1800, h: 3800, mime: 'image/jpeg', size_bytes: 900, sha256: 'c'.repeat(64) },
      },
    }));

    const handle = mountCircularGallery(stage as unknown as HTMLElement, slots, {
      initialIndex: 5,
      onActiveChange: () => {},
      onSelectCenter: () => {},
    });

    const cards = stage.children[0].children;
    const centerCard = cards.find((c) => Number(c.dataset.logicalIndex) === 5)!;
    const neighborCard = cards.find((c) => Number(c.dataset.logicalIndex) === 6)!;
    const farEdgeCard = cards.find((c) => Number(c.dataset.logicalIndex) === 8)!;

    // Center thumb loads immediately with fetchPriority="high"
    expect(centerCard.children[0].src).toContain('/t5/thumb.');
    expect(centerCard.children[0].getAttribute('fetchpriority')).toBe('high');

    // Neighbor thumb loads with low priority, and its heavy display.jpg MUST NOT compete with initial center load
    expect(neighborCard.children[0].src).toContain('/t6/thumb.');
    expect(neighborCard.children[0].getAttribute('fetchpriority')).toBe('low');
    expect(neighborCard.children[1].src).toBe('');

    // Far invisible edge slot (|d| === 3, opacity 0) MUST NOT load any image until scrolled closer
    expect(farEdgeCard.children[0].src).toBe('');
    expect(farEdgeCard.children[1].src).toBe('');

    handle.destroy();
  });

  it('reads stage dimensions once per frame, skips redundant card sizing when unchanged, and respects cadence=none alt copy', () => {
    const pendingRafs: Array<(ts: number) => void> = [];
    Object.defineProperty(globalThis, 'window', {
      value: {
        matchMedia: () => ({ matches: false }),
        addEventListener: () => {},
        removeEventListener: () => {},
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'document', {
      value: {
        createElement: (tag: string) => makeFakeElement(tag),
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'ResizeObserver', {
      value: undefined,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'requestAnimationFrame', {
      value: (cb: (ts: number) => void) => {
        pendingRafs.push(cb);
        return pendingRafs.length;
      },
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'cancelAnimationFrame', {
      value: () => {},
      configurable: true,
      writable: true,
    });

    const stage = makeFakeElement('div');
    let widthReads = 0;
    let heightReads = 0;
    Object.defineProperty(stage, 'clientWidth', {
      get: () => {
        widthReads++;
        return 1200;
      },
      configurable: true,
    });
    Object.defineProperty(stage, 'clientHeight', {
      get: () => {
        heightReads++;
        return 520;
      },
      configurable: true,
    });

    const slots: GallerySlot[] = Array.from({ length: 8 }, (_, idx) => ({
      key: `art-${idx}`,
      title: `画作${idx}`,
      date: `2026-01-0${idx + 1}`,
      status: 'published',
      daysUntil: 0,
      termIndex: null,
      issue: {
        id: `art-${idx}`,
        date: `2026-01-0${idx + 1}`,
        title: `画作${idx}`,
        tags: {},
        rev: 1,
        published_at: '2026-01-01T00:00:00Z',
        source_credit: '画师',
        source_url: null,
        subject_box: { x: 0.2, y: 0.2, w: 0.6, h: 0.6 },
        thumb: { url: `/assets/issues/a${idx}/thumb.12345678.webp`, w: 303, h: 640, mime: 'image/webp', size_bytes: 100, sha256: 'a'.repeat(64) },
        display: { url: `/assets/issues/a${idx}/display.12345678.jpg`, w: 1213, h: 2560, mime: 'image/jpeg', size_bytes: 500, sha256: 'b'.repeat(64) },
        orig: { url: `/assets/issues/a${idx}/orig.12345678.jpg`, w: 1800, h: 3800, mime: 'image/jpeg', size_bytes: 900, sha256: 'c'.repeat(64) },
      },
    }));

    const handle = mountCircularGallery(stage as unknown as HTMLElement, slots, {
      initialIndex: 3,
      cadence: 'none',
      onActiveChange: () => {},
      onSelectCenter: () => {},
    });

    // Initial renderFrame reads clientWidth/Height once (+ 1 check for 0x0 post-mount fallback)
    const cards = stage.children[0].children;
    const centerCard = cards.find((c) => Number(c.dataset.logicalIndex) === 3)!;
    expect(centerCard.children[0].alt).toBe('画作3 作品图');

    // Instrument width style writes on an already-bound visible card
    let centerWidthWrites = 0;
    let curW = centerCard.style.width;
    Object.defineProperty(centerCard.style, 'width', {
      get: () => curW,
      set: (v: string) => {
        centerWidthWrites++;
        curW = v;
      },
      configurable: true,
    });

    widthReads = 0;
    heightReads = 0;
    handle.step(1);
    const frameCb = pendingRafs.shift();
    expect(frameCb).toBeDefined();
    frameCb?.(16);

    // Single layout read at top of renderFrame; kept visible card skips applyCardAspectFrame!
    expect(widthReads).toBe(1);
    expect(heightReads).toBe(1);
    expect(centerWidthWrites).toBe(0);

    handle.destroy();
  });
});
