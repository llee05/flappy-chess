import assert from 'node:assert/strict';
import { sleep } from './browser.mjs';
import { touchControls } from './touch.mjs';
import { desktopBird, desktopBirdY, flyToRank } from './flight.mjs';
import { checkLayoutMatrix, layoutProblems } from './mobile.mjs';

// White promotes on e8 and mates: the pawn starts under e8, above the bird's e2 start.
const PROMOTION_MATE = 'k7/4P3/1K6/8/8/8/8/8 w - - 0 1';

const failed = page => page.evaluate("document.getElementById('connection-failure').hidden === false");
const failureText = page => page.evaluate("document.getElementById('failure-message').textContent");
const notice = page => page.evaluate("(() => { const n = document.getElementById('network-interruption'); return n.hidden ? '' : n.textContent; })()");
const badge = page => page.evaluate("document.getElementById('network-health').textContent");
// True when a touch at the element's center would land on that element.
const hitTarget = selector => `(() => {
  const element = document.querySelector(${JSON.stringify(selector)});
  const rect = element?.getBoundingClientRect();
  if (!rect?.width || !rect.height) return false;
  return element.contains(document.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2));
})()`;
const summary = page => page.evaluate(`(() => { const s = document.getElementById('match-summary');
  return { ...s.dataset, promotion: String(s.textContent.includes('Choose promotion')) }; })()`);

// A friend room between a desktop creator and a phone guest, on fresh browsers.
async function room(browser, { fen } = {}) {
  const host = await browser.page(), guest = await browser.page();
  if (fen) await host.send('Page.addScriptToEvaluateOnNewDocument', { source: `window.FLAPPY_TEST_POSITION = ${JSON.stringify(fen)};` });
  await guest.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true });
  await guest.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  const open = async (page, url) => {
    await page.send('Page.navigate', { url });
    await page.until(() => page.evaluate("document.getElementById('host')?.disabled === false"), 'loading lobby');
  };
  await open(host, browser.url);
  await host.evaluate("document.getElementById('host').click()");
  await host.until(() => host.evaluate("!!document.getElementById('invite-link').value"), 'creating a room');
  await open(guest, await host.evaluate("document.getElementById('invite-link').value"));
  await guest.evaluate("document.getElementById('join').click()");
  for (const [page, side] of [[host, 'WHITE'], [guest, 'BLACK']]) {
    try {
      await page.until(async () => {
        assert.equal(await failed(page), false, await failureText(page));
        return page.evaluate("document.body.dataset.game === 'ready' && document.body.dataset.connection === 'open'");
      }, `starting the reliability room as ${side}`);
    } catch (error) {
      const state = page => page.evaluate("JSON.stringify({ status: document.getElementById('status')?.textContent, ...document.body.dataset })").catch(String);
      error.message += `\nCreator: ${await state(host)}\nGuest: ${await state(guest)}`;
      throw error;
    }
  }
  return { host, guest };
}

// Headless pages are always visible, so a background tab is emulated the way the
// page observes one: document.hidden, visibilityState and a visibilitychange event.
const setHidden = (page, hidden) => page.evaluate(`(() => {
  Object.defineProperty(document, 'hidden', { configurable: true, get: () => ${hidden} });
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => '${hidden ? 'hidden' : 'visible'}' });
  document.dispatchEvent(new Event('visibilitychange'));
})()`);

// A frozen tab, as a phone does to a backgrounded browser: no script, timers or frames run.
const freeze = async page => { await page.send('Debugger.enable'); await page.send('Debugger.pause'); };
const thaw = page => page.send('Debugger.resume');

// Board x of the e-file's center, where White's bird starts and the pawn waits.
const E_FILE = 450;

// Black rests against the top edge above e8, where it would bump White's pawn
// loose, so the guest holds right until the creator's board shows Black clear of
// the e-file (center at least 150px from it), however slowly frames arrive.
async function clearTheEFile(host, guest) {
  const touch = touchControls(guest);
  await touch.down('[data-hold="D"]');
  try {
    await host.until(async () => {
      const black = await desktopBird(host, false);
      return black !== null && Math.abs(black.x - E_FILE) >= 150;
    }, 'steering Black clear of the e-file');
  } finally {
    await touch.up();
  }
}

