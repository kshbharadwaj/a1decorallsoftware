'use strict';
const API_BASE = 'https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev';
const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const money = (v) => '₹' + Number(v || 0).toLocaleString('en-IN');
const params = new URLSearchParams(location.search);
const DEMO = params.get('demo') === '1';

let token = '';
let rememberedUsername = '';
let rememberMe = true;
let user = null, products = [], folders = [], customers = [], monthly = [], stats = null;
let tab = 'dashboard', stockFilter = 0, monthPeriod = 0;
let editorId = null, editorSection = 'product', editorImage = '';
let folderSection = 'product', folderFromEditor = false;
let pendingUpdate = null;
let customersError = '';
const animatedOnce = new Set(); // entrance animations run once, never replay

const isDeveloper = () => {
  if (!user) return false;
  const un = String(user.username || '').toLowerCase();
  const at = String(user.account_type || '').toLowerCase();
  return user.is_developer === true || Number(user.is_developer) === 1
    || un === 'thedevofweb' || at.includes('developer');
};
const displayName = () => isDeveloper() ? 'A1 Gifts & Decor' : (user?.name || 'Admin');
const accountType = () => isDeveloper() ? 'Developer' : 'Owner';
const accessText = () => isDeveloper() ? 'Developer Access' : 'Owner Access';
const orderIdOf = (p) => {
  if (p.sku) return p.sku;
  const m = String(p.description || '').match(/order id:\s*([^.\n]+)/i);
  return m ? m[1].trim() : '';
};
const imgSrc = (p) => {
  const img = p.image_data || '';
  if (!img) return '../assets/logo_hires.png';
  if (img.startsWith('data:') || img.startsWith('https://')) return img;
  if (img.startsWith('/products/')) return 'https://a1decor.pages.dev' + img;
  return img;
};
const folderImg = (f) => {
  const p = products.find((x) => x.category === f.name && x.image_data);
  return p ? imgSrc(p) : '../assets/bg/tab_folders.png';
};

/* ---- remembered sign-in (userData via main process, safeStorage) ---- */
async function persistSession() {
  const payload = {
    token: rememberMe ? token : '',
    user: rememberMe ? user : null,
    username: rememberedUsername,
    dark: document.body.classList.contains('dark'),
    remember: rememberMe,
  };
  try {
    if (window.a1?.setSession) {
      const r = await window.a1.setSession(payload);
      if (r && r.ok === false) throw new Error(r.error || 'save failed');
      return true;
    }
  } catch (_) { /* fall through to localStorage fallback */ }
  try {
    if (payload.token) localStorage.setItem('a1_admin_token', payload.token);
    else localStorage.removeItem('a1_admin_token');
    localStorage.setItem('a1_dark', payload.dark ? '1' : '0');
    return true;
  } catch (_) { return false; }
}
async function clearPersistedSession() {
  try { await window.a1?.clearSession?.(); } catch (_) {}
  try {
    localStorage.removeItem('a1_admin_token');
    sessionStorage.removeItem('a1_admin_token');
  } catch (_) {}
}

/* ---- stat icons: inline SVG (font glyphs vanished after webfont swap) ---- */
const svgIcon = (paths) =>
  `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" ` +
  `stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths}</svg>`;
const STAT_ICONS = {
  box: svgIcon('<path d="M21 8l-9-5-9 5v8l9 5 9-5z"/><path d="M3 8l9 5 9-5"/><path d="M12 13v8"/>'),
  check: svgIcon('<circle cx="12" cy="12" r="9"/><path d="M8.5 12.5l2.5 2.5 4.5-5.5"/>'),
  folder: svgIcon('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>'),
  users: svgIcon('<circle cx="9" cy="8" r="3.5"/><path d="M3 20c0-3.3 2.7-5.5 6-5.5s6 2.2 6 5.5"/><path d="M16 5.2a3.5 3.5 0 0 1 0 6.1"/><path d="M17.5 14.8c2.1.7 3.5 2.6 3.5 5.2"/>'),
  grid: svgIcon('<rect x="4" y="4" width="7" height="7" rx="2"/><rect x="13" y="4" width="7" height="7" rx="2"/><rect x="4" y="13" width="7" height="7" rx="2"/><rect x="13" y="13" width="7" height="7" rx="2"/>'),
  flower: svgIcon('<circle cx="12" cy="6.5" r="3.2"/><circle cx="12" cy="17.5" r="3.2"/><circle cx="6.5" cy="12" r="3.2"/><circle cx="17.5" cy="12" r="3.2"/><circle cx="12" cy="12" r="2.2"/>'),
};

function toast(msg) {
  const t = $('toast');
  t.textContent = msg;
  t.classList.remove('hidden');
  t.style.animation = 'none'; void t.offsetWidth; t.style.animation = '';
  clearTimeout(t._timer);
  t._timer = setTimeout(() => t.classList.add('hidden'), 3400);
}
function setBusy(on, text = 'Loading...') {
  $('busyText').textContent = text;
  $('busy').classList.toggle('hidden', !on);
}
let confirmResolve = null;
function askConfirm(title, text, yesLabel = 'Yes') {
  $('confirmTitle').textContent = title;
  $('confirmText').textContent = text;
  $('confirmYes').textContent = yesLabel;
  $('confirmOverlay').classList.remove('hidden');
  return new Promise((r) => { confirmResolve = r; });
}
$('confirmYes').onclick = () => { $('confirmOverlay').classList.add('hidden'); confirmResolve?.(true); };
$('confirmNo').onclick = () => { $('confirmOverlay').classList.add('hidden'); confirmResolve?.(false); };

