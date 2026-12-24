// Online connection presence and labels. network.js owns the data channel; this
// script tells the other player when this tab is in the background, and keeps a
// match that has not finished loading alive while the game waits for a frame.
(() => {
  'use strict';
  const byId = id => document.getElementById(id);
  const PRESENCE_INTERVAL = 2000;
  const open = () => document.body.dataset.connection === 'open';
  const report = () => { if (open()) window.FlappyNetwork?.presence(document.hidden); };
  const name = (element, value) => {
    if (element && element.getAttribute('aria-label') !== value) element.setAttribute('aria-label', value);
  };

  name(byId('network-bar'), window.FlappyText.get('network', 'bar.label'));
  name(byId('network-health'), window.FlappyText.get('network', 'bar.quality'));
  name(byId('leave-room'), window.FlappyText.get('network', 'bar.leave.label'));

  document.addEventListener('visibilitychange', report);
  window.addEventListener('pageshow', report);
  // Closing the tab or navigating away is leaving on purpose.
  window.addEventListener('pagehide', event => { if (!event.persisted) window.FlappyNetwork?.goodbye(); });
  // A hidden page may never render, so the game cannot send its own heartbeat
  // until it returns; the same holds for a visible page whose board is loading.
  setInterval(() => {
    if (open() && (document.hidden || document.body.dataset.game !== 'ready')) report();
  }, PRESENCE_INTERVAL);
})();
