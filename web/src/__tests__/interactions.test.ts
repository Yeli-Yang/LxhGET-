import { afterEach, describe, expect, it, vi } from 'vitest';
import type { IssueItem, Manifest } from '../api';
import { mountCircularGallery } from '../carousel';
import type { ProjectConfig } from '../config';
import {
  installLiquidGlassPointerTracking,
  resetLiquidGlassTrackingForTests,
} from '../liquidGlass';
import { buildAndroidSubpage, buildIosSubpage } from '../pages';
import { createBrandMark } from '../render';
import { closeArtworkViewer, openArtworkViewer } from '../viewer';

interface MiniEl {
  tagName: string;
  className: string;
  type?: string;
  href?: string;
  download?: string;
  target?: string;
  rel?: string;
  src?: string;
  alt?: string;
  title?: string;
  width?: number;
  height?: number;
  textContent: string;
  isConnected: boolean;
  children: MiniEl[];
  attributes: Record<string, string>;
  styleProps: Record<string, string>;
  style: {
    setProperty: (k: string, v: string) => void;
    transition?: string;
    transform?: string;
    borderRadius?: string;
    opacity?: string;
    position?: string;
  };
  classList: {
    add: (...names: string[]) => void;
    remove: (...names: string[]) => void;
    toggle: (name: string, force?: boolean) => boolean;
    contains: (name: string) => boolean;
  };
  listeners: Record<string, Array<(ev: unknown) => void>>;
  append: (...nodes: MiniEl[]) => void;
  setAttribute: (k: string, v: string) => void;
  getAttribute: (k: string) => string | null;
  removeAttribute: (k: string) => void;
  addEventListener: (type: string, fn: (ev: unknown) => void) => void;
  removeEventListener: (type: string, fn: (ev: unknown) => void) => void;
  querySelectorAll: (sel: string) => MiniEl[];
  contains: (target: unknown) => boolean;
  focus: () => void;
  remove: () => void;
  getBoundingClientRect: () => DOMRect;
  closest: (sel: string) => MiniEl | null;
  offsetWidth: number;
  scrollTop: number;
}

