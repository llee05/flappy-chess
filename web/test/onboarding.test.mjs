import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';

const webapp = name => readFile(new URL('../src/main/webapp/' + name, import.meta.url), 'utf8');
const [textSource, onboardingSource] = await Promise.all([webapp('text.js'), webapp('onboarding.js')]);

// The catalog as BuildWeb writes it into content.js, from the restricted .properties format.
const namespace = async name => Object.fromEntries((await readFile(new URL(`../../assets/content/${name}.properties`, import.meta.url), 'utf8'))
  .split('\n').filter(line => line && !line.startsWith('#'))
  .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1).replace(/\\n/g, '\n')]));
const catalog = { onboarding: await namespace('onboarding'), 'flight-school': await namespace('flight-school') };

class Element {
  constructor(id) { this.id = id; this.dataset = {}; this.listeners = new Map(); this.textContent = ''; this.value = ''; this.disabled = false; }
  addEventListener(type, callback) { this.listeners.set(type, [...(this.listeners.get(type) || []), callback]); }
  dispatchEvent(event) { for (const callback of this.listeners.get(event.type) || []) callback(event); }
  click() { if (!this.disabled) this.dispatchEvent({ type: 'click' }); }
  focus() { this.focused = true; }
}

/** Loads text.js and onboarding.js as the lobby page does, with storage that survives a "reload". */
function lobby({ progress, session = new Map(), coarse = false, tutorialReady = false, brokenStorage = false } = {}) {
  const elements = new Map();
  const byId = id => { if (!elements.has(id)) elements.set(id, new Element(id)); return elements.get(id); };
  const writes = [], observers = [], challenge = [];
  byId('tutorial').disabled = !tutorialReady;
  for (const [id, value] of [['solo-side', 'BLACK'], ['solo-chess', 'PIGEON'], ['solo-flight', 'MEDIUM']]) byId(id).value = value;
  const local = new Map(progress === undefined ? [] : [['flappy-chess-progress', progress]]);
  const storage = map => ({
    getItem(key) { if (brokenStorage) throw new Error('blocked'); return map.get(key) ?? null; },
    setItem(key, value) { if (brokenStorage) throw new Error('blocked'); writes.push(key); map.set(key, String(value)); },
    removeItem(key) { if (brokenStorage) throw new Error('blocked'); map.delete(key); }
  });
  const window = new Element('window');
  window.FLAPPY_CONTENT = catalog;
  window.setLobbyChallengeOpen = open => challenge.push(open);
  const document = { getElementById: byId, querySelectorAll: () => [] };
  const context = {
    window, document, console, localStorage: storage(local), sessionStorage: storage(session),
    matchMedia: query => ({ matches: coarse && query === '(pointer: coarse)' }),
    CustomEvent: class { constructor(type) { this.type = type; } },
    MutationObserver: class {
      constructor(callback) { observers.push(callback); }
      observe(target, options) { assert.equal(JSON.stringify(options.attributeFilter), '["disabled"]'); assert.equal(target, byId('tutorial')); }
    }
  };
  vm.runInNewContext(textSource, context);
  vm.runInNewContext(onboardingSource, context);
  const starts = [];
  byId('level-panel').addEventListener('flappy-solo-start', () => starts.push({
    side: byId('solo-side').value, chess: byId('solo-chess').value, flight: byId('solo-flight').value }));
  return {
    byId, window, writes, starts, challenge, session,
    ready(value = true) { byId('tutorial').disabled = !value; for (const callback of observers) callback([]); }
  };
}

test('a fresh profile is recommended Flight School, with keyboard help from the shared controls text', () => {
  const page = lobby();
  assert.equal(page.byId('onboarding').dataset.visitor, 'new');
  assert.equal(page.window.FlappyOnboarding.firstVisit(), true);
  assert.equal(page.byId('onboarding-controls').dataset.input, 'keyboard');
  assert.equal(page.byId('onboarding-controls').textContent, [catalog.onboarding['controls.keyboard'],
    catalog['flight-school']['controls.white'], catalog['flight-school']['controls.black']].join('\n'));
  assert.deepEqual(page.writes, [], 'Reading the recommendation never writes storage');
});

test('returning players who finished the pawn lesson get no recommendation', () => {
  const page = lobby({ progress: '{"schema":1,"medals":{},"achievements":["FIRST_MEDAL","FIRST_FLIGHT"]}' });
  assert.equal(page.byId('onboarding').dataset.visitor, 'returning');
  assert.equal(page.window.FlappyOnboarding.firstVisit(), false);
});

