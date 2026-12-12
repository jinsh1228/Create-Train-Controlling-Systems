import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { watchFile, unwatchFile } from 'node:fs';
import path from 'node:path';
import { web, loadScreens, bundle } from './bundle.mjs';
import { previewViewport } from '../preview/state.js';

const host = '127.0.0.1:8450';
const origin = `http://${host}`;
const clients = new Set();
let pages = new Map();
let builds = [];
let body = '{}';
let etag = '"empty"';
let restarting = Promise.resolve();

function broadcast(event) {
  for (const client of clients) client.write(`data: ${JSON.stringify(event)}\n\n`);
}

function publish(id, html) {
  pages.set(id, html);
  refreshManifest();
  broadcast({ type: 'reload', id });
  console.log(`Updated ${id} (${Buffer.byteLength(html)} bytes)`);
}

function refreshManifest() {
  body = JSON.stringify(Object.fromEntries(pages));
  etag = `"${createHash('sha256').update(body).digest('hex')}"`;
}

function failure(message) {
  console.error(message);
  broadcast({ type: 'error', message });
}

async function configure() {
  const screens = await loadScreens();
  await Promise.all(builds.map(build => build.dispose()));
  builds = [];
  pages = new Map([...pages].filter(([id]) => screens.some(screen => screen.id === id)));
  refreshManifest();
  broadcast({ type: 'reload' });
  for (const screen of screens) {
    const build = await bundle(screen, publish, failure);
    builds.push(build);
    await build.watch();
  }
}

const server = createServer(async (request, response) => {
  try {
    response.setHeader('Cache-Control', 'no-store');
    response.setHeader('X-Content-Type-Options', 'nosniff');
    if (request.headers.host !== host || (request.headers.origin && request.headers.origin !== origin)
        || request.headers['sec-fetch-site'] === 'cross-site' || request.method !== 'GET') {
      response.writeHead(403).end('Local TrainLCD development requests only');
      return;
    }
    const url = new URL(request.url, origin);
    if (url.pathname === '/favicon.ico') {
      response.writeHead(204).end();
    } else if (url.pathname === '/manifest') {
      if (request.headers['x-trainlcd-dev'] !== '1') return response.writeHead(403).end();
      response.setHeader('ETag', etag);
      if (request.headers['if-none-match'] === etag) return response.writeHead(304).end();
      response.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' }).end(body);
    } else if (url.pathname === '/events') {
      response.writeHead(200, { 'Content-Type': 'text/event-stream', Connection: 'keep-alive' });
      response.write(': connected\n\n');
      clients.add(response);
      request.on('close', () => clients.delete(response));
    } else if (url.pathname === '/screens') {
      response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify([...pages.keys()]));
    } else if (url.pathname === '/screen') {
      const html = pages.get(url.searchParams.get('id'));
      if (!html) return response.writeHead(404).end('Screen has not built yet');
      const viewport = previewViewport(html, url.searchParams.get('width') ?? 512, url.searchParams.get('height') ?? 256);
      response.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }).end(html.replace('<head>',
        `<head><script src="/bridge.js" data-width="${viewport.width}" data-height="${viewport.height}"></script>`));
    } else {
      const files = { '/': 'index.html', '/preview.js': 'preview.js', '/bridge.js': 'bridge.js', '/mock.json': 'mock.json', '/state.js': 'state.js' };
      const file = files[url.pathname];
      if (!file) return response.writeHead(404).end();
      const contentType = file.endsWith('.js') ? 'text/javascript' : file.endsWith('.json') ? 'application/json' : 'text/html';
      response.writeHead(200, { 'Content-Type': `${contentType}; charset=utf-8` }).end(await readFile(path.join(web, 'preview', file)));
    }
  } catch (error) {
    console.error(error.message);
    if (!response.headersSent) response.writeHead(500);
    response.end('Preview request failed; see terminal');
  }
});

server.on('error', error => { console.error(error.message); process.exit(1); });
server.listen(8450, '127.0.0.1', () => console.log(`TrainLCD preview: ${origin}\nrunClient LCDs update automatically. Ctrl+C to stop.`));
await configure();
const config = path.join(web, 'screens.json');
watchFile(config, { interval: 500 }, () => {
  restarting = restarting.then(configure).catch(error => failure(error.message));
});

async function shutdown() {
  unwatchFile(config);
  for (const client of clients) client.end();
  server.close();
  await Promise.all(builds.map(build => build.dispose()));
}

process.once('SIGINT', shutdown);
process.once('SIGTERM', shutdown);
