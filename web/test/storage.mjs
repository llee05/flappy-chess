import assert from 'node:assert/strict';
import { sleep } from './browser.mjs';

const PREF = 'pref:flappy-chess:flappy-chess-settings:';
const BEST = (drill, side) => `${PREF}flight-school.v1.${drill}.${side}.millisl`;

// Browser storage conditions, applied before any page script runs. Denied storage is how Chromium
// reports blocked site data: reading window.localStorage itself throws a SecurityError.
const conditions = {
  denied: `for (const name of ['localStorage', 'sessionStorage']) Object.defineProperty(window, name, { configurable: true,
    get() { throw new DOMException("Failed to read the '" + name + "' property from 'Window': Access is denied for this document.", 'SecurityError'); } });`,
  missing: `for (const name of ['localStorage', 'sessionStorage']) Object.defineProperty(window, name, { configurable: true, value: null });`,
  throwing: `for (const name of ['getItem', 'setItem', 'removeItem', 'key', 'clear']) {
    Storage.prototype[name] = function () { throw new DOMException('The quota has been exceeded.', 'QuotaExceededError'); }; }`
};

/** The lobby opens, a local match plays with chosen settings, and Flight School starts. */
async function playable(page, label) {
  const { evaluate, press, until } = page;
  await until(() => evaluate("['play', 'tutorial', 'solo', 'host'].every(id => document.getElementById(id)?.disabled === false)"),
    `opening the lobby with ${label}`);
  assert.equal(await evaluate("document.getElementById('progress-medals-body').children.length"), 5, `${label}: progress renders`);
  assert.equal(await evaluate("document.getElementById('progress-panel').dataset.equipped"), 'CLASSIC');
  assert.deepEqual(await evaluate("window.FlappySettings.read()"), { minutes: 5, increment: 0 }, `${label}: default time control`);
  assert.equal(await evaluate("document.getElementById('onboarding').dataset.visitor"), 'new');
  const sound = () => evaluate("document.getElementById('lobby-sound').getAttribute('aria-pressed')");
  const before = await sound();
  await evaluate("document.getElementById('lobby-sound').click()");
  assert.notEqual(await sound(), before, `${label}: the sound control still works`);
  await evaluate("document.getElementById('lobby-sound').click()");
  await evaluate("document.getElementById('match-minutes').value = '10'; document.getElementById('match-increment').value = '5'; document.getElementById('match-increment').dispatchEvent(new Event('change'))");
  await evaluate("document.getElementById('play').click()");
  await until(() => evaluate("document.body.dataset.game === 'ready'"), `starting a match with ${label}`);
  assert.equal(await evaluate("document.body.dataset.timeControl"), '10+5', `${label}: settings apply without being saved`);
  await press('KeyE', 'e', 69);
  await until(() => evaluate("document.getElementById('action-feedback').textContent.startsWith('Picked up')"), `picking up a pawn with ${label}`);
  const muted = await evaluate("document.body.dataset.sound");
  await press('KeyM', 'm', 77);
  await until(() => evaluate(`document.body.dataset.sound !== '${muted}'`), `toggling sound in play with ${label}`);
  await press('KeyM', 'm', 77);
  await press('Escape', 'Escape', 27);
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('tutorial')?.disabled === false"), `leaving the match with ${label}`);
  await evaluate("document.getElementById('tutorial').click()");
  await until(() => evaluate("document.getElementById('lesson-summary').dataset.stage === 'WHITE_FLY'"), `starting Flight School with ${label}`);
  await sleep(300);
}