test('records without FIRST_FLIGHT, corrupt records and blocked storage still recommend the lesson', () => {
  for (const progress of ['{"schema":1,"achievements":["FIRST_MEDAL"]}', '{"schema":2}', '{"achievements":"FIRST_FLIGHT"}', 'not json', 'null']) {
    assert.equal(lobby({ progress }).byId('onboarding').dataset.visitor, 'new', progress);
  }
  assert.equal(lobby({ brokenStorage: true }).byId('onboarding').dataset.visitor, 'new');
});

test('the welcome and progress panels agree on graduation for legacy, invalid and future records', () => {
  for (const schema of [undefined, null, 0, -1, 1.5, '1', 1, 2]) {
    const progress = JSON.stringify({ schema, achievements: ['FIRST_FLIGHT'] });
    const page = lobby({ progress });
    assert.equal(page.byId('onboarding').dataset.visitor, [1, 2].includes(schema) ? 'returning' : 'new', progress);
    assert.deepEqual(page.writes, []);
  }
});

test('control help follows touch and keyboard input', () => {
  const page = lobby({ coarse: true });
  const help = page.byId('onboarding-controls');
  assert.equal(help.dataset.input, 'touch');
  assert.equal(help.textContent, catalog.onboarding['controls.touch'] + '\n' + catalog['flight-school']['controls.touch']);
  page.window.dispatchEvent({ type: 'keydown' });
  assert.equal(help.dataset.input, 'keyboard');
  page.window.dispatchEvent({ type: 'pointerdown', pointerType: 'mouse' });
  assert.equal(help.dataset.input, 'keyboard');
  page.window.dispatchEvent({ type: 'pointerdown', pointerType: 'touch' });
  assert.equal(help.dataset.input, 'touch');
});

test('lesson buttons are ready exactly when Flight School is, and Start uses the Flight School button', () => {
  const page = lobby();
  assert.equal(page.byId('onboarding-start').disabled, true);
  assert.equal(page.byId('onboarding-moves').disabled, true);
  page.ready();
  assert.equal(page.byId('onboarding-start').disabled, false);
  assert.equal(page.byId('onboarding-moves').disabled, false);
  let tutorials = 0;
  page.byId('tutorial').addEventListener('click', () => tutorials++);
  page.byId('onboarding-start').click();
  assert.equal(tutorials, 1);
  page.ready(false);
  assert.equal(page.byId('onboarding-start').disabled, true);
});

test('a finished lesson\'s computer step starts an easy solo match after the lobby reloads, without saving it', () => {
  const session = new Map();
  lobby({ session }).window.FlappyOnboarding.request('COMPUTER');
  const page = lobby({ session });
  assert.deepEqual(page.starts, [], 'Waits until the game can start');
  page.ready();
  assert.deepEqual(page.starts, [{ side: 'WHITE', chess: 'EGG', flight: 'EASY' }]);
  page.ready();
  assert.equal(page.starts.length, 1, 'A step runs once');
  assert.equal(session.size, 0);
  assert.deepEqual(page.writes, [], 'Solo preferences are not saved');
  assert.deepEqual(lobby({ session, tutorialReady: true }).starts, [], 'Ordinary visits start nothing');
});

test('the friend step opens the room panel with Create a room focused', () => {
  const session = new Map();
  lobby({ session }).window.FlappyOnboarding.request('FRIEND');
  const page = lobby({ session, tutorialReady: true });
  assert.deepEqual(page.challenge, [true]);
  assert.equal(page.byId('host').focused, true);
  assert.deepEqual(page.starts, []);
});

test('unknown steps and unavailable session storage leave the lobby as it is', () => {
  const session = new Map([['flappy-chess-next-step', 'TOURNAMENT']]);
  const page = lobby({ session, tutorialReady: true });
  assert.deepEqual([page.starts, page.challenge, session.size], [[], [], 0]);
  const blocked = lobby({ brokenStorage: true, tutorialReady: true });
  blocked.window.FlappyOnboarding.request('COMPUTER');
  assert.deepEqual(blocked.starts, []);
});

test('the touch completion dialog gains hidden computer and friend steps routed as game keys', async () => {
  const { fixture, contentText } = await import('./dom-fixture.mjs');
  const dom = fixture();
  // The whole catalog: mobile.js also reads the mobile namespace when it installs.
  dom.window.FlappyText = await contentText();
  for (const id of ['touch-first', 'touch-second']) dom.byId(id).parts = { '.flap': dom.byId(id + '-flap'), '.carry': dom.byId(id + '-carry') };
  await dom.run('mobile.js');
  const steps = dom.byId('mobile-complete').children;
  assert.deepEqual(steps.map(step => [step.dataset.key, step.dataset.nextStep, step.textContent, step.hidden]), [
    ['C', 'computer', catalog.onboarding['next.computer.touch'], true],
    ['I', 'friend', catalog.onboarding['next.friend.touch'], true]]);
});
