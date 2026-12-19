import fs from 'node:fs';
const root = new URL('..', import.meta.url).pathname;
const template = fs.readFileSync(root + 'src/worker-template.js', 'utf8');
const store = fs.readFileSync(root + 'src/store.html', 'utf8');
const admin = fs.readFileSync(root + 'src/admin.html', 'utf8');
const out = template
  .replace('__STORE_HTML_JSON__', JSON.stringify(store))
  .replace('__ADMIN_HTML_JSON__', JSON.stringify(admin));
fs.mkdirSync(root + 'dist', { recursive: true });
fs.writeFileSync(root + 'dist/worker.js', out);
console.log('Built dist/worker.js', out.length, 'bytes');
