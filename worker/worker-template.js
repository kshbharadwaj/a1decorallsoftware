const STORE_HTML = __STORE_HTML_JSON__;
const ADMIN_HTML = __ADMIN_HTML_JSON__;
const INSTAGRAM_URL = "https://www.instagram.com/a_one_decoration_khatima?evlk=MWF4NzVyZXE2dWo5dQ==";
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

function json(data, status = 200, cacheSeconds = 0) {
  const headers = { ...JSON_HEADERS, "access-control-allow-origin": "*", "access-control-allow-headers": "content-type, authorization", "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS" };
  if (cacheSeconds > 0) headers["cache-control"] = `public, max-age=${cacheSeconds}, s-maxage=${cacheSeconds * 5}, stale-while-revalidate=600`;
  return new Response(JSON.stringify(data), { status, headers });
}
function html(body, extraHeaders = {}) {
  return new Response(body, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-cache", "x-content-type-options": "nosniff", "referrer-policy": "strict-origin-when-cross-origin", "x-frame-options": "SAMEORIGIN", "permissions-policy": "camera=(), microphone=(), geolocation=()",
    "strict-transport-security": "max-age=31536000; includeSubDomains",
    "cross-origin-opener-policy": "same-origin-allow-popups",
    "content-security-policy": "default-src 'self'; script-src 'self' 'unsafe-inline' https://accounts.google.com https://cdnjs.cloudflare.com; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: blob: https:; media-src 'self' data: blob: https:; connect-src 'self' https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev https://accounts.google.com; frame-src https://accounts.google.com; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'",
    ...extraHeaders } });
}
// CORS: this is a Bearer-token API (no cookies), so a wildcard origin cannot
// leak a signed-in session by itself, but auth/order/admin responses should
// still only be readable by our own sites. Public catalogue/media stay
// wildcard (cacheable, already public). Native apps send no Origin and are
// unaffected, and the current Windows EXE loads the live admin site (an
// allowed origin above). The legacy windows/electron fetch UI (file://,
// Origin "null") is not packaged in the EXE and would need this list
// revisited before it is ever shipped again.
const ALLOWED_ORIGINS = new Set([
  "https://aonegiftsanddecor.pages.dev",
  "https://a1decor.pages.dev",
  "https://demofora1decoration.pages.dev",
]);
function isAllowedOrigin(origin) {
  if (!origin) return true; // native app / curl: CORS does not apply
  if (ALLOWED_ORIGINS.has(origin)) return true;
  return /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin);
}
function applyCors(request, response, path) {
  const isPublic = request.method === "GET" && (
    path === "/api/health" || path === "/api/categories" || path === "/api/products" ||
    /^\/api\/products\/\d+$/.test(path) || /^\/api\/products\/\d+\/media\/\d+$/.test(path));
  if (isPublic) return response;
  const origin = request.headers.get("origin") || "";
  const headers = new Headers(response.headers);
  headers.append("vary", "Origin");
  if (origin && isAllowedOrigin(origin)) headers.set("access-control-allow-origin", origin);
  else if (origin) {
    headers.delete("access-control-allow-origin");
    headers.delete("access-control-allow-headers");
    headers.delete("access-control-allow-methods");
  }
  return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
}
function secureJson(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: { ...JSON_HEADERS, "x-content-type-options": "nosniff", "referrer-policy": "no-referrer" } });
}
function cleanText(v, max) { return String(v ?? "").trim().replace(/\s+/g, " ").slice(0, max); }
// Address/message keep line breaks but drop control characters.
function cleanNote(v, max) {
  return String(v ?? "").replace(/\r\n?/g, "\n")
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, "")
    .replace(/[ \t]+/g, " ").replace(/\n{3,}/g, "\n\n").trim().slice(0, max);
}
function orderDetailsFrom(body) {
  const pick = (...keys) => { for (const k of keys) if (body && body[k] != null) return body[k]; return ""; };
  return {
    address: cleanNote(pick("customer_address", "address", "delivery_address"), 500),
    message: cleanNote(pick("customer_message", "message", "note", "notes"), 500),
  };
}
function normalizeMobile(v) {
  let d = String(v ?? "").replace(/\D/g, "");
  if (d.length === 12 && d.startsWith("91")) d = d.slice(2);
  if (d.length === 11 && d.startsWith("0")) d = d.slice(1);
  return d;
}
function validMobile(d) { return /^[6-9]\d{9}$/.test(d); }
async function mobileOwner(env, mobile, excludeId) {
  const row = await env.DB.prepare(
    "SELECT id,role FROM users WHERE mobile=? OR mobile=? OR mobile=? ORDER BY id ASC")
    .bind(mobile, "+91" + mobile, "91" + mobile).first();
  return row && Number(row.id) !== Number(excludeId || 0) ? row : null;
}
const MOBILE_IN_USE_ERROR = "This WhatsApp number is already used by another account. Please enter a different number or contact the store.";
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
  let row = null;
  try {
    row = await env.DB.prepare(`SELECT u.id,u.name,u.username,u.mobile,u.role,COALESCE(u.is_developer,0) AS is_developer,u.created_at,COALESCE(u.email,'') AS email,COALESCE(u.password_set,1) AS password_set,EXISTS(SELECT 1 FROM auth_identities ai WHERE ai.user_id=u.id AND ai.provider='google') AS google_linked,s.expires_at
      FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=?`).bind(tokenHash).first();
  } catch (e) {
    row = await env.DB.prepare(`SELECT u.id,u.name,u.username,u.mobile,u.role,COALESCE(u.is_developer,0) AS is_developer,u.created_at,s.expires_at
      FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=?`).bind(tokenHash).first();
  }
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
async function readJson(request, maxBytes = 65536) {
  // Declared-length guard: auth/order/folder bodies are tiny, so anything
  // huge is a mistake or abuse. Admin product saves pass their own limit.
  const declared = Number(request.headers.get("content-length") || 0);
  if (declared > maxBytes) return null;
  try { return await request.json(); } catch { return null; }
}
function publicUser(u) { const isDeveloper = Number(u.is_developer || 0) === 1; return { id:u.id, name:u.name, username:u.username, mobile:u.mobile, role:u.role, email:u.email||'', google_linked:!!u.google_linked, password_set:u.password_set==null?true:Number(u.password_set)===1, is_developer:isDeveloper, account_type:isDeveloper ? "Developer" : (u.role === "admin" ? "Shop Admin" : "Customer"), created_at:u.created_at }; }

// ---- Sign in with Google (customer only) ----
const GOOGLE_CLIENT_ID = "496723515173-beo88qgijlblltjjsbsus6u9cofhreo3.apps.googleusercontent.com";
let googleSchemaReady = null;
async function ensureGoogleSchema(env) {
  if (!googleSchemaReady) googleSchemaReady = (async () => {
    try { await env.DB.prepare("ALTER TABLE users ADD COLUMN email TEXT NOT NULL DEFAULT ''").run(); } catch (e) {}
    try { await env.DB.prepare("ALTER TABLE users ADD COLUMN password_set INTEGER NOT NULL DEFAULT 1").run(); } catch (e) {}
    await env.DB.prepare(`CREATE TABLE IF NOT EXISTS auth_identities (
      provider TEXT NOT NULL, provider_sub TEXT NOT NULL,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      email TEXT NOT NULL DEFAULT '', email_verified INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL DEFAULT (datetime('now')), last_login_at TEXT,
      PRIMARY KEY (provider, provider_sub))`).run();
    await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_auth_identities_user ON auth_identities(user_id)").run();
  })();
  try { return await googleSchemaReady; } catch (e) { googleSchemaReady = null; throw e; }
}
function b64urlToBytes(str) {
  let b = String(str).replace(/-/g, "+").replace(/_/g, "/");
  while (b.length % 4) b += "=";
  return unb64(b);
}
let googleJwksCache = { keys: null, expires: 0 };
async function googleJwks(force) {
  const now = Date.now();
  if (!force && googleJwksCache.keys && googleJwksCache.expires > now) return googleJwksCache.keys;
  const res = await fetch("https://www.googleapis.com/oauth2/v3/certs");
  if (!res.ok) throw new Error("jwks fetch failed");
  const data = await res.json();
  const cc = res.headers.get("cache-control") || "";
  const m = cc.match(/max-age=(\d+)/);
  googleJwksCache = { keys: data.keys || [], expires: now + (m ? Number(m[1]) * 1000 : 3600000) };
  return googleJwksCache.keys;
}
async function verifyGoogleIdToken(credential) {
  if (!credential || typeof credential !== "string" || credential.length > 8192) return null;
  const parts = credential.split(".");
  if (parts.length !== 3) return null;
  let header, payload;
  try {
    header = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[0])));
    payload = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[1])));
  } catch (e) { return null; }
  if (header.alg !== "RS256" || !header.kid) return null;
  let keys = await googleJwks(false);
  let jwk = keys.find(k => k.kid === header.kid);
  if (!jwk) { keys = await googleJwks(true); jwk = keys.find(k => k.kid === header.kid); }
  if (!jwk) return null;
  let ok = false;
  try {
    const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64urlToBytes(parts[2]),
      new TextEncoder().encode(parts[0] + "." + parts[1]));
  } catch (e) { return null; }
  if (!ok) return null;
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== GOOGLE_CLIENT_ID) return null;
  if (payload.iss !== "https://accounts.google.com" && payload.iss !== "accounts.google.com") return null;
  if (!payload.exp || payload.exp <= now) return null;
  if (payload.iat && payload.iat > now + 300) return null;
  if (payload.nbf && payload.nbf > now + 300) return null;
  if (!payload.sub) return null;
  if (!payload.email || payload.email_verified !== true) return null;
  return payload;
}
async function googleUserRow(env, userId) {
  return env.DB.prepare(`SELECT u.*, COALESCE(u.email,'') AS email, COALESCE(u.password_set,1) AS password_set,
    EXISTS(SELECT 1 FROM auth_identities ai WHERE ai.user_id=u.id AND ai.provider='google') AS google_linked
    FROM users u WHERE u.id=?`).bind(userId).first();
}

