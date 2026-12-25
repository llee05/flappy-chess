import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';

const source = await readFile(new URL('../src/main/webapp/text.js', import.meta.url), 'utf8');

// Runs the real text.js against a catalog shaped like the generated content.js.
function load(catalog, elements = []) {
  const warnings = [];
  const window = { FLAPPY_CONTENT: catalog };
  const document = { querySelectorAll: selector => selector === '[data-text]' ? elements : [] };
  vm.runInNewContext(source, { window, document, console: { warn: message => warnings.push(message) } });
  return { text: window.FlappyText, warnings };
}

const catalog = { lobby: { greeting: 'Room {room} for {who}. {missing} stays.', multi: 'One\nTwo' } };

test('text fills named placeholders and keeps unknown ones', () => {
  const { text } = load(catalog);
  assert.equal(text.get('lobby', 'greeting', { room: 'abc', who: 0 }), 'Room abc for 0. {missing} stays.');
  assert.equal(text.get('lobby', 'multi'), 'One\nTwo');
  assert.equal(text.has('lobby', 'multi'), true);
  assert.equal(text.has('lobby', 'absent'), false);
  assert.equal(text.has('absent', 'multi'), false);
});

test('missing text shows its id and warns once instead of breaking the page', () => {
  const { text, warnings } = load(catalog);
  assert.equal(text.get('lobby', 'absent'), 'lobby:absent');
  assert.equal(text.get('lobby', 'absent'), 'lobby:absent');
  assert.equal(text.get('network', 'gone'), 'network:gone');
  assert.deepEqual(warnings, ['Missing Flappy Chess text: lobby:absent', 'Missing Flappy Chess text: network:gone']);
  assert.equal(load(undefined).text.get('lobby', 'multi'), 'lobby:multi');
});

test('data-text elements are filled on load and when applied again', () => {
  const element = { dataset: { text: 'lobby:multi' }, textContent: '' };
  const { text } = load(catalog, [element]);
  assert.equal(element.textContent, 'One\nTwo');
  const later = { dataset: { text: 'lobby:greeting' }, textContent: 'old' };
  text.apply({ querySelectorAll: () => [later] });
  assert.equal(later.textContent, 'Room {room} for {who}. {missing} stays.');
});

test('lobby status lines name the lobby buttons as they are labelled', async () => {
  const { contentText } = await import('./dom-fixture.mjs');
  const text = await contentText();
  const html = await readFile(new URL('../src/main/webapp/index.html', import.meta.url), 'utf8');
  const label = id => html.match(new RegExp(`id="${id}"[^>]*><span class="mode-label">([^<]+)</span>`))[1];
  assert.equal(label('matchmake'), 'Play');
  const timeout = text.get('lobby', 'status.searchTimeout');
  assert.match(timeout, new RegExp(`\\b${label('matchmake')}\\b`), 'The search timeout points to the Play button');
  assert.match(timeout, new RegExp(label('challenge'), 'i'), 'and to Challenge a friend');
  for (const [namespace, key] of [['lobby', 'status.searchTimeout'], ['lobby', 'status.searchCancelled'],
    ['lobby', 'search.title'], ['lobby', 'search.note'], ['lobby', 'status.ready.new'], ['lobby', 'status.ready.returning']]) {
    assert.doesNotMatch(text.get(namespace, key), /Find Random Match|matchmaking queue/i, `${namespace}:${key}`);
  }
  // Returning players have finished the lesson; only first-time players are pointed to Flight School.
  assert.match(text.get('lobby', 'status.ready.new'), /Flight School/);
  assert.doesNotMatch(text.get('lobby', 'status.ready.returning'), /Flight School/);
});