async function api(path, options = {}) {
  const res = await fetch(API_BASE + path, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: 'Bearer ' + token } : {}),
      ...(options.headers || {}),
    },
  });
  let data = {};
  try { data = await res.json(); } catch (_) {}
  if (!res.ok || data.ok === false) {
    const err = new Error(data.error || `Request failed (${res.status})`);
    err.status = res.status;
    if (res.status === 401 && token && !path.includes('/api/auth/login')) sessionExpired();
    throw err;
  }
  return data;
}
function sessionExpired() {
  token = ''; user = null;
  clearPersistedSession();
  showLogin('Session expired. Please sign in again.');
}

/* ---------------- splash + petals ---------------- */
function playSplash() {
  const frames = [];
  for (let i = 0; i < 36; i++) frames.push(`../assets/splash/frame_${String(i).padStart(2, '0')}.png`);
  frames.forEach((src) => { const im = new Image(); im.src = src; });
  let i = 0;
  const img = $('splashFrame'), bar = $('splashBarFill');
  img.src = frames[0];
  const timer = setInterval(() => {
    i++;
    if (i >= frames.length) {
      clearInterval(timer);
      setTimeout(() => $('splash').classList.add('done'), 260);
      setTimeout(() => $('splash').remove(), 1100);
      return;
    }
    img.src = frames[i];
    bar.style.width = Math.round(i * 100 / (frames.length - 1)) + '%';
  }, 62);
}
function startPetals() {
  const canvas = $('petals'), ctx = canvas.getContext('2d');
  const sprites = [];
  for (let i = 0; i < 8; i++) {
    const im = new Image();
    im.src = `../assets/sprites/petal_${i}.png`;
    sprites.push(im);
  }
  let W, H;
  const resize = () => { W = canvas.width = innerWidth; H = canvas.height = innerHeight; };
  resize(); addEventListener('resize', resize);
  const petals = Array.from({ length: 26 }, () => ({
    x: Math.random(), y: Math.random(), s: 14 + Math.random() * 26,
    vy: .0006 + Math.random() * .0011, sway: Math.random() * Math.PI * 2,
    rot: Math.random() * Math.PI * 2, vr: (Math.random() - .5) * .02,
    img: sprites[Math.floor(Math.random() * 8)],
  }));
  (function frame() {
    ctx.clearRect(0, 0, W, H);
    for (const p of petals) {
      p.y += p.vy; p.sway += .012; p.rot += p.vr;
      if (p.y > 1.05) { p.y = -.05; p.x = Math.random(); }
      const x = (p.x + Math.sin(p.sway) * .018) * W, y = p.y * H;
      ctx.save(); ctx.translate(x, y); ctx.rotate(p.rot);
      if (p.img.complete) ctx.drawImage(p.img, -p.s / 2, -p.s / 2, p.s, p.s);
      ctx.restore();
    }
    requestAnimationFrame(frame);
  })();
}

/* ---------------- navigation ---------------- */
const TAB_TITLES = {
  dashboard: ['Dashboard', 'Live store · a1decor.pages.dev'],
  products: ['Products', 'Search, filter and edit every product card.'],
  folders: ['Folders', 'Category folders for Products and Decoration.'],
  customers: ['Customers', 'Registered customers and monthly logins.'],
  settings: ['Settings', 'Account, appearance, password and updates.'],
};
function switchTab(next) {
  tab = next;
  document.querySelectorAll('.nav-btn').forEach((b, i) => {
    const active = b.dataset.tab === next;
    b.classList.toggle('active', active);
    if (active) $('navIndicator').style.top = (i * 60) + 'px';
  });
  document.querySelectorAll('.tab-page').forEach((p) => p.classList.add('hidden'));
  const page = $('page-' + next);
  page.classList.remove('hidden');
  if (!animatedOnce.has('page:' + next)) {
    animatedOnce.add('page:' + next);
    page.style.animation = 'none'; void page.offsetWidth; page.style.animation = '';
  } else {
    page.style.animation = 'none'; // already seen: final state, no replay
  }
  $('pageTitle').textContent = TAB_TITLES[next][0];
  $('pageSub').textContent = TAB_TITLES[next][1];
  if (next === 'products') {
    const sec = document.getElementById('prodSection')?.value;
    if (stockFilter === 1) $('pageSub').textContent = 'Low stock only (1-5 left), all sections.';
    else if (stockFilter === 2) $('pageSub').textContent = 'Out of stock only, all sections.';
    else if (sec === '1') $('pageSub').textContent = 'Products section only.';
    else if (sec === '2') $('pageSub').textContent = 'Decoration section only.';
  }
  if (next === 'dashboard') renderDashboard();
  if (next === 'products') renderProducts();
  if (next === 'folders') renderFolders();
  if (next === 'customers') renderCustomers();
  if (next === 'settings') renderSettings();
}
document.querySelectorAll('.nav-btn').forEach((b) => b.onclick = () => {
  if (b.dataset.tab === 'products' && typeof goToProducts === 'function') {
    goToProducts({ section: '0', stock: 0, label: TAB_TITLES.products[1] });
  } else switchTab(b.dataset.tab);
});

function showLogin(error = '') {
  $('mainView').classList.add('hidden');
  $('loginView').classList.remove('hidden');
  $('loginError').textContent = error;
}
function showMain() {
  $('loginView').classList.add('hidden');
  $('mainView').classList.remove('hidden');
  switchTab(params.get('tab') || 'dashboard');
}

