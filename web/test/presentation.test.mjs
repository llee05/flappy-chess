import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fixture, contentText } from './dom-fixture.mjs';

async function mobile(globals = {}) {
  const dom = fixture();
  for (const id of ['touch-first', 'touch-second']) {
    const pad = dom.byId(id);
    pad.parts = { '.flap': dom.byId(id + '-flap'), '.carry': dom.byId(id + '-carry') };
  }
  const lobby = dom.button('ESCAPE'), sound = dom.button('M'), scoring = dom.button('T'), steering = dom.button('A', true);
  dom.window.FlappyText = await contentText();
  await dom.run('mobile.js', globals);
  return { ...dom, lobby, sound, scoring, steering };
}
const playing = { white: '5:00', black: '5:00', turn: 'WHITE', title: '', instruction: '' };

test('ended result takes precedence over a pending promotion', async () => {
  const { window, byId } = await mobile();
  byId('history-summary').dataset.ended = 'true';
  window.FlappyMobile.present({ ...playing, promotion: true, result: 'Black wins', reason: 'White ran out of time' });
  assert.equal(byId('mobile-dialog').hidden, false);
  assert.equal(byId('mobile-dialog-title').textContent, 'Black wins');
  assert.equal(byId('mobile-dialog-note').textContent, 'White ran out of time');
  assert.equal(byId('mobile-promotion').hidden, true);
  assert.equal(byId('mobile-result').hidden, false);
  assert.equal(byId('touch-first').hidden, true);
});

test('online result note shows only the reason, not the rematch rule or connection status', async () => {
  const { window, byId } = await mobile();
  byId('history-summary').dataset.ended = 'true';
  byId('network-status').textContent = 'You are P2 / guest / Black. A/D or arrows, Space/Up, E/Enter.';
  window.FlappyMobile.present({ ...playing, ownSide: 'BLACK', result: 'Black wins', reason: 'White ran out of time' });
  assert.equal(byId('mobile-dialog-title').textContent, 'Black wins');
  assert.equal(byId('mobile-dialog-note').textContent, 'White ran out of time');
  assert.equal(byId('mobile-result').hidden, false);
});

test('live promotion still offers choices only to its owner', async () => {
  const { window, byId } = await mobile();
  window.FlappyMobile.present({ ...playing, promotion: true, ownSide: 'WHITE' });
  assert.equal(byId('mobile-promotion').hidden, false);
  assert.equal(byId('mobile-dialog-title').textContent, 'Choose promotion');
  window.FlappyMobile.present({ ...playing, promotion: true, ownSide: 'BLACK' });
  assert.equal(byId('mobile-promotion').hidden, true);
  assert.equal(byId('mobile-dialog-note').textContent, 'Your opponent is choosing a piece.');
});

test('Lobby and Sound release held touches before dispatching lifecycle keys', async () => {
  const { window, lobby, sound, steering } = await mobile();
  const events = [];
  window.FlappyMobile.bind((key, down) => events.push([key, down]), () => events.push('release'));
  for (const button of [lobby, sound]) {
    steering.dispatchEvent({ type: 'pointerdown', button: 0, pointerId: 4, preventDefault() {} });
    button.dispatchEvent({ type: 'click' });
    assert.deepEqual(events.splice(0), [['A', true], ['A', false], 'release',
      [button.dataset.key, true], [button.dataset.key, false]]);
  }
});

test('lesson stage and touch instructions are presented during flight and hidden after leaving', async () => {
  const { window, byId } = await mobile();
  window.FlappyMobile.present({ ...playing, tutorial: true, title: 'WHITE: TAKE FLIGHT',
    instruction: 'Hold arrows to steer. Tap Flap to fly up to E2.' });
  assert.equal(byId('mobile-lesson').hidden, false);
  assert.equal(byId('mobile-lesson-title').textContent, 'WHITE: TAKE FLIGHT');
  assert.equal(byId('mobile-lesson-instruction').textContent, 'Hold arrows to steer. Tap Flap to fly up to E2.');
  window.FlappyMobile.present(playing);
  assert.equal(byId('mobile-lesson').hidden, true);
});

test('startup and script download failures expose a visible retry status and disable play', async () => {
  const dom = fixture();
  dom.byId('welcome').hidden = true;
  await dom.run('startup.js');
  dom.window.dispatchEvent({ type: 'error', target: { tagName: 'SCRIPT', src: './game.js' } });
  assert.equal(dom.byId('welcome').hidden, false);
  assert.equal(dom.byId('status').hidden, false);
  assert.match(dom.byId('status').textContent, /could not start.*Refresh/);
  for (const id of ['play', 'tutorial', 'solo', 'matchmake', 'challenge', 'host', 'join']) {
    assert.equal(dom.byId(id).disabled, true);
  }
});

