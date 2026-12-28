import assert from 'node:assert/strict';
import { withBrowser, sleep } from './browser.mjs';
import { checkHistory } from './history.mjs';
import { checkSolo } from './solo.mjs';
import { checkProgress } from './progress.mjs';
import { checkStorage } from './storage.mjs';
import { checkMobile } from './mobile.mjs';
import { desktopBirdY, flyToRank } from './flight.mjs';
import { checkOnboarding } from './flight.mjs';

await withBrowser(async browser => {
  const page = await browser.page();
  const { send, evaluate, key, press, screenshot, until } = page;
  const flyWhite = (top, bottom, label) => flyToRank(page, { birdY: () => desktopBirdY(page, true),
    flap: () => press('Space', ' ', 32), white: true, top, bottom, label });
  const flyBlack = (top, bottom, label) => flyToRank(page, { birdY: () => desktopBirdY(page, false),
    flap: () => press('ArrowUp', 'ArrowUp', 38), white: false, top, bottom, label });
  const birdX = (releaseFocus = false) => evaluate(`new Promise(resolve => requestAnimationFrame(() => {
    ${releaseFocus ? "window.dispatchEvent(new Event('blur'));" : ''}
    const canvas = document.getElementById('canvas');
    const context = new OffscreenCanvas(canvas.width, canvas.height).getContext('2d');
    context.drawImage(canvas, 0, 0);
    const scale = Math.min(canvas.width / 1600, canvas.height / 800);
    const boardLeft = Math.round((canvas.width - 1600 * scale) / 2 + 400 * scale);
    const boardWidth = Math.round(800 * scale);
    const pixels = context.getImageData(boardLeft, 0, boardWidth, canvas.height).data;
    let total = 0, count = 0;
    for (let i = 0; i < pixels.length; i += 4) {
      if (pixels[i] === 255 && pixels[i + 1] === 229 && pixels[i + 2] === 161) {
        total += (i / 4) % boardWidth + boardLeft;
        count++;
      }
    }
    resolve(count ? total / count : null);
  }))`);
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'loading the compiled game');
  await screenshot('welcome');
  assert.deepEqual(await evaluate("window.FlappySettings.read()"), { minutes: 5, increment: 0 });
  assert.equal(await evaluate("document.getElementById('lobby-sound').getAttribute('aria-pressed')"), 'true');
  await evaluate("document.getElementById('lobby-sound').click()");
  assert.equal(await evaluate("document.getElementById('lobby-sound').getAttribute('aria-pressed')"), 'false');
  assert.equal(await evaluate("localStorage.getItem('flappy-chess-sound')"), 'false');
  await evaluate("document.getElementById('lobby-sound').click()");
  assert.equal(await evaluate("document.getElementById('lobby-sound').getAttribute('aria-pressed')"), 'true');
  await evaluate("document.getElementById('match-minutes').value = '10'; document.getElementById('match-increment').value = '5'; document.getElementById('match-increment').dispatchEvent(new Event('change'))");
  await evaluate("document.getElementById('play').click()");
  await until(() => evaluate("document.body.dataset.game === 'ready'"), 'creating the game');
  assert.equal(await evaluate("document.body.dataset.timeControl"), '10+5');
  await evaluate("(() => { window.effectPlays = 0; for (const sound of Howler._howls) sound.on('play', () => window.effectPlays++); })()");
  // Exercise chesslib legal-target generation and a carried pawn in the browser.
  await press('KeyE', 'e', 69);
  await until(() => evaluate("document.getElementById('action-feedback').textContent.startsWith('Picked up')"), 'showing pickup feedback');
  await until(() => evaluate('window.effectPlays > 0'), 'playing a sound effect');
  await flyWhite(500, 600, 'flying the carried pawn to e3');
  await press('KeyE', 'e', 69);
  await screenshot('gameplay');
  await until(() => evaluate("Howler._howls.length === 10 && Howler._howls.every(sound => sound.state() === 'loaded')"), 'decoding all sound assets');
  assert.equal(await evaluate('Howler.ctx.state'), 'running', 'Sound must unlock on keyboard input');
  await press('KeyM', 'm', 77);
  await until(() => evaluate("document.body.dataset.sound === 'off' && document.getElementById('lobby-sound').getAttribute('aria-pressed') === 'false'"), 'muting sound with M');
  await press('KeyM', 'm', 77);
  await until(() => evaluate("document.body.dataset.sound === 'on' && document.getElementById('lobby-sound').getAttribute('aria-pressed') === 'true'"), 'restoring sound with M');
  assert.deepEqual(await evaluate("[document.getElementById('canvas').width, document.getElementById('canvas').height]"), [1200, 800]);
  // Movement expectations are model-space distances. The 1600-wide HUD is
  // fitted into this 1200-wide canvas, so compare against their rendered size.
  const horizontalScale = await evaluate("Math.min(document.getElementById('canvas').width / 1600, document.getElementById('canvas').height / 800)");
  await evaluate("document.addEventListener('keydown', e => { window.arrowCaught = e.defaultPrevented; }, { once: true })");
  await press('ArrowUp', 'ArrowUp', 38);
  assert.equal(await evaluate('window.arrowCaught'), true, 'Arrow keys must not scroll the page');
  const initialX = await birdX();
  assert.notEqual(initialX, null, 'Expected the gold bird on the rendered board');
  await key('keyDown', 'KeyD', 'd', 68);
  await sleep(300);
  const movingX = await birdX(true);
  assert(movingX > initialX + 25 * horizontalScale, 'A held movement key must move the bird');
  await sleep(1200);
  const releasedX = await birdX();
  await screenshot('focus-release');
  assert(releasedX > movingX + 35 * horizontalScale && releasedX < movingX + 85 * horizontalScale,
    `Focus loss must release movement and let the bird coast to rest: moving=${movingX}, released=${releasedX}`);
  await press('KeyD', 'd', 68);
  for (const [name, width, height] of [['small', 600, 400], ['wide', 1600, 900]]) {
    await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false });
    await until(() => evaluate("(() => { const canvas = document.getElementById('canvas'), rect = canvas.getBoundingClientRect(); return canvas.width === Math.round(rect.width) && canvas.height === Math.round(rect.height); })()"), 'resizing the canvas to its responsive layout');
    await screenshot(name);
  }
  assert.equal(await evaluate("document.getElementById('canvas').getContext('webgl').getError()"), 0, 'Expected no WebGL error');
  await press('Escape', 'Escape', 27);
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'returning to the welcome screen');
  await evaluate("document.getElementById('tutorial').click()");
  await until(() => evaluate("document.getElementById('lesson-summary').dataset.stage === 'WHITE_FLY'"), 'starting Flight School');
  assert.equal(await evaluate("document.body.dataset.mode"), 'tutorial');
  assert.equal(await evaluate("document.body.dataset.timeControl"), 'UNTIMED');
  assert.match(await evaluate("document.getElementById('lesson-summary').textContent"), /SPACE/);
  await screenshot('flight-school');
  const stage = expected => until(() => evaluate(`document.getElementById('lesson-summary').dataset.stage === '${expected}'`), `lesson: ${expected}`);
  // Fly using real keyboard input and the normal fixed-step physics. Align horizontally
  // at the boundary, then use two separate flaps to reach and deliver each pawn.
  await key('keyDown', 'KeyD', 'd', 68);
  await sleep(1150);
  await key('keyUp', 'KeyD', 'd', 68);
  await sleep(800);
  await press('Space', ' ', 32);
  await stage('WHITE_PICKUP');
  await press('KeyE', 'e', 69);
  await stage('WHITE_DELIVER');
  await flyWhite(400, 600, 'lesson: flying to E3 or E4');
  await press('KeyE', 'e', 69);
  await stage('BLACK_FLY');
  await screenshot('flight-school-black');
  await key('keyDown', 'ArrowLeft', 'ArrowLeft', 37);
  await sleep(1150);
  await key('keyUp', 'ArrowLeft', 'ArrowLeft', 37);
  await sleep(800);
  await press('ArrowUp', 'ArrowUp', 38);
  await stage('BLACK_PICKUP');
  await press('Enter', 'Enter', 13);
  await stage('BLACK_DELIVER');
  await flyBlack(200, 400, 'lesson: flying to D6 or D5');
  await press('Enter', 'Enter', 13);
  await stage('COMPLETE');
  await screenshot('flight-school-complete');
  await press('Enter', 'Enter', 13);
  await until(() => evaluate("document.body.dataset.mode === 'local'"), 'starting a match after Flight School');
  assert.equal(await evaluate("document.body.dataset.timeControl"), '10+5');
  await press('Escape', 'Escape', 27);
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('tutorial')?.disabled === false"), 'returning to the lobby after the lesson');
  await evaluate("document.getElementById('tutorial').click()");
  await stage('WHITE_FLY');
  await press('Digit6', '6', 54);
  await stage('DASH');
  assert.match(await evaluate("document.getElementById('lesson-summary').textContent"), /COURSE 1\/4/);
  await press('KeyT', 't', 84);
  await until(() => evaluate("document.getElementById('flight-run-summary').textContent.includes('SCORED RUN')"), 'opting into a scored course');
  await press('KeyF', 'f', 70);
  await until(() => evaluate("document.getElementById('lesson-summary').textContent.includes('BLACK')"), 'flipping course gravity');
  await press('KeyR', 'r', 82);
  await stage('DASH');
  assert.match(await evaluate("document.getElementById('flight-run-summary').textContent"), /CLEAN 0/);
  await screenshot('scored-course');
  await press('KeyT', 't', 84);
  await until(() => evaluate("document.getElementById('flight-run-summary').textContent.includes('PRACTICE')"), 'returning to untimed course practice');
  await press('Escape', 'Escape', 27);
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'leaving the course');
  await evaluate("document.getElementById('match-minutes').value = '0'; document.getElementById('match-minutes').dispatchEvent(new Event('change'))");
  assert.equal(await evaluate("document.getElementById('match-increment').disabled"), true);
  await evaluate("document.getElementById('play').click()");
  await until(() => evaluate("document.body.dataset.game === 'ready' && document.body.dataset.timeControl === 'UNTIMED'"), 'starting untimed practice');
  await screenshot('untimed-practice');
  await page.close();
  await checkHistory(browser);
  await checkSolo(browser);
  await checkProgress(browser);
  await checkStorage(browser);
  console.log(`Browser smoke checks passed. Screenshots: ${browser.reports}`);
});

await withBrowser(checkOnboarding);
await withBrowser(checkMobile);
