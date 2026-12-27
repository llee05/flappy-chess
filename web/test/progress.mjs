import assert from 'node:assert/strict';
import { sleep } from './browser.mjs';

// Counts exact-color pixels on the game canvas, read in the next animation frame.
const count = (page, hex) => page.evaluate(`new Promise(resolve => requestAnimationFrame(() => {
  const canvas = document.getElementById('canvas');
  const context = new OffscreenCanvas(canvas.width, canvas.height).getContext('2d');
  context.drawImage(canvas, 0, 0);
  const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data;
  const rgb = [${parseInt(hex.slice(0, 2), 16)}, ${parseInt(hex.slice(2, 4), 16)}, ${parseInt(hex.slice(4, 6), 16)}];
  let total = 0;
  for (let i = 0; i < pixels.length; i += 4) if (pixels[i] === rgb[0] && pixels[i + 1] === rgb[1] && pixels[i + 2] === rgb[2]) total++;
  resolve(total);
}))`);

/** A profile with saved medals, an old personal best and an equipped skin, in a fresh browser. */
export async function checkProgress(browser) {
  const page = await browser.page();
  const { evaluate, send, key, press, until, screenshot } = page;
  const ready = () => until(() => evaluate("document.getElementById('tutorial')?.disabled === false && document.getElementById('progress-medals-body').children.length === 5"), 'loading the lobby progress');
  await send('Page.navigate', { url: browser.url });
  await ready();
  assert.equal(await evaluate("document.getElementById('progress-panel').dataset.medals"), '0');
  assert.equal(await evaluate("document.getElementById('progress-panel').dataset.equipped"), 'CLASSIC');
  assert.equal(await evaluate("localStorage.getItem('flappy-chess-progress')"), null, 'Opening the lobby writes no progress');
  // Seed a schema-1 record and a pre-pass personal best in gdx-teavm's frozen preference format.
  await evaluate(`localStorage.setItem('flappy-chess-progress', ${JSON.stringify(JSON.stringify({ schema: 1,
    medals: { 'DASH.WHITE': 'GOLD' }, achievements: ['FIRST_FLIGHT'], later: { kept: true } }))});
    localStorage.setItem('pref:flappy-chess:flappy-chess-settings:flight-school.v1.WEIGHT.BLACK.millisl', '9000')`);
  await send('Page.navigate', { url: browser.url });
  await ready();
  const medal = (drill, side) => evaluate(`document.querySelector('#progress-medals-body [data-drill=${drill}] [data-side=${side}]').dataset.medal`);
  assert.equal(await medal('DASH', 'WHITE'), 'GOLD');
  assert.equal(await medal('WEIGHT', 'BLACK'), 'SILVER', 'A pre-pass best within the silver target shows silver at once');
  assert.equal(await medal('DEFEND', 'WHITE'), 'NONE');
  assert.equal(await evaluate("document.getElementById('progress-panel').dataset.achievements"), 'FIRST_FLIGHT FIRST_MEDAL');
  const unlocked = await evaluate("[...document.querySelectorAll('.skin-choice')].filter(label => !label.querySelector('input').disabled).map(label => label.dataset.skin)");
  assert.deepEqual(unlocked, ['CLASSIC', 'SCARF', 'GOGGLES']);
  assert.equal(await evaluate("document.querySelector('.skin-choice[data-skin=CROWN] input').disabled"), true);
  assert.equal(await evaluate("(() => { const preview = document.querySelector('.skin-choice[data-skin=SCARF] canvas'); return preview.getContext('2d').getImageData(0, 0, 16, 16).data.some(value => value > 0); })()"), true,
    'Skin previews use the game sprite');
  await evaluate("document.getElementById('lobby-menu').click()");
  await sleep(300);
  await evaluate("document.getElementById('progress-panel').scrollIntoView({ block: 'center' })");
  // Equip through the real control, with the keyboard-accessible radio input.
  await evaluate("document.querySelector('.skin-choice[data-skin=SCARF] input').focus()");
  await press('Space', ' ', 32);
  await until(() => evaluate("localStorage.getItem('flappy-chess-skin') === 'SCARF'"), 'equipping the scarf');
  assert.equal(await evaluate("document.getElementById('progress-panel').dataset.equipped"), 'SCARF');
  await screenshot('progress-panel');

  // The lesson draws the scarf on Player 1's bird only, and compares with the classic bird.
  const scarfPixels = async () => {
    await evaluate("document.getElementById('tutorial').click()");
    await until(() => evaluate("document.getElementById('lesson-summary').dataset.stage === 'WHITE_FLY'"), 'starting Flight School');
    await sleep(400);
    const crimson = await count(page, 'aa4540');
    await press('Escape', 'Escape', 27);
    await until(() => evaluate("!document.body?.dataset.game && document.getElementById('tutorial')?.disabled === false"), 'leaving Flight School');
    await ready();
    return crimson;
  };
  const withScarf = await scarfPixels();
  await evaluate("localStorage.setItem('flappy-chess-skin', 'CLASSIC')");
  const classic = await scarfPixels();
  assert(withScarf > classic, `The equipped scarf must be drawn: ${withScarf} vs ${classic} crimson pixels`);
  await evaluate("localStorage.setItem('flappy-chess-skin', 'CROWN')"); // Locked: the game draws the classic bird.
  assert.equal(await scarfPixels(), classic);
  assert.equal(JSON.parse(await evaluate("localStorage.getItem('flappy-chess-progress')")).later.kept, true, 'Playing writes nothing yet');

  // A real scored dash run through keyboard input records a medal and shows it in the result.
  await evaluate("document.getElementById('tutorial').click()");
  await until(() => evaluate("document.getElementById('lesson-summary').dataset.stage === 'WHITE_FLY'"), 'starting Flight School');
  await press('Digit2', '2', 50);
  await press('KeyF', 'f', 70);
  await press('KeyT', 't', 84);
  await until(() => evaluate("document.getElementById('flight-run-summary').textContent.includes('SCORED RUN')"), 'a scored Black dash');
  let stage;
  for (let attempt = 0; attempt < 8 && stage !== 'COMPLETE'; attempt++) {
    await key('keyDown', 'ArrowRight', 'ArrowRight', 39);
    await sleep(380 + attempt % 4 * 50);
    await press('ArrowDown', 'ArrowDown', 40);
    await until(() => evaluate("['COMPLETE', 'FAILED'].includes(document.getElementById('lesson-summary').dataset.stage)"), 'finishing the dash');
    await key('keyUp', 'ArrowRight', 'ArrowRight', 39);
    stage = await evaluate("document.getElementById('lesson-summary').dataset.stage");
    if (stage !== 'COMPLETE') { await press('KeyR', 'r', 82); await sleep(200); }
  }
  assert.equal(stage, 'COMPLETE', 'A real-input dash must finish within eight tries');
  const summary = await evaluate("document.getElementById('flight-run-summary').textContent");
  assert.match(summary, /NEW (BRONZE|SILVER|GOLD) MEDAL!\nNEW SKIN: FEATHER$/, summary);
  await screenshot('progress-dash-medal');
  const saved = JSON.parse(await evaluate("localStorage.getItem('flappy-chess-progress')"));
  assert.equal(saved.schema, 1);
  assert.equal(saved.medals['DASH.WHITE'], 'GOLD');
  assert.match(saved.medals['DASH.BLACK'], /^(BRONZE|SILVER|GOLD)$/);
  assert.deepEqual(saved.achievements, ['FIRST_FLIGHT', 'FIRST_MEDAL', 'BOTH_GRAVITIES']);
  assert.deepEqual(saved.later, { kept: true }, 'Unknown fields survive');
  assert.equal(await evaluate("localStorage.getItem('pref:flappy-chess:flappy-chess-settings:flight-school.v1.WEIGHT.BLACK.millisl')"), '9000');
  await press('Escape', 'Escape', 27);
  await ready();
  assert.match(await medal('DASH', 'BLACK'), /^(BRONZE|SILVER|GOLD)$/);
  assert.equal(await evaluate("document.querySelector('.skin-choice[data-skin=FEATHER] input').disabled"), false);
  await page.close();
  console.log('Progress browser checks passed: saved medals, old bests, skin picker, skin drawing and a recorded medal.');
}

/** After a finished online match, both players have the Online flyer achievement and its skin. */
export async function checkOnlineProgress(pages) {
  for (const page of pages) {
    await page.until(() => page.evaluate("document.querySelector('.skin-choice[data-skin=BOWTIE] input')?.disabled === false"),
      'unlocking the bowtie after an online result');
    const saved = JSON.parse(await page.evaluate("localStorage.getItem('flappy-chess-progress')"));
    assert.deepEqual(saved.achievements, ['ONLINE_MATCH']);
    assert.deepEqual(saved.medals, {});
  }
  console.log('Online progress checks passed: both players recorded the finished match.');
}
