import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { spawnSync } from 'node:child_process';
import { blake3Hex } from './blake3.mjs';

const root = new URL('..', import.meta.url).pathname;
const pagesDir = root + 'pages/';
fs.mkdirSync(pagesDir, { recursive: true });
fs.copyFileSync(root + 'src/store.html', pagesDir + 'index.html');
fs.copyFileSync(root + 'src/admin.html', pagesDir + 'admin.html');
fs.writeFileSync(pagesDir + 'favicon.svg', `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" rx="22" fill="#4a1020"/><text x="50" y="65" text-anchor="middle" font-family="Georgia" font-size="42" font-weight="700" fill="#f3c969">A1</text></svg>`);

const catalogSql = fs.readFileSync(root + 'catalog-import.sql', 'utf8');
if (/password_hash|password_salt/i.test(catalogSql)) throw new Error('Catalog SQL must not touch credential hashes');

const contentTypes = {
  '.html': 'text/html; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.png': 'image/png',
  '.webp': 'image/webp'
};
function walk(dir) {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(full));
    else if (entry.isFile()) out.push(full);
  }
  return out;
}
const assetFiles = walk(pagesDir)
  .filter(file => contentTypes[path.extname(file).toLowerCase()])
  .sort();
const entries = [];
for (const file of assetFiles) {
  const relative = '/' + path.relative(pagesDir, file).split(path.sep).join('/');
  const bytes = fs.readFileSync(file);
  const base64 = bytes.toString('base64');
  const extension = path.extname(file).slice(1).toLowerCase();
  entries.push({
    path: relative,
    kind: 'asset',
    key: blake3Hex(base64 + extension).slice(0, 32),
    contentType: contentTypes[path.extname(file).toLowerCase()],
    bytes
  });
}
const productAssets = entries.filter(e => e.path.startsWith('/products/'));
if (productAssets.length !== 153) throw new Error(`Expected 153 catalog product images, found ${productAssets.length}`);

entries.push({ path: '__catalog.sql', kind: 'sql', bytes: Buffer.from(catalogSql, 'utf8') });
entries.push({ path: '__worker-template.js', kind: 'worker', bytes: fs.readFileSync(root + 'src/worker-template.js') });
entries.push({ path: '__store.html', kind: 'store', bytes: fs.readFileSync(root + 'src/store.html') });
entries.push({ path: '__admin.html', kind: 'admin', bytes: fs.readFileSync(root + 'src/admin.html') });

const manifest = entries.map(({ bytes, ...rest }) => ({ ...rest, length: bytes.length }));
const manifestBytes = Buffer.from(JSON.stringify(manifest), 'utf8');
const header = Buffer.alloc(4);
header.writeUInt32BE(manifestBytes.length, 0);
const bundle = Buffer.concat([header, manifestBytes, ...entries.map(e => e.bytes)]);
const gzipped = zlib.gzipSync(bundle, { level: 9 });

// Base85 with a quote/backslash-free alphabet keeps the single CLI argument
// below the operating-system argument limit.
const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!#$%()*+,-./:;<=>?@^_|~';
if (ALPHABET.length !== 85) throw new Error('Base85 alphabet length is wrong');
function base85Encode(buffer) {
  let out = '';
  for (let i = 0; i < buffer.length; i += 4) {
    const chunk = buffer.subarray(i, Math.min(i + 4, buffer.length));
    let value = 0;
    for (let j = 0; j < 4; j++) value = value * 256 + (chunk[j] || 0);
    const chars = new Array(5);
    for (let j = 4; j >= 0; j--) {
      chars[j] = ALPHABET[value % 85];
      value = Math.floor(value / 85);
    }
    out += chars.join('');
  }
  return out;
}
const encodedBundle = base85Encode(gzipped);

