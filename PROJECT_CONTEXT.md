# Backend project context

Repository: D:\app\srcvscode\ecommerce_be

## Publication: local-data upgrade acceptance assets

User now explicitly authorizes commit/push of the local-upgrade tests and
acceptance documents in backend/frontend and checking/fixing exact GitHub CI.
This authorization supersedes the previous task's no-push note below. No app
install/restart, backend rollout, business write or account/session change.
No agents. Skill file still absent; supplied continuity workflow followed.

Backend scope: this handoff, docs/local-data-upgrade.md and sanitized
local-data-upgrade-acceptance.json. Frontend scope: its handoff, guide and2 native
fixture files. Exclude root hs_err_pid30024.log, all runtime receipts/backups,
credentials/defines, APKs and keys. Main/origin/main matched at review start:
backend a639112, frontend0665916. No forced push or overwrite of staged work.
Both fixture format checks and analyzer --fatal-infos passed; acceptance JSON
valid. Existing workflows are used unchanged. Frontend guide clarifies the exact
ORG_GRADLE_PROJECT_NEORA_E2E environment variable and that hosted CI does not
replay the three-stage native upgrade. Normal app must remain untouched.

Authoritative status for THIS publication: ignored
.local-runtime/local-upgrade-publication/current.txt points to scoped commit,
exact-SHA run/job receipts and final preservation/outcome. Read those receipts;
previous successful workflows do not prove the newly pushed commits. Before
baseline captured read-only: app identity/files, five databases/session/cart,
.env, seven main JVM identities/health and canonical Flutter artifacts. Final
comparison allows only natural refresh consumption with valid successors.
## Current task completed: legacy local upgrade and normal-app deployment

User explicitly authorized QA legacy-to-current in-place upgrade, then normal
app update with the existing package/key, preserving data, wallets/coins and
login. Completed on emulator5554. No further deployment/commit/push authorized
by this handoff. clean-code-context absent at specified paths; continuity rules
followed directly, no agents. Email verification/OTP remain deferred.

QA753c09b ->0665916: real Android old binary seeded4 V1 wallets across owners,
transactions, search prefix/sample suffix, real/sample4242 cards, settings,
legacy product IDs, pending checkout and Keystore session. Explicit install-r
kept QA UID and prefs/secure files before launch. All native assertions passed
at first upgrade and actual cold restart, official integration result=true with
zero failures in3 stages. Current app code needed no migration fix. Collector
uses SDK ext.flutter.driver/request_data directly to avoid host Dart-driver OOM.
Temporary QA gateway was replaced after memory exhaustion; only owned QA JVMs
were stopped, and no main JVM restarted. Private Gradle memory/Windows-platform
workarounds never touched canonical toolchain configs or global settings.

Normal com.ecommerce.app.ecommerce_fe updated from exact published0665916
candidate:456 runtime source files matched, installed APK SHA pinned and later
read from device. Existing signing SHA256 matched before installation. Same
UID10213/firstInstallTime and all8 persistent files/digest before first launch.
App restored same real account without credentials; all3 original wallet JSONs
including money, coins and transactions match both initial and pre-install
baselines byte-for-byte. Main app foreground with no uncaught own-process logs.
Original server sessions retained; natural refresh consumption has valid active
successors. Full-task comparison:68 non-session tables/carts/.env and all7 main
JVM identities/health unchanged. No rollback of legitimate earlier admin edits.

Reusable frontend2 integration fixtures and guide saved; both analyze with
--fatal-infos without issues. Backend docs/local-data-upgrade.md and sanitized
docs/local-data-upgrade-acceptance.json describe exact evidence. Original325/
474 unit suites and hosted CI are prior publication evidence, not newly rerun.
No application Java/Dart runtime source/schema change in this task.

Private task pointer .local-runtime/local-upgrade/current.txt holds normal
original APK and consistent91MB data tar plus private before/after evidence.
Keep them ignored/private; tar does not back up Android Keystore. Never uninstall
normal app or restore stale refresh tokens. QA package/containers/JVMs/ports,
sources/builds/APKs/credentials removed;2 Windows-locked empty source directories
remain with no files or links. No live QA service remains. Concurrent root
hs_err_pid30024.log belongs to VS Code Java language-server OOM; left unchanged,
not included in acceptance/publishing. Next: user can request review/commit of
new docs/fixtures; no automatic push or further app/backend deployment.
## Current publication: reviewed backend/frontend commits and exact CI

User explicitly authorized separating the pending backend/frontend changes,
committing and pushing to GitHub, fixing failing Actions, preserving live data
and the normal app/session. Both actual checkouts track main/origin/main at
publication start (backend b96c58e, frontend753c09b); earlier dev-only notes are
historical. Do not force-push, reset user edits or merge an unrelated branch.

Reviewed plan: backend3 groups (Gemini overload, encrypted offsite/SMTP backup,
isolated checkout QA tools/docs); frontend2 groups (mock cleanup/local migration,
checkout recovery/reauth). No private .env, backup, token, APK, key or runtime
fixture is included. Email verification/OTP and real delivery stay deferred.

Local verification: backend325 JUnit tests/74 suites, zero skipped/failures,
Checkstyle and7 bootJARs against disposable PostgreSQL/Redis; helper10 and
SMTP7 tests. Frontend474 tests, analyze/format and9 runner guards; APK built
only on disposable source. No live service/app deployment or business API write.

Authoritative publication evidence: backend ignored
.local-runtime/ci-release/e237577a2bfd465e89f3c37aac1f4bd3/final.json plus per-repo commit/run/job
receipts. Compare exact pushed head_sha and workflow conclusion there/on GitHub;
a previous successful run is not proof for a new commit. Runtime/account/cart/
session/app/artifact before/after preservation is in the same task receipt.
Do not publish private baseline/log files. No agents; clean-code-context absent
at repository/home paths, supplied continuity workflow followed directly.

## Current review: remaining work reprioritized after checkout

User asked for next-work list only. Read current Git/handoffs/source and disabled
delivery config; no new test/runtime/deploy/push. Updated prioritized-roadmap.md:
review/separate pending commits and exact hosted CI; QA legacy-local migration/UI
acceptance before normal-app upgrade; profile/preferences sync; bounded catalog
pagination; real HTTPS staging/signing; actual off-machine backup/observability;
password/account lifecycle and device/release acceptance. Mock cleanup source is
already complete (467 tests); combined checkout snapshot474, not additive counts.
Keep wallet/coins demo. Email verification/SMTP OTP remain explicitly deferred.
Neither GitHub CI nor main-app update was performed in this review.

## Latest task: isolated checkout failure/recovery accepted

User authorized tests/fixes for network loss, duplicate submission, actual QA
process restart and expired session, preserving main app/data/sessions. No
commit/push or main service rollout requested. No agents. Email/OTP still deferred.
Task root pointer .local-runtime/checkout-resilience/current.txt; owner
980816cbcfb14d4cb91540a2f2487493. Extensive preexisting frontend mock-cleanup and
backend backup/Gemini changes preserved by hashes, no agents/commit/push/deploy.

Reproduced2 frontend regressions before fix: definitive401 refresh rejection
stayed on checkout with snackbar; empty cart after interrupted commit hid pending
order recovery. Canonical frontend now has CheckoutScreen login redirect and
CartScreen recovery banner/CheckoutViewModel resolve action. RemoteCheckoutRepository
exposes owner-scoped pending state and shares resolve/abandon fence with create.
Resolve never creates orders;404 alone cannot clear a pending marker.503 refresh
outage retains the session. Seven checkout-only source/test paths applied with
HEAD/status/SHA guards, preserving prior edits. Separate frontend guide/handoff
updated; see frontend docs/checkout-resilience.md. No Java/API/schema change.

