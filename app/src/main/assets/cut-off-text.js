// Finds visible text that is cut off at the widget's edge or by an element that clips it.
const TIME_LIMIT_MILLIS = 100;
const EDGE = 1;
// Share of the font size a line may lose unnoticed, like the overshoot of round letters.
const CUT_SHARE = 0.02;
const SAMPLE_PX = 256;
const MAX_PAINTED_PX = 1024;
const EMOJI = /[\p{Extended_Pictographic}\p{Regional_Indicator}\ufe0f\u20e3]/u;

const SIDES = ['left', 'top', 'right', 'bottom'];
const OPPOSITE = { left: 'right', top: 'bottom', right: 'left', bottom: 'top' };
const OPEN = { left: -Infinity, top: -Infinity, right: Infinity, bottom: Infinity };
const root = document.documentElement;
const view = { left: 0, top: 0, right: visualViewport.width, bottom: visualViewport.height };

const px = (length) => parseFloat(length) || 0;

const meet = (a, b) => ({
  left: Math.max(a.left, b.left),
  top: Math.max(a.top, b.top),
  right: Math.min(a.right, b.right),
  bottom: Math.min(a.bottom, b.bottom),
});

const overlaps = (a, b) => {
  const shared = meet(a, b);
  return shared.right - shared.left > EDGE && shared.bottom - shared.top > EDGE;
};

const sidesPast = (box, limit, tolerance) => SIDES.filter((side) => {
  const past = side === 'left' || side === 'top' ? limit[side] - box[side] : box[side] - limit[side];
  return past > tolerance;
});

const insideOf = (el, style, padding) => {
  const box = el.getBoundingClientRect();
  const scale = box.width / el.offsetWidth || 1;
  const inset = (side) => (px(style[`border${side}Width`]) + (padding ? px(style[`padding${side}`]) : 0)) * scale;
  return {
    left: box.left + inset('Left'),
    top: box.top + inset('Top'),
    right: box.right - inset('Right'),
    bottom: box.bottom - inset('Bottom'),
  };
};

const containerOf = (el, { position }) => {
  if (position !== 'absolute' && position !== 'fixed') return el.parentElement;
  const container = el.offsetParent;
  return container === document.body && getComputedStyle(container).position === 'static' ? null : container;
};

const clipBoxOf = (el, style) => {
  if (el === root || style.display === 'inline' || style.display === 'contents') return null;
  const { overflowX, overflowY } = getComputedStyle(root);
  const clipsWidget = el === document.body && overflowX === 'visible' && overflowY === 'visible';
  const contained = /paint|strict|content/.test(style.contain);
  const x = contained || (!clipsWidget && style.overflowX !== 'visible');
  const y = contained || (!clipsWidget && style.overflowY !== 'visible');
  const clip = /absolute|fixed/.test(style.position) ? style.clip : 'auto';
  const shaped = [style.clipPath, clip, style.webkitMaskImage].some((value) => value !== 'none' && value !== 'auto');
  if (!x && !y && !shaped) return null;
  const { left, top, right, bottom } = insideOf(el, style, false);
  const inner = { ...OPEN, ...(x && { left, right }), ...(y && { top, bottom }) };
  return shaped ? meet(inner, el.getBoundingClientRect()) : inner;
};

const transparentSidesOf = (mask) => {
  const gradients = mask.matchAll(/linear-gradient\((?:([a-z ]+|-?[\d.]+deg), )?((?:[^()]|\([^()]*\))*)\)/g);
  return Array.from(gradients).flatMap(([, direction = 'to bottom', stops]) => {
    const words = direction.split(' ');
    let toward = words.slice(1);
    if (direction.endsWith('deg')) {
      toward = [['top', 'right', 'bottom', 'left'].at(Math.round(parseFloat(direction) / 90) % 4)];
    } else if (words[0] !== 'to') {
      toward = words.map((startSide) => OPPOSITE[startSide]);
    }
    const colors = stops.match(/(?!calc)\b[a-z]+\([^()]*\)/g);
    const faint = (color) => parseFloat(/(?:^rgba.*, |\/ )([\d.]+)\)$/.exec(color)?.[1] ?? 1) < 0.25;
    return [...(faint(colors.at(-1)) ? toward : []), ...(faint(colors[0]) ? toward.map((side) => OPPOSITE[side]) : [])];
  });
};

