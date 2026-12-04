import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { previewServer } from './browser.mjs';

const formats = { svg: 'image/svg+xml', woff2: 'font/woff2', webp: 'image/webp', avif: 'image/avif',
  wav: 'audio/wav', mp3: 'audio/mpeg', ogg: 'audio/ogg', m4a: 'audio/mp4' };

for (const java of [false, true]) {
  test(`${java ? 'JDK preview' : 'browser-test'} server describes shipped image, font and audio formats`, { timeout: 30000 }, async () => {
    const root = await mkdtemp(resolve(tmpdir(), 'flappy-chess-mime-'));
    let server, child;
    try {
      for (const extension of Object.keys(formats)) await writeFile(resolve(root, 'asset.' + extension), 'fixture');
      let base;
      if (java) {
        const source = fileURLToPath(new URL('../src/main/java/com/example/flappychess/web/ServeWeb.java', import.meta.url));
        child = spawn('java', [source, root, '0'], { stdio: ['ignore', 'pipe', 'pipe'] });
        base = await new Promise((resolve, reject) => {
          let output = '', errors = '';
          const timer = setTimeout(() => reject(new Error('Preview server did not start: ' + errors)), 20000);
          child.on('error', error => { clearTimeout(timer); reject(error); });
          child.on('exit', code => { clearTimeout(timer); reject(new Error(`Preview exited ${code}: ${errors}`)); });
          child.stderr.on('data', chunk => { errors += chunk; });
          child.stdout.on('data', chunk => {
            output += chunk;
            const url = output.match(/http:\/\/localhost:\d+\//)?.[0];
            if (url) { clearTimeout(timer); resolve(url); }
          });
        });
      } else {
        server = previewServer(root);
        server.listen(0, '127.0.0.1');
        await once(server, 'listening');
        base = `http://127.0.0.1:${server.address().port}/flappy-chess/`;
      }
      for (const [extension, type] of Object.entries(formats)) {
        for (const method of java ? ['GET', 'HEAD'] : ['GET']) {
          const response = await fetch(base + 'asset.' + extension, { method });
          assert.equal(response.status, 200);
          assert.equal(response.headers.get('content-type'), type);
          await response.arrayBuffer();
        }
      }
    } finally {
      if (child && child.exitCode === null) {
        const stopped = once(child, 'exit'); child.kill(); await stopped;
      }
      if (server) await new Promise(resolve => server.close(resolve));
      await rm(root, { recursive: true, force: true });
    }
  });
}