Checks:474 full Flutter unit/widget tests pass on exact source snapshot including
prior cleanup changes;7 new regressions also rerun/pass on canonical checkout;
analyzer clean;9 native-runner guards pass; canonical format274 files unchanged;
QA APK builds pass. Real emulator5554 two-phase native target passed twice on
fresh PostgreSQL5DB/Redis/Kafka,7 JVM18080-18086 and fault proxy18180. Drop before
POST, drop after commit, duplicate HTTP same key/double tap, real Auth version/
refresh expiry and relogin, and actual QA-only force-stop after held commit all
accepted. Relaunch restores secure session/UID and finds exact order from empty
cart without new POST. First driver exit1 is intentional only after checkpoint;
recovery driver exit0. Each run5 orders CANCELLED/RELEASED, COD VOID/collected0,
no holds/unpublished events; first run independently confirmed10 Kafka inbox rows.
Native harness initial misses due keyboard/hit tests were fixed, not weakened.

Reusable Windows fixtures: scripts/checkout-qa/{prepare.ps1,stack.mjs,run-native.ps1,
README.md}. Fresh prepare+seven-JAR build, stack lifecycle/HTTP stop and native
runner have been exercised; normal artifacts untouched. No stdin dependency for
shutdown. Backend docs/checkout-resilience.md records exact coverage/limits.

Preservation:68 non-session tables, accounts/carts, .env and all7 main JVM
identities unchanged; all7 health UP. No old session removed;1 natural consumed_at
refresh with valid active successor. Normal package/UID/version/install and7
other persistent files unchanged, only secure storage naturally refreshed.
Never restore stale tokens. QA packages/ports/containers/JVMs removed; source
copies/APKs/credential fixtures/private baselines cleaned, sanitized receipts
retained under the owned task root. No other task runtime/real backup deleted.
One empty frontend directory remains Windows-locked under that task root; no
source/credentials remain in it. Preexisting Gradle/Flutter helpers were retained,
not killed to remove an empty directory. See acceptance.json residual field.
Next: review/publish changes only if requested. Normal installed app remains
its existing binary/session; no automatic update. Email/OTP still deferred.
clean-code-context skill absent at repository/Codex-home paths; direct workflow.

## Current planning: email verification/SMTP OTP deferred

User explicitly postponed real-email verification and SMTP OTP. Keep these as
future scope; do not implement or activate them next. Existing disabled backup
delivery tooling is retained, not removed. Review only in this turn: Git/handoffs,
prioritized roadmap, environment/security docs and frontend mock-data audit.
No application change, new test run, runtime action, commit or push.
Recommended next functional task: isolated QA checkout failure/recovery acceptance
(network loss, process death, duplicate retry, stock/voucher conflicts, expired
session), fixing observed failures. Current backend backup and Gemini changes
still need separate reviewable commits and exact hosted CI verification when
explicitly authorized. Then address misleading frontend payment/search/outfit
placeholders, profile/preference sync and catalog pagination; deploy isolated
HTTPS staging once infrastructure exists. Existing successful happy-path checkout
and admin acceptance are not reopened as missing features.

## Latest task: offsite backup tooling accepted, real delivery unconfigured

User authorized preparation, isolated restore testing and cleanup, preserving
all main data, app sessions and seven bootRun services. No real storage account,
SMTP sender or recipient exists yet: prepare disabled templates and setup guide;
do not claim off-machine storage or real inbox delivery. Registration email
verification is separate from backup SMTP and has not been changed.

Implemented restic encrypted repository transport, download/manifest checks and
five-DB/Redis temporary restore before remote verification/retention; DPAPI
credentials; SMTP worker with persistent retry queue/deduplication; independent
Windows watchdog. New code: scripts/backup/Backup.{Transport,Offsite,
Notifications}.psm1, scripts/backup-delivery, install-backup-tools.ps1,
test-backup-delivery.ps1 and test-backup-delivery-guards.ps1. Backup CLI/Core/
Runtime extended compatibly; CI adds npm-ci and loopback SMTP tests. README,
automatic-backup.md and new docs/backup-offsite.md cover setup/recovery/limits.

Checks passed: local regression12/12; encrypted LOCAL repository + SMTP fixture
delivery12/12; configuration/monitor guards14; SMTP tests7/7; CI/helper tests10/10;
git diff --check clean. Delivery includes absent-local restore, wrong password,
corrupt repository data, queue retry/dedup/recovery, overdue watchdog, exact-owned
task lifecycle and retention preserving foreign snapshots. No real S3/provider
or inbox acceptance, no GitHub CI run/push performed for this task.
Real backup b20261229041242433-931b547b Verify succeeded on five temporary DBs
and isolated Redis; main data was not restored over. Created only disabled real
.local-db-backups/automatic/delivery.json; existing config/schedule/.env hashes
unchanged. Portable pinned restic under .local-runtime/backup-tools and installed
Node dependencies remain as runtime tools.

Preservation:68 non-session tables unchanged, account hashes/carts unchanged;
no old session removed, one natural consumed_at rotation with active successor.
Only FlutterSecureStorage changed as expected for that refresh; other7 app files,
normal package/UID/version/install unchanged. All7 actual JVM identities intact
and health UP; unrelated Gemini source/test/docs hashes unchanged. No restart,
deployment, Android launch/install/clear, commit/push/agents. No active test cells.
Fixtures (DBs, containers, SMTP process, monitor tasks, directories) verified absent;
private baselines/helpers removed. Sanitized evidence retained at
.local-runtime/offsite-acceptance/{acceptance.json,test-receipt.json} and original
.local-runtime/backup-acceptance/test-receipt.json. Do not delete real backups/tools.

Next requires user-supplied real storage and SMTP sender/recipient, configured
privately following docs/backup-offsite.md. Initialize/pin a dedicated real repo,
Publish/VerifyRemote, confirm TestAlert in real inbox, then InstallMonitor.
Recovery password must be stored off-machine; DPAPI alone is not recovery media.
Local watchdog cannot alert while whole PC is offline; external heartbeat remains
unconfigured. Auth signup email verification is a separate future feature.
clean-code-context absent at repository/Codex-home paths; direct rules followed.

## Latest task: Gemini live acceptance completed

User supplied the key privately in .env and authorized connection checks and
running the chatbot. No Gemini key value was logged. Models GET200 confirmed
key/model visibility; direct Java generation identified provider503/high demand
for gemini-helium. Stable gemini-3.1-flash-lite returned200 with structured JSON.
Changed only GEMINI_MODEL in .env (key/all unrelated values unchanged).

Actual runtime had been started by user as seven bootRun JVMs at03:59Z, unlike
the stale dev-manager state. Verified each port/PID/create/executable/command
hash. Restarted only Customer24552 gracefully via exact identity; hidden
bootRun launcher now runs Customer37296. Six other actual JVM identities stayed
unchanged. All7 live health endpoints UP. No auth/session change, business API
write, migration, Android action, commit/push/PR or agents.

Public Gateway live acceptance: coin100/day/demo HTTP200; wallet100000VND demo
HTTP200; contextual withdrawal follow-up HTTP200/cannot withdraw; valid actions
and Cache-Control no-store; user message1001 chars HTTP400 before provider.
Private baseline/launcher/logs/acceptance.json in
.local-runtime/chatbot-live/f762b968-83b9-4ac7-b32b-8b43b9c6d33a.
Frontend ignored .dart_tool/chatbot-live contains guarded operational scripts.

Source fix: GeminiChatClient maps upstream503 as temporary provider busy with
Retry-After30, like429, without exposing provider details or automatic retry.
Added single-call503 regression. Customer chatbot JUnit tests rerun16/16 pass,
0skips; log frontend build/chatbot-live-overload-tests.log. Earlier Gateway/
body-guard tests/build tasks were checked UP-TO-DATE, not rerun. Frontend code
unchanged and its prior464-pass suite was not rerun. Updated chatbot docs/model
example. Only client/test/docs and handoffs remain changed; .env is ignored.

