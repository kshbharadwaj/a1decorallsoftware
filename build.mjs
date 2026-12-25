// Cloudflare Pages build: assembles dist/ from site/ and decodes product images.
import fs from 'node:fs';
import path from 'node:path';
const root = path.dirname(new URL(import.meta.url).pathname);
const dist = path.join(root, 'dist');
fs.rmSync(dist, {recursive:true, force:true});
fs.mkdirSync(dist, {recursive:true});
for (const f of ['index.html','admin.html','PDF.html','order.html','privacy.html','terms.html','support.html','admin-manifest.json','favicon.svg','_routes.json','_redirects','_headers','sitemap.xml','robots.txt','llms.txt','google4cd438ca91f8cc02.html','d878c94303f7d962667da3585ed9f132.txt']) {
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
// Catalogue maker imported items: manifest + base64 photos decoded to catalog-items/
const manifestSrc = path.join(root,'site','catalog-items','manifest.json');
if (fs.existsSync(manifestSrc)) {
  const dest = path.join(dist,'catalog-items','manifest.json');
  fs.mkdirSync(path.dirname(dest), {recursive:true});
  fs.copyFileSync(manifestSrc, dest);
}
let cn = 0;
const catalogChunkFiles = fs.readdirSync(path.join(root,'site'))
  .filter(f => /^catalog-images-\d+\.json$/.test(f)).sort();
for (const chunkFile of catalogChunkFiles) {
  const catalogImages = JSON.parse(fs.readFileSync(path.join(root,'site',chunkFile),'utf8'));
  for (const [rel, b64] of Object.entries(catalogImages)) {
    const dest = path.join(dist, rel);
    fs.mkdirSync(path.dirname(dest), {recursive:true});
    fs.writeFileSync(dest, Buffer.from(b64, 'base64'));
    cn++;
  }
}
console.log('Built dist/ with', n, 'product images and', cn, 'catalogue images');
