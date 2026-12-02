// Blocks network access past interception and CSP; mirrors PageGuard.
(() => {
  'use strict';
  for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'RTCDataChannel']) {
    delete window[name];
  }

  const HINTS = ['preconnect', 'dns-prefetch', 'prerender'];
  const FRAMES = { iframe: 'xmp', frameset: 'x-frameset', fencedframe: 'x-fencedframe' };
  const isSpace = (char) => char === '\t' || char === '\n' || char === '\f' || char === '\r' || char === ' ';
  const isLetter = (char) => (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z');
  const lower = (text) => String(text).replace(/[A-Z]/g, (char) => char.toLowerCase());
  // Character references could hide a hint.
  const isHint = (rel) => String(rel).includes('&') || String(rel).split(/[\t\n\f\r ]/).some((token) => HINTS.includes(lower(token)));
  const isRules = (type) => String(type).includes('&') || lower(type).includes('speculationrules');
  const isFrame = (name) => Object.hasOwn(FRAMES, lower(name));

  const nameEnd = (html, from) => {
    let index = from;
    while (index < html.length && !isSpace(html[index]) && html[index] !== '/' && html[index] !== '>') index++;
    return index;
  };
  const attributes = (html, from) => {
    const found = [];
    let index = from;
    for (;;) {
      while (index < html.length && (isSpace(html[index]) || html[index] === '/')) index++;
      if (index >= html.length || html[index] === '>') return found;
      const nameStart = index++;
      while (index < html.length && !isSpace(html[index]) && !'/>='.includes(html[index])) index++;
      const name = lower(html.slice(nameStart, index));
      while (index < html.length && isSpace(html[index])) index++;
      if (index >= html.length || html[index] !== '=') {
        found.push([name, '']);
        continue;
      }
      index++;
      while (index < html.length && isSpace(html[index])) index++;
      const quote = html[index];
      if (quote === '"' || quote === "'") {
        let end = html.indexOf(quote, index + 1);
        if (end < 0) end = html.length;
        found.push([name, html.slice(index + 1, end)]);
        index = end + 1;
      } else {
        const start = index;
        while (index < html.length && !isSpace(html[index]) && html[index] !== '>') index++;
        found.push([name, html.slice(start, index)]);
      }
    }
  };
  const markup = (input) => {
    const html = String(input);
    let result = '';
    let copied = 0;
    for (let open = html.indexOf('<'); open >= 0; open = html.indexOf('<', open + 1)) {
      const closing = html.startsWith('</', open);
      const nameStart = open + (closing ? 2 : 1);
      if (nameStart >= html.length || !isLetter(html[nameStart])) continue;
      const end = nameEnd(html, nameStart);
      const name = lower(html.slice(nameStart, end));
      let replacement = null;
      if (isFrame(name)) {
        replacement = FRAMES[name];
      } else if (!closing && name === 'link' && attributes(html, end).some(([key, value]) => key === 'rel' && isHint(value))) {
        replacement = 'meta';
      } else if (!closing && name === 'script' && attributes(html, end).some(([key, value]) => key === 'type' && isRules(value))) {
        replacement = 'script type="text/plain"';
      }
      if (replacement !== null) {
        result += html.slice(copied, nameStart) + replacement;
        copied = end;
      }
    }
    return result + html.slice(copied);
  };

  // CSP requires Trusted Types and allows only this policy.
  trustedTypes.createPolicy('default', {
    createHTML: markup,
    createScript: (script) => script,
    createScriptURL: (url) => url,
  });

  const refused = (element, name, value) => {
    const attribute = lower(name);
    return (element instanceof HTMLLinkElement && attribute === 'rel' && isHint(value)) ||
      (element instanceof HTMLScriptElement && attribute === 'type' && isRules(value));
  };
  // Non-configurable so templates cannot restore the originals.
  const lock = (target, name, descriptor) => Object.defineProperty(target, name, { ...descriptor, configurable: false });
  const guardMethod = (target, name, refuse) => {
    const original = target[name];
    lock(target, name, {
      value: function (...args) {
        return refuse(this, ...args) ? undefined : original.apply(this, args);
      },
      writable: false,
      enumerable: true,
    });
  };
  const guardSetter = (target, name, refuse) => {
    const { get, set, enumerable } = Object.getOwnPropertyDescriptor(target, name);
    lock(target, name, {
      get,
      set(value) {
        if (!refuse(this, value)) set.call(this, value);
      },
      enumerable,
    });
  };
  const owners = new WeakMap();
  const tracked = (target, name) => {
    const { get, set, enumerable } = Object.getOwnPropertyDescriptor(target, name);
    lock(target, name, {
      get() {
        const value = get.call(this);
        owners.set(value, this);
        return value;
      },
      set,
      enumerable,
    });
  };
  const noNamespace = (namespace) => namespace === null || namespace === undefined || namespace === '';
  const attrRefused = (element, attr) => attr instanceof Attr && noNamespace(attr.namespaceURI) && refused(element, attr.name, attr.value);
  const valueRefused = (node, value) => node instanceof Attr && noNamespace(node.namespaceURI) && refused(node.ownerElement, node.name, value);

  guardMethod(Element.prototype, 'setAttribute', (element, name, value) => refused(element, name, value));
  guardMethod(Element.prototype, 'setAttributeNS', (element, namespace, name, value) => noNamespace(namespace) && refused(element, name, value));
  guardMethod(Element.prototype, 'setAttributeNode', attrRefused);
  guardMethod(Element.prototype, 'setAttributeNodeNS', attrRefused);
  tracked(Element.prototype, 'attributes');
  guardMethod(NamedNodeMap.prototype, 'setNamedItem', (map, attr) => attrRefused(owners.get(map), attr));
  guardMethod(NamedNodeMap.prototype, 'setNamedItemNS', (map, attr) => attrRefused(owners.get(map), attr));
  guardSetter(Attr.prototype, 'value', valueRefused);
  guardSetter(Node.prototype, 'nodeValue', valueRefused);
  guardSetter(Node.prototype, 'textContent', valueRefused);
  guardSetter(HTMLLinkElement.prototype, 'rel', (link, value) => isHint(value));
  guardSetter(HTMLScriptElement.prototype, 'type', (script, value) => isRules(value));
  const relList = Object.getOwnPropertyDescriptor(HTMLLinkElement.prototype, 'relList');
  lock(HTMLLinkElement.prototype, 'relList', {
    get() {
      const list = relList.get.call(this);
      owners.set(list, this);
      return list;
    },
    set(value) {
      if (!isHint(value)) relList.set.call(this, value);
    },
    enumerable: relList.enumerable,
  });
  const ofLink = (list) => owners.get(list) instanceof HTMLLinkElement;
  guardMethod(DOMTokenList.prototype, 'add', (list, ...tokens) => ofLink(list) && tokens.some(isHint));
  guardMethod(DOMTokenList.prototype, 'toggle', (list, token, force) => ofLink(list) && force !== false && isHint(token));
  guardMethod(DOMTokenList.prototype, 'replace', (list, token, replacement) => ofLink(list) && isHint(replacement));
  guardSetter(DOMTokenList.prototype, 'value', (list, value) => ofLink(list) && isHint(value));

  // Frame windows would bring unguarded DOM functions.
  const createElement = Document.prototype.createElement;
  const htmlNamespace = createElement.call(document, 'div').namespaceURI;
  lock(Document.prototype, 'createElement', {
    value(name, options) {
      return createElement.call(this, isFrame(name) ? `x-${lower(name)}` : name, options);
    },
    writable: false,
    enumerable: true,
  });
  const createElementNS = Document.prototype.createElementNS;
  lock(Document.prototype, 'createElementNS', {
    value(namespace, name, options) {
      const local = String(name).split(':').pop();
      return createElementNS.call(this, namespace, namespace === htmlNamespace && isFrame(local) ? `x-${lower(local)}` : name, options);
    },
    writable: false,
    enumerable: true,
  });

  // These bypass the policy or feed it fragments it cannot judge.
  guardMethod(Document.prototype, 'write', () => true);
  guardMethod(Document.prototype, 'writeln', () => true);
  guardMethod(Document.prototype, 'execCommand', (document, command) => lower(command) === 'inserthtml');
  delete window.XSLTProcessor;
})();
