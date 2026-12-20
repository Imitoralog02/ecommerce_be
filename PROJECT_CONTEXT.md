# Project context

Updated: 2026-12-21
Repository: D:\app\srcvscode\ecommerce_be

## Selected-item cart checkout (2026-12-21)

User requested a product-only scrolling cart, individual checkboxes and fixed
price panel. Implemented in separate Flutter repo; its context has UI/state paths.
Frontend sends selected cartItemIds on quote/create, shows only selected checkout
lines and retains unpurchased cart rows after success. Buy Now selects its variant.

Order API now accepts optional cartItemIds on OrderQuoteRequest/CreateOrderRequest.
OrderService filters the authenticated cart before pricing, quote fingerprint,
expected quantity/revision validation and order persistence. Null keeps earlier
client behavior; empty/duplicate/unknown selections cannot fall back to all items.
Unselected unavailable rows do not block the chosen subset. OrderIdempotency binds
provided selection order-independently while preserving old fingerprints when
omitted. Existing worker cleanup already removes only purchased ID/revision rows.
No database migration or schema change required.

Changed ordering/OrderQuoteRequest.java, CreateOrderRequest.java, OrderService.java,
OrderIdempotency.java; added OrderSelectionTest.java. Updated
 docs/flutter-api-contract.md. 53 Order tests passed with no skips, including
Postgres tests against disposable databases; bootJar built. Frontend all 167 tests
passed, analyze clean and APK built. Replaced only Java Order listener on 8084
with tested JAR and verified health UP; Gateway/Catalog left running. Runtime PID
and logs are in frontend ignored .dart_tool/cart-selection. No real order/account
mutations for testing. No commit/PR. Preserve earlier inventory fixes. Next:
install the new frontend APK/restart app and check chosen-item checkout on device.

## Stock lookup fix for imported catalog (2026-12-19)

New 25 products were incorrectly reported sold out because the frontend import
script assigned UUID variant IDs; InventoryService only looked up canonical
IDs. Existing 90 rows had stock 20. Fixed lookup to resolve the persisted variant
identity by unique product/size/color, keeping UUIDs, balances, reservations and
append-only stock history intact. No application database data rewrite/reseed.

Changed catalog inventory InventoryRepository (findIdByVariant and legacy batch
matching), InventoryService (availability/reserve/release/finalize), and
InventoryManagementService (create/lookup reuses existing identity). Added unit
regressions for imported/inactive variants and a PostgreSQL lifecycle regression
for availability/reserve/retry/release/finalize/idempotent variant creation with
a UUID identity and balanced ledger. 37 Catalog tests passed, no skips; all DB
integration tests used disposable databases through PostgresTestDatabase.
:catalog-service:bootJar passed. Existing main data was not used for test writes.

Replaced only Catalog's Java listener at 8082 with the tested JAR after temporary
API verification on loopback 8382. Gateway 8080 remained running. Verified all
90 new variants through the live Gateway return available=20; DB total stock
remains 1800. Main catalog process/logs are recorded in the frontend's ignored
.dart_tool/stock-fix. Temporary verification process stopped. Other services and
infrastructure remain running. No real purchase/order mutation was performed.

Frontend tools/catalog/build-catalog.mjs and import-products.sql now generate
canonical IDs for future imports; verified the SQL in a separate disposable DB
(90 canonical IDs, idempotent rerun preserves stock changes), then dropped that
verified temporary database. No Flutter app source/APK change was needed. Both
repo whitespace checks pass. No commit/PR. Next: reopen product/cart in app to
refresh availability; use a disposable account for live checkout if requested.

## Catalog expansion (2026-12-19)

User requested 20–30 more products and distinct detail photographs. Added 25
new product IDs (prod_catalog_*) to the existing local ecommerce_catalog database,
for 33 total. SQL source and regeneration instructions are maintained in the
frontend checkout tools/catalog/README.md, products.json and import-products.sql.
95 bundled photographs from DummyJSON, 3–4 per new product, match API cover paths.
Frontend resolves alternate asset views by cover path; existing API/schema and
backend application code were not changed. Original 8 products retain one photo.

