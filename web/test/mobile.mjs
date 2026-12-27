import assert from 'node:assert/strict';
import { sleep } from './browser.mjs';
import { touchControls } from './touch.mjs';
import { flyToRank, touchBird } from './flight.mjs';

export async function checkMobile(browser) {
  const page = await browser.page();
  const { send, evaluate, press, until, screenshot } = page;
  const touch = touchControls(page);
  const size = (width, height) => send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 3, mobile: true });
  await size(390, 844);
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('play')?.disabled === false"), 'loading mobile lobby');
  assert.equal(await evaluate("document.body.classList.contains('mobile')"), true);
  assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth'), true, 'Lobby must fit a phone');
  await screenshot('mobile-lobby');
  await checkLayoutMatrix(page, 'the lobby and its panels', { inspect: lobbyPanelProblems });
  // A returning player's lobby (pawn lesson recorded) also keeps Play on the first screen.
  await evaluate(`localStorage.setItem('flappy-chess-progress', '{"schema":1,"medals":{},"achievements":["FIRST_FLIGHT"]}'); location.reload()`);
  await until(() => evaluate("document.getElementById('play')?.disabled === false && document.getElementById('onboarding').dataset.visitor === 'returning'"), 'loading the returning mobile lobby');
  await checkLayoutMatrix(page, 'the returning lobby');
  await evaluate("localStorage.removeItem('flappy-chess-progress'); location.reload()");
  await until(() => evaluate("document.getElementById('play')?.disabled === false && document.getElementById('onboarding').dataset.visitor === 'new'"), 'reloading the first-visit mobile lobby');
  await evaluate("document.getElementById('match-minutes').value = '1'; document.getElementById('match-minutes').dispatchEvent(new Event('change')); document.getElementById('play').click()");
  // The active clock may already have ticked by the first rendered frame on a
  // slower browser. Readiness comes from the game and HUD, not an exact second.
  await until(() => evaluate("document.body.dataset.game === 'ready' && document.getElementById('white-clock').classList.contains('active')"), 'starting mobile local play');
  assert.equal(await evaluate('document.body.dataset.timeControl'), '1+0');
  assert.match(await evaluate("document.getElementById('white-time').textContent"), /^(1:00|0:[0-5]\d)$/);
  assert.equal(await evaluate("document.getElementById('black-time').textContent"), '1:00', 'The waiting player must retain their full minute');
  const history = () => evaluate("({...document.getElementById('history-summary').dataset})");
  const bird = (white = true) => touchBird(page, white);
  await mobileLayoutFits(evaluate);
  const originalSound = await evaluate('document.body.dataset.sound');
  await touch.tap('#match-sound');
  await until(() => evaluate(`document.body.dataset.sound !== '${originalSound}'`), 'muting with touch Sound');
  await touch.tap('#match-sound');
  await until(() => evaluate(`document.body.dataset.sound === '${originalSound}'`), 'restoring touch Sound');
  assert.equal(await evaluate("document.querySelectorAll('.touch-pad .dash').length"), 2);
  assert.equal(await evaluate("[...document.querySelectorAll('.touch-pad .dash')].every(b => b.textContent === 'Dash')"), true);
  await sleep(800);
  const start = await bird();
  assert(start, 'The board crop must show the white bird');
  await touch.down('[data-hold="D"]');
  await touch.down('[data-hold="SPACE"]', 2);
  await sleep(350);
  const flying = await bird();
  assert(flying.x > start.x + 25 && flying.y < start.y - 40, 'Two fingers must steer and flap simultaneously');
  await touch.up(1);
  await sleep(1300);
  const landed = await bird();
  assert(landed && landed.y > start.y - 12,
    `Holding Flap must not repeat a flap: resting ${start.y} -> ${landed?.y}`);
  await touch.up(2);
  assert.equal(await evaluate('Howler.ctx.state'), 'running', 'Touch input must unlock audio');
  await touch.down('[data-hold="A"]');
  await sleep(250);
  await touch.cancel();
  await sleep(800);
  const stopped = await bird();
  await sleep(450);
  const afterCancel = await bird();
  assert(Math.abs(afterCancel.x - stopped.x) < 12, `Cancelled touch must coast to rest: ${stopped.x} -> ${afterCancel.x}`);
  assert.equal(await evaluate("document.querySelectorAll('.held').length"), 0);
  await touch.down('[data-hold="D"]');
  await sleep(150);
  await evaluate("window.dispatchEvent(new Event('blur'))");
  await touch.up();
  await sleep(800);
  const blurred = await bird();
  await sleep(350);
  const afterBlur = await bird();
  assert(Math.abs(afterBlur.x - blurred.x) < 12, `Focus loss must release touch motion: ${blurred.x} -> ${afterBlur.x}`);
  await touch.down('[data-hold="SPACE"]', 2);
  await touch.down('[data-hold="A"]', 1);
  assert.equal(await evaluate("document.querySelectorAll('.held').length"), 2, 'Steering can start after the flap contact');
  await size(844, 390);
  await until(() => evaluate("innerWidth === 844 && !document.querySelector('.held')"), 'rotation releases both contacts');
  await touch.cancel();
  await size(390, 844);
  await until(() => evaluate('innerWidth === 390'), 'restoring portrait after rotation');
  await screenshot('mobile-local');

  for (const [width, height, name] of [[320, 568, 'small-phone'], [844, 390, 'landscape'], [768, 1024, 'tablet']]) {
    await size(width, height);
    await until(() => evaluate(`Math.abs(document.getElementById('canvas').width - document.getElementById('canvas').getBoundingClientRect().width) < 1`), 'resizing mobile canvas');
    await mobileLayoutFits(evaluate);
    assert.equal(await evaluate("document.querySelectorAll('.held').length"), 0);
    await screenshot('mobile-' + name);
  }
  await checkLayoutMatrix(page, 'local play');
  await size(390, 844);
  await touch.tap('#match-lobby');
  await until(() => evaluate("document.getElementById('play')?.disabled === false && !document.body?.dataset.game"), 'returning to the mobile lobby');
  await evaluate("document.getElementById('match-minutes').value = '1'; document.getElementById('match-minutes').dispatchEvent(new Event('change')); document.getElementById('play').click()");
  await until(() => evaluate("document.body.dataset.game === 'ready' && document.getElementById('white-clock').classList.contains('active')"), 'starting a fresh mobile match');
  await touch.tap('[data-hold="E"]');
  await until(() => evaluate("document.getElementById('action-feedback').textContent.startsWith('Picked up')"), 'picking up with touch');
  await flyToRank(page, { birdY: async () => (await bird())?.y ?? null,
    flap: () => touch.tap('[data-hold="SPACE"]'), white: true,
    top: 500, bottom: 600, label: 'flying to e3 by touch', timeout: 15000 });
  await touch.tap('[data-hold="E"]');
  await until(async () => (await history()).last === 'e2e3', 'completing a legal move with touch');
  await screenshot('mobile-delivery');
  assert.equal(await evaluate("document.getElementById('canvas').getContext('webgl').getError()"), 0);
  // A finger resting where the result dialog's Play again button will appear.
  // Chromium sends that tap where it began; Safari hit-tests where it ends,
  // which the dialog guard in mobile.js covers (see presentation.test.mjs).
  const playAgain = await evaluate(`(() => {
    const dialog = document.getElementById('mobile-dialog'), result = document.getElementById('mobile-result');
    dialog.hidden = false; result.hidden = false;
    const rect = result.querySelector('[data-key="R"]').getBoundingClientRect();
    dialog.hidden = true; result.hidden = true;
    return {x: rect.x + rect.width / 2, y: rect.y + rect.height / 2};
  })()`);
  await touch.downAt(playAgain, 4);
  await send('Emulation.setVirtualTimePolicy', { policy: 'advance', budget: 61000, maxVirtualTimeTaskStarvationCount: 10000 });
  await until(async () => (await history()).ended === 'true', 'mobile timeout result', 60000);
  const frame = (budget = 100) => send('Emulation.setVirtualTimePolicy', { policy: 'advance', budget });
  await until(() => evaluate("!document.getElementById('mobile-result').hidden"), 'showing the touch result dialog');
  await frame(600);
  await touch.up(4);
  await frame();
  await sleep(200);
  assert.equal((await history()).ended, 'true', 'A touch that began before the result dialog must not press Play again');
  assert.equal(await evaluate("document.getElementById('mobile-result').hidden"), false);
  assert.deepEqual(await evaluate("[...document.querySelectorAll('#mobile-result [data-key]')].map(b => b.textContent)"),
    ['Play again', 'Swap colors'], 'The rematch actions keep their visible names');
  await screenshot('mobile-result');
  await checkLayoutMatrix(page, 'timeout and long online votes', { advance: frame, inspect: resultProblems });
  // Sampling live flight and promotion reopens the result dialog. Let its full
  // accidental-tap guard elapse in browser time before deliberately swapping.
  const restoredAt = await evaluate('performance.now()');
  await frame(600);
  await until(() => evaluate(`performance.now() >= ${restoredAt} + 450`), 'waiting for the restored result guard');
  await touch.tap('#mobile-result [data-key="X"]');
  await frame();
  await until(() => evaluate("document.getElementById('touch-first').dataset.side === 'BLACK'"), 'touch pad following swapped player colors');
  assert.match(await evaluate("document.querySelector('#touch-first .flap').textContent"), /↓/);
  await touch.tap('#match-lobby');
  await until(async () => { await frame(); return evaluate("document.getElementById('solo')?.disabled === false && !document.body?.dataset.game"); }, 'leaving mobile play with touch Lobby');
  await evaluate("document.getElementById('match-minutes').value = '0'; document.getElementById('match-minutes').dispatchEvent(new Event('change')); document.getElementById('solo-side').value = 'BLACK'; document.getElementById('solo-side').dispatchEvent(new Event('change')); document.getElementById('solo').click()");
  await until(() => evaluate("!document.getElementById('level-panel').hidden"), 'opening the mobile level picker');
  await screenshot('mobile-level-picker');
  assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth'), true, 'Level picker must fit a phone');
  await touch.tap('#level-choices [data-level="SPARROW"]');
  await until(async () => { await frame(); return evaluate("document.body.dataset.mode === 'solo'"); }, 'starting mobile solo as Black');
  assert.equal(await evaluate("document.getElementById('touch-second').hidden"), true);
  assert.equal(await evaluate("document.getElementById('touch-first').dataset.side"), 'BLACK');
  assert.equal(await evaluate("document.getElementById('solo-summary').dataset.chess"), 'SPARROW', 'Touch picks the solo level');
  await screenshot('mobile-solo-black');
  await checkLayoutMatrix(page, 'solo play', { advance: frame });
  await touch.tap('#match-lobby');
  await until(async () => { await frame(); return evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"); }, 'leaving solo with touch Lobby');
  await page.close();
  await checkTouchLesson(browser);
  console.log('Mobile checks passed: responsive layouts, multi-touch, single flaps, cancellation, focus, delivery, swaps, touch Lobby/Sound, the touch level picker, and solo ownership.');
}

async function mobileLayoutFits(evaluate) {
  const rects = await evaluate(`['canvas', 'mobile-hud', 'touch-controls'].map(id => {
    const rect = document.getElementById(id).getBoundingClientRect();
    return {x: rect.x, y: rect.y, right: rect.right, bottom: rect.bottom, width: rect.width, height: rect.height};
  })`);
  const viewport = await evaluate('({width: innerWidth, height: innerHeight})');
  for (const rect of rects) {
    assert(rect.width > 0 && rect.height > 0 && rect.x >= 0 && rect.y >= 0
      && rect.right <= viewport.width + 1 && rect.bottom <= viewport.height + 1, JSON.stringify({rect, viewport}));
  }
  const apart = (a, b) => a.right <= b.x + 1 || b.right <= a.x + 1 || a.bottom <= b.y + 1 || b.bottom <= a.y + 1;
  assert(apart(rects[0], rects[1]), 'HUD must sit outside the board');
  assert(apart(rects[0], rects[2]), 'Touch pads must sit outside the board');
  assert(apart(rects[1], rects[2]), 'HUD must sit outside the touch pads');
  const content = await evaluate(`['.mobile-clocks', '.match-actions', '#mobile-lesson', '.touch-pad'].flatMap(selector =>
    [...document.querySelectorAll(selector)].filter(element => !element.hidden).map(element => {
      const rect = element.getBoundingClientRect(), parent = element.parentElement.getBoundingClientRect();
      return {id: element.id || element.className, x: rect.x, y: rect.y, right: rect.right, bottom: rect.bottom,
        parent: {x: parent.x, y: parent.y, right: parent.right, bottom: parent.bottom}};
    }))`);
  for (const rect of content) {
    assert(rect.x >= rect.parent.x - 1 && rect.y >= rect.parent.y - 1
      && rect.right <= rect.parent.right + 1 && rect.bottom <= rect.parent.bottom + 1,
    'HUD content and pads must fit their allocated space: ' + JSON.stringify(rect));
  }
  assert.equal(await evaluate(`[...document.querySelectorAll('.pad-buttons button, .match-actions button')]
    .filter(button => button.getClientRects().length > 0).every(button => {
      const rect = button.getBoundingClientRect();
      return rect.height >= 44 && rect.width >= 44;
    })`), true, 'Visible touch targets must be at least 44px in both dimensions');
}

export async function checkTouchLesson(browser) {
  const page = await browser.page();
  const { send, evaluate, until, screenshot } = page;
  const touch = touchControls(page);
  const fly = (white, top, bottom, label) => flyToRank(page, { birdY: async () => (await touchBird(page, white))?.y ?? null,
    flap: () => touch.tap(white ? '[data-hold="SPACE"]' : '[data-hold="UP"]'), white, top, bottom, label });
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Page.navigate', { url: browser.url });
  await until(() => evaluate("document.getElementById('tutorial')?.disabled === false"), 'loading touch Flight School');
  await evaluate("document.getElementById('tutorial').click()");
  const stage = async expected => {
    await until(() => evaluate(`document.getElementById('lesson-summary').dataset.stage === '${expected}'`), 'touch lesson: ' + expected);
    await mobileLayoutFits(evaluate);
  };
  await stage('WHITE_FLY');
  await checkLayoutMatrix(page, 'pawn lesson', { inspect: pawnLessonProblems });
  for (const [width, height] of [[844, 390], [667, 375]]) {
    await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 2, mobile: true });
    await until(() => evaluate(`Math.abs(document.getElementById('canvas').width - document.getElementById('canvas').getBoundingClientRect().width) < 1`), 'resizing touch lesson canvas');
    await mobileLayoutFits(evaluate);
    await screenshot(`mobile-flight-school-${width}x${height}`);
  }
  assert.equal(await evaluate(`(() => {
    const lesson = document.getElementById('mobile-lesson'), rect = lesson.getBoundingClientRect();
    return !lesson.hidden && getComputedStyle(lesson).visibility === 'visible'
      && rect.width > 0 && rect.height > 0 && rect.bottom <= innerHeight;
  })()`), true, 'Lesson instructions must be visible outside the board');
  assert.match(await evaluate("document.getElementById('mobile-lesson-instruction').textContent"), /arrows.*Flap/);
  // Fly on the portrait phone the lesson started on. touchBird finds the bird
  // by its exact highlight color, which a landscape board only a few hundred
  // pixels tall can blend away, so leaving the last landscape size in place
  // made the delivery flights time out on slower runners.
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  await until(() => evaluate(`Math.abs(document.getElementById('canvas').width - document.getElementById('canvas').getBoundingClientRect().width) < 1
    && document.getElementById('canvas').getBoundingClientRect().width >= 380`), 'restoring the portrait touch lesson');
  await mobileLayoutFits(evaluate);

  assert.match(await evaluate("document.getElementById('lesson-summary').textContent"), /A \/ D steer.*SPACE/);
  assert.equal(await evaluate("document.getElementById('white-time').textContent"), 'Untimed');
  await touch.down('[data-hold="D"]');
  await sleep(1150);
  await touch.up();
  await sleep(800);
  await touch.tap('[data-hold="SPACE"]');
  await stage('WHITE_PICKUP');
  await touch.tap('[data-hold="E"]');
  await stage('WHITE_DELIVER');
  await fly(true, 400, 600, 'touch lesson: flying to E3 or E4');
  await touch.tap('[data-hold="E"]');
  await stage('BLACK_FLY');
  await screenshot('mobile-flight-school');
  await touch.down('[data-hold="LEFT"]');
  await sleep(1150);
  await touch.up();
  await sleep(800);
  await touch.tap('[data-hold="UP"]');
  await stage('BLACK_PICKUP');
  await touch.tap('[data-hold="ENTER"]');
  await stage('BLACK_DELIVER');
  await fly(false, 200, 400, 'touch lesson: flying to D6 or D5');
  await touch.tap('[data-hold="ENTER"]');
  await stage('COMPLETE');
  await checkLayoutMatrix(page, 'completed pawn lesson');
  await screenshot('mobile-flight-school-complete');
  // The completion dialog ignores taps in its first 450 ms, as a stray flap would land there.
  await until(() => evaluate("!document.getElementById('mobile-complete').hidden"), 'showing the lesson completion dialog');
  await sleep(600);
  await touch.tap('#mobile-complete [data-key="ENTER"]');
  await until(() => evaluate("document.body.dataset.mode === 'local'"), 'starting a match after the touch lesson');
  await touch.tap('#match-lobby');
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'leaving lesson match with touch Lobby');

  await evaluate("document.getElementById('tutorial').click()");
  await stage('WHITE_FLY');
  await touch.tap('#school-next');
  await stage('DASH');
  await touch.tap('#school-scoring');
  await until(() => evaluate("document.getElementById('mobile-school-score').textContent.includes('SCORED RUN')"), 'starting touch scoring');
  for (const [width, height] of [[320, 568], [844, 390], [667, 375], [768, 1024]]) {
    await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 2, mobile: true });
    await until(() => evaluate(`Math.abs(document.getElementById('canvas').width - document.getElementById('canvas').getBoundingClientRect().width) < 1`), 'resizing scored touch drill');
    await mobileLayoutFits(evaluate);
  }
  await touch.down('[data-hold="D"]'); // An ordinary crossing deliberately fails dash timing.
  await stage('FAILED');
  await touch.up();
  await checkLayoutMatrix(page, 'scored drill result');
  assert.match(await evaluate("document.getElementById('mobile-dialog-note').textContent"), /SCORED RUN.*BEST --/s);
  await touch.tap('#school-retry');
  await stage('DASH');
  await touch.tap('#school-flip');
  await until(() => evaluate("document.getElementById('touch-first').dataset.side === 'BLACK'"), 'flipping scored touch gravity');
  for (let i = 0; i < 4; i++) await touch.tap('#school-next');
  await stage('DASH');
  assert.match(await evaluate("document.getElementById('mobile-lesson-title').textContent"), /COURSE 1\/4/);
  await touch.tap('#school-retry');
  await stage('DASH');
  await touch.tap('#school-scoring');
  await until(() => evaluate("document.getElementById('school-scoring').textContent === 'Start scored run'"), 'restoring untimed touch practice');
  await screenshot('mobile-scored-course');
  await touch.tap('#match-lobby');
  await until(() => evaluate("!document.body?.dataset.game && document.getElementById('play')?.disabled === false"), 'leaving scored touch drills');
}

