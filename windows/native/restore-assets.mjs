// Snapshot pushes are UTF-8 only, so app.ico/logo.png are stored base64 in assets.json.
import fs from 'node:fs';
const dir = new URL('.', import.meta.url).pathname;
const data = JSON.parse(fs.readFileSync(dir + 'assets.json', 'utf8'));
for (const [name, b64] of Object.entries(data)) fs.writeFileSync(dir + name, Buffer.from(b64, 'base64'));
console.log('Restored', Object.keys(data).join(', '));
