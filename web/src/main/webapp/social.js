// Invite and result sharing, and the post-game controls outside the board canvas.
(() => {
  'use strict';
  const byId = id => document.getElementById(id);
  const paint = (element, value) => { if (element && element.textContent !== value) element.textContent = value; };
  let exportPgn = null, current = null, paintedKey = '';

  // The page itself, without a room hash or query: results never carry room ids or names.
  const siteUrl = () => {
    const url = new URL('./', location.href);
    url.hash = '';
    url.search = '';
    return url.href;
  };

  /**
   * Native share sheet where available, then the clipboard, then a selected text field.
   * Resolves to 'shared', 'cancelled', 'copied' or 'manual' so callers can report each outcome.
   */
  async function share(payload, field, manualValue) {
    if (typeof navigator.share === 'function') {
      try {
        await navigator.share(payload);
        return 'shared';
      } catch (error) {
        if (error && error.name === 'AbortError') return 'cancelled';
      }
    }
    const copy = [payload.text, payload.url].filter(Boolean).join('\n');
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable');
      await navigator.clipboard.writeText(copy);
      return 'copied';
    } catch { /* Clipboard permission is optional; fall back to manual copying. */ }
    if (field) {
      if (manualValue !== undefined) field.value = manualValue;
      field.hidden = false;
      field.focus();
      field.select();
    }
    return 'manual';
  }

  function resultPayload(state = current) {
    const params = { outcome: state.outcome, reason: state.reason, moves: state.moves, score: state.shareScore || state.score,
      mode: {
        LOCAL: FlappyText.get('lobby', 'share.result.mode.LOCAL'),
        SOLO: FlappyText.get('lobby', 'share.result.mode.SOLO'),
        ONLINE: FlappyText.get('lobby', 'share.result.mode.ONLINE')
      }[state.mode] };
    return { title: FlappyText.get('lobby', 'share.result.title'),
      text: FlappyText.get('lobby', 'share.result.text', params), url: siteUrl() };
  }

  function feedback(message) {
    const bar = byId('result-share');
    paint(byId('share-feedback'), message);
    bar.dataset.feedback = message ? 'true' : 'false';
    refreshBar();
  }

  async function shareResult() {
    if (!current) return '';
    const payload = resultPayload();
    const field = byId('result-share-text');
    const outcome = await share(payload, field, `${payload.text} ${payload.url}`);
    feedback({
      shared: FlappyText.get('lobby', 'share.result.shared'),
      cancelled: FlappyText.get('lobby', 'share.cancelled'),
      copied: FlappyText.get('lobby', 'share.result.copied'),
      manual: FlappyText.get('lobby', 'share.result.manual')
    }[outcome]);
    return outcome;
  }

  function savePgn() {
    if (!current || !exportPgn) return;
    const message = exportPgn();
    if (message) feedback(message);
  }

  function refreshBar() {
    const bar = byId('result-share');
    const visible = !!current && current.ended && !current.review;
    const mobile = document.body.classList.contains('mobile');
    // Touch layouts keep their actions in the result dialog; the bar only carries feedback there.
    bar.hidden = !visible || mobile && bar.dataset.feedback !== 'true' && byId('result-share-text').hidden;
  }

  function reset() {
    byId('result-share-text').hidden = true;
    byId('result-share-text').value = '';
    paint(byId('share-feedback'), '');
    byId('result-share').dataset.feedback = 'false';
  }

  /** Called every frame by the launcher; repaints only when the finished round changes. */
  function describe(state) {
    if (!state.ended) {
      if (current) { current = null; paintedKey = ''; reset(); }
      delete document.body.dataset.result;
      refreshBar();
      return;
    }
    const key = [state.round, state.outcome, state.reason, state.moves, state.score, state.own, state.other,
      state.review].join('|');
    const newRound = !current || current.round !== state.round || current.mode !== state.mode;
    current = state;
    document.body.dataset.result = state.mode.toLowerCase();
    if (newRound) reset();
    if (key !== paintedKey) {
      paintedKey = key;
      const summary = byId('mobile-result-summary');
      paint(summary, state.online ? `${state.line}\n${state.ownLabel} · ${state.otherLabel}` : state.line);
      summary.dataset.moves = String(state.moves);
      summary.dataset.score = state.score;
      summary.dataset.own = state.own;
      summary.dataset.other = state.other;
      for (const [selector, choice] of [['[data-key="R"]', 'AGAIN'], ['[data-key="X"]', 'SWAP']]) {
        const button = byId('mobile-result').querySelector(selector);
        if (!button) continue;
        const chosen = state.online && state.own === choice;
        button.classList.toggle('chosen', chosen);
        button.classList.toggle('requested', state.online && state.other === choice);
        if (state.online) button.setAttribute('aria-pressed', String(chosen)); else button.removeAttribute('aria-pressed');
      }
    }
    refreshBar();
  }

  window.FlappySocial = {
    share, siteUrl, resultPayload, describe, shareResult, savePgn,
    bind(pgn) { exportPgn = pgn; },
    current: () => current
  };

  for (const id of ['share-result', 'mobile-share-result']) byId(id)?.addEventListener('click', () => shareResult());
  for (const id of ['save-pgn', 'mobile-save-pgn']) byId(id)?.addEventListener('click', () => savePgn());
})();