Manager configuration source feature was prepared/tested then entirely removed
because current launcher is bootRun; exact original hashes/fragments checked.
Its isolated lifecycle tests passed and fixtures shut down. A dormant manager
was briefly started by normal CLI detection; it correctly refused foreign
bootRun ports. Disabled its recovery and shut it down with zero owned JVMs,
leaving all actual services intact. Default manager state is now stopped, with
an unused private Customer chatbot snapshot; frozen original snapshot unchanged.
No release was imported or managed JVM launched. Do not use stale manager PIDs
or start manager against occupied ports. No remaining live-connection blocker.
clean-code-context still absent; supplied continuity workflow followed.

## Previous task: NÉORA Gemini chatbot, source integration

User requested a chatbot tab in Flutter and explicitly chose real backend AI
with Google Gemini. Added public POST /api/v1/chatbot/messages in Customer,
Gateway routing/40s chat timeout, a 128KiB body guard, Redis per-address minute
and global UTC-day request budgets, and server-only Gemini configuration.
The AI receives curated app facts plus a bounded, whitelisted public catalog
sample. No user orders/profile/addresses/tokens are sent by backend; only typed
conversation and public facts go to Gemini. Output is structured answer plus
allowlisted app navigation codes. No commerce/account tool or write capability.
Disabled/missing key fails explicitly; provider errors are sanitized. No SDK,
DB migration/business write, main service restart/deploy, .env modification,
Android install/session action, agents, commit or PR. Existing work preserved.

New source: customer-service/.../chatbot, resources/chatbot/neora-knowledge.txt,
tests/chatbot; gateway ChatbotProxyTest; http-guard ChatbotBodyLimitTest;
docs/neora-chatbot.md. Changed CustomerSecurityConfig, customer application.yml,
AuthHeaderFilter, HttpGuardPolicy and .env.example. Exact-path/SHA256 guarded
external edits prepared in frontend ignored .dart_tool/chatbot-backend.
Checks: 17 new JUnit tests pass with no skips (Customer15, Gateway1, HTTP guard1),
using ephemeral fake Gemini/catalog HTTP, MockMvc and mocked rate decisions.
Customer/Gateway bootJar builds pass. Final frontend suite464 tests and analyzer pass, including draft clearing on account change. No real Gemini smoke/rollout performed;
the user said they will add a key, but it was still absent at latest check.
At that earlier source-only handoff, the key was absent and live checks were
pending. This is superseded by the successful live acceptance above.
clean-code-context absent; direct continuity followed. Keep backend and frontend
handoffs separate. Canonical guide docs/neora-chatbot.md.


## Latest task: cross-project priorities reviewed after backend CI publication

User requested review/recommendations only. No agents, code fix, push, runtime/
database/app/session action. Backend started clean atab49dd6, admin clean at
ff66dcb. Flutter dev at32ce6e6 has unrelated uncommitted UI/cart/demo wallet work;
read only, preserve it. Existing clean-code-context paths remain absent.

Live GitHub API confirms backend run52366961456 success (307tests/67suites,
0skip/fail,7JARs; prior publication receipt), admin run52296752467 success,
Flutter main run52012310989 failure. Authenticated job160817308133 log confirms
format check needs3 files: ai_visual_search_dialog.dart, settings_screen.dart,
lookbook_screen.dart; analyze/test/native guards/APK skipped. Do not conclude
remaining Flutter stages pass or that dirty local state has only these3 issues.

Updated docs/prioritized-roadmap.md with current evidence and priorities:
Flutter CI/frontend acceptance; off-machine backup and delivered alerts;
isolated HTTPS staging; real SMTP/email verification/change-password/account
deletion; E2E with real Kafka/negative paths and operational monitoring; profile/
notification preferences, honest demo content, catalog pagination/UX/contracts.
R06 row corrected to completed. Core Auth/Home/history/QA reports/admin/checkout
remain completed within earlier acceptance scope. Wallet activation100000VND and
100coins/day are approved local demos, not a new backend integration or defect.

Audit combines static files/current GitHub results, not a fresh complete test/
load/device run. No endpoint/keystore/provider settings were created. Local docs
only; no commit/push requested in this turn. Next recommended implementation is
Flutter CI repair with existing local work preserved. Relevant paths are roadmap
and this handoff; use git diff --check for these documentation edits.

## Latest task: publish the remaining backup verification handoff

User authorized reviewing remaining backend changes, committing/pushing the
appropriate files and checking GitHub Actions. Only PROJECT_CONTEXT.md remained
modified; backup implementation and CI were already committed at660799f.
Fetched origin/main: no divergence. Its Backend CI run52336095503 completed
success: https://github.com/Imitoralog02/ecommerce_be/actions/runs/52336095503.
This publication contains documentation only. Check its exact final HEAD/run in
GitHub and ignored .local-runtime/ci-publish/backup-handoff.json; the earlier run
does not establish the outcome of a later commit. No runtime changes, local
database tests, deployment or admin repository changes are needed for this edit.
clean-code-context remains absent at repository/home paths; direct workflow used.

The preceding backup regression used official MSI PowerShell7.6.11 at
C:/Program Files/PowerShell/7/pwsh.exe, with valid Microsoft signature. It was
already installed; no reinstall or persistent PATH change was needed. A fresh
Windows PowerShell5 process resolves it. Reopen VSCode/Terminal to refresh PATH,
or invoke the absolute path when the current terminal cannot resolve pwsh.

scripts/test-backup.ps1 passed12/12 scenarios, including five-DB/Redis restores,
schema/sequence/Unicode/BYTEA checks, tampering, failed restore rollback, alerts,
retention, exclusive locks and temporary Windows task registration/removal.
Fixture databases, containers, task and temporary files were removed; no new
volumes remained. Real backup policy/config/task settings and versions retained.
The real scheduled backup independently succeeded at02:00 on2026-12-29.

Preservation at2026-12-28T19:06:20Z: all69 table fingerprints, existing accounts/
sessions, Redis carts, five database OIDs and .env unchanged. All seven actual
service process identities stayed unchanged and healthy. The five main Docker
containers and volume inventory were unchanged. One pre-existing transient
container ended independently; no foreign resources were removed. Android
package identity and all eight persistent file hashes were unchanged.

Private baselines/debug files were cleaned; compact acceptance.json and owner
marker remain under ignored .local-runtime/pwsh-backup-check/<UUID>, located via
current.txt. Latest12-pass receipt is in .local-runtime/backup-acceptance.
The user subsequently reran the script and supplied another12/12 PASS result.
No application or backup code correction was needed. Local checks for this
documentation edit: git diff --check and review of the exact staged file.

## Latest task: CI committed/pushed and hosted Actions verified

User explicitly authorized CI commits/push to backend/admin main and fixing
workflow failures. No agents/deploy/runtime restart. Both branches matched
origin/main before commits. Backend only CI files/hunks staged; previous backup
files and R04/README/context backup hunks remain uncommitted and preserved.
Initial functional commits: backend674d00d9103a7646bbac343b508d84c0daf7f5da,
admin5c50ac84966b66d656848b5a9f1d749713495bae, both pushed successfully.
Hosted Backend CI run52295758870 and Admin CI run52295759543 both completed
success. Actual Ubuntu logs:307 Java tests/67 suites/0skip/fail/7bootJAR,
admin138 tests/17 files/0skip/fail/staging+production builds. Setup, cleanup and
artifact upload steps passed. No functional correction was needed after push.
Run URLs: https://github.com/Imitoralog02/ecommerce_be/actions/runs/52295758870
and https://github.com/Imitoralog02/ecommerce_admin/actions/runs/52295759543.
Public API job lists briefly returned stale in-progress data; authenticated
cache-bypassed reads and downloaded job logs confirmed completed success.
Reused standard Git credential only in process memory for authorized GitHub API
reads, never logged/stored the token. No gh install or account/security change.
Documentation follow-up records these first hosted results; check exact final
push SHA/run in ignored .local-runtime/ci-publish/runs-final.json. No local
business tests, DB/container changes, API login, browser/storage action or
service restart in this publication turn. Main data/current sessions untouched.
Canonical guides now include actual hosted evidence; optional branch required
checks and staging/E2E remain separate. GitHub runs/artifacts, local compact
receipt and final response are current evidence; older no-push notes below are
historical and superseded by this explicit authorization/observed result.
## Latest task: backend/admin CI completed and locally verified

