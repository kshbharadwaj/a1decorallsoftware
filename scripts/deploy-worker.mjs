import fs from 'node:fs';
import { spawnSync } from 'node:child_process';

const root = new URL('..', import.meta.url).pathname;
const workerCode = fs.readFileSync(root + 'dist/worker.js', 'utf8');
const encoded = Buffer.from(workerCode, 'utf8').toString('base64');
const metadata = {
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
  bindings: [
    { type: 'd1', name: 'DB', database_id: 'b2d7d509-36a5-46d1-83c6-e4c31c803d60' }
  ],
  annotations: { 'workers/message': 'Update A1 store UI, auth/cart flow and short-domain API support' }
};
const code = `async () => {
  const binary = atob(${JSON.stringify(encoded)});
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  const workerCode = new TextDecoder().decode(bytes);
  const form = new FormData();
  form.append('metadata', new Blob([JSON.stringify(${JSON.stringify(metadata)})], { type: 'application/json' }));
  form.append('worker.js', new Blob([workerCode], { type: 'application/javascript+module' }), 'worker.js');
  const response = await cloudflare.request({
    method: 'PUT',
    path: '/accounts/' + accountId + '/workers/scripts/a1-decoration-store',
    body: form
  });
  const result = response.result || {};
  return {
    success: response.success,
    id: result.id,
    etag: result.etag,
    modified_on: result.modified_on,
    has_assets: result.has_assets,
    has_modules: result.has_modules
  };
}`;
const run = spawnSync('/opt/hatch/bin/cloudflare', [
  'execute',
  '--arguments-json',
  JSON.stringify({ code })
], { encoding: 'utf8', maxBuffer: 10 * 1024 * 1024 });
if (run.stdout) process.stdout.write(run.stdout);
if (run.stderr) process.stderr.write(run.stderr);
process.exit(run.status ?? 1);