const clips = new Map();
const clipOf = (el) => {
  if (!el) return { area: OPEN, innermostFirst: [], wanted: OPEN, collapsed: false };
  if (!clips.has(el)) {
    const style = getComputedStyle(el);
    const outer = clipOf(containerOf(el, style));
    const box = clipBoxOf(el, style);
    if (!box) {
      clips.set(el, outer);
    } else {
      const fades = transparentSidesOf(style.webkitMaskImage).map((side) => [side, box[side]]);
      // A box that covers the whole widget cuts like the widget's edge.
      const covers = sidesPast(view, box, EDGE).length === 0;
      clips.set(el, {
        area: covers ? outer.area : meet(outer.area, box),
        innermostFirst: covers ? outer.innermostFirst : [{ el, box }, ...outer.innermostFirst],
        // A mask fades text out on purpose.
        wanted: meet(outer.wanted, { ...OPEN, ...Object.fromEntries(fades) }),
        // A box too small to show anything hides its text on purpose.
        collapsed: outer.collapsed || box.right - box.left <= 2 || box.bottom - box.top <= 2,
      });
    }
  }
  return clips.get(el);
};

// Text past an ellipsis ends on purpose.
const ellipsisOf = (el) => {
  for (let block = el; block; block = block.parentElement) {
    const style = getComputedStyle(block);
    if (style.display === 'inline' || style.display === 'contents') continue;
    if (!/flex|grid/.test(style.display) && style.textOverflow !== 'clip' && style.overflowX !== 'visible') {
      const { left, right } = insideOf(block, style, true);
      return { ...OPEN, left, right };
    }
    if (!style.display.startsWith('inline-')) break;
  }
  return OPEN;
};

const casedAs = (transform, text) => {
  if (transform === 'uppercase') return text.toUpperCase();
  if (transform === 'lowercase') return text.toLowerCase();
  if (transform === 'capitalize') return text.replace(/(^|\s)\S/g, (start) => start.toUpperCase());
  return text;
};

const boxOf = (node, start, end) => {
  const range = document.createRange();
  range.setStart(node, start);
  range.setEnd(node, end);
  return range.getBoundingClientRect();
};

const lineAt = (node, start, end, line) => {
  const firstBelow = (y) => {
    let low = start;
    let high = end;
    while (low < high) {
      const middle = (low + high) >> 1;
      const box = boxOf(node, middle, middle + 1);
      if ((box.top + box.bottom) / 2 > y) high = middle;
      else low = middle + 1;
    }
    return low;
  };
  const from = firstBelow(line.top);
  const text = node.nodeValue.slice(from, firstBelow(line.bottom));
  const indent = text.length - text.trimStart().length;
  return { text: text.trim(), box: meet(line, boxOf(node, from + indent, from + text.trimEnd().length)) };
};

const penOf = (style, width, height) => {
  const pen = new OffscreenCanvas(width, height).getContext('2d', { willReadFrequently: true });
  pen.font = `${style.fontStyle} ${style.fontWeight} ${SAMPLE_PX}px ${style.fontFamily}`;
  pen.fontVariantCaps = style.fontVariantCaps;
  pen.letterSpacing = `${SAMPLE_PX * px(style.letterSpacing) / px(style.fontSize)}px`;
  return pen;
};

const measuredBox = (text, style, metrics) => ({
  left: -metrics.actualBoundingBoxLeft,
  top: -metrics.actualBoundingBoxAscent,
  right: metrics.actualBoundingBoxRight,
  bottom: metrics.actualBoundingBoxDescent,
});

// The transparent border of an emoji is not cut off text.
const paintedBox = (text, style, metrics) => {
  const scale = { x: Math.min(0.5, MAX_PAINTED_PX / metrics.width), y: 0.5 };
  const x = Math.ceil(metrics.actualBoundingBoxLeft * scale.x) + 1;
  const y = Math.ceil(metrics.actualBoundingBoxAscent * scale.y) + 1;
  const width = x + Math.ceil(metrics.actualBoundingBoxRight * scale.x) + 1;
  const height = y + Math.ceil(metrics.actualBoundingBoxDescent * scale.y) + 1;
  const pen = penOf(style, width, height);
  pen.translate(x, y);
  pen.scale(scale.x, scale.y);
  pen.fillText(text, 0, 0);
  const pixels = new Uint32Array(pen.getImageData(0, 0, width, height).data.buffer);
  const box = { left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity };
  for (let row = 0; row < height; row++) {
    const inRow = pixels.subarray(row * width, (row + 1) * width);
    const first = inRow.findIndex(Boolean);
    if (first < 0) continue;
    box.left = Math.min(box.left, (first - x) / scale.x);
    box.top = Math.min(box.top, (row - y) / scale.y);
    box.right = Math.max(box.right, (inRow.findLastIndex(Boolean) + 1 - x) / scale.x);
    box.bottom = Math.max(box.bottom, (row + 1 - y) / scale.y);
  }
  return meet(box, measuredBox(text, style, metrics));
};