async function flyToPromotion(host) {
  const birdY = () => desktopBirdY(host, true);
  const flap = () => host.press('Space', ' ', 32);
  const carry = () => host.press('KeyE', 'e', 69);
  for (let attempt = 0; attempt < 4; attempt++) {
    if ((await summary(host)).carrier !== 'White') {
      await flyToRank(host, { birdY, flap, white: true, top: 100, bottom: 200, label: 'flying White to e7' });
      await carry();
      try {
        await host.until(async () => (await summary(host)).carrier === 'White', 'picking up the e7 pawn', 2000);
      } catch { continue; /* The pickup landed outside e7; fly there again. */ }
    }
    // The board's top edge stops a rising bird without loosening its piece, so
    // White hovers there: a flap whenever it is not climbing keeps its center
    // within rank 8. Being in the square is then a steady state rather than a
    // brief peak, and slow frames or late inputs cannot carry the drop onto e7.
    // The drop is sent only after the bird is seen near the edge, and flapping
    // continues until the creator's board reports the promotion choice.
    let previous = null, lastFlap = 0, dropped = false;
    const hovering = Date.now();
    let outcome = null;
    while (!outcome && Date.now() - hovering < 15000) {
      const state = await summary(host);
      if (state.promotion === 'true') { outcome = 'promotion'; break; }
      if (dropped && state.carrier !== 'White') { outcome = 'cancelled'; break; }
      const y = await birdY();
      if (y === null) continue;
      const rising = previous !== null && y < previous - 1;
      previous = y;
      if (!dropped && y < 60) { await carry(); dropped = true; continue; }
      if (!rising && Date.now() - lastFlap > 250) { await flap(); lastFlap = Date.now(); }
    }
    if (outcome === 'promotion') return;
    // A drop that landed on e7 cancels the pickup; one that never left keeps carrying. Try again.
  }
  throw new Error('Could not reach the promotion square');
}

