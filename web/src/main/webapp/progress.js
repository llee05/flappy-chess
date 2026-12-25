// Flight School medals, achievements and the cosmetic bird-skin picker in the lobby settings.
// The game publishes drill targets, achievements and skin pixels through setCatalog, so the
// rules stay in Java; this script only reads the saved records and stores the equipped skin.
(() => {
  'use strict';
  const PROGRESS_KEY = 'flappy-chess-progress';
  const SKIN_KEY = 'flappy-chess-skin';
  // Existing personal bests, as gdx-teavm stores the Flight School preferences (frozen format).
  const BEST_KEY = (drill, side) => `pref:flappy-chess:flappy-chess-settings:flight-school.v1.${drill}.${side}.millisl`;
  const MEDALS = ['NONE', 'BRONZE', 'SILVER', 'GOLD'];
  const SIDES = ['WHITE', 'BLACK'];
  const text = (key, params) => window.FlappyText ? window.FlappyText.get('progress', key, params) : key;
  // Browsers may deny storage outright (reading window.localStorage throws), leave it out, or
  // throw on every call; progress then lasts for this visit and the lobby still opens.
  const local = () => { try { return localStorage || null; } catch { return null; } };
  const read = (storage, key) => { try { return storage ? storage.getItem(key) : null; } catch { return null; } };
  /** Saves a value; false when the browser refused it. */
  const write = (key, value) => {
    try { const storage = local(); if (!storage) return false; storage.setItem(key, value); return true; } catch { return false; }
  };
  let catalog = null;
  // A skin chosen while storage refuses writes; it lasts until the page reloads.
  let unsavedSkin = null;

  const seconds = millis => window.FlappyText
    ? window.FlappyText.get('flight-school', 'score.seconds', {
      seconds: Math.floor(millis / 1000), hundredths: String(Math.floor(millis % 1000 / 10)).padStart(2, '0') })
    : `${(millis / 1000).toFixed(2)}s`;

  /** Saved progress as the game sees it: stored medals never go down, and personal bests count. */
  const model = (storage, published) => {
    let record = {};
    try { record = JSON.parse(read(storage, PROGRESS_KEY)) || {}; } catch { record = {}; }
    const valid = record && typeof record === 'object' && !Array.isArray(record)
      && Number.isInteger(record.schema) && record.schema >= 1;
    const stored = valid && record.medals && typeof record.medals === 'object' && !Array.isArray(record.medals) ? record.medals : {};
    const storedAchievements = valid && Array.isArray(record.achievements) ? record.achievements : [];
    const rank = name => Math.max(0, MEDALS.indexOf(name));
    const rows = published.drills.map(drill => {
      const medals = {};
      for (const side of SIDES) {
        // Only whole milliseconds count, as the game reads them; anything else is no best.
        const saved = read(storage, BEST_KEY(drill.id, side));
        const best = /^\+?\d+$/.test(saved ?? '') ? Number(saved) : -1;
        // A best is at least bronze, and silver within the silver target; gold needs a recorded clean run.
        const fromBest = best >= 0 ? best <= drill.silver ? 2 : 1 : 0;
        medals[side] = MEDALS[Math.max(rank(stored[`${drill.id}.${side}`]), fromBest)];
      }
      return { ...drill, medals };
    });
    const earned = new Set(published.achievements.filter(id => storedAchievements.includes(id)));
    if (rows.some(row => SIDES.some(side => row.medals[side] !== 'NONE'))) earned.add('FIRST_MEDAL');
    if (rows.some(row => SIDES.every(side => row.medals[side] !== 'NONE'))) earned.add('BOTH_GRAVITIES');
    const singles = rows.filter(row => row.single);
    if (singles.length && singles.every(row => SIDES.some(side => row.medals[side] === 'GOLD'))) earned.add('GOLD_SET');
    const skins = published.skins.map(skin => ({ ...skin, unlocked: !skin.unlockedBy || earned.has(skin.unlockedBy) }));
    const chosen = unsavedSkin ?? read(storage, SKIN_KEY);
    const equipped = skins.find(skin => skin.id === chosen && skin.unlocked)?.id || 'CLASSIC';
    const medals = rows.flatMap(row => SIDES.map(side => row.medals[side]));
    return {
      rows, skins, equipped, readOnly: valid && record.schema > 1,
      earned: published.achievements.filter(id => earned.has(id)),
      achievements: published.achievements.length,
      medals: medals.filter(medal => medal !== 'NONE').length,
      gold: medals.filter(medal => medal === 'GOLD').length,
      total: medals.length
    };
  };

  const element = (tag, className, content) => {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (content !== undefined) node.textContent = content;
    return node;
  };

  const preview = skin => {
    const canvas = element('canvas', 'skin-preview');
    canvas.width = 16;
    canvas.height = 16;
    canvas.setAttribute('aria-hidden', 'true');
    const context = canvas.getContext?.('2d');
    if (context && skin.pixels) {
      const image = context.createImageData(16, 16);
      for (let i = 0; i < 256; i++) {
        const rgba = parseInt(skin.pixels.slice(i * 8, i * 8 + 8), 16) >>> 0;
        image.data.set([rgba >>> 24, (rgba >>> 16) & 255, (rgba >>> 8) & 255, rgba & 255], i * 4);
      }
      context.putImageData(image, 0, 0);
    }
    return canvas;
  };

  const render = () => {
    const panel = document.getElementById('progress-panel');
    if (!panel || !catalog) return;
    const state = model(local(), catalog);
    panel.dataset.medals = String(state.medals);
    panel.dataset.achievements = state.earned.join(' ');
    panel.dataset.equipped = state.equipped;
    document.getElementById('progress-counts').textContent = text('panel.medals', { earned: state.medals, total: state.total, gold: state.gold })
      + ' · ' + text('panel.achievements', { earned: state.earned.length, total: state.achievements });
    document.getElementById('progress-readonly').hidden = !state.readOnly;
    const body = document.getElementById('progress-medals-body');
    body.replaceChildren();
    for (const row of state.rows) {
      const tr = element('tr');
      tr.dataset.drill = row.id;
      const name = element('th');
      name.setAttribute('scope', 'row');
      name.append(element('span', 'progress-drill', text(`drill.${row.id}`)));
      name.append(element('small', 'progress-target', text('panel.target', { silver: seconds(row.silver), gold: seconds(row.gold) })));
      tr.append(name);
      for (const side of SIDES) {
        const cell = element('td');
        cell.dataset.side = side;
        cell.dataset.medal = row.medals[side];
        cell.append(element('span', `medal medal-${row.medals[side].toLowerCase()}`, text(`medal.${row.medals[side]}`)));
        tr.append(cell);
      }
      body.append(tr);
    }
    const choices = document.getElementById('skin-choices');
    choices.replaceChildren();
    for (const skin of state.skins) {
      const label = element('label', 'skin-choice');
      label.dataset.skin = skin.id;
      label.dataset.unlocked = String(skin.unlocked);
      const input = element('input');
      input.type = 'radio';
      input.name = 'bird-skin';
      input.value = skin.id;
      input.disabled = !skin.unlocked;
      input.checked = skin.id === state.equipped;
      input.addEventListener('change', () => {
        if (!input.checked || !skin.unlocked) return;
        unsavedSkin = write(SKIN_KEY, skin.id) ? null : skin.id;
        render();
      });
      const name = text(`skin.${skin.id}.name`);
      label.append(input, preview(skin), element('span', 'skin-name', name));
      label.append(element('small', 'skin-state', skin.unlocked ? text('skins.unlocked', { skin: name })
        : text('skins.locked', { skin: name, condition: text(`achievement.${skin.unlockedBy}.condition`) })));
      choices.append(label);
    }
    document.getElementById('skin-equipped').textContent = text('skins.equipped', { skin: text(`skin.${state.equipped}.name`) });
  };

  window.FlappyProgress = {
    model,
    /** Called by the game with drill targets, achievement ids and skin sprites. */
    setCatalog(published) {
      catalog = typeof published === 'string' ? JSON.parse(published) : published;
      render();
    },
    /** The equipped skin name, or CLASSIC before the catalog arrives. */
    skin: () => catalog ? model(local(), catalog).equipped : 'CLASSIC',
    render
  };
})();