Started Docker Desktop; existing local infrastructure containers resumed.
Transactional additive SQL inserted 25 products, 90 variants, stock 20 each.
Before/after checks confirmed original product rows and old variant stocks were
unchanged. Existing stock-ledger trigger recorded opening stock. Repeated import
inserted 0, retaining 33 products and 1800 available across 90 added variants.
Do not reseed/reset this populated database. Other user/order data was untouched.

Launched the existing Catalog JAR temporarily on 127.0.0.1:8382; GET products
returned 33 total/25 new and product detail returned the expected bundled cover.
Stopped that temporary process. Normal Gateway/services were not started;
Docker remains running. Frontend analyze clean; all 160 Flutter tests passed.
Frontend handoff has implementation detail. No backend code migration/commit/PR.
Next: rebuild Flutter assets and launch normal local services for device testing.

## Latest frontend auth/startup fix (2026-12-18)

User requested fixing successful registration reported as failure, and blocking
startup session restoration. Completed in the separate frontend checkout
D:\app\admin\AndroidStudioProject\ecommerce_fe; its PROJECT_CONTEXT.md records
implementation detail. ApiClient.registerAccount accepts registration success
without persisting its returned tokens; unused session revocation is handled in
the background and cannot fail registration or clear a later login. main no longer
awaits restoration; NeoraApp starts it after the first frame via AuthViewModel,
which updates session-bound providers/profile when restored. Offline/invalid-token
handling retained. Deduplicated restoration, session-version fences and serialized
secure-storage writes protect newer login/logout from late async responses.

Changed frontend main.dart, core/network/{api_client,remote_repositories}.dart,
auth_viewmodel.dart, frontend context and new auth_startup_regression_test.dart.
All154 Flutter tests passed (16 new auth/startup tests); flutter analyze clean.
Applied6 files using current-source SHA256 guards; actual files match tested
staging; git diff whitespace check passed. Earlier checkout/cart/wishlist edits
were preserved. No backend application code/main data changed, no live account
creation/device E2E run, no commit/PR requested. Skill still absent; supplied user
workflow followed. Ignored staging/originals/logs: .local-runtime/frontend-auth-fix
and .local-runtime/frontend-auth-originals. Next: restart app and test normal local
backend interaction when requested; both auth follow-ups are now completed.

## Previous frontend contract fix (2026-12-18)

User requested fixing checkout, wishlist and cart to match backend. Implemented
in D:\app\admin\AndroidStudioProject\ecommerce_fe; that project's own
PROJECT_CONTEXT.md records changed areas and verification. Backend code and main
data were not changed. FE sends the displayed quoteFingerprint and each item's
revision; does not silently requote before submission. On HTTP409 it refreshes
cart/quote and waits for explicit reconfirmation. Quote races/loading guarded.
Unavailable cart items remain removable, excluded from purchase totals, blocked
by UI/use case/repository. Missing wishlist product keeps its productId with an
unavailable removable row. A successful cart refresh clears stale sync errors.
VN/EN UI labels added. Existing COD lookup/abandon recovery remains covered.

Staged source passed flutter analyze --no-pub and all138 tests (11 new regression
tests). Applied19 frontend files via hash-guarded writes after clean Git baseline
ee407b94ff265af0490ade6203f97c3154fbb74b; external-path approval succeeded. Git
diff whitespace check passed. No physical device/live API/data mutation test run.
Ignored staging/originals/logs are under .local-runtime/frontend-contract-fix and
.local-runtime/frontend-contract-originals. No commit/PR requested.
Registration/logout and startup follow-ups were completed in the latest section.

## Prior static review (2026-12-18)

User asked what features still need improvement/fixes. Completed a static review
of current backend and frontend at D:\app\admin\AndroidStudioProject\ecommerce_fe.
No application source/database changed and no new business tests were executed.
The test results below belong to earlier work, not this review.

Confirmed integration gaps in frontend core/network/remote_repositories.dart:
checkout omits quoteFingerprint and item revision, and discards its last quote
response; wishlist maps product=null through productFromApi and fails for an
unavailable item; registration still awaits logout, whose failure propagates as
registrationFailed after account creation. api_models.dart cartFromApi and
CartItemEntity omit backend available/revision. main.dart awaits restoreSession
before runApp (network timeout may delay first frame). Auth registration catch
still reduces backend errors to one generic message. Password reset, Flash Sale,
promotion APIs ARE now connected; do not repeat older claims that they are absent.

