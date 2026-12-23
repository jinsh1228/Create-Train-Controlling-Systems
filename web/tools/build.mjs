import { mkdir, readFile, writeFile, copyFile } from 'node:fs/promises';
import path from 'node:path';
import { root, loadScreens, bundle, writeScreen } from './bundle.mjs';

const mod = process.argv.includes('--mod');
const directory = path.join(root, mod ? 'src/main/resources' : 'build/lcd-screens-pack');
const noto = mod ? await readFile(path.join(root, 'web/screens/shared/fonts/noto-sans-jp-bold.ttf'), 'base64') : null;
for (const screen of await loadScreens()) {
  const build = await bundle(screen, async (id, html) => {
    if (noto) {
      // Gradle already includes this font for Minecraft's LCD text. ScreenCache expands the URL when it loads a page.
      html = html.replaceAll(`data:font/ttf;base64,${noto}`, 'cfs-lcd-font:noto-sans-jp-bold');
    }
    await writeScreen(directory, id, html);
    console.log(`${id}: ${Buffer.byteLength(html)} bytes`);
  });
  try { await build.rebuild(); } finally { await build.dispose(); }
}
if (!mod) {
  await mkdir(directory, { recursive: true });
  await copyFile(path.join(root, 'licenses/web/preact.txt'), path.join(directory, 'PREACT-LICENSE.txt'));
  await writeFile(path.join(directory, 'pack.mcmeta'), JSON.stringify({
    pack: { pack_format: 34, description: 'Create: Train Controlling Systems LCD screens' },
  }, null, 2) + '\n');
}
console.log(`Screens written to ${directory}`);
