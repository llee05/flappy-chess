import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';
import { fixture } from './dom-fixture.mjs';

// The shipped catalog, parsed like GameContent: UTF-8 key=value lines, # comments, \n line breaks.
const contentDir = new URL('../../assets/content/', import.meta.url);
const catalog = {};
for (const file of (await readdir(contentDir)).filter(name => name.endsWith('.properties'))) {
  const entries = {};
  for (const line of (await readFile(new URL(file, contentDir), 'utf8')).split('\n')) {
    const match = /^([A-Za-z0-9_.-]+)=(.*)$/.exec(line);
    if (match) entries[match[1]] = match[2].replace(/\\n/g, '\n');
  }
  catalog[file.replace('.properties', '')] = entries;
}

// Shaped like the catalog WebProgress publishes; the browser check uses the real one.
const published = {
  drills: [
    { id: 'DASH', silver: 2500, gold: 1500, single: true }, { id: 'WEIGHT', silver: 10000, gold: 6000, single: true },
    { id: 'RECOVERY', silver: 7000, gold: 4000, single: true }, { id: 'DEFEND', silver: 5000, gold: 3000, single: true },
    { id: 'COURSE', silver: 25000, gold: 15000, single: false }],
  achievements: ['FIRST_FLIGHT', 'FIRST_MEDAL', 'BOTH_GRAVITIES', 'COURSE_GRADUATE', 'CLEAN_COURSE', 'GOLD_SET', 'ONLINE_MATCH'],
  skins: [['CLASSIC', null], ['SCARF', 'FIRST_FLIGHT'], ['GOGGLES', 'FIRST_MEDAL'], ['FEATHER', 'BOTH_GRAVITIES'],
    ['CAP', 'COURSE_GRADUATE'], ['LAUREL', 'CLEAN_COURSE'], ['CROWN', 'GOLD_SET'], ['BOWTIE', 'ONLINE_MATCH']]
    .map(([id, unlockedBy]) => ({ id, unlockedBy, pixels: '00000000'.repeat(256) }))
};
const best = (drill, side) => `pref:flappy-chess:flappy-chess-settings:flight-school.v1.${drill}.${side}.millisl`;

async function lobby(saved = {}) {
  const page = fixture();
  // The shared fixture appends one child at a time; the lobby appends several and replaces lists.
  const Element = Object.getPrototypeOf(page.byId('progress-panel'));
  Element.append = function (...nodes) { this.children.push(...nodes); };
  Element.replaceChildren = function (...nodes) { this.children = [...nodes]; };
  for (const [key, value] of Object.entries(saved)) page.storage.set(key, value);
  page.window.FLAPPY_CONTENT = catalog;
  await page.run('text.js');
  await page.run('progress.js');
  return page;
}
const record = (medals, achievements = [], extra = {}) => JSON.stringify({ schema: 1, medals, achievements, ...extra });
const storage = map => ({ getItem: key => map[key] ?? null });

test('a fresh profile shows no medals and the classic bird', async () => {
  const { window } = await lobby();
  const state = window.FlappyProgress.model(storage({}), published);
  assert.equal(state.medals, 0);
  assert.equal(state.total, 10);
  assert.deepEqual(state.earned, []);
  assert.equal(state.equipped, 'CLASSIC');
  assert.equal(state.readOnly, false);
  assert.deepEqual(state.skins.filter(skin => skin.unlocked).map(skin => skin.id), ['CLASSIC']);
  assert.equal(window.FlappyProgress.skin(), 'CLASSIC'); // Before the game publishes its catalog.
});

