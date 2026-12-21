# A1 Gifts & Decor — Backup & Restore Notes

What must survive, where it lives, and how to bring it back. Nothing here
contains passwords or tokens; never add any to this repo (it is public).

## The pieces

| Piece | Where it lives | In this repo? |
| --- | --- | --- |
| Store, admin, PDF maker, order page | Cloudflare Pages `aonegiftsanddecor` | Yes: `site/`, built by `node build.mjs` into `dist/` |
| Old domain + sign-in transfer | Cloudflare Pages `a1decor` (redirects/transfers to the new domain) | Transfer code in `site/*.html` |
| API | Cloudflare Worker `a1-decoration-store` | Yes: `worker/worker-template.js` (build with `node scripts/build-worker.mjs`) |
| Database (products, customers, orders, logins) | Cloudflare D1 `a1-decoration-store-db` | Schema only: `worker/schema.sql` — **data is not in the repo** |
| Product photos/videos added in admin | Inside D1 (`products.media_json`, `products.image_data`, `media_chunks`) | No |
| 153 catalogue photos | `site/images.json` + `site/catalog-images-*.json` (base64) | Yes |
| Android admin app | GitHub Release tag `v4.0` (auto-update) | Source: `android/` |
| Windows admin app | GitHub Release tag `v4.0` | Source: `windows/` (EXE loads the live web admin) |
| Catalogue PDF maker edits/prices | **Only in that phone/browser `localStorage`** (`a1_catalog_maker_v1`, `a1_catalog_overrides_v1`) | No — see warning below |
| Customer cart / wishlist / recently viewed / checkout address+message / Hindi language choice | Customer's own browser `localStorage` | No (by design); address/message are also saved on each order in D1 (`orders.customer_address/customer_message`) |

## Backup routine (do before any risky change, and monthly)

1. **Database (most important):** export the whole D1 database, including
   `media_chunks` — skipping it loses large product photos/videos:
   `npx wrangler d1 export a1-decoration-store-db --remote --output a1-db-YYYY-MM-DD.sql`
   Keep the file outside the public repo (it contains customer names,
   mobiles, password hashes and order details). Verify it is non-trivial
   in size and contains `CREATE TABLE` for `products`, `users`, `orders`,
   `media_chunks` before trusting it.
2. **Code:** this repo on GitHub (`kshbharadwaj/a1decorallsoftware`, branch
   `main`). It must stay public or app download/auto-update breaks, so it
   must never contain secrets, exports, or customer data.
3. **Apps:** keep the released APK/EXE files plus their checksums with the
   database export. Every publish must bump the Release **title** version
   or auto-update reports "up to date".
4. **Catalogue maker:** prices/edits typed into the PDF maker exist only on
   that device. Before changing phones or clearing browser data, download
   the generated PDFs and keep them; there is no server copy to restore.
5. Note the date of the last verified backup here or in the backup folder
   manifest. A backup that was never opened/checked is not a backup.

## Restore order

1. Create the D1 database, import the export (or `worker/schema.sql` for an
   empty start — the worker also creates `media_chunks`,
   `idempotency_keys`, `orders` and login-event tables on demand).
   `sessions` and `login_attempts` may be dropped safely: everyone simply
   signs in again. **Never drop `orders`** — WhatsApp order links shared
   with customers point at those codes permanently.
2. Deploy the Worker (`node scripts/build-worker.mjs`, then the deploy
   script) bound to that D1 database as `DB`.
3. Deploy Pages from this repo (`node build.mjs`, output `dist/`).
4. Check: store loads products, a product with a video plays, admin login
   works, an old order link opens, WhatsApp order creates a new link.
5. Keep the old `a1decor.pages.dev` domain alive: old order links and the
   sign-in transfer depend on it. Deleting it breaks links already shared.

## Known risks to remember

- `android/debug.keystore` is committed and the repo is public: anyone can
  sign an APK with the same key. Treat update authenticity accordingly and
  never rely on the keystore being secret.
- Admin/customer session tokens live in browser `localStorage`; any future
  script added to the pages must be trusted completely.
- Order links are permanent and show customer name, mobile and items to
  anyone who has the link (by design, for the shop). Do not shorten or
  recycle order codes.
- The catalogue PDF maker has no server sync; losing the phone loses edits
  that were not exported as PDF.
