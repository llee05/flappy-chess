(() => {
  'use strict';
  const byId = id => document.getElementById(id);
  const media = matchMedia('(max-width: 720px), (pointer: coarse)');
  const pointers = new Map();
  let sendKey, releaseGame, controlState = '';
  const text = (id, value) => {
    const element = byId(id);
    if (element.textContent !== value) element.textContent = value;
  };
  const releasePointer = id => {
    const held = pointers.get(id);
    if (!held) return;
    pointers.delete(id);
    if (![...pointers.values()].some(other => other.key === held.key)) {
      sendKey?.(held.key, false);
      held.button.classList.remove('held');
    }
  };
  const release = () => {
    for (const id of [...pointers.keys()]) releasePointer(id);
    releaseGame?.();
  };
  const updateLayout = () => {
    release();
    document.body.classList.toggle('mobile', media.matches);
    name(byId('canvas'), window.FlappyText.get('mobile', media.matches ? 'board.label.touch' : 'board.label'));
  };
  // Accessible names come from the catalog too; the markup keeps the same English as a fallback.
  const name = (element, value) => {
    if (element && element.getAttribute('aria-label') !== value) element.setAttribute('aria-label', value);
  };
  name(document.querySelector('.mobile-clocks'), window.FlappyText.get('mobile', 'hud.clocks'));
  name(document.querySelector('.match-actions'), window.FlappyText.get('mobile', 'hud.actions'));
  name(byId('touch-controls'), window.FlappyText.get('mobile', 'pads.label'));
  updateLayout();
  media.addEventListener('change', updateLayout);

  // A result or promotion dialog can appear under a finger that was steering or
  // flapping. Its buttons ignore taps that began before it appeared or that land
  // within a short guard after it appeared; keyboard activation is unaffected.
  const DIALOG_GUARD = 450;
  const pressedAt = new Map();
  let dialogShownAt = -Infinity;
  document.addEventListener('pointerdown', event => pressedAt.set(event.pointerId, Date.now()), true);
  for (const type of ['pointerup', 'pointercancel']) {
    document.addEventListener(type, event => setTimeout(() => pressedAt.delete(event.pointerId), 0), true);
  }
  byId('mobile-dialog').addEventListener('click', event => {
    if (event.detail === 0) return;
    const pressed = event.pointerId === undefined || event.pointerId < 0 ? Date.now() : pressedAt.get(event.pointerId);
    if (Date.now() - dialogShownAt >= DIALOG_GUARD && pressed !== undefined && pressed >= dialogShownAt) return;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, true);
  window.addEventListener('resize', release);
  window.visualViewport?.addEventListener('resize', release);
  window.addEventListener('blur', release);
  window.addEventListener('pagehide', release);
  document.addEventListener('visibilitychange', () => { if (document.hidden) release(); });

  for (const button of document.querySelectorAll('[data-hold]')) {
    button.addEventListener('pointerdown', event => {
      if (!sendKey || button.disabled || event.button !== 0) return;
      event.preventDefault();
      const key = button.dataset.hold;
      const alreadyHeld = [...pointers.values()].some(held => held.key === key);
      pointers.set(event.pointerId, { key, button });
      button.setPointerCapture(event.pointerId);
      button.classList.add('held');
      if (!alreadyHeld) sendKey(key, true);
    });
    for (const type of ['pointerup', 'pointercancel', 'lostpointercapture']) {
      button.addEventListener(type, event => releasePointer(event.pointerId));
    }
    button.addEventListener('contextmenu', event => event.preventDefault());
    // Keyboard and assistive-technology activation still produces a single press.
    button.addEventListener('click', event => {
      if (event.detail === 0 && !button.disabled) {
        sendKey?.(button.dataset.hold, true);
        sendKey?.(button.dataset.hold, false);
      }
    });
  }
  // Flight School next steps: a finished lesson can lead to the computer or a friend (Worker 2).
  for (const [key, label] of [['C', window.FlappyText?.get('onboarding', 'next.computer.touch')],
    ['I', window.FlappyText?.get('onboarding', 'next.friend.touch')]]) {
    const step = document.createElement('button');
    step.type = 'button';
    step.dataset.key = key;
    step.dataset.nextStep = key === 'C' ? 'computer' : 'friend';
    step.textContent = label || '';
    step.hidden = true;
    byId('mobile-complete').append(step);
  }
  for (const button of document.querySelectorAll('[data-key]')) {
    button.addEventListener('click', () => {
      if (button.disabled) return;
      release();
      sendKey?.(button.dataset.key, true);
      sendKey?.(button.dataset.key, false);
    });
  }
  const pad = (id, side, player, carrier) => {
    const element = byId(id);
    element.dataset.side = side;
    const white = side === 'WHITE';
    text(id + '-label', window.FlappyText.get('mobile', 'pad.label', { player,
      side: white ? window.FlappyText.get('mobile', 'pad.side.white') : window.FlappyText.get('mobile', 'pad.side.black') }));
    const flap = element.querySelector('.flap'), carry = element.querySelector('.carry');
    const flapText = white ? window.FlappyText.get('mobile', 'pad.flap.white') : window.FlappyText.get('mobile', 'pad.flap.black');
    const carryText = carrier === side ? window.FlappyText.get('mobile', 'pad.carry.drop') : window.FlappyText.get('mobile', 'pad.carry.pick');
    if (flap.textContent !== flapText) flap.textContent = flapText;
    if (carry.textContent !== carryText) carry.textContent = carryText;
    const actions = [window.FlappyText.get('mobile', 'pad.action.left'), window.FlappyText.get('mobile', 'pad.action.right'),
      window.FlappyText.get('mobile', 'pad.action.flap'), window.FlappyText.get('mobile', 'pad.action.dash'),
      carrier === side ? window.FlappyText.get('mobile', 'pad.action.drop') : window.FlappyText.get('mobile', 'pad.action.pick')];
    element.querySelectorAll('button').forEach((button, i) => {
      const label = window.FlappyText.get('mobile', 'pad.aria', { player, action: actions[i] });
      if (button.getAttribute('aria-label') !== label) button.setAttribute('aria-label', label);
    });
  };
  window.FlappyMobile = {
    bind(key, releaseInput) { sendKey = key; releaseGame = releaseInput; },
    release,
    present(state) {
      if (!media.matches) return;
      const history = byId('history-summary').dataset;
      const series = byId('series-summary').dataset;
      const review = history.review === 'true';
      const ended = history.ended === 'true';
      const promotion = state.promotion && !ended;
      const single = state.solo || !!state.ownSide;
      const ownSide = state.ownSide || (state.solo
        ? (byId('solo-summary').dataset.side === 'WHITE' ? 'BLACK' : 'WHITE') : '');
      const firstSide = state.tutorial || series.firstWhite !== 'false' ? 'WHITE' : 'BLACK';
      const secondSide = firstSide === 'WHITE' ? 'BLACK' : 'WHITE';
      const nextControlState = [single, ownSide, firstSide, state.promotion, state.complete, state.finished, ended, review, series.round].join();
      if (controlState !== nextControlState) { release(); controlState = nextControlState; }
      text('white-time', state.white);
      text('black-time', state.black);
      for (const side of ['WHITE', 'BLACK']) {
        const element = byId(side.toLowerCase() + '-clock');
        element.classList.toggle('active', !ended && state.turn === side);
        element.classList.toggle('warning', /^0:/.test(state[side.toLowerCase()]) && Number(state[side.toLowerCase()].slice(2)) <= 30);
      }
      pad('touch-first', ownSide || firstSide, single ? window.FlappyText.get('mobile', 'pad.player.you')
        : window.FlappyText.get('mobile', 'pad.player.first'), state.carrier);
      pad('touch-second', secondSide, window.FlappyText.get('mobile', 'pad.player.second'), state.carrier);
      byId('mobile-school-actions').hidden = !state.tutorial;
      text('school-next', state.next || '');
      text('school-retry', state.retry || '');
      if (state.tutorial) {
        const repeat = byId('mobile-complete').querySelector('[data-key="R"]');
        if (repeat && repeat.textContent !== state.retry) repeat.textContent = state.retry;
      }
      text('school-scoring', state.scoring || '');
      byId('school-scoring').hidden = !state.scoring;
      text('mobile-school-score', (state.score || '').replace(/\n/g, ' · '));
      byId('mobile-school-score').hidden = !state.tutorial || !state.score || state.finished || state.complete;
      text('mobile-school-rules-text', state.rules || '');
      text('mobile-school-rules-label', state.rulesLabel || '');
      byId('mobile-school-rules').hidden = !state.tutorial || !state.rules;
      text('school-flip', state.flip || '');
      byId('school-flip').hidden = !state.flip;
      byId('mobile-lesson').hidden = !state.tutorial || state.finished || state.complete;
      text('mobile-lesson-title', state.title || '');
      text('mobile-lesson-instruction', state.instruction || '');
      const blocked = ended || review || promotion || state.finished || state.complete;
      byId('touch-first').hidden = blocked;
      byId('touch-second').hidden = blocked || single;
      for (const button of document.querySelectorAll('[data-hold]')) button.disabled = blocked;
      const dialog = promotion || state.finished || state.complete || ended && !review;
      if (dialog && byId('mobile-dialog').hidden) dialogShownAt = Date.now();
      byId('mobile-dialog').hidden = !dialog;
      byId('mobile-promotion').hidden = !promotion || single && ownSide !== state.turn;
      byId('mobile-result').hidden = !ended || review || state.complete;
      byId('mobile-complete').hidden = !state.complete;
      text('mobile-dialog-title', promotion ? window.FlappyText.get('mobile', 'dialog.promotion.title')
        : state.tutorial && (state.finished || state.complete) ? state.title : state.result || '');
      text('mobile-dialog-note', promotion ? single && ownSide !== state.turn ? window.FlappyText.get('mobile', 'dialog.promotion.waiting')
          : window.FlappyText.get('mobile', 'dialog.promotion.choose')
          : state.tutorial && (state.finished || state.complete) ? state.instruction + (state.score ? '\n' + state.score.replace(/\n/g, ' · ') : '')
            // A result shows only its reason: the summary and button marks below carry the score and
            // both rematch choices, and the online bar keeps the connection status.
            : state.reason || '');
    }
  };
})();
