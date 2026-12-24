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

// Connection recovery and failure reasons, against the real network.js with a scripted PeerJS.
async function connection({ host = false } = {}) {
  const elements = new Map();
  const element = id => {
    if (!elements.has(id)) elements.set(id, {
      hidden: false, value: '', textContent: '', disabled: false, listeners: new Map(),
      addEventListener(name, callback) { this.listeners.set(name, callback); }, focus() {}
    });
    return elements.get(id);
  };
  class Events {
    listeners = new Map();
    on(name, callback) { this.listeners.set(name, [...(this.listeners.get(name) || []), callback]); }
    emit(name, value) { for (const callback of this.listeners.get(name) || []) callback(value); }
  }
  const channel = id => Object.assign(new Events(), { peer: id, open: false, metadata: { app: 'flappy-chess', protocol },
    sent: [], closed: false, send(data) { this.sent.push(JSON.parse(data)); },
    close() { this.closed = true; this.open = false; this.emit('close'); } });
  const dials = [], peers = [], timeouts = [], starts = [], reloads = [];
  class Peer extends Events {
    destroyed = false; disconnected = false;
    constructor() { super(); peers.push(this); }
    connect(id, options) { const dial = channel(id); dial.metadata = options.metadata; dials.push(dial); return dial; }
    destroy() { this.destroyed = true; }
  }
  const dataset = {};
  const window = { RTCPeerConnection: {}, addEventListener() {}, FlappyText: await contentText() };
  vm.runInNewContext(source, {
    window, Peer, URL, URLSearchParams, history: { replaceState() {} },
    location: { href: 'https://example.test/flappy-chess/', hash: '', reload: () => reloads.push(true) },
    crypto: { randomUUID: () => 'b'.repeat(32) },
    document: { body: { dataset, classList: { add() {} } }, getElementById: element, createElement: () => ({}),
      head: { appendChild: script => script.onload() } },
    setTimeout(callback, delay) { timeouts.push({ callback, delay }); }, clearTimeout() {}, setInterval() {}, clearInterval() {}
  });
  const network = window.FlappyNetwork;
  network.install((isHost, quickMatch) => starts.push({ isHost, quickMatch }), protocol);
  element('connection-failure').hidden = true;
  element('room').value = room;
  if (host) element('host').listeners.get('click')();
  else element('join-form').listeners.get('submit')({ preventDefault() {} });
  await Promise.resolve();
  peers[0].emit('open');
  const due = delay => { for (const task of timeouts.splice(0).filter(task => task.delay === delay)) task.callback(); };
  return { network, element, dataset, peers, dials, timeouts, starts, reloads, channel, due };
}

test('a guest whose data channel fails before the match redials twice, then explains', async () => {
  const { element, dials, due, starts } = await connection();
  assert.equal(dials.length, 1);
  dials[0].emit('error', { type: 'negotiation-failed' });
  dials[0].emit('close');
  assert.match(element('status').textContent, /Retrying \(2 of 3\)/);
  assert.equal(element('connection-failure').hidden, true, 'No failure while retrying');
  due(1000);
  assert.equal(dials.length, 2);
  assert.equal(dials[1].peer, room);
  assert.equal(JSON.stringify(dials[1].metadata), JSON.stringify({ app: 'flappy-chess', protocol }));
  dials[1].emit('close');
  assert.match(element('status').textContent, /Retrying \(3 of 3\)/);
  due(1000);
  dials[2].emit('close');
  assert.equal(element('connection-failure').hidden, false);
  assert.equal(element('failure-title').textContent, 'COULD NOT CONNECT');
  assert.match(element('failure-message').textContent, /Your friend could not connect/);
  assert.equal(starts.length, 0);
});

test('a room creator keeps the room open for a friend whose first dial failed', async () => {
  const { network, peers, channel, element, starts } = await connection({ host: true });
  const first = channel('guest'), second = channel('guest');
  peers[0].emit('connection', first);
  first.emit('close');
  assert.equal(element('connection-failure').hidden, true);
  assert.match(element('status').textContent, /Keep this room open/);
  peers[0].emit('connection', second);
  assert.equal(second.sent.length, 0, 'The retry is accepted, not rejected as a third player');
  second.open = true;
  second.emit('open');
  assert.equal(JSON.stringify(starts), JSON.stringify([{ isHost: true, quickMatch: false }]));
  assert.equal(second.sent[0].type, 'match-start');
  network.bind(() => {}, () => {}, () => {});
});

test('an opponent who leaves on purpose is named, and a lost network route is explained', async () => {
  for (const [event, expected] of [['bye', /Your opponent left the match\./], ['route', /network route to your opponent failed/]]) {
    const { network, dials, element } = await connection();
    const dial = dials[0];
    dial.emit('data', JSON.stringify({ type: 'match-start', protocol }));
    let disconnected = '';
    network.bind(() => {}, reason => { disconnected = reason; }, () => {});
    if (event === 'bye') dial.emit('data', JSON.stringify({ type: 'bye' }));
    else { dial.emit('error', { type: 'negotiation-failed' }); dial.emit('close'); }
    assert.match(element('failure-message').textContent, expected);
    assert.equal(element('failure-title').textContent, 'CONNECTION ENDED');
    assert.equal(disconnected, element('failure-message').textContent);
  }
});

test('leaving says goodbye on the data channel before closing it', async () => {
  const { network, dials, peers, timeouts, reloads } = await connection();
  const dial = dials[0];
  dial.open = true;
  dial.emit('data', JSON.stringify({ type: 'match-start', protocol }));
  network.leave();
  assert.equal(JSON.stringify(dial.sent.at(-1)), JSON.stringify({ type: 'bye' }));
  assert.equal(peers[0].destroyed, false, 'The goodbye gets a moment to leave');
  timeouts.find(task => task.delay === 150).callback();
  assert.equal(peers[0].destroyed, true);
  assert.equal(reloads.length, 1);
});

test('presence keeps only its latest report while the game loads and arrives after queued data', async () => {
  const { network, dials } = await connection();
  const dial = dials[0];
  dial.open = true;
  dial.emit('data', JSON.stringify({ type: 'match-start', protocol }));
  const presence = hidden => JSON.stringify({ version: protocol, type: 'presence', hidden });
  dial.emit('data', JSON.stringify({ version: protocol, type: 'ready' }));
  for (let i = 0; i < 300; i++) dial.emit('data', presence(i % 2 === 0));
  const received = [];
  network.bind(data => received.push(JSON.parse(data)), () => {}, () => {});
  assert.deepEqual(received.map(packet => packet.type), ['ready', 'presence']);
  assert.equal(received[1].hidden, false);
  network.presence(true);
  assert.equal(JSON.stringify(dial.sent.at(-1)), JSON.stringify({ version: protocol, type: 'presence', hidden: true }));
});
