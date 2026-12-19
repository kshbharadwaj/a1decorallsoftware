# A1 Decoration — All Software

Complete software for the A1 Decoration store (Khatima): live store website,
admin panel, backend API, native Android admin app and Windows admin app.

## Structure

- `site/` — Store website + web admin panel (HTML). `images.json` holds the
  153 catalogue product photos as base64 text; `build.mjs` decodes them.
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

Live store: https://a1-decoration-git.pages.dev/
