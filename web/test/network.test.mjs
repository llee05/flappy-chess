import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';
import { contentText } from './dom-fixture.mjs';

const source = await readFile(new URL('../src/main/webapp/network.js', import.meta.url), 'utf8');
const protocol = 123;
const room = 'flappychess-' + 'a'.repeat(32);

// Exercise the real lobby/data/status code without a browser, WebRTC, or a render loop.
async function inviteLobby(host = false, startProtocol = protocol) {
  const elements = new Map();
  const element = id => {
    if (!elements.has(id)) elements.set(id, {
      hidden: false, value: '', textContent: '', listeners: new Map(),
      addEventListener(name, callback) { this.listeners.set(name, callback); },
      focus() {}
    });
    return elements.get(id);
  };
  const readyLabels = [];
  const dataset = new Proxy({}, {
    set(target, key, value) {
      if (key === 'game' && value === 'ready') readyLabels.push(target.timeControl);
      target[key] = value;
      return true;
    }
  });
  class Events {
    listeners = new Map();
    on(name, callback) {
      const callbacks = this.listeners.get(name) || [];
      callbacks.push(callback);
      this.listeners.set(name, callbacks);
    }
    emit(name, value) { for (const callback of this.listeners.get(name) || []) callback(value); }
  }
  const makeCandidate = (version = protocol, open = true) => {
    const candidate = new Events();
    Object.assign(candidate, { open, metadata: { app: 'flappy-chess', protocol: version }, sent: [], closed: false,
      send(data) { this.sent.push(JSON.parse(data)); }, close() { this.closed = true; this.emit('close'); } });
    return candidate;
  };
  const candidate = makeCandidate();
  const timeouts = [];
  const peers = [];
  class Peer extends Events {
    constructor() { super(); peers.push(this); }
    connect() { return candidate; }
  }
  const window = { RTCPeerConnection: {}, addEventListener() {}, FlappyText: await contentText() };
  const starts = [];
  vm.runInNewContext(source, {
    window, Peer, URL, URLSearchParams,
    location: { href: 'https://example.test/flappy-chess/', hash: '' },
    crypto: { randomUUID: () => 'b'.repeat(32) },
    document: {
      body: { dataset, classList: { add() {} } },
      getElementById: element,
      createElement: () => ({}),
      head: { appendChild: script => script.onload() }
    },
    setTimeout(callback, delay) { timeouts.push({ callback, delay }); }, clearTimeout() {}, setInterval() {}, clearInterval() {}
  });
  const network = window.FlappyNetwork;
  network.install((host, quickMatch) => starts.push({ host, quickMatch }), protocol);
  if (host === 'idle') return { network, peers, timeouts, element, dataset };
  element('room').value = room;
  if (host) element('host').listeners.get('click')();
  else element('join-form').listeners.get('submit')({ preventDefault() {} });
  await Promise.resolve(); // Resolve the mocked library load, without a timing delay.
  peers[0].emit('open');
  if (host) return { network, peers, makeCandidate, timeouts, element, dataset, starts };
  candidate.emit('data', JSON.stringify({ type: 'match-start', protocol: startProtocol }));
  assert.deepEqual(starts, startProtocol === protocol ? [{ host: false, quickMatch: false }] : []);
  assert.equal(dataset.connection, startProtocol === protocol ? 'open' : 'closed');
  assert.equal(dataset.game, undefined, 'match-start must only load the board');
  return { network, candidate, dataset, readyLabels, starts };
}

const inviteGuest = version => inviteLobby(false, version);

