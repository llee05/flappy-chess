// First-visit Flight School recommendation, control help for the active input, and the lobby
// half of a finished lesson's next steps. Every mode stays one tap away; nothing here is modal.
(() => {
  'use strict';
  const byId = id => document.getElementById(id);
  const NEXT_STEP = 'flappy-chess-next-step';
  const section = byId('onboarding');
  const tutorial = byId('tutorial');

  // The progress record belongs to the Java ProgressStore; the lobby only reads it.
  const graduated = () => {
    try {
      const record = JSON.parse(localStorage.getItem('flappy-chess-progress'));
      return Number.isInteger(record?.schema) && record.schema >= 1
        && Array.isArray(record.achievements) && record.achievements.includes('FIRST_FLIGHT');
    } catch { return false; }
  };
  const firstVisit = () => !graduated();

  // Touch or keyboard help, following the input the visitor actually uses.
  let touch = matchMedia('(pointer: coarse)').matches;
  const renderControls = () => {
    const help = byId('onboarding-controls');
    const lines = touch
      ? [window.FlappyText.get('onboarding', 'controls.touch'), window.FlappyText.get('flight-school', 'controls.touch')]
      : [window.FlappyText.get('onboarding', 'controls.keyboard'), window.FlappyText.get('flight-school', 'controls.white'),
        window.FlappyText.get('flight-school', 'controls.black')];
    const value = lines.join('\n');
    if (help.textContent !== value) help.textContent = value;
    help.dataset.input = touch ? 'touch' : 'keyboard';
  };
  const useInput = isTouch => {
    if (touch === isTouch) return;
    touch = isTouch;
    renderControls();
  };
  window.addEventListener('pointerdown', event => useInput(event.pointerType === 'touch'), true);
  window.addEventListener('keydown', () => useInput(false), true);

  const render = () => {
    section.dataset.visitor = firstVisit() ? 'new' : 'returning';
    renderControls();
  };

  // The lesson buttons are ready exactly when Flight School is.
  const syncReady = () => {
    for (const id of ['onboarding-start', 'onboarding-moves']) byId(id).disabled = tutorial.disabled;
  };
  byId('onboarding-start').addEventListener('click', () => tutorial.click());

  // A finished lesson asks for the computer or a friend, then the page reloads into the lobby.
  const request = step => {
    try { sessionStorage.setItem(NEXT_STEP, step); } catch { /* The lobby still opens without it. */ }
  };
  const takeRequest = () => {
    try {
      const step = sessionStorage.getItem(NEXT_STEP);
      sessionStorage.removeItem(NEXT_STEP);
      return step;
    } catch { return null; }
  };
  // Each step uses the lobby's own launch path. The easy computer choice is not saved as a preference.
  const run = step => {
    if (step === 'COMPUTER') {
      byId('solo-side').value = 'WHITE';
      byId('solo-chess').value = 'EGG';
      byId('solo-flight').value = 'EASY';
      byId('level-panel').dispatchEvent(new CustomEvent('flappy-solo-start'));
      return true;
    }
    if (step === 'FRIEND') {
      window.setLobbyChallengeOpen?.(true);
      byId('host').focus();
      return true;
    }
    return false;
  };
  let pending = takeRequest();
  const runPending = () => {
    if (!pending || tutorial.disabled) return;
    const step = pending;
    pending = null;
    run(step);
  };

  new MutationObserver(() => { syncReady(); runPending(); })
    .observe(tutorial, { attributes: true, attributeFilter: ['disabled'] });
  render();
  syncReady();
  runPending();
  window.FlappyOnboarding = { firstVisit, request, run, render };
})();