// Only ink counts as cut off, not the space a line keeps around it.
const inkOf = ({ text, box }, style, inkBoxOf) => {
  const drawn = casedAs(style.textTransform, text);
  const metrics = penOf(style, 1, 1).measureText(drawn);
  const unit = (box.bottom - box.top) / (metrics.fontBoundingBoxAscent + metrics.fontBoundingBoxDescent);
  const baseline = box.top + metrics.fontBoundingBoxAscent * unit;
  const ink = inkBoxOf(drawn, style, metrics);
  return {
    left: box.left + ink.left * unit,
    top: baseline + ink.top * unit,
    right: box.right - (metrics.width - ink.right) * unit,
    bottom: baseline + ink.bottom * unit,
    size: SAMPLE_PX * unit,
  };
};

const cutSidesOf = (measured, { area, innermostFirst }, wanted, showing) => {
  if (!overlaps(measured, wanted)) return [];
  const ink = meet(measured, wanted);
  const tolerance = EDGE + measured.size * CUT_SHARE;
  const shown = meet(area, view);
  if (overlaps(ink, shown)) return sidesPast(ink, shown, tolerance);
  const hiding = innermostFirst.find(({ box }) => !overlaps(ink, box));
  if (hiding) {
    // A box that shows other text hides a line on purpose, like the rows of a list that do not fit.
    if (showing.has(hiding.el)) return [];
    // Text far outside its box, or farther outside the widget than the widget's own size, is parked there on purpose.
    const { box } = hiding;
    const gap = Math.max(box.left - ink.right, ink.left - box.right, box.top - ink.bottom, ink.top - box.bottom);
    return gap > 2 * measured.size ? [] : sidesPast(ink, box, tolerance);
  }
  const vicinity = { left: -view.right, top: -view.bottom, right: 2 * view.right, bottom: 2 * view.bottom };
  const unclipped = meet(ink, area);
  return overlaps(unclipped, vicinity) ? sidesPast(unclipped, view, tolerance) : [];
};

const cutSidesOfLine = ({ node, start, end, style, clip, wanted, box }, showing) => {
  const cutSidesIn = (ink) => cutSidesOf(ink, clip, wanted, showing);
  const turned = Math.abs(boxOf(node, start, start + 1).height - box.height) > EDGE;
  if (turned) return cutSidesIn({ ...meet(box, OPEN), size: px(style.fontSize) });
  const line = lineAt(node, start, end, box);
  const cut = cutSidesIn(inkOf(line, style, measuredBox));
  return cut.length && EMOJI.test(line.text) ? cutSidesIn(inkOf(line, style, paintedBox)) : cut;
};

export const cutSides = () => {
  const deadline = performance.now() + TIME_LIMIT_MILLIS;
  const inTime = () => performance.now() < deadline;
  const showing = new Set();
  const outside = [];
  const texts = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  while (texts.nextNode() && inTime()) {
    const node = texts.currentNode;
    const el = node.parentElement;
    const end = node.nodeValue.trimEnd().length;
    if (end === 0 || !(el instanceof HTMLElement)) continue;
    const style = getComputedStyle(el);
    if (style.writingMode !== 'horizontal-tb' || !el.checkVisibility({ checkOpacity: true, checkVisibilityCSS: true })) {
      continue;
    }
    const clip = clipOf(el);
    if (clip.collapsed) continue;
    const start = node.nodeValue.length - node.nodeValue.trimStart().length;
    const range = document.createRange();
    range.setStart(node, start);
    range.setEnd(node, end);
    const lines = Array.from(range.getClientRects()).filter((line) => line.width > 0 && line.height > 0);
    const shown = meet(clip.area, view);
    if (lines.some((line) => overlaps(line, shown))) clip.innermostFirst.forEach((box) => showing.add(box.el));
    const wanted = meet(clip.wanted, ellipsisOf(el));
    for (const line of lines) {
      const past = sidesPast(meet(line, wanted), shown, EDGE);
      if (past.length) outside.push({ node, start, end, style, clip, wanted, box: line, past });
    }
  }
  const sides = new Set();
  for (const line of outside) {
    if (!inTime()) break;
    if (line.past.some((side) => !sides.has(side))) cutSidesOfLine(line, showing).forEach((side) => sides.add(side));
  }
  return Array.from(sides);
};