// ---- Email OTP (customer only) ----
// The Apps Script sender URL is public; its secret lives ONLY in the
// Cloudflare Worker secret OTP_SENDER_SECRET, never in code or chat.
const OTP_SENDER_URL = "https://script.google.com/macros/s/AKfycbyWWls0cSkU_tVPhNagyRMdEfFPqtnpMlWpEuhxw43E4lCMk6RX9A0KEQYnMPT5e57V/exec";
const EMAIL_OTP_TTL_SECONDS = 300;
const EMAIL_OTP_RESEND_SECONDS = 60;
const EMAIL_OTP_MAX_ATTEMPTS = 5;
let emailOtpSchemaReady = null;
async function ensureEmailOtpSchema(env) {
  if (!emailOtpSchemaReady) emailOtpSchemaReady = (async () => {
    await ensureGoogleSchema(env);
    await env.DB.prepare(`CREATE TABLE IF NOT EXISTS email_otps (
      email TEXT PRIMARY KEY,
      name TEXT NOT NULL DEFAULT '',
      google_sub TEXT NOT NULL DEFAULT '',
      otp_hash TEXT NOT NULL,
      expires_at INTEGER NOT NULL,
      attempts INTEGER NOT NULL DEFAULT 0,
      last_sent_at INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL DEFAULT (datetime('now'))
    )`).run();
    await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_email_otps_expires ON email_otps(expires_at)").run();
    try { await env.DB.prepare("ALTER TABLE email_otps ADD COLUMN verified_at INTEGER NOT NULL DEFAULT 0").run(); } catch (e) {}
    try { await env.DB.prepare("ALTER TABLE email_otps ADD COLUMN completion_hash TEXT NOT NULL DEFAULT ''").run(); } catch (e) {}
    try { await env.DB.prepare("ALTER TABLE email_otps ADD COLUMN send_status TEXT NOT NULL DEFAULT ''").run(); } catch (e) {}
    // One customer account per email. If old duplicate emails exist this
    // index creation fails safely and OTP verify still picks the oldest
    // customer row; account cleanup can then add the index.
    try {
      await env.DB.prepare(`CREATE UNIQUE INDEX IF NOT EXISTS idx_users_customer_email_unique
        ON users(lower(email)) WHERE role='customer' AND email IS NOT NULL AND email<>''`).run();
    } catch (e) { /* duplicate legacy emails: do not break auth */ }
  })();
  try { return await emailOtpSchemaReady; } catch (e) { emailOtpSchemaReady = null; throw e; }
}
function normalizeEmail(v) { return cleanText(v, 160).toLowerCase(); }
function validEmail(email) { return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email); }
function randomOtp() {
  const limit = 4294000000; // largest multiple of 1,000,000 below 2^32
  const buf = new Uint32Array(1);
  do { crypto.getRandomValues(buf); } while (buf[0] >= limit);
  return String(buf[0] % 1000000).padStart(6, "0");
}
async function emailOtpHash(env, email, otp) {
  return sha256Hex(email + ":" + otp + ":" + String(env.OTP_SENDER_SECRET || ""));
}
async function sendEmailOtp(env, email, otp) {
  const secret = String(env.OTP_SENDER_SECRET || "");
  if (!secret) return { ok:false, status:503, code:"OTP_SENDER_NOT_CONFIGURED",
    error:"Email OTP is not configured yet. Please try again later." };
  let res, data = null;
  try {
    res = await fetch(OTP_SENDER_URL, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ secret, email, otp }),
      signal: AbortSignal.timeout ? AbortSignal.timeout(12000) : undefined
    });
    try { data = await res.json(); } catch (e) { data = null; }
  } catch (e) {
    return { ok:false, status:502, code:"OTP_SEND_FAILED",
      error:"We could not send the OTP email. Please try again in a moment." };
  }
  if (res.ok && data && data.ok === true) return { ok:true };
  if (data && data.error === "daily_limit") return { ok:false, status:429, code:"OTP_DAILY_LIMIT",
    error:"Today's OTP email limit is finished. Please try again tomorrow." };
  return { ok:false, status:502, code:"OTP_SEND_FAILED",
    error:"We could not send the OTP email. Please try again in a moment." };
}
async function createEmailOtpChallenge(env, request, name, email, googleSub, ctx) {
  await ensureEmailOtpSchema(env);
  const now = Math.floor(Date.now() / 1000);
  const ip = request.headers.get("cf-connecting-ip") || "unknown";
  const [existing, ipRateOk, emailRateOk] = await Promise.all([
    env.DB.prepare("SELECT last_sent_at,send_status FROM email_otps WHERE email=?").bind(email).first(),
    sha256Hex("email-otp-ip:" + ip).then(k => checkRate(env, k, 10, 900)),
    sha256Hex("email-otp-email:" + email).then(k => checkRate(env, k, 5, 900))
  ]);
  if (existing && String(existing.send_status || "") !== "failed" && now - Number(existing.last_sent_at || 0) < EMAIL_OTP_RESEND_SECONDS) {
    const retryAfter = EMAIL_OTP_RESEND_SECONDS - (now - Number(existing.last_sent_at || 0));
    return { ok:false, status:429, code:"OTP_RESEND_WAIT", retry_after:retryAfter,
      error:"Please wait " + retryAfter + " seconds before asking for another OTP." };
  }
  if (!ipRateOk)
    return { ok:false, status:429, code:"OTP_RATE_LIMITED", error:"Too many OTP requests. Try again after 15 minutes." };
  if (!emailRateOk)
    return { ok:false, status:429, code:"OTP_RATE_LIMITED", error:"Too many OTP requests for this email. Try again after 15 minutes." };
  if (!String(env.OTP_SENDER_SECRET || ""))
    return { ok:false, status:503, code:"OTP_SENDER_NOT_CONFIGURED",
      error:"Email OTP is not configured yet. Please try again later." };
  const otp = randomOtp();
  const otpHash = await emailOtpHash(env, email, otp);
  await env.DB.prepare(`INSERT INTO email_otps(email,name,google_sub,otp_hash,expires_at,attempts,last_sent_at,send_status)
    VALUES(?,?,?,?,?,0,?,'sending')
    ON CONFLICT(email) DO UPDATE SET
      name=CASE WHEN excluded.name<>'' THEN excluded.name ELSE email_otps.name END,
      google_sub=CASE WHEN excluded.google_sub<>'' THEN excluded.google_sub ELSE email_otps.google_sub END,
      otp_hash=excluded.otp_hash, expires_at=excluded.expires_at,
      attempts=0, last_sent_at=excluded.last_sent_at, send_status='sending',
      verified_at=0, completion_hash=''`)
    .bind(email, name || "", googleSub || "", otpHash, now + EMAIL_OTP_TTL_SECONDS, now).run();
  // Do NOT wait for the Gmail sender in the HTTP response: it can take
  // 8-10s and made the sign-in screen look stuck. The challenge is
  // stored, the client moves to the OTP step at once, and the email
  // is sent in the background. send_status lets the client poll and
  // offer an immediate resend if the background send fails.
  const sendTask = (async () => {
    let status = "failed";
    try {
      const sent = await sendEmailOtp(env, email, otp);
      status = sent && sent.ok ? "sent" : "failed";
    } catch (e) { status = "failed"; }
    try {
      await env.DB.prepare("UPDATE email_otps SET send_status=? WHERE email=? AND otp_hash=?")
        .bind(status, email, otpHash).run();
    } catch (e) {}
  })();
  if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(sendTask);
  return { ok:true, email, sending:true, retry_after:EMAIL_OTP_RESEND_SECONDS, expires_in:EMAIL_OTP_TTL_SECONDS };
}

