import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { spawnSync } from 'node:child_process';
import { blake3Hex } from './blake3.mjs';

const root = new URL('..', import.meta.url).pathname;
const pagesDir = root + 'pages/';
fs.copyFileSync(root + 'src/store.html', pagesDir + 'index.html');
fs.copyFileSync(root + 'src/admin.html', pagesDir + 'admin.html');

const catalogSql = fs.readFileSync(root + 'catalog-import.sql', 'utf8');
if (/password_hash|password_salt/i.test(catalogSql)) throw new Error('Catalog SQL must not touch credential hashes');

const contentTypes = {'.html':'text/html; charset=utf-8','.svg':'image/svg+xml','.webp':'image/webp','.jpg':'image/jpeg','.png':'image/png'};
function walk(dir){const out=[];for(const e of fs.readdirSync(dir,{withFileTypes:true})){const f=path.join(dir,e.name);if(e.isDirectory())out.push(...walk(f));else if(e.isFile())out.push(f);}return out;}
const assetFiles = walk(pagesDir).filter(f=>contentTypes[path.extname(f).toLowerCase()]).sort();
const manifest = {};
for (const file of assetFiles) {
  const relative = '/' + path.relative(pagesDir, file).split(path.sep).join('/');
  const base64 = fs.readFileSync(file).toString('base64');
  const ext = path.extname(file).slice(1).toLowerCase();
  manifest[relative] = blake3Hex(base64 + ext).slice(0,32);
}
const productCount = Object.keys(manifest).filter(p=>p.startsWith('/products/')).length;
if (productCount !== 153) throw new Error('Expected 153 product images, found '+productCount);

// Bundle only text payloads; product images already exist in the Pages asset
// store from the earlier upload and are referenced by their hashes.
const entries = [
  {path:'__catalog.sql', bytes:Buffer.from(catalogSql,'utf8')},
  {path:'__worker-template.js', bytes:fs.readFileSync(root+'src/worker-template.js')},
  {path:'__store.html', bytes:fs.readFileSync(root+'src/store.html')},
  {path:'__admin.html', bytes:fs.readFileSync(root+'src/admin.html')},
  {path:'__favicon.svg', bytes:fs.readFileSync(pagesDir+'favicon.svg')}
];
const manifestBytes = Buffer.from(JSON.stringify(entries.map(({bytes,...r})=>({...r,length:bytes.length}))),'utf8');
const header = Buffer.alloc(4); header.writeUInt32BE(manifestBytes.length,0);
const bundle = Buffer.concat([header, manifestBytes, ...entries.map(e=>e.bytes)]);
const gzipped = zlib.gzipSync(bundle,{level:9});
const ALPHABET='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!#$%()*+,-./:;<=>?@^_|~';
function base85(buffer){let out='';for(let i=0;i<buffer.length;i+=4){const c=buffer.subarray(i,Math.min(i+4,buffer.length));let v=0;for(let j=0;j<4;j++)v=v*256+(c[j]||0);const ch=new Array(5);for(let j=4;j>=0;j--){ch[j]=ALPHABET[v%85];v=Math.floor(v/85);}out+=ch.join('');}return out;}
const encoded = base85(gzipped);

const workerMetadata = {main_module:'worker.js',compatibility_date:'2025-09-01',compatibility_flags:[],usage_model:'standard',logpush:false,tags:[],tail_consumers:[],observability:{enabled:true,head_sampling_rate:1,redact_query_string:false,logs:{enabled:true,head_sampling_rate:1,persist:true,invocation_logs:true},traces:{enabled:false,persist:true,head_sampling_rate:1}},bindings:[{type:'d1',name:'DB',database_id:'b2d7d509-36a5-46d1-83c6-e4c31c803d60'}],annotations:{'workers/message':'Catalog with average market prices, category folders, developer lock'}};