// Representative release sizes: phones in both orientations, tablets and desktop windows.
export const LAYOUT_SIZES = [
  [320, 568, 2], [360, 640, 3], [375, 667, 2], [390, 844, 3], [412, 915, 2], [430, 932, 3],
  [568, 320, 2], [640, 360, 3], [667, 375, 2], [844, 390, 3], [915, 412, 2], [932, 430, 3],
  [768, 1024, 2], [820, 1180, 2], [1024, 768, 2], [1180, 820, 2]
].map(([width, height, scale]) => ({ width, height, scale, mobile: true }))
  .concat([[1280, 720], [1366, 768], [1920, 1080], [700, 900]]
    .map(([width, height]) => ({ width, height, scale: 1, mobile: false })));

// Every visible control fits the viewport and its safe area, is at least 44px,
// keeps 8px from its neighbours, uses readable text and never sits beside Flap
// when it drops a piece. In the lobby, Play is on the first screen. Returns the problems found instead of failing on the first.
export async function layoutProblems(evaluate) {
  return evaluate(`(() => {
    const problems = [];
    const probe = document.createElement('div');
    probe.style.cssText = 'position:fixed;visibility:hidden;padding:env(safe-area-inset-top) env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left)';
    document.body.append(probe);
    const inset = getComputedStyle(probe);
    const safe = { x: parseFloat(inset.paddingLeft), y: parseFloat(inset.paddingTop),
      right: innerWidth - parseFloat(inset.paddingRight), bottom: innerHeight - parseFloat(inset.paddingBottom) };
    probe.remove();
    const shown = element => element.getClientRects().length > 0 && getComputedStyle(element).visibility !== 'hidden';
    const box = element => element.getBoundingClientRect();
    const label = element => '#' + (element.id || '') + '.' + element.className + ' "' + (element.textContent || '').trim().slice(0, 18) + '"';
    if (document.documentElement.scrollWidth > innerWidth) problems.push('horizontal scroll: ' + document.documentElement.scrollWidth);
    const mobile = document.body.classList.contains('mobile');
    const playing = Boolean(document.body.dataset.game);
    const roots = playing ? ['#game-shell', '#network-bar', '#result-share'] : ['#welcome'];
    const controls = roots.flatMap(root => [...document.querySelectorAll(root + ' button, ' + root + ' summary, ' + root + ' select, ' + root + ' input')])
      .filter(shown);
    for (const control of controls) {
      // A skin radio and its associated wrapping label form one tap target.
      const target = control.closest('label.skin-choice') || control;
      const rect = box(target);
      // A control in a scrolling panel is reached by scrolling, not cut off.
      let scrolls = false;
      for (let parent = control.parentElement; parent && !scrolls; parent = parent.parentElement) {
        scrolls = /auto|scroll/.test(getComputedStyle(parent).overflowY) && parent.scrollHeight > parent.clientHeight + 1;
      }
      if (mobile && control.closest('#mobile-result')) {
        const dialog = document.getElementById('mobile-dialog');
        if (dialog.scrollTop !== 0) problems.push('result already scrolled');
        for (let parent = control.parentElement; parent; parent = parent.parentElement) {
          const style = getComputedStyle(parent), bounds = box(parent);
          const clippedX = style.overflowX !== 'visible' &&
            (rect.left < bounds.left + parent.clientLeft - .5 || rect.right > bounds.left + parent.clientLeft + parent.clientWidth + .5);
          const clippedY = style.overflowY !== 'visible' &&
            (rect.top < bounds.top + parent.clientTop - .5 || rect.bottom > bounds.top + parent.clientTop + parent.clientHeight + .5);
          if (clippedX || clippedY) problems.push(label(control) + ' clipped by ' + label(parent));
        }
        if (rect.left < safe.x - .5 || rect.right > safe.right + .5 || rect.top < safe.y - .5 || rect.bottom > safe.bottom + .5)
          problems.push(label(control) + ' outside the safe viewport');
        if (!control.contains(document.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2)))
          problems.push(label(control) + ' cannot receive the tap');
      }
      if (mobile && (rect.width < 43.5 || rect.height < 43.5)) problems.push('small target ' + label(control) + ' ' + rect.width.toFixed(1) + 'x' + rect.height.toFixed(1));
      if (!scrolls && (rect.x < safe.x - 0.5 || rect.right > safe.right + 0.5 || rect.y < safe.y - 0.5 || rect.bottom > safe.bottom + 0.5)) {
        problems.push('outside safe area ' + label(control) + ' ' + JSON.stringify({ x: rect.x, y: rect.y, right: rect.right, bottom: rect.bottom }));
      }
    }
    // The lobby's first screen always shows Play, the first mode, without scrolling.
    const play = document.getElementById('matchmake');
    if (!playing && !document.body.dataset.roomState && shown(play)) {
      const bottom = box(play).bottom + document.getElementById('welcome').scrollTop;
      if (bottom > safe.bottom + 0.5) problems.push('Play below the first screen: ' + bottom.toFixed(1) + ' > ' + safe.bottom);
    }
    if (playing && mobile) {
      for (const element of document.querySelectorAll('#network-bar span, #player-role')) {
        if (shown(element) && (element.scrollWidth > element.clientWidth + 1 || element.scrollHeight > element.clientHeight + 1))
          problems.push('clipped connection status ' + label(element));
      }
      const touchControls = controls.filter(control => control.closest('#touch-controls, .match-actions, #mobile-school-actions, #mobile-dialog'));
      for (let i = 0; i < touchControls.length; i++) for (let j = i + 1; j < touchControls.length; j++) {
        const a = box(touchControls[i]), b = box(touchControls[j]);
        const dx = Math.max(b.x - a.right, a.x - b.right), dy = Math.max(b.y - a.bottom, a.y - b.bottom);
        if (dx < 7.5 && dy < 7.5) problems.push('targets closer than 8px ' + label(touchControls[i]) + ' / ' + label(touchControls[j]));
      }
      for (const pad of document.querySelectorAll('.touch-pad')) {
        if (!shown(pad)) continue;
        const flap = box(pad.querySelector('.flap')), carry = box(pad.querySelector('.carry'));
        const sameRow = Math.min(flap.bottom, carry.bottom) > Math.max(flap.y, carry.y);
        const sameColumn = Math.min(flap.right, carry.right) > Math.max(flap.x, carry.x);
        const nextInRow = sameRow && Math.max(carry.x - flap.right, flap.x - carry.right) < Math.min(flap.width, carry.width) / 2;
        const nextInColumn = sameColumn && Math.max(carry.y - flap.bottom, flap.y - carry.bottom) < Math.min(flap.height, carry.height) / 2;
        if (nextInRow || nextInColumn) problems.push('Pick / drop beside Flap in ' + pad.id);
      }
      if (innerWidth > innerHeight && shown(document.getElementById('touch-first'))) {
        const stage = box(document.getElementById('board-stage')), pads = box(document.getElementById('touch-controls'));
        if (Math.abs(stage.width - stage.height) > 1 || stage.right > pads.left + 1)
          problems.push('landscape flight pads must sit beside the square board area');
      }
      const regions = ['canvas', 'mobile-hud'];
      if (document.getElementById('mobile-result').hidden || shown(document.getElementById('touch-controls'))) regions.push('touch-controls');
      const visibleRegions = regions.map(id => [id, box(document.getElementById(id))]);
      for (let i = 0; i < visibleRegions.length; i++) for (let j = i + 1; j < visibleRegions.length; j++) {
        const [an, a] = visibleRegions[i], [bn, b] = visibleRegions[j];
        if (Math.min(a.right, b.right) - Math.max(a.x, b.x) > 1 && Math.min(a.bottom, b.bottom) - Math.max(a.y, b.y) > 1) problems.push(an + ' overlaps ' + bn);
      }
      for (const [name, rect] of visibleRegions) {
        if (rect.width <= 0 || rect.height <= 0 || rect.x < -0.5 || rect.y < -0.5 || rect.right > innerWidth + 0.5 || rect.bottom > innerHeight + 0.5) problems.push(name + ' outside the viewport');
      }
      const stage = box(document.getElementById('board-stage'));
      for (const id of ['mobile-dialog', 'network-interruption']) {
        const element = document.getElementById(id);
        if (!shown(element)) continue;
        const d = box(element);
        if (d.x < stage.x - 1 || d.right > stage.right + 1 || d.y < stage.y - 1 || d.bottom > stage.bottom + 1) problems.push(id + ' outside the board');
      }
      const texts = [...document.querySelectorAll('#game-shell *, #network-bar *')].filter(element => shown(element)
        && [...element.childNodes].some(node => node.nodeType === 3 && node.textContent.trim()));
      for (const element of texts) {
        const style = getComputedStyle(element);
        if (parseFloat(style.fontSize) < 11.5) problems.push('text below 12px ' + label(element) + ' ' + style.fontSize);
        if (!/Lobby Pixel/.test(style.fontFamily) && !element.closest('#solo-fallback-note')) problems.push('not the pixel font ' + label(element));
      }
    }
    return problems;
  })()`);
}

