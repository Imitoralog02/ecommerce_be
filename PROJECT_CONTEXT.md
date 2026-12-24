# Backend project context

Repository: D:\app\srcvscode\ecommerce_be

## Latest task: live admin demo parity

User requests all live admin layouts/functions follow the detailed demo.
Confirmed KEEP COD/manual shipping and in-app notifications only. No electronic
payment/carrier/push integration. Existing dirty work in both repos preserved.
No agents/commit/PR. Required clean-code-context skill absent; supplied workflow
followed. Admin staging/backups/logs are ignored .demo-parity.local, guarded by
exact paths and SHA256; old runtime plans must not be rerun.

Implemented CatalogWorkspaceController (real stock/product aggregates, globally
paged multi-warehouse matrix, publication-only PATCH, atomic banner order/state),
WorkspaceReportsController (UTC range/current/previous/daily/verified COD/source/
products/areas, customer order summaries and delivered product units). Order
search supports customer/payment/date plus tab statusCounts, retaining old API
wrappers. Only exact GET aggregate /admin/orders/product-sales is added for
CATALOG; tests prove private order/history/customer routes remain denied.
Auth CustomerWorkspaceController adds global directory groups/search, manual
membership tiers/points with audit, transactional actor/customer locks and UUID
retries; receipt lookup supports reopen recovery. Auth V8 creates memberships/
events only. Customer ModerationWorkspaceController gives global review/ticket
search, filters and matching summaries in REPEATABLE_READ. Read model details:
docs/admin-workspace-api.md. Main customer/order/stock records were not mutated
for verification, no seed was run. Points do not imply money or redemption.

Checks: 101 React tests in admin, TypeScript/lint/build pass; 32 targeted real
PostgreSQL tests across 10 suites pass with zero skips on generated disposable
DBs only. Includes banner stale-order rejection, no stock hold multiplication,
UTC date boundaries/zero-fill/COD evidence, scope isolation and concurrent point
retries/recovery. Auth/Catalog/Order/Customer bootJars built.

Runtime deployed with fresh PID/creation-time/command hash/JAR SHA256 guards:
Auth8081, Catalog8082, Order8084, Customer8086 run current JARs. Gateway8080,
Cart8083, Notification8085 retain original processes. Auth V8 ran after a
verified pg_dump backup; user count/roles/enabled/security_version compare
unchanged. Auth was subsequently refreshed alone for receipt lookup, preserving
all six other listeners. Initial/final artifacts are recorded in admin
.demo-parity.local/{initial-deployed,deployed}.json. All 7 health endpoints UP;
admin localhost:5173 returns200; new routes deny anonymous requests.
Native Chrome verification reached sample UI then API mode, which showed login.
No credentials were entered/submitted; authenticated live visual acceptance is
pending user sign-in, not a claim from this task. No further backend blocker.
Next: user logs into API mode and reviews the changed pages. Do not fabricate
device/funnel/profit/bank figures for unavailable sources.

## Previous task: server-wide admin order and warehouse search

Implemented OrderRepository.searchVisible + enhanced admin orders GET with
keyword/status, filtered totals and status summaries; ABANDONED remains hidden.
New WarehouseRepository.searchStock and GET /admin/warehouses/{id}/stock/search
provide filtered pages/quantity summaries across the selected warehouse, leaving
the old array stock endpoint intact. Shared AdminSearch handles Vietnamese
accent/case folding, 200-character bounds and literal LIKE wildcard escaping.
Queries use bind parameters and stable ordering, with page/count/summary read
in one REPEATABLE_READ transaction. No migration or business mutation changes.

Changed paths: shared-kernel/.../admin/AdminSearch.java;
order-service/.../{fulfillment/AdminOrderController,ordering/OrderRepository}.java;
catalog-service/.../admin/{WarehouseController,WarehouseRepository}.java;
tests PostgresAdminSearchTest and PostgresStockSearchTest;
docs/admin-order-warehouse-api.md. Previous dirty work retained by SHA256 guards.
Frontend admin adapters/UI/tests/docs updated in its separate repository.

Checks: 14 PostgreSQL search/warehouse/admin-operation tests pass (none skipped)
using PostgresTestDatabase-generated databases only; Order/Catalog bootJars built.
90 React tests, TypeScript production build and ESLint pass in admin. Approved runtime activation completed: Catalog8082 and Order8084 now run the
fresh JARs (previously bootRun), both UP; the five other service processes are
unchanged. Hash/PID-guarded plan and results are in admin
.server-search.local/{runtime-plan,deployed}.json. Do not use stale bootRun/PID
metadata to restart them. No migration, seed, main business-data or session
change. No blocker; next step is user review in the running admin.
No agents, commit or PR. Skill still absent at the supplied paths.