User authorized automatic test/lint/build with dedicated DBs, preserving data/
sessions. No agents/push/deploy/PR, real login or service restart. Kept previous
dirty backup work. clean-code-context absent at backend/admin/home, direct user
continuity followed. Separate GitHub origins ecommerce_be/ecommerce_admin: each
now has .github/workflows/ci.yml, push/PR/manual, read-only contents, no checkout
credential persistence, concurrency cancel, SHA-pinned official actions and7-day
reports/artifacts. Workflows must be committed/pushed to activate on GitHub;
no hosted run observed and no branch/security settings modified.

Backend scripts/ci/{backend,core,core.test}.mjs +gradle/ci.gradle +Checkstyle
config. Opt-in -Pci skips reading .env, relocates all outputs/cache to .ci-build;
ordinary bootRun/build contract unchanged. Harness owns fresh PG17/Redis7.4 with
tmpfs, random loopback ports, new random password, neora_ci_control marker and
neora_ci_test NOSUPERUSER/CREATEDB role. Test fixture validates URL/role/marker
before CREATE;3 new ordinary Auth target-guard unit tests. No real API/mail/Kafka
fallback: all Spring datasource/Redis defaults point to CI, mail/Kafka/internal
URLs use closed loopback port. CI environment strips inherited service secrets/
profiles/JVM options. Control DB must contain only marker afterward. Each test
suite owns UUID DB, cleanup checks OID; entire CI containers removed by exact
ID/name/run+repository labels, rm-v, no Docker prune. Stale-run cleanup checks
lock PID and owner; no broad kill/stop Gradle daemon. CI cannot be enabled without
its test infrastructure; missing-env negative check passes. Per-test skip/zero
and missing conditional JUnit reports fail; test cache/up-to-date disabled.

Observed final end-to-end backend:307 Java tests/67 suites,0skip/fail, Checkstyle
main/test/testFixtures clean and7 bootJARs, control schema1 table, no test DB leak.
10 Node CI/dev-manager helper tests pass. Three full local runs occurred: initial
verification, TCP-readiness fix, then fail-closed default connection hardening;
final run2m16s successful. Live bootRun build/classes/resources/libs have no mtime
after baseline; no active class/JAR overwritten. Windows batch launch uses
verbatim cmd quoting; Linux branch uses bash Gradle wrapper (not executed locally).

Admin CI-only configs/tools/report guard, tsconfig.ci.json, workflow, docs and
ignore/context changed via exact-file SHA guards. package.json/lock, Vite dev
config and session/runtime source unchanged. Filtered disposable copy (no dotenv/
.git/runtime) ran npm ci218 packages,3 Node report-guard tests,138 Vitest tests/17
files,0skip/fail, ESLint/TS and staging+production builds all pass. Report guard
rejects zero/skip/todo/fail/missing assertions; allowOnly/passWithNoTests false.
CI Vite envDir=false/fixed /api/v1, existing fetch mocks/jsdom storage. Real
admin node_modules never reinstalled; no browser actions or storage access.
Port5173 was not listening at final read; no initial listener snapshot existed,
so do not claim admin server availability or that it was running. Did not start
it as this task is CI, not runtime repair. Backend7 stayed UP with same PIDs.

Both workflows pass official actionlint1.7.12 with checksum-verified binary.
Observed warnings only: existing Gradle deprecation and admin main chunk505.53kB;
did not suppress or refactor app for them. Canonical backend docs/ci.md and admin
docs/ci.md; READMEs and R05 roadmap updated. Backend no application Java API change,
only test fixture/guard tests and opt-in build machinery. No Android operation.

Final preservation2026-12-28T08:14:36Z:68 tables stable, all existing account/
password/role/security versions/carts,5DB OIDs and .env unchanged. All usable
sessions preserved;1 natural refresh (old digest reconstructs by consumed_at=null,
not revoked, exactly1 active successor),0 old session deletions. Never read OWNER
tokens, modify permissions, restore main DB, send mail or use real checkout.
All CI containers/test DBs removed; disposable npm checkout and downloaded tool/
staged-edit/private baseline files cleaned after verification. Normal generated
.ci-build JAR/reports retained (ignored); compact evidence under ignored
.local-runtime/ci-acceptance. Older backup/runtime evidence untouched. No CI code
blocker. Remaining: first GitHub-hosted run after push, optional owner required
checks, real Kafka/API/native/physical-device CI and staging/deployment per roadmap.

## Latest task: automatic backup completed, scheduled and fixtures cleaned

User authorized daily backup/version retention/error reporting/temporary restore
drills while preserving data/sessions, then cleanup test resources. No agents,
commit/PR, source restore, Redis flush/restore, JVM restart or API login. Git was
clean at start (prior work externally committed). clean-code-context remains
absent; supplied continuity workflow followed. Changed scripts/database.ps1,
new scripts/backup.ps1 and backup/{Backup.Core,Backup.Runtime,Postgres}.psm1,
test-backup.ps1. Existing SQL dump helpers extracted without changing TOC rules;
single-connection fingerprints now include every table and sequence last_value/
is_called, excluding physical log_cnt. database-manifest.json records verified
schema/state/hash. Manual export API preserved, optional CleanupFailure/FailureLog.

Canonical docs/automatic-backup.md, database.md, README and R04 roadmap updated.
Real root .local-db-backups/automatic (ignored): owner/config/status/alert/logs,
immutable timestamped versions, SHA256+size validation, exclusive file lock and
atomic publish only after5 PostgreSQL restore checks + Redis RDB check/load.
Media BYTEA included. Retention14 verified versions, min2, no failed-run pruning
or last-good loss.60 run logs/events1MB+4 archives. Same Docker executable/context
pinned, no secret copy; .env hash unchanged. Root paths/markers/junctions guarded.
Restore DB UUID/OID/comment guard; Redis container ID+owner/run labels, no host
port/network, read-only rootfs+RDB, /data tmpfs; rm -v prevents anonymous leaks.
RDB bytes streamed through .NET Process stdout (docker cp unreliable on tmpfs).
Source temporary dumps removed in finally. Cleanup refuses foreign resources.
Interrupted operations may need Cleanup; hard-kill before ledger write remains
manual-review case. Snapshot is per DB/Redis, not global transaction/PITR/offsite.

Installed actual task NEORA-Backup-1d17a1f2e486 for ADMIN-PC\Admin, Limited,
Interactive,02:00 local+logon5min catch-up, StartWhenAvailable/IgnoreNew,
3 retry15min,2h limit. Docker Desktop/user must be running. IfDue skips already
covered daily interval. Actual task run and repeated due-skip both exit0/Ready;
next at2026-12-29T02:00+07. Two real verified sets retained:
b20261228073603957-7f1260d6 and b20261228073738519-187d0187; first re-restored
independently successfully. Source environment/secrets untouched.
Error reporting: persistent alert.json + status.lastAttempt/lastSuccess split,
private logs and nonzero scheduled exit. Verify success cannot hide Run failure;
successful Run resolves it. Current user cannot write Windows PowerShell Event
Log (benign info probe failed), so do not claim that channel works here. Runtime
records notification-warning/falls back to files; no recipient/email/webhook set.

Twelve isolated scenarios pass: path/nonowner/junction, lock, retention guards,
two versions of5 fixture DBs+Redis, older restore/schema/sequence/trigger/Unicode/
BYTEA, hash tamper, SQL restore transaction failure+cleanup, backup failure alerts/
last-good pointer, verification not masking Run failure, pruning/recovery and real
Windows task registration/removal. Final tiny Redis tmpfs/rm-v improvement verified
by both real Run/Verify with no new anonymous volumes. No Java/Flutter tests
rerun because application source unchanged. Actual fresh source listener PIDs
were39208/7132/34696/29344/30692/37196/33092 at acceptance; previous manager state
already identity-lost before this task. Do not use old manager PIDs/adopt/restart
without fresh checks; none were changed here. All7 actual endpoints remain UP.