function createMiniDom() {
  const windowListeners: Record<string, Array<(ev: unknown) => void>> = {};
  const docListeners: Record<string, Array<(ev: unknown) => void>> = {};
  let activeElement: MiniEl | null = null;
  const rafQueue: Array<() => void> = [];

  function makeEl(tag: string): MiniEl {
    const classes = new Set<string>();
    const attrs: Record<string, string> = {};
    const styleProps: Record<string, string> = {};
    const listeners: Record<string, Array<(ev: unknown) => void>> = {};
    const node: MiniEl = {
      tagName: tag.toUpperCase(),
      className: '',
      textContent: '',
      isConnected: true,
      children: [],
      attributes: attrs,
      styleProps,
      style: {
        setProperty: (k: string, v: string) => {
          styleProps[k] = v;
        },
      },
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
      listeners,
      append: (...nodes) => {
        for (const n of nodes) {
          n.isConnected = true;
          node.children.push(n);
        }
      },
      setAttribute: (k, v) => {
        attrs[k] = v;
      },
      getAttribute: (k) => (k in attrs ? attrs[k] : null),
      removeAttribute: (k) => {
        delete attrs[k];
      },
      addEventListener: (type, fn) => {
        (listeners[type] ??= []).push(fn);
      },
      removeEventListener: (type, fn) => {
        const list = listeners[type];
        if (!list) return;
        const idx = list.indexOf(fn);
        if (idx >= 0) list.splice(idx, 1);
      },
      querySelectorAll: () => {
        const out: MiniEl[] = [];
        const walk = (cur: MiniEl) => {
          for (const ch of cur.children) {
            if (ch.tagName === 'BUTTON' || (ch.tagName === 'A' && ch.href)) {
              out.push(ch);
            }
            walk(ch);
          }
        };
        walk(node);
        return out;
      },
      contains: (target) => {
        if (target === node) return true;
        return node.children.some((ch) => ch.contains(target));
      },
      focus: () => {
        activeElement = node;
      },
      remove: () => {
        node.isConnected = false;
      },
      getBoundingClientRect: () =>
        ({ left: 10, top: 20, width: 100, height: 40, right: 110, bottom: 60, x: 10, y: 20, toJSON: () => ({}) }) as DOMRect,
      closest: () => node,
      offsetWidth: 100,
      scrollTop: 0,
    };
    return node;
  }

  const body = makeEl('body');

  const doc = {
    body,
    get activeElement() {
      return activeElement;
    },
    set activeElement(v: MiniEl | null) {
      activeElement = v;
    },
    createElement: (tag: string) => makeEl(tag),
    createElementNS: (_ns: string, tag: string) => makeEl(tag),
    querySelector: (sel: string) =>
      sel === '.zoom-overlay' ? body.children.find((c) => c.className === 'zoom-overlay') ?? null : null,
    addEventListener: (type: string, fn: (ev: unknown) => void) => {
      (docListeners[type] ??= []).push(fn);
    },
    removeEventListener: (type: string, fn: (ev: unknown) => void) => {
      const list = docListeners[type];
      if (!list) return;
      const idx = list.indexOf(fn);
      if (idx >= 0) list.splice(idx, 1);
    },
  };

  const win = {
    matchMedia: () => ({ matches: true }),
    setTimeout: (fn: () => void, delay?: number) => {
      if (!delay || delay <= 300) {
        fn();
      }
      return 1;
    },
    clearTimeout: () => {},
    addEventListener: (type: string, fn: (ev: unknown) => void) => {
      (windowListeners[type] ??= []).push(fn);
    },
    removeEventListener: (type: string, fn: (ev: unknown) => void) => {
      const list = windowListeners[type];
      if (!list) return;
      const idx = list.indexOf(fn);
      if (idx >= 0) list.splice(idx, 1);
    },
  };

  Object.defineProperty(globalThis, 'window', { value: win, configurable: true, writable: true });
  Object.defineProperty(globalThis, 'document', { value: doc, configurable: true, writable: true });
  Object.defineProperty(globalThis, 'requestAnimationFrame', {
    value: (cb: () => void) => {
      rafQueue.push(cb);
      return rafQueue.length;
    },
    configurable: true,
    writable: true,
  });
  Object.defineProperty(globalThis, 'cancelAnimationFrame', {
    value: () => {},
    configurable: true,
    writable: true,
  });

  return { makeEl, body, doc, win, windowListeners, docListeners, rafQueue };
}

function makeSampleConfig(overrides: Partial<ProjectConfig> = {}): ProjectConfig {
  return {
    schema_version: 1,
    project_id: 'lxh-solar-terms',
    display_name: '嘿·节气',
    short_name: '嘿·节气',
    tagline: '每逢二十四节气，自动换上官方新图',
    site_url: 'https://lxh.yeliyang.cn',
    github_repo_url: 'https://github.com/Yeli-Yang/LxhGET-',
    android_application_id: 'cn.yeliyang.lxhwallpaper',
    cadence: 'solar_terms',
    retention_months: 12,
    max_issues: 24,
    archive_all_years: true,
    year_grouping: 'solar_term_year',
    source_default_credit: '官方',
    copyright_notice: '版权归官方所有',
    signing_cert_sha256: 'AA:BB',
    ios_shortcut_url: '',
    notice: null,
    ...overrides,
  };
}

