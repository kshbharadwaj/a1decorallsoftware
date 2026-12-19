// Restores premium APK assets from assets-*.json (WebP q90 bytes, base64 text; Android decodes by content).
import fs from 'node:fs';
import path from 'node:path';
const root = path.dirname(new URL(import.meta.url).pathname);
let n = 0;
const names = fs.readdirSync(root).filter(f => /^assets-\d+\.json$/.test(f))
  .sort((a, b) => parseInt(a.slice(7)) - parseInt(b.slice(7)));
for (const name of names) {
  const data = JSON.parse(fs.readFileSync(path.join(root, name), 'utf8'));
  for (const [rel, b64] of Object.entries(data)) {
    const dest = path.join(root, 'assets', rel);
    fs.mkdirSync(path.dirname(dest), { recursive: true });
    fs.writeFileSync(dest, Buffer.from(b64, 'base64'));
    n++;
  }
}
console.log('Restored', n, 'asset files');
