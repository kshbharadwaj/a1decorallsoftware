// Proxy /api/* to the A1 Decoration worker so aonegiftsanddecor.pages.dev/api/* returns JSON.
export async function onRequest(context) {
  const url = new URL(context.request.url);
  const target = 'https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev' + url.pathname + url.search;
  const init = { method: context.request.method, headers: context.request.headers, redirect: 'manual' };
  if (!['GET', 'HEAD'].includes(context.request.method)) init.body = context.request.body;
  return fetch(target, init);
}
