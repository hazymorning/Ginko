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
  const tagIndexOf = (el) => (el ? Number(el.getAttribute(MARKER)) : null);
  const sourceNodes = () => Array.from(document.querySelectorAll(`[${MARKER}]`), (el) => ({
    ...boxOf(el),
    tagIndex: tagIndexOf(el),
    parentTagIndex: tagIndexOf(el.parentElement?.closest(`[${MARKER}]`)),
    inline: getComputedStyle(el).display === 'inline',
  })).filter(({ width, height }) => width > 0 && height > 0).slice(0, MAX_NODES);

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
      data: { ...el.dataset },
    }));
    const inspection = inspect ? { nodes: sourceNodes(), cut: await cutSides() } : {};
    bridge.postMessage(JSON.stringify({ token, viewport: viewportAtStart, elements, blocked: Array.from(blocked), ...inspection }));
  };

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
