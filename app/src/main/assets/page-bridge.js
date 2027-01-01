// Runs before the template: provides window.widget and tells the app when the page is ready to be captured.
(() => {
  'use strict';
  const { token, isAsync, inspect, widget } = JSON.parse(document.currentScript.dataset.ginkoPage);
  const bridge = window.ginkoBridge;
  const viewportAtStart = { width: innerWidth, height: innerHeight };
  // Before the template, whose own policy may forbid it.
  const cutOffText = inspect && import('/assets/cut-off-text.js');
  const blocked = new Set();
  document.addEventListener('securitypolicyviolation', (event) => { blocked.add(event.blockedURI); });

  const nextFrame = () => new Promise((resolve) => { requestAnimationFrame(resolve); });

  const boxOf = (el) => {
    const { x, y, width, height } = el.getBoundingClientRect();
    return { x, y, width, height };
  };

  const MARKER = 'data-ginko-src';
  const MAX_NODES = 400;
  const MAX_TEXT = 60;
  const tagIndexOf = (el) => (el ? Number(el.getAttribute(MARKER)) : null);
  const sourceNodes = () => Array.from(document.querySelectorAll(`[${MARKER}]`), (el) => ({
    ...boxOf(el),
    tagIndex: tagIndexOf(el),
    parentTagIndex: tagIndexOf(el.parentElement?.closest(`[${MARKER}]`)),
    inline: getComputedStyle(el).display === 'inline',
    holds: el.childElementCount > 0,
  })).filter(({ width, height }) => width > 0 && height > 0).slice(0, MAX_NODES);

  const MAX_STYLES = 100;
  const hex = (parts) => `#${parts.map((part) => part.toString(16).padStart(2, '0')).join('')}`;

  // What the variables of the root element come to, as far as they are colors or lengths.
  const rootStyles = () => {
    const root = document.documentElement;
    const values = getComputedStyle(root);
    const canvas = document.createElement('canvas').getContext('2d', { willReadFrequently: true });
    const paint = (...colors) => {
      canvas.clearRect(0, 0, 1, 1);
      // The last one the browser knows counts.
      for (const color of colors) canvas.fillStyle = color;
      canvas.fillRect(0, 0, 1, 1);
      return Array.from(canvas.getImageData(0, 0, 1, 1).data);
    };
    const probe = root.appendChild(document.createElement('i'));
    const styles = Array.from(root.computedStyleMap(), ([name]) => name)
      .filter((name) => name.startsWith('--') && !name.startsWith('--sys-'))
      .slice(0, MAX_STYLES)
      .map((name) => {
        const value = values.getPropertyValue(name);
        if (CSS.supports('color', value)) {
          // Painted without its opacity, which would cost precision.
          const [red, green, blue] = paint(value, `rgb(from ${value} r g b / 1)`);
          return { name, color: hex([red, green, blue, paint(value)[3]]) };
        }
        if (CSS.supports('outline-offset', value)) {
          probe.style.textIndent = value;
          return { name, length: parseFloat(getComputedStyle(probe).textIndent) };
        }
        return { name };
      })
      .filter(({ color, length }) => color !== undefined || Number.isFinite(length));
    probe.remove();
    return styles;
  };

  const styles = () => {
    try {
      return rootStyles();
    } catch {
      return [];
    }
  };

  const cutSides = async () => {
    try {
      return (await cutOffText).cutSides();
    } catch {
      // Better no warning than a wrong one.
      return [];
    }
  };

  let reported = false;
  const report = async () => {
    if (reported) return;
    reported = true;
    await document.fonts.ready;
    await Promise.all(Array.from(document.images, (img) => img.decode().catch(() => null)));
    await nextFrame();
    await nextFrame();
    const elements = Array.from(document.querySelectorAll('[data-action]'), (el) => ({
      ...boxOf(el),
      label: el.getAttribute('aria-label'),
      text: inspect ? el.innerText?.trim().replace(/\s+/g, ' ').slice(0, MAX_TEXT) : undefined,
      data: { ...el.dataset },
    }));
    const inspection = inspect ? { nodes: sourceNodes(), styles: styles(), cut: await cutSides() } : {};
    bridge.postMessage(JSON.stringify({ token, viewport: viewportAtStart, elements, blocked: Array.from(blocked), ...inspection }));
  };

  // As in ValueName.kt, so that a script finds a value under the name it was sent with, too.
  const valueName = (written) => written.normalize('NFC')
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, '_').replace(/^_|_$/g, '').toLowerCase();
  widget.values = new Proxy(Object.freeze(widget.values), {
    get: (values, name) => values[typeof name !== 'string' || name in values ? name : valueName(name)],
  });

  Object.freeze(widget.battery);
  Object.freeze(widget.grid);
  window.widget = Object.freeze({ ...widget, done: () => { if (isAsync) report(); } });
  if (!isAsync) window.addEventListener('load', report);

  document.addEventListener('DOMContentLoaded', () => {
    // The corners of a rounded widget stay transparent.
    if (getComputedStyle(document.body).borderRadius !== '0px') {
      document.documentElement.style.backgroundImage = 'linear-gradient(transparent, transparent)';
    }
  });
})();