Final preservation2026-12-28T07:42:02Z:68 tables stable, users/password/roles,
carts,5DB OIDs and .env unchanged, all7 listener PIDs unchanged. One CUSTOMER
refresh naturally rotated during tests: old row differs only consumed_at,
not revoked, exactly1 active successor; no old session deleted. App UID10213/
APK/install version/count8 files unchanged; aggregate data digest did change.
Only FlutterSecureStorage.xml mtime advanced (07:33:31Z), matching server normal
refresh07:33:32Z within1s; all other files predate baseline. This is expected
token refresh, not byte-identical local storage. Never restore old app/token
over current state or claim all persistent bytes unchanged.

Cleanup complete: all fixture/temp restore DBs, Redis test/verify containers,
temporary tasks, source /tmp dumps, fixture roots/private baseline/debug files
removed.10 anonymous empty0B volumes created in test time window confirmed empty,
dangling and anonymous then deleted by exact name. Preexisting Dec22 volume and
all in-use volumes untouched; no Docker prune. Only compact non-PII combined
evidence .local-runtime/backup-acceptance/acceptance.json retained; real backup
sets and permanent regression scripts deliberately kept. Previous runtime task
evidence/active release files untouched. Remaining: off-machine storage, real
notification destination, production ops/PITR and CI; no dev backup blocker.

## Latest task: seven-service dev manager completed and applied

User authorized start/stop/status/restart/rollback/logging/automatic recovery
while preserving data and sessions. No agents/commit/PR; unrelated dirty work
preserved. clean-code-context absent at repository/home paths; direct supplied
continuity workflow followed. Tracked scripts/dev-services.ps1 invokes Node
core-only manager/core, Windows process/JAR helper, six unit tests and isolated
seven-JVM lifecycle fixture; runner requires Windows/JDK/free fixture ports and
does not silently skip lifecycle tests.
Canonical guide docs/dev-service-manager.md; README, historical rollout guide
and R04 roadmap updated. No backend application Java or frontend changes here.

Default state/release/log at .local-runtime/dev-services. Serialized file queue,
owner/lock, exact PID/create/executable/command identity, immutable SHA256 JARs,
frozen private dotenv snapshot (do not edit or print), code-only migration-equal
rollback. Stop intent persists before signaling; start idempotent; failed update
tries prior healthy release. Supervisor recovers JVM exits with bounded backoff,
five failures/5min circuit, degraded503 avoids dependency restart storms. Hidden
isolated JVM consoles permit graceful Ctrl+C then verified handle-only fallback;
native append-only handles retain writes across rotation/supervisor restart.
Logback app5MB/history5/archive30MB, native5MB/3, events/bootstrap bounded.
Supervisor itself must run for automatic recovery; start reattaches surviving
JVMs if supervisor dies. No Windows reboot autostart or production HA provided.

Fresh guard found old deployed.json no longer current: all7 were Gradle classpath
JVMs. Verified current entrypoints/root/PID/create/command/java/ports plus every
application and nested shared module class/resource and migration against frozen
hardening JARs. No use of stale PIDs. Fresh5DB backup restored and checked in
temporary DBs; baseline existing rows/users/sessions/Redis carts/OIDs/.env/app.
Only exact current application children stopped, never Java names/process trees.
Manager now runs all7 UP on r20261226210358467-ee6282868353; previous per-service
r20261226210154697-ee6282868353. These initial snapshots are byte-identical
verified hardened code; genuine v1/v2 version rollback proven in isolated fixture.
Historical dev-rollout/deployed.json is not current authority: use CLI status.
Supervisor PID22748 and service PIDs at acceptance are historical only; always
refresh inventory before actions. No DB/container/emulator reset or migrations.

Final6 unit +13 lifecycle TAP tests (12 subcases + parent),0fail/skip, pass.
Fixture5d508587-6f87-4fea-b8d8-a9f1d87708b2 tests real isolated JVM startup,
idempotency, stop intent, hard crash/recovery, degraded health, different versions,
bad startup restoration, migration/hash/foreign PID/port refusal, log append after
rotation, supervisor reattach and bounded crash circuit. WindowsPS7.6.9/Node24.16/
JDK21.0.11. Real7 start/restart plus Cart stop11s, unexpected external exit auto
recovery, rollback/restore all pass; other6 PIDs stable during Cart checks.
Actual managed restart/stop graceful verified. Final runtime7UP, Cart restart1.
Pre-takeover QA access still works and old refresh rotates; profile/cart readable,
guest catalog200. Only newly issued QA canary session logged out; no OWNER token
read/revoked. Final2026-12-26T21:08:23Z preservation passes:68 tables unchanged,
only refresh_sessions differs for canary; all old user/session/cart rows stable,
0 old session rotations/deletions,5DB OIDs and .env unchanged, normal Android
protected app snapshot unchanged. No frontend reinstall/clear or local data loss.
Historical304 backend tests belong to unchanged hardened JARs, not rerun here.
Private evidence/backups/tokens under .local-runtime/dev-manager-acceptance;
final-verification.json, lifecycle-receipt.json and lifecycle-native.log record
results. Do not publish private evidence. Next work: staging/production ops,
scheduled backups/retention/alerts; no outstanding blocker for dev manager.

## Previous task: seven dev services updated and native Auth/catalog accepted

User explicitly authorizes updating all7 running dev services and emulator
login/register/public products while preserving data/current sessions. No agents.
Fresh5-DB backup and restore verification in .local-runtime/dev-rollout/db-backups;
baseline table/user/session/cart fingerprints, DB OIDs, exact PID/create/command
hashes and immutable old/new JAR copies captured.4 old processes use classpaths,
so rollback copies are previous packaged JARs, not live-heap snapshots;3 use exact
running JAR copies. Latest hardening artifacts already304 tests/packaged verified.
Normal Android package UID/files fingerprint+private tar captured; never stop/
reinstall/clear it. Use tracked pinned .e2e native runner only, no plain flutter
test integration_test. Existing QA CUSTOMER d620 allowlist only; no OWNER tokens.
Pre-rollout QA canary access/refresh saved privately; local JWT secret verified
against old access signature using standard crypto before any restart. Keep
same .env/secret/DB/Redis, explicit dev profile and demo seed off. Auth trusts
Gateway loopback, Gateway direct client XFF untrusted. All7 now run immutable new
JARs under .local-runtime/dev-rollout/jars-new, exact PID/create/command/JAR hashes
and7healthUP verified in deployed.json/final-verification.json. Do not overwrite
or delete live JARs; ordinary build/libs artifacts are not these live processes.
No rollback needed; main DB/Redis volumes never restored/recreated. .env hash,
5DB OIDs, all existing user/password/role/security-version rows, old carts and
business records preserved.68 tables stable just after restart;64 stable after
test, only Auth sessions/new QA user and3 reporting markers changed.
Pre-update QA access works and refresh rotates after rollout; only newly issued
QA sessions revoked at end. One existing OWNER refresh naturally rotated near
proactive30-second expiry margin: reconstructing only consumed_at=null exactly
matches old row digest, revoked_at stays null,1 active successor same actor.
Never read OWNER token or revoke it. Final verifier permits this proven normal
rotation instead of pretending session rows are byte-identical. No expired rows
removed; no new QA session remains active; current sessions retain continuity.