export async function checkReliability(browser) {
  // 1. A guest tab in the background, then frozen: the creator sees why play is quiet.
  {
    const { host, guest } = await room(browser);
    await setHidden(guest, true);
    await host.until(async () => /switched to another tab or app\. The match continues\./.test(await notice(host)), 'showing the away guest');
    assert.match(await badge(host), /^AWAY/);
    await host.screenshot('online-opponent-away');
    await freeze(guest);
    await host.until(async () => /^Your opponent is away and not replying \(\d+ s\)\. The match ends after 20 s/.test(await notice(host)),
      'counting down a silent away guest', 15000);
    await thaw(guest);
    await setHidden(guest, false);
    await host.until(async () => await notice(host) === '', 'clearing the away notice');
    assert.doesNotMatch(await badge(host), /AWAY|UNSTABLE/);
    // A visible but frozen guest is a connection problem, not an away player.
    await freeze(guest);
    await host.until(async () => /^Connection unstable: no reply for \d+ s\. The match ends after 20 s/.test(await notice(host)),
      'warning about a silent guest', 15000);
    assert.match(await badge(host), /^UNSTABLE/);
    assert.equal(await host.evaluate("document.getElementById('network-health').dataset.quality"), 'poor');
    await host.screenshot('online-connection-unstable');
    await thaw(guest);
    await host.until(async () => await notice(host) === '', 'recovering when the guest replies', 15000);
    await host.press('KeyE', 'e', 69);
    await guest.until(async () => (await summary(guest)).carrier === 'White', 'synchronizing after the guest recovers');

    // 2. The creator freezes: the guest is warned, then both resume the same match.
    await freeze(host);
    await guest.until(async () => /^Connection unstable/.test(await notice(guest)), 'warning the guest about a silent host', 15000);
    await guest.screenshot('online-host-silent');
    assert.deepEqual(await layoutProblems(guest.evaluate), [], 'The notice keeps the phone layout intact');
    await thaw(host);
    await guest.until(async () => /^Host interrupted\./.test(await notice(guest)), 'showing the host recovery', 15000);
    await guest.until(async () => await notice(guest) === '', 'resuming after the host recovers', 15000);
    for (const page of [host, guest]) assert.equal(await failed(page), false, 'Recovering hosts keep the match');
    assert.equal((await summary(guest)).carrier, 'White', 'The recovered match keeps its state');

    // The guest stays away past the heartbeat: the dialog names why the match ended.
    await setHidden(guest, true);
    await host.until(async () => /^AWAY/.test(await badge(host)), 'marking the guest away again');
    await freeze(guest);
    await host.until(() => failed(host), 'ending the match after the guest stays away', 40000);
    assert.match(await failureText(host), /^Your opponent stayed in another tab or app for too long/);
    assert.equal(await host.evaluate("document.getElementById('failure-title').textContent"), 'CONNECTION ENDED');
    await thaw(guest);
    await guest.until(() => failed(guest), 'ending the match for the returning guest', 30000);
    await Promise.all([host.close(), guest.close()]);
  }

  // 3. A disconnect while the creator chooses a promotion freezes the choice.
  {
    const { host, guest } = await room(browser, { fen: PROMOTION_MATE });
    await clearTheEFile(host, guest);
    await flyToPromotion(host);
    await guest.until(() => guest.evaluate("document.getElementById('mobile-dialog-note').textContent === 'Your opponent is choosing a piece.'"),
      'showing the guest that White is choosing');
    await guest.screenshot('online-promotion-waiting');
    await checkLayoutMatrix(guest, 'the online promotion dialog');
    await guest.evaluate("document.getElementById('leave-room').click()");
    await host.until(() => failed(host), 'ending the match when the guest leaves during promotion', 30000);
    assert.match(await failureText(host), /^Your opponent left/);
    const before = { ...await summary(host), clock: await host.evaluate("document.getElementById('white-time').textContent") };
    await host.press('KeyQ', 'q', 81);
    await sleep(2500);
    const after = { ...await summary(host), clock: await host.evaluate("document.getElementById('white-time').textContent") };
    assert.equal(after.promotion, 'true', 'A disconnected promotion cannot be completed');
    assert.equal(after.moves, before.moves);
    assert.equal(after.clock, before.clock, 'Clocks stop with the connection');
    await host.screenshot('online-promotion-disconnected');
    await Promise.all([host.close(), guest.close()]);
  }

  // 4. A rematch request cannot start a round once the other player has gone.
  {
    const { host, guest } = await room(browser, { fen: PROMOTION_MATE });
    const touch = touchControls(guest);
    await clearTheEFile(host, guest);
    await flyToPromotion(host);
    await host.press('KeyQ', 'q', 81);
    await guest.until(() => guest.evaluate("document.getElementById('history-summary').dataset.ended === 'true'"), 'synchronizing the promotion mate');
    await guest.until(() => guest.evaluate("!document.getElementById('mobile-result').hidden"), 'showing the guest result');
    await sleep(600);
    await checkLayoutMatrix(guest, 'the online result');
    // Tap only once the restored phone layout puts the button under its own center.
    await guest.until(() => guest.evaluate(hitTarget('#mobile-result [data-key="R"]')), 'laying out the guest result for a tap');
    await touch.tap('#mobile-result [data-key="R"]');
    await host.until(() => host.evaluate("/rematch/i.test(document.getElementById('network-status').textContent)"), 'delivering the guest rematch request');
    await host.press('Escape', 'Escape', 27);
    await guest.until(() => failed(guest), 'telling the guest that the creator left', 30000);
    assert.match(await failureText(guest), /^Your opponent left the match\./);
    await guest.screenshot('online-rematch-left');
    await sleep(800);
    assert.equal(await guest.evaluate("document.getElementById('series-summary').dataset.round"), '1', 'No round starts after a disconnect');
    assert.equal(await guest.evaluate("document.getElementById('history-summary').dataset.ended"), 'true');
    await Promise.all([host.close(), guest.close()]);
  }
  console.log('Reliability checks passed: away and frozen tabs, quality warnings, host recovery, promotion and rematch disconnects.');
}
