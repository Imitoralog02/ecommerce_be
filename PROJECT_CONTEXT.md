# Backend project context

Updated: 2026-12-23
Repository: D:\app\srcvscode\ecommerce_be
Flutter: D:\app\admin\AndroidStudioProject\ecommerce_fe
Admin UI: D:\app\srcvscode\ecommerce_admin (not a Git repository)

## Active follow-up: acceptance and missing management

Updated:2026-12-23. User requested app↔admin acceptance and missing admin features;
confirmed emulator first and keep existing inventory in Kho mặc định. Source work
and functional checks are complete; deploying the new main runtime is BLOCKED on
direct user approval, not on implementation. See frontend ACCEPTANCE_REPORT.md and
backend docs/admin-order-warehouse-api.md for the reviewable result.

Implemented: actor-scoped atomic UUID create/replay/recovery (Catalog V10/Order V7),
server-priced manual COD using the existing checkout/promotion/reservation/worker
pipeline, customer cart preservation, ADMIN/MANUAL_ORDER provenance. Catalog V11
backfills existing available/held stock into default without changing aggregates or
old history; warehouse balances/holds/append-only ledger/deferred conservation,
confirmed transfer/adjust and active-warehouse guards. Auth policy covers warehouse
routes and staff access to non-admin-prefixed order events/payment.

React integrates manual COD quote/review/create, warehouse CRUD/stock/holds/ledger,
role-aware menus/actions with session fences, and actor/form-scoped sessionStorage
receipt keys (no body/PII/token). Reopening/reloading recovers committed results;
changed body409, unknown result uses same key and offers lookup. Phone pattern
tested with Chromium's Unicode-sets regex. Vite proxy target is optional/default8080.

Observed checks:216 backend tests (0failed/errors/skips), including concurrency and
V10→V11 data-preserving migration;417 Flutter unit/widget tests;63 React tests,
TypeScript/lint/build pass. Flutter analyze clean.8 real HTTP E2E groups passed on
7 isolated services/5 DBs, including private photos/refund/review/session revocation.
CUA browser created a test COD through quote/confirmation, observed ADMIN event then
inventory confirmation, and checked available/held stock in default/secondary test kho.

Native full functional scenario PASSED in49sec on API35: real login/gallery,
selected-cart checkout, admin delivery/COD, native review/shop reply, native return/
recorded refund, support reply and inbox/read. Final log:
.dart_tool/admin-e2e/android-functional.log.417 unit/widget tests remain green;
latest Flutter analyze clean. Capture-mode repeats had AVD disconnects/termination;
removed the unsupported screenshot/surface hooks from flutter-test functional mode,
and the latest run passed with emulator still connected. No images exported; do
not use the obsolete pull-screenshots.cjs. No physical phone/iOS/native-picker QA.
Real FlyToCart ParentData error fixed with Stack and a regression test. Test code
waits for enabled actions, scrolls lazy lists and creates a fresh campaign per order.

IMPORTANT Windows: Dart uppercases env keys. Use ORG_GRADLE_PROJECT_NEORA_E2E=true
for test .e2e package; old mixed-case property alone produced base-package APK.
Uppercase alias is implemented and verified with aapt. Earlier emulator tests used
base package; do not claim all emulator app data unchanged. Normal lib/main.dart
APK has since been rebuilt, verified as com.ecommerce.app.ecommerce_fe / NÉORA, API
10.0.2.2:8080, installed on the test AVD preserving app storage via -r. E2E package
removed; AVD gracefully stopped. Deliver build/app/outputs/flutter-apk/app-debug.apk,
never the credential-bearing ignored test APK. Matching checksum sidecar restored.

Main DBs have NOT been upgraded: Auth7/Catalog9/Customer8/Order6/Notification5.
New source expects Catalog11/Order7 (38 migrations/64 physical tables total).
Automatic approval review rejected replacing7 main JARs/applying migrations because
direct rollout approval was missing. DO NOT bypass or rerun upgrade-main.ps1 before
explicit approval. All5 main backups were restored and matched every schema/table/
row; located .dart_tool/admin-e2e/pre-upgrade-backup. Main JARs remain unchanged.
Host reboot at14:24 stopped old main services and emulator; main8080–8086/5174 were
not restored by this task. Before approved rollout, refresh backup/state as needed.