Native real app main.dart + Gateway8080/emulator5554 accepted8 checks: guest Home
and product detail real data; guest purchase login gate; existing QA CUSTOMER
login/profile; new ApiClient restores same QA from secure storage; registration
success/login form; new QA login/profile; products consistent after login.
Final native run20261226T001205Z-ffdf4b4b exit0/all preservation flags true. Two
earlier attempts failed only new test premature route assertion and blind toggle
of preselected terms; corrected test, app runtime unchanged. Added1 widget test
for checkbox/label, passes. Targeted analyzer clean;435 prior app tests not rerun.
Normal package UID10213/install metadata/all8 persistent files unchanged across
all3 runs and global before/after, normal dev APK restored, only .e2e removed.
Added frontend integration_test/dev_backend_auth_smoke_test.dart and
test/auth_terms_interaction_test.dart; context/native-runner guide updated with
exact-file guards. Single-use private registration fixture: next run needs new
email, no blind rerun into duplicate409. New QA customer remains for audit and
explicitly classified Auth/Order/Customer; BUSINESS customer/order counts same.
No orders/payment/cart/wishlist writes. Live CORS200/403, body413 and rate429
smoke on private loopback source preserves regular/emulator rate quotas.
304 backend tests historical for same packaged JARs, not rerun this task.
Canonical docs/dev-backend-rollout.md; production guide/roadmap/README updated.
Evidence all ignored .local-runtime/dev-rollout; private tokens/backups never
printed. No emulator/root-data reset, password/role changes or DB restore to main.
No agents/commit/PR or Flutter runtime/normal app upgrade. Current dev is updated;
production/staging infra/secrets/TLS/ACL, SMTP, supervisor/backup scheduling/CI
remain separate. clean-code-context absent at supplied backend/frontend/home
paths; direct continuity rules followed, unrelated dirty work preserved.

## Previous task: production backend HTTP/security hardening completed in code/tests

User authorizes mandatory secrets, restricted CORS, login/register rate limits,
and request size limits. No agents; clean-code-context missing at both supplied
locations, direct continuity rules followed. Preserve unrelated dirty P1/Auth/
admin changes. No current Java service restart/JAR replacement/migration or
business API writes. Production endpoints/secrets still not supplied.
New independent http-guard module shared by gateway and shared-kernel: early
EnvironmentPostProcessor validates production/prod/staging secrets before DB,
strict CORS list, no dev profile mix or local dotenv fallback. Executable service
identity from classpath pins security role even when spring.application.name
is renamed; deployment names cannot silently disable Auth/Gateway guards.
Ordered CORS/body/rate servlet filters, Redis atomic fixed-window quotas per IP
at Gateway and direct Auth, separate per-service namespaces, trusted numeric
proxy CIDRs/XFF walk; Gateway only forwards vetted IP and Retry-After.
Body bounded for fixed/chunked input; auth32KB,JSON1MB,media10MB; native multipart
8MB/file9MB request independent cap. Dev localhost5173 explicit CORS defaults.
Auth business suites explicitly disable rate policy only in dev/test; new
PostgresAuthRateLimitTest uses real Redis/direct Auth HTTP with quota enabled,
proves spoofed XFF cannot bypass quota and denied registration inserts no user.
Five DB services accept own <SERVICE>_DB_PASSWORD, preserving dev POSTGRES_PASSWORD
fallback. REDIS_PASSWORD/USERNAME/SSL_ENABLED supported. No secret values logged.
Production bootRun skips dev .env; indirect strict activation after dotenv
loading rejected. Test/http fixture business runner only disables in dev, strict
profile rejects disabling rate limit. Bulk dev seed12 hits quota5 by design;
use dedicated QA server with appropriate quota, do not bypass main protection.

Final full test/isolated package pass:304 tests,0skip/0fail (http-guard56,
Gateway9,Auth39,Catalog57,Cart7,Order65,Customer62,Notification9). New tracked
scripts/test-http-security.ps1 self-provisions Redis loopback/no-volume, supplies
AUTH/BUSINESS disposable DB fixture env, forces fresh tests, rejects skipped
reports, restores env and verifies container ID/name/label before stopping.
Runner104 tests passed0skip/0fail. Initial runner caught missing BUSINESS fixture
and test-report cache; fixed and verified real full execution, not cached pass.
7JARs packaged ONLY .local-runtime/production-hardening/artifacts using init
script, existing build/libs JARs unchanged. Every executable production with
missing secrets fails before datasource/listener, even renamed service. Valid
production Gateway exact HTTPS preflight200, evil/local dev origins403;
upstream all closed-port fixtures, no main business calls. Production bootRun
negative test proves no dev dotenv load. Main7healthUP, no current service/JAR
deployment or secret/permission/session changes. Disposable QA container cleanup
recorded separately; no production secrets created. Syntax/diff/ignore checks pass.

Canonical docs/production-security.md, .env.production.example, README and roadmap
updated. Evidence ignored .local-runtime/production-hardening: all-final-tests-
and-package.log, final-test-summary.json, runner-final.log, packaged-verification,
bootrun-production.log and current-services-health.json. Remaining supply real
secrets/HTTPS browser origins/per-service trusted proxies, deploy private network/
TLS/ACL and smoke staging/frontend429/413. Production SMTP/ops/CI still separate.
Do not claim new code has been deployed to existing running services. No agents,
commit/PR, DB migrations, frontend or emulator changes.

## Previous task: dev/staging/production config and Android signing templates completed

User authorizes environment-specific API URLs and separate release signing.
User answered no real HTTPS endpoints/keystore: prepare templates/instructions,
do not invent live endpoints or create production keys. Scope Flutter Android+shared API/image config and
React admin Vite modes; backend profiles/deployment/hardening remain separate.
clean-code-context absent; direct continuity workflow followed, no agents.

Applied exact Flutter/Admin paths with hash guard in .local-runtime/environments.
Flutter AppConfiguration dev/staging/production, API and catalog image origin
shared, environment-specific secure refresh keys preserving existing dev key.
Android flavors dev (existing baseID), staging(.staging), production(baseID),
default dev in pubspec; devDebug/QA suffix preserved and safe native wrapper
updated for app-dev-debug.apk. Cleartext dev only; nondev requires HTTPS API.
Release requires staging/production and real separate signing via ignored
key.properties or ANDROID_* env; variant compile/package/bundle/sign guards
reject missing/invalid/debug keystore and mismatched env/URL. Do not attach to
shared preBuild: AGP native dependency graph crosses flavor preBuild tasks.
Templates nondev URLs blank until supplied.
Admin modes default same-origin /api/v1 (HTTPS reverse proxy when deployed),
validate external nondev URL is HTTPS/nonlocal, loadEnv server-only proxy target.
No app install/uninstall, production key generation/deploy or database changes.
435 Flutter tests/analyze and9 runner guard tests pass;138 Admin tests/lint and
staging/production builds pass. Actual Vite HTTP API reject/HTTPS embed checks
pass.13 Gradle matrix checks pass (env/URL/missingkey/debugalias/wrongpassword/
valid temporary signing). DevDebug/stagingDebug and productionRelease117.5MB
build successfully. apksigner verifies nondebug certificate/v2; aapt validates
labels/IDs and nondev cleartext off. Standard Flutter CLI regenerates correct
plugin registry when switching modes; avoid stale --no-pub registry and source
mutation during builds. No generated-file/SDK patch. QA build after release
passes exact .e2e identity and restores normal dev APK hash, never installed.
Disposable key/properties and exact verification APKs removed after certificate/
hash checks. Final normal UID10213/all8 file digests match initial baseline;
legacy APK42B509F40E85CC0F6E726EEEB4840BDEA4F65C0CA944B570A1D86162B1630216
unchanged. Admin final dist rebuilt with default same-origin API after URL proof.
Canonical docs/environments-and-android-signing.md, separate repo guides/README/
contexts updated. Evidence release-verification-cli,qa-build-verification,
final-preservation-and-cleanup.json. Remaining actual HTTPS endpoints/upload key,
staging device smoke/deployment/backend hardening/SMTP/ops/CI, iOS on macOS.
No true production key or upload APK/AAB produced. No agents/commit/PR.

## Previous task: admin refresh/reauth/server logout completed

