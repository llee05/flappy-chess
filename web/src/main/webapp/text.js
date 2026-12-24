// Player-facing text for lobby scripts, from the generated content.js catalog (assets/content).
(() => {
  'use strict';
  const catalog = window.FLAPPY_CONTENT || {};
  const warned = new Set();
  const has = (namespace, key) => typeof catalog[namespace]?.[key] === 'string';
  // Missing text shows its id instead of breaking the page; tests check that every referenced key exists.
  const get = (namespace, key, params = {}) => {
    if (!has(namespace, key)) {
      const id = `${namespace}:${key}`;
      if (!warned.has(id) && typeof console !== 'undefined') console.warn(`Missing Flappy Chess text: ${id}`);
      warned.add(id);
      return id;
    }
    return catalog[namespace][key].replace(/\{(\w+)\}/g,
      (placeholder, name) => Object.prototype.hasOwnProperty.call(params, name) ? String(params[name]) : placeholder);
  };
  // Fills each element whose data-text attribute names a namespace and key, separated by a colon.
  const apply = (root = document) => {
    for (const element of root.querySelectorAll('[data-text]')) {
      const separator = element.dataset.text.indexOf(':');
      const value = get(element.dataset.text.slice(0, separator), element.dataset.text.slice(separator + 1));
      if (element.textContent !== value) element.textContent = value;
    }
  };
  window.FlappyText = { get, has, apply };
  apply();
})();