## Previous task: frontend emulator startup display recovery

User reported normal Android app showing only emulator wallpaper. Diagnosed on
existing Pixel_6_API_35 emulator-5554: MainActivity foreground, Dart main runnable,
no startup exception/paused isolate, widget tree already built OnboardingScreen.
SurfaceView/window present but not displayed. Cold launching app reproduced it;
Impeller-disabled/software-rendering diagnostic launches also failed. Rebooting
the existing emulator restored display with default renderer. Observed onboarding,
then Home using Bỏ qua, then another normal cold launch displaying Home (6800ms).
This supports stale emulator compositor/surface state; exact graphics-driver root
cause was not determined. No application source/Android setting/APK changes, wipe,
uninstall, database/business mutations or backend/admin restarts. Only normal
onboarding-seen preference changed via UI. Temporary diagnostic adb port forward
was removed by reboot. Existing app data preserved and AVD left running on Home.

Frontend README.md and its own PROJECT_CONTEXT.md updated via hash-guarded writes;
whitespace check passed. App test suite not rerun for runtime/documentation-only
recovery. Older acceptance/test counts below remain historical. Skill still absent
at user-specified paths; followed supplied workflow. Computer Use used for emulator
inspection/skip onboarding. Ignored doc staging/originals in backend
.local-runtime/emulator-startup-recovery. No pending blocker or new deployment.

## Previous objective: main OWNER acceptance

Updated 2026-12-24. User reset their own password and logged in OWNER. Main
Android API35 app/admin flow PASSED (6m28s): selected-cart checkout, fulfillment,
COD130000/events, review/admin reply, return/manual refund100000, support reply,
single-QA-customer announcement/read. Real OWNER actions through browser UI;
only generated QA CUSTOMER credentials used in scripts/native test. Never mint
OWNER tokens or reset their password. No actual payment/carrier/push.

QA run d620443f367f, product QA-d620443f367f (ID
d3445d9a-a887-48b2-a37c-cc60af9a1ec7), default-warehouse10 then9 after delivery.
23 customer/privacy API checks passed: actual JPEG upload/snapshot, ownership
and anonymous denials, COD/refund/cart/inbox. OWNER viewed private ticket photo
on24Dec continuation. Manual QA COD order created in OWNER UI, cancelled by QA
buyer API: CANCELLED/payment VOID, available9, cart preserved, ADMIN/MANUAL_ORDER.
Keep tagged business/audit records. QA product hidden, category hidden, voucher
and flash sale draft/off; customer listings exclude all QA items.

Fixed resource-loader stale rows/errors, private-photo lifecycle, admin recovery
UI (user completed it), Sidebar OWNER label and UTC report date serialization.
77 React +TS/lint/build pass;11 PostgreSQL Order/Customer report tests pass;
20 targeted Auth/OWNER/reset passed earlier. Historical216backend/417Flutter and
isolated E2E are earlier evidence, not rerun full suites now. Reports verified
in actual UI: UTC date text, COD130000/refund100000. Only Order/Customer JARs
replaced after guarded backup; no new migration/seed/reset.

Current runtime differs from old manifest: current processes use bootRun
on8080-8086; admin5173, real API mode and OWNER session confirmed in Chrome.
Do not stop/restart these or rerun old upgrade/deployment scripts using stale
PID metadata. Catalog V11/Order V7 already deployed (38 migrations/64 tables).
Fresh5-DB backup before QA was restore-verified:
frontend .dart_tool/main-owner-acceptance/backup-20261223T193431Z.
Pre-QA row hashes compared across64 tables after fresh restore into5 guarded
reference DBs: business rows unchanged;1 transient password-reset challenge
cleaned up, no reversal. Reference DBs removed by exact name/OID guards. Main7
UP,5173 proxy matched,33 public products, warehouse totals/holds match, ledger/
payment/integrity checks pass. OWNER settings/audit/self-role guard observed.
Remaining main coverage: staff permission writes, secondary-warehouse transfer,
activating/redeeming QA promotions, banner/config writes. Do not claim100%.
See frontend MAIN_ACCEPTANCE_REPORT.md for exact coverage.

Native test integration_test/main_owner_acceptance_test.dart requires explicit
E2E_MAIN_ACCEPTANCE=true and QA guards. User-owned Pixel_6_API_35:5554 stays running.
Task-created .e2e package removed; normal installed app/AVD5554 preserved.
Current normal APK rebuilt outside this continuation at18:06 and differs from
old backup; aapt confirms com.ecommerce.app.ecommerce_fe / NÉORA. Kept newer
artifact, no overwrite. Never distribute ignored test APK/private fixtures.
Evidence: frontend .dart_tool/main-owner-acceptance/{native-main.log,
customer-privacy-results.json,manual-cancel-results.json,reports-tests.log,
admin-tests.log,report-deploy.log,preservation-results.json,current-integrity.log,
current-health.json,hidden-fixture-results.json,android-cleanup.json}; private
files must never be printed/shared.