User authorizes admin session lifecycle: refresh expired access while preserving
forms, reauth if refresh invalid, logout revokes server refresh. Existing Auth
login/refresh/logout endpoints already support rotation/revocation; do not alter
JWT algorithms/TTL or user permissions. Backend unchanged for now. Admin staged
in ignored .local-runtime/admin-session with exact-file SHA256 apply and backups.
Implemented first pass: tab-scoped token pair, stable logical session key through
rotation, singleflight refresh, one explicit401 replay only, epoch fencing/abort,
proactive refresh, reauth overlay keeps forms only for same actor+scope; different
login discards old subtree, logout clears UI immediately then revokes latest pair
including late refresh result. Pending server revocations retained for retry and
visible status, never claim remote success on offline failure. Form contents stay
memory-only, no PII draft persistence; actor receipt recovery remains unchanged.
Auth access JWT after ordinary logout still expires per existing backend contract;
server logout revokes refresh, not other devices/global security_version. Need
explicit documentation of this existing limit and real isolated Auth tests.
Implemented actor binding for legacy sessions, stable handle in hooks, scope-
verified login and reauth boundary; all private fetches audited through central
adminHttp.131 React/API/workflow tests pass (26 new), TS/lint/build/diff pass.
37 Auth tests pass/0skip/0fail in isolated PG; new HTTP logout proves rotated
refresh revoked/repeat204/other-device unaffected/accessTTL contract. Actual
product editor keeps unsaved title through reauth incl Escape without auto-save.
Main Gateway smoke used dedicated QA CUSTOMER only: rotate invalidates old
refresh, logout/retry rejects current refresh, other session valid/admin403;
all account.users rows unchanged, all newly issued QA refreshes revoked.7UP and
admin5173 HTTP200. No OWNER session extraction/login/logout or permission writes,
no JAR/migration/deploy change. Build has non-blocking main chunk~504kB warning.
Docs: docs/admin-session-lifecycle.md and admin counterpart, admin context/README/
api-coverage updated. Evidence ignored .local-runtime/admin-session; manifest
guards exact external paths and preserves unrelated dirty work. Next remaining
P2 release/config/SMTP/ops/CI. Access JWT logout remains boundedTTL, refresh-only
server revocation; immediate per-session access revoke would need new contract.
No agents/commit/PR. clean-code-context absent; supplied continuity rules followed.

## Previous task: fixing native runner package isolation

User authorizes fixing runner so future tests preserve regular app local data.
Root cause confirmed in local Flutter3.44 tools: IntegrationTestTestDevice.start
caches ApplicationPackage from existing normal app-debug.apk before build;
AndroidDevice.startApp refreshes its builtPackage after E2E build, but kill()
still uninstalls original cached normal package. No Flutter SDK edits planned.
Focused solution: prebuild QA APK with existing debug suffix, verify exact ID/
activity with aapt, copy/pin immutable APK, restore normal artifact, then use
official integration_test driver via flutter drive --use-application-binary.
Driver uses same explicit binary identity at launch and cleanup. Wrapper captures
normal app UID/install/path and persistent-file digest + ignored private tar
before test, verifies after; QA-only cleanup in finally, per-project lock and
artifact restore on build failure. No backend calls in isolation probes.
Implemented tracked frontend wrapper/module/driver/local probe/tests/README with
SHA256 guarded writes. Nine PowerShell guard tests pass, analyze clean. Actual
normal APK rejection verified before ADB; native prefs+secure storage probe
success exit0 and intentional failure exit1 both preserve normal app and remove
QA only. Global before/after match UID10213/install/path/all8 persistent file
hashes. Normal artifact unchanged42B509F40E85CC0F6E726EEEB4840BDEA4F65C0CA944B570A1D86162B1630216;
only normal package remains installed. Normal app never stopped/reinstalled or
data-restored this task; currently guest, no authenticated refresh round trip.
No backend calls/login/order/DB changes. Existing430 app tests historical, not
rerun since runtime source unchanged. Existing CI gets runner guard tests, main
README/context/acceptance comments updated; all3 known legacy wrappers disabled.
Canonical frontend tools/native_runner/README.md and docs/native-runner-isolation.md.
Private app backups/APKs/logs under frontend ignored .dart_tool/android-integration;
sanitized aggregate evidence backend .local-runtime/native-runner. Do not publish
private tar/defines. Tar lacks OS Keystore; no automatic recovery promise after
uninstall. Hard host kill can leave QA; inspect evidence before retry. Next:
future native tests use tracked wrapper, remaining P2 release/operations.
No agents/commit/PR/SDK edits. Preserve all unrelated dirty work.
clean-code-context absent at supplied paths; supplied continuity workflow used.

## Previous task: post-P1 native checkout accepted; two frontend defects fixed

User requests full emulator checkout with QA and backend synchronization checks.
Use existing dedicated CUSTOMER buyer run d620443f367f, already classified in3
reporting.test_accounts tables; no OWNER credentials or role/password changes.
Fresh5-DB backup restored/verified at .local-runtime/post-p1-checkout/backup.json.
Native Flutter integration test uses current main.dart, isolated .e2e package,
two public in-stock products outside original QA cart: prod_catalog_163 S/Họa tiết
and prod_catalog_164 S/Xám. Original cart1 line/orders4/address1. BUSINESS2 orders,
COD0 and QA4/COD130000 before test. Intended package isolation did not fully
protect normal app: Flutter runner used .e2e APK but removed normal package in
cleanup; normal local session/preferences may be lost. User informed promptly.
Do not claim normal storage preserved. Normal APK rebuilding/reinstalling now;
backend QA cart/address/old orders preserved, two new QA orders cancelled/VOID.
Test: guest Home/login gate, UI adds/quantity/selection, shipping+invalid coupon,
quote/price/fingerprint match, rapid double tap, confirmation/cart/hold/COD/event,
native cancellation and stock restoration. Cleanup only new exact QA order/lines.
430 Flutter tests and analyze pass; native rerun after fixes passed in1m04s.
Observed fixes: rapid double-tap false failure Snackbar and missing cancel for
CONFIRMED. Added backend-derived cancellationAllowed/canCancel; no backend edits.
Test source added to
frontend integration_test/post_p1_checkout_test.dart with guarded exact-file copy.
Local scripts/logs/private fixture/artifact backup in .local-runtime/post-p1-checkout.
Native rerun after fixes passed1m04s: one429000 COD order despite rapid double
tap, correct quote/variant/selected cart/stock hold, actual UI cancellation,
events/COD VOID and stock20 restored. Independent API verification passes.
Restore5 reference DBs compared69 old tables:0 missing/changed rows; all old
accounts/orders/payments/catalog/addresses/audit unchanged. Additional QA orders,
sessions/ledger/events/inbox retained. BUSINESS2/COD0 and business order hash
unchanged; QA6 orders/COD130000, two new QA orders cancelled/VOID/collected0.
Integrity/ledger/closedBatchHolds/payment pass; all reference DBs removed safely.
Normal APK rebuilt/installed and .e2e removed. SHA256
42B509F40E85CC0F6E726EEEB4840BDEA4F65C0CA944B570A1D86162B1630216.
App local data NOT preserved due Flutter runner cleanup; fresh onboarding
observed, Home restored as guest. Do not claim session/history recovery. Backend
QA login/API records unaffected. Before any future native run fix Flutter's
application-ID/cleanup detection and back up app data; suffix property alone
is insufficient. No further native rerun needed for unchanged passing code.
Canonical report docs/post-p1-checkout.md. Separate FE context, acceptance and
API status updated; final7 healthUP, only normal package remains/Home guest
observed. Both local runner wrappers disabled upfront to prevent reuse. Next:
correct native runner application-ID isolation before further device tests,
then remaining P2. No backend JAR/migration/permission changes this task.
Computer-use skill read for emulator observation; clean-code-context absent.

## Previous task: five P1 fixes completed and deployed

User authorized fixing Auth first, then Home/history and QA report isolation.
Implemented registration transaction, password-change security_version increment,
user-before-session locks for login/refresh to prevent reset races, transactional
refresh rollback. Auth tests cover HTTP old/new access, failed session insert,
failed reset/refresh and simultaneous login/refresh/reset. All Auth36 tests pass.

