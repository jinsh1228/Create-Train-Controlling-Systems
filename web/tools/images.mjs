import { readFile, realpath } from 'node:fs/promises';
import path from 'node:path';
import { parse, serialize, serializeOuter } from 'parse5';
import valueParser from 'postcss-value-parser';

const formats = { '.svg': 'image/svg+xml', '.png': 'image/png', '.apng': 'image/png', '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg', '.webp': 'image/webp', '.gif': 'image/gif', '.bmp': 'image/bmp', '.ico': 'image/x-icon',
  // Fonts for CSS @font-face; the LCD renderer reads TrueType and OpenType only.
  '.ttf': 'font/ttf', '.otf': 'font/otf' };
export const imagePattern = /\.(svg|png|apng|jpe?g|webp|gif|bmp|ico|ttf|otf)$/i;

export function imageAssets(root) {
  const files = new Set();
  const cache = new Map();

  async function image(reference, directory, ancestors = []) {
    if (reference.startsWith('#') || reference.startsWith('data:image/')) return reference;
    if (!path.isAbsolute(reference) && /^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(reference)) throw new Error(`External images are disabled: ${reference}`);
    const filename = path.resolve(directory, decodeURIComponent(reference));
    files.add(filename);
    const resolved = await realpath(filename);
    const base = await realpath(root);
    if (!resolved.startsWith(base + path.sep)) throw new Error(`Images must be inside web/: ${reference}`);
    if (ancestors.includes(resolved)) throw new Error(`Circular SVG image reference: ${reference}`);
    if (cache.has(resolved)) return cache.get(resolved);
    const format = formats[path.extname(resolved).toLowerCase()];
    if (!format) throw new Error(`Unsupported image format: ${reference}`);
    let bytes = await readFile(resolved);
    if (bytes.length > 4 * 1024 * 1024) throw new Error(`Image exceeds 4 MiB: ${reference}`);
    if (format === 'image/svg+xml') {
      const document = parse(bytes.toString('utf8'));
      await visit(document, path.dirname(resolved), [...ancestors, resolved]);
      const body = document.childNodes.find(node => node.tagName === 'html')?.childNodes.find(node => node.tagName === 'body');
      const svg = body?.childNodes.find(node => node.tagName === 'svg');
      if (!svg) throw new Error(`Invalid SVG: ${reference}`);
      bytes = Buffer.from(serializeOuter(svg));
    }
    const url = `data:${format};base64,${bytes.toString('base64')}`;
    cache.set(resolved, url);
    return url;
  }

  async function css(text, directory, ancestors) {
    const parsed = valueParser(text);
    const urls = [];
    parsed.walk(node => { if (node.type === 'function' && node.value.toLowerCase() === 'url') urls.push(node); });
    for (const node of urls) {
      const reference = valueParser.stringify(node.nodes).trim().replace(/^(['"])(.*)\1$/s, '$2');
      node.nodes = [{ type: 'string', quote: '"', value: await image(reference, directory, ancestors) }];
    }
    return parsed.toString();
  }

  async function visit(node, directory, ancestors = []) {
    if (['animate', 'animateMotion', 'animateTransform', 'set'].includes(node.tagName)
        && node.namespaceURI === 'http://www.w3.org/2000/svg') {
      throw new Error('SVG SMIL animation is unsupported; use CSS animation on the image or JavaScript on inline SVG');
    }
    for (const attr of node.attrs || []) {
      if (attr.name === 'src' && node.tagName === 'img'
          || attr.name === 'href' && node.tagName === 'image') {
        attr.value = await image(attr.value, directory, ancestors);
      } else if (attr.name === 'style') {
        attr.value = await css(attr.value, directory, ancestors);
      } else if (attr.name === 'srcset') {
        throw new Error('srcset is unsupported in the fixed 512×256 LCD; use img src with CSS sizing');
      } else if (attr.name === 'href' && node.tagName === 'use' && !attr.value.startsWith('#')) {
        throw new Error('SVG use references must point to an ID in the same SVG');
      }
    }
    if (node.tagName === 'style') {
      for (const child of node.childNodes) child.value = await css(child.value, directory, ancestors);
    } else {
      for (const child of node.childNodes || []) await visit(child, directory, ancestors);
    }
  }

  return {
    files,
    image,
    async html(text, directory) {
      const document = parse(text);
      await visit(document, directory);
      return serialize(document);
    },
  };
}
