// Restores premium APK asset PNGs from assets-*.json (binary stored as base64 text).
import fs from 'node:fs';
import path from 'node:path';
const root = path.dirname(new URL(import.meta.url).pathname);
let n = 0;
for (const name of ['assets-1.json','assets-2.json','assets-3.json','assets-4.json','assets-5.json','assets-6.json','assets-7.json','assets-8.json','assets-9.json','assets-10.json']) {
  const data = JSON.parse(fs.readFileSync(path.join(root, name), 'utf8'));
  for (const [rel, b64] of Object.entries(data)) {
    const dest = path.join(root, 'assets', rel);
    fs.mkdirSync(path.dirname(dest), {recursive:true});
    fs.writeFileSync(dest, Buffer.from(b64, 'base64'));
    n++;
  }
}
console.log('Restored', n, 'asset files');
