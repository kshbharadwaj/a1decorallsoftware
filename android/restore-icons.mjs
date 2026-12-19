// Restores launcher icon PNGs from icons.json (binary files are stored as base64 text in this repo).
import fs from 'node:fs';
import path from 'node:path';
const root = path.dirname(new URL(import.meta.url).pathname);
const icons = JSON.parse(fs.readFileSync(path.join(root,'icons.json'),'utf8'));
for (const [rel, b64] of Object.entries(icons)) {
  const dest = path.join(root, 'res', rel);
  fs.mkdirSync(path.dirname(dest), {recursive:true});
  fs.writeFileSync(dest, Buffer.from(b64, 'base64'));
}
console.log('Restored', Object.keys(icons).length, 'icon files');
