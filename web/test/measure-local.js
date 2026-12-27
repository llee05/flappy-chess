async () => {
  const play = document.getElementById('play');
  const history = document.getElementById('history-summary');
  if (play.disabled || document.body.dataset.game || history.dataset.fen) throw Error('Expected a ready lobby');
  const heap = () => performance.memory?.usedJSHeapSize ?? null;
  const lobbyHeap = heap();
  const start = performance.now();
  await new Promise((resolve, reject) => {
    const observer = new MutationObserver(() => {
      if (history.dataset.fen) {
        observer.disconnect();
        clearTimeout(timeout);
        resolve();
      }
    });
    const timeout = setTimeout(() => {
      observer.disconnect();
      reject(Error('No first board update in 15 seconds'));
    }, 15000);
    observer.observe(history, { attributes: true, attributeFilter: ['data-fen'] });
    play.click();
  });
  const firstBoard = performance.now() - start;
  const firstHeap = heap();
  const frame = () => new Promise(requestAnimationFrame);
  const intervals = [];
  let previous = await frame();
  for (let i = 0; i < 120; i++) {
    const current = await frame();
    intervals.push(current - previous);
    previous = current;
  }
  const endHeap = heap();
  const resources = performance.getEntriesByType('resource');
  const assets = resources.filter(entry => entry.name.startsWith(new URL('assets/', location.href).href));
  const bytes = entries => entries.reduce((sum, entry) => sum + entry.encodedBodySize, 0);
  const sorted = [...intervals].sort((a, b) => a - b);
  return {
    viewport: [innerWidth, innerHeight, devicePixelRatio],
    domContentLoadedMs: performance.getEntriesByType('navigation')[0].domContentLoadedEventEnd,
    firstBoardMs: firstBoard, resourceBytes: bytes(resources),
    assetCount: assets.length, assetBytes: bytes(assets),
    assetSpanMs: assets.length ? Math.max(...assets.map(e => e.responseEnd)) - Math.min(...assets.map(e => e.startTime)) : null,
    heapBytes: [lobbyHeap, firstHeap, endHeap],
    frameMs: { median: (sorted[59] + sorted[60]) / 2, p95: sorted[113], max: sorted[119],
      over25: intervals.filter(ms => ms > 25).length, samples: intervals.length }
  };
}
