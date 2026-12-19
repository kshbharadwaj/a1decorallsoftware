import fs from 'node:fs';
import { spawnSync } from 'node:child_process';

const root = new URL('..', import.meta.url).pathname;
const pagesDir = root + 'pages/';
fs.mkdirSync(pagesDir, { recursive: true });
fs.copyFileSync(root + 'src/store.html', pagesDir + 'index.html');
fs.copyFileSync(root + 'src/admin.html', pagesDir + 'admin.html');
fs.writeFileSync(pagesDir + 'favicon.svg', `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" rx="22" fill="#4a1020"/><text x="50" y="65" text-anchor="middle" font-family="Georgia" font-size="42" font-weight="700" fill="#f3c969">A1</text></svg>`);

import { blake3Hex } from './blake3.mjs';

const files = [
  { path:'/index.html', local:pagesDir+'index.html', contentType:'text/html; charset=utf-8' },
  { path:'/admin.html', local:pagesDir+'admin.html', contentType:'text/html; charset=utf-8' },
  { path:'/favicon.svg', local:pagesDir+'favicon.svg', contentType:'image/svg+xml' }
];
const assets = files.map(file => {
  const content = fs.readFileSync(file.local);
  const value = content.toString('base64');
  const extension = file.path.split('.').pop();
  const key = blake3Hex(value + extension).slice(0,32);
  return { path:file.path, key, value, metadata:{ contentType:file.contentType }, base64:true };
});
const manifest = Object.fromEntries(assets.map(a => [a.path, a.key]));
const uploadAssets = assets.map(({path, ...rest}) => rest);

const code = `async () => {
  if (typeof fetch !== 'function') throw new Error('fetch is not available in Cloudflare execute environment');
  const candidates = ['a1-decoration', 'a1decor', 'a1-decoration-store'];
  let projectName = null;
  const createErrors = [];
  for (const name of candidates) {
    try {
      await cloudflare.request({
        method: 'POST',
        path: '/accounts/' + accountId + '/pages/projects',
        body: { name, production_branch: 'main' }
      });
      projectName = name;
      break;
    } catch (error) {
      const message = String(error && error.message || error);
      createErrors.push({ name, message: message.slice(0, 240) });
      if (!/already|exists|taken|duplicate|name/i.test(message)) throw error;
    }
  }
  if (!projectName) throw new Error('No candidate Pages project name was available: ' + JSON.stringify(createErrors));

  const tokenResponse = await cloudflare.request({
    method: 'GET',
    path: '/accounts/' + accountId + '/pages/projects/' + projectName + '/upload-token'
  });
  const jwt = tokenResponse.result && tokenResponse.result.jwt;
  if (!jwt) throw new Error('Pages upload token was not returned');

  const uploadResponse = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upload', {
    method: 'POST',
    headers: { authorization: 'Bearer ' + jwt, 'content-type': 'application/json' },
    body: JSON.stringify(${JSON.stringify(uploadAssets)})
  });
  const uploadBody = await uploadResponse.json().catch(() => ({}));
  if (!uploadResponse.ok || uploadBody.success === false) {
    throw new Error('Pages asset upload failed: ' + uploadResponse.status + ' ' + JSON.stringify(uploadBody.errors || uploadBody).slice(0, 300));
  }

  const hashes = ${JSON.stringify(assets.map(a => a.key))};
  const upsertResponse = await fetch('https://api.cloudflare.com/client/v4/pages/assets/upsert-hashes', {
    method: 'POST',
    headers: { authorization: 'Bearer ' + jwt, 'content-type': 'application/json' },
    body: JSON.stringify({ hashes })
  });
  const upsertBody = await upsertResponse.json().catch(() => ({}));
  if (!upsertResponse.ok || upsertBody.success === false) {
    throw new Error('Pages hash upsert failed: ' + upsertResponse.status + ' ' + JSON.stringify(upsertBody.errors || upsertBody).slice(0, 300));
  }

  const form = new FormData();
  form.append('manifest', JSON.stringify(${JSON.stringify(manifest)}));
  form.append('branch', 'main');
  const deploymentResponse = await cloudflare.request({
    method: 'POST',
    path: '/accounts/' + accountId + '/pages/projects/' + projectName + '/deployments',
    body: form
  });
  const deployment = deploymentResponse.result || {};
  return {
    project: projectName,
    url: 'https://' + projectName + '.pages.dev/',
    admin_url: 'https://' + projectName + '.pages.dev/admin',
    deployment_id: deployment.id,
    deployment_url: deployment.url,
    environment: deployment.environment,
    latest_stage: deployment.latest_stage,
    create_errors: createErrors
  };
}`;

const run = spawnSync('/opt/hatch/bin/cloudflare', [
  'execute', '--arguments-json', JSON.stringify({ code })
], { encoding:'utf8', maxBuffer:10 * 1024 * 1024 });
if(run.stdout) process.stdout.write(run.stdout);
if(run.stderr) process.stderr.write(run.stderr);
process.exit(run.status ?? 1);