for (const label of ['1+5', 'UNTIMED', '60+60', '5+0']) {
  test(`delayed ${label} snapshot publishes its label before ready, without another frame`, async () => {
    const { network, candidate, dataset, readyLabels } = await inviteGuest();
    // A guest frame has displayed the temporary default while awaiting the host.
    dataset.timeControl = '5+0';
    network.renderStatus('Waiting', false, false, 'BLACK', '5+0');
    assert.equal(dataset.game, undefined);
    // PeerGame calls status immediately after PeerMatch restores the first state.
    network.bind(() => network.renderStatus('Playing', false, true, 'BLACK', label), () => {}, () => {});
    candidate.emit('data', JSON.stringify({ type: 'state' }));
    assert.equal(dataset.game, 'ready');
    assert.equal(dataset.timeControl, label);
    assert.deepEqual(readyLabels, [label], 'readiness must never expose the placeholder label');
  });

  test(`queued ${label} snapshot publishes settings during bind before the first frame`, async () => {
    const { network, candidate, dataset, readyLabels } = await inviteGuest();
    candidate.emit('data', JSON.stringify({ type: 'state' }));
    assert.equal(dataset.game, undefined);
    network.bind(() => network.renderStatus('Playing', false, true, 'BLACK', label), () => {}, () => {});
    assert.equal(dataset.timeControl, label);
    assert.deepEqual(readyLabels, [label]);
  });
}

test('incompatible invite start never launches a game', async () => {
  const { network, dataset, readyLabels } = await inviteGuest(protocol - 1);
  network.renderStatus('Playing', false, true, 'BLACK', '1+5');
  assert.equal(dataset.connection, 'closed');
  assert.equal(dataset.game, undefined);
  assert.deepEqual(readyLabels, []);
});

test('repeated match-start cannot launch a second board or mark the guest ready', async () => {
  const { candidate, dataset, starts } = await inviteGuest();
  candidate.emit('data', JSON.stringify({ type: 'match-start', protocol }));
  assert.deepEqual(starts, [{ host: false, quickMatch: false }]);
  assert.equal(dataset.game, undefined);
});

for (const active of [false, true]) {
  for (const open of [false, true]) {
    test(`incompatible extra peer leaves ${active ? 'active' : 'waiting'} invite host intact (open=${open})`, async () => {
      const { peers, makeCandidate, timeouts, element, dataset, starts, network } = await inviteLobby(true);
      const host = peers[0];
      const opponent = makeCandidate();
      if (active) host.emit('connection', opponent);
      let disconnects = 0;
      network.bind(() => {}, () => disconnects++, () => {});
      const extra = makeCandidate(protocol - 1, open);
      host.emit('connection', extra);
      if (!open) extra.emit('open');
      for (const task of timeouts.filter(task => task.delay === 200)) task.callback();
      assert.equal(extra.sent[0].type, 'busy');
      assert.match(extra.sent[0].reason, /versions differ/);
      assert.equal(extra.closed, true);
      assert.equal(disconnects, 0);
      assert.notEqual(dataset.connection, 'closed');
      assert.equal(element('failure-message').textContent, '');
      if (!active) host.emit('connection', opponent);
      assert.deepEqual(starts, [{ host: true, quickMatch: false }]);
      assert.equal(dataset.connection, 'open');
      assert.equal(opponent.closed, false);
    });
  }
}

test('invalid invite explains how to retry without opening a connection', async () => {
  const { element, peers } = await inviteLobby('idle');
  element('room').value = 'not-an-invite';
  element('join-form').listeners.get('submit')({ preventDefault() {} });
  assert.match(element('status').textContent, /Paste a Flappy Chess room link or room code/);
  assert.equal(peers.length, 0);
});

for (const cancelled of [false, true]) {
  test(`${cancelled ? 'cancelled' : 'fruitless'} search retains explanatory lobby feedback`, async () => {
    const { network, timeouts, element } = await inviteLobby('idle');
    await network.findMatch();
    if (cancelled) network.cancelSearch();
    else timeouts.find(task => task.delay === 60000).callback();
    assert.equal(element('search-room').hidden, true);
    assert.equal(element('matchmake').disabled, false);
    assert.match(element('status').textContent, cancelled ? /Search cancelled/ : /No online opponent found/);
  });
}
