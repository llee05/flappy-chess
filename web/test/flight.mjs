// Bird positions read from the rendered canvas, and flights that wait on them.
// Specs use these instead of fixed delays so a slow runner only takes longer.

const color = white => white ? '[255,229,161]' : '[198,240,231]';
// GameRenderer's presentation rectangle; flight thresholds use the 800px model board.
const board = { x: 448, y: 88, scaleX: 0.89, scaleY: 0.78 };

/** Bird center in the 800px board's top-left coordinates on the desktop layout, or null. */
export const desktopBirdY = (page, white) => page.evaluate(`new Promise(resolve => requestAnimationFrame(() => {
  const canvas = document.getElementById('canvas');
  const context = new OffscreenCanvas(canvas.width, canvas.height).getContext('2d');
  context.drawImage(canvas, 0, 0);
  const scale = Math.min(canvas.width / 1600, canvas.height / 800);
  const boardLeft = Math.round((canvas.width - 1600 * scale) / 2 + 400 * scale);
  const boardWidth = Math.round(800 * scale);
  const pixels = context.getImageData(boardLeft, 0, boardWidth, canvas.height).data;
  const rgb = ${color(white)};
  let total = 0, count = 0;
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i] === rgb[0] && pixels[i + 1] === rgb[1] && pixels[i + 2] === rgb[2]) {
      total += Math.floor(i / 4 / boardWidth);
      count++;
    }
  }
  if (!count) { resolve(null); return; }
  const renderedY = total / count;
  const viewportTop = (canvas.height - 800 * scale) / 2;
  const worldY = 800 - (renderedY - viewportTop) / scale;
  // Undo GameRenderer.BOARD_Y and BOARD_SCALE_Y so the existing rank thresholds
  // keep their legacy 800px-board meaning, including the sprite's 25px offset.
  resolve(800 - (worldY - ${board.y}) / ${board.scaleY});
}))`);

/** Bird center in 800px board coordinates on touch layouts that crop the canvas to the board, or null. */
export const touchBird = (page, white = true) => page.evaluate(`new Promise(resolve => requestAnimationFrame(() => {
  const canvas = document.getElementById('canvas');
  const edge = Math.min(canvas.width, canvas.height);
  const context = new OffscreenCanvas(800, 800).getContext('2d');
  context.drawImage(canvas, (canvas.width - edge) / 2, (canvas.height - edge) / 2, edge, edge, 0, 0, 800, 800);
  const pixels = context.getImageData(0, 0, 800, 800).data;
  const rgb = ${color(white)};
  let x = 0, y = 0, count = 0;
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i] === rgb[0] && pixels[i + 1] === rgb[1] && pixels[i + 2] === rgb[2]) {
      x += (i / 4) % 800; y += Math.floor(i / 4 / 800); count++;
    }
  }
  // boardOnly shows the middle 800px of the 1600px world. Undo that crop and
  // the board inset/scales before comparing with model-space flight bands.
  resolve(count ? {
    x: (x / count + 400 - ${board.x}) / ${board.scaleX},
    y: (y / count - (800 - ${board.y} - 800 * ${board.scaleY})) / ${board.scaleY}
  } : null);
}))`);

/** Bird center {x, y} in 800px board coordinates on the desktop layout, or null. */
export const desktopBird = (page, white) => page.evaluate(`new Promise(resolve => requestAnimationFrame(() => {
  const canvas = document.getElementById('canvas');
  const context = new OffscreenCanvas(canvas.width, canvas.height).getContext('2d');
  context.drawImage(canvas, 0, 0);
  const scale = Math.min(canvas.width / 1600, canvas.height / 800);
  const viewportLeft = (canvas.width - 1600 * scale) / 2, viewportTop = (canvas.height - 800 * scale) / 2;
  const boardLeft = Math.round(viewportLeft + 400 * scale);
  const boardWidth = Math.round(800 * scale);
  const pixels = context.getImageData(boardLeft, 0, boardWidth, canvas.height).data;
  const rgb = ${color(white)};
  let x = 0, y = 0, count = 0;
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i] === rgb[0] && pixels[i + 1] === rgb[1] && pixels[i + 2] === rgb[2]) {
      x += (i / 4) % boardWidth + boardLeft; y += Math.floor(i / 4 / boardWidth); count++;
    }
  }
  if (!count) { resolve(null); return; }
  const worldX = (x / count - viewportLeft) / scale, worldY = 800 - (y / count - viewportTop) / scale;
  resolve({ x: (worldX - ${board.x}) / ${board.scaleX}, y: 800 - (worldY - ${board.y}) / ${board.scaleY} });
}))`);

