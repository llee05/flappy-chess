// Capture resource-load errors as well as runtime failures, including a missing game.js.
window.addEventListener('error', event => {
  if (event.target !== window && event.target?.tagName !== 'SCRIPT') return;
  document.getElementById('welcome').hidden = false;
  for (const id of ['play', 'tutorial', 'solo', 'matchmake', 'challenge', 'host', 'join']) {
    document.getElementById(id).disabled = true;
  }
  const status = document.getElementById('status');
  status.hidden = false;
  status.textContent = 'The game could not start. Refresh to retry with WebGL enabled.';
}, true);
