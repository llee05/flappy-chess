import assert from 'node:assert/strict';
import { sleep } from './browser.mjs';
import { touchControls } from './touch.mjs';

// A first-time friend match over real WebRTC: create, share, join from the invite card,
// finish, share the result from both layouts, and agree on a rematch.
export async function checkSocial(browser) {
  const host = await browser.page();
  const guest = await browser.page();
  await guest.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true });
  await guest.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  const touch = touchControls(guest);
  const failure = page => page.evaluate("document.getElementById('connection-failure').hidden === false");
  const open = async (page, url) => {
    await page.send('Page.navigate', { url });
    await page.until(() => page.evaluate("document.getElementById('host')?.disabled === false"), 'loading the lobby');
  };
  // Neither page offers a share sheet or clipboard permission until a check grants one.
  const denyShare = page => page.evaluate(`(() => {
    navigator.share = undefined;
    navigator.clipboard.writeText = () => Promise.reject(new DOMException('denied', 'NotAllowedError'));
  })()`);

  await open(host, browser.url);
  await host.evaluate("document.getElementById('match-minutes').value = '1'; document.getElementById('match-increment').value = '0'; document.getElementById('match-increment').dispatchEvent(new Event('change'))");
  await host.evaluate("document.getElementById('challenge').click()");
  await host.until(() => host.evaluate("document.activeElement?.id === 'host'"), 'focusing Create a room');
  await host.evaluate("document.getElementById('host').click()");
  await host.until(() => host.evaluate("document.body.dataset.roomState === 'waiting'"), 'waiting for a friend');
  const invite = await host.evaluate("document.getElementById('invite-link').value");
  assert.match(invite, /\/flappy-chess\/#room=flappychess-[a-f0-9]{32}$/, 'Invites stay relative to the project page');
  assert.equal(await host.evaluate("document.getElementById('room-clock').textContent"), '1 minutes per side. No bonus.');
  assert.equal(await host.evaluate("document.getElementById('room-status').textContent"),
    'You are White. Share the room link and wait for your friend.');
  assert.equal(await host.evaluate("document.activeElement.id"), 'share-invite');

  // Without navigator.share or clipboard permission, sharing selects the link for manual copying.
  await denyShare(host);
  await host.evaluate("document.getElementById('share-invite').click()");
  await host.until(() => host.evaluate("document.getElementById('room-status').textContent === 'Select and copy the room link above.'"), 'falling back to manual copying');
  assert.equal(await host.evaluate("document.activeElement.id"), 'invite-link');
  assert.equal(await host.evaluate("getSelection().toString() || document.activeElement.value.slice(document.activeElement.selectionStart, document.activeElement.selectionEnd)"), invite);
  await host.screenshot('social-room-manual-copy');

  // The friend opens the link, sees one Join friend action, and joins with a real tap.
  await open(guest, invite);
  assert.equal(await guest.evaluate('document.body.dataset.roomState'), 'invited');
  assert.equal(await guest.evaluate("document.getElementById('invite-card').hidden"), false);
  assert.equal(await guest.evaluate("document.querySelector('.lobby-menu-card').getBoundingClientRect().height > 0 && getComputedStyle(document.querySelector('.lobby-menu-card')).visibility"), 'hidden');
  await guest.screenshot('social-invite-card');
  await touch.tap('#invite-join');
  await host.until(() => host.evaluate("['connecting', 'ready'].includes(document.body.dataset.roomState)"), 'seeing the friend connect');
  const state = page => page.evaluate(`JSON.stringify({ room: document.body.dataset.roomState, game: document.body.dataset.game,
    connection: document.body.dataset.connection, status: document.getElementById('status').textContent,
    network: document.getElementById('network-status').textContent })`);
  for (const [page, side] of [[host, 'WHITE'], [guest, 'BLACK']]) {
    try {
      await page.until(async () => {
        assert.equal(await failure(page), false, await page.evaluate("document.getElementById('failure-message').textContent"));
        return page.evaluate("document.body.dataset.game === 'ready'");
      }, `starting the friend match as ${side}`, 60000);
    } catch (error) {
      console.error('Social start diagnostics:', side, 'host', await state(host), 'guest', await state(guest));
      throw error;
    }
    assert.equal(await page.evaluate('document.body.dataset.side'), side);
    assert.equal(await page.evaluate('document.body.dataset.timeControl'), '1+0');
    assert.equal(await page.evaluate('document.body.dataset.roomState'), 'ready');
  }

  // White never moves, so White's one-minute clock decides the round.
  const advance = async budget => {
    const starts = await Promise.all([host, guest].map(page => page.evaluate('performance.now()')));
    await Promise.all([host, guest].map(page => page.send('Emulation.setVirtualTimePolicy',
      { policy: 'advance', budget, maxVirtualTimeTaskStarvationCount: 1000 })));
    await Promise.all([host, guest].map((page, i) => page.until(async () =>
      await page.evaluate('performance.now()') >= starts[i] + budget - 1, 'advancing browser clock', 60000)));
  };
  // Virtual time pauses after each budget, so frames run only while a check pumps both pages.
  const pump = (page, check, message) => page.until(async () => {
    await advance(100);
    return check();
  }, message);
  for (let i = 0; i < 7; i++) {
    await advance(9000);
    await sleep(350);
  }
  const current = page => page.evaluate('window.FlappySocial.current()');
  for (const page of [host, guest]) {
    await pump(page, async () => (await current(page))?.ended === true, 'finishing the round on time');
  }
  for (const [page, score, shareScore] of [[host, 'YOU 0-1 OPP', 'me 0-1 opponent'], [guest, 'YOU 1-0 OPP', 'me 1-0 opponent']]) {
    const result = await current(page);
    assert.equal(result.mode, 'ONLINE');
    assert.equal(result.outcome, 'Black wins');
    assert.equal(result.reason, 'White ran out of time');
    assert.equal(result.moves, 0);
    assert.equal(result.score, score);
    assert.equal(result.shareScore, shareScore);
  }
  assert.equal(await host.evaluate("document.getElementById('result-share').hidden"), false, 'Desktop shows result sharing');
  assert.equal(await guest.evaluate("document.getElementById('mobile-result').hidden"), false, 'The phone result dialog is open');
  assert.equal(await guest.evaluate("document.getElementById('mobile-result-summary').textContent"),
    'Moves 0 · Score YOU 1-0 OPP\nYOU: DECIDING · OPPONENT: DECIDING');

  // The phone guest shares without a share sheet or clipboard: the text is shown selected.
  await denyShare(guest);
  // The result dialog ignores taps during its accidental-touch guard (450 ms of page time).
  await advance(600);
  await touch.tap('#mobile-share-result');
  await pump(guest, () => guest.evaluate("document.getElementById('share-feedback').textContent === 'Select and copy the result text.'"), 'showing the manual result text');
  const manual = await guest.evaluate("document.getElementById('result-share-text').value");
  assert.equal(manual, `Flappy Chess, online match: Black wins. White ran out of time. Moves: 0. Score: me 1-0 opponent. ${browser.url}`);
  assert.doesNotMatch(manual, /room=|flappychess-/);
  assert.equal(await guest.evaluate("document.getElementById('result-share').hidden"), false);
  await guest.screenshot('social-result-guest-manual');

  // The host's share sheet receives the result and the site link only.
  await host.evaluate("window.sharedResult = null; navigator.share = data => { window.sharedResult = data; return Promise.resolve(); }");
  await host.evaluate("document.getElementById('share-result').click()");
  await pump(host, () => host.evaluate('!!window.sharedResult'), 'sharing the host result');
  assert.deepEqual(await host.evaluate('window.sharedResult'), { title: 'Flappy Chess result',
    text: 'Flappy Chess, online match: Black wins. White ran out of time. Moves: 0. Score: me 0-1 opponent.', url: browser.url });

  // Rematch: the host sees the guest's choice before agreeing, and the existing R/X rule decides.
  await touch.tap('#mobile-result [data-key="R"]');
  await pump(host, async () => (await current(host)).other === 'AGAIN', 'showing the guest rematch choice to the host');
  assert.equal((await current(host)).otherLabel, 'OPPONENT: PLAY AGAIN');
  await pump(guest, async () => (await current(guest)).own === 'AGAIN', 'marking the guest choice');
  assert.equal(await guest.evaluate("document.querySelector('#mobile-result [data-key=\"R\"]').getAttribute('aria-pressed')"), 'true');
  await host.screenshot('social-rematch-offered');
  await host.press('KeyX', 'x', 88);
  await pump(guest, async () => (await current(guest)).other === 'SWAP', 'showing a different host choice to the guest');
  // The guest can see the host's choice before the host's own status line is next drawn.
  await pump(host, () => host.evaluate("/choices differ/i.test(document.getElementById('network-status').textContent)"),
    'telling the host that the choices differ');
  assert.equal(await host.evaluate("document.getElementById('series-summary').dataset.round"), '1', 'Different choices never start a round');
  await guest.screenshot('social-rematch-differ');
  await host.press('KeyR', 'r', 82);
  for (const page of [host, guest]) {
    await pump(page, () => page.evaluate("document.getElementById('series-summary').dataset.round === '2'"), 'agreeing to keep colors');
    assert.equal(await page.evaluate("document.getElementById('history-summary').dataset.ended"), 'false');
    assert.equal(await page.evaluate("document.getElementById('series-summary').dataset.secondPoints"), '1');
  }
  assert.equal(await host.evaluate('document.body.dataset.side'), 'WHITE', 'Play again keeps colors');
  await pump(host, () => host.evaluate("document.getElementById('result-share').hidden"), 'hiding result sharing in the new round');
  assert.equal(await failure(host), false);
  assert.equal(await failure(guest), false);
  await host.evaluate("document.getElementById('leave-room').click()");
  await pump(guest, () => failure(guest), 'ending the guest match after the host leaves');
  console.log('Social checks passed: invite card, sharing fallbacks, result sharing and rematch choices.');
}