Further improvements: auth/Gateway login rate limiting (none found in reviewed
Java), pagination for user order/notification lists (currently unbounded SQL),
Kafka persistent storage, client release signing (currently debug). Payment cards,
returns, reviews, support and wallet still use mock/local repositories; distinguish
local history/search features from missing server-backed business features.
Next suggested work: fix checkout contract + unavailable cart/wishlist, then auth
error/startup flows. Frontend writes require the applicable external-path approval.
Skill remains absent at both configured paths; supplied workflow used directly.

## Previous completed work

Latest user request (18/12): write project startup README. COMPLETE. Updated the
existing README.md in Vietnamese with Windows/PowerShell prerequisites, .env,
Docker infrastructure, initial build/Initialize/Flyway, separate fresh-empty
restore path,7 explicit bootRun terminals, health/read-only catalog checks,
Flutter connection, daily start/stop, pgAdmin, backup/test commands and common
errors. Existing populated databases use Flyway; never restore over existing
tables/reseed current8 products. Documented backup before new migrations and
that smoke-api creates data; prefer isolated integration scripts for testing.
Changed paths only README.md and this handoff in this task. No application or
database changes. Verified13 PowerShell code examples parse,7 Gradle service
modules/script paths exist, all Markdown links/heading/fences and whitespace pass.
No service startup/business tests run for documentation-only work. Runtime Java
preflight not completed; JAVA_HOME is unset in this tool environment. README
explains configuring JDK21/JAVA_HOME. Next: follow README startup when requested.
Skill still absent at both instructed paths; followed supplied workflow directly.

Previous request: rearrange the5 SQL exports so tables/columns precede functions
and triggers, preserving restore/Flyway. COMPLETE. Changed scripts/database.ps1
Backup generator and docs/database.md; published5 verified SQLs + README in
D:\PostgreSQL. Main databases, app code and all26 applied migrations unchanged.
No new migration required for export formatting. Details below.

User explicitly authorized removing exactly 34 sample accounts/dependents, keeping
8 products and ALL data of the remaining account, backing up first, returning
stock/Flash Sale holds and removing unused tables/columns/code. COMPLETE on main.
No permission question remains. No agents/commit/PR requested. Preserve extensive
pre-existing dirty Git state; do not reset or treat all changes as this cleanup.
The clean-code-context skill was absent at both instructed repo/Codex-home paths;
followed supplied workflow directly. Keep secrets/private dumps out of Git/output.

## Architecture and ownership

Seven services: Gateway8080 stateless, Auth8081, Catalog8082, Cart8083 Redis,
Order8084, Notification8085, Customer8086. Five PostgreSQL17 Docker databases on
127.0.0.1:5433, role ecommerce; credentials only in ignored .env. Docker access
requires elevated tool execution on this host. Redis6379/Kafka9092/Mailpit local.
Main application services were idle; maintenance processes stopped after work.
Normal runtime workers remain enabled by default when services start.

- ecommerce_auth: account.users; session.refresh_sessions;
  recovery.password_reset_challenges. Java account/session/recovery.
- ecommerce_catalog: product.products/product_sizes/product_colors + product_details
  runtime view; inventory.inventory_variants/inventory_reservations/
  reservation_batches/stock_movements; flash_sale campaigns/offers/allocations/holds.
  Java product/inventory/flashsale.
- ecommerce_customer: customer.customer_users (lock/parent, not copied Auth profile),
  address.shipping_addresses, wishlist.wishlist_items. Java address/wishlist.
- ecommerce_order: ordering.orders/order_items/order_events; promotion.promotions/
  promotion_claims; payment.cod_collections. Java ordering/fulfillment/promotion/
  payment/integration. Fulfillment is logic, history uses the unified order_events.
- ecommerce_notification: inbox.notifications. Java inbox/integration.

29 physical tables: 23 business + 6 technical (5 Flyway histories + Customer parent).
One runtime view. FK within owning DB only; cross-service IDs checked through APIs
and integrity tools. JDBC names are schema-qualified, Flyway default-schema public.
PgAdmin registration is Ecommerce Local / 127.0.0.1:5433; saved native PG connections
on5432/5434 are different servers. No pgAdmin GUI was operated. Refresh its tree.