No agents/commits/PRs. Preserve unrelated dirty work. clean-code-context skill
absent at repo/Codex-home paths; follow supplied continuity rules directly.
Backend/admin external edits use exact-path SHA256 guards (edit.cjs), no tree copy.
Saved context is not permission for new external actions.

## Architecture and preserved behavior

Five PostgreSQL17 databases at127.0.0.1:5433, role ecommerce, credentials in ignored
.env. Cart/cache Redis6379; Kafka9092 lifecycle events; Mailpit local development.
Schema-qualified JDBC, Flyway history in public. Cross-service IDs checked via
APIs/integrity tools; no cross-DB FK or shared customer password/profile copies.
New admin/storefront/support/inbox structures are described by generated
docs/erd/{auth,catalog,customer,order,notification}.md, refreshed after migrations.
Applied versions: Auth7/Catalog11/Customer8/Order7/Notification5 (38 files).
Next versions8/12/9/8/6; NEVER rewrite applied SQL or repair checksums to hide edits.

Reservation batches/fingerprints/state fence late reserve/release/finalize; stock
and sale quotas share transaction, append-only stock ledger retained. Imported
UUID variants resolve by product/size/color, not assumed canonical ID. No stock
rewrite/reseed: catalog previously expanded from8 to33 products with25 additions,
90 stocked variants; source in Flutter tools/catalog. Read current data before
maintenance; historical counts are not permission to delete/reseed anything.

Order money equations, coupon claims, event sequence/immutability and leased outbox
retained. COD collection + delivery + event atomic, exact amount/reference/admin
required. Legacy unverified receipts stay honest. Cart revision/quote fingerprint
and selected cartItemIds protect checkout; unselected rows remain. Deterministic
retry recovery prevents accidental duplicate purchase, no silent re-quote commit.
Customer media owner-only; review publication copies only consented owned photos;
reviews require delivered owned variant. Returns require owned DELIVERED order,
earliest authoritative delivery event within30days, exact quantities/variants,
private evidence, state audit and bounded/manual external refund/exchange record.
No automatic payment/stock/carrier side effects were introduced.

## Maintenance and backups

Use README.md, docs/database.md, scripts/database.ps1
Initialize/Status/Check/Backup/Restore/ERD and postgres-tools.ps1. Existing populated
main uses additive Flyway; Initialize/seed/restore over existing tables is not a
routine update. Tests use isolated DB names/OIDs. Never remove old Redis keys just
because their users are outside current PostgreSQL records.

Historical cleanup17Dec removed exactly34 explicitly selected sample accounts;
protected real account/order/dependents and immutable history stayed. Main DB OIDs
at that checkpoint: Auth50851/Catalog51012/Customer51173/Order51321/Notification51445.
Those are preservation references, not deletion scopes. Older verified dumps in
D:\PostgreSQL contain5 canonical SQLs, README.txt and history-20261216.zip; they
predate later media/review/return/admin migrations. No new backup publication was
performed by this task. Restore only to NEW EMPTY DB and migrate/verify there.
Do not treat old dumps as current schema or publish private backup contents.

Backup generator uses pg_dump custom + pg_restore ordered readable SQL, verifies
full restore before publication, keeps functions before triggers without parsing
SQL bodies/data. Historical archive prefixes sample-cleanup-20261217-068eac0d and
sql-layout-20261217-38f5c927 preserve source/restore reports. Ignore private dumps,
tokens, local logs and .env in Git. Preserve extensive earlier dirty work.

## Remaining scope and next step

Current main deployment and acceptance status is in the active block above.
Manual orders and multiwarehouse are complete. Not implemented: loyalty,
editorial/outfit CMS, traffic/funnel/cost/profit/bank reconciliation, phone push/
scheduled dispatch, payment/carrier integration, automatic refunds/restock/exchange
orders, real-time chat/AI stylist. Agree operating/retention rules first for those.
clean-code-context skill absent at repo/Codex-home paths; supplied user workflow
followed directly. No agents, commits or PRs requested.

Current changed paths: OrderReportsController.java; RefundReportController.java; PostgresAdminOperationsTest.java; PostgresReturnIntegrationTest.java; PROJECT_CONTEXT.md. Targeted tests use disposable DBs; old preservation baseline is historical.
