import { context } from 'esbuild';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { imageAssets, imagePattern } from './images.mjs';

export const root = fileURLToPath(new URL('../../', import.meta.url));
export const web = path.join(root, 'web');

function localFile(file) {
  if (typeof file !== 'string') throw new Error('Screen entry and template must be file names');
  const resolved = path.resolve(web, file);
  if (!resolved.startsWith(web + path.sep)) throw new Error(`File must be inside web/: ${file}`);
  return resolved;
}

export async function loadScreens() {
  const screens = JSON.parse(await readFile(path.join(web, 'screens.json'), 'utf8'));
  if (!screens || Array.isArray(screens) || typeof screens !== 'object' || Object.keys(screens).length > 32) {
    throw new Error('screens.json must contain at most 32 screens');
  }
  return Object.entries(screens).map(([id, screen]) => {
    if (!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id) || id.includes('..') || id.split(':')[1].startsWith('/')) {
      throw new Error(`Invalid screen ID: ${id}`);
    }
    return { id, entry: localFile(screen.entry), template: localFile(screen.template) };
  });
}

export function inlinePage(template, javascript, css = '') {
  if (!template.includes('<!-- trainlcd:script -->') || !template.includes('<!-- trainlcd:style -->')) {
    throw new Error('Template needs trainlcd:style and trainlcd:script comment markers');
  }
  const html = template.replace('<!-- trainlcd:style -->', () => `<style>${css.replace(/<\/style/gi, '<\\/style')}</style>`)
    .replace('<!-- trainlcd:script -->', () => `<script>${javascript.replace(/<\/script/gi, '<\\/script')}</script>`);
  if (Buffer.byteLength(html) > 4194304) throw new Error('Bundled screen exceeds the 4 MiB HTML limit');
  return html;
}

export async function bundle(screen, publish, failure = console.error) {
  let template;
  return context({
    absWorkingDir: root,
    entryPoints: ['trainlcd-entry'],
    outfile: path.join(root, 'dist', 'bundle.js'),
    bundle: true,
    write: false,
    minify: true,
    format: 'iife',
    platform: 'browser',
    target: 'es2020',
    jsx: 'automatic',
    jsxImportSource: 'preact',
    legalComments: 'inline',
    define: { 'process.env.NODE_ENV': '"production"' },
    logLevel: 'silent',
    plugins: [{
      name: 'trainlcd-single-html',
      setup(build) {
        build.onResolve({ filter: /^trainlcd-entry$/ }, () => ({ path: 'entry', namespace: 'trainlcd' }));
        build.onResolve({ filter: imagePattern }, async args => {
          if (args.kind !== 'url-token') return;
          const images = imageAssets(web);
          try {
            return { path: await images.image(args.path, args.resolveDir), external: true, watchFiles: [...images.files] };
          } catch (error) {
            return { errors: [{ text: error.message }], watchFiles: [...images.files] };
          }
        });
        build.onLoad({ filter: /.*/, namespace: 'trainlcd' }, async () => {
          const images = imageAssets(web);
          try {
            template = await images.html(await readFile(screen.template, 'utf8'), path.dirname(screen.template));
            return { contents: `import ${JSON.stringify(screen.entry)};`, resolveDir: root,
              watchFiles: [screen.template, ...images.files] };
          } catch (error) {
            return { errors: [{ text: error.message }], watchFiles: [screen.template, ...images.files] };
          }
        });
        build.onLoad({ filter: imagePattern }, async args => {
          const images = imageAssets(web);
          try {
            const url = await images.image(args.path, web);
            return { contents: url, loader: 'text', watchFiles: [...images.files] };
          } catch (error) {
            return { errors: [{ text: error.message }], watchFiles: [...images.files] };
          }
        });
        build.onEnd(async result => {
          if (result.errors.length) {
            failure(`${screen.id}: ${result.errors.map(error => error.text).join('\n')}`);
            return;
          }
          try {
            const js = result.outputFiles.find(file => file.path.endsWith('.js')).text;
            const css = result.outputFiles.find(file => file.path.endsWith('.css'))?.text;
            await publish(screen.id, inlinePage(template, js, css));
          } catch (error) {
            failure(`${screen.id}: ${error.message}`);
            return { errors: [{ text: error.message }] };
          }
        });
      },
    }],
  });
}

export async function writeScreen(directory, id, html) {
  const [namespace, name] = id.split(':');
  const target = path.join(directory, 'assets', namespace, 'screens', `${name}.html`);
  await mkdir(path.dirname(target), { recursive: true });
  await writeFile(target, html);
}