Flutter Home no mock seed/fallback or awaited session restoration; request
revision fence prevents stale data. History uses device-local50 public snapshots
with real-catalog revalidation/legacy-ID migration, missing products removed,
offline snapshots retained with notice and late refresh cannot undo clear/view.
Normal main provider replaced only, mock preview retained. Public catalog GETs
explicitly omit Bearer and never trigger session refresh. All426 Flutter tests
pass; analyze and normal debug APK build pass. External edits are exact-file
SHA256 guarded in .local-runtime/p1-fixes, preserve unrelated dirty work.

Added ReportDataScope BUSINESS/QA/ALL, additive reporting.test_accounts in
AuthV9/OrderV8/CustomerV9. Explicit account classification (not name patterns)
filters order/dashboard/COD/refund/product-sales/customer stats/directory and
optional return list; raw ownership/detail/history/audit remain unchanged.
Admin scope selector passes same scope through report pairs, paging and exports.
Auth/Order/Customer total163 tests pass/no skips. Admin105 tests, TS/lint/build pass.
Fresh5-DB backup restore verified in p1-fixes/backup-20261225T192736Z. Fresh runtime
plan for3 services used PID/start/command/JAR hashes;4 other processes retained.
Auth8081/Order8084/Customer8086 now run new JARs; all7 healthUP, admin5173 proxy
matches Gateway. Additive migrations applied; exactly two dedicated QA CUSTOMER
accounts classified across3 DBs via scripts/classify-qa-accounts.ps1. Idempotent
rerun preserves metadata. Current all-time BUSINESS2 orders/COD0; QA4 orders,
1 delivered/COD130000/refund100000. All financial/audit records retained.

Five restored reference DBs compared all old rows across66 tables: no missing
rows; accounts/business/money/stock/audit unchanged. One original refresh-session
row changed during normal app restoration, new sessions added normally. Reference
DBs removed with exact-name/OID guards; integrity/ledger/closed holds/payment pass.
Main HTTP smoke checks33 public products, hidden QA fixtures, original config,
anonymous reports401 and QA CUSTOMER403. OWNER report behavior verified via
isolated controller/React tests and main SQL, not extracted OWNER credentials.
Normal APK updated install-r on emulator5554; storage/session preserved, native
Home visible. No full native checkout rerun after P1 or physical/iOS test.
Evidence: docs/p1-fixes.md and ignored .local-runtime/p1-fixes. Do not rerun old
runtime manifests. Next scope is remaining P2 release/operations work in
docs/prioritized-roadmap.md; no P1 blocker remains within the tested scope.
No OWNER token extraction/reset, no agents/commit/PR, no record/ledger deletion.
clean-code-context skill remains absent; supplied continuity workflow used.

## Previous task: prioritized follow-up audit

User requested review and prioritized remaining work, not implementation.
Read current backend/Flutter/admin source and reconcile completed4-group main
acceptance. Canonical audit: docs/prioritized-roadmap.md (25Dec2026 UTC).
No app source/business data/runtime changes, no new tests run, no agents/commit.
clean-code-context skill still absent at supplied paths; continuity rules used.

Top source findings requiring isolated reproduction/fix: password reset only
revokes refresh and UserAccountRepository.updatePassword does not increment
security_version, leaving old unexpired access possible; AuthService.register
has no outer transaction across user insert + refresh-session issue (partial
registration if session insert fails). App Home still seeds/falls back to mock
and awaits restoreSession before publishing public catalog. RecentlyViewed
hydrates saved IDs only from mock catalog, dropping admin-created products.
Business reports include retained QA orders/receipts/refunds; no test marker.
Do not delete QA financial/audit records as a fix; design scoped test exclusion.

Before real release: separate Android release signing/API HTTPS flavors,
production SMTP and config/rate/body/network hardening, supervised processes,
scheduled off-machine backups/alerts and reproducible isolated CI/device tests.
Admin currently access-token-only with local logout/no refresh handling; clarify
session contract/expiry recovery. Other improvements: effective settings/profile,
customer read API for existing manual membership, server catalog paging/filters,
localization/accessibility and stale docs/checklists. COD/manual shipping/inbox
remain user choices; electronic payment/carrier/push are optional future scope.
Next recommended work: Auth fixes A01+A02, then Home/history A03+A04; no fix has
been implemented by this audit. Main acceptance evidence below remains valid.

## Previous task: four admin acceptance groups completed

All4 requested groups now accepted on main. User performed staff writes in
OWNER UI; automated checks used only existing QA other account credentials via
Gateway8080, never OWNER tokens or database permission writes. Main sequence:
CUSTOMER→SUPPORT→CATALOG→OPERATIONS→CUSTOMER. SUPPORT ticket/voucher allowed,
staff/stock/banner/report/order-create denied; CATALOG stock/banner allowed,
support/voucher/report/staff denied; OPERATIONS report allowed, stock write and
support/catalog/staff denied. Prior ADMIN access tokens were still unexpired
and immediately returned401 after each change/revoke, including remote service
policies. Old CATALOG/OPERATIONS refresh tokens also returned401. Fresh CUSTOMER
can read /me and public config; all7 representative admin routes return403.

Post-revoke Auth backup restore comparison passed: same QA account enabled as
CUSTOMER; only security_version(+4)/updated_at changed. All3 other accounts,
including OWNER, exactly unchanged. Audit has exactly grant SUPPORT, change
CATALOG, change OPERATIONS, revoke, all performed by active OWNER. Temporary
reference DB removed by exact name/OID guard. No persistent QA admin access.

Other3 groups verified earlier in this task remain complete: QA stock transfer2
out/back (default9→7→9, QA0→2→0, held0); voucher100000→99000 and one sale90000,
same-key retry/cancellation/paymentVOID/restored quota+stock/cart; QA banner
draft→public HOME/9999→hidden; public config5→6→5 and original contacts restored.
QA warehouse empty/inactive, voucher/sale off, product hidden,33 public products.
Retain QA CANCELLED orders and immutable audit; no real payment/shipping/messages.

Earlier checks in this same task:34 backend tests/no skips (31 PostgreSQL,3
unit),101 React +TS/lint/build pass. This continuation adds actual main staff
HTTP checks (44 detailed requests for change/revoke, plus SUPPORT), audit and
restore verification; did not rerun those unchanged suites. No production
source/API/migration/deployment change. Vite5173 had been restarted; backend7
retained. Preserve normal Android app/AVD; no native rerun in this continuation.

Fresh5-DB backup and66-table post-QA preservation/integrity checks are recorded
in backend .local-runtime/admin-acceptance. New evidence: staff-results.json,
staff-watch.log,staff-preservation-results.json. Private tokens/QA fixtures/dumps
must never be printed/shared. Details: backend docs/admin-acceptance.md and
frontend MAIN_ACCEPTANCE_REPORT.md. No agents/commit/PR/reset/seed. Required
clean-code-context skill absent; supplied continuity workflow followed.

No blocker for these4 groups. Further scope: physical phone/iOS/camera and
separately agreed integrations; do not imply all business/domain features exist.

## Previous task: live admin demo parity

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
Applied versions: Auth9/Catalog11/Customer9/Order8/Notification5 (42 files/69 tables).
Next versions10/12/10/9/6; NEVER rewrite applied SQL or repair checksums to hide edits.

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
Manual orders and multiwarehouse are complete. Not implemented: automatic loyalty earning/redemption,
editorial/outfit CMS, traffic/funnel/cost/profit/bank reconciliation, phone push/
scheduled dispatch, payment/carrier integration, automatic refunds/restock/exchange
orders, real-time chat/AI stylist. Agree operating/retention rules first for those.
clean-code-context skill absent at repo/Codex-home paths; supplied user workflow
followed directly. No agents, commits or PRs requested.

Current changed paths: OrderReportsController.java; RefundReportController.java; PostgresAdminOperationsTest.java; PostgresReturnIntegrationTest.java; PROJECT_CONTEXT.md. Targeted tests use disposable DBs; old preservation baseline is historical.