## Current data and preservation

Accounts35->1, orders/markers67->1, addresses55->1, wishlist66->0, notifications87->1,
order_events154->2, COD66->1, refresh sessions12->7. Retained account/order/full
contents match protected before-state hashes; no new sample data inserted.
Products8/sizes27/colors15/variants50 unchanged. Promotions3/campaigns2/offers6/
allocations6 and definitions unchanged. Retained real order CONFIRMED/RESERVED:
1 stock hold +1 batch, 1 item/COD, 2 historical events; legacy evidence flags stay
honest. Do not rewrite retained snapshots or invent collection/purchase history.

Returned34 sample stock units via8 aggregated ADJUSTMENT/MAINTENANCE ledger entries;
original50 OPENING/MIGRATION rows remain immutable. Available965->999, held35->1,
available+held remains1000. Flash Sale quota86->90/capacity90, holds4->0.
Deleted5 sample Redis carts; all14 outside-group values unchanged. Do not delete
these older keys just because their users are outside current PostgreSQL records.
Main DB OIDs unchanged: Auth50851/Catalog51012/Customer51173/Order51321/Notification51445.

## Applied Flyway and code cleanup

Current versions Auth6/Catalog7/Customer4/Order5/Notification4 =26 migration files.
All21 pre-cleanup files retain exact original SHA256; NEVER edit applied migrations,
clean/repair checksums, or paste V1/V2 into a populated database. NEXT versions:
Auth7/Catalog8/Customer5/Order6/Notification5, only where a change is needed.

This cleanup added V6 Auth, V7 Catalog, V4 Customer, V5 Order, V4 Notification:
removed7 retired import-receipt tables + empty migration schemas; Order removed
3 legacy publication-marker columns and estimated_delivery_legacy + empty
fulfillment schema. Current ETA remains DATE, event publication uses order_events.
Old structures/data are in verified pre-cleanup dumps, not erased from backups.

Removed old Order record publication fields/fulfillment read-list; constructor
callers/tests updated. Removed retired repository publication/history queries and
legacy coupon lookup. OrderEventRepository remains canonical history/outbox.
Removed one-time closed-batch import from migrate-databases.ps1 and old snapshot
compatibility mappings from postgres-tools.ps1. PromotionSeeder opt-in only inserts
missing definitions, no upgrading/rewriting older coupons. Runtime reconciliation,
stock ledger/event immutability/FKs, seed defaultsfalse/inventory0 remain intact.

## Business behavior and limits

Durable Catalog reservation batch/fingerprint/state fences late reserve/release/
finalize retries; stock/quota share one transaction. Append-only stock ledger also
captures direct SQL availability changes. Admin adjustment uses unique operation
key/reason/actor; variant size/color FKs are deferred. Ordered event outbox uses
lease/fencing/retry and broker ACK, Notification dedups event IDs; no exactly-once
promise. Money/item totals, coupon claims and cancellation release are transactional.
COD collection + DELIVERED + event is atomic and requires amount/reference/admin.

Cart revisions fence consume; old JSON defaults0. QuoteFingerprint + expected item
revision prevent unnoticed price/cart changes WHEN clients send them; fields remain
optional for old clients. Idempotency checks existing order before last coupon use.
Auth reset/session checks, unavailable cart/wishlist removal, admin product/stock/
sale/promotion APIs, owner/admin history/payment endpoints are implemented/tested.
Frontend is outside this repo and wasn't updated: new clients must send quote/
revision and codCollection for DELIVERED, handle available=false.

Scope excludes online payments/returns/refunds/reviews/loyalty/multiwarehouse.
No carrier integration/pickup-location workflow/DLT replay API. Catalog rating/
review_count/sold_count remain existing metadata, no fabricated review/sales ledger.

## Backup, verification and local artifacts

D:\PostgreSQL contains only5 canonical ecommerce_<service>.sql full SQL dumps,
history-20261216.zip and README.txt. Current dumps use native pg_dump CUSTOM in
temporary container files, then pg_restore --use-list to emit readable SQL. TOC
reorders trigger functions + function comments/security labels immediately before
the first trigger; ordinary functions retain original dependency placement.
Current9 functions all return trigger, so all tables/columns precede functions.
Reading order: SET, schemas/tables/views, data, keys/indexes, trigger functions,
triggers/remaining FKs. No SQL body/data parsing or manual dump copies maintained.
SET/psql directives remain for correct restore. Temporary archives cleaned in
finally. Current5 files fully self-restored; ALL schema/every table row including
Flyway matched main. Restore only into NEW EMPTY DB, not Query Tool.