// All samples run in one browser task. Restore the live page before the next game frame.
function sampleLayouts(evaluate, sample) {
  return layoutProblems(expression => evaluate(`(${sample})(() => ${expression})`));
}

// The HUD also serves longer drills that scroll. The pawn lesson must fit before scrolling.
function pawnLessonProblems(evaluate) {
  return sampleLayouts(evaluate, inspect => {
    const problems = inspect();
    if (!document.body.classList.contains('mobile')) return problems;
    const hud = document.getElementById('mobile-hud');
    const title = document.getElementById('mobile-lesson-title');
    const instruction = document.getElementById('mobile-lesson-instruction');
    const original = [title.textContent, instruction.textContent];
    for (const side of ['WHITE', 'BLACK']) {
      for (const action of ['FLY', 'PICKUP', 'DELIVER']) {
        const stage = 'lesson.' + side + '_' + action;
        title.textContent = FlappyText.get('flight-school', stage + '.title');
        instruction.textContent = FlappyText.get('flight-school', stage + '.touchInstruction');
        if (hud.scrollHeight > hud.clientHeight + 1) problems.push(stage + ' requires scrolling the lesson controls');
      }
    }
    [title.textContent, instruction.textContent] = original;
    return problems;
  });
}

function lobbyPanelProblems(evaluate) {
  return sampleLayouts(evaluate, inspect => {
    const problems = inspect(), byId = id => document.getElementById(id);
    const check = name => problems.push(...inspect().map(issue => name + ': ' + issue));
    const welcome = byId('welcome');
    welcome.classList.add('menu-open');
    check('settings and skins');
    if (document.body.classList.contains('mobile') && /R keeps colors/.test(welcome.querySelector('.settings-note').innerText))
      problems.push('keyboard rematch instructions in touch settings');
    welcome.classList.remove('menu-open');
    window.setLobbyLevelOpen(true);
    if (!byId('level-panel').contains(document.activeElement) || byId('matchmake').getClientRects().length)
      problems.push('opponent picker must receive focus without underlying mode controls');
    check('level picker');
    window.setLobbyLevelOpen(false);
    window.setLobbyChallengeOpen(true);
    check('challenge');
    window.setLobbyChallengeOpen(false);
    for (const [card, state] of [['share-room', 'waiting'], ['invite-card', 'invited'], ['search-room', 'searching']]) {
      document.body.dataset.roomState = state;
      byId(card).hidden = false;
      check(state);
      byId(card).hidden = true;
    }
    delete document.body.dataset.roomState;
    welcome.scrollTop = 0;
    return problems;
  });
}