const code = `async () => {
  const alphabet = ${JSON.stringify(ALPHABET)};
  const encoded = ${JSON.stringify(encoded)};
  const gzippedLength = ${gzipped.length};
  const gzipped = new Uint8Array(gzippedLength);
  let outPos = 0;
  for (let i = 0; i < encoded.length; i += 5) {
    let value = 0;
    for (let j = 0; j < 5; j++) value = value * 85 + alphabet.indexOf(encoded[i + j]);
    const bytes = [Math.floor(value / 16777216) % 256, Math.floor(value / 65536) % 256, Math.floor(value / 256) % 256, value % 256];
    for (const byte of bytes) if (outPos < gzippedLength) gzipped[outPos++] = byte;
  }
  const bundle = new Uint8Array(await new Response(new Blob([gzipped]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
  const manifestLength = new DataView(bundle.buffer, bundle.byteOffset, 4).getUint32(0, false);
  const entries = JSON.parse(new TextDecoder().decode(bundle.subarray(4, 4 + manifestLength)));
  let offset = 4 + manifestLength;
  const files = new Map();
  for (const entry of entries) { files.set(entry.path, bundle.subarray(offset, offset + entry.length)); offset += entry.length; }
  const text = p => new TextDecoder().decode(files.get(p));
  const dbId = 'b2d7d509-36a5-46d1-83c6-e4c31c803d60';

  // 1) Catalog import + developer role. Credential hashes untouched.
  const sqlText = text('__catalog.sql').split('\\n').filter(l => !l.trim().startsWith('--')).join('\\n');
  const statements = sqlText.split(/;\\s*\\n/).map(x => x.trim()).filter(Boolean);
  let dbStatements = 0;
  for (const statement of statements) {
    try {
      const r = await cloudflare.request({method:'POST', path:'/accounts/' + accountId + '/d1/database/' + dbId + '/query', body:{sql:statement}});
      if (r && r.success === false) throw new Error(JSON.stringify(r.errors || r).slice(0,300));
      dbStatements++;
    } catch (e) {
      if (/ALTER TABLE users ADD COLUMN is_developer/i.test(statement) && /duplicate column/i.test(String(e && e.message || e))) { dbStatements++; continue; }
      throw new Error('D1 statement failed: ' + statement.slice(0,80) + ' :: ' + String(e && e.message || e).slice(0,300));
    }
  }

  // 2) Worker API with embedded store/admin.
  const workerCode = text('__worker-template.js').replace('__STORE_HTML_JSON__', JSON.stringify(text('__store.html'))).replace('__ADMIN_HTML_JSON__', JSON.stringify(text('__admin.html')));
  const workerForm = new FormData();
  workerForm.append('metadata', new Blob([JSON.stringify(${JSON.stringify(workerMetadata)})], {type:'application/json'}));
  workerForm.append('worker.js', new Blob([workerCode], {type:'application/javascript+module'}), 'worker.js');
  const workerResponse = await cloudflare.request({method:'PUT', path:'/accounts/' + accountId + '/workers/scripts/a1-decoration-store', body:workerForm});

  // 3) Pages: upload changed HTML/favicon, reference existing product images by hash.
  const projectName = 'a1-decoration';
  const pagesManifest = ${JSON.stringify(manifest)};
  const tokenResponse = await cloudflare.request({method:'GET', path:'/accounts/' + accountId + '/pages/projects/' + projectName + '/upload-token'});
  const jwt = tokenResponse.result && tokenResponse.result.jwt;
  if (!jwt) throw new Error('Pages upload token was not returned');
  const b64 = bytes => { let bin=''; for (let i=0;i<bytes.length;i+=32768) bin += String.fromCharCode(...bytes.subarray(i,i+32768)); return btoa(bin); };
  const uploads = [
    {key:pagesManifest['/index.html'], value:b64(files.get('__store.html')), metadata:{contentType:'text/html; charset=utf-8'}, base64:true},
    {key:pagesManifest['/admin.html'], value:b64(files.get('__admin.html')), metadata:{contentType:'text/html; charset=utf-8'}, base64:true},
    {key:pagesManifest['/favicon.svg'], value:b64(files.get('__favicon.svg')), metadata:{contentType:'image/svg+xml'}, base64:true}
  ];
  const uploadResponse = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upload', {method:'POST', headers:{authorization:'Bearer ' + jwt, 'content-type':'application/json'}, body:JSON.stringify(uploads)});
  const uploadBody = await uploadResponse.json().catch(() => ({}));
  if (!uploadResponse.ok || uploadBody.success === false) throw new Error('Pages asset upload failed: ' + uploadResponse.status + ' ' + JSON.stringify(uploadBody.errors || uploadBody).slice(0,300));
  const hashes = Object.values(pagesManifest);
  for (let i = 0; i < hashes.length; i += 100) {
    const r = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upsert-hashes', {method:'POST', headers:{authorization:'Bearer ' + jwt, 'content-type':'application/json'}, body:JSON.stringify({hashes:hashes.slice(i,i+100)})});
    const b = await r.json().catch(() => ({}));
    if (!r.ok || b.success === false) throw new Error('Pages hash upsert failed: ' + r.status + ' ' + JSON.stringify(b.errors || b).slice(0,300));
  }
  const pagesForm = new FormData();
  pagesForm.append('manifest', JSON.stringify(pagesManifest));
  pagesForm.append('branch', 'main');
  const deploymentResponse = await cloudflare.request({method:'POST', path:'/accounts/' + accountId + '/pages/projects/' + projectName + '/deployments', body:pagesForm});
  const deployment = deploymentResponse.result || {};
  return {database_statements:dbStatements, worker_etag:(workerResponse.result||{}).etag, pages:{url:'https://a1-decoration-git.pages.dev/', admin_url:'https://a1-decoration-git.pages.dev/admin', deployment_id:deployment.id, deployment_url:deployment.url, environment:deployment.environment, asset_count:Object.keys(pagesManifest).length}};
}`;

const argLen = JSON.stringify({code}).length;
if (process.env.DRY_RUN === '1') { console.log(JSON.stringify({arguments_length:argLen, assets:Object.keys(manifest).length, products:productCount},null,2)); process.exit(0); }
if (argLen > 120000) throw new Error('Deployment argument too large: '+argLen);
const run = spawnSync('/opt/hatch/bin/cloudflare', ['execute','--arguments-json',JSON.stringify({code})], {encoding:'utf8', maxBuffer:20*1024*1024});
if (run.stdout) process.stdout.write(run.stdout);
if (run.stderr) process.stderr.write(run.stderr);
process.exit(run.status ?? 1);