E2E services8280–8286, Redis6391 and Vite5274 were restored after reboot, by exact
manifest/OID/container/PID guards. Test DBs/topic/group unique to run. Secrets/fixtures
live only in ignored .dart_tool/admin-e2e/runtime/*.private.json; NEVER print them.
Read runtime/manifest.json for current identities. Test AVD Android_15_Test uses
emulator-5572, software SwiftShader/Vulkan off; check actual process before actions.
Latest emulator.json records Stopped/NormalApkInstalled/TestPackageRemoved. Test
backend/Vite remain available for review until approved main rollout and cleanup.

All external edits used explicit file lists and current-content/hash guards; no tree
copies, agents, resets, seeds, commits or PRs. Preserve unrelated dirty work. Backend
Git reads need escalation in this sandbox; disable optional locks. Admin has no Git.
ERD preview generated from E2E at .dart_tool/admin-e2e/erd-preview; main ERDs unchanged.

Current follow-up changed paths in this project: shared-kernel/admin/CreationRequests and PostgresTestDatabase; Catalog admin warehouses/creation lookup/config, V10/V11 and tests, create/inventory wrappers; Order admin manual/lookup/config, OrderService/Repository, V7 and tests; Auth AccountPolicyService/tests; Gateway routes; docs/admin-order-warehouse-api.md, admin-platform-api.md, database.md.

Next after approval: verify identities/artifact hashes/current DB versions, refresh
verified backup, load7 tested JARs and3 additive migrations, health/integrity/schema
checks, update canonical ERDs/main runtime metadata, then clean up only tracked E2E
resources by identity/OID guards. No money transfer, real customer messaging, external
push, bank/carrier integration or automatic restock was performed.


## Current objective and result

Implemented missing internal admin APIs and connected the existing React admin.
User chose in-app notifications first because FCM/APNs is not configured. Keep
NÉORA, purchasing logic, existing customer/order/catalog data and unrelated dirty
Git changes. No commit/PR, seed/reset, automatic money transfer, external push,
or real customer campaign/admin business writes were performed for verification.

Canonical current contract: docs/admin-platform-api.md; previous customer media,
reviews, returns and checkout contracts remain in their respective docs. New
admin packages exist in Auth/Catalog/Customer/Order/Notification. Shared admin
policy/audit helpers and Gateway routing updated. No new signing algorithm/key.

Auth V7: enabled/admin_scope/security_version, staff policy lock, notes/audit.
OWNER/OPERATIONS/CATALOG/SUPPORT scopes enforced server-side. AuthenticatedUser
adds tokenVersion with compatible3-arg constructor; JWT ver defaults0 for old
tokens. Per-service AccountPolicyFilter checks current Auth policy by original
Bearer, or local policy in Auth, with fail-closed503 on outage. AUTH_URL defaults
localhost8081; configure for containers/remote topology. Grant/lock/role change
increments security_version and revokes refresh sessions; policy rechecked after
staff lock. No self changes or removing last active OWNER. Staff grants only
registered accounts; no password creation/invites. Directory includes customers
without orders and omits credentials. Batch recipient verification excludes
disabled/non-CUSTOMER IDs and is restricted to OWNER/SUPPORT.

Catalog V8/V9: standalone categories/backfill from existing product groups,
ordered/visible/tree + cycle/use checks; rename updates product and banner
category targets. Product management requires existing category. Soft archive
requires inactive/no holds; restore draft, preserve rows/history. Public JPEG
catalog uploads require publish=true and UUID key, <=8MiB/20MP/1600px, quota200
images/200MiB per publisher. Normalizer strips source metadata. Same key/bytes
replays, other bytes409. Gallery1–8 distinct IDs AND payloads, ordered first
cover, image row locks prevent hide/attach race. Bound images cannot hide.
Public URL /api/v1/catalog-images/{id}; private media cannot be catalog source.
Banners have active/time/target/theme/order; config public contacts/stock threshold.
Banner click endpoint stores client-reported events only; app telemetry not enabled.

Customer V8: review PUBLISHED/PENDING/HIDDEN/reason and shop_reply. Hidden/pending
excluded from public list/rating/helpful/new public photo reads; admin private
photo access retained. Owner support tickets with optional verified owned Order,
up to5 owned ATTACHMENT/RETURN_EVIDENCE private snapshots. 50tickets/user,
500messages/ticket,50MiB snapshot quota. UUID retries serialize, changed payload409;
admin reply IN_PROGRESS, owner reply reopens RESOLVED. Status/priority/audit/private
images included. No WebSocket/SLA or ticket push yet.

Notification V5: DRAFT/SENT/CANCELLED campaign with recipient snapshot from Auth,
up to5000 enabled customers, revalidate before send. No Bearer persisted/scheduler.
Transactional campaign lock + recipient notification IDs makes concurrent/repeated
sends create one inbox entry per recipient and retain read flags. Draft UUID
replay recovers before directory resolution, changed payload409. read_count means
inbox marked read, not push delivered/open. Cancel only unsent. No email/SMS/FCM.

Order V6: order notes/audit and promotion archive. Voucher PUT only inactive,
no claims/any historical order (case-insensitive coupon history); archive retains
history. Flash-sale PUT only inactive and no allocation ever created; archive
keeps old allocations/reservations for order retries. New activation rejects
archived definitions. No manual order creation/impersonation endpoint.
Reports use UTC range<=366days: actual orders and verified COLLECTED COD excluding
legacy_unverified; Customer reports external REFUND_RECORDED event amounts.
Separate DB reads, not atomic accounting/profit/bank reconciliation.

## Checks and current local runtime

205 backend tests across service result XMLs pass,0 failures/errors/skips. New
suites include real HTTP Auth policy/revocation and recipient batch SQL, downstream
policy fail-closed, loopback campaign directory HTTP, disposable PostgreSQL
concurrent campaign sends, private ticket snapshots/idempotency/reopen,
review moderation/public-photo denial, category cycles, image normalization/byte
dedup/gallery/archive, used-voucher protection, COD legacy exclusion and notes.
Earlier full regression and final changed-module runs are logged separately;
all DB suites create/drop whole ecommerce_test_* databases, never main fixtures.
No temporary verification DB intentionally retained. Existing test infrastructure
uses BUSINESS_TEST_DB_* and AUTH_TEST_DB_*, JDK21; credentials loaded silently.

All7 bootJars built; normal localhost Gateway8080, Auth8081, Catalog8082, Cart8083,
Order8084, Notification8085, Customer8086 reloaded with verified Java listener
identity, hidden helpers, seed flagsfalse/inventory0. Auth then reloaded once with
final post-lock policy recheck. Health UP. Private new routes401/403 anonymously;
public storefront banners/config/categories200/no-store through Gateway. No real
ADMIN login/business write acceptance yet; write tests use disposable DB/HTTP
fixtures. React admin55tests/typecheck/lint/build; Flutter results in its handoff.

Ignored logs/runtime/staging/backups are in Flutter .dart_tool/admin-platform*,
including pids.json/artifact hashes, proxy-smoke.json, test-summary.json and schema
metadata. Actual repositories are authoritative; never blindly recopy old staging
over later fixes. No secrets in these handoffs. Approval quota transiently blocked
build, resolved on user continuation; no current approval blocker.

## Architecture and preserved behavior

Five PostgreSQL17 databases at127.0.0.1:5433, role ecommerce, credentials in ignored
.env. Cart/cache Redis6379; Kafka9092 lifecycle events; Mailpit local development.
Schema-qualified JDBC, Flyway history in public. Cross-service IDs checked via
APIs/integrity tools; no cross-DB FK or shared customer password/profile copies.
New admin/storefront/support/inbox structures are described by generated
docs/erd/{auth,catalog,customer,order,notification}.md, refreshed after migrations.
Applied versions: Auth7/Catalog9/Customer8/Order6/Notification5 (35 files).
Next versions8/10/9/7/6; NEVER rewrite applied SQL or repair checksums to hide edits.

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

Dedicated-test-data real-ADMIN acceptance, then product priorities. Not implemented:
manual orders with reservation/quote invariants, multiwarehouse, loyalty,
editorial/outfit CMS, traffic/funnel/cost/profit/bank reconciliation, phone push/
scheduled dispatch, payment/carrier integration, automatic refunds/restock/exchange
orders, real-time chat/AI stylist. Agree operating/retention rules first for those.
clean-code-context skill absent at repo/Codex-home paths; supplied user workflow
followed directly. No agents, commits or PRs requested.