test('unchanged sound sync paints the saved preference once without repeated storage writes', async () => {
  const dom = fixture();
  for (const [id, value] of Object.entries({ 'match-minutes': '5', 'match-increment': '0',
    'solo-side': 'WHITE', 'solo-chess': 'EGG', 'solo-flight': 'NORMAL' })) {
    Object.assign(dom.byId(id), { value, options: [{ value, textContent: value }] });
  }
  dom.storage.set('flappy-chess-sound', 'false');
  await dom.run('settings.js');
  assert.equal(dom.window.FlappySound.enabled(), false);
  for (const id of ['lobby-sound', 'match-sound']) {
    assert.equal(dom.byId(id).attributes.get('aria-pressed'), 'false');
    assert.equal(dom.byId(id).attributes.get('aria-label'), 'Turn sound on');
  }
  const writes = () => dom.writes.filter(([key]) => key === 'flappy-chess-sound').length;
  const initialized = writes();
  for (let i = 0; i < 600; i++) dom.window.FlappySound.sync(false);
  assert.equal(writes(), initialized);
  dom.window.FlappySound.sync(true);
  assert.equal(writes(), initialized + 1);
  assert.equal(dom.byId('match-sound').attributes.get('aria-pressed'), 'true');
  for (let i = 0; i < 600; i++) dom.window.FlappySound.sync(true);
  assert.equal(writes(), initialized + 1);
});


test('drill failures retain the reason and immediate retry while blocking flight pads', async () => {
  const { window, byId } = await mobile();
  window.FlappyMobile.present({ ...playing, tutorial: true, finished: true, ownSide: 'BLACK',
    title: 'TRY AGAIN', instruction: 'The ram hit you. Retry and flap away from its path.',
    next: 'Next drill', retry: 'Retry', flip: 'Flip gravity' });
  assert.equal(byId('mobile-school-actions').hidden, false);
  assert.equal(byId('school-retry').textContent, 'Retry');
  assert.equal(byId('school-next').textContent, 'Next drill');
  assert.equal(byId('school-flip').textContent, 'Flip gravity');
  assert.equal(byId('mobile-dialog').hidden, false);
  assert.equal(byId('mobile-dialog-title').textContent, 'TRY AGAIN');
  assert.match(byId('mobile-dialog-note').textContent, /ram hit you/);
  assert.equal(byId('touch-first').hidden, true);
  assert.equal(byId('touch-second').hidden, true);
  window.FlappyMobile.present({ ...playing, tutorial: true, ownSide: 'BLACK' });
  assert.equal(byId('mobile-dialog').hidden, true);
  assert.equal(byId('touch-first').hidden, false);
  assert.equal(byId('touch-second').hidden, true);
  assert.equal(byId('touch-first').dataset.side, 'BLACK');
  window.FlappyMobile.present(playing);
  assert.equal(byId('mobile-school-actions').hidden, true);
});

test('scored touch runs expose the toggle, live counts, frozen result and one-tap retry path', async () => {
  const { window, byId, scoring, steering } = await mobile();
  const events = [];
  window.FlappyMobile.bind((key, down) => events.push([key, down]), () => events.push('release'));
  const run = { ...playing, tutorial: true, ownSide: 'BLACK', scoring: 'Untimed practice',
    score: 'SCORED RUN\nTIME 4.50s\nCLEAN 1\nMISSED DROPS 0\nBUMPS 0\nBEST --',
    rules: 'The required recovery ram is free.', rulesLabel: 'Scoring rules' };
  window.FlappyMobile.present(run);
  assert.equal(byId('school-scoring').hidden, false);
  assert.equal(byId('school-scoring').textContent, 'Untimed practice');
  assert.match(byId('mobile-school-score').textContent, /TIME 4.50s.*CLEAN 1/);
  assert.equal(byId('mobile-school-rules-text').textContent, run.rules);
  assert.equal(byId('mobile-school-rules-label').textContent, run.rulesLabel);
  events.length = 0;
  steering.dispatchEvent({ type: 'pointerdown', button: 0, pointerId: 4, preventDefault() {} });
  window.FlappyMobile.present({ ...run, score: run.score.replace('4.50', '4.51') });
  assert.deepEqual(events.splice(0), [['A', true]], 'Timer repaint must not release held flight input');
  scoring.dispatchEvent({ type: 'click' });
  assert.deepEqual(events.splice(0), [['A', false], 'release', ['T', true], ['T', false]]);
  window.FlappyMobile.present({ ...run, finished: true, complete: true, instruction: 'Tap Retry to repeat.' });
  assert.equal(byId('mobile-school-score').hidden, true);
  assert.match(byId('mobile-dialog-note').textContent, /Retry.*\nSCORED RUN.*TIME 4.50s/);
  window.FlappyMobile.present(playing);
  assert.equal(byId('school-scoring').hidden, true);
  assert.equal(byId('mobile-school-rules').hidden, true);
  assert.equal(byId('mobile-school-score').hidden, true);
});