// Releasing full horizontal speed coasts about 70px (Birb friction); nudges settle the rest.
const COAST = 70;

/**
 * Steers until the resting bird's center is within 30px of `target` (board x, 100px per file),
 * deciding only from observed positions so a slow runner just takes more nudges.
 * `move(direction, down)` presses or releases left (-1) or right (+1).
 */
export async function steerToFile(page, { birdX, move, target, label, timeout = 30000 }) {
  let held = 0, previous = null;
  try {
    await page.until(async () => {
      const x = await birdX();
      if (x === null) return false;
      const resting = previous !== null && Math.abs(x - previous) < 1.5;
      previous = x;
      const offset = target - x, direction = Math.sign(offset);
      if (held && (Math.abs(offset) <= COAST || Math.sign(offset) !== held)) { await move(held, false); held = 0; return false; }
      if (held) return false;
      if (!resting) return false;
      if (Math.abs(offset) < 30) return true;
      if (Math.abs(offset) > COAST + 20) { held = direction; await move(direction, true); return false; }
      await move(direction, true);
      await new Promise(resolve => setTimeout(resolve, 80));
      await move(direction, false);
      return false;
    }, label, timeout);
  } finally {
    if (held) await move(held, false);
  }
}

// A flap climbs about 100px (Birb.JUMP_SPEED and GRAVITY). It replaces the
// current vertical velocity, so its peak is at most this far from where the
// bird is when the flap lands.
const FLAP_HEIGHT = 100;
// Wing animation moves the sampled pixels slightly; smaller changes are not motion.
const MOTION = 3;

/**
 * Flaps until the bird is rising at least 20px into the band [top, bottom]
 * (board y, 100px per rank), then returns so the caller can pick up or drop.
 * The rest of the climb and the fall back through the band absorb input latency.
 *
 * Decisions use only observed positions, so slow frames or late inputs just
 * cost another flap. A flap is sent whenever the bird is not climbing and a
 * full flap from there cannot overshoot the band, so it never relies on the
 * timing of a flap sent mid-fall.
 *
 * `birdY` reads the authoritative bird's board y (or null when not visible);
 * `flap` sends one flap through the normal controls.
 */
export async function flyToRank(page, { birdY, flap, white, top, bottom, label, timeout = 30000 }) {
  // Progress runs in the flap direction: White flaps toward smaller y, Black toward larger y.
  const [low, high] = white ? [-bottom, -top] : [top, bottom];
  let previous = null, lastFlap = 0;
  await page.until(async () => {
    const y = await birdY();
    if (y === null) return false;
    const progress = white ? -y : y;
    const rising = previous !== null && progress > previous + MOTION;
    if (previous === null || Math.abs(progress - previous) > MOTION) previous = progress;
    if (rising && progress >= low + 20 && progress <= high - 12) return true;
    if (rising || Date.now() - lastFlap < 400 || progress + FLAP_HEIGHT > high - 10) return false;
    await flap();
    lastFlap = Date.now();
    previous = progress;
    return false;
  }, label, timeout);
}

/**
 * First-time path on a fresh profile: the lobby recommends Flight School, the pawn lesson ends with
 * real-match next steps, and each step starts through the lobby's own launch path. Desktop keyboard
 * first, then a 390x844 touch phone. Returning players see only the chess-move link.
 */
