import assert from 'node:assert/strict';

// A friend's first data channel fails before it opens, the way an ICE failure ends it,
// over real WebRTC between a desktop room creator and a phone guest. The retry
// feedback must be on the card each player is looking at, and the redial must start
// the match whether or not the creator saw the first dial fail.

// Holds this page's next data channel dial without ICE candidates, so it can never
// open, and lets the test end it through PeerJS's own ICE-failure path. Only a
// connection that negotiates (sets an ICE candidate handler) is held, not PeerJS's
// feature probes; every later connection is native.
const holdNextDial = page => page.evaluate(`(() => {
  const Native = window.RTCPeerConnection;
  const handler = Object.getOwnPropertyDescriptor(Native.prototype, 'onicecandidate');
  window.RTCPeerConnection = function (...args) {
    const connection = new Native(...args);
    Object.defineProperty(connection, 'onicecandidate', { configurable: true, get() { return handler.get.call(this); },
      set(value) {
        if (window.heldDial) { handler.set.call(this, value); return; }
        window.heldDial = this;
        window.RTCPeerConnection = Native;
        this.addIceCandidate = () => Promise.resolve();
      } });
    return connection;
  };
  window.RTCPeerConnection.prototype = Native.prototype;
})()`);
const failHeldDial = page => page.evaluate(`(() => {
  const connection = window.heldDial;
  Object.defineProperty(connection, 'iceConnectionState', { configurable: true, get: () => 'failed' });
  connection.oniceconnectionstatechange?.(new Event('iceconnectionstatechange'));
})()`);
// Text of an element only while a player can see it: rendered, not visibility-hidden, on screen.
const shown = (page, id) => page.evaluate(`(() => {
  const element = document.getElementById(${JSON.stringify(id)});
  if (!element?.checkVisibility({ visibilityProperty: true, opacityProperty: true })) return '';
  const rect = element.getBoundingClientRect();
  return rect.width > 0 && rect.height > 0 && rect.bottom > 0 && rect.top < innerHeight ? element.textContent : '';
})()`);
const failed = page => page.evaluate("document.getElementById('connection-failure').hidden === false");

// An invite link loads PeerJS on arrival; a dial is held only after its feature probes ran.
async function openLobby(page, url, invited = false) {
  await page.send('Page.navigate', { url });
  await page.until(() => page.evaluate(`document.getElementById('host')?.disabled === false${invited ? ' && !!window.Peer' : ''}`),
    'loading the lobby');
}

async function started(host, guest, label) {
  for (const [page, side] of [[host, 'WHITE'], [guest, 'BLACK']]) {
    await page.until(async () => {
      assert.equal(await failed(page), false, `${label}, ${side}: ` + await page.evaluate("document.getElementById('failure-message').textContent"));
      return page.evaluate("document.body.dataset.game === 'ready' && document.body.dataset.connection === 'open'");
    }, `${label}: starting the match as ${side}`);
    assert.equal(await page.evaluate('document.body.dataset.side'), side);
  }
}

export async function checkConnectionRetry(browser) {
  const host = await browser.page(), guest = await browser.page();
  await guest.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true });
  await guest.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  const retrying = /^The connection to your friend failed\. Retrying \(2 of 3\)\.\.\.$/;

  for (const creatorSees of [true, false]) {
    const label = creatorSees ? 'both players see the failed dial' : 'only the friend sees the failed dial';
    if (!creatorSees) {
      await host.send('Emulation.setDeviceMetricsOverride', { width: 568, height: 320, deviceScaleFactor: 2, mobile: true });
      await host.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
    }
    await openLobby(host, browser.url);
    await host.evaluate("document.getElementById('host').click()");
    await host.until(() => host.evaluate("document.body.dataset.roomState === 'waiting'"), `${label}: creating a room`);
    if (creatorSees) await holdNextDial(host);
    await openLobby(guest, await host.evaluate("document.getElementById('invite-link').value"), true);
    await holdNextDial(guest);
    await guest.evaluate("document.getElementById('invite-join').click()");
    // The offer reached the creator and its answer came back: both sides hold an unopened dial.
    await guest.until(() => guest.evaluate('!!window.heldDial?.remoteDescription'), `${label}: exchanging the first offer`);
    await host.until(() => host.evaluate("document.body.dataset.roomState === 'connecting'"), `${label}: creator receiving the first dial`);

    if (creatorSees) {
      await failHeldDial(host);
      await host.until(async () => /^Your friend's connection failed\. Keep this room open/.test(await shown(host, 'room-status')),
        `${label}: telling the creator on the room card`);
      assert.equal(await shown(host, 'status'), '', 'The covered lobby status line is not where the creator looks');
      assert.equal(await host.evaluate('document.body.dataset.roomState'), 'waiting');
      assert.equal(await failed(host), false, 'The room stays open for the retry');
      await host.screenshot('online-retry-creator');
    }
    await failHeldDial(guest);
    await guest.until(async () => retrying.test(await shown(guest, 'invite-status')), `${label}: telling the friend on the invite card`);
    assert.equal(await shown(guest, 'status'), '', 'The covered lobby status line is not where the friend looks');
    assert.equal(await failed(guest), false, 'No failure while retrying');
    if (!creatorSees) await guest.screenshot('online-retry-friend');

    await started(host, guest, label);
    for (const [page, role] of [[host, 'Creator'], [guest, 'Guest']]) {
      const touch = page === guest || !creatorSees;
      await page.until(async () => {
        const guidance = await shown(page, 'network-status');
        if (!touch) return guidance.includes('A/D or arrows');
        if (guidance !== role) return false;
        return page.evaluate(`(() => {
          const status = document.getElementById('network-status');
          return status.scrollWidth <= status.clientWidth;
        })()`);
      }, label + ': ' + role + ' sees guidance for their controls');
    }
    for (const page of [host, guest]) {
      await page.evaluate("document.getElementById('leave-room').click()");
      await page.until(() => page.evaluate("!document.body?.dataset.game && document.getElementById('host')?.disabled === false"), `${label}: leaving`);
    }
  }
  await Promise.all([host.close(), guest.close()]);
  console.log('Connection retry checks passed: visible feedback on both cards, redial with and without the creator noticing.');
}