const workerMetadata = {
  main_module: 'worker.js',
  compatibility_date: '2025-09-01',
  compatibility_flags: [],
  usage_model: 'standard',
  logpush: false,
  tags: [],
  tail_consumers: [],
  observability: {
    enabled: true,
    head_sampling_rate: 1,
    redact_query_string: false,
    logs: { enabled: true, head_sampling_rate: 1, persist: true, invocation_logs: true },
    traces: { enabled: false, persist: true, head_sampling_rate: 1 }
  },
  bindings: [{ type: 'd1', name: 'DB', database_id: 'b2d7d509-36a5-46d1-83c6-e4c31c803d60' }],
  annotations: { 'workers/message': 'Catalog folders, compact English admin, developer lock and WhatsApp ordering' }
};

const code = `async () => {
  const alphabet = ${JSON.stringify(ALPHABET)};
  const encoded = ${JSON.stringify(encodedBundle)};
  const gzippedLength = ${gzipped.length};
  const gzipped = new Uint8Array(gzippedLength);
  let outPos = 0;
  for (let i = 0; i < encoded.length; i += 5) {
    let value = 0;
    for (let j = 0; j < 5; j++) value = value * 85 + alphabet.indexOf(encoded[i + j]);
    const bytes = [Math.floor(value / 16777216) % 256, Math.floor(value / 65536) % 256, Math.floor(value / 256) % 256, value % 256];
    for (const byte of bytes) if (outPos < gzippedLength) gzipped[outPos++] = byte;
  }
  const bundleStream = new Blob([gzipped]).stream().pipeThrough(new DecompressionStream('gzip'));
  const bundle = new Uint8Array(await new Response(bundleStream).arrayBuffer());
  const manifestLength = new DataView(bundle.buffer, bundle.byteOffset, 4).getUint32(0, false);
  const manifest = JSON.parse(new TextDecoder().decode(bundle.subarray(4, 4 + manifestLength)));
  let offset = 4 + manifestLength;
  const files = new Map();
  const assets = [];
  for (const entry of manifest) {
    const bytes = bundle.subarray(offset, offset + entry.length);
    offset += entry.length;
    files.set(entry.path, bytes);
    if (entry.kind === 'asset') {
      let binary = '';
      for (let i = 0; i < bytes.length; i += 32768) binary += String.fromCharCode(...bytes.subarray(i, i + 32768));
      assets.push({ path: entry.path, key: entry.key, value: btoa(binary), metadata: { contentType: entry.contentType }, base64: true });
    }
  }
  const text = path => new TextDecoder().decode(files.get(path));
  const dbId = 'b2d7d509-36a5-46d1-83c6-e4c31c803d60';

  // 1) Developer-role migration + catalog import. Credential hashes are untouched.
  // Execute statements sequentially in this same call; D1 multi-statement
  // handling is unreliable for a large import.
  const sqlText = text('__catalog.sql').split('\n').filter(line => !line.trim().startsWith('--')).join('\n');
  const statements = sqlText.split(/;\s*\n/).map(x => x.trim()).filter(Boolean);
  let dbStatements = 0;
  for (const statement of statements) {
    try {
      const r = await cloudflare.request({
        method: 'POST',
        path: '/accounts/' + accountId + '/d1/database/' + dbId + '/query',
        body: { sql: statement }
      });
      if (r && r.success === false) throw new Error(JSON.stringify(r.errors || r).slice(0, 300));
      dbStatements++;
    } catch (e) {
      if (/ALTER TABLE users ADD COLUMN is_developer/i.test(statement) && /duplicate column/i.test(String(e && e.message || e))) { dbStatements++; continue; }
      throw new Error('D1 statement failed: ' + statement.slice(0, 80) + ' :: ' + String(e && e.message || e).slice(0, 300));
    }
  }
  const dbResponse = { success: true, statements: dbStatements };

  // 2) Worker API deployment.
  const workerCode = text('__worker-template.js')
    .replace('__STORE_HTML_JSON__', JSON.stringify(text('__store.html')))
    .replace('__ADMIN_HTML_JSON__', JSON.stringify(text('__admin.html')));
  const workerForm = new FormData();
  workerForm.append('metadata', new Blob([JSON.stringify(${JSON.stringify(workerMetadata)})], { type: 'application/json' }));
  workerForm.append('worker.js', new Blob([workerCode], { type: 'application/javascript+module' }), 'worker.js');
  const workerResponse = await cloudflare.request({
    method: 'PUT',
    path: '/accounts/' + accountId + '/workers/scripts/a1-decoration-store',
    body: workerForm
  });

  // 3) Existing short Pages project: upload assets in chunks in this same call.
  const projectName = 'a1-decoration';
  const tokenResponse = await cloudflare.request({
    method: 'GET',
    path: '/accounts/' + accountId + '/pages/projects/' + projectName + '/upload-token'
  });
  const jwt = tokenResponse.result && tokenResponse.result.jwt;
  if (!jwt) throw new Error('Pages upload token was not returned');

  for (let i = 0; i < assets.length; i += 40) {
    const chunk = assets.slice(i, i + 40).map(({ path, ...asset }) => asset);
    const uploadResponse = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upload', {
      method: 'POST',
      headers: { authorization: 'Bearer ' + jwt, 'content-type': 'application/json' },
      body: JSON.stringify(chunk)
    });
    const uploadBody = await uploadResponse.json().catch(() => ({}));
    if (!uploadResponse.ok || uploadBody.success === false) {
      throw new Error('Pages asset upload failed at chunk ' + i + ': ' + uploadResponse.status + ' ' + JSON.stringify(uploadBody.errors || uploadBody).slice(0, 300));
    }
  }

  const hashes = assets.map(a => a.key);
  for (let i = 0; i < hashes.length; i += 100) {
    const upsertResponse = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upsert-hashes', {
      method: 'POST',
      headers: { authorization: 'Bearer ' + jwt, 'content-type': 'application/json' },
      body: JSON.stringify({ hashes: hashes.slice(i, i + 100) })
    });
    const upsertBody = await upsertResponse.json().catch(() => ({}));
    if (!upsertResponse.ok || upsertBody.success === false) {
      throw new Error('Pages hash upsert failed: ' + upsertResponse.status + ' ' + JSON.stringify(upsertBody.errors || upsertBody).slice(0, 300));
    }
  }

  const pagesManifest = Object.fromEntries(assets.map(a => [a.path, a.key]));
  const pagesForm = new FormData();
  pagesForm.append('manifest', JSON.stringify(pagesManifest));
  pagesForm.append('branch', 'main');
  const deploymentResponse = await cloudflare.request({
    method: 'POST',
    path: '/accounts/' + accountId + '/pages/projects/' + projectName + '/deployments',
    body: pagesForm
  });
  const deployment = deploymentResponse.result || {};
  const worker = workerResponse.result || {};
  return {
    database_import: dbResponse.success === true, database_statements: dbResponse.statements,
    worker: { id: worker.id, etag: worker.etag, modified_on: worker.modified_on },
    pages: {
      project: projectName,
      url: 'https://' + projectName + '.pages.dev/',
      admin_url: 'https://' + projectName + '.pages.dev/admin',
      deployment_id: deployment.id,
      deployment_url: deployment.url,
      environment: deployment.environment,
      latest_stage: deployment.latest_stage,
      asset_count: assets.length,
      product_image_count: assets.filter(a => a.path.startsWith('/products/')).length
    }
  };
}`;

if (process.env.DRY_RUN === '1') {
  console.log(JSON.stringify({
    bundle_bytes: bundle.length,
    gzipped_bytes: gzipped.length,
    encoded_chars: encodedBundle.length,
    code_length: code.length,
    arguments_length: JSON.stringify({ code }).length,
    asset_count: entries.filter(e => e.kind === 'asset').length,
    product_image_count: productAssets.length
  }, null, 2));
  process.exit(0);
}
if (JSON.stringify({ code }).length > 2000000) {
  throw new Error('Deployment argument is too large for one CLI call');
}

// Exactly one approval-triggering Cloudflare CLI execute call.
const run = spawnSync('/opt/hatch/bin/cloudflare', [
  'execute', '--arguments-json', JSON.stringify({ code })
], { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 });
if (run.error) console.error(run.error); if (run.stdout) process.stdout.write(run.stdout);
if (run.stderr) process.stderr.write(run.stderr);
process.exit(run.status ?? 1);