/* ---------------- data ---------------- */
async function loadAll(quiet = false) {
  if (DEMO) { loadDemo(); renderAll(); return; }
  if (!quiet) setBusy(true, 'Loading store data...');
  try {
    const [s, p, f, c, m] = await Promise.allSettled([
      api('/api/admin/stats'), api('/api/admin/products'), api('/api/admin/folders'),
      api('/api/admin/customers'), api('/api/admin/login-events/monthly'),
    ]);
    if (s.status === 'fulfilled') { stats = s.value.stats; if (s.value.admin) user = { ...user, ...s.value.admin }; }
    if (p.status === 'fulfilled') products = p.value.products || [];
    if (f.status === 'fulfilled') folders = f.value.folders || [];
    if (c.status === 'fulfilled') { customers = c.value.customers || []; customersError = ''; }
    else customersError = c.reason?.message || 'Could not load website customers.';
    if (m.status === 'fulfilled') monthly = m.value.months || [];
    const now = new Date();
    $('statusText').textContent = 'Updated ' + now.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' });
    renderAll();
  } catch (e) {
    toast(e.message);
  } finally { setBusy(false); }
}
function renderAll() {
  fillCategoryFilter();
  switchTab(tab);
}
function fillCategoryFilter() {
  const sel = $('prodCategory'), keep = sel.value;
  sel.innerHTML = '<option value="">All Categories</option>' +
    folders.map((f) => `<option value="${esc(f.name)}">${esc(f.name)}</option>`).join('');
  sel.value = keep;
}