let mediaSchemaReady = null;
async function ensureMediaSchema(env) {
  if (!mediaSchemaReady) mediaSchemaReady = (async () => {
    try { await env.DB.prepare("ALTER TABLE products ADD COLUMN media_json TEXT NOT NULL DEFAULT '[]'").run(); } catch (e) { /* already exists */ }
    // Videos are split into small rows: a single D1 row cannot hold a
    // multi-MB base64 video, which made large-video saves fail with a
    // generic 500 ("try again later") even on a working connection.
    await env.DB.prepare("CREATE TABLE IF NOT EXISTS media_chunks(id TEXT NOT NULL, idx INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY(id,idx))").run();
    await env.DB.prepare("CREATE TABLE IF NOT EXISTS idempotency_keys(key TEXT PRIMARY KEY, product_id INTEGER, created_at TEXT NOT NULL DEFAULT (datetime('now')))").run();
  })();
  try { return await mediaSchemaReady; } catch (e) { mediaSchemaReady = null; throw e; }
}
function parseMedia(r) {
  let media = [];
  try { const v = JSON.parse(r.media_json || "[]"); if (Array.isArray(v)) media = v.filter(m => m && m.src && (m.type === "image" || m.type === "video")); } catch (e) {}
  if (!media.length && r.image_data) media = [{ type:"image", src:r.image_data }];
  return media;
}
const CHUNK_SIZE = 350000;
async function chunkStoreMedia(env, media) {
  const out = [];
  for (const m of media) {
    if ((m.type === "video" || m.type === "image") && m.src.startsWith("data:") && m.src.length > CHUNK_SIZE) {
      const id = randomToken().slice(0, 24);
      const mime = (parseDataUrl(m.src) || {}).mime || "video/mp4";
      const stmts = [];
      for (let i = 0, idx = 0; i < m.src.length; i += CHUNK_SIZE, idx++)
        stmts.push(env.DB.prepare("INSERT INTO media_chunks(id,idx,data) VALUES(?,?,?)").bind(id, idx, m.src.slice(i, i + CHUNK_SIZE)));
      if (env.DB.batch) await env.DB.batch(stmts); else for (const st of stmts) await st.run();
      out.push({ type: m.type, src: "chunk:" + id + ":" + mime + ":" + base64ByteLength((parseDataUrl(m.src)||{}).data||"") });
    } else out.push(m);
  }
  return out;
}
function parseChunkRef(src) {
  // Format: chunk:<id>:<mime>:<byteLength>  e.g. chunk:abc:video/mp4:123456
  // (mime has a slash, not a colon, so length is the 4th field.)
  const m = String(src || "").match(/^chunk:([A-Za-z0-9_-]+):([a-z]+\/[a-z0-9.+-]+)(?::(\d+))?$/i);
  return m ? { id: m[1], mime: m[2].toLowerCase(), byteLength: Number(m[3] || 0) } : null;
}
async function chunkResolveRange(env, src, charStart, charEnd) {
  const m = String(src).match(/^chunk:([A-Za-z0-9_-]+):(.+)$/); if (!m) return null;
  const first = Math.floor(charStart / CHUNK_SIZE), last = Math.floor(Math.max(charStart, charEnd - 1) / CHUNK_SIZE);
  const { results } = await env.DB.prepare("SELECT idx,data FROM media_chunks WHERE id=? AND idx BETWEEN ? AND ? ORDER BY idx").bind(m[1], first, last).all();
  if (!results.length) return null;
  // A missing middle chunk would silently shift every later byte and
  // corrupt playback (Safari then hangs); treat gaps as not found.
  if (results.length !== last - first + 1) return null;
  for (let i = 0; i < results.length; i++) if (results[i].idx !== first + i) return null;
  let joined = results.map(r => r.data).join("");
  const offset = charStart - first * CHUNK_SIZE;
  return { mime: m[2], text: joined.slice(offset, offset + (charEnd - charStart)) };
}
async function chunkByteLength(env, ref) {
  // Fallback for refs without a stored byte length: derive it from the
  // stored data-URL text, correcting for base64 padding in the last chunk.
  const row = await env.DB.prepare("SELECT COALESCE(SUM(length(data)),0) AS n FROM media_chunks WHERE id=?").bind(ref.id).first();
  const textLen = Number(row && row.n || 0);
  const prefixLen = ("data:" + ref.mime + ";base64,").length;
  if (textLen <= prefixLen) return 0;
  const last = await env.DB.prepare("SELECT data FROM media_chunks WHERE id=? ORDER BY idx DESC LIMIT 1").bind(ref.id).first();
  const tail = last ? String(last.data || "") : "";
  const pad = tail.endsWith("==") ? 2 : (tail.endsWith("=") ? 1 : 0);
  return Math.floor((textLen - prefixLen) / 4) * 3 - pad;
}
async function deleteChunks(env, ids) {
  for (const id of ids) { try { await env.DB.prepare("DELETE FROM media_chunks WHERE id=?").bind(id).run(); } catch (e) {} }
}
function chunkIdsOf(media) {
  const ids = new Set();
  for (const m of media || []) { const r = parseChunkRef(m && m.src); if (r) ids.add(r.id); }
  return ids;
}
function productListRow(r) {
  // Light list row: never ship media_json / big base64 for every card.
  const skuMatch = String(r.description || "").match(/Order ID:\s*([^.\n]+)/i);
  let image = r.image_data || "";
  if (image.length > 900000) image = "";
  // Legacy rows may hold a chunk: ref in image_data (chunked photo kept
  // through an edit); clients cannot load that, stream it instead.
  // Editor keeps the main photo first, so media/0 is that photo.
  if (image.startsWith("chunk:")) image = "/api/products/" + r.id + "/media/0";
  /* iphone-photo-speed-fix-2026-12-21: never inline base64 photos in the
     list JSON (slow + uncacheable on iPhone); stream versioned media. */
  if (image.startsWith("data:image/")) image = "/api/products/" + r.id + "/media/0?v=" + mediaVersion(image);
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
  /* iphone-photo-speed-fix-2026-12-21: admin also streams data: photos
     (save path resolves /api/.../media/N back to stored media). */
  const media = admin ? allMedia.map((m, i) => (m.src.startsWith("chunk:") || m.src.startsWith("data:")) ? { type:m.type, src: mediaStreamUrl(r.id, i, m.src) } : m)
    : full ? allMedia.map((m, i) => ({ type:m.type, src: (m.src.startsWith("data:") || m.src.startsWith("chunk:")) ? mediaStreamUrl(r.id, i, m.src) : m.src }))
    : allMedia.map(m => m.type === "video" ? { type:"video", src:"" } : m);
  const publicImage = (firstImageIndex >= 0 && (firstImage.startsWith("chunk:") ||
      firstImage.startsWith("data:")))
    ? mediaStreamUrl(r.id, firstImageIndex, firstImage) : firstImage;
  const p = { id:r.id, sku: skuMatch ? skuMatch[1].trim() : "", name:r.name, category:r.category, section:(r.section === "decoration" ? "decoration" : "product"), price:r.price, mrp:r.mrp, stock:r.stock, status:r.status, description:r.description, image_data: publicImage, media, media_count:allMedia.length, has_video:allMedia.some(m=>m.type==="video"), is_sample:!!r.is_sample, created_at:r.created_at, updated_at:r.updated_at };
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
  let slice = b64.slice(charStart, charEnd);
  if (slice.length % 4 === 1) slice = slice.slice(0, -1); // truncated tail group
  const bytes = unb64(slice);
  const offset = start - (charStart / 4) * 3;
  return bytes.subarray(offset, offset + (end - start + 1));
}
async function serveProductMedia(request, env, url, productId, index) {
  await ensureMediaSchema(env);
  // Fetch only the requested item via json_extract, not the whole
  // media_json blob; image_data is the legacy single-photo fallback.
  const row = await env.DB.prepare(`SELECT updated_at, status, image_data,
      CASE WHEN json_valid(media_json) THEN json_extract(media_json, '$[${index}]') END AS media_item,
      CASE WHEN json_valid(media_json) THEN json_array_length(media_json) ELSE 0 END AS media_len
    FROM products WHERE id=?`).bind(productId).first();
  if (!row) return json({ok:false,error:"Product not found"},404);
  if (row.status !== "active") {
    // Hidden products: only a signed-in admin may preview their media
    // (the editor showed "video could not load" for inactive products).
    const user = await currentUser(request, env).catch(() => null);
    if (!user || user.role !== "admin") return json({ok:false,error:"Product not found"},404);
  }
  let item={}; try{const v=JSON.parse(row.media_item||"null"); if(v&&typeof v==="object") item=v;}catch(e){}
  let type=item.type, src=item.src;
  row.fallback_image = Number(row.media_len||0) ? "" : (row.image_data||"");
  if ((!src || (type !== "image" && type !== "video")) && index === 0 && row.fallback_image) {
    type = "image"; src = row.fallback_image;
  }
  if (!src || (type !== "image" && type !== "video")) return json({ok:false,error:"Media not found"},404);
  // External / static-file media: let the origin serve (and range) it.
  if (/^https:\/\//i.test(src)) return new Response(null, { status:302, headers:{ location:src, "cache-control":"public, max-age=3600" } });
  if (src.startsWith("/")) return new Response(null, { status:302, headers:{ location:"https://aonegiftsanddecor.pages.dev" + src, "cache-control":"public, max-age=3600" } });
  const isChunk = src.startsWith("chunk:");
  const parsed = isChunk ? null : parseDataUrl(src);
  if (!isChunk && (!parsed || !parsed.base64)) return json({ok:false,error:"Media not found"},404);
  const chunkRef = isChunk ? parseChunkRef(src) : null;
  if (isChunk && !chunkRef) return json({ok:false,error:"Media not found"},404);
  const mime = isChunk ? chunkRef.mime : (parsed.mime === "image/jpg" ? "image/jpeg" : parsed.mime);
  let dataUrlPrefix = isChunk ? ("data:" + mime + ";base64,").length : 0;
  const total = isChunk ? (chunkRef.byteLength || await chunkByteLength(env, chunkRef)) : base64ByteLength(parsed.data);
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
    // Uploaded media (incl. any legacy SVG) must never run script if opened
    // directly on the API origin.
    "content-security-policy": "default-src 'none'; sandbox",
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
  try {
    if (isChunk) {
      const charStart = dataUrlPrefix + Math.floor(start / 3) * 4;
      const charEnd = dataUrlPrefix + Math.ceil((end + 1) / 3) * 4;
      const part = await chunkResolveRange(env, src, charStart, charEnd);
      if (!part) return json({ok:false,error:"Media not found"},404);
      body = decodeBase64Range(part.text, start - Math.floor(start / 3) * 3, end - Math.floor(start / 3) * 3);
    } else body = decodeBase64Range(parsed.data, start, end);
  } catch (e) { return json({ok:false,error:"Media is damaged"},500); }
  if (!body || body.length !== end - start + 1) return json({ok:false,error:"Media is damaged"},500);
  return new Response(body, { status: partial ? 206 : 200, headers });
}
async function checkRate(env, key, limit = 12, windowSeconds = 900) {
  const now = Math.floor(Date.now()/1000);
  const row = await env.DB.prepare("SELECT count,window_started FROM login_attempts WHERE attempt_key=?").bind(key).first();
  if (!row || now - row.window_started > windowSeconds) {
    await env.DB.prepare("INSERT INTO login_attempts(attempt_key,count,window_started) VALUES(?,1,?) ON CONFLICT(attempt_key) DO UPDATE SET count=1,window_started=excluded.window_started").bind(key,now).run();
    return true;
  }
  if (row.count >= limit) return false;
  await env.DB.prepare("UPDATE login_attempts SET count=count+1 WHERE attempt_key=?").bind(key).run();
  return true;
}
async function checkLoginRate(env, key) { return checkRate(env, key, 12, 900); }
async function clearLoginRate(env, key) { await env.DB.prepare("DELETE FROM login_attempts WHERE attempt_key=?").bind(key).run(); }
// ---- Admin gateway guard (StarPress-style restricted console) ----
// Owner-friendly: NEVER a permanent lock. 5 wrong passwords from the same
// username+IP pause that pair for 60s, then 2 min, then max 5 min.
// A different IP (sir at the shop) is unaffected by an attacker elsewhere.
const ADMIN_FAIL_LIMIT = 5;
const ADMIN_LOCK_SECONDS = [60, 120, 300, 300];
let adminGuardSchemaReady = null;
async function ensureAdminGuardSchema(env) {
  if (!adminGuardSchemaReady) adminGuardSchemaReady = (async () => {
    await env.DB.prepare(`CREATE TABLE IF NOT EXISTS admin_login_guard (
      guard_key TEXT PRIMARY KEY, fail_count INTEGER NOT NULL DEFAULT 0,
      lock_level INTEGER NOT NULL DEFAULT 0, lock_until INTEGER NOT NULL DEFAULT 0,
      updated_at TEXT NOT NULL DEFAULT (datetime('now')))`).run();
    await env.DB.prepare(`CREATE TABLE IF NOT EXISTS admin_audit_log (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      event TEXT NOT NULL CHECK (event IN ('success','fail','lockout')),
      username_attempt TEXT NOT NULL DEFAULT '', user_id INTEGER,
      ip_hash TEXT NOT NULL DEFAULT '', user_agent TEXT NOT NULL DEFAULT '',
      created_at TEXT NOT NULL DEFAULT (datetime('now')))`).run();
    await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_admin_audit_created ON admin_audit_log(created_at)").run();
  })();
  try { return await adminGuardSchemaReady; } catch (e) { adminGuardSchemaReady = null; throw e; }
}
async function auditAdmin(env, request, event, usernameAttempt, userId) {
  // Audit only: never store passwords. Never let logging break a login.
  try {
    await ensureAdminGuardSchema(env);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    await env.DB.prepare("INSERT INTO admin_audit_log(event,username_attempt,user_id,ip_hash,user_agent) VALUES(?,?,?,?,?)")
      .bind(event, cleanText(usernameAttempt, 80).toLowerCase(), userId || null,
        await sha256Hex("ip:" + ip), cleanText(request.headers.get("user-agent") || "", 180)).run();
  } catch (e) { console.error("admin audit", e); }
}
async function adminLockRemaining(env, guardKey) {
  await ensureAdminGuardSchema(env);
  const row = await env.DB.prepare("SELECT lock_until FROM admin_login_guard WHERE guard_key=?").bind(guardKey).first();
  const now = Math.floor(Date.now()/1000);
  return row && row.lock_until > now ? row.lock_until - now : 0;
}
async function recordAdminFailure(env, guardKey) {
  await ensureAdminGuardSchema(env);
  const now = Math.floor(Date.now()/1000);
  const row = await env.DB.prepare("SELECT fail_count,lock_level,lock_until FROM admin_login_guard WHERE guard_key=?").bind(guardKey).first();
  let fails = (row ? row.fail_count : 0) + 1;
  let level = row ? row.lock_level : 0;
  let lockUntil = 0, retryAfter = 0;
  if (fails >= ADMIN_FAIL_LIMIT) {
    retryAfter = ADMIN_LOCK_SECONDS[Math.min(level, ADMIN_LOCK_SECONDS.length - 1)];
    lockUntil = now + retryAfter; level += 1; fails = 0;
  }
  await env.DB.prepare(`INSERT INTO admin_login_guard(guard_key,fail_count,lock_level,lock_until,updated_at)
    VALUES(?,?,?,?,datetime('now')) ON CONFLICT(guard_key) DO UPDATE SET
    fail_count=excluded.fail_count,lock_level=excluded.lock_level,lock_until=excluded.lock_until,updated_at=datetime('now')`)
    .bind(guardKey, fails, level, lockUntil).run();
  return { attemptsRemaining: retryAfter ? 0 : ADMIN_FAIL_LIMIT - fails, retryAfter };
}
async function clearAdminGuard(env, guardKey) {
  try { await env.DB.prepare("DELETE FROM admin_login_guard WHERE guard_key=?").bind(guardKey).run(); } catch (e) {}
}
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
  try { return await loginSchemaReady; } catch (e) { loginSchemaReady = null; throw e; }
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
      await env.DB.prepare(`CREATE TABLE IF NOT EXISTS customer_auth_audit (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        user_id INTEGER,
        mobile_last4 TEXT NOT NULL DEFAULT '',
        event TEXT NOT NULL CHECK (event IN ('wrong_password','account_not_found','rate_limited')),
        ip_hash TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_customer_auth_audit_created ON customer_auth_audit(created_at)").run();
    })();
  }
  try { return await customerLoginSchemaReady; } catch (e) { customerLoginSchemaReady = null; throw e; }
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
async function recordCustomerAuthFailure(env, request, event, mobile, userId) {
  // Diagnosis only: never store passwords or full mobile numbers.
  try {
    await ensureCustomerLoginSchema(env);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    await env.DB.prepare("INSERT INTO customer_auth_audit(user_id,mobile_last4,event,ip_hash) VALUES(?,?,?,?)")
      .bind(userId || null, normalizeMobile(mobile).slice(-4), event, await sha256Hex(ip)).run();
  } catch (e) { console.error("customer auth audit", e); }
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
  try { return await folderSchemaReady; } catch (e) { folderSchemaReady = null; throw e; }
}
async function folderList(env) {
  await ensureFolderSchema(env);
  const { results } = await env.DB.prepare(`SELECT c.id,c.name,COALESCE(c.section,'product') AS section,c.sort_order,
    SUM(CASE WHEN p.status='active' THEN 1 ELSE 0 END) AS total_count,
    SUM(CASE WHEN p.status='active' THEN 1 ELSE 0 END) AS product_count,
    (SELECT CASE WHEN length(p2.image_data)>900000 THEN '' ELSE p2.image_data END FROM products p2 WHERE p2.category=c.name AND p2.status='active'
      AND p2.image_data IS NOT NULL AND p2.image_data<>'' ORDER BY p2.id LIMIT 1) AS image_data,
    (SELECT p2.id FROM products p2 WHERE p2.category=c.name AND p2.status='active'
      AND p2.image_data IS NOT NULL AND p2.image_data<>'' ORDER BY p2.id LIMIT 1) AS image_product_id
    FROM categories c LEFT JOIN products p ON p.category=c.name
    GROUP BY c.id ORDER BY COALESCE(c.section,'product'),c.sort_order,c.name`).all();
  return results.map(r => ({ ...r,
    /* iphone-photo-speed-fix-2026-12-21: stream data: folder photos too */
    image_data: (String(r.image_data || "").startsWith("chunk:") || String(r.image_data || "").startsWith("data:image/"))
      ? "/api/products/" + r.image_product_id + "/media/0" : (r.image_data || ""),
    total_count: r.total_count || 0, product_count: r.product_count || 0 }));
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
        customer_address TEXT NOT NULL DEFAULT '',
        customer_message TEXT NOT NULL DEFAULT '',
        items_json TEXT NOT NULL DEFAULT '[]',
        total INTEGER NOT NULL DEFAULT 0,
        status TEXT NOT NULL DEFAULT 'pending',
        accepted_at TEXT,
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
      // Live DB predates address/message collection: add columns in place.
      try { await env.DB.prepare("ALTER TABLE orders ADD COLUMN customer_address TEXT NOT NULL DEFAULT ''").run(); } catch (e) { /* already exists */ }
      try { await env.DB.prepare("ALTER TABLE orders ADD COLUMN customer_message TEXT NOT NULL DEFAULT ''").run(); } catch (e) { /* already exists */ }
      // Order Accepted feature (2026-12-25): accepted_at + old orders stay Pending.
      try { await env.DB.prepare("ALTER TABLE orders ADD COLUMN accepted_at TEXT").run(); } catch (e) { /* already exists */ }
      try { await env.DB.prepare("UPDATE orders SET status='pending' WHERE status IS NULL OR status=''").run(); } catch (e) { /* best effort */ }
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_orders_created ON orders(created_at)").run();
      await env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_orders_user ON orders(user_id)").run();
    })();
  }
  try { return await ordersSchemaReady; } catch (e) { ordersSchemaReady = null; throw e; }
}

let cartSchemaReady = null;
async function ensureCartSchema(env) {
  if (!cartSchemaReady) {
    cartSchemaReady = (async () => {
      await env.DB.prepare(`CREATE TABLE IF NOT EXISTS user_carts (
        user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
        items_json TEXT NOT NULL DEFAULT '[]',
        updated_at TEXT NOT NULL DEFAULT (datetime('now'))
      )`).run();
    })();
  }
  try { return await cartSchemaReady; } catch (e) { cartSchemaReady = null; throw e; }
}
function normalizeCartItems(raw) {
  const wanted = new Map();
  for (const it of (Array.isArray(raw) ? raw : [])) {
    const id = Math.round(Number(it && it.id));
    const qty = Math.round(Number(it && it.qty) || 0);
    if (!Number.isFinite(id) || id <= 0 || qty <= 0) continue;
    wanted.set(id, Math.min(99, (wanted.get(id) || 0) + qty));
    if (wanted.size > 50) break;
  }
  return [...wanted.entries()].map(([id, qty]) => ({ id, qty }));
}
async function enrichedCart(env, items) {
  const clean = normalizeCartItems(items);
  if (!clean.length) return [];
  const ids = clean.map(x => x.id);
  const placeholders = ids.map(() => "?").join(",");
  const { results } = await env.DB.prepare(
    "SELECT * FROM products WHERE status='active' AND id IN (" + placeholders + ")").bind(...ids).all();
  const byId = new Map(results.map(r => [r.id, r]));
  const out = [];
  for (const x of clean) {
    const r = byId.get(x.id);
    if (!r || Number(r.stock || 0) <= 0) continue;
    const snap = orderSnapshotItem(r, Math.min(x.qty, Number(r.stock)));
    out.push({ ...snap, mrp: Number(r.mrp || 0), stock: Number(r.stock || 0), description: r.description || "" });
  }
  return out;
}
async function readUserCart(env, userId) {
  await ensureCartSchema(env);
  const row = await env.DB.prepare("SELECT items_json FROM user_carts WHERE user_id=?").bind(userId).first();
  let items = [];
  try { items = JSON.parse((row && row.items_json) || "[]"); } catch (e) { items = []; }
  return enrichedCart(env, items);
}
async function writeUserCart(env, userId, rawItems) {
  await ensureCartSchema(env);
  const enriched = await enrichedCart(env, rawItems);
  const stored = enriched.map(x => ({ id: x.id, qty: x.qty }));
  await env.DB.prepare(`INSERT INTO user_carts(user_id,items_json,updated_at) VALUES(?,?,datetime('now'))
    ON CONFLICT(user_id) DO UPDATE SET items_json=excluded.items_json, updated_at=datetime('now')`)
    .bind(userId, JSON.stringify(stored)).run();
  return enriched;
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
  if (image.startsWith("chunk:") || (image.startsWith("data:") && image.length > 300000)) {
    // Stream the main photo instead of snapshotting a chunk: ref or a
    // huge base64 blob into the permanent order record.
    const media = parseMedia(p);
    const idx = media.findIndex(m => m.type === "image");
    image = idx >= 0 ? mediaStreamUrl(p.id, idx, media[idx].src) : "";
  }
  return { id:p.id, name:p.name, sku: skuMatch ? skuMatch[1].trim() : ("A1-" + p.id),
    category:p.category, section:(p.section === "decoration" ? "decoration" : "product"),
    price:Number(p.price || 0), qty, image_data:image };
}
function publicOrder(row) {
  let items = [];
  try { items = JSON.parse(row.items_json || "[]"); } catch (e) { items = []; }
  return { code:row.code, customer_name:row.customer_name, customer_mobile:row.customer_mobile,
    customer_address:row.customer_address || "", customer_message:row.customer_message || "",
    items, total:Number(row.total || 0),
    status:(String(row.status || "pending").toLowerCase() === "accepted" ? "accepted" : "pending"),
    accepted_at:row.accepted_at || null, created_at:row.created_at };
}

async function handleApi(request, env, url, ctx) {
  const path = url.pathname.length > 1 ? url.pathname.replace(/\/+$/, "") : url.pathname;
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
    const results = section ? all.filter(c => c.section === section && c.product_count > 0)
      : all.filter(c => c.product_count > 0); /* public list: live folders only (admin uses /api/admin/folders) */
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
    if (q) { sql += " AND (name LIKE ? ESCAPE '\\' OR category LIKE ? ESCAPE '\\' OR description LIKE ? ESCAPE '\\')"; const like = "%" + q.replace(/[\\%_]/g, "\\$&") + "%"; binds.push(like,like,like); }
    sql += " ORDER BY category ASC, name ASC LIMIT 500";
    const { results } = await env.DB.prepare(sql).bind(...binds).all();
    return json({ ok:true, products: results.map(r => productListRow(r)) }, 200, 60);
  }

  if (path === "/api/auth/config" && request.method === "GET") {
    return json({ ok:true, google_client_id: GOOGLE_CLIENT_ID });
  }
  if (path === "/api/auth/email-otp/request" && request.method === "POST") {
    const origin = request.headers.get("origin") || "";
    if (origin && !isAllowedOrigin(origin)) return json({ok:false,error:"This sign-in is not allowed from this site."},403);
    const body = await readJson(request, 4096); if (!body) return json({ok:false,error:"Invalid request"},400);
    const name = cleanText(body.name, 80);
    const email = normalizeEmail(body.email);
    if (!validEmail(email)) return json({ok:false,error:"Please enter a valid email address."},400);
    await ensureEmailOtpSchema(env);
    const existing = await env.DB.prepare("SELECT id,role FROM users WHERE lower(email)=? ORDER BY id ASC").bind(email).first();
    if (existing && existing.role === "admin")
      return json({ok:false,error:"This email belongs to a store account. Please use the admin sign-in."},403);
    const result = await createEmailOtpChallenge(env, request, name, email, "", ctx);
    if (!result.ok) return json({ok:false,code:result.code,error:result.error,retry_after:result.retry_after||undefined}, result.status || 400);
    return json({ ok:true, code:"OTP_SENDING", sending:true, email, retry_after:result.retry_after, expires_in:result.expires_in,
      message:"Sending a 6-digit OTP to your email." });
  }
  if (path === "/api/auth/email-otp/status" && request.method === "GET") {
    const email = normalizeEmail(url.searchParams.get("email") || "");
    if (!validEmail(email)) return json({ok:false,error:"Please enter a valid email address."},400);
    await ensureEmailOtpSchema(env);
    const row = await env.DB.prepare("SELECT send_status,last_sent_at,expires_at FROM email_otps WHERE email=?").bind(email).first();
    if (!row) return json({ ok:true, send_status:"none" });
    const nowS = Math.floor(Date.now() / 1000);
    return json({ ok:true, send_status:String(row.send_status || "sent"),
      retry_after:Math.max(0, EMAIL_OTP_RESEND_SECONDS - (nowS - Number(row.last_sent_at || 0))),
      expires_in:Math.max(0, Number(row.expires_at || 0) - nowS) });
  }
  if (path === "/api/auth/email-otp/verify" && request.method === "POST") {
    const origin = request.headers.get("origin") || "";
    if (origin && !isAllowedOrigin(origin)) return json({ok:false,error:"This sign-in is not allowed from this site."},403);
    const body = await readJson(request, 4096); if (!body) return json({ok:false,error:"Invalid request"},400);
    const email = normalizeEmail(body.email);
    const otp = String(body.otp ?? "").trim();
    if (!validEmail(email)) return json({ok:false,error:"Please enter a valid email address."},400);
    if (!/^\d{6}$/.test(otp)) return json({ok:false,error:"Please enter the 6-digit OTP."},400);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    if (!(await checkRate(env, await sha256Hex("email-otp-verify:" + ip + ":" + email), 20, 900)))
      return json({ok:false,error:"Too many OTP attempts. Try again after 15 minutes."},429);
    await ensureEmailOtpSchema(env);
    const challenge = await env.DB.prepare("SELECT * FROM email_otps WHERE email=?").bind(email).first();
    const now = Math.floor(Date.now() / 1000);
    if (!challenge || Number(challenge.expires_at) <= now) {
      if (challenge) await env.DB.prepare("DELETE FROM email_otps WHERE email=?").bind(email).run();
      return json({ok:false,code:"OTP_EXPIRED",error:"This OTP has expired. Please ask for a new OTP."},401);
    }
    if (Number(challenge.attempts || 0) >= EMAIL_OTP_MAX_ATTEMPTS) {
      await env.DB.prepare("DELETE FROM email_otps WHERE email=?").bind(email).run();
      return json({ok:false,code:"OTP_TOO_MANY_ATTEMPTS",error:"Too many wrong OTP attempts. Please ask for a new OTP."},429);
    }
    const candidateHash = await emailOtpHash(env, email, otp);
    if (!timingSafeEqual(candidateHash, String(challenge.otp_hash || ""))) {
      const attempts = Number(challenge.attempts || 0) + 1;
      if (attempts >= EMAIL_OTP_MAX_ATTEMPTS)
        await env.DB.prepare("DELETE FROM email_otps WHERE email=?").bind(email).run();
      else
        await env.DB.prepare("UPDATE email_otps SET attempts=? WHERE email=?").bind(attempts, email).run();
      return json({ok:false,code:"OTP_INVALID",error:"Incorrect OTP. Please check your email and try again.",
        attempts_remaining:Math.max(0, EMAIL_OTP_MAX_ATTEMPTS - attempts)},401);
    }
    let customer = await env.DB.prepare("SELECT * FROM users WHERE lower(email)=? ORDER BY id ASC").bind(email).first();
    if (customer && customer.role === "admin")
      return json({ok:false,error:"This email belongs to a store account. Please use the admin sign-in."},403);
    const googleSub = String(challenge.google_sub || "");
    let identity = null;
    if (googleSub) {
      identity = await env.DB.prepare("SELECT * FROM auth_identities WHERE provider='google' AND provider_sub=?").bind(googleSub).first();
      if (identity && customer && Number(identity.user_id) !== Number(customer.id))
        return json({ok:false,code:"GOOGLE_LINKED_ELSEWHERE",error:"This Google account is already linked to another A1 account."},409);
      if (identity && !customer) {
        customer = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(identity.user_id).first();
        if (!customer || customer.role !== "customer")
          return json({ok:false,error:"Google sign-in is for customers only. Please use the admin sign-in."},403);
      }
    }
    let created = false;
    const suppliedName = cleanText(body.name, 80);
    const suppliedMobile = normalizeMobile(body.mobile || body.customer_mobile);
    const needsName = !customer && suppliedName.length < 2;
    const needsMobile = (!customer || !validMobile(normalizeMobile(customer.mobile))) && !validMobile(suppliedMobile);
    let mobileError = "";
    if (!needsMobile && validMobile(suppliedMobile) && (!customer || !validMobile(normalizeMobile(customer.mobile)))) {
      if (await mobileOwner(env, suppliedMobile, customer && customer.id)) mobileError = MOBILE_IN_USE_ERROR;
    }
    if (needsName || needsMobile || mobileError) {
      // OTP is correct; ask name (new account) and/or WhatsApp mobile next.
      const completionToken = randomToken() + randomToken();
      const completionHash = await sha256Hex(email + ":complete:" + completionToken + ":" + String(env.OTP_SENDER_SECRET || ""));
      await env.DB.prepare("UPDATE email_otps SET verified_at=?,completion_hash=?,expires_at=?,attempts=0 WHERE email=?")
        .bind(now, completionHash, now + 600, email).run();
      return json({ ok:true, code:"NAME_REQUIRED", email,
        needs_name: needsName, needs_mobile: needsMobile || !!mobileError,
        suggested_name: customer ? cleanText(customer.name, 80) : cleanText(challenge.name, 80),
        mobile_error: mobileError || undefined,
        completion_token: completionToken,
        message: mobileError || "OTP verified. Please add your details to finish." });
    }
    if (!customer) {
      const randomPw = randomToken() + randomToken();
      const { hash, salt } = await hashPassword(randomPw);
      const inserted = await env.DB.prepare(
        "INSERT INTO users(name,mobile,password_hash,password_salt,role,email,password_set) VALUES(?,?,?,?,'customer',?,0) RETURNING id")
        .bind(suppliedName, suppliedMobile, hash, salt, email).first();
      customer = await googleUserRow(env, inserted.id);
      created = true;
    } else {
      if (validMobile(suppliedMobile) && !validMobile(normalizeMobile(customer.mobile)))
        await env.DB.prepare("UPDATE users SET email=?,mobile=? WHERE id=?").bind(email, suppliedMobile, customer.id).run();
      else
        await env.DB.prepare("UPDATE users SET email=? WHERE id=?").bind(email, customer.id).run();
      customer = await googleUserRow(env, customer.id);
    }
    if (googleSub) {
      if (identity) {
        await env.DB.prepare("UPDATE auth_identities SET email=?,email_verified=1,last_login_at=datetime('now') WHERE provider='google' AND provider_sub=?")
          .bind(email, googleSub).run();
      } else {
        await env.DB.prepare("INSERT INTO auth_identities(provider,provider_sub,user_id,email,email_verified,last_login_at) VALUES('google',?,?,?,?,datetime('now'))")
          .bind(googleSub, customer.id, email, 1).run();
      }
      customer = await googleUserRow(env, customer.id);
    }
    await env.DB.prepare("DELETE FROM email_otps WHERE email=?").bind(email).run();
    await recordCustomerLogin(env, customer, created ? "register" : "login");
    const token = await createSession(env, customer.id, SESSION_DAYS.customer);
    return json({ ok:true, token, user: publicUser(customer) }, created ? 201 : 200);
  }

  if (path === "/api/auth/email-otp/complete" && request.method === "POST") {
    const origin = request.headers.get("origin") || "";
    if (origin && !isAllowedOrigin(origin)) return json({ok:false,error:"This sign-in is not allowed from this site."},403);
    const body = await readJson(request, 4096); if (!body) return json({ok:false,error:"Invalid request"},400);
    const email = normalizeEmail(body.email);
    const name = cleanText(body.name, 80);
    const mobile = normalizeMobile(body.mobile || body.customer_mobile);
    const completionToken = String(body.completion_token ?? "");
    if (!validEmail(email)) return json({ok:false,error:"Please enter a valid email address."},400);
    if (!completionToken) return json({ok:false,code:"OTP_EXPIRED",error:"This OTP has expired. Please ask for a new OTP."},401);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    if (!(await checkRate(env, await sha256Hex("email-otp-complete:" + ip + ":" + email), 20, 900)))
      return json({ok:false,error:"Too many attempts. Try again after 15 minutes."},429);
    await ensureEmailOtpSchema(env);
    const challenge = await env.DB.prepare("SELECT * FROM email_otps WHERE email=?").bind(email).first();
    const now = Math.floor(Date.now() / 1000);
    const candidateHash = await sha256Hex(email + ":complete:" + completionToken + ":" + String(env.OTP_SENDER_SECRET || ""));
    if (!challenge || !Number(challenge.verified_at) || Number(challenge.expires_at) <= now ||
        !timingSafeEqual(candidateHash, String(challenge.completion_hash || ""))) {
      return json({ok:false,code:"OTP_EXPIRED",error:"This OTP has expired. Please ask for a new OTP."},401);
    }
    let customer = await env.DB.prepare("SELECT * FROM users WHERE lower(email)=? ORDER BY id ASC").bind(email).first();
    if (customer && customer.role === "admin")
      return json({ok:false,error:"This email belongs to a store account. Please use the admin sign-in."},403);
    const googleSub = String(challenge.google_sub || "");
    let identity = null;
    if (googleSub) {
      identity = await env.DB.prepare("SELECT * FROM auth_identities WHERE provider='google' AND provider_sub=?").bind(googleSub).first();
      if (identity && customer && Number(identity.user_id) !== Number(customer.id))
        return json({ok:false,code:"GOOGLE_LINKED_ELSEWHERE",error:"This Google account is already linked to another A1 account."},409);
      if (identity && !customer) {
        customer = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(identity.user_id).first();
        if (!customer || customer.role !== "customer")
          return json({ok:false,error:"Google sign-in is for customers only. Please use the admin sign-in."},403);
      }
    }
    const needsMobile = !customer || !validMobile(normalizeMobile(customer.mobile));
    if (!customer && name.length < 2) return json({ok:false,error:"Please enter your name."},400);
    if (needsMobile && !validMobile(mobile))
      return json({ok:false,code:"MOBILE_REQUIRED",error:"Please enter a valid 10-digit WhatsApp mobile number."},400);
    if (needsMobile && await mobileOwner(env, mobile, customer && customer.id))
      return json({ok:false,code:"MOBILE_IN_USE",error:MOBILE_IN_USE_ERROR},409);
    let created = false;
    if (!customer) {
      const randomPw = randomToken() + randomToken();
      const { hash, salt } = await hashPassword(randomPw);
      const inserted = await env.DB.prepare(
        "INSERT INTO users(name,mobile,password_hash,password_salt,role,email,password_set) VALUES(?,?,?,?,'customer',?,0) RETURNING id")
        .bind(name, mobile, hash, salt, email).first();
      customer = await googleUserRow(env, inserted.id);
      created = true;
    } else {
      if (needsMobile)
        await env.DB.prepare("UPDATE users SET email=?,mobile=? WHERE id=?").bind(email, mobile, customer.id).run();
      customer = await googleUserRow(env, customer.id);
    }
    if (googleSub) {
      if (identity) {
        await env.DB.prepare("UPDATE auth_identities SET email=?,email_verified=1,last_login_at=datetime('now') WHERE provider='google' AND provider_sub=?")
          .bind(email, googleSub).run();
      } else {
        await env.DB.prepare("INSERT INTO auth_identities(provider,provider_sub,user_id,email,email_verified,last_login_at) VALUES('google',?,?,?,?,datetime('now'))")
          .bind(googleSub, customer.id, email, 1).run();
      }
      customer = await googleUserRow(env, customer.id);
    }
    await env.DB.prepare("DELETE FROM email_otps WHERE email=?").bind(email).run();
    await recordCustomerLogin(env, customer, created ? "register" : "login");
    const token = await createSession(env, customer.id, SESSION_DAYS.customer);
    return json({ ok:true, token, user: publicUser(customer) }, created ? 201 : 200);
  }
  if ((path === "/api/auth/google" || path === "/api/auth/google/link") && request.method === "POST") {
    const origin = request.headers.get("origin") || "";
    if (origin && !isAllowedOrigin(origin)) return json({ok:false,error:"This sign-in is not allowed from this site."},403);
    const body = await readJson(request, 16384); if (!body) return json({ok:false,error:"Invalid request"},400);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const [rateOk, claims] = await Promise.all([
      sha256Hex("google:" + ip).then(k => checkRate(env, k, 30, 900)),
      verifyGoogleIdToken(String(body.credential || "")).catch(() => null),
      ensureEmailOtpSchema(env)
    ]);
    if (!rateOk)
      return json({ok:false,error:"Too many sign-in attempts. Try again after 15 minutes."},429);
    if (!claims) return json({ok:false,code:"GOOGLE_INVALID",error:"Google sign-in could not be verified. Please try again or sign in with email OTP."},401);
    const sub = String(claims.sub);
    const email = normalizeEmail(claims.email);
    const gName = cleanText(claims.name || "", 80) || "Customer";
    const [identity, existingByEmail] = await Promise.all([
      env.DB.prepare("SELECT * FROM auth_identities WHERE provider='google' AND provider_sub=?").bind(sub).first(),
      env.DB.prepare("SELECT id,role FROM users WHERE lower(email)=? ORDER BY id ASC").bind(email).first()
    ]);
    // Link flow: already signed-in customer connecting Google
    if (path === "/api/auth/google/link") {
      const me = await currentUser(request, env);
      if (!me) return json({ok:false,error:"Please sign in first."},401);
      if (me.role !== "customer") return json({ok:false,error:"Google sign-in is for customers only."},403);
      if (identity && identity.user_id !== me.id)
        return json({ok:false,code:"GOOGLE_LINKED_ELSEWHERE",error:"This Google account is already linked to another A1 account."},409);
      if (!identity) {
        await env.DB.prepare("INSERT INTO auth_identities(provider,provider_sub,user_id,email,email_verified,last_login_at) VALUES('google',?,?,?,?,datetime('now'))")
          .bind(sub, me.id, email, 1).run();
      }
      await env.DB.prepare("UPDATE users SET email=? WHERE id=? AND (email IS NULL OR email='')").bind(email, me.id).run();
      const linked = await googleUserRow(env, me.id);
      return json({ ok:true, user: publicUser(linked) });
    }
    // Google proves the email; Rudra's flow still requires the email OTP
    // before any customer session/account is created.
    if (identity) {
      const linkedUser = await googleUserRow(env, identity.user_id);
      if (!linkedUser || linkedUser.role !== "customer")
        return json({ok:false,error:"Google sign-in is for customers only. Please use the admin sign-in."},403);
    }
    if (existingByEmail && existingByEmail.role === "admin")
      return json({ok:false,error:"This email belongs to a store account. Please use the admin sign-in."},403);
    const result = await createEmailOtpChallenge(env, request, gName, email, sub, ctx);
    if (!result.ok) return json({ok:false,code:result.code,error:result.error,retry_after:result.retry_after||undefined}, result.status || 400);
    return json({ ok:true, code:"OTP_REQUIRED", sending:true, email, google_name:gName,
      retry_after:result.retry_after, expires_in:result.expires_in,
      message:"Sending a 6-digit OTP to your Gmail." });
  }
  if ((path === "/api/auth/mobile-check" || path === "/api/auth/signup") && request.method === "POST") {
    return json({ok:false,code:"EMAIL_OTP_ONLY",
      error:"Mobile number sign-up is closed. Please sign in with email OTP or Continue with Google."},410);
  }
  if (path === "/api/auth/login" && request.method === "POST") {
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const identifierRaw = cleanText(body.identifier || body.mobile || body.username, 80);
    const password = String(body.password ?? "");
    const isAdminContext = body.context === "admin";
    if (!isAdminContext) return json({ok:false,code:"EMAIL_OTP_ONLY",
      error:"Customer password sign-in is closed. Please sign in with email OTP or Continue with Google."},410);
    if (!identifierRaw || !password) return json({ok:false,error:"Enter the admin username and password."},400);
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const rateKey = await sha256Hex(ip + ":" + identifierRaw.toLowerCase());
    if (!isAdminContext && !(await checkLoginRate(env, rateKey))) { await recordCustomerAuthFailure(env, request, "rate_limited", identifierRaw, null); return json({ok:false,error:"Too many login attempts. Try again after 15 minutes."},429); }
    let guardKey = "";
    if (isAdminContext) {
      guardKey = await sha256Hex("admin-guard:" + ip + ":" + identifierRaw.toLowerCase());
      const remaining = await adminLockRemaining(env, guardKey);
      if (remaining > 0) return json({ok:false,code:"ADMIN_PAUSED",retry_after:remaining,
        error:"Too many wrong attempts. Please wait " + remaining + " seconds, then try again. / Bahut baar galat password dala gaya. " + remaining + " second ruk kar phir try karein."},429);
    }
    const mobile = normalizeMobile(identifierRaw);
    let user = await env.DB.prepare("SELECT * FROM users WHERE lower(username)=lower(?)").bind(identifierRaw).first();
    const failAdmin = async () => {
      const g = await recordAdminFailure(env, guardKey);
      await auditAdmin(env, request, g.retryAfter ? "lockout" : "fail", identifierRaw, user && user.role === "admin" ? user.id : null);
      if (g.retryAfter) return json({ok:false,code:"ADMIN_PAUSED",retry_after:g.retryAfter,
        error:"Too many wrong attempts. Please wait " + g.retryAfter + " seconds, then try again. / Bahut baar galat password dala gaya. " + g.retryAfter + " second ruk kar phir try karein."},429);
      return json({ok:false,code:"ADMIN_INVALID",attempts_remaining:g.attemptsRemaining,
        error:"Incorrect username or password." + (g.attemptsRemaining <= 2 ? " " + g.attemptsRemaining + " attempt" + (g.attemptsRemaining === 1 ? "" : "s") + " left before a short pause." : "")},401);
    };
    if (!user) {
      if (isAdminContext) { await hashPassword(password, "AAAAAAAAAAAAAAAAAAAAAA=="); return failAdmin(); }
      if (validMobile(mobile)) { await recordCustomerAuthFailure(env, request, "account_not_found", mobile, null); return json({ok:false,code:"ACCOUNT_NOT_FOUND",error:"No account exists for this mobile number yet. Please create an account first."},404); }
      return json({ok:false,error:"Invalid mobile/username or password"},401);
    }
    const { hash } = await hashPassword(password, user.password_salt);
    const passwordOk = timingSafeEqual(hash, user.password_hash);
    if (isAdminContext && (user.role !== "admin" || !passwordOk)) return failAdmin();
    if (!passwordOk) { await recordCustomerAuthFailure(env, request, "wrong_password", user.mobile || mobile, user.id); return json({ok:false,error:"Invalid mobile/username or password"},401); }
    await clearLoginRate(env, rateKey);
    if (isAdminContext) { await clearAdminGuard(env, guardKey); await auditAdmin(env, request, "success", identifierRaw, user.id); }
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
    if (!(await checkRate(env, "pwcheck:" + user.id, 12, 900))) return json({ok:false,error:"Too many attempts. Try again after 15 minutes."},429);
    const password = String(body.password ?? "");
    await ensureGoogleSchema(env);
    const full = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(user.id).first();
    if (Number(full.password_set == null ? 1 : full.password_set) === 1) {
      const { hash } = await hashPassword(password, full.password_salt);
      if (!timingSafeEqual(hash, full.password_hash)) return json({ok:false,error:"Password is incorrect."},401);
    } else if (String(body.confirm ?? "") !== "DELETE") {
      return json({ok:false,error:"Please type DELETE to confirm."},401);
    }
    await ensureOrdersSchema(env);
    await ensureCartSchema(env);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM orders WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM sessions WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM auth_identities WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM user_carts WHERE user_id=?").bind(user.id),
      env.DB.prepare("DELETE FROM users WHERE id=? AND role='customer'").bind(user.id)
    ]);
    return json({ok:true,deleted:true});
  }
  if (path === "/api/auth/me/mobile" && (request.method === "PUT" || request.method === "POST")) {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Not logged in"},401);
    if (user.role !== "customer") return json({ok:false,error:"Only customers can update a WhatsApp mobile number here."},403);
    const body = await readJson(request, 4096); if (!body) return json({ok:false,error:"Invalid request"},400);
    const mobile = normalizeMobile(body.mobile || body.customer_mobile);
    if (!validMobile(mobile)) return json({ok:false,error:"Please enter a valid 10-digit WhatsApp mobile number."},400);
    if (!(await checkRate(env, "mobile-update:" + user.id, 20, 900)))
      return json({ok:false,error:"Too many updates. Please wait a few minutes and try again."},429);
    if (await mobileOwner(env, mobile, user.id))
      return json({ok:false,code:"MOBILE_IN_USE",error:MOBILE_IN_USE_ERROR},409);
    try {
      await env.DB.prepare("UPDATE users SET mobile=? WHERE id=? AND role='customer'").bind(mobile, user.id).run();
    } catch (e) {
      return json({ok:false,code:"MOBILE_IN_USE",error:MOBILE_IN_USE_ERROR},409);
    }
    const updated = await googleUserRow(env, user.id);
    return json({ ok:true, user: publicUser(updated || { ...user, mobile }) });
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
    if (user.role !== "admin") return json({ok:false,code:"EMAIL_OTP_ONLY",error:"Customer accounts sign in with email OTP, so there is no customer password to change."},403);
    if (Number(user.is_developer || 0) === 1) return json({ok:false,code:"DEVELOPER_PASSWORD_LOCKED",error:"The developer password cannot be changed from the admin panel."},403);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    if (!(await checkRate(env, "pwcheck:" + user.id, 12, 900))) return json({ok:false,error:"Too many attempts. Try again after 15 minutes."},429);
    const current = String(body.current_password ?? "");
    const next = String(body.new_password ?? "");
    if (next.length < 6 || next.length > 128) return json({ok:false,error:"New password must be at least 6 characters"},400);
    await ensureGoogleSchema(env);
    const full = await env.DB.prepare("SELECT * FROM users WHERE id=?").bind(user.id).first();
    if (Number(full.password_set == null ? 1 : full.password_set) === 1) {
      const { hash } = await hashPassword(current, full.password_salt);
      if (!timingSafeEqual(hash, full.password_hash)) return json({ok:false,error:"Current password is wrong"},401);
    }
    const fresh = await hashPassword(next);
    await env.DB.prepare("UPDATE users SET password_hash=?,password_salt=?,password_set=1 WHERE id=?").bind(fresh.hash,fresh.salt,user.id).run();
    await env.DB.prepare("DELETE FROM sessions WHERE user_id=?").bind(user.id).run();
    const token = await createSession(env, user.id, user.role === "admin" ? SESSION_DAYS.admin : SESSION_DAYS.customer);
    return json({ok:true,token,user:publicUser(user)});
  }



  if (path === "/api/cart" && (request.method === "GET" || request.method === "PUT")) {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Please sign in to see your cart."},401);
    if (request.method === "GET") {
      const items = await readUserCart(env, user.id);
      return json({ ok:true, items });
    }
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    if (!(await checkRate(env, "cart:" + user.id, 120, 900))) return json({ok:false,error:"Too many cart updates. Please wait a few minutes."},429);
    const items = await writeUserCart(env, user.id, body.items);
    return json({ ok:true, items });
  }
  if (path === "/api/orders" && request.method === "POST") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Please sign in to place your order."},401);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    const bodyMobile = normalizeMobile(body.customer_mobile || body.mobile);
    const orderMobile = validMobile(bodyMobile) ? bodyMobile : normalizeMobile(user.mobile);
    if (!validMobile(orderMobile)) return json({ok:false,code:"MOBILE_REQUIRED",error:"Please add your WhatsApp mobile number for this order."},400);
    if (validMobile(bodyMobile) && bodyMobile !== normalizeMobile(user.mobile)) {
      // Order-contact mobile only; it is never an account credential.
      try { await env.DB.prepare("UPDATE users SET mobile=? WHERE id=? AND role='customer'").bind(bodyMobile, user.id).run(); }
      catch (e) { /* number belongs to another legacy account: keep it on this order only */ }
    }
    if (!(await checkRate(env, "order:" + user.id, 30, 900))) return json({ok:false,error:"Too many orders in a short time. Please wait a few minutes and try again."},429);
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
    const details = orderDetailsFrom(body);
    await ensureOrdersSchema(env);
    let code = null;
    for (let attempt = 0; attempt < 5 && !code; attempt++) {
      const candidate = newOrderCode();
      try {
        await env.DB.prepare(`INSERT INTO orders(code,user_id,customer_name,customer_mobile,customer_address,customer_message,items_json,total)
          VALUES(?,?,?,?,?,?,?,?)`).bind(candidate, user.id, cleanText(user.name,80),
          orderMobile, details.address, details.message,
          JSON.stringify(items), total).run();
        code = candidate;
      } catch (e) { if (attempt === 4) throw e; }
    }
    return json({ ok:true, code, order_url:"https://aonegiftsanddecor.pages.dev/order?code=" + code, total, items,
      status:"pending", accepted_at:null,
      customer_mobile:orderMobile, customer_address:details.address, customer_message:details.message }, 201);
  }
  if (path === "/api/my-orders" && request.method === "GET") {
    // Customer Order section: only the signed-in account's own orders.
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Please sign in to see your orders."},401);
    await ensureOrdersSchema(env);
    const { results } = await env.DB.prepare(
      "SELECT * FROM orders WHERE user_id=? ORDER BY id DESC LIMIT 50").bind(user.id).all();
    return json({ ok:true, orders: results.map(publicOrder) });
  }
  const acceptMatch = path.match(/^\/api\/orders\/([A-Za-z0-9-]{6,40})\/accept$/);
  if (acceptMatch && request.method === "POST") {
    // Shop-owner only: the WhatsApp order link is prepared on the
    // customer's phone, so the link alone must never accept an order.
    // A customer session gets 403; no session gets 401 so the order
    // page can send the owner through admin login and then finish.
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,code:"ADMIN_LOGIN_REQUIRED",error:"Shop owner login is required to accept this order."},401);
    if (user.role !== "admin") return json({ok:false,error:"Only the shop owner can accept this order."},403);
    if (!(await checkRate(env, "order-accept:" + user.id, 120, 900)))
      return json({ok:false,error:"Too many requests. Please wait a few minutes and try again."},429);
    await ensureOrdersSchema(env);
    const code = acceptMatch[1].toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM orders WHERE code=?").bind(code).first();
    if (!row) return json({ok:false,error:"Order not found"},404);
    // Idempotent: accepting an already-accepted order changes nothing
    // and keeps the first accepted_at time.
    await env.DB.prepare(
      "UPDATE orders SET status='accepted', accepted_at=COALESCE(accepted_at, datetime('now')) WHERE code=?")
      .bind(code).run();
    const updated = await env.DB.prepare("SELECT * FROM orders WHERE code=?").bind(code).first();
    return json({ ok:true, order: publicOrder(updated) });
  }
  const orderMatch = path.match(/^\/api\/orders\/([A-Za-z0-9-]{6,40})$/);
  if (orderMatch && request.method === "GET") {
    // Order links are permanent and show customer details, so cap
    // code-guessing from one IP (generous: sir opens many real links).
    const orderIp = request.headers.get("cf-connecting-ip") || "unknown";
    if (!(await checkRate(env, await sha256Hex("order-view:" + orderIp), 120, 900)))
      return json({ok:false,error:"Too many requests. Try again after 15 minutes."},429);
    await ensureOrdersSchema(env);
    const code = orderMatch[1].toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM orders WHERE code=?").bind(code).first();
    if (!row) return json({ok:false,error:"Order not found"},404);
    return json({ ok:true, order: publicOrder(row) });
  }
  // Checkout edits address/message after the order link is prepared:
  // update the SAME order (owner only) so the link never goes stale
  // and no duplicate orders pile up in admin.
  if (orderMatch && request.method === "PATCH") {
    const user = await currentUser(request, env);
    if (!user) return json({ok:false,error:"Please sign in to update your order."},401);
    const body = await readJson(request); if (!body) return json({ok:false,error:"Invalid request"},400);
    if (!(await checkRate(env, "order-update:" + user.id, 60, 900))) return json({ok:false,error:"Too many updates. Please wait a few minutes and try again."},429);
    await ensureOrdersSchema(env);
    const code = orderMatch[1].toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM orders WHERE code=?").bind(code).first();
    if (!row) return json({ok:false,error:"Order not found"},404);
    if (Number(row.user_id) !== Number(user.id) && user.role !== "admin")
      return json({ok:false,error:"This order belongs to another account."},403);
    const details = orderDetailsFrom(body);
    const patchMobile = normalizeMobile(body.customer_mobile || body.mobile);
    const orderMobile = validMobile(patchMobile) ? patchMobile : normalizeMobile(row.customer_mobile);
    if (!validMobile(orderMobile)) return json({ok:false,code:"MOBILE_REQUIRED",error:"Please add your WhatsApp mobile number for this order."},400);
    await env.DB.prepare("UPDATE orders SET customer_mobile=?,customer_address=?,customer_message=? WHERE code=?")
      .bind(orderMobile, details.address, details.message, code).run();
    if (validMobile(patchMobile) && Number(row.user_id) === Number(user.id)) {
      try { await env.DB.prepare("UPDATE users SET mobile=? WHERE id=? AND role='customer'").bind(patchMobile, user.id).run(); } catch (e) {}
    }
    return json({ ok:true, code, customer_mobile:orderMobile, customer_address:details.address, customer_message:details.message });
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
      const del = await env.DB.prepare("DELETE FROM orders WHERE code=?").bind(adminOrderDelete[1].toUpperCase()).run();
      if (!del.meta || del.meta.changes === 0) return json({ok:false,error:"Order not found"},404);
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
      const declaredLen = Number(request.headers.get("content-length") || 0);
      if (declaredLen > 16000000) return json({ok:false,code:"PAYLOAD_TOO_LARGE",error:"Upload is too large (" + (declaredLen/1048576).toFixed(1) + " MB). Remove one photo/video or use a shorter video, then save again."},413);
      const body = await readJson(request, 16000000); if (!body) return json({ok:false,code:"BAD_JSON",error:"The save request could not be read (it may have been cut off while uploading). Your product was not saved - please tap Save again."},400);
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
      const videoThumb = (media.find(m => m && m.type === "video" && typeof m.thumb === "string" && m.thumb.startsWith("data:image/")) || {}).thumb || "";
      media = media.filter(m => m && typeof m.src === "string" && m.src && (m.type === "image" || m.type === "video"))
        .map(m => ({ type:m.type, src:String(m.src) }));
      if (videoThumb && !media.some(m => m.type === "image")) {
        media.unshift({ type:"image", src:videoThumb });
        if (media.length > 10) media.length = 10;
      }
      // Editor sends back the streaming URL for an unchanged video:
      // resolve it to the stored (chunked) media instead of rejecting it.
      let previousMedia = [];
      if (productMatch) {
        const cur = await env.DB.prepare("SELECT media_json,image_data FROM products WHERE id=?").bind(Number(productMatch[1])).first();
        if (!cur) return json({ok:false,error:"Product not found"},404);
        const curMedia = cur ? parseMedia(cur) : [];
        previousMedia = curMedia;
        media = media.map(m => {
          const mm = m.src.match(/^\/api\/products\/(\d+)\/media\/(\d+)(\?.*)?$/);
          if (mm && Number(mm[1]) === Number(productMatch[1]) && curMedia[Number(mm[2])]) return curMedia[Number(mm[2])];
          return m;
        });
      }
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
          if (!(/^(data:image\/(jpeg|jpg|png|webp);base64,[A-Za-z0-9+/]+={0,2}|\/products\/[A-Za-z0-9._\/-]+\.(jpg|jpeg|png|webp)|\/api\/products\/\d+\/media\/\d+(\?[^\s]*)?|chunk:[A-Za-z0-9_-]+:image\/(jpeg|png|webp)(:\d+)?|https:\/\/[A-Za-z0-9._~:\/?#\[\]@!$&'()*+,;=%-]+)$/.test(m.src))) return json({ok:false,error:"Only JPG, PNG or WebP product images are allowed"},400);
          if (m.src.length > 850000) return json({ok:false,error:"A photo is too large after compression. Please choose a smaller photo."},413);
        } else {
          if (!(/^(data:video\/(mp4|webm|quicktime);base64,[A-Za-z0-9+/]+={0,2}|chunk:[A-Za-z0-9_-]+:video\/(mp4|webm|quicktime)(:\d+)?|https:\/\/[A-Za-z0-9._~:\/?#\[\]@!$&'()*+,;=%-]+\.(mp4|webm|mov)(\?[^\s]*)?)$/i.test(m.src))) return json({ok:false,error:"Only MP4, WebM or MOV product videos are allowed"},400);
          if (m.src.length > 8500000) return json({ok:false,error:"Video is too large after compression. Videos up to any size are accepted in the admin and compressed automatically - please add it again from the admin, or use a shorter video."},413);
        }
      }
      if (mediaTotal > 14000000) return json({ok:false,code:"PAYLOAD_TOO_LARGE",error:"Photos and videos together are too large (" + (mediaTotal/1048576).toFixed(1) + " MB after compression). Remove one item or use a shorter video."},413);
      // Idempotent create: claim the key BEFORE storing chunks/inserting,
      // so a concurrent retry (client timed out, server still saving)
      // cannot also insert a duplicate product. In-flight claim -> 503,
      // which clients retry with the same key; a claim older than
      // 10 minutes is treated as crashed and reclaimed.
      const idemKey = cleanText(body.client_request_id, 80);
      let idemClaimed = false;
      if (request.method === "POST" && idemKey) {
        for (let claimTry = 0; claimTry < 2 && !idemClaimed; claimTry++) {
          const claim = await env.DB.prepare("INSERT OR IGNORE INTO idempotency_keys(key,product_id) VALUES(?,NULL)").bind(idemKey).run();
          if (claim.meta && claim.meta.changes) { idemClaimed = true; break; }
          const seen = await env.DB.prepare("SELECT product_id,created_at FROM idempotency_keys WHERE key=?").bind(idemKey).first();
          if (seen && seen.product_id) {
            const existing = await env.DB.prepare("SELECT * FROM products WHERE id=?").bind(seen.product_id).first();
            if (existing) return json({ok:true,product:productRow(existing,true),duplicate:true},200);
            await env.DB.prepare("DELETE FROM idempotency_keys WHERE key=?").bind(idemKey).run();
            continue; // product was deleted since; reclaim and create fresh
          }
          const claimedAt = seen ? Date.parse(String(seen.created_at || "").replace(" ", "T") + "Z") : 0;
          if (claimedAt && Date.now() - claimedAt > 600000) {
            await env.DB.prepare("DELETE FROM idempotency_keys WHERE key=? AND product_id IS NULL").bind(idemKey).run();
            continue;
          }
          return json({ok:false,code:"SAVE_IN_PROGRESS",error:"This save is already being processed. Please wait a moment and check the product list - do not save again."},503);
        }
        if (!idemClaimed) return json({ok:false,code:"SAVE_IN_PROGRESS",error:"This save is already being processed. Please wait a moment and check the product list - do not save again."},503);
      }
      const previousChunkIds = chunkIdsOf(previousMedia);
      let savedProductId = 0, newChunkIds = new Set();
      try {
      media = await chunkStoreMedia(env, media);
      newChunkIds = chunkIdsOf(media);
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
        if (!row) { await deleteChunks(env, [...newChunkIds].filter(id => !previousChunkIds.has(id))); return json({ok:false,error:"Product not found"},404); }
      }
      if (row) savedProductId = row.id;
      // image_data must stay loadable by every client: a chunk: ref or a
      // near-850KB base64 photo breaks/heavies list, folder, cart and
      // order views, so point it at the streaming endpoint instead.
      const mainIdx = media.findIndex(m => m.type === "image");
      if (row && mainIdx >= 0 && (media[mainIdx].src.startsWith("chunk:") ||
          (media[mainIdx].src.startsWith("data:") && media[mainIdx].src.length > 300000))) {
        const streamUrl = mediaStreamUrl(row.id, mainIdx, media[mainIdx].src);
        await env.DB.prepare("UPDATE products SET image_data=? WHERE id=?").bind(streamUrl, row.id).run();
        row.image_data = streamUrl;
      }
      // Drop chunks this save replaced, so retries/edits do not bloat D1.
      await deleteChunks(env, [...previousChunkIds].filter(id => !newChunkIds.has(id)));
      if (request.method === "POST" && idemKey && row) {
        try { await env.DB.prepare("UPDATE idempotency_keys SET product_id=? WHERE key=?").bind(row.id,idemKey).run(); } catch(e) {}
      }
      return json({ok:true,product:productRow(row,true)}, request.method === "POST" ? 201 : 200);
      } catch (e) {
        // Roll back the claim + orphan chunks only if nothing was saved;
        // after a successful insert the chunks/key belong to the product.
        if (!savedProductId) {
          await deleteChunks(env, [...newChunkIds].filter(id => !previousChunkIds.has(id)));
          if (idemClaimed) { try { await env.DB.prepare("DELETE FROM idempotency_keys WHERE key=? AND product_id IS NULL").bind(idemKey).run(); } catch (_) {} }
        }
        throw e;
      }
    }
    if (productMatch && request.method === "DELETE") {
      const doomed = await env.DB.prepare("SELECT media_json,image_data FROM products WHERE id=?").bind(Number(productMatch[1])).first();
      const result = await env.DB.prepare("DELETE FROM products WHERE id=?").bind(Number(productMatch[1])).run();
      if (doomed && result.meta && result.meta.changes) await deleteChunks(env, [...chunkIdsOf(parseMedia(doomed))]);
      if (!result.meta || result.meta.changes === 0) return json({ok:false,error:"Product not found"},404);
      return json({ok:true,deleted:true});
    }
  }
  return json({ok:false,error:"Not found"},404);
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    try {
      if (url.pathname === "/api" || url.pathname.startsWith("/api/")) {
        return applyCors(request, await handleApi(request, env, url, ctx), url.pathname.replace(/\/+$/, ""));
      }
      if (url.pathname === "/admin" || url.pathname === "/admin/") return html(ADMIN_HTML);
      if (url.pathname === "/" || url.pathname === "/index.html") return html(STORE_HTML);
      if (url.pathname === "/favicon.svg") {
        return new Response(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect width="100" height="100" rx="22" fill="#4a1020"/><text x="50" y="65" text-anchor="middle" font-family="Georgia" font-size="42" font-weight="700" fill="#f3c969">A1</text></svg>`, {headers:{"content-type":"image/svg+xml","cache-control":"public,max-age=86400"}});
      }
      return new Response("Not found", {status:404,headers:{"content-type":"text/plain"}});
    } catch (err) {
      console.error(err);
      // Never echo raw DB/internal errors to clients; detail stays in logs.
      if (url.pathname === "/api" || url.pathname.startsWith("/api/"))
        return applyCors(request, json({ok:false,code:"SERVER_ERROR",error:"Something went wrong on the server. Please try again in a moment."},500), url.pathname);
      return new Response("Server error", {status:500});
    }
  }
};
