/** Minimalist original vector Heixiu (黑咻) brand emblem. */
export function createHeixiuIcon(size = 30): SVGSVGElement {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 64 64');
  svg.setAttribute('width', String(size));
  svg.setAttribute('height', String(size));
  svg.setAttribute('class', 'heixiu-mark');
  svg.setAttribute('aria-hidden', 'true');

  const mk = (tag: string, attrs: Record<string, string>) => {
    const node = document.createElementNS(ns, tag);
    for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
    return node;
  };

  // Little bouncy ear-puffs
  const earL = mk('circle', { cx: '15.5', cy: '23.5', r: '5.6', class: 'heixiu-body' });
  const earR = mk('circle', { cx: '48.5', cy: '23.5', r: '5.6', class: 'heixiu-body' });

  // Soft chubby ink-drop spirit body with tiny cute top sprout tuft
  const body = mk('path', {
    d: 'M32 10.5c-2.5 0-4.2 2.2-5 4.1C18.1 16.5 11.2 24.6 11.2 35c0 12 9.1 18.6 20.8 18.6S52.8 47 52.8 35c0-10.4-6.9-18.5-15.8-20.4-.8-1.9-2.5-4.1-5-4.1Z',
    class: 'heixiu-body',
  });

  // Expressive eyes group (blinks gently in CSS)
  const eyes = mk('g', { class: 'heixiu-eyes' });
  eyes.append(
    mk('ellipse', { cx: '23.5', cy: '35.5', rx: '4.1', ry: '4.7', fill: '#FFFFFF' }),
    mk('ellipse', { cx: '40.5', cy: '35.5', rx: '4.1', ry: '4.7', fill: '#FFFFFF' }),
    mk('circle', { cx: '24.2', cy: '35.8', r: '2.15', fill: '#121417' }),
    mk('circle', { cx: '41.2', cy: '35.8', r: '2.15', fill: '#121417' }),
    mk('circle', { cx: '22.8', cy: '34.0', r: '1.05', fill: '#FFFFFF' }),
    mk('circle', { cx: '39.8', cy: '34.0', r: '1.05', fill: '#FFFFFF' }),
  );

  svg.append(earL, earR, body, eyes);
  return svg;
}