/* ---------------- dashboard ---------------- */
function countUp(el, target) {
  const start = performance.now(), dur = 750;
  const step = (t) => {
    const k = Math.min(1, (t - start) / dur);
    el.textContent = Math.round(target * (1 - Math.pow(1 - k, 3))).toLocaleString('en-IN');
    if (k < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}
function stockPill(p) {
  if (p.status !== 'active') return '<span class="stock-pill off">Inactive</span>';
  if (Number(p.stock) === 0) return '<span class="stock-pill out">Out of Stock</span>';
  if (Number(p.stock) <= 5) return `<span class="stock-pill low">Low Stock · ${p.stock}</span>`;
  return `<span class="stock-pill in">In Stock · ${p.stock}</span>`;
}
function renderDashboard() {
  $('heroTitle').textContent = 'Welcome back, ' + displayName();
  const total = stats?.total_products ?? products.length;
  const cards = [
    [STAT_ICONS.box, 'linear-gradient(135deg,#ff5cab,#c91872)', total, 'Total Products'],
    [STAT_ICONS.check, 'linear-gradient(135deg,#2fce7e,#0d9e57)', stats?.active_products ?? products.filter(p => p.status === 'active').length, 'Live Products'],
    [STAT_ICONS.folder, 'linear-gradient(135deg,#b565f0,#7c3aed)', folders.length, 'Categories'],
    [STAT_ICONS.users, 'linear-gradient(135deg,#38b6ff,#1473d9)', stats?.customers ?? customers.length, 'Customers'],
    [STAT_ICONS.grid, 'linear-gradient(135deg,#ffb03a,#f07d00)', stats?.product_items ?? products.filter(p => p.section !== 'decoration').length, 'Products Section'],
    [STAT_ICONS.flower, 'linear-gradient(135deg,#ff7ac0,#e0218a)', stats?.decoration_products ?? products.filter(p => p.section === 'decoration').length, 'Decoration Items'],
  ];
  const firstDash = !animatedOnce.has('dashboard-cards');
  animatedOnce.add('dashboard-cards');
  $('statGrid').innerHTML = cards.map(([ic, bg, num, label], i) => `
    <div class="stat-card${firstDash ? '' : ' no-anim'}" style="animation-delay:${firstDash ? i * 70 : 0}ms">
      <span class="stat-ic" style="background:${bg}">${ic}</span>
      <div><div class="stat-num" data-count="${num}">${firstDash ? 0 : Number(num).toLocaleString('en-IN')}</div><div class="stat-label">${label}</div></div>
    </div>`).join('');
  if (firstDash) document.querySelectorAll('.stat-num').forEach((el) => countUp(el, Number(el.dataset.count)));
  const prodCount = products.filter(p => p.section !== 'decoration').length;
  const decoCount = products.filter(p => p.section === 'decoration').length;
  $('choiceProductsCount').textContent = prodCount + ' items';
  $('choiceDecorationCount').textContent = decoCount + ' items';
  $('lowStockCount').textContent = products.filter(p => p.status === 'active' && p.stock >= 1 && p.stock <= 5).length + ' products need attention';
  $('outStockCount').textContent = products.filter(p => p.status === 'active' && Number(p.stock) === 0).length + ' products are sold out';
  const firstRecent = !animatedOnce.has('recent');
  animatedOnce.add('recent');
  $('recentList').innerHTML = products.slice(0, 8).map((p, i) => `
    <div class="row-card${firstRecent ? '' : ' no-anim'}" style="animation-delay:${firstRecent ? i * 55 : 0}ms">
      <img class="thumb" src="${esc(imgSrc(p))}" alt="" loading="lazy">
      <div class="grow"><div class="name">${esc(p.name)}</div>
      <div class="muted small">${esc(p.category)}${orderIdOf(p) ? ' · Order ID: ' + esc(orderIdOf(p)) : ''}</div></div>
      ${stockPill(p)}<span class="price">${money(p.price)}</span>
    </div>`).join('') || '<p class="muted">No products yet.</p>';
}
/* Dashboard banners: each one resets every other filter first, then
   applies exactly its own filter, so a stale search/category/section
   can never make a banner show the wrong list. */
function goToProducts({ section = '0', stock = 0, label = '' } = {}) {
  stockFilter = stock;
  $('prodSearch').value = '';
  $('prodSection').value = section;
  fillCategoryFilter();
  $('prodCategory').value = '';
  $('prodSort').value = stock ? '4' : '0';
  switchTab('products');
  if (label) $('pageSub').textContent = label;
}
$('choiceProducts').onclick = () =>
  goToProducts({ section: '1', stock: 0, label: 'Products section only.' });
$('choiceDecoration').onclick = () =>
  goToProducts({ section: '2', stock: 0, label: 'Decoration section only.' });
$('lowStockCard').onclick = () =>
  goToProducts({ section: '0', stock: 1, label: 'Low stock only (1-5 left), all sections.' });
$('outStockCard').onclick = () =>
  goToProducts({ section: '0', stock: 2, label: 'Out of stock only, all sections.' });
$('dashAddBtn').onclick = () => openEditor(null);

/* ---------------- products ---------------- */
function visibleProducts() {
  const q = $('prodSearch').value.trim().toLowerCase();
  const section = Number($('prodSection').value);
  const category = $('prodCategory').value;
  let out = products.filter((p) => {
    if (category && p.category !== category) return false;
    if (section === 1 && p.section === 'decoration') return false;
    if (section === 2 && p.section !== 'decoration') return false;
    if (stockFilter) {
      if (p.status !== 'active') return false;
      if (stockFilter === 1 && (p.stock < 1 || p.stock > 5)) return false;
      if (stockFilter === 2 && Number(p.stock) !== 0) return false;
    }
    if (q && !(p.name + ' ' + p.category + ' ' + orderIdOf(p)).toLowerCase().includes(q)) return false;
    return true;
  });
  const sort = Number($('prodSort').value);
  if (sort === 1) out.sort((a, b) => a.name.localeCompare(b.name));
  if (sort === 2) out.sort((a, b) => a.price - b.price);
  if (sort === 3) out.sort((a, b) => b.price - a.price);
  if (sort === 4) out.sort((a, b) => a.stock - b.stock);
  return out;
}
function renderProducts() {
  const vis = visibleProducts();
  $('prodCount').textContent = `${vis.length} of ${products.length} products`;
  const anyFilter = stockFilter !== 0 || $('prodSection').value !== '0' ||
    !!$('prodCategory').value || !!$('prodSearch').value.trim();
  $('prodClearStock').classList.toggle('hidden', !anyFilter);
  $('productEmpty').classList.toggle('hidden', vis.length > 0);
  const firstGrid = !animatedOnce.has('product-grid');
  animatedOnce.add('product-grid');
  $('productGrid').innerHTML = vis.map((p, i) => `
    <article class="product-card${firstGrid ? '' : ' no-anim'}" style="animation-delay:${firstGrid ? Math.min(i, 14) * 45 : 0}ms">
      <div class="product-photo"><img src="${esc(imgSrc(p))}" alt="" loading="lazy">${stockPill(p)}</div>
      <div class="product-body">
        <div class="name">${esc(p.name)}</div>
        <div class="muted small">${esc(p.category)} · ${p.section === 'decoration' ? 'Decoration' : 'Products'}${orderIdOf(p) ? ' · ' + esc(orderIdOf(p)) : ''}</div>
        <div class="product-meta"><span class="price">${money(p.price)}</span>
        ${p.mrp > p.price ? `<span class="muted"><s>${money(p.mrp)}</s></span>` : ''}</div>
        <div class="card-actions">
          <button class="btn primary shine" data-edit="${p.id}">Edit</button>
          <button class="btn danger-soft" data-delete="${p.id}">Delete</button>
        </div>
      </div>
    </article>`).join('');
  document.querySelectorAll('[data-edit]').forEach((b) => b.onclick = () =>
    openEditor(products.find((p) => p.id === Number(b.dataset.edit))));
  document.querySelectorAll('[data-delete]').forEach((b) => b.onclick = () =>
    deleteProduct(products.find((p) => p.id === Number(b.dataset.delete))));
}
['prodSearch', 'prodSection', 'prodCategory', 'prodSort'].forEach((id) =>
  $(id).addEventListener('input', renderProducts));
$('prodAddBtn').onclick = () => openEditor(null);
$('prodClearStock').onclick = () => goToProducts({ section: '0', stock: 0, label: TAB_TITLES.products[1] });

async function deleteProduct(p) {
  if (!p) return;
  if (!await askConfirm('Delete product?', `"${p.name}" will be removed from the store.`, 'Delete')) return;
  if (DEMO) { products = products.filter((x) => x.id !== p.id); renderAll(); toast('Demo: product deleted.'); return; }
  setBusy(true, 'Deleting product...');
  try {
    await api('/api/admin/products/' + p.id, { method: 'DELETE' });
    toast('Product deleted.');
    await loadAll(true);
  } catch (e) { toast(e.message); } finally { setBusy(false); }
}

/* ---------------- editor ---------------- */
function fillEditorFolders(keep) {
  const list = folders.filter((f) => (f.section || 'product') === editorSection);
  $('edCategory').innerHTML = '<option value="">Select a folder (required)</option>' +
    list.map((f) => `<option value="${esc(f.name)}">${esc(f.name)}</option>`).join('');
  if (keep) $('edCategory').value = keep;
}
function setEditorSection(section, keepFolder) {
  editorSection = section;
  document.querySelectorAll('#edSectionChips .chip').forEach((c) =>
    c.classList.toggle('active', c.dataset.section === section));
  fillEditorFolders(keepFolder);
}
document.querySelectorAll('#edSectionChips .chip').forEach((c) =>
  c.onclick = () => setEditorSection(c.dataset.section));
function setEditorPhoto(src) {
  editorImage = src || '';
  $('edPhotoPreview').src = editorImage;
  $('edPhotoPreview').style.display = editorImage ? '' : 'none';
  $('edPhotoHint').style.display = editorImage ? 'none' : '';
}
function openEditor(p) {
  editorId = p ? p.id : null;
  $('editorTitle').textContent = p ? 'Edit Product' : 'Add New Product';
  $('editorError').textContent = '';
  $('edName').value = p?.name || '';
  $('edOrderId').value = p ? orderIdOf(p) : '';
  $('edPrice').value = p?.price ?? '';
  $('edMrp').value = p?.mrp ?? '';
  $('edStock').value = p?.stock ?? 0;
  $('edActive').checked = !p || p.status === 'active';
  $('edDesc').value = p?.description || '';
  setEditorSection(p?.section === 'decoration' ? 'decoration' : 'product', p?.category || '');
  setEditorPhoto(p ? (p.image_data || '') : '');
  $('editorDelete').classList.toggle('hidden', !p);
  $('editorOverlay').classList.remove('hidden');
  setTimeout(() => $('edName').focus(), 60);
}
function closeEditor() { $('editorOverlay').classList.add('hidden'); }
$('editorClose').onclick = closeEditor;
$('editorCancel').onclick = closeEditor;
$('editorDelete').onclick = async () => {
  const p = products.find((x) => x.id === editorId);
  closeEditor();
  await deleteProduct(p);
};
$('edPhotoBtn').onclick = () => $('edPhotoFile').click();
$('edPhotoRemove').onclick = () => setEditorPhoto('');
$('edPhotoFile').onchange = () => {
  const file = $('edPhotoFile').files[0];
  if (!file) return;
  const img = new Image();
  img.onload = () => {
    for (const [dim, q] of [[900, .82], [700, .72], [550, .62], [420, .55]]) {
      const scale = Math.min(1, dim / Math.max(img.width, img.height));
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(img.width * scale);
      canvas.height = Math.round(img.height * scale);
      const ctx = canvas.getContext('2d');
      ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      const uri = canvas.toDataURL('image/jpeg', q);
      if (uri.length <= 840000) { setEditorPhoto(uri); return; }
    }
    $('editorError').textContent = 'That photo is too large. Please choose a smaller photo.';
  };
  img.src = URL.createObjectURL(file);
};
$('editorForm').onsubmit = async (e) => {
  e.preventDefault();
  const name = $('edName').value.trim();
  const category = $('edCategory').value;
  if (name.length < 2) { $('editorError').textContent = 'Product name is required.'; return; }
  if (!category) { $('editorError').textContent = 'Please select a category folder, or create a new folder.'; return; }
  let description = $('edDesc').value.trim();
  const oid = $('edOrderId').value.trim();
  description = description.replace(/order id:\s*[^.\n]+\.?/i, '').trim();
  if (oid) description = (description ? description + ' ' : '') + 'Order ID: ' + oid + '.';
  const body = {
    name, category, section: editorSection, description,
    price: Number($('edPrice').value || 0), mrp: Number($('edMrp').value || 0),
    stock: Number($('edStock').value || 0),
    status: $('edActive').checked ? 'active' : 'inactive',
    image_data: editorImage,
  };
  if (DEMO) {
    if (editorId) Object.assign(products.find((p) => p.id === editorId), body);
    else products.unshift({ id: Date.now(), sku: oid, ...body });
    closeEditor(); renderAll(); toast('Demo: product saved.'); return;
  }
  setBusy(true, 'Saving product...');
  try {
    await api(editorId ? '/api/admin/products/' + editorId : '/api/admin/products',
      { method: editorId ? 'PUT' : 'POST', body: JSON.stringify(body) });
    closeEditor();
    toast(editorId ? 'Product saved.' : 'Product added.');
    await loadAll(true);
  } catch (err) { $('editorError').textContent = err.message; }
  finally { setBusy(false); }
};

/* ---------------- folders ---------------- */
function renderFolders() {
  const firstFolders = !animatedOnce.has('folder-grid');
  animatedOnce.add('folder-grid');
  $('folderGrid').innerHTML = folders.map((f, i) => {
    const count = f.total_count ?? f.product_count ??
      products.filter((p) => p.category === f.name).length;
    return `
    <div class="folder-card${firstFolders ? '' : ' no-anim'}" data-folder="${esc(f.name)}" style="animation-delay:${firstFolders ? Math.min(i, 14) * 45 : 0}ms">
      <img class="bg" src="${esc(folderImg(f))}" alt="" loading="lazy">
      <div class="shade"></div>
      <button class="folder-del" data-folder-delete="${f.id}" data-count="${count}">Delete</button>
      <div class="inner">
        <div class="fname">${esc(f.name)}</div>
        <div class="fmeta">${f.section === 'decoration' ? 'Decoration' : 'Products'} · ${count} item(s)</div>
      </div>
    </div>`;
  }).join('') || '<p class="muted">No folders yet. Create your first folder.</p>';
  document.querySelectorAll('[data-folder]').forEach((card) => card.onclick = (e) => {
    if (e.target.closest('[data-folder-delete]')) return;
    const f = folders.find((x) => x.name === card.dataset.folder);
    stockFilter = 0;
    $('prodSection').value = f?.section === 'decoration' ? '2' : '1';
    fillCategoryFilter();
    $('prodCategory').value = card.dataset.folder;
    switchTab('products');
  });
  document.querySelectorAll('[data-folder-delete]').forEach((b) => b.onclick = async () => {
    const f = folders.find((x) => x.id === Number(b.dataset.folderDelete));
    const count = Number(b.dataset.count);
    if (count > 0) { toast(`Folder "${f.name}" has ${count} product(s). Move or delete those products first.`); return; }
    if (!await askConfirm('Delete folder?', `Empty folder "${f.name}" will be deleted.`, 'Delete')) return;
    if (DEMO) { folders = folders.filter((x) => x.id !== f.id); renderAll(); toast('Demo: folder deleted.'); return; }
    setBusy(true, 'Deleting folder...');
    try {
      await api('/api/admin/folders/' + f.id, { method: 'DELETE' });
      toast('Folder deleted.');
      await loadAll(true);
    } catch (e) { toast(e.message); } finally { setBusy(false); }
  });
}
function openFolderModal(fromEditor) {
  folderFromEditor = fromEditor;
  folderSection = fromEditor ? editorSection : 'product';
  document.querySelectorAll('#folderSectionChips .chip').forEach((c) =>
    c.classList.toggle('active', c.dataset.section === folderSection));
  $('folderName').value = '';
  $('folderError').textContent = '';
  $('folderOverlay').classList.remove('hidden');
  setTimeout(() => $('folderName').focus(), 60);
}
document.querySelectorAll('#folderSectionChips .chip').forEach((c) => c.onclick = () => {
  folderSection = c.dataset.section;
  document.querySelectorAll('#folderSectionChips .chip').forEach((x) =>
    x.classList.toggle('active', x === c));
});
$('folderAddBtn').onclick = () => openFolderModal(false);
$('edNewFolder').onclick = () => openFolderModal(true);
$('folderClose').onclick = () => $('folderOverlay').classList.add('hidden');
$('folderCancel').onclick = () => $('folderOverlay').classList.add('hidden');
$('folderForm').onsubmit = async (e) => {
  e.preventDefault();
  const name = $('folderName').value.trim();
  if (name.length < 2) { $('folderError').textContent = 'Folder name is required.'; return; }
  if (DEMO) {
    folders.push({ id: Date.now(), name, section: folderSection, total_count: 0 });
    $('folderOverlay').classList.add('hidden');
    if (folderFromEditor) { setEditorSection(folderSection, name); }
    renderAll(); toast('Demo: folder created.'); return;
  }
  setBusy(true, 'Creating folder...');
  try {
    const d = await api('/api/admin/folders', {
      method: 'POST', body: JSON.stringify({ name, section: folderSection }),
    });
    $('folderOverlay').classList.add('hidden');
    await loadAll(true);
    if (folderFromEditor) setEditorSection(folderSection, d.folder?.name || name);
    toast(`Folder "${name}" created.`);
  } catch (err) { $('folderError').textContent = err.message; }
  finally { setBusy(false); }
};

/* ---------------- customers ---------------- */
function monthKeyIst(monthsAgo) {
  const ist = new Date(Date.now() + (5 * 60 + 30) * 60000);
  let y = ist.getUTCFullYear(), m = ist.getUTCMonth() + 1 - monthsAgo;
  while (m < 1) { m += 12; y--; }
  return `${y}-${String(m).padStart(2, '0')}`;
}
function monthLabel(key) {
  const names = ['January','February','March','April','May','June','July','August','September','October','November','December'];
  const [y, m] = key.split('-');
  return `${names[Number(m) - 1]} ${y}`;
}
function renderCustomers() {
  const key = monthKeyIst(monthPeriod);
  $('monthThisBtn').classList.toggle('active', monthPeriod === 0);
  $('monthPrevBtn').classList.toggle('active', monthPeriod === 1);
  $('monthHeading').textContent = monthLabel(key);
  const found = monthly.find((m) => m.month === key);
  const custList = found?.customers || [];
  if (!found || !custList.length) {
    $('monthDetails').innerHTML =
      `No customer logins in ${esc(monthLabel(key))}.<br>Website customer sign-ins and new registrations will appear here. Counting starts from the day this update is published.`;
  } else {
    $('monthDetails').innerHTML =
      `<strong>${found.total} total · ${found.logins || 0} sign-ins · ${found.registrations || 0} new registrations · ${found.unique_customers || custList.length} customers</strong><br>` +
      custList.map((c) =>
        `${esc(c.name || 'Customer')}${c.mobile_masked ? ' ' + esc(c.mobile_masked) : ''} — ${c.logins || 0} sign-in(s)` +
        (c.registrations ? ` · ${c.registrations} new registration` : '') +
        ` · ${c.total || 0} total`).join('<br>');
  }
  const q = ($('customerSearch')?.value || '').trim().toLowerCase();
  const visible = customers.filter((c) => !q ||
    String(c.name || '').toLowerCase().includes(q) ||
    String(c.mobile || '').replace(/\D/g, '').includes(q.replace(/\D/g, '') || q));
  $('customerCount').textContent = visible.length + ' of ' + customers.length + ' website customers';
  const firstCustomers = !animatedOnce.has('customer-list');
  animatedOnce.add('customer-list');
  if (customersError && !customers.length) {
    $('customerList').innerHTML = `<div class="card"><h3>Could not load website customers</h3>
      <p class="muted">${esc(customersError)} Check internet and tap Refresh — your sign-in is saved.</p></div>`;
    return;
  }
  if (!visible.length) {
    $('customerList').innerHTML = `<div class="card"><h3>${customers.length ? 'No customer found' : 'No website customers yet'}</h3>
      <p class="muted">${customers.length ? 'Try another name or mobile number.' :
        'When someone signs up on a1decor.pages.dev with their mobile number, they will appear here with name, mobile and joining date.'}</p></div>`;
    return;
  }
  $('customerList').innerHTML = visible.map((c, i) => {
    const initials = String(c.name || '?').split(/\s+/).map((w) => w[0]).slice(0, 2).join('').toUpperCase();
    const digits = String(c.mobile || '').replace(/\D/g, '');
    return `
    <div class="row-card${firstCustomers ? '' : ' no-anim'}" style="animation-delay:${firstCustomers ? Math.min(i, 14) * 45 : 0}ms">
      <span class="avatar">${esc(initials)}</span>
      <div class="grow"><div class="name">${esc(c.name)}</div>
      <div class="muted small">${c.mobile ? '+91 ' + esc(String(c.mobile).replace(/^91(?=\d{10}$)/, '')) : ''}${c.created_at ? ' · Joined ' + esc(new Date(String(c.created_at).replace(' ', 'T') + (String(c.created_at).includes('T') ? '' : 'Z')).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })) : ''}</div></div>
      ${digits ? `<button class="btn soft shine" data-wa="${digits}">WhatsApp</button>` : ''}
    </div>`;
  }).join('');
  document.querySelectorAll('[data-wa]').forEach((b) => b.onclick = () => {
    let d = b.dataset.wa;
    if (d.length === 10) d = '91' + d;
    window.a1?.openExternal('https://wa.me/' + d);
  });
}
$('monthThisBtn').onclick = () => { monthPeriod = 0; renderCustomers(); };
$('monthPrevBtn').onclick = () => { monthPeriod = 1; renderCustomers(); };
$('customerSearch').addEventListener('input', renderCustomers);

/* ---------------- settings ---------------- */
function renderSettings() {
  $('setName').textContent = displayName();
  $('setType').textContent = accountType() + ' Account';
  $('setAccountType').textContent = accountType();
  $('setAccess').textContent = accessText();
  $('passwordCard').classList.toggle('hidden', isDeveloper());
  $('appCard').classList.toggle('hidden', !isDeveloper());
  const dark = document.body.classList.contains('dark');
  $('darkToggle').classList.toggle('on', dark);
  $('darkToggle').setAttribute('aria-checked', String(dark));
}
$('darkToggle').onclick = () => {
  const dark = document.body.classList.toggle('dark');
  try { localStorage.setItem('a1_dark', dark ? '1' : '0'); } catch (_) {}
  persistSession();
  renderSettings();
  toast(dark ? 'Dark Mode on.' : 'Dark Mode off.');
};
$('openStoreBtn').onclick = () => window.a1?.openExternal('https://a1decor.pages.dev/');
$('setRefreshBtn').onclick = () => loadAll();
document.querySelectorAll('[data-eye]').forEach((b) => b.onclick = () => {
  const input = $(b.dataset.eye);
  input.type = input.type === 'password' ? 'text' : 'password';
  b.textContent = input.type === 'password' ? 'Show' : 'Hide';
  input.focus();
});
$('passBtn').onclick = async () => {
  const cur = $('passCurrent').value, next = $('passNew').value, confirm = $('passConfirm').value;
  const msg = $('passMsg');
  msg.style.color = '';
  if (!cur || !next || !confirm) { msg.textContent = 'Fill all password fields.'; return; }
  if (next.length < 6) { msg.textContent = 'New password must be at least 6 characters.'; return; }
  if (next !== confirm) { msg.textContent = 'New passwords do not match.'; return; }
  if (DEMO) { msg.style.color = 'var(--green)'; msg.textContent = 'Demo: password changed successfully.'; return; }
  setBusy(true, 'Changing password...');
  try {
    const d = await api('/api/auth/change-password', {
      method: 'POST', body: JSON.stringify({ current_password: cur, new_password: next }),
    });
    if (d.token) {
      token = d.token;
      await persistSession();
    }
    if (d.user) user = { ...user, ...d.user };
    $('passCurrent').value = $('passNew').value = $('passConfirm').value = '';
    msg.style.color = 'var(--green)';
    msg.textContent = 'Password changed successfully.';
    toast('Password changed successfully.');
  } catch (e) { msg.textContent = e.message; }
  finally { setBusy(false); }
};

/* ---------------- auth ---------------- */
$('loginForm').onsubmit = async (e) => {
  e.preventDefault();
  const identifier = $('loginUser').value.trim();
  const password = $('loginPass').value;
  if (!identifier || !password) { $('loginError').textContent = 'Enter username and password.'; return; }
  $('loginError').textContent = '';
  $('loginBtn').disabled = true;
  $('loginBtn').textContent = 'Signing in...';
  try {
    const d = await api('/api/auth/login', {
      method: 'POST', body: JSON.stringify({ identifier, password }),
    });
    if (d.user?.role !== 'admin') throw new Error('This account is not an admin account.');
    token = d.token; user = d.user;
    rememberMe = $('loginRemember').checked;
    rememberedUsername = identifier;
    const saved = await persistSession();
    $('loginPass').value = '';
    if (rememberMe && !saved) toast('Signed in, but sign-in could not be saved on this PC.');
    showMain();
    toast('Welcome back, ' + displayName() + '!');
    await loadAll();
  } catch (err) {
    $('loginError').textContent = err.message;
  } finally {
    $('loginBtn').disabled = false;
    $('loginBtn').textContent = 'Sign In';
  }
};
async function signOut() {
  if (!await askConfirm('Sign out?', 'Are you sure you want to sign out of the admin panel?', 'Sign Out')) return;
  try { if (!DEMO) await api('/api/auth/logout', { method: 'POST', body: '{}' }); } catch (_) {}
  token = ''; user = null; products = []; folders = []; customers = []; monthly = []; stats = null;
  await clearPersistedSession();
  showLogin('You have been signed out.');
}
$('signOutBtn').onclick = signOut;
$('setSignOutBtn').onclick = signOut;
$('refreshBtn').onclick = () => loadAll();

/* ---------------- updates ---------------- */
if (window.a1) {
  window.a1.onUpdateStatus((text) => { $('updateStatus').textContent = text; });
  window.a1.onUpdateError((msg) => toast(msg));
  window.a1.onUpdateAvailable(async (info) => {
    pendingUpdate = info;
    const yes = await askConfirm('Update Available',
      `Update available, download and install? A newer version was uploaded on ${info.assetUpdatedAt.slice(0, 10)} (${Math.round(info.size / 1048576)} MB). The app will download it, restart, and keep your sign-in.`,
      'Download & Install');
    if (!yes) {
      $('updateStatus').textContent = 'Update available. Use Check for Updates to install it.';
      return;
    }
    setBusy(true, 'Downloading update...');
    const result = await window.a1.installUpdate(info);
    setBusy(false);
    if (!result.ok) toast(result.error);
  });
}
$('updateBtn').onclick = async () => {
  if (!window.a1) { toast('Auto-update works in the Windows app.'); return; }
  $('updateBtn').disabled = true;
  await window.a1.checkUpdate();
  $('updateBtn').disabled = false;
};

/* ---------------- demo data (screenshots/tests) ---------------- */
function loadDemo() {
  user = { name: 'Shop Admin', username: 'owner', account_type: 'Owner', role: 'admin' };
  const img = (n) => '../assets/products/' + n;
  folders = [
    { id: 1, name: 'School Bags', section: 'product', total_count: 42 },
    { id: 2, name: 'Stationery', section: 'product', total_count: 38 },
    { id: 3, name: 'Toys & Games', section: 'product', total_count: 27 },
    { id: 4, name: 'Birthday Decor', section: 'decoration', total_count: 18 },
    { id: 5, name: 'Balloon Decor', section: 'decoration', total_count: 12 },
    { id: 6, name: 'Gift Hampers', section: 'product', total_count: 16 },
  ];
  const demoImgs = ['erasers-sharpeners/od-7650-p4.webp', 'erasers-sharpeners/od-7638-p5.webp',
    'erasers-sharpeners/od-7637-p6.webp'];
  const names = ['Premium School Backpack - Pink Panda Edition', 'Geometry Box Set with Compass and Scale',
    'Remote Control Racing Car', 'Birthday Balloon Arch Decoration Kit', 'Gel Pen Pack of 10',
    'Luxury Gift Hamper with Chocolates', 'LED Fairy Lights - Warm White 10m', 'Steel Water Bottle 1 Litre'];
  products = names.map((name, i) => ({
    id: 101 + i, name, category: folders[i % folders.length].name,
    section: folders[i % folders.length].section, sku: 'A1-' + (1001 + i),
    price: 199 + i * 150, mrp: 299 + i * 200, stock: [24, 3, 0, 8, 56, 2, 18, 12][i],
    status: 'active', description: '', image_data: img(demoImgs[i % demoImgs.length]),
  }));
  customers = [
    { name: 'Neeraj Saxena', mobile: '9876543210', created_at: '2026-12-10' },
    { name: 'Priya Sharma', mobile: '9812345678', created_at: '2026-12-12' },
    { name: 'Rahul Verma', mobile: '9900112233', created_at: '2026-12-14' },
  ];
  monthly = [
    { month: monthKeyIst(0), total: 9, logins: 7, registrations: 2, unique_customers: 2, customers: [
      { name: 'Demo Customer One', mobile_masked: '+91 \u2022\u2022\u2022\u2022\u2022\u20223210', logins: 5, registrations: 1, total: 6 },
      { name: 'Demo Customer Two', mobile_masked: '+91 \u2022\u2022\u2022\u2022\u2022\u20226780', logins: 2, registrations: 1, total: 3 }] },
    { month: monthKeyIst(1), total: 5, logins: 4, registrations: 1, unique_customers: 1, customers: [
      { name: 'Demo Customer One', mobile_masked: '+91 \u2022\u2022\u2022\u2022\u2022\u20223210', logins: 4, registrations: 1, total: 5 }] },
  ];
  stats = { total_products: 153, active_products: 148, out_of_stock: 5,
    decoration_products: 30, product_items: 123, customers: 86 };
}

/* ---------------- boot ---------------- */
(async function boot() {
  playSplash();
  startPetals();
  if (DEMO) {
    if (params.get('dark') === '1' || localStorage.getItem('a1_dark') === '1') document.body.classList.add('dark');
    loadDemo();
    showMain();
    renderAll();
    $('updateStatus').textContent = 'You are up to date (v3.4).';
    return;
  }
  // Restore remembered sign-in from userData (main process).
  let saved = null;
  try { saved = await window.a1?.getSession?.(); } catch (_) {}
  if (saved?.dark || localStorage.getItem('a1_dark') === '1') document.body.classList.add('dark');
  rememberedUsername = saved?.username || '';
  rememberMe = saved?.remember !== false;
  if (rememberedUsername) $('loginUser').value = rememberedUsername;
  $('loginRemember').checked = rememberMe;
  token = saved?.token || '';
  if (saved?.user) user = saved.user;
  if (!token) {
    // One-time migration from the old localStorage token.
    try { token = localStorage.getItem('a1_admin_token') || ''; } catch (_) {}
    if (token) { rememberMe = true; await persistSession(); }
  }
  if (token) {
    try {
      const d = await api('/api/auth/me');
      if (d.user?.role !== 'admin') throw Object.assign(new Error('not admin'), { status: 403 });
      user = d.user;
      await persistSession(); // refresh cached user in userData
      showMain();
      await loadAll();
      return;
    } catch (e) {
      if (e.status === 401 || e.status === 403) {
        token = ''; user = null;
        await clearPersistedSession();
      } else if (user) {
        // Offline / server hiccup: keep the saved sign-in, open the app
        // with the cached account instead of throwing the user out.
        showMain();
        toast('Could not reach the store. Your sign-in is saved; tap Refresh when online.');
        await loadAll(true);
        return;
      }
      // No cached user and cannot verify: keep token saved for next launch.
    }
  }
  showLogin();
})();
