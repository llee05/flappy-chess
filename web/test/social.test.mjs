import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';
import { loadCatalog } from './dom-fixture.mjs';

const webapp = new URL('../src/main/webapp/', import.meta.url);
const sources = await Promise.all(['text.js', 'social.js'].map(name => readFile(new URL(name, webapp), 'utf8')));
const catalog = await loadCatalog();
const lobby = catalog.lobby;
const room = 'flappychess-' + 'd'.repeat(32);

// Runs the real text.js and social.js against a small DOM boundary.
function socialPage({ navigator = {}, mobile = false } = {}) {
  const elements = new Map();
  const element = id => {
    if (!elements.has(id)) {
      const classes = new Set();
      const attributes = new Map();
      elements.set(id, {
        id, hidden: id === 'result-share' || id === 'result-share-text', value: '', textContent: '', dataset: {},
        listeners: new Map(), focused: 0, selected: 0, attributes, classes,
        classList: { toggle: (name, on) => on ? classes.add(name) : classes.delete(name), contains: name => classes.has(name) },
        addEventListener(name, callback) { this.listeners.set(name, callback); },
        setAttribute(name, value) { attributes.set(name, value); }, removeAttribute(name) { attributes.delete(name); },
        querySelector: selector => element('mobile-result ' + selector),
        focus() { this.focused++; }, select() { this.selected++; }
      });
    }
    return elements.get(id);
  };
  const bodyClasses = new Set(mobile ? ['mobile'] : []);
  const window = { FLAPPY_CONTENT: catalog };
  const context = vm.createContext({
    window, navigator, URL, console,
    location: { href: `https://example.test/flappy-chess/?ref=x#room=${room}` },
    document: { body: { dataset: {}, classList: { contains: name => bodyClasses.has(name) } },
      getElementById: element, querySelectorAll: () => [] }
  });
  for (const source of sources) vm.runInContext(source, context);
  context.FlappyText = window.FlappyText;
  return { social: window.FlappySocial, element, body: context.document.body };
}

const finished = (overrides = {}) => ({ ended: true, review: false, mode: 'LOCAL', round: 1, outcome: 'White wins',
  reason: 'Checkmate', moves: 24, score: 'P1 1-0 P2', shareScore: 'P1 1-0 P2', line: 'Moves 24 · Score P1 1-0 P2',
  online: false, own: 'NONE', other: 'NONE', ownLabel: '', otherLabel: '', ...overrides });
const plain = value => JSON.parse(JSON.stringify(value));

for (const [mode, shareScore] of [['LOCAL', 'P1 1-0 P2'], ['SOLO', 'me 1-0 computer'], ['ONLINE', 'me 0.5-0.5 opponent']]) {
  test(`${mode} result text names the outcome, reason, moves and score without any room id`, () => {
    const { social } = socialPage();
    social.describe(finished({ mode, shareScore }));
    const payload = plain(social.resultPayload());
    const expected = lobby['share.result.text'].replace('{mode}', lobby[`share.result.mode.${mode}`])
      .replace('{outcome}', 'White wins').replace('{reason}', 'Checkmate').replace('{moves}', '24').replace('{score}', shareScore);
    assert.deepEqual(payload, { title: lobby['share.result.title'], text: expected, url: 'https://example.test/flappy-chess/' });
    assert.doesNotMatch(JSON.stringify(payload), /flappychess-|room=|ref=/);
  });
}

test('sharing a result uses the native share sheet and confirms it', async () => {
  const shared = [];
  const { social, element } = socialPage({ navigator: { share: async payload => { shared.push(payload); } } });
  social.describe(finished());
  assert.equal(await social.shareResult(), 'shared');
  assert.equal(shared.length, 1);
  assert.equal(element('share-feedback').textContent, lobby['share.result.shared']);
});