// Exercise worst-case text through the real presentation interfaces. Live peer voting
// and status selection have separate coverage on both sides of an actual channel.
function resultProblems(evaluate) {
  return sampleLayouts(evaluate, inspect => {
    const problems = inspect();
    if (!document.body.classList.contains('mobile')) return problems;
    const byId = id => document.getElementById(id), current = FlappySocial.current();
    const text = (ns, key, args) => FlappyText.get(ns, key, args);
    const check = name => problems.push(...inspect().map(issue => name + ': ' + issue));
    document.body.classList.add('online');
    byId('network-bar').hidden = false;
    // Promotion ownership and waiting notice while pads are disabled.
    const history = byId('history-summary').dataset;
    history.ended = 'false';
    const state = { turn: 'WHITE', white: '0:42', black: '1:00' };
    FlappyMobile.present({ ...state, ownSide: 'WHITE' });
    FlappyNetwork.interruption(text('network', 'notice.unstable.away', { seconds: 12, limit: 20 }));
    check('opponent away and not replying');
    FlappyNetwork.interruption('');
    for (const ownSide of ['WHITE', 'BLACK']) {
      FlappyMobile.present({ ...state, ownSide, promotion: true });
      check('promotion on ' + ownSide);
    }
    history.ended = 'true';
    FlappyMobile.present({ ...state, promotion: false, result: current.outcome, reason: current.reason });
    for (const [role, side] of [['host', 'White'], ['guest', 'Black']]) {
      byId('player-role').textContent = text('network', 'bar.role', { side: text('network', 'bar.role.' + side.toLowerCase()) });
      byId('network-health').textContent = text('network', 'health.unstable');
      byId('network-status').textContent = text('network', 'status.slow', { status: text('network', 'bar.role.' + role), latency: 1234 });
      check(role + ' slow');
      byId('network-status').textContent = text('network', 'status.interrupted.timed');
      check(role + ' interrupted');
      byId('network-status').textContent = text('match', 'rematch.differ');
      FlappySocial.describe({ ...current, mode: 'ONLINE', online: true, score: '99.5–100.5',
        line: 'Moves 174 · Score YOU 99.5 - 100.5 OPP', own: 'SWAP', other: 'AGAIN',
        ownLabel: 'YOU: SWAP COLORS', otherLabel: 'OPPONENT: PLAY AGAIN' });
      check(role + ' conflicting votes');
    }
    byId('result-share').hidden = false;
    byId('result-share-text').hidden = false;
    byId('share-feedback').textContent = text('lobby', 'share.result.manual');
    check('manual share');
    byId('result-share-text').hidden = true;
    byId('share-feedback').textContent = '';
    FlappySocial.describe(current);
    byId('network-bar').hidden = true;
    document.body.classList.remove('online');
    return problems;
  });
}

