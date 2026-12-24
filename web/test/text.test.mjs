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