test('without a share sheet a result is copied with its link', async () => {
  const copied = [];
  const { social, element } = socialPage({ navigator: { clipboard: { writeText: async value => { copied.push(value); } } } });
  social.describe(finished());
  assert.equal(await social.shareResult(), 'copied');
  const payload = social.resultPayload();
  assert.deepEqual(copied, [`${payload.text}\n${payload.url}`]);
  assert.equal(element('share-feedback').textContent, lobby['share.result.copied']);
});

test('without share or clipboard permission the result text is shown selected', async () => {
  const { social, element } = socialPage({ navigator: { clipboard: { writeText: async () => { throw new Error('denied'); } } } });
  social.describe(finished());
  assert.equal(await social.shareResult(), 'manual');
  const field = element('result-share-text');
  assert.equal(field.hidden, false);
  assert.equal(field.selected, 1);
  assert.equal(field.value, `${social.resultPayload().text} https://example.test/flappy-chess/`);
  assert.equal(element('share-feedback').textContent, lobby['share.result.manual']);
});

test('the result bar appears only for a finished, unreviewed round', () => {
  const { social, element, body } = socialPage();
  social.describe({ ended: false });
  assert.equal(element('result-share').hidden, true);
  assert.equal(body.dataset.result, undefined);
  social.describe(finished({ mode: 'SOLO' }));
  assert.equal(element('result-share').hidden, false);
  assert.equal(body.dataset.result, 'solo');
  social.describe(finished({ mode: 'SOLO', review: true }));
  assert.equal(element('result-share').hidden, true, 'Reviewing the board hides the bar');
  social.describe({ ended: false });
  assert.equal(element('result-share').hidden, true);
  assert.equal(body.dataset.result, undefined);
});

test('touch layouts keep result actions in the dialog and show only share feedback outside it', async () => {
  const { social, element } = socialPage({ mobile: true, navigator: { share: async () => {} } });
  social.describe(finished());
  assert.equal(element('result-share').hidden, true);
  assert.equal(element('mobile-result-summary').textContent, 'Moves 24 · Score P1 1-0 P2');
  await social.shareResult();
  assert.equal(element('result-share').hidden, false);
  assert.equal(element('share-feedback').textContent, lobby['share.result.shared']);
});

test('online summaries show both rematch choices and mark the chosen buttons', () => {
  const { social, element } = socialPage({ mobile: true });
  social.describe(finished({ mode: 'ONLINE', online: true, own: 'SWAP', other: 'AGAIN', score: 'YOU 0-1 OPP',
    line: 'Moves 24 · Score YOU 0-1 OPP', ownLabel: 'YOU: SWAP COLORS', otherLabel: 'OPPONENT: PLAY AGAIN' }));
  assert.equal(element('mobile-result-summary').textContent, 'Moves 24 · Score YOU 0-1 OPP\nYOU: SWAP COLORS · OPPONENT: PLAY AGAIN');
  const again = element('mobile-result [data-key="R"]'), swap = element('mobile-result [data-key="X"]');
  assert.equal(swap.classes.has('chosen'), true);
  assert.equal(swap.attributes.get('aria-pressed'), 'true');
  assert.equal(again.classes.has('chosen'), false);
  assert.equal(again.classes.has('requested'), true, 'The opponent choice is marked too');
  assert.equal(again.attributes.get('aria-pressed'), 'false');
});

test('a new round clears earlier share feedback', async () => {
  const { social, element } = socialPage({ navigator: { share: async () => {} } });
  social.describe(finished());
  await social.shareResult();
  social.describe({ ended: false });
  social.describe(finished({ round: 2 }));
  assert.equal(element('share-feedback').textContent, '');
  assert.equal(element('result-share').dataset.feedback, 'false');
});

test('saving a PGN goes through the bound game export and reports it', () => {
  const { social, element } = socialPage();
  let exports = 0;
  social.bind(() => { exports++; return lobby['share.result.saved']; });
  social.savePgn();
  assert.equal(exports, 0, 'Nothing is exported before a result');
  social.describe(finished());
  social.savePgn();
  assert.equal(exports, 1);
  assert.equal(element('share-feedback').textContent, lobby['share.result.saved']);
});
