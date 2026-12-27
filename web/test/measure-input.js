async () => {
  // Run on a touch-layout local match at rest. Time synthetic DOM events through
  // the game's input and rendering paths, excluding physical input and display lag.
  const button = document.querySelector('[data-hold="E"]');
  const canvas = document.getElementById('canvas');
  const target = document.getElementById('action-feedback');
  if (document.body.dataset.game !== 'ready' || !button.getClientRects().length || button.disabled) {
    throw Error('Expected a running local match with touch controls');
  }
  canvas.focus();
  const samples = [];
  const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
  const observer = new MutationObserver(() => {
    const sample = samples.at(-1);
    if (!sample || sample.feedbackMs !== null || !target.textContent) return;
    sample.feedbackMs = performance.now() - sample.start;
    sample.message = target.textContent;
  });
  observer.observe(target, { childList: true, characterData: true, subtree: true });
  try {
    // ABBA makes each input perform both pickups and cancellations. Vary the frame phase.
    for (let i = 0; i < 32; i++) {
      await wait(130 + (i * 7) % 31);
      const touch = i % 4 === 1 || i % 4 === 2;
      const event = down => touch
        ? new PointerEvent(down ? 'pointerdown' : 'pointerup', { pointerType: 'touch', pointerId: 1,
          isPrimary: true, bubbles: true, cancelable: true, button: 0, buttons: +down })
        : new KeyboardEvent(down ? 'keydown' : 'keyup', { key: 'e', code: 'KeyE', which: 69,
          keyCode: 69, bubbles: true, cancelable: true });
      const down = event(true);
      samples.push({ source: touch ? 'touch' : 'keyboard', start: down.timeStamp, feedbackMs: null });
      const control = touch ? button : canvas;
      control.dispatchEvent(down);
      await wait(55);
      control.dispatchEvent(event(false));
    }
    await wait(250);
    return samples;
  } finally {
    observer.disconnect();
  }
}