test('connection presence reports background tabs, keeps a loading match alive and says goodbye', async () => {
  const dom = fixture();
  dom.window.FlappyText = await contentText();
  const sent = [];
  dom.window.FlappyNetwork = { presence: hidden => sent.push(['presence', hidden]), goodbye: () => sent.push(['bye']) };
  let tick;
  await dom.run('connection.js', { setInterval: callback => { tick = callback; } });
  assert.equal(dom.byId('network-health').attributes.get('aria-label'), 'Connection quality');
  assert.equal(dom.byId('leave-room').attributes.get('aria-label'), 'Leave online match and return to lobby');
  dom.document.hidden = true;
  dom.document.dispatchEvent({ type: 'visibilitychange' });
  tick();
  assert.deepEqual(sent.splice(0), [], 'Nothing is sent outside an open match');
  dom.document.body.dataset.connection = 'open';
  dom.document.dispatchEvent({ type: 'visibilitychange' });
  tick();
  assert.deepEqual(sent.splice(0), [['presence', true], ['presence', true]]);
  dom.document.hidden = false;
  dom.document.dispatchEvent({ type: 'visibilitychange' });
  tick();
  assert.deepEqual(sent.splice(0), [['presence', false], ['presence', false]], 'A loading board keeps reporting');
  dom.document.body.dataset.game = 'ready';
  tick();
  assert.deepEqual(sent.splice(0), [], 'A playing, visible game has its own heartbeat');
  dom.window.dispatchEvent({ type: 'pagehide', persisted: true });
  dom.window.dispatchEvent({ type: 'pagehide', persisted: false });
  assert.deepEqual(sent.splice(0), [['bye']]);
});

test('a dialog that appears under a finger ignores that touch and taps during its guard', async () => {
  let now = 1000;
  const dom = await mobile({ Date: { now: () => now } });
  const dialog = dom.byId('mobile-dialog');
  const press = (id, at) => { now = at; dom.document.dispatchEvent({ type: 'pointerdown', pointerId: id }); };
  const click = (id, at, detail = 1) => {
    now = at;
    const event = { type: 'click', pointerId: id, detail, stopped: false,
      preventDefault() {}, stopImmediatePropagation() { this.stopped = true; } };
    dialog.dispatchEvent(event);
    return !event.stopped;
  };
  dialog.hidden = true;
  press(1, 900);
  dom.byId('history-summary').dataset.ended = 'true';
  now = 1000;
  dom.window.FlappyMobile.present({ ...playing, result: 'White wins', reason: 'Black ran out of time' });
  assert.equal(dialog.hidden, false);
  assert.equal(click(1, 2000), false, 'A finger already down when the dialog appeared');
  press(2, 1100);
  assert.equal(click(2, 1200), false, 'A new tap inside the guard');
  press(3, 1500);
  assert.equal(click(3, 1600), true, 'A deliberate tap after the guard');
  assert.equal(click(undefined, 1050, 0), true, 'Keyboard activation is never guarded');
  now = 5000;
  dom.window.FlappyMobile.present({ ...playing, result: 'White wins', reason: 'Black ran out of time' });
  assert.equal(click(3, 5100), true, 'Staying open does not restart the guard');
});

test('the board accessible name follows keyboard and touch layouts on the same page', async () => {
  let changed;
  const media = { matches: true, addEventListener(type, callback) { changed = callback; } };
  const { byId } = await mobile({ matchMedia: () => media });
  const label = () => byId('canvas').getAttribute('aria-label');
  assert.equal(label(), 'Flappy Chess game board.');
  media.matches = false;
  changed();
  assert.match(label(), /A\/D.*Space.*Enter/);
  media.matches = true;
  changed();
  assert.equal(label(), 'Flappy Chess game board.');
});