test('stored medals never drop and existing personal bests count at once', async () => {
  const { window } = await lobby();
  const state = window.FlappyProgress.model(storage({
    'flappy-chess-progress': record({ 'DASH.WHITE': 'GOLD', 'WEIGHT.BLACK': 'PLATINUM', 'SPIN.WHITE': 'GOLD' }, ['ONLINE_MATCH', 'FUTURE']),
    [best('DASH', 'WHITE')]: '2400', // A slower old best never lowers a stored gold.
    [best('RECOVERY', 'BLACK')]: '7000', // Within the silver target.
    [best('DEFEND', 'WHITE')]: '9000', // Any finished best is bronze.
    [best('COURSE', 'BLACK')]: '1' // Old bests cannot prove a clean run, so never gold.
  }), published);
  const medal = (drill, side) => state.rows.find(row => row.id === drill).medals[side];
  assert.equal(medal('DASH', 'WHITE'), 'GOLD');
  assert.equal(medal('WEIGHT', 'BLACK'), 'NONE');
  assert.equal(medal('RECOVERY', 'BLACK'), 'SILVER');
  assert.equal(medal('DEFEND', 'WHITE'), 'BRONZE');
  assert.equal(medal('COURSE', 'BLACK'), 'SILVER');
  assert.equal(state.medals, 4);
  assert.equal(state.gold, 1);
  assert.deepEqual(state.earned, ['FIRST_MEDAL', 'ONLINE_MATCH']);
});

test('medals prove their achievements, as in the game', async () => {
  const { window } = await lobby();
  const model = medals => window.FlappyProgress.model(storage({ 'flappy-chess-progress': record(medals) }), published).earned;
  assert.deepEqual(model({ 'DASH.WHITE': 'BRONZE', 'WEIGHT.BLACK': 'BRONZE' }), ['FIRST_MEDAL']);
  assert.deepEqual(model({ 'DASH.WHITE': 'BRONZE', 'DASH.BLACK': 'BRONZE' }), ['FIRST_MEDAL', 'BOTH_GRAVITIES']);
  const golds = { 'DASH.WHITE': 'GOLD', 'WEIGHT.BLACK': 'GOLD', 'RECOVERY.WHITE': 'GOLD', 'COURSE.WHITE': 'GOLD' };
  assert.ok(!model(golds).includes('GOLD_SET'));
  assert.ok(model({ ...golds, 'DEFEND.BLACK': 'GOLD' }).includes('GOLD_SET'));
});

test('corrupt, newer and unavailable records never block the lobby', async () => {
  const { window } = await lobby();
  for (const corrupt of ['{not json', '[]', '"text"', '{}', '{"schema":"1"}', '{"schema":1.5}', '{"schema":1,"medals":[],"achievements":{}}']) {
    const state = window.FlappyProgress.model(storage({ 'flappy-chess-progress': corrupt }), published);
    assert.equal(state.medals, 0, corrupt);
    assert.deepEqual(state.earned, [], corrupt);
  }
  const newer = window.FlappyProgress.model(storage({ 'flappy-chess-progress': JSON.stringify({ schema: 2, medals: { 'DASH.WHITE': 'SILVER' }, achievements: [] }) }), published);
  assert.equal(newer.readOnly, true);
  assert.equal(newer.medals, 1);
  const unavailable = window.FlappyProgress.model({ getItem() { throw new Error('denied'); } }, published);
  assert.equal(unavailable.equipped, 'CLASSIC');
});

// The lobby scripts under a browser storage condition, which defines the page's localStorage global.
async function lobbyWithStorage(defineStorage) {
  const page = fixture();
  const Element = Object.getPrototypeOf(page.byId('progress-panel'));
  Element.append = function (...nodes) { this.children.push(...nodes); };
  Element.replaceChildren = function (...nodes) { this.children = [...nodes]; };
  page.window.FLAPPY_CONTENT = catalog;
  const context = { window: page.window, document: page.document };
  defineStorage(context);
  vm.createContext(context);
  for (const name of ['text.js', 'progress.js']) {
    vm.runInContext(await readFile(new URL('../src/main/webapp/' + name, import.meta.url), 'utf8'), context);
  }
  return page;
}
const denied = () => { throw new Error("SecurityError: Failed to read the 'localStorage' property from 'Window': Access is denied"); };
const conditions = {
  denied: context => Object.defineProperty(context, 'localStorage', { get: denied }),
  missing: () => {}, // No localStorage global at all.
  empty: context => { context.localStorage = null; },
  throwing: context => { context.localStorage = { getItem: denied, setItem: denied, removeItem: denied }; }
};