ONE history ZIP now has3046 entries: all3035 previous entries unchanged and11 new
entries under sql-layout-20261217-38f5c927/. New entries preserve the5 pre-layout
SQLs + old README, database-before.ps1,26 migration hashes, publication-before
hashes and restore/Flyway verification + manifest. Earlier sample-cleanup prefix
sample-cleanup-20261217-068eac0d/ still contains5 pre-purge full SQLs, Redis/TTL +
fixed scope, original source snapshots, old exports and preservation/test reports.
SHA256: 7313BAAA46148DB621F31F09332A81B858908F49D6FB0CB6A06B335FC69C1D6B.
Updated using staging, every old/new entry SHA256 verified, atomic File.Replace.
Private loose copies/helpers/libraries removed only after archive verification.
Historical ZIP contains sensitive private data; do not print/unpack into Git.
Existing ignored before-postgres.archive.gz is untouched.

Ignored reports: .local-runtime/cleanup-samples-20261217-068eac0d/{verification,
final-report,sync-report,tests,archive-manifest,archive-result}.json. Purge/Capture
must NOT be rerun: fixed before-state guard intentionally no longer matches.
Exact one-time procedure/scope is archived, not maintained as another app utility.

-137 unit/JDBC/Flyway tests passed,0 failures/errors/skips, all service JARs built.
- Full API MultiInstance PASS202612171939530f0992 on isolated DBs, including admin
  maintenance/COD/history/coupons/stock, integration resources cleaned.
- Restored BEFORE5 into tracked rehearsal DBs, checked31 old table full-row hashes,
  purged bounded34user/66order IDs, then migrated;24 protected row sets match.
- Main exact rehearsed procedure + migration20261217194542 succeeded;24 protected
  row sets and original ledger matched. All integrity counters0, Redis14 unchanged.
- Current Flyway API validate passed on all5 mains; fresh5 databases migrated from
  current source have schemas identical to main. Native dumps restored identical.
- All10 owned fresh/rehearsal databases removed after exact name/OID checks; no
  owned temporary DB remains. No reset/recreation of main databases occurred.
- Final server listing contains exactly the5 ecommerce service databases. All5
  exported SQL SHA256 remain stable; D:\PostgreSQL has exactly7 files. PowerShell
  parsing, documentation links/fences and git diff --check passed (only existing
  Git LF/CRLF conversion warnings).

SQL layout verification: .local-runtime/sql-layout-20261217-38f5c927/verification.json
and publication.json; archive-manifest/result.json preserve audit metadata. All5
new SQLs restored with every schema/table/row identical; functions after tables
and before triggers checked. Actual Flyway API validate passed on5 mains and all26
applied SQL file hashes unchanged. All integrity counters0, only5 project DBs and
no verification DB remaining. Main OIDs remain the identifiers above. No Java/app
changes in this task, so did not rerun137 business tests; targeted5 restore checks,
Flyway validate, PS parsing/whitespace/docs checks cover the change. Future Backup
keeps this layout automatically; preserve its restore-before-publish validation.

## Maintainer entry points / next step

One guide docs/database.md; API docs/flutter-api-contract.md; regenerated module
ERDs docs/erd/{auth,catalog,customer,order,notification}.md. Applied migrations are
historical source; use ERD/dump for final structure, not one V1 alone.
scripts/database.ps1 Initialize/Status/Check/Backup/Restore/ERD; postgres-tools.ps1
shared integrity/snapshots; migrate-databases.ps1 optional prefix/BackupDirectory,
worker/seed/Auth cleanup/Kafka listener/bootstrap off during maintenance and caller
environment restored. No legacy import helper remains. Test scripts create isolated
DBs and clean tracked names/OIDs. Seed ONLY isolated demo/test infrastructure;
do not reseed clean main. Build/bin/.gradle ignored outputs are normal artifacts.

No implementation blocker or pending approval. Start normal services when needed.
For future source changes, use NEW migration versions and verified backups first.
