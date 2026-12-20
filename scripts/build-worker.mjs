import fs from 'node:fs';
const root = new URL('..', import.meta.url).pathname;
const template = fs.readFileSync(root + 'worker/worker-template.js', 'utf8');
// The store and admin pages are served by Cloudflare Pages
// (aonegiftsanddecor.pages.dev). This Worker is the API backend, so instead of
// embedding the full HTML (which made the deploy payload too large),
// its / and /admin routes redirect to the Pages site.
const redirect = (url) =>
  '<!DOCTYPE html><html><head><meta charset="utf-8">' +
  '<meta http-equiv="refresh" content="0;url=' + url + '">' +
  '<title>A1 Gifts &amp; Decor</title></head><body>' +
  '<p>Redirecting to <a href="' + url + '">' + url + '</a></p></body></html>';
const out = template
  .replace('__STORE_HTML_JSON__', JSON.stringify(redirect('https://aonegiftsanddecor.pages.dev/')))
  .replace('__ADMIN_HTML_JSON__', JSON.stringify(redirect('https://aonegiftsanddecor.pages.dev/admin')));
fs.mkdirSync(root + 'dist', { recursive: true });
fs.writeFileSync(root + 'dist/worker.js', out);
console.log('Built dist/worker.js', out.length, 'bytes');
