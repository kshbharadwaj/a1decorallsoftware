# A1 Decoration — All Software

Complete software for the A1 Decoration store (Khatima): live store website,
admin panel, backend API, native Android admin app and Windows admin app.

## Structure

- `site/` — Store website, web admin panel, catalogue PDF maker (`PDF.html`)
  and order page (`order.html`). `images.json` holds the 153 catalogue
  product photos as base64 text; `build.mjs` decodes them. `_headers`,
  `robots.txt` and `sitemap.xml` ship with the site.
- `build.mjs` — Cloudflare Pages build script. Build command: `node build.mjs`,
  output directory: `dist`.
- `worker/` — Cloudflare Worker API (`worker-template.js`) + D1 database
  schema (`schema.sql`). The Worker + D1 database run on Cloudflare and hold
  products, customers and logins.
- `catalog/` — Catalogue product data (153 products, 23 categories).
- `android/` — Native Android admin app source (Java). Launcher icons are in
  `android/icons.json` (base64); run `node android/restore-icons.mjs` before
  building with `android/build.sh`.
- `windows/` — Windows admin app (Electron).
- `scripts/` — Deployment helper scripts.

## How deployment works

- **Website:** Cloudflare Pages is connected to this GitHub repo. Every push
  to `main` runs `node build.mjs` and publishes `dist/` automatically.
- **API/database:** The Cloudflare Worker `a1-decoration-store` + D1 database
  `a1-decoration-store-db` serve `/api/*` (products, sign-in, admin). The
  website talks to that API; product photos are served by Pages.

Checkout collects an optional delivery address and message for the store
(saved on the order, shown in admin/APK and on the order page; edits after
the order link is prepared PATCH the same order). The storefront has an
English/हिंदी toggle (UI only, saved on the customer's device).

Live store: https://aonegiftsanddecor.pages.dev/ (admin at `/admin`,
catalogue PDF maker at `/PDF`). The old `a1decor.pages.dev` domain only
redirects/transfers sign-in and must not be deleted — old order links
depend on it.

**Backup/restore:** see [`BACKUP.md`](BACKUP.md). The database (products,
customers, orders, uploaded photos/videos) lives in Cloudflare D1 and is
not in this repo.
