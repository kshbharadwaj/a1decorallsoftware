const STORE_HTML = __STORE_HTML_JSON__;
const ADMIN_HTML = __ADMIN_HTML_JSON__;
const INSTAGRAM_URL = "https://www.instagram.com/a_one_decoration_khatima?evlk=MWF4NzVyZXE2dWo5dQ==";
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

function json(data, status = 200, cacheSeconds = 0) {
  const headers = { ...JSON_HEADERS, "access-control-allow-origin": "*", "access-control-allow-headers": "content-type, authorization", "access-control-allow-methods": "GET,POST,PUT,DELETE,OPTIONS" };
  if (cacheSeconds > 0) headers["cache-control"] = `public, max-age=${cacheSeconds}, s-maxage=${cacheSeconds * 5}, stale-while-revalidate=600`;
  return new Response(JSON.stringify(data), { status, headers });
}
function html(body, extraHeaders = {}) {
  return new Response(body, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-cache", "x-content-type-options": "nosniff", "referrer-policy": "strict-origin-when-cross-origin", ...extraHeaders } });
}
function secureJson(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: { ...JSON_HEADERS, "x-content-type-options": "nosniff", "referrer-policy": "no-referrer" } });
}
function cleanText(v, max) { return String(v ?? "").trim().replace(/\s+/g, " ").slice(0, max); }
function normalizeMobile(v) {
  let d = String(v ?? "").replace(/\D/g, "");
  if (d.length === 12 && d.startsWith("91")) d = d.slice(2);
  if (d.length === 11 && d.startsWith("0")) d = d.slice(1);
  return d;
}
function validMobile(d) { return /^[6-9]\d{9}$/.test(d); }
function b64(bytes) { let s = ""; for (const b of bytes) s += String.fromCharCode(b); return btoa(s); }
function unb64(s) { const bin = atob(s); const out = new Uint8Array(bin.length); for (let i=0;i<bin.length;i++) out[i]=bin.charCodeAt(i); return out; }
async function hashPassword(password, saltB64) {
  const salt = saltB64 ? unb64(saltB64) : crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations: 100000 }, key, 256);
  return { hash: b64(new Uint8Array(bits)), salt: b64(salt) };
}
function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let x = 0; for (let i=0;i<a.length;i++) x |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return x === 0;
}
async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2,"0")).join("");
}
function randomToken() {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return b64(bytes).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
}
const SESSION_DAYS = { customer: 365, admin: 180 };
async function createSession(env, userId, days = SESSION_DAYS.customer) {
  const token = randomToken();
  const tokenHash = await sha256Hex(token);
  const expires = Math.floor(Date.now()/1000) + days*86400;
  await env.DB.prepare("INSERT INTO sessions(token_hash,user_id,expires_at) VALUES(?,?,?)").bind(tokenHash,userId,expires).run();
  return token;
}
async function currentUser(request, env) {
  const auth = request.headers.get("authorization") || "";
  if (!auth.startsWith("Bearer ")) return null;
  const tokenHash = await sha256Hex(auth.slice(7).trim());
  const row = await env.DB.prepare(`SELECT u.id,u.name,u.username,u.mobile,u.role,COALESCE(u.is_developer,0) AS is_developer,u.created_at,s.expires_at
    FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=?`).bind(tokenHash).first();
  if (!row || row.expires_at < Math.floor(Date.now()/1000)) return null;
  // Sliding renewal: an active sign-in never expires under the user.
  // When less than half the lifetime remains, extend it back to full.
  const days = row.role === "admin" ? SESSION_DAYS.admin : SESSION_DAYS.customer;
  const nowSec = Math.floor(Date.now()/1000);
  if (row.expires_at - nowSec < days * 43200) {
    const extended = nowSec + days * 86400;
    try {
      await env.DB.prepare("UPDATE sessions SET expires_at=? WHERE token_hash=?")
        .bind(extended, tokenHash).run();
      row.expires_at = extended;
    } catch (_) { /* renewal is best-effort, session still valid */ }
  }
  return row;
}
async function requireAdmin(request, env) {
  const user = await currentUser(request, env);
  return user && user.role === "admin" ? user : null;
}
async function readJson(request) {
  try { return await request.json(); } catch { return null; }
}
function publicUser(u) { const isDeveloper = Number(u.is_developer || 0) === 1; return { id:u.id, name:u.name, username:u.username, mobile:u.mobile, role:u.role, is_developer:isDeveloper, account_type:isDeveloper ? "Developer" : (u.role === "admin" ? "Shop Admin" : "Customer"), created_at:u.created_at }; }
let mediaSchemaReady = null;
async function ensureMediaSchema(env) {
  if (!mediaSchemaReady) mediaSchemaReady = (async () => {
    try { await env.DB.prepare("ALTER TABLE products ADD COLUMN media_json TEXT NOT NULL DEFAULT '[]'").run(); } catch (e) { /* already exists */ }
  })();
  return mediaSchemaReady;
}
function parseMedia(r) {
  let media = [];
  try { const v = JSON.parse(r.media_json || "[]"); if (Array.isArray(v)) media = v.filter(m => m && m.src && (m.type === "image" || m.type === "video")); } catch (e) {}
  if (!media.length && r.image_data) media = [{ type:"image", src:r.image_data }];
  return media;
}
function productListRow(r) {
  // Light list row: never ship media_json / big base64 for every card.
  const skuMatch = String(r.description || "").match(/Order ID:\s*([^.\n]+)/i);
  let image = r.image_data || "";
  if (image.length > 900000) image = "";
  return { id:r.id, sku: skuMatch ? skuMatch[1].trim() : "", name:r.name, category:r.category,
    section:(r.section === "decoration" ? "decoration" : "product"), price:r.price, mrp:r.mrp,
    stock:r.stock, status:r.status, description:r.description, image_data:image,
    media: image ? [{type:"image",src:image}] : [],
    media_count: Number(r.media_count || (image ? 1 : 0)), has_video: !!r.has_video,
    is_sample: !!r.is_sample, created_at:r.created_at, updated_at:r.updated_at };
}
function mediaVersion(src) {
  // Cheap deterministic token from length + sampled chars, so a changed
  // photo/video gets a new URL and the old one can be cached forever.
  const str = String(src || "");
  let h = 2166136261 >>> 0;
  const sample = str.length + ":" + str.slice(0, 256) + str.slice(Math.max(0, (str.length >> 1) - 128), (str.length >> 1) + 128) + str.slice(-256);
  for (let i = 0; i < sample.length; i++) { h ^= sample.charCodeAt(i); h = Math.imul(h, 16777619) >>> 0; }
  return h.toString(36) + str.length.toString(36);
}
function mediaStreamUrl(productId, index, src) {
  return "/api/products/" + productId + "/media/" + index + "?v=" + mediaVersion(src);
}
function productRow(r, admin=false, full=false) {
  const skuMatch = String(r.description || "").match(/Order ID:\s*([^.\n]+)/i);
  const allMedia = parseMedia(r);
  const firstImageIndex = allMedia.findIndex(m => m.type === "image");
  const firstImage = firstImageIndex >= 0 ? allMedia[firstImageIndex].src : (r.image_data || "");
  // Admin/editor still receives the stored data URLs (it edits them).
  // Public detail must NOT inline multi-MB base64 videos/photos in JSON:
  // that blocked the product page for minutes on slow networks. Public
  // media points at the streaming endpoint (Range + long cache) instead;
  // the URL is still directly playable/displayable by older storefronts.
  // List responses stay light as before.
  const media = admin ? allMedia
    : full ? allMedia.map((m, i) => ({ type:m.type, src: m.src.startsWith("data:") ? mediaStreamUrl(r.id, i, m.src) : m.src }))
    : allMedia.map(m => m.type === "video" ? { type:"video", src:"" } : m);
  const publicImage = (!admin && full && firstImage.startsWith("data:") && firstImageIndex >= 0)
    ? mediaStreamUrl(r.id, firstImageIndex, firstImage) : firstImage;
  const p = { id:r.id, sku: skuMatch ? skuMatch[1].trim() : "", name:r.name, category:r.category, section:(r.section === "decoration" ? "decoration" : "product"), price:r.price, mrp:r.mrp, stock:r.stock, status:r.status, description:r.description, image_data: admin ? firstImage : publicImage, media, media_count:allMedia.length, has_video:allMedia.some(m=>m.type==="video"), is_sample:!!r.is_sample, created_at:r.created_at, updated_at:r.updated_at };
  if (!admin && !full && p.image_data && p.image_data.length > 900000) p.image_data = "";
  return p;
}
// --- Binary media streaming -------------------------------------------------
// Media is stored as base64 data URLs in D1. Serving it as binary with
// HTTP Range lets the browser start playing after the first chunk and
// seek without downloading the whole file (fast-start), instead of
// waiting for a multi-MB JSON payload to arrive and parse.
function parseDataUrl(src) {
  const m = String(src || "").match(/^data:([^;,]+)?(;base64)?,([\s\S]*)$/);
  if (!m) return null;
  return { mime: (m[1] || "application/octet-stream").toLowerCase(), base64: !!m[2], data: m[3] || "" };
}
function base64ByteLength(b64) {
  const len = b64.length;
  if (!len) return 0;
  const pad = b64.endsWith("==") ? 2 : (b64.endsWith("=") ? 1 : 0);
  return Math.floor(len / 4) * 3 - pad;
}
function decodeBase64Range(b64, start, end) {
  // Decode only the base64 groups covering [start,end] (4 chars = 3 bytes),
  // so a small range request never materialises the whole video.
  const charStart = Math.floor(start / 3) * 4;
  const charEnd = Math.min(b64.length, Math.ceil((end + 1) / 3) * 4);
  const bytes = unb64(b64.slice(charStart, charEnd));
  const offset = start - (charStart / 4) * 3;
  return bytes.subarray(offset, offset + (end - start + 1));
}
async function serveProductMedia(request, env, url, productId, index) {
  await ensureMediaSchema(env);
  // Fetch only the requested item via json_extract, not the whole
  // media_json blob; image_data is the legacy single-photo fallback.
  const row = await env.DB.prepare(`SELECT updated_at,
      COALESCE(json_array_length(CASE WHEN json_valid(media_json) THEN media_json ELSE '[]' END),0) AS media_len,
      json_extract(CASE WHEN json_valid(media_json) THEN media_json ELSE '[]' END, '$[' || ? || '].type') AS m_type,
      json_extract(CASE WHEN json_valid(media_json) THEN media_json ELSE '[]' END, '$[' || ? || '].src') AS m_src,
      CASE WHEN COALESCE(json_array_length(CASE WHEN json_valid(media_json) THEN media_json ELSE '[]' END),0)=0
           THEN COALESCE(image_data,'') ELSE '' END AS fallback_image
    FROM products WHERE id=? AND status='active'`).bind(index, index, productId).first();
  if (!row) return json({ok:false,error:"Product not found"},404);
  let type = row.m_type, src = row.m_src;
  if ((!src || (type !== "image" && type !== "video")) && index === 0 && row.fallback_image) {
    type = "image"; src = row.fallback_image;
  }
  if (!src || (type !== "image" && type !== "video")) return json({ok:false,error:"Media not found"},404);
  // External / static-file media: let the origin serve (and range) it.
  if (/^https:\/\//i.test(src)) return new Response(null, { status:302, headers:{ location:src, "cache-control":"public, max-age=3600" } });
  if (src.startsWith("/")) return new Response(null, { status:302, headers:{ location:"https://aonegiftsanddecor.pages.dev" + src, "cache-control":"public, max-age=3600" } });
  const parsed = parseDataUrl(src);
  if (!parsed || !parsed.base64) return json({ok:false,error:"Media not found"},404);
  const mime = parsed.mime === "image/jpg" ? "image/jpeg" : parsed.mime;
  const total = base64ByteLength(parsed.data);
  if (!total) return json({ok:false,error:"Media not found"},404);
  const versioned = url.searchParams.has("v");
  const etag = '"' + mediaVersion(src) + '"';
  const ext = ({ "video/mp4":"mp4", "video/webm":"webm", "video/quicktime":"mov",
    "image/jpeg":"jpg", "image/png":"png", "image/webp":"webp", "image/svg+xml":"svg" })[mime] || "bin";
  const headers = {
    "content-type": mime,
    "accept-ranges": "bytes",
    "etag": etag,
    // Versioned URLs change whenever the media changes, so cache hard;
    // unversioned requests get a short cache instead.
    "cache-control": versioned ? "public, max-age=31536000, immutable" : "public, max-age=3600, stale-while-revalidate=86400",
    "content-disposition": 'inline; filename="product-' + productId + "-" + index + "." + ext + '"',
    "x-content-type-options": "nosniff",
    "access-control-allow-origin": "*",
    "access-control-expose-headers": "content-range, accept-ranges, content-length, etag"
  };
  const ifNoneMatch = request.headers.get("if-none-match") || "";
  if (ifNoneMatch === etag || ifNoneMatch === "W/" + etag) {
    return new Response(null, { status:304, headers });
  }
  let start = 0, end = total - 1, partial = false;
  const range = request.headers.get("range") || "";
  const rangeMatch = range.match(/^bytes=(\d*)-(\d*)$/);
  if (rangeMatch && (rangeMatch[1] !== "" || rangeMatch[2] !== "")) {
    if (rangeMatch[1] === "") {
      const suffix = Number(rangeMatch[2]);
      if (!suffix) return new Response(null, { status:416, headers:{ ...headers, "content-range":"bytes */" + total } });
      start = Math.max(0, total - suffix);
    } else {
      start = Number(rangeMatch[1]);
      end = rangeMatch[2] === "" ? total - 1 : Math.min(Number(rangeMatch[2]), total - 1);
    }
    if (start > end || start >= total) {
      return new Response(null, { status:416, headers:{ ...headers, "content-range":"bytes */" + total } });
    }
    partial = !(start === 0 && end === total - 1);
  }
  headers["content-length"] = String(end - start + 1);
  if (partial) headers["content-range"] = "bytes " + start + "-" + end + "/" + total;
  if (request.method === "HEAD") return new Response(null, { status: partial ? 206 : 200, headers });
  let body;
  try { body = decodeBase64Range(parsed.data, start, end); }
  catch (e) { return json({ok:false,error:"Media is damaged"},500); }
  return new Response(body, { status: partial ? 206 : 200, headers });
}
async function checkLoginRate(env, key) {
  const now = Math.floor(Date.now()/1000);
  const row = await env.DB.prepare("SELECT count,window_started FROM login_attempts WHERE attempt_key=?").bind(key).first();
  if (!row || now - row.window_started > 900) {
    await env.DB.prepare("INSERT INTO login_attempts(attempt_key,count,window_started) VALUES(?,1,?) ON CONFLICT(attempt_key) DO UPDATE SET count=1,window_started=excluded.window_started").bind(key,now).run();
    return true;
  }
  if (row.count >= 12) return false;
  await env.DB.prepare("UPDATE login_attempts SET count=count+1 WHERE attempt_key=?").bind(key).run();
  return true;
}
async function clearLoginRate(env, key) { await env.DB.prepare("DELETE FROM login_attempts WHERE attempt_key=?").bind(key).run(); }
let loginSchemaReady = null;
async function ensureLoginSchema(env) {
  if (!loginSchemaReady) {
    loginSchemaReady = (async () => {
      await env.DB.prepare(`CREATE TABLE IF NOT EXISTS login_events (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        user_id INTEGER,
        username TEXT NOT NULL DEFAULT '',
        account_type TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_login_events_created ON login_events(created_at)").run();
    })();
  }
  return loginSchemaReady;
}
async function recordAdminLogin(env, user) {
  // Admin-panel sign-ins (Owner + Developer) are still recorded in
  // login_events for audit, but Monthly Logins now shows WEBSITE
  // CUSTOMER sign-ins (customer_login_events below), not admins.
  // Never let recording break a login.
  try {
    await ensureLoginSchema(env);
    const type = Number(user.is_developer || 0) === 1 ? "Developer" : "Owner";
    await env.DB.prepare("INSERT INTO login_events(user_id,username,account_type) VALUES(?,?,?)")
      .bind(user.id, user.username || "", type).run();
  } catch (e) { console.error("login event", e); }
}
let customerLoginSchemaReady = null;
async function ensureCustomerLoginSchema(env) {
  // Idempotent migration: CREATE TABLE/INDEX IF NOT EXISTS only.
  // Existing tables and data (including admin login_events) are untouched.
  if (!customerLoginSchemaReady) {
    customerLoginSchemaReady = (async () => {
      await env.DB.prepare(`CREATE TABLE IF NOT EXISTS customer_login_events (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        user_id INTEGER,
        customer_name TEXT NOT NULL DEFAULT '',
        mobile_last4 TEXT NOT NULL DEFAULT '',
        event_type TEXT NOT NULL DEFAULT 'login' CHECK (event_type IN ('login','register')),
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_customer_login_events_created ON customer_login_events(created_at)").run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_customer_login_events_user ON customer_login_events(user_id)").run();
    })();
  }
  return customerLoginSchemaReady;
}
async function recordCustomerLogin(env, user, eventType) {
  // Monthly Logins = website customer sign-ins + new registrations.
  // Only a name snapshot and the last 4 mobile digits are stored.
  // Never let recording break a login or registration.
  try {
    if (!user || user.role !== "customer") return;
    await ensureCustomerLoginSchema(env);
    const mobile = normalizeMobile(user.mobile);
    await env.DB.prepare("INSERT INTO customer_login_events(user_id,customer_name,mobile_last4,event_type) VALUES(?,?,?,?)")
      .bind(user.id, cleanText(user.name, 80), mobile.slice(-4), eventType === "register" ? "register" : "login").run();
  } catch (e) { console.error("customer login event", e); }
}
let folderSchemaReady = null;
async function ensureFolderSchema(env) {
  if (!folderSchemaReady) {
    folderSchemaReady = (async () => {
      try { await env.DB.prepare("ALTER TABLE categories ADD COLUMN section TEXT NOT NULL DEFAULT 'product'").run(); } catch (e) { /* already exists */ }
      // Seed a folder row for every category already used by products.
      await env.DB.prepare(`INSERT OR IGNORE INTO categories(name,sort_order,section)
        SELECT category,99,COALESCE(section,'product') FROM products GROUP BY category`).run();
      // A folder used only by decoration items belongs to Decoration.
      await env.DB.prepare(`UPDATE categories SET section='decoration' WHERE name IN
        (SELECT category FROM products WHERE COALESCE(section,'product')='decoration')
        AND name NOT IN (SELECT category FROM products WHERE COALESCE(section,'product')='product')`).run();
    })();
  }
  return folderSchemaReady;
}
async function folderList(env) {
  await ensureFolderSchema(env);
  const { results } = await env.DB.prepare(`SELECT c.id,c.name,COALESCE(c.section,'product') AS section,c.sort_order,
    COUNT(p.id) AS total_count,
    SUM(CASE WHEN p.status='active' THEN 1 ELSE 0 END) AS product_count,
    (SELECT CASE WHEN length(p2.image_data)>900000 THEN '' ELSE p2.image_data END FROM products p2 WHERE p2.category=c.name AND p2.status='active'
      AND p2.image_data IS NOT NULL AND p2.image_data<>'' ORDER BY p2.id LIMIT 1) AS image_data
    FROM categories c LEFT JOIN products p ON p.category=c.name
    GROUP BY c.id ORDER BY COALESCE(c.section,'product'),c.sort_order,c.name`).all();
  return results.map(r => ({ ...r, total_count: r.total_count || 0, product_count: r.product_count || 0 }));
}

let ordersSchemaReady = null;
async function ensureOrdersSchema(env) {
  if (!ordersSchemaReady) {
    ordersSchemaReady = (async () => {
      await env.DB.prepare(`CREATE TABLE IF NOT EXISTS orders (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        code TEXT NOT NULL UNIQUE,
        user_id INTEGER,
        customer_name TEXT NOT NULL DEFAULT '',
        customer_mobile TEXT NOT NULL DEFAULT '',
        items_json TEXT NOT NULL DEFAULT '[]',
        total INTEGER NOT NULL DEFAULT 0,
        status TEXT NOT NULL DEFAULT 'pending',
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_orders_created ON orders(created_at)").run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_orders_user ON orders(user_id)").run();
    })();
  }
  return ordersSchemaReady;
}
function newOrderCode() {
  const alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  let s = "";
  for (const b of bytes) s += alphabet[b % alphabet.length];
  return "A1-" + s.slice(0, 6) + "-" + s.slice(6);
}
function orderSnapshotItem(p, qty) {
  const skuMatch = String(p.description || "").match(/Order ID:\s*([^.\n]+)/i);
  let image = String(p.image_data || "");
  if (image.startsWith("data:") && image.length > 300000) image = "";
  return { id:p.id, name:p.name, sku: skuMatch ? skuMatch[1].trim() : ("A1-" + p.id),
    category:p.category, section:(p.section === "decoration" ? "decoration" : "product"),
    price:Number(p.price || 0), qty, image_data:image };
}
function publicOrder(row) {
  let items = [];
  try { items = JSON.parse(row.items_json || "[]"); } catch (e) { items = []; }
  return { code:row.code, customer_name:row.customer_name, customer_mobile:row.customer_mobile,
    items, total:Number(row.total || 0), status:row.status, created_at:row.created_at };
}

async function handleApi(request, env, url) {
  const path = url.pathname;
  if (request.method === "OPTIONS") return json({ ok:true });
  if (path === "/api/health" && request.method === "GET") {
    const row = await env.DB.prepare("SELECT COUNT(*) AS products FROM products WHERE status='active'").first();
    return json({ ok:true, service:"A1 Gifts & Decor Store API", active_products: row?.products ?? 0, instagram: INSTAGRAM_URL });
  }
  if (path === "/api/categories" && request.method === "GET") {
    const sectionParam = cleanText(url.searchParams.get("section") || "", 20).toLowerCase();
    const section = sectionParam === "decoration" ? "decoration" : (sectionParam === "product" ? "product" : "");
    const all = await folderList(env);
    // Storefront (section given): only folders of that section that have
    // live products. Admin (no section): every folder, even empty ones.
    const results = section ? all.filter(c => c.section === section && c.product_count > 0) : all;
    return json({ ok:true, section: section || "all", categories: results }, 200, 60);
  }
  const mediaMatch = path.match(/^\/api\/products\/(\d+)\/media\/(\d+)$/);
  if (mediaMatch && (request.method === "GET" || request.method === "HEAD")) {
    return serveProductMedia(request, env, url, Number(mediaMatch[1]), Number(mediaMatch[2]));
  }
  const publicProductMatch = path.match(/^\/api\/products\/(\d+)$/);
  if (publicProductMatch && request.method === "GET") {
    await ensureMediaSchema(env);
    const row = await env.DB.prepare("SELECT * FROM products WHERE id=? AND status='active'").bind(Number(publicProductMatch[1])).first();
    if (!row) return json({ok:false,error:"Product not found"},404);
    return json({ok:true,product:productRow(row,false,true)},200,30);
  }
  if (path === "/api/products" && request.method === "GET") {
    await ensureMediaSchema(env);
    const q = cleanText(url.searchParams.get("search") || "", 80);
    const category = cleanText(url.searchParams.get("category") || "", 60);
    const sectionParam = cleanText(url.searchParams.get("section") || "", 20).toLowerCase();
    const section = sectionParam === "decoration" ? "decoration" : (sectionParam === "product" ? "product" : "");
    let sql = `SELECT id,name,category,section,price,mrp,stock,status,description,
      CASE WHEN length(image_data)>900000 THEN '' ELSE image_data END AS image_data,
      COALESCE(json_array_length(CASE WHEN json_valid(media_json) THEN media_json ELSE '[]' END),0) AS media_count,
      CASE WHEN instr(COALESCE(media_json,''),'"video"')>0 THEN 1 ELSE 0 END AS has_video,
      is_sample,created_at,updated_at
      FROM products WHERE status='active'`;
    const binds = [];
    if (section) { sql += " AND COALESCE(section,'product')=?"; binds.push(section); }
    if (category && category !== "All") { sql += " AND category=?"; binds.push(category); }
    if (q) { sql += " AND (name LIKE ? OR category LIKE ? OR description LIKE ?)"; const like = `%${q}%`; binds.push(like,like,like); }
    sql += " ORDER BY category ASC, name ASC LIMIT 500";
    const { results } = await env.DB.prepare(sql).bind(...binds).all();
    return json({ ok:true, products: results.map(r => productListRow(r)) }, 200, 60);
  }
  if (path === "/api/auth/mobile-check" && request.method === "POST") {
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const mobile = normalizeMobile(body.mobile);
    if (!validMobile(mobile)) return json({ok:false,error:"Enter a valid 10-digit mobile number"},400);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const rateKey = await sha256Hex("mobile-check:" + ip + ":" + mobile);
    if (!(await checkLoginRate(env, rateKey))) return json({ok:false,error:"Too many attempts. Try again after 15 minutes."},429);
    const existing = await env.DB.prepare("SELECT id FROM users WHERE mobile=? AND role='customer'").bind(mobile).first();
    return json({ ok:true, exists: !!existing });
  }
  if (path === "/api/auth/signup" && request.method === "POST") {
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const name = cleanText(body.name, 80);
    const mobile = normalizeMobile(body.mobile);
    const password = String(body.password ?? "");
    if (name.length < 2) return json({ok:false,error:"Please enter your name"},400);
    if (!validMobile(mobile)) return json({ok:false,error:"Enter a valid 10-digit mobile number"},400);
    if (password.length < 6 || password.length > 128) return json({ok:false,error:"Password must be at least 6 characters"},400);
    const existing = await env.DB.prepare("SELECT id FROM users WHERE mobile=?").bind(mobile).first();
    if (existing) return json({ok:false,code:"ACCOUNT_EXISTS",error:"This mobile number is already registered. Please login."},409);
    const { hash, salt } = await hashPassword(password);
    const inserted = await env.DB.prepare("INSERT INTO users(name,mobile,password_hash,password_salt,role) VALUES(?,?,?,?,'customer') RETURNING id,name,username,mobile,role,created_at")
      .bind(name,mobile,hash,salt).first();
    await recordCustomerLogin(env, inserted, "register");
    const token = await createSession(env, inserted.id, SESSION_DAYS.customer);
    return json({ ok:true, token, user: publicUser(inserted) }, 201);
  }
  if (path === "/api/auth/login" && request.method === "POST") {
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const identifierRaw = cleanText(body.identifier || body.mobile || body.username, 80);
    const password = String(body.password ?? "");
    if (!identifierRaw || !password) return json({ok:false,error:"Enter mobile/username and password"},400);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const rateKey = await sha256Hex(ip + ":" + identifierRaw.toLowerCase());
    if (!(await checkLoginRate(env, rateKey))) return json({ok:false,error:"Too many login attempts. Try again after 15 minutes."},429);
    const mobile = normalizeMobile(identifierRaw);
    let user = null;
    if (validMobile(mobile)) user = await env.DB.prepare("SELECT * FROM users WHERE mobile=?").bind(mobile).first();
    if (!user) user = await env.DB.prepare("SELECT * FROM users WHERE lower(username)=lower(?)").bind(identifierRaw).first();
    if (!user) {
      if (validMobile(mobile)) return json({ok:false,code:"ACCOUNT_NOT_FOUND",error:"No account exists for this mobile number yet. Please create an account first."},404);
      return json({ok:false,error:"Invalid mobile/username or password"},401);
    }
    const { hash } = await hashPassword(password, user.password_salt);
    if (!timingSafeEqual(hash, user.password_hash)) return json({ok:false,error:"Invalid mobile/username or password"},401);
    await clearLoginRate(env, rateKey);
    if (user.role === "admin") await recordAdminLogin(env, user);
    else await recordCustomerLogin(env, user, "login");
    const token = await createSession(env, user.id, user.role === "admin" ? SESSION_DAYS.admin : SESSION_DAYS.customer);
    return json({ ok:true, token, user: publicUser(user) });
  }
  if (path === "/api/auth/me" && request.method === "GET") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Not logged in"},401);
    return json({ok:true,user:publicUser(user)});
  }
  if (path === "/api/auth/me" && request.method === "DELETE") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Not logged in"},401);
    if (user.role === "admin") return json({ok:false,error:"Admin accounts cannot be deleted from the storefront."},403);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const password = String(body.password ?? "");
    const full = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(user.id).first();
    const { hash } = await hashPassword(password, full.password_salt);
    if (!timingSafeEqual(hash, full.password_hash)) return json({ok:false,error:"Password is incorrect."},401);
    await ensureOrdersSchema(env);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM orders WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM sessions WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM users WHERE id=? AND role='customer'").bind(user.id)
    ]);
    return json({ok:true,deleted:true});
  }
  if (path === "/api/auth/logout" && request.method === "POST") {
    const auth = request.headers.get("authorization") || "";
    if (auth.startsWith("Bearer ")) {
      const tokenHash = await sha256Hex(auth.slice(7).trim());
      await env.DB.prepare("DELETE FROM sessions WHERE token_hash=?").bind(tokenHash).run();
    }
    return json({ok:true});
  }
  if (path === "/api/auth/change-password" && request.method === "POST") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Not logged in"},401);
    if (Number(user.is_developer || 0) === 1) return json({ok:false,code:"DEVELOPER_PASSWORD_LOCKED",error:"The developer password cannot be changed from the admin panel."},403);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const current = String(body.current_password ?? "");
    const next = String(body.new_password ?? "");
    if (next.length < 6 || next.length > 128) return json({ok:false,error:"New password must be at least 6 characters"},400);
    const full = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(user.id).first();
    const { hash } = await hashPassword(current, full.password_salt);
    if (!timingSafeEqual(hash, full.password_hash)) return json({ok:false,error:"Current password is wrong"},401);
    const fresh = await hashPassword(next);
    await env.DB.prepare("UPDATE users SET password_hash=?,password_salt=? WHERE id=?").bind(fresh.hash,fresh.salt,user.id).run();
    await env.DB.prepare("DELETE FROM sessions WHERE user_id=?").bind(user.id).run();
    const token = await createSession(env, user.id, user.role === "admin" ? SESSION_DAYS.admin : SESSION_DAYS.customer);
    return json({ok:true,token,user:publicUser(user)});
  }


  if (path === "/api/orders" && request.method === "POST") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Please sign in to place your order."},401);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const rawItems = Array.isArray(body.items) ? body.items : [];
    if (!rawItems.length || rawItems.length > 50) return json({ok:false,error:"Your cart is empty."},400);
    const wanted = new Map();
    for (const it of rawItems) {
      const id = Math.round(Number(it && it.id));
      const qty = Math.max(1, Math.min(99, Math.round(Number(it && it.qty) || 1)));
      if (!Number.isFinite(id) || id <= 0) return json({ok:false,error:"Invalid item in cart."},400);
      wanted.set(id, Math.min(99, (wanted.get(id) || 0) + qty));
    }
    const ids = [...wanted.keys()];
    const placeholders = ids.map(() => "?").join(",");
    const { results } = await env.DB.prepare(
      "SELECT * FROM products WHERE status='active' AND id IN (" + placeholders + ")").bind(...ids).all();
    if (results.length !== ids.length) return json({ok:false,error:"Some items are no longer available. Please refresh your cart."},409);
    const items = [];
    let total = 0;
    for (const p of results) {
      if (Number(p.stock || 0) <= 0) return json({ok:false,error:"\"" + p.name + "\" is out of stock."},409);
      const qty = Math.min(wanted.get(p.id), Number(p.stock));
      const snap = orderSnapshotItem(p, qty);
      items.push(snap);
      total += snap.price * qty;
    }
    items.sort((a,b) => ids.indexOf(a.id) - ids.indexOf(b.id));
    await ensureOrdersSchema(env);
    let code = null;
    for (let attempt = 0; attempt < 5 && !code; attempt++) {
      const candidate = newOrderCode();
      try {
        await env.DB.prepare(`INSERT INTO orders(code,user_id,customer_name,customer_mobile,items_json,total)
          VALUES(?,?,?,?,?,?)`).bind(candidate, user.id, cleanText(user.name,80),
          normalizeMobile(user.mobile), JSON.stringify(items), total).run();
        code = candidate;
      } catch (e) { if (attempt === 4) throw e; }
    }
    return json({ ok:true, code, order_url:"https://aonegiftsanddecor.pages.dev/order?code=" + code, total, items }, 201);
  }
  const orderMatch = path.match(/^\/api\/orders\/([A-Za-z0-9-]{6,40})$/);
  if (orderMatch && request.method === "GET") {
    await ensureOrdersSchema(env);
    const code = orderMatch[1].toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM orders WHERE code=?").bind(code).first();
    if (!row) return json({ok:false,error:"Order not found"},404);
    return json({ ok:true, order: publicOrder(row) });
  }

  if (path.startsWith("/api/admin/")) {
    const admin = await requireAdmin(request, env);
    if (!admin) return json({ok:false,error:"Admin login required"},401);
    if (path === "/api/admin/stats" && request.method === "GET") {
      const row = await env.DB.prepare(`SELECT
        (SELECT COUNT(*) FROM products) AS total_products,
        (SELECT COUNT(*) FROM products WHERE status='active') AS active_products,
        (SELECT COUNT(*) FROM products WHERE stock=0) AS out_of_stock,
        (SELECT COUNT(*) FROM products WHERE COALESCE(section,'product')='decoration') AS decoration_products,
        (SELECT COUNT(*) FROM products WHERE COALESCE(section,'product')='product') AS product_items,
        (SELECT COUNT(*) FROM users WHERE role='customer') AS customers`).first();
      return json({ok:true,stats:row,admin:publicUser(admin)});
    }
    if (path === "/api/admin/products" && request.method === "GET") {
      await ensureMediaSchema(env);
      const { results } = await env.DB.prepare("SELECT * FROM products ORDER BY id DESC LIMIT 500").all();
      return json({ok:true,products:results.map(r=>productRow(r,true))});
    }
    if (path === "/api/admin/login-events/monthly" && request.method === "GET") {
      await ensureCustomerLoginSchema(env);
      // Monthly Logins = WEBSITE CUSTOMER sign-ins + new registrations.
      // Admin (Owner/Developer) events stay in login_events and are not
      // returned here. Months are counted in IST (UTC+5:30), newest first.
      // Mobiles are masked to the last 4 digits in this response.
      const { results } = await env.DB.prepare(`SELECT
          strftime('%Y-%m', datetime(created_at,'+5 hours','+30 minutes')) AS month,
          user_id, customer_name, mobile_last4,
          SUM(CASE WHEN event_type='register' THEN 1 ELSE 0 END) AS registrations,
          SUM(CASE WHEN event_type='login' THEN 1 ELSE 0 END) AS logins,
          COUNT(*) AS total_events, MAX(created_at) AS last_login
        FROM customer_login_events
        GROUP BY month, user_id, customer_name, mobile_last4
        ORDER BY month DESC, total_events DESC, customer_name ASC`).all();
      const months = [];
      for (const r of results) {
        let m = months.find(x => x.month === r.month);
        if (!m) { m = { month: r.month, total: 0, logins: 0, registrations: 0, unique_customers: 0, customers: [], users: [] }; months.push(m); }
        m.total += r.total_events;
        m.logins += r.logins;
        m.registrations += r.registrations;
        m.unique_customers += 1;
        const masked = r.mobile_last4 ? "+91 \u2022\u2022\u2022\u2022\u2022\u2022" + r.mobile_last4 : "";
        m.customers.push({ name: r.customer_name || "Customer", mobile_masked: masked, logins: r.logins, registrations: r.registrations, total: r.total_events, last_login: r.last_login });
        // Backward-compatible shape for older APK/EXE builds: these are
        // customers now, never Owner/Developer admin accounts.
        m.users.push({ username: r.customer_name || "Customer", account_type: "Customer", logins: r.total_events, last_login: r.last_login });
      }
      return json({ok:true, kind:"customer", months});
    }

    if (path === "/api/admin/orders" && request.method === "GET") {
      await ensureOrdersSchema(env);
      const { results } = await env.DB.prepare("SELECT * FROM orders ORDER BY id DESC LIMIT 100").all();
      return json({ ok:true, orders: results.map(publicOrder) });
    }
    const adminOrderDelete = path.match(/^\/api\/admin\/orders\/([A-Za-z0-9-]{6,40})$/);
    if (adminOrderDelete && request.method === "DELETE") {
      await ensureOrdersSchema(env);
      await env.DB.prepare("DELETE FROM orders WHERE code=?").bind(adminOrderDelete[1]).run();
      return json({ ok:true });
    }
    if (path === "/api/admin/customers" && request.method === "GET") {
      const { results } = await env.DB.prepare("SELECT id,name,mobile,created_at FROM users WHERE role='customer' ORDER BY id DESC LIMIT 500").all();
      return json({ok:true,customers:results});
    }
    if (path === "/api/admin/folders" && request.method === "GET") {
      return json({ ok:true, folders: await folderList(env) });
    }
    if (path === "/api/admin/folders" && request.method === "POST") {
      const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
      const name = cleanText(body.name, 60);
      const section = body.section === "decoration" ? "decoration" : "product";
      if (name.length < 2) return json({ok:false,error:"Folder name is required"},400);
      await ensureFolderSchema(env);
      const existing = await env.DB.prepare("SELECT id,name,COALESCE(section,'product') AS section FROM categories WHERE lower(name)=lower(?)").bind(name).first();
      if (existing) return json({ok:false,code:"FOLDER_EXISTS",error:"Folder \"" + existing.name + "\" already exists.",folder:existing},409);
      const row = await env.DB.prepare("INSERT INTO categories(name,sort_order,section) VALUES(?,99,?) RETURNING id,name,section")
        .bind(name, section).first();
      return json({ok:true,folder:{...row,total_count:0,product_count:0,image_data:""}},201);
    }
    const folderMatch = path.match(/^\/api\/admin\/folders\/(\d+)$/);
    if (folderMatch && request.method === "DELETE") {
      await ensureFolderSchema(env);
      const folder = await env.DB.prepare("SELECT id,name FROM categories WHERE id=?").bind(Number(folderMatch[1])).first();
      if (!folder) return json({ok:false,error:"Folder not found"},404);
      const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM products WHERE category=?").bind(folder.name).first();
      if (count && count.n > 0) return json({ok:false,code:"FOLDER_NOT_EMPTY",product_count:count.n,
        error:"Folder \"" + folder.name + "\" has " + count.n + " product(s). Move or delete those products first, then delete the folder."},409);
      await env.DB.prepare("DELETE FROM categories WHERE id=?").bind(folder.id).run();
      return json({ok:true,deleted:true,folder:folder.name});
    }
    const productMatch = path.match(/^\/api\/admin\/products\/(\d+)$/);
    if ((path === "/api/admin/products" && request.method === "POST") || (productMatch && request.method === "PUT")) {
      const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
      const name = cleanText(body.name, 120);
      const category = cleanText(body.category, 60);
      const description = cleanText(body.description, 1200);
      const price = Math.round(Number(body.price));
      const mrp = Math.round(Number(body.mrp || 0));
      const stock = Math.round(Number(body.stock || 0));
      const status = body.status === "inactive" ? "inactive" : "active";
      let section = body.section === undefined || body.section === null || body.section === "" ? "" : cleanText(body.section, 20).toLowerCase();
      if (section && section !== "product" && section !== "decoration") return json({ok:false,error:"Section must be Product or Decoration"},400);
      if (!section && productMatch) {
        const existing = await env.DB.prepare("SELECT section FROM products WHERE id=?").bind(Number(productMatch[1])).first();
        section = existing && existing.section === "decoration" ? "decoration" : "product";
      }
      if (!section) section = "product";
      await ensureMediaSchema(env);
      let media = Array.isArray(body.media) ? body.media.slice(0, 10) : [];
      media = media.filter(m => m && typeof m.src === "string" && m.src && (m.type === "image" || m.type === "video"))
        .map(m => ({ type:m.type, src:String(m.src) }));
      if (!media.length && body.image_data) media = [{ type:"image", src:String(body.image_data) }];
      const image = (media.find(m => m.type === "image") || {}).src || "";
      if (name.length < 2) return json({ok:false,error:"Product name is required"},400);
      if (!category) return json({ok:false,error:"Category is required"},400);
      if (!Number.isFinite(price) || price < 0 || price > 10000000) return json({ok:false,error:"Enter a valid price"},400);
      if (!Number.isFinite(mrp) || mrp < 0 || mrp > 10000000) return json({ok:false,error:"Enter a valid MRP"},400);
      if (!Number.isFinite(stock) || stock < 0 || stock > 1000000) return json({ok:false,error:"Enter valid stock"},400);
      let mediaTotal = 0;
      for (const m of media) {
        mediaTotal += m.src.length;
        if (m.type === "image") {
          if (!(/^(data:image\/(jpeg|jpg|png|webp|svg\+xml);base64,[A-Za-z0-9+/=]+|\/products\/[A-Za-z0-9._\/-]+\.(jpg|jpeg|png|webp)|https:\/\/[A-Za-z0-9._~:\/?#\[\]@!$&'()*+,;=%-]+)$/.test(m.src))) return json({ok:false,error:"Only JPG, PNG or WebP product images are allowed"},400);
          if (m.src.length > 850000) return json({ok:false,error:"A photo is too large after compression. Please choose a smaller photo."},413);
        } else {
          if (!(/^(data:video\/(mp4|webm|quicktime);base64,[A-Za-z0-9+/=]+|https:\/\/[A-Za-z0-9._~:\/?#\[\]@!$&'()*+,;=%-]+\.(mp4|webm|mov)(\?[^\s]*)?)$/i.test(m.src))) return json({ok:false,error:"Only MP4, WebM or MOV product videos are allowed"},400);
          if (m.src.length > 8500000) return json({ok:false,error:"Video is too large after compression. Videos up to any size are accepted in the admin and compressed automatically - please add it again from the admin, or use a shorter video."},413);
        }
      }
      if (mediaTotal > 14000000) return json({ok:false,error:"Photos and videos together are too large. Remove one item or use a shorter video."},413);
      const mediaJson = JSON.stringify(media);
      await ensureFolderSchema(env);
      await env.DB.prepare(`INSERT INTO categories(name,sort_order,section) VALUES(?,99,?)
        ON CONFLICT(name) DO UPDATE SET section=excluded.section`).bind(category, section).run();
      let row;
      if (request.method === "POST") {
        row = await env.DB.prepare(`INSERT INTO products(name,category,price,mrp,stock,status,section,description,image_data,media_json,is_sample)
          VALUES(?,?,?,?,?,?,?,?,?,?,0) RETURNING *`).bind(name,category,price,mrp,stock,status,section,description,image,mediaJson).first();
      } else {
        row = await env.DB.prepare(`UPDATE products SET name=?,category=?,price=?,mrp=?,stock=?,status=?,section=?,description=?,image_data=?,media_json=?,is_sample=0,updated_at=datetime('now')
          WHERE id=? RETURNING *`).bind(name,category,price,mrp,stock,status,section,description,image,mediaJson,Number(productMatch[1])).first();
        if (!row) return json({ok:false,error:"Product not found"},404);
      }
      return json({ok:true,product:productRow(row,true)}, request.method === "POST" ? 201 : 200);
    }
    if (productMatch && request.method === "DELETE") {
      const result = await env.DB.prepare("DELETE FROM products WHERE id=?").bind(Number(productMatch[1])).run();
      if (!result.meta || result.meta.changes === 0) return json({ok:false,error:"Product not found"},404);
      return json({ok:true,deleted:true});
    }
  }
  return json({ok:false,error:"Not found"},404);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      if (url.pathname.startsWith("/api/")) return await handleApi(request, env, url);
      if (url.pathname === "/admin" || url.pathname === "/admin/") return html(ADMIN_HTML);
      if (url.pathname === "/" || url.pathname === "/index.html") return html(STORE_HTML);
      if (url.pathname === "/favicon.svg") {
        return new Response(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" rx="22" fill="#4a1020"/><text x="50" y="65" text-anchor="middle" font-family="Georgia" font-size="42" font-weight="700" fill="#f3c969">A1</text></svg>`, {headers:{"content-type":"image/svg+xml","cache-control":"public,max-age=86400"}});
      }
      return new Response("Not found", {status:404,headers:{"content-type":"text/plain"}});
    } catch (err) {
      console.error(err);
      if (url.pathname.startsWith("/api/")) return json({ok:false,error:"Server error. Please try again."},500);
      return new Response("Server error", {status:500});
    }
  }
};