export async function checkOnboarding(browser) {
  const { default: assert } = await import('node:assert/strict');
  const { sleep } = await import('./browser.mjs');
  const { touchControls } = await import('./touch.mjs');
  const desktop = await browser.page();
  {
    const { send, evaluate, press, key, screenshot, until } = desktop;
    const stage = expected => until(() => evaluate(`document.getElementById('lesson-summary').dataset.stage === '${expected}'`), `onboarding lesson: ${expected}`);
    await send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 720, deviceScaleFactor: 1, mobile: false });
    await send('Page.navigate', { url: browser.url });
    await until(() => evaluate("document.getElementById('onboarding-start')?.disabled === false"), 'loading the onboarding lobby');
    assert.equal(await evaluate("document.getElementById('onboarding').dataset.visitor"), 'new', 'A fresh profile is recommended Flight School');
    assert.equal(await evaluate("document.getElementById('status').textContent"), 'Start with Flight School, or choose a mode.',
      'The ready status points a first-time player to Flight School');
    assert.equal(await evaluate("getComputedStyle(document.getElementById('onboarding-start')).display !== 'none'"), true);
    assert.equal(await evaluate("document.getElementById('onboarding-controls').dataset.input"), 'keyboard');
    assert.match(await evaluate("document.getElementById('onboarding-controls').textContent"), /SPACE flap.*\n.*UP flap/s);
    assert.equal(await evaluate("[...document.querySelectorAll('.lobby-actions .mode-button')].every(button => !button.disabled)"), true,
      'Every mode stays one tap away beside the recommendation');
    assert.equal(await evaluate("document.querySelector('[role=dialog]:not([hidden]), dialog[open]') === null"), true, 'No modal on arrival');
    await screenshot('onboarding-lobby-desktop');

    // The chess-move link opens the unscored legal-moves lesson directly.
    await evaluate("document.getElementById('onboarding-moves').click()");
    await stage('MOVE_PAWN');
    assert.equal(await evaluate('document.body.dataset.timeControl'), 'UNTIMED');
    assert.match(await evaluate("document.getElementById('lesson-summary').textContent"), /CHESS MOVES 1\/6: PAWN.*Pawns move one square forward.*E2/);
    assert.equal(await evaluate("document.getElementById('flight-run-summary').textContent"), '', 'The moves lesson is never scored');
    await screenshot('onboarding-moves-lesson');
    await press('Escape', 'Escape', 27);
    await until(() => evaluate("!document.body?.dataset.game && document.getElementById('onboarding-start')?.disabled === false"), 'returning from the moves lesson');

    await evaluate("document.getElementById('onboarding-start').click()");
    await stage('WHITE_FLY');
    const flyWhite = (top, bottom, label) => flyToRank(desktop, { birdY: () => desktopBirdY(desktop, true),
      flap: () => press('Space', ' ', 32), white: true, top, bottom, label });
    const flyBlack = (top, bottom, label) => flyToRank(desktop, { birdY: () => desktopBirdY(desktop, false),
      flap: () => press('ArrowUp', 'ArrowUp', 38), white: false, top, bottom, label });
    const steer = (white, target, label) => steerToFile(desktop, { birdX: async () => (await desktopBird(desktop, white))?.x ?? null,
      move: (direction, down) => white
        ? key(down ? 'keyDown' : 'keyUp', direction < 0 ? 'KeyA' : 'KeyD', direction < 0 ? 'a' : 'd', direction < 0 ? 65 : 68)
        : key(down ? 'keyDown' : 'keyUp', direction < 0 ? 'ArrowLeft' : 'ArrowRight', direction < 0 ? 'ArrowLeft' : 'ArrowRight', direction < 0 ? 37 : 39),
      target, label });
    await steer(true, 450, 'onboarding lesson: steering White to the e-file');
    await flyWhite(600, 700, 'onboarding lesson: flying to E2');
    await stage('WHITE_PICKUP');
    // Let White fall past the pawn. A new player still needs the flight instruction until back over E2.
    await stage('WHITE_FLY');
    await flyWhite(600, 700, 'onboarding lesson: returning to E2');
    await stage('WHITE_PICKUP');
    await press('KeyE', 'e', 69);
    await stage('WHITE_DELIVER');
    await flyWhite(400, 600, 'onboarding lesson: flying to E3 or E4');
    await press('KeyE', 'e', 69);
    await stage('BLACK_FLY');
    await steer(false, 350, 'onboarding lesson: steering Black to the d-file');
    await flyBlack(100, 200, 'onboarding lesson: flying to D7');
    await stage('BLACK_PICKUP');
    await press('Enter', 'Enter', 13);
    await stage('BLACK_DELIVER');
    await flyBlack(200, 400, 'onboarding lesson: flying to D6 or D5');
    await press('Enter', 'Enter', 13);
    await stage('COMPLETE');
    assert.match(await evaluate("document.getElementById('lesson-summary').textContent"),
      /FLIGHT SCHOOL COMPLETE.*Next: Enter plays a local match, C plays the computer at an easy level, I invites a friend\./);
    await screenshot('onboarding-next-steps-desktop');
    // The progress listener records the finished lesson, which retires the first-visit card.
    assert.deepEqual(JSON.parse(await evaluate("localStorage.getItem('flappy-chess-progress')")).achievements, ['FIRST_FLIGHT']);
    // C plays the computer through the lobby's VS AI launch path, at the easiest level, without saving it.
    await press('KeyC', 'c', 67);
    // The lobby reloads before the match starts, so the body can briefly be missing.
    await until(() => evaluate("document.body?.dataset.game === 'ready' && document.body.dataset.mode === 'solo'"), 'starting the easy computer match');
    assert.deepEqual(await evaluate("(({side, chess, flight}) => ({side, chess, flight}))(document.getElementById('solo-summary').dataset)"),
      { side: 'BLACK', chess: 'EGG', flight: 'EASY' }, 'The computer plays Black at the easiest chess and flying levels');
    assert.equal(await evaluate("localStorage.getItem('flappy-chess-solo')"), null, 'The easy choice is not saved as a preference');
    assert.equal(await evaluate("sessionStorage.getItem('flappy-chess-next-step')"), null);
    await screenshot('onboarding-computer-match');
    await press('Escape', 'Escape', 27);
    await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'leaving the computer match');
    assert.equal(await evaluate("document.getElementById('solo-chess').value"), 'PIGEON', 'Saved solo settings return after the lesson match');
    assert.equal(await evaluate("document.getElementById('onboarding').dataset.visitor"), 'returning',
      'The lobby stops recommending Flight School once the lesson is recorded');

    // A returning player (FIRST_FLIGHT recorded) keeps only the one-line chess-move link.
    await evaluate(`localStorage.setItem('flappy-chess-progress', '{"schema":1,"medals":{},"achievements":["FIRST_FLIGHT"]}'); location.reload()`);
    await until(() => evaluate("document.getElementById('onboarding-moves')?.disabled === false"), 'loading the returning lobby');
    assert.equal(await evaluate("document.getElementById('onboarding').dataset.visitor"), 'returning');
    assert.equal(await evaluate("document.getElementById('status').textContent"), 'Choose a mode to play.',
      'A returning player is no longer told to try Flight School');
    assert.equal(await evaluate("getComputedStyle(document.getElementById('onboarding-start')).display"), 'none');
    assert.equal(await evaluate("getComputedStyle(document.getElementById('onboarding-moves')).display !== 'none'"), true);
    await screenshot('onboarding-lobby-returning');
    await desktop.close();
  }

  const phone = await browser.page();
  const { send, evaluate, until, screenshot } = phone;
  const touch = touchControls(phone);
  const stage = expected => until(() => evaluate(`document.getElementById('lesson-summary').dataset.stage === '${expected}'`), `touch onboarding: ${expected}`);
  const fly = (white, top, bottom, label) => flyToRank(phone, { birdY: async () => (await touchBird(phone, white))?.y ?? null,
    flap: () => touch.tap(white ? '[data-hold="SPACE"]' : '[data-hold="UP"]'), white, top, bottom, label });
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('onboarding-start')?.disabled === false"), 'loading the touch onboarding lobby');
  assert.equal(await evaluate("document.getElementById('onboarding').dataset.visitor"), 'new');
  assert.equal(await evaluate("document.getElementById('onboarding-controls').dataset.input"), 'touch');
  assert.match(await evaluate("document.getElementById('onboarding-controls').textContent"), /Hold arrows/);
  assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth'), true, 'The onboarding lobby fits a phone');
  assert.equal(await evaluate(`(() => {
    const rect = document.getElementById('onboarding-start').getBoundingClientRect();
    return rect.bottom <= innerHeight && rect.width >= 44 && rect.height >= 44;
  })()`), true, 'The recommendation is visible without scrolling and easy to tap');
  await screenshot('onboarding-lobby-390x844');
  await touch.tap('#onboarding-start');
  await stage('WHITE_FLY');
  const steer = (white, target, label) => steerToFile(phone, { birdX: async () => (await touchBird(phone, white))?.x ?? null,
    move: (direction, down) => down
      ? touch.down(white ? (direction < 0 ? '[data-hold="A"]' : '[data-hold="D"]') : (direction < 0 ? '[data-hold="LEFT"]' : '[data-hold="RIGHT"]'))
      : touch.up(), target, label });
  await steer(true, 450, 'touch onboarding: steering White to the e-file');
  await fly(true, 600, 700, 'touch onboarding: flying to E2');
  await stage('WHITE_PICKUP');
  await touch.tap('[data-hold="E"]');
  await stage('WHITE_DELIVER');
  await fly(true, 400, 600, 'touch onboarding: flying to E3 or E4');
  await touch.tap('[data-hold="E"]');
  await stage('BLACK_FLY');
  await steer(false, 350, 'touch onboarding: steering Black to the d-file');
  await fly(false, 100, 200, 'touch onboarding: flying to D7');
  await stage('BLACK_PICKUP');
  await touch.tap('[data-hold="ENTER"]');
  await stage('BLACK_DELIVER');
  await fly(false, 200, 400, 'touch onboarding: flying to D6 or D5');
  await touch.tap('[data-hold="ENTER"]');
  await stage('COMPLETE');
  await until(() => evaluate("!document.querySelector('#mobile-complete [data-next-step=\"friend\"]').hidden"), 'showing touch next steps');
  assert.deepEqual(await evaluate("[...document.querySelectorAll('#mobile-complete button')].filter(button => !button.hidden).map(button => button.textContent).sort()"),
    ['Computer (easy)', 'Invite a friend', 'Play local', 'Retry']);
  assert.equal(await evaluate(`[...document.querySelectorAll('#mobile-complete button')].filter(button => !button.hidden).every(button => {
    const rect = button.getBoundingClientRect();
    return rect.width >= 44 && rect.height >= 44 && rect.bottom <= innerHeight;
  })`), true, 'Every next step is a visible 44px touch target');
  await screenshot('onboarding-next-steps-390x844');
  // The completion dialog ignores taps in its first 450 ms, as a stray flap would land there.
  await sleep(600);
  // Invite a friend opens the lobby's room panel with Create a room focused.
  await touch.tap('#mobile-complete [data-next-step="friend"]');
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('challenge-panel')?.hidden === false && document.activeElement?.id === 'host'"),
    'opening the friend room panel');
  await screenshot('onboarding-friend-390x844');
  await phone.close();
}