for (const [condition, defineStorage] of Object.entries(conditions)) {
  test(`${condition} storage during startup still shows progress and the classic bird`, async () => {
    const page = await lobbyWithStorage(defineStorage);
    assert.equal(page.window.FlappyProgress.skin(), 'CLASSIC', 'Before the catalog arrives');
    // The game publishes its catalog during startup, before Play and Flight School are enabled.
    page.window.FlappyProgress.setCatalog(JSON.stringify(published));
    const panel = page.byId('progress-panel');
    assert.equal(page.byId('progress-medals-body').children.length, 5);
    assert.equal(panel.dataset.medals, '0');
    assert.equal(panel.dataset.equipped, 'CLASSIC');
    assert.equal(page.byId('progress-counts').textContent, 'Medals 0 of 10 · Gold 0 · Achievements 0 of 7');
    assert.equal(page.byId('skin-equipped').textContent, 'Bird skin: Classic.');
    assert.equal(page.window.FlappyProgress.skin(), 'CLASSIC');
    const classic = page.byId('skin-choices').children.find(label => label.dataset.skin === 'CLASSIC').children[0];
    classic.checked = true;
    classic.dispatchEvent({ type: 'change' }); // Choosing a skin never throws when it cannot be saved.
    assert.equal(panel.dataset.equipped, 'CLASSIC');
  });
}

test('a skin chosen while storage refuses writes lasts for the visit', async () => {
  const saved = { 'flappy-chess-progress': record({}, ['FIRST_FLIGHT']) };
  const page = await lobbyWithStorage(context => {
    context.localStorage = { getItem: key => saved[key] ?? null, setItem() { throw new Error('QuotaExceededError'); } };
  });
  page.window.FlappyProgress.setCatalog(published);
  const scarf = page.byId('skin-choices').children.find(label => label.dataset.skin === 'SCARF').children[0];
  scarf.checked = true;
  scarf.dispatchEvent({ type: 'change' });
  assert.equal(page.byId('progress-panel').dataset.equipped, 'SCARF');
  assert.equal(page.window.FlappyProgress.skin(), 'SCARF', 'The game draws the choice this visit');
  assert.equal(page.byId('skin-equipped').textContent, 'Bird skin: Scarf.');
});

test('corrupt values of the wrong type count as nothing saved', async () => {
  const { window } = await lobby();
  const state = window.FlappyProgress.model(storage({
    'flappy-chess-progress': '{"schema":1,"medals":{"DASH.WHITE":7,"WEIGHT.WHITE":{"tier":"GOLD"},"RECOVERY.WHITE":null},'
      + '"achievements":[1,null,{"id":"FIRST_FLIGHT"},"FIRST_FLIGHT"]}',
    'flappy-chess-skin': '{"skin":"SCARF"}',
    [best('DASH', 'BLACK')]: 'garbage', [best('WEIGHT', 'BLACK')]: '', [best('RECOVERY', 'BLACK')]: ' 5',
    [best('DEFEND', 'BLACK')]: '1.5', [best('COURSE', 'BLACK')]: '-40', [best('DEFEND', 'WHITE')]: '+9000'
  }), published);
  assert.equal(state.medals, 1, 'Only the whole-millisecond best counts');
  assert.equal(state.rows.find(row => row.id === 'DEFEND').medals.WHITE, 'BRONZE');
  assert.deepEqual(state.earned, ['FIRST_FLIGHT', 'FIRST_MEDAL']);
  assert.equal(state.equipped, 'CLASSIC');
});