/** Startup with denied, missing, throwing and corrupted browser storage keeps the game fully playable. */
export async function checkStorage(browser) {
  const page = await browser.page();
  const { send, evaluate, until, press, screenshot } = page;
  for (const [name, source] of Object.entries(conditions)) {
    const { identifier } = await send('Page.addScriptToEvaluateOnNewDocument', { source });
    await send('Page.navigate', { url: browser.url });
    await playable(page, `${name} storage`);
    await screenshot(`storage-${name}-flight-school`);
    await send('Page.removeScriptToEvaluateOnNewDocument', { identifier });
  }

  // Corrupted records, wrong types and one unparseable personal best, beside a valid one.
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'opening the lobby before seeding');
  await evaluate(`(() => {
    localStorage.clear();
    localStorage.setItem('flappy-chess-progress', '{"schema":1,"medals":');
    localStorage.setItem('flappy-chess-skin', '{nope');
    localStorage.setItem('flappy-chess-sound', '[[[');
    localStorage.setItem('flappy-chess-time-control', 'not json');
    localStorage.setItem('flappy-chess-solo', '{"side":7,"chess":{},"flight":null}');
    sessionStorage.setItem('flappy-chess-next-step', 'BOGUS');
    localStorage.setItem(${JSON.stringify(BEST('DASH', 'WHITE'))}, 'garbage');
    localStorage.setItem(${JSON.stringify(BEST('WEIGHT', 'BLACK'))}, '9000');
  })()`);
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('progress-medals-body')?.children.length === 5"), 'rendering corrupted progress');
  const medal = (drill, side) => evaluate(`document.querySelector('#progress-medals-body [data-drill=${drill}] [data-side=${side}]').dataset.medal`);
  assert.equal(await medal('WEIGHT', 'BLACK'), 'SILVER', 'A valid best beside a corrupt one still counts');
  assert.equal(await medal('DASH', 'WHITE'), 'NONE');
  assert.deepEqual(await evaluate("window.FlappySettings.solo()"), { side: 'WHITE', chess: 'PIGEON', flight: 'MEDIUM' }, 'Invalid solo choices keep the defaults');
  await playable(page, 'corrupted storage');
  await screenshot('storage-corrupted-flight-school');
  // Saving a preference (the in-game sound toggle) must not erase the other personal bests.
  assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(BEST('WEIGHT', 'BLACK'))})`), '9000');
  assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(BEST('DASH', 'WHITE'))})`), null, 'The unreadable best is dropped');
  assert.equal(await evaluate(`Object.keys(localStorage).some(key => key.startsWith(${JSON.stringify(PREF)}) && key.endsWith('soundb'))`), true,
    'The sound preference is saved');
  await press('Escape', 'Escape', 27);
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'returning to the lobby');
  await evaluate("localStorage.clear(); sessionStorage.clear()");
  await checkUnwritableNeighbors(page, browser.url);
  await checkUpdatedNeighbor(page, browser.url);
  console.log('Storage checks passed, including unreadable entries, refused writes and neighboring saves.');
}

/** Successful reads and removes with failed writes must never cost an existing record. */
async function checkUnwritableNeighbors(page, url) {
  const { send, evaluate, until, press } = page;
  const best = BEST('WEIGHT', 'BLACK');
  const future = '{"schema":2,"medals":{"DASH.BLACK":"GOLD"},"extra":[7]}';
  await evaluate(`localStorage.setItem(${JSON.stringify(best)}, '9000');
    localStorage.setItem('flappy-chess-progress', ${JSON.stringify(future)})`);
  const { identifier } = await send('Page.addScriptToEvaluateOnNewDocument', {
    source: "Storage.prototype.setItem = () => { throw new DOMException('Storage full', 'QuotaExceededError'); };"
  });
  try {
    await send('Page.navigate', { url });
    await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'opening the quota-limited lobby');
    assert.equal(await evaluate("document.querySelector('#progress-medals-body [data-drill=WEIGHT] [data-side=BLACK]').dataset.medal"), 'SILVER');
    await evaluate("document.getElementById('play').click()");
    await until(() => evaluate("!!document.querySelector('#history-summary')?.dataset.fen"), 'starting with read-only saves');
    const sound = await evaluate("document.body.dataset.sound");
    await press('KeyM', 'm', 77);
    await until(() => evaluate(`document.body.dataset.sound !== '${sound}'`), 'changing sound while writes fail');
    assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(best)})`), '9000', 'A failed flush preserves the neighboring best');
    assert.equal(await evaluate("localStorage.getItem('flappy-chess-progress')"), future);
  } finally {
    await send('Page.removeScriptToEvaluateOnNewDocument', { identifier });
  }
}

/** Another tab may improve a best while this game still holds its earlier preference snapshot. */
async function checkUpdatedNeighbor(page, url) {
  const { send, evaluate, until, press } = page;
  const best = BEST('WEIGHT', 'BLACK');
  const unreadable = BEST('DASH', 'WHITE');
  await send('Page.navigate', { url });
  await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'opening a writable lobby');
  await evaluate(`localStorage.setItem(${JSON.stringify(unreadable)}, '760')`);
  const { identifier } = await send('Page.addScriptToEvaluateOnNewDocument', {
    source: `const originalGet = Storage.prototype.getItem;
      Storage.prototype.getItem = function(key) {
        if (key === ${JSON.stringify(unreadable)}) throw new DOMException('Unreadable record', 'SecurityError');
        return originalGet.call(this, key);
      };`
  });
  try {
    await send('Page.navigate', { url });
    await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'opening with a single unreadable record');
    await evaluate("document.getElementById('play').click()");
    await until(() => evaluate("!!document.querySelector('#history-summary')?.dataset.fen"), 'opening the preference snapshot');
    await evaluate(`localStorage.setItem(${JSON.stringify(best)}, '8000')`);
    const sound = await evaluate("document.body.dataset.sound");
    await press('KeyM', 'm', 77);
    await until(() => evaluate(`document.body.dataset.sound !== '${sound}'`), 'saving beside another tab’s record');
    assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(best)})`), '8000');
    assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(PREF + 'soundb')})`),
      sound === 'on' ? 'false' : 'true', 'The changed preference was also persisted');
  } finally {
    await send('Page.removeScriptToEvaluateOnNewDocument', { identifier });
  }
  await send('Page.navigate', { url });
  await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'restoring access');
  assert.equal(await evaluate(`localStorage.getItem(${JSON.stringify(unreadable)})`), '760');
}
