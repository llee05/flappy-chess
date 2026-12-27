import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';
import { contentText, loadCatalog } from './dom-fixture.mjs';

const webapp = new URL('../src/main/webapp/', import.meta.url);
const source = await readFile(new URL('network.js', webapp), 'utf8');
const textSource = await readFile(new URL('text.js', webapp), 'utf8');
const socialSource = await readFile(new URL('social.js', webapp), 'utf8');
const protocol = 123;
const room = 'flappychess-' + 'a'.repeat(32);

const catalog = await loadCatalog();
const lobby = catalog.lobby;

// Exercise the real lobby/data/status code without a browser, WebRTC, or a render loop.
async function inviteLobby(host = false, startProtocol = protocol, { hash = '', navigator = {} } = {}) {
  const elements = new Map();
  const element = id => {
    if (!elements.has(id)) elements.set(id, {
      id, hidden: false, disabled: false, value: '', textContent: '', listeners: new Map(), focused: 0, selected: 0,
      addEventListener(name, callback) { this.listeners.set(name, callback); },
      focus() { this.focused++; }, select() { this.selected++; }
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
  const connects = [];
  class Peer extends Events {
    constructor() { super(); peers.push(this); }
    connect(id) { connects.push(id); return candidate; }
  }
  const window = { RTCPeerConnection: {}, addEventListener() {}, FLAPPY_CONTENT: catalog };
  const starts = [], replaced = [];
  const location = { href: 'https://example.test/flappy-chess/' + hash, hash };
  const context = vm.createContext({
    window, Peer, URL, URLSearchParams, location, navigator, console,
    history: { replaceState(state, title, url) { replaced.push(url); } },
    crypto: { randomUUID: () => 'b'.repeat(32) },
    document: {
      body: { dataset, classList: { add() {} } },
      getElementById: element,
      querySelectorAll: () => [],
      createElement: () => ({}),
      head: { appendChild: script => script.onload() }
    },
    setTimeout(callback, delay) { timeouts.push({ callback, delay }); }, clearTimeout() {}, setInterval() {}, clearInterval() {}
  });
  for (const script of [textSource, socialSource, source]) vm.runInContext(script, context);
  context.FlappyText = window.FlappyText;
  const network = window.FlappyNetwork;
  network.install((host, quickMatch) => starts.push({ host, quickMatch }), protocol);
  const tools = { network, peers, timeouts, element, dataset, connects, replaced, starts, candidate, makeCandidate };
  if (host === 'idle') return tools;
  element('room').value = room;
  if (host) element('host').listeners.get('click')();
  else element('join-form').listeners.get('submit')({ preventDefault() {} });
  await Promise.resolve(); // Resolve the mocked library load, without a timing delay.
  peers[0].emit('open');
  if (host) return tools;
  candidate.emit('data', JSON.stringify({ type: 'match-start', protocol: startProtocol }));
  assert.deepEqual(starts, startProtocol === protocol ? [{ host: false, quickMatch: false }] : []);
  assert.equal(dataset.connection, startProtocol === protocol ? 'open' : 'closed');
  assert.equal(dataset.game, undefined, 'match-start must only load the board');
  return { ...tools, readyLabels };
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
  const dials = [], peers = [], timeouts = [], intervals = [], starts = [], reloads = [];
  class Peer extends Events {
    destroyed = false; disconnected = false;
    constructor() { super(); peers.push(this); }
    connect(id, options) { const dial = channel(id); dial.metadata = options.metadata; dials.push(dial); return dial; }
    destroy() { this.destroyed = true; }
  }
  const dataset = {};
  const FlappyText = await contentText();
  const window = { RTCPeerConnection: {}, addEventListener() {}, FlappyText };
  vm.runInNewContext(source, {
    window, FlappyText, Peer, URL, URLSearchParams, history: { replaceState() {} },
    location: { href: 'https://example.test/flappy-chess/', hash: '', reload: () => reloads.push(true) },
    crypto: { randomUUID: () => 'b'.repeat(32) },
    document: { body: { dataset, classList: { add() {} } }, getElementById: element, querySelectorAll: () => [],
      createElement: () => ({}), head: { appendChild: script => script.onload() } },
    setTimeout(callback, delay) { const task = { callback, delay }; timeouts.push(task); return task; },
    clearTimeout(task) { if (task) task.cleared = true; },
    setInterval(callback, delay) { const task = { callback, delay }; intervals.push(task); return task; },
    clearInterval(task) { if (task) task.cleared = true; }
  });
  const network = window.FlappyNetwork;
  network.install((isHost, quickMatch) => starts.push({ isHost, quickMatch }), protocol);
  element('connection-failure').hidden = true;
  element('room').value = room;
  if (host) element('host').listeners.get('click')();
  else element('join-form').listeners.get('submit')({ preventDefault() {} });
  await Promise.resolve();
  peers[0].emit('open');
  const due = delay => { for (const task of timeouts.splice(0).filter(task => task.delay === delay && !task.cleared)) task.callback(); };
  return { network, element, dataset, peers, dials, timeouts, intervals, starts, reloads, channel, due, FlappyText };
}

test('a guest whose data channel fails before the match redials twice, then explains', async () => {
  const { element, dataset, dials, due, starts, FlappyText } = await connection();
  assert.equal(dials.length, 1);
  dials[0].emit('error', { type: 'negotiation-failed' });
  dials[0].emit('close');
  // The invite card covers the lobby, so the retry is reported on the card the friend is looking at.
  assert.equal(element('invite-card').hidden, false);
  assert.equal(dataset.roomState, 'joining');
  assert.equal(element('invite-status').textContent, FlappyText.get('network', 'status.retry', { attempt: 2, total: 3 }));
  assert.equal(element('connection-failure').hidden, true, 'No failure while retrying');
  due(1000);
  assert.equal(dials.length, 2);
  assert.equal(dials[1].peer, room);
  assert.equal(JSON.stringify(dials[1].metadata), JSON.stringify({ app: 'flappy-chess', protocol }));
  dials[1].emit('close');
  assert.equal(element('invite-status').textContent, FlappyText.get('network', 'status.retry', { attempt: 3, total: 3 }));
  due(1000);
  dials[2].emit('close');
  assert.equal(element('connection-failure').hidden, false);
  assert.equal(element('failure-title').textContent, 'COULD NOT CONNECT');
  assert.match(element('failure-message').textContent, /Your friend could not connect/);
  assert.equal(starts.length, 0);
});

test('a room creator keeps the room open for a friend whose first dial failed', async () => {
  const { network, peers, channel, element, dataset, starts, FlappyText } = await connection({ host: true });
  const first = channel('guest'), second = channel('guest');
  peers[0].emit('connection', first);
  assert.equal(dataset.roomState, 'connecting');
  first.emit('close');
  assert.equal(element('connection-failure').hidden, true);
  // The room card covers the lobby, so the creator reads the retry there, back in the waiting state.
  assert.equal(element('share-room').hidden, false);
  assert.equal(dataset.roomState, 'waiting');
  assert.equal(element('room-status').textContent, FlappyText.get('network', 'status.friend-retry'));
  peers[0].emit('connection', second);
  assert.equal(second.sent.length, 0, 'The retry is accepted, not rejected as a third player');
  second.open = true;
  second.emit('open');
  assert.equal(JSON.stringify(starts), JSON.stringify([{ isHost: true, quickMatch: false }]));
  assert.equal(second.sent[0].type, 'match-start');
  network.bind(() => {}, () => {}, () => {});
});

test('a friend\'s redial replaces a first dial the creator has not seen fail', async () => {
  const { network, peers, channel, element, dataset, starts, timeouts, due } = await connection({ host: true });
  const first = channel('guest'), redial = channel('guest');
  peers[0].emit('connection', first);
  // The friend saw its dial fail and dials again before the creator's side of that dial ends.
  peers[0].emit('connection', redial);
  assert.equal(first.closed, true, 'The unopened dial is closed');
  assert.equal(redial.sent.length, 0, 'The redial is accepted, not rejected as a third player');
  assert.equal(dataset.roomState, 'connecting');
  assert.equal(timeouts.filter(task => task.delay === 30000 && !task.cleared).length, 1, 'Only the redial has a connect deadline');
  redial.open = true;
  redial.emit('open');
  assert.equal(JSON.stringify(starts), JSON.stringify([{ isHost: true, quickMatch: false }]));
  network.bind(() => {}, () => {}, () => {});
  due(30000);
  assert.equal(element('connection-failure').hidden, true, 'A replaced dial\'s deadline cannot end the started match');
});

test('late open and data callbacks from a replaced friend dial leave its replacement in control', async () => {
  const { network, peers, channel, dataset, starts, element } = await connection({ host: true });
  const stale = channel('friend'), current = channel('friend');
  peers[0].emit('connection', stale);
  peers[0].emit('connection', current);
  stale.emit('open');
  assert.equal(starts.length, 0);
  assert.equal(dataset.roomState, 'connecting');
  current.open = true;
  current.emit('open');
  const received = [];
  network.bind(data => received.push(data), () => {}, () => {});
  stale.emit('data', JSON.stringify({ type: 'bye' }));
  assert.equal(element('connection-failure').hidden, true);
  current.emit('data', 'current match packet');
  assert.deepEqual(received, ['current match packet']);
  assert.equal(starts.length, 1);
});

test('a failed outgoing dial cannot start or end a match while waiting to redial', async () => {
  const { dials, starts, due, element } = await connection();
  const stale = dials[0];
  stale.emit('error', { type: 'negotiation-failed' });
  stale.emit('data', JSON.stringify({ type: 'match-start', protocol }));
  assert.equal(starts.length, 0);
  due(1000);
  assert.equal(dials.length, 2);
  stale.emit('data', JSON.stringify({ type: 'bye' }));
  assert.equal(element('connection-failure').hidden, true);
  dials[1].emit('data', JSON.stringify({ type: 'match-start', protocol }));
  assert.equal(starts.length, 1);
});

test('another player cannot displace a friend who is still connecting', async () => {
  const { peers, channel } = await connection({ host: true });
  const friend = channel('guest'), stranger = channel('stranger');
  peers[0].emit('connection', friend);
  peers[0].emit('connection', stranger);
  stranger.open = true;
  stranger.emit('open');
  assert.equal(friend.closed, false);
  assert.equal(stranger.sent[0].type, 'busy');
});

test('a room creator repeats the start until the friend answers, since the first message can be lost', async () => {
  const { peers, channel, intervals } = await connection({ host: true });
  const friend = channel('guest');
  peers[0].emit('connection', friend);
  friend.open = true;
  friend.emit('open');
  const repeat = intervals.find(task => task.delay === 500);
  repeat.callback();
  repeat.callback();
  assert.deepEqual(friend.sent.map(packet => packet.type), ['match-start', 'match-start', 'match-start']);
  friend.emit('data', JSON.stringify({ version: protocol, type: 'presence', hidden: false }));
  repeat.callback();
  assert.equal(repeat.cleared, true, 'Any answer from the friend ends the repeats');
  assert.equal(friend.sent.length, 3);
});

test('a friend who has started ignores repeated starts', async () => {
  const { network, dials, starts } = await connection();
  const received = [];
  dials[0].emit('data', JSON.stringify({ type: 'match-start', protocol }));
  network.bind(data => received.push(data), () => {}, () => {});
  dials[0].emit('data', JSON.stringify({ type: 'match-start', protocol }));
  assert.equal(starts.length, 1);
  assert.deepEqual(received, [], 'Repeated starts never reach the match');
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

const otherRoom = 'flappychess-' + 'c'.repeat(32);
for (const [label, value] of [
  ['a bare room code', otherRoom],
  ['a canonical invite link', `https://flappychess.meme/#room=${otherRoom}`],
  ['an old project-site link', `https://llee05.github.io/flappy-chess/#room=${otherRoom}`],
  ['a link with informational parameters', `https://example.test/flappy-chess/#room=${otherRoom}&tc=5+0`],
  ['a shared invite message', `${lobby['share.invite.text']}\nhttps://example.test/flappy-chess/#room=${otherRoom}`],
  ['a code with surrounding spaces', `  ${otherRoom}  `]
]) {
  test(`joining accepts ${label}`, async () => {
    const { element, peers, connects, dataset } = await inviteLobby('idle');
    element('room').value = value;
    element('join-form').listeners.get('submit')({ preventDefault() {} });
    await Promise.resolve();
    peers[0].emit('open');
    assert.deepEqual(connects, [otherRoom]);
    assert.equal(dataset.roomState, 'joining');
  });
}

for (const value of ['flappychess-' + 'a'.repeat(31), `https://example.test/#room=flappychess-${'a'.repeat(33)}`,
  'room=flappychess-' + 'z'.repeat(32), `https://example.test/?room=${otherRoom}x`]) {
  test(`joining rejects the malformed invite ${JSON.stringify(value)}`, async () => {
    const { element, peers } = await inviteLobby('idle');
    element('room').value = value;
    element('join-form').listeners.get('submit')({ preventDefault() {} });
    assert.equal(element('status').textContent, lobby['status.invalidRoom']);
    assert.equal(peers.length, 0);
  });
}

test('an opened invite shows one join action and loads the connection library early', async () => {
  const { element, dataset, peers, connects, candidate, starts } = await inviteLobby('idle', protocol, { hash: `#room=${room}` });
  assert.equal(dataset.roomState, 'invited');
  assert.equal(element('invite-card').hidden, false);
  assert.equal(element('invite-title').textContent, lobby['invite.title']);
  assert.equal(element('invite-join').hidden, false);
  assert.equal(element('invite-join').focused, 1, 'The join action receives focus');
  assert.equal(element('invite-dismiss').textContent, lobby['invite.dismiss']);
  assert.equal(element('room').value, room);
  assert.equal(element('join').textContent, lobby['invite.join']);
  element('invite-join').listeners.get('click')();
  assert.equal(dataset.roomState, 'joining');
  assert.equal(element('invite-title').textContent, lobby['invite.joiningTitle']);
  assert.equal(element('invite-join').hidden, true);
  assert.equal(element('invite-dismiss').textContent, lobby['invite.cancel']);
  assert.equal(element('invite-status').textContent, lobby['status.joining']);
  await Promise.resolve();
  peers[0].emit('open');
  assert.deepEqual(connects, [room]);
  candidate.emit('data', JSON.stringify({ type: 'match-start', protocol }));
  assert.deepEqual(starts, [{ host: false, quickMatch: false }]);
  assert.equal(dataset.roomState, 'ready');
  assert.equal(element('invite-status').textContent, lobby['invite.ready']);
  assert.equal(element('invite-dismiss').disabled, true, 'Cancelling cannot race the starting board');
});

test('dismissing an invite returns to the full lobby without the room in the address', async () => {
  const { element, dataset, replaced, peers } = await inviteLobby('idle', protocol, { hash: `#room=${room}` });
  element('invite-dismiss').listeners.get('click')();
  assert.equal(element('invite-card').hidden, true);
  assert.equal(dataset.roomState, undefined);
  assert.deepEqual(replaced, ['https://example.test/flappy-chess/']);
  assert.equal(element('room').value, room, 'The code stays available in the join field');
  assert.equal(peers.length, 0);
});

test('a created room reports waiting, connecting and both-ready states on its card', async () => {
  const { element, dataset, peers, makeCandidate, starts } = await inviteLobby('idle');
  element('time-control-note').textContent = '1 minutes per side. +5 seconds after each completed move.';
  element('host').listeners.get('click')();
  assert.equal(dataset.roomState, 'creating');
  assert.equal(element('status').textContent, lobby['status.creating']);
  await Promise.resolve();
  peers[0].emit('open');
  assert.equal(dataset.roomState, 'waiting');
  assert.equal(element('share-room').hidden, false);
  assert.equal(element('invite-link').value, `https://example.test/flappy-chess/#room=flappychess-${'b'.repeat(32)}`);
  assert.equal(element('room-clock').textContent, '1 minutes per side. +5 seconds after each completed move.');
  assert.equal(element('room-status').textContent, lobby['status.waiting']);
  assert.equal(element('share-invite').focused, 1);
  const friend = makeCandidate(protocol, false);
  peers[0].emit('connection', friend);
  assert.equal(dataset.roomState, 'connecting');
  assert.equal(element('room-status').textContent, lobby['room.connecting']);
  friend.open = true;
  friend.emit('open');
  assert.deepEqual(friend.sent, [{ type: 'match-start', protocol }]);
  assert.deepEqual(starts, [{ host: true, quickMatch: false }]);
  assert.equal(dataset.roomState, 'ready');
  assert.equal(element('room-status').textContent, lobby['room.ready']);
  assert.equal(element('cancel-room').disabled, true);
});

async function createdRoom(navigator) {
  const tools = await inviteLobby('idle', protocol, { navigator });
  tools.element('host').listeners.get('click')();
  await Promise.resolve();
  tools.peers[0].emit('open');
  return tools;
}

test('invite sharing opens the native share sheet with the invite text and link', async () => {
  const shared = [];
  const { element } = await createdRoom({ share: async payload => { shared.push(payload); } });
  await element('share-invite').listeners.get('click')();
  assert.deepEqual(JSON.parse(JSON.stringify(shared)), [{ title: lobby['share.invite.title'], text: lobby['share.invite.text'],
    url: element('invite-link').value }]);
  assert.equal(element('room-status').textContent, lobby['share.invite.shared']);
});

test('a dismissed share sheet is reported without copying anything', async () => {
  const copied = [];
  const { element } = await createdRoom({ share: async () => { throw Object.assign(new Error('closed'), { name: 'AbortError' }); },
    clipboard: { writeText: async value => { copied.push(value); } } });
  await element('share-invite').listeners.get('click')();
  assert.deepEqual(copied, []);
  assert.equal(element('room-status').textContent, lobby['share.cancelled']);
});

test('without a share sheet the invite text and link are copied together', async () => {
  const copied = [];
  const { element } = await createdRoom({ clipboard: { writeText: async value => { copied.push(value); } } });
  await element('share-invite').listeners.get('click')();
  assert.deepEqual(copied, [`${lobby['share.invite.text']}\n${element('invite-link').value}`]);
  assert.equal(element('room-status').textContent, lobby['share.invite.copied']);
});

for (const navigator of [{}, { clipboard: { writeText: async () => { throw new Error('denied'); } } },
  { share: async () => { throw new Error('not allowed'); }, clipboard: { writeText: async () => { throw new Error('denied'); } } }]) {
  test(`without share or clipboard permission the link field is selected (${Object.keys(navigator).join('+') || 'none'})`, async () => {
    const { element } = await createdRoom(navigator);
    const link = element('invite-link').value;
    await element('share-invite').listeners.get('click')();
    assert.equal(element('invite-link').selected, 1);
    assert.equal(element('invite-link').value, link, 'The field keeps the plain link');
    assert.equal(element('room-status').textContent, lobby['status.copyManual']);
  });
}

test('copying the room link reports success on the visible room card', async () => {
  const copied = [];
  const { element } = await createdRoom({ clipboard: { writeText: async value => { copied.push(value); } } });
  await element('copy-room').listeners.get('click')();
  assert.deepEqual(copied, [element('invite-link').value]);
  assert.equal(element('room-status').textContent, lobby['status.copied']);
});

test('lobby status lines come from the catalog for searching, creating, joining and failures', async () => {
  const searching = await inviteLobby('idle');
  await searching.network.findMatch();
  assert.equal(searching.element('status').textContent, lobby['status.searching']);
  assert.equal(searching.dataset.roomState, 'searching');
  const missing = await inviteLobby('idle');
  missing.element('room').value = room;
  missing.element('join-form').listeners.get('submit')({ preventDefault() {} });
  await Promise.resolve();
  missing.peers[0].emit('error', { type: 'peer-unavailable' });
  assert.equal(missing.element('failure-message').textContent, lobby['error.roomNotFound']);
  assert.equal(missing.dataset.connection, 'closed');
  const offline = await inviteLobby('idle');
  offline.element('host').listeners.get('click')();
  await Promise.resolve();
  offline.peers[0].emit('error', { type: 'server-error' });
  assert.equal(offline.element('failure-message').textContent, lobby['error.service']);
});

test('a random search can turn into a friend room in one action', async () => {
  const { network, element, peers, dataset } = await inviteLobby('idle');
  await network.findMatch();
  const searchPeers = peers.length;
  element('search-invite').listeners.get('click')();
  assert.equal(element('search-room').hidden, true);
  assert.equal(dataset.roomState, 'creating');
  await Promise.resolve();
  peers[searchPeers].emit('open');
  assert.equal(dataset.roomState, 'waiting');
  assert.equal(element('share-room').hidden, false);
});

test('switching to a friend room waits while an opponent is being paired', async () => {
  const { network, element, dataset } = await inviteLobby('idle');
  await network.findMatch();
  element('cancel-search').disabled = true;
  element('search-invite').listeners.get('click')();
  assert.equal(dataset.roomState, 'searching');
  assert.equal(element('search-room').hidden, false);
});
