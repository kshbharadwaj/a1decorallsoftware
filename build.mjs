// Cloudflare Pages build: assembles dist/ from site/ and decodes product images.
import fs from 'node:fs';
import path from 'node:path';
const root = path.dirname(new URL(import.meta.url).pathname);
const dist = path.join(root, 'dist');
fs.rmSync(dist, {recursive:true, force:true});
fs.mkdirSync(dist, {recursive:true});
for (const f of ['index.html','admin.html','PDF.html','order.html','favicon.svg','_routes.json','_redirects']) {
  fs.copyFileSync(path.join(root,'site',f), path.join(dist,f));
}
const images = JSON.parse(fs.readFileSync(path.join(root,'site','images.json'),'utf8'));
let n = 0;
for (const [rel, b64] of Object.entries(images)) {
  const dest = path.join(dist, rel);
  fs.mkdirSync(path.dirname(dest), {recursive:true});
  fs.writeFileSync(dest, Buffer.from(b64, 'base64'));
  n++;
}
console.log('Built dist/ with', n, 'product images');