// Lobby and local play at every release size: inside the viewport and safe area,
// no horizontal scroll, readable text and separated 44px targets.
export async function checkLayoutMatrix(page, label, { advance = async () => {}, inspect = layoutProblems } = {}) {
  const { send, evaluate, until } = page;
  const zero = { top: 0, left: 0, bottom: 0, right: 0 };
  for (const screen of LAYOUT_SIZES) {
    await send('Emulation.setTouchEmulationEnabled', { enabled: screen.mobile, maxTouchPoints: 5 });
    await send('Emulation.setDeviceMetricsOverride', { width: screen.width, height: screen.height,
      deviceScaleFactor: screen.scale, mobile: screen.mobile });
    const phone = screen.mobile && Math.min(screen.width, screen.height) < 600;
    const notch = screen.height > screen.width ? { top: 47, left: 0, bottom: 34, right: 0 }
      : { top: 0, left: 47, bottom: 21, right: 47 };
    for (const safe of phone ? [zero, notch] : [zero]) {
      await send('Emulation.setSafeAreaInsetsOverride', { insets: safe });
      await until(async () => { await advance(); return evaluate(`innerWidth === ${screen.width} && innerHeight === ${screen.height}
        && document.body.classList.contains('mobile') === ${screen.mobile || screen.width <= 720}
        && (!document.body.dataset.game || Math.abs(document.getElementById('canvas').width
        - document.getElementById('canvas').getBoundingClientRect().width) < 1)`); }, `resizing ${label} to ${screen.width}x${screen.height}`);
      assert.deepEqual(await inspect(evaluate), [], `${label} at ${screen.width}x${screen.height} insets ${JSON.stringify(safe)}`);
    }
  }
  await send('Emulation.setSafeAreaInsetsOverride', { insets: zero });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true });
  // Callers tap right after this returns, so wait until the restored phone layout is in place.
  await until(async () => { await advance(); return evaluate(`innerWidth === 390 && innerHeight === 844
    && document.body.classList.contains('mobile') && (!document.body.dataset.game || Math.abs(document.getElementById('canvas').width
    - document.getElementById('canvas').getBoundingClientRect().width) < 1)`); }, `restoring ${label} to 390x844`);
}

// Call on either touch peer at timeout or after a vote has reached both screens.
export async function checkPeerResultLayout(page) {
  assert.equal(await page.evaluate("!document.getElementById('mobile-result').hidden"), true);
  assert.deepEqual(await layoutProblems(page.evaluate), [], 'Online choices must be visible before scrolling');
}
