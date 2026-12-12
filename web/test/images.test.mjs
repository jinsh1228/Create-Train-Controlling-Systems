import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile, writeFile, copyFile, rm } from 'node:fs/promises';
import path from 'node:path';
import { setTimeout } from 'node:timers/promises';
import { imageAssets } from '../tools/images.mjs';
import { web, root, bundle } from '../tools/bundle.mjs';

async function fixture(run) {
  const directory = await mkdtemp(path.join(web, 'test', 'images-'));
  try {
    await copyFile(path.join(web, 'test/fixtures/colors.png'), path.join(directory, 'photo.png'));
    await run(directory);
  } finally {
    assert.ok(directory.startsWith(path.join(web, 'test', 'images-')));
    await rm(directory, { recursive: true, force: true });
  }
}

test('embeds HTML, CSS, inline SVG and nested SVG images while preserving sizing', async () => fixture(async directory => {
  await writeFile(path.join(directory, 'nested.svg'), '<svg xmlns="http://www.w3.org/2000/svg" width="32" height="16"><image href="photo.png" width="32" height="16"/></svg>');
  const images = imageAssets(web);
  const html = await images.html('<style>div { background: url("photo.png") center/contain; }</style>'
    + '<img src="photo.png" width="64" height="32" style="object-fit:cover" alt="A &amp; B">'
    + '<svg><image href="photo.png" /></svg><img src="nested.svg">', directory);
  assert.ok(html.includes('data:image/png;base64,'));
  assert.ok(html.includes('width="64" height="32"'));
  assert.ok(html.includes('object-fit:cover'));
  assert.ok(html.includes('alt="A &amp; B"'));
  const encoded = html.match(/data:image\/svg\+xml;base64,([^"']+)/)[1];
  assert.ok(Buffer.from(encoded, 'base64').toString().includes('data:image/png;base64,'));
  assert.equal(images.files.size, 2);
  for (const source of ['https://example.org/a.png', '../../../README.md', 'data:text/html,test']) {
    await assert.rejects(() => images.image(source, directory));
  }
  await assert.rejects(() => images.html('<svg><animate attributeName="x"/></svg>', directory), /SMIL/);
  await assert.rejects(() => images.html('<img srcset="photo.png 1x">', directory), /srcset/);
}));

test('image imports and CSS URLs bundle and image-only edits trigger a new valid screen', async () => fixture(async directory => {
  const entry = path.join(directory, 'main.js');
  const template = path.join(directory, 'index.html');
  await writeFile(entry, 'import photo from "./photo.png"; import "./style.css"; document.getElementById("photo").setAttribute("src", photo);');
  await writeFile(path.join(directory, 'style.css'), 'body { background-image: url("./photo.png"); }');
  await writeFile(template, '<html><head><!-- trainlcd:style --></head><body><img id="photo"><!-- trainlcd:script --></body></html>');
  const pages = [];
  const failures = [];
  const build = await bundle({ id: 'test:images', entry, template }, (_, html) => pages.push(html), error => failures.push(error));
  async function until(predicate) {
    for (let attempt = 0; attempt < 100; attempt++) {
      if (predicate()) return;
      await setTimeout(100);
    }
    assert.fail(`Timed out waiting for image rebuild: ${failures.join('\n')}`);
  }
  try {
    await build.watch();
    await until(() => pages.length > 0);
    assert.ok(pages[0].includes('background-image:url(data:image/png;base64,'));
    assert.ok(!pages[0].includes('data:text/plain'));
    const before = pages.at(-1);
    const replacement = await readFile(path.join(web, 'test/fixtures/alpha.png'));
    await writeFile(path.join(directory, 'photo.png'), replacement);
    await until(() => pages.at(-1) !== before);
    assert.ok(pages.at(-1).includes(replacement.toString('base64')));
    const valid = pages.at(-1);
    await writeFile(entry, 'import missing from "./missing.png"; window.photo = missing;');
    await until(() => failures.length > 0);
    assert.equal(pages.at(-1), valid);
  } finally { await build.dispose(); }
}));
