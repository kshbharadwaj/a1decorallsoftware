A1 Decoration Admin v2.0 - Native Windows App
========================================

WHAT THIS IS
------------
A proper native Windows program (single .exe, premium pink UI, product photo cards).
It is NOT a website wrapper - there is no browser, Electron or WebView
inside it. It talks directly to the A1 Decoration store
(live store: https://a1decor.pages.dev)
the same way the native Android
admin app does.

HOW TO RUN
----------
1. Copy A1-Decoration-Admin.exe to the Windows PC (send it on WhatsApp,
   pen drive, anything). Nothing to install, no extra files needed.
2. Double-click it.
3. Windows SmartScreen may show a blue warning because the app is not
   code-signed. Click "More info", then "Run anyway". This is normal
   for unsigned apps.
4. Sign in with the same admin username and password you use in the
   admin panel / Android app.
5. Tick "Remember me" if you want to stay signed in on that PC.
   The session is stored encrypted with Windows DPAPI (tied to that
   Windows user account). Your password is never stored.

WHAT YOU CAN DO
---------------
- Dashboard: total products, live products, categories, customers,
  Products section count, Decoration items count, plus tappable
  Low Stock (1-5 pieces left) and Out of Stock cards that open the
  matching product list (Show All Products clears the stock filter).
- Products: search by name/category/Order ID, filter by section
  (All / Products / Decoration) and by category folder.
- Add / Edit product: name, category folder (must select a folder
  for the chosen section, or + Create New Folder in the editor),
  Product or Decoration section,
  Order ID, selling price, MRP, stock, live on/off, description,
  and a product photo (Choose Product Photo). Double-click a product
  to edit it. Delete asks for confirmation first.
- Folders: + Add New Folder, Delete Folder (empty folders only),
  double-click a folder to see only its products.
- Customers: Monthly Logins card (This Month / Previous Month chips,
  big month heading, Owner/Developer sign-in breakdown), plus name,
  mobile number, joined date, WhatsApp button.
- Settings: account details (Developer/Developer Access for the
  developer login, Owner/Owner Access for the owner login), Change
  Password card for the owner only (developer password is locked, so
  no card is shown for that login), Dark Mode, Open Live Store,
  Refresh, Sign Out (asks "Are you sure?" first).

REQUIREMENTS
------------
- Windows 10 or 11, 64-bit.
- Internet connection (the app loads live store data).
- No installation, no DLL files, no admin rights needed.

SOURCE CODE
-----------
main.cpp, app.rc, app.manifest, app.ico, logo.png and build.sh are in
this folder. Build on Linux with mingw-w64:  ./build.sh
