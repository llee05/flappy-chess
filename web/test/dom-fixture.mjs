import { readFile, readdir } from 'node:fs/promises';
import vm from 'node:vm';

// Minimal DOM boundary for executing the real presentation scripts without a browser.
export function fixture() {
  class Element {
    _hidden = false;
    get hidden() { return this._hidden; }
    set hidden(value) { this._hidden = Boolean(value); }
    disabled = false; value = ''; textContent = ''; dataset = {}; options = [];
    attributes = new Map(); listeners = new Map(); children = []; classes = new Set();
    classList = {
      add: name => this.classes.add(name), remove: name => this.classes.delete(name),
      toggle: (name, on) => { if (on) this.classes.add(name); else this.classes.delete(name); }
    };
    addEventListener(name, callback) {
      const callbacks = this.listeners.get(name) || [];
      callbacks.push(callback); this.listeners.set(name, callbacks);
    }
    dispatchEvent(event) { for (const callback of this.listeners.get(event.type) || []) callback(event); }
    setAttribute(name, value) { this.attributes.set(name, value); }
    getAttribute(name) { return this.attributes.get(name) ?? null; }
    removeAttribute(name) { this.attributes.delete(name); }
    append(child) { this.children.push(child); }
    focus() {}
    setPointerCapture() {}
    querySelector(selector) { return this.parts?.[selector]; }
    querySelectorAll() { return this.children; }
  }
  const elements = new Map();
  const byId = id => { if (!elements.has(id)) elements.set(id, new Element()); return elements.get(id); };
  const holds = [], actions = [], writes = [];
  const window = new Element();
  const document = new Element();
  Object.assign(document, { body: new Element(), getElementById: byId,
    createElement: () => new Element(), querySelectorAll: selector => selector === '[data-hold]' ? holds : actions });
  const storage = new Map();
  const localStorage = { getItem: key => storage.get(key) ?? null,
    setItem(key, value) { writes.push([key, value]); storage.set(key, value); } };
  const media = { matches: true, addEventListener() {} };
  return { byId, window, document, holds, actions, writes, storage, media,
    button(key, hold = false) {
      const button = new Element(); button.dataset[hold ? 'hold' : 'key'] = key;
      (hold ? holds : actions).push(button); return button;
    },
    async run(name, globals = {}) {
      const source = await readFile(new URL('../src/main/webapp/' + name, import.meta.url), 'utf8');
      vm.runInNewContext(source, { window, document, localStorage, matchMedia: () => media,
        Event: class { constructor(type) { this.type = type; } }, ...globals });
    }
  };
}

// The real catalog (assets/content) and text.js, for scripts that read player-facing text.
export async function contentText() {
  const catalog = await loadCatalog();
  const window = { FLAPPY_CONTENT: catalog };
  const source = await readFile(new URL('../src/main/webapp/text.js', import.meta.url), 'utf8');
  vm.runInNewContext(source, { window, document: { querySelectorAll: () => [] },
    console: { warn(message) { throw new Error(message); } } });
  return window.FlappyText;
}

// The generated content.js, read from the same restricted key=value catalog files.
export async function loadCatalog() {
  const directory = new URL('../../assets/content/', import.meta.url);
  const catalog = {};
  for (const file of (await readdir(directory)).filter(name => name.endsWith('.properties'))) {
    const entries = catalog[file.slice(0, -'.properties'.length)] = {};
    for (const line of (await readFile(new URL(file, directory), 'utf8')).split('\n')) {
      const match = /^([A-Za-z0-9_.-]+)=(.*)$/.exec(line);
      if (match) entries[match[1]] = match[2].replace(/\\(n|\\)/g, (_, escaped) => escaped === 'n' ? '\n' : '\\');
    }
  }
  return catalog;
}