const SAMPLE_ISSUE: IssueItem = {
  id: '2026-12-22-dongzhi',
  date: '2026-12-22',
  title: '冬至',
  tags: { term_key: 'dongzhi' },
  rev: 1,
  published_at: '2026-12-22T09:00:00Z',
  source_credit: '官方',
  source_url: 'https://example.com/art/dongzhi',
  subject_box: { x: 0.2, y: 0.2, w: 0.6, h: 0.6 },
  thumb: { url: '/assets/issues/2026-12-22-dongzhi/thumb.12345678.webp', w: 303, h: 640, mime: 'image/webp', size_bytes: 100, sha256: 'a'.repeat(64) },
  display: { url: '/assets/issues/2026-12-22-dongzhi/display.12345678.jpg', w: 1213, h: 2560, mime: 'image/jpeg', size_bytes: 500, sha256: 'b'.repeat(64) },
  orig: { url: '/assets/issues/2026-12-22-dongzhi/orig.12345678.png', w: 1800, h: 3800, mime: 'image/png', size_bytes: 900, sha256: 'c'.repeat(64) },
};

describe('web interactions, focus management, liquid glass caching, and fork branding', () => {
  const originalWindow = globalThis.window;
  const originalDocument = globalThis.document;
  const originalRaf = globalThis.requestAnimationFrame;
  const originalCancelRaf = globalThis.cancelAnimationFrame;

  afterEach(() => {
    closeArtworkViewer();
    resetLiquidGlassTrackingForTests();
    Object.defineProperty(globalThis, 'window', { value: originalWindow, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'document', { value: originalDocument, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'requestAnimationFrame', { value: originalRaf, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'cancelAnimationFrame', { value: originalCancelRaf, configurable: true, writable: true });
  });

  it('caches DOMRect per hover target and coalesces rapid pointermove updates via rAF in liquidGlass', () => {
    const { makeEl, windowListeners, rafQueue } = createMiniDom();
    resetLiquidGlassTrackingForTests();
    installLiquidGlassPointerTracking();

    const btn = makeEl('button');
    const rectSpy = vi.fn(btn.getBoundingClientRect);
    btn.getBoundingClientRect = rectSpy;

    const moveListeners = windowListeners.pointermove ?? [];
    expect(moveListeners.length).toBe(1);

    // 5 rapid pointermove events on the same button before the next animation frame
    for (let i = 0; i < 5; i++) {
      moveListeners[0]({ target: btn, clientX: 20 + i * 10, clientY: 30 });
    }

    // Rect measured only ONCE upon entering target, and only ONE rAF scheduled
    expect(rectSpy).toHaveBeenCalledTimes(1);
    expect(rafQueue).toHaveLength(1);

    rafQueue.shift()?.();
    // Latest coalesced pointer position (clientX=60, left=10, width=100 => 50.0%)
    expect(btn.styleProps['--gx']).toBe('50.0%');
    expect(btn.styleProps['--g-active']).toBe('1');
  });

  it('restores trigger focus on viewer close and traps Tab cycling within the modal', () => {
    const { makeEl, doc, windowListeners } = createMiniDom();
    const triggerCard = makeEl('article');
    doc.activeElement = triggerCard;

    openArtworkViewer(SAMPLE_ISSUE, null);

    // Focus moves to close button on open
    const closeBtn = doc.activeElement;
    expect(closeBtn?.className).toBe('zoom-close');

    // Tab cycles from last focusable (closeBtn) to first focusable inside overlay
    const keydown = windowListeners.keydown?.[0];
    expect(keydown).toBeDefined();
    let prevented = false;
    keydown({
      key: 'Tab',
      shiftKey: false,
      preventDefault: () => {
        prevented = true;
      },
    });
    expect(prevented).toBe(true);
    expect(doc.activeElement).not.toBe(closeBtn);

    // Escape closes viewer and restores focus back to the original triggering element
    keydown({
      key: 'Escape',
      preventDefault: () => {},
    });
    expect(doc.activeElement).toBe(triggerCard);
  });

  it('renders Hei SVG emblem for default project and short_name initial glyph for forks', () => {
    createMiniDom();
    const defaultMark = createBrandMark(makeSampleConfig());
    expect(defaultMark.tagName).toBe('SVG');

    const forkMark = createBrandMark(
      makeSampleConfig({
        project_id: 'sakura-art',
        short_name: '樱花壁纸',
        display_name: '樱花壁纸站',
      }),
    );
    expect(forkMark.tagName).toBe('SPAN');
    expect(forkMark.textContent).toBe('樱');
  });

  it('switches subpage back copy for cadence=none and sets hash-stripped friendly APK download filename', () => {
    createMiniDom();
    const manifest: Manifest = {
      schema_version: 1,
      generated_at: '2026-12-22T09:00:00Z',
      site_url: 'https://example.com',
      latest_issue_id: SAMPLE_ISSUE.id,
      next_expected: null,
      notice: null,
      app_release: {
        version_code: 3,
        version_name: '1.2.0',
        apk_url: '/downloads/app/lxh-wallpaper-v1.2.0.deadbeef.apk',
        sha256: 'f'.repeat(64),
        size_bytes: 2_500_000,
        min_sdk: 26,
        notes: 'v1.2.0',
      },
      archive_years: [],
      issues: [SAMPLE_ISSUE],
    };

    const forkConfig = makeSampleConfig({ project_id: 'sakura-art', cadence: 'none' });
    const androidPage = buildAndroidSubpage(manifest, forkConfig, () => {}) as unknown as MiniEl;
    const backBtn = androidPage.children[0].children[0];
    expect(backBtn.textContent).toBe('返回作品画廊');

    const links = androidPage.querySelectorAll('a');
    const dlLink = links.find((a) => a.href === manifest.app_release!.apk_url);
    expect(dlLink?.download).toBe('lxh-wallpaper-v1.2.0.apk');

    const iosPage = buildIosSubpage(makeSampleConfig({ cadence: 'solar_terms' }), () => {}) as unknown as MiniEl;
    expect(iosPage.children[0].children[0].textContent).toBe('返回节气画廊');
  });

  it('absorbs mobile ghost click after pointerup card tap while allowing subsequent taps and ignoring pointercancel', () => {
    const { makeEl, body, windowListeners } = createMiniDom();
    const stageEl = makeEl('div') as MiniEl & {
      clientWidth: number;
      clientHeight: number;
      dataset: Record<string, string>;
      setPointerCapture: () => void;
      releasePointerCapture: () => void;
    };
    stageEl.clientWidth = 390;
    stageEl.clientHeight = 520;
    stageEl.dataset = {};
    stageEl.setPointerCapture = () => {};
    stageEl.releasePointerCapture = () => {};

    // Provide minimal dataset/style fields needed by carousel cards in this DOM shim
    const origCreate = globalThis.document.createElement;
    globalThis.document.createElement = ((tag: string) => {
      const el = origCreate(tag) as unknown as MiniEl & {
        dataset: Record<string, string>;
        draggable: boolean;
        decoding: string;
        complete: boolean;
        naturalWidth: number;
      };
      el.dataset = {};
      el.draggable = false;
      el.decoding = 'async';
      el.complete = true;
      el.naturalWidth = 640;
      return el;
    }) as typeof document.createElement;
    if (typeof globalThis.Image === 'undefined') {
      Object.defineProperty(globalThis, 'Image', {
        value: class {
          decoding = 'async';
          onload: (() => void) | null = null;
          src = '';
        },
        configurable: true,
        writable: true,
      });
    }

    const handle = mountCircularGallery(
      stageEl as unknown as HTMLElement,
      [
        {
          key: 'dongzhi',
          title: '冬至',
          date: '2026-12-22',
          status: 'published',
          daysUntil: 0,
          issue: SAMPLE_ISSUE,
          termIndex: 22,
        },
      ],
      {
        initialIndex: 0,
        cadence: 'solar_terms',
        onActiveChange: () => {},
        onSelectCenter: (issue, imgEl) => openArtworkViewer(issue, imgEl),
      },
    );

    const card = stageEl.children[0].children[0];
    card.closest = () => card;

    // 1. pointercancel must NOT open the viewer
    stageEl.listeners.pointerdown[0]({ button: 0, pointerType: 'touch', pointerId: 1, clientX: 195, target: card });
    stageEl.listeners.pointercancel[0]({ type: 'pointercancel', pointerType: 'touch', pointerId: 1, clientX: 195, target: card });
    expect(body.children.find((c) => c.className === 'zoom-overlay')).toBeUndefined();

    // 2. Touch tap (pointerdown -> pointerup) opens viewer and arms ghost-click absorber
    stageEl.listeners.pointerdown[0]({ button: 0, pointerType: 'touch', pointerId: 2, clientX: 195, target: card });
    stageEl.listeners.pointerup[0]({ type: 'pointerup', pointerType: 'touch', pointerId: 2, clientX: 195, target: card });

    const overlay = body.children.find((c) => c.className === 'zoom-overlay');
    expect(overlay).toBeDefined();
    expect(overlay!.classList.contains('is-magnified')).toBe(false);

    // 3. Browser's trailing synthesized click is swallowed in capture phase before reaching .zoom-img
    let stopped = false;
    let prevented = false;
    const ghostClick = {
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {
        stopped = true;
      },
      stopImmediatePropagation: () => {
        stopped = true;
      },
    };
    for (const fn of [...(windowListeners.click ?? [])]) {
      fn(ghostClick);
    }
    expect(prevented).toBe(true);
    expect(stopped).toBe(true);
    expect(windowListeners.click ?? []).toHaveLength(0);
    expect(overlay!.classList.contains('is-magnified')).toBe(false);

    // 4. Subsequent genuine user tap fires pointerdown then click on .zoom-img -> toggles magnified normally
    const zoomImg = overlay!.children[1].children[0].children[0];
    zoomImg.listeners.click[0]({ stopPropagation: () => {} });
    expect(overlay!.classList.contains('is-magnified')).toBe(true);

    handle.destroy();
  });

  it('closes artwork zoom viewer on mobile/browser Back (popstate) and cleans up history on UI close', () => {
    const { body, win, windowListeners } = createMiniDom();
    const stack: Array<{ state: unknown; url: string }> = [{ state: null, url: 'https://lxh.yeliyang.cn/#/' }];
    const historyMock = {
      get state() {
        return stack[stack.length - 1].state;
      },
      pushState: (state: unknown, _title: string, url?: string) => {
        stack.push({ state, url: url ?? stack[stack.length - 1].url });
      },
      replaceState: (state: unknown, _title: string, url?: string) => {
        stack[stack.length - 1] = { state, url: url ?? stack[stack.length - 1].url };
      },
      back: () => {
        if (stack.length > 1) {
          stack.pop();
          for (const fn of [...(windowListeners.popstate ?? [])]) {
            fn({});
          }
        }
      },
    };
    Object.assign(win, {
      location: { href: 'https://lxh.yeliyang.cn/#/', hash: '#/', pathname: '/', search: '' },
      history: historyMock,
    });

    // 1. Opening viewer pushes a single temporary viewer entry
    openArtworkViewer(SAMPLE_ISSUE, null);
    expect(stack).toHaveLength(2);
    expect((historyMock.state as Record<string, unknown>).__lxhViewer).toBeTruthy();

    // 2. Hardware/browser Back pops that entry and closes the viewer without leaving the page
    historyMock.back();
    expect(stack).toHaveLength(1);
    expect(body.children.find((c) => c.className === 'zoom-overlay')?.isConnected).toBe(false);

    // 3. Re-opening and closing via UI Close button also pops the temporary entry cleanly
    openArtworkViewer(SAMPLE_ISSUE, null);
    expect(stack).toHaveLength(2);
    const activeOverlay = body.children.filter((c) => c.className === 'zoom-overlay').at(-1)!;
    const closeBtn = activeOverlay.querySelectorAll('button').find((b) => b.className === 'zoom-close')!;
    closeBtn.listeners.click[0]({});
    expect(stack).toHaveLength(1);
    expect(activeOverlay.isConnected).toBe(false);
  });
});