test('the picker lists every skin, explains locked ones and equips only unlocked skins', async () => {
  const page = await lobby({
    'flappy-chess-progress': record({ 'DASH.WHITE': 'SILVER' }, ['FIRST_FLIGHT']),
    'flappy-chess-skin': 'CROWN' // Locked: shown as classic, never rewritten until the player chooses.
  });
  page.window.FlappyProgress.setCatalog(JSON.stringify(published));
  const panel = page.byId('progress-panel');
  assert.equal(panel.dataset.equipped, 'CLASSIC');
  assert.equal(panel.dataset.medals, '1');
  assert.equal(panel.dataset.achievements, 'FIRST_FLIGHT FIRST_MEDAL');
  assert.equal(page.byId('progress-counts').textContent, 'Medals 1 of 10 · Gold 0 · Achievements 2 of 7');
  assert.equal(page.byId('progress-readonly').hidden, true);
  const rows = page.byId('progress-medals-body').children;
  assert.deepEqual(rows.map(row => row.dataset.drill), ['DASH', 'WEIGHT', 'RECOVERY', 'DEFEND', 'COURSE']);
  assert.equal(rows[0].children[1].dataset.medal, 'SILVER');
  assert.equal(rows[0].children[1].children[0].textContent, 'Silver');
  assert.equal(rows[0].children[0].children[1].textContent, 'Silver 2.50s · Gold 1.50s');
  const choices = page.byId('skin-choices').children;
  assert.equal(choices.length, 8);
  const choice = id => choices.find(label => label.dataset.skin === id);
  const input = id => choice(id).children[0];
  assert.deepEqual(choices.filter(label => label.dataset.unlocked === 'true').map(label => label.dataset.skin), ['CLASSIC', 'SCARF', 'GOGGLES']);
  assert.equal(input('CLASSIC').checked, true);
  assert.equal(input('CROWN').disabled, true);
  assert.equal(choice('CROWN').children[3].textContent, 'Locked. Earn gold on Dash, Heavy cargo, Bump recovery and Defend.');
  assert.equal(choice('SCARF').children[3].textContent, 'Unlocked');
  assert.equal(page.byId('skin-equipped').textContent, 'Bird skin: Classic.');
  assert.deepEqual(page.writes, []);

  input('CROWN').checked = true;
  input('CROWN').dispatchEvent({ type: 'change' });
  assert.deepEqual(page.writes, []); // A locked skin is never stored.
  input('GOGGLES').checked = true;
  input('GOGGLES').dispatchEvent({ type: 'change' });
  assert.deepEqual(page.writes, [['flappy-chess-skin', 'GOGGLES']]);
  assert.equal(panel.dataset.equipped, 'GOGGLES');
  assert.equal(page.window.FlappyProgress.skin(), 'GOGGLES');
  assert.equal(page.byId('skin-equipped').textContent, 'Bird skin: Goggles.');

  // Every visible string comes from the catalog; a missing key would show as progress:<key>.
  const texts = [];
  const walk = node => { texts.push(node.textContent); for (const child of node.children || []) walk(child); };
  for (const id of ['progress-counts', 'progress-medals-body', 'skin-choices', 'skin-equipped']) walk(page.byId(id));
  assert.ok(texts.every(value => !/progress:|flight-school:/.test(value)), texts.join(' | '));
});

test('every progress key the lobby and result notes use exists', () => {
  const keys = ['panel.title', 'panel.medals', 'panel.achievements', 'panel.rules', 'panel.target', 'panel.readOnly', 'panel.drill',
    'skins.legend', 'skins.locked', 'skins.unlocked', 'skins.equipped', 'side.WHITE', 'side.BLACK',
    'note.medal.new', 'note.medal.run', 'note.medal.held', 'note.medal.none', 'note.next.silver', 'note.next.gold',
    'note.next.done', 'note.skin', 'note.skins',
    ...['NONE', 'BRONZE', 'SILVER', 'GOLD'].map(medal => `medal.${medal}`),
    ...published.drills.map(drill => `drill.${drill.id}`),
    ...published.achievements.flatMap(id => [`achievement.${id}.name`, `achievement.${id}.condition`]),
    ...published.skins.map(skin => `skin.${skin.id}.name`)];
  for (const key of keys) assert.equal(typeof catalog.progress[key], 'string', key);
});
