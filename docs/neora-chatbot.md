# NÉORA Chatbot — Gemini

Flutter adds a public **Chatbot** tab while retaining the existing tab IDs:
Home 0, Shop 1, Notifications 2, Cart 3, Profile 4, Chatbot 5. Visual order is
Home, Shop, Chatbot, Notifications, Cart, Profile. FAQ/purchase guidance can be
asked as a guest; private destination screens still require login.

## Server setup

The key belongs only in the backend process environment or the ignored backend
`.env` for local `bootRun`. Never put it in Flutter defines, APK/assets, Git,
screenshots or request URLs. Only configure provider settings on the server.

```dotenv
NEORA_CHATBOT_ENABLED=true
GEMINI_API_KEY=your-private-key
GEMINI_MODEL=gemini-3.1-flash-lite
NEORA_CHATBOT_REQUESTS_PER_MINUTE=12
NEORA_CHATBOT_DAILY_LIMIT=100
```

Create a key in [Google AI Studio](https://aistudio.google.com/apikey).
The model is configurable; use a model available to the key's project. The
example uses stable `gemini-3.1-flash-lite`, which supports structured output
and has a Free Tier in the
[model documentation](https://aistudio.google.com/docs/models/gemini-3.1-flash-lite).
This implementation uses the documented
[generateContent REST API](https://aistudio.google.com/api-reference/generate-content/generate-content),
with `x-goog-api-key`, separate `systemInstruction`, text-only contents and
JSON-schema output. No external SDK/dependency is added.

Both Gateway and Customer must run the updated code. Add environment values
through the usual service launcher; loading `.env` via Gradle is specific to
local `bootRun`, and a raw `java -jar` does not load `.env` automatically.
Deploy/restart through the existing guarded workflow; this source change does
not restart running services, alter databases or migrate user sessions.

## API contract

`POST /api/v1/chatbot/messages` is public. It accepts at most 9 text turns, starts
and ends with `user`, permits only `user` / `assistant`, limits user messages to
1000 characters and assistant context to 6000 characters, and caps total context
at 32000 characters. The HTTP guard additionally caps the JSON body at 128KiB.

```json
{"messages":[{"role":"user","text":"Điểm danh nhận bao nhiêu xu?"}]}
```

```json
{"answer":"Bạn nhận 100 xu mỗi ngày, tương đương 100đ demo.","actions":["COINS"]}
```

Responses are `Cache-Control: no-store`. Buttons accept only SHOP, ORDERS,
VOUCHERS, WALLET, COINS, HELP, ACCOUNT, SIZE_GUIDE, RETURNS. They only open app
screens; neither the AI nor this endpoint creates/cancels orders, performs
payments, issues refunds, activates wallets or submits support tickets.

- Disabled or missing key: 503 / CHATBOT_NOT_CONFIGURED; no paid provider call.
- Request budget exhausted: 429 / CHATBOT_RATE_LIMITED plus Retry-After.
- Redis unavailable: 503; no provider call (budget protection fails closed).
- Provider HTTP429/503: sanitized CHATBOT_PROVIDER_BUSY with Retry-After30; no automatic retry.
- Other provider errors, invalid/truncated/blocked output, timeout: sanitized 503.
  Upstream response bodies and credentials are never returned to the app.

Redis enforces the per-verified-address minute limit and a global UTC-day budget.
The existing HTTP_TRUSTED_PROXIES policy determines whether the actual client's
forwarded address is trusted. Without trusted proxy configuration, traffic via
the same gateway can share one socket-address budget. Configure exact trusted
hops through the existing environment guide; do not trust arbitrary XFF.
These request limits are not a monetary billing guarantee; provider billing and
project quotas remain controlled in the Google project.

## Knowledge and privacy

`customer-service/src/main/resources/chatbot/neora-knowledge.txt` holds the
reviewable NÉORA facts and instructions. It distinguishes the 100000 VND local
wallet activation gift from 100 daily demo coins, real voucher APIs, COD,
conditional returns and human-support ticket workflows. Customer reads a bounded
sample from the existing public catalog without a bearer token, whitelists the
fields and explicitly marks the data as untrusted context. If catalog is down,
it says so rather than fabricating prices, inventory or products.

No addresses, orders, customer profiles, tokens or private images are retrieved
for Gemini. Users' typed messages and recent assistant replies are sent to
Google; the app discloses this near the composer and asks users not to send
passwords/OTP. No local database/chat-history storage or server conversation
logging is added. Conversation is in-memory, bounded, retained across tab
switches, cleared by “Hội thoại mới” or account change; late responses are fenced.
Model-generated natural language may still be wrong; checkout, product/order
screens and staff support remain authoritative.

## Checks

Targeted JUnit tests use ephemeral loopback HTTP stubs for Gemini/catalog,
MockMvc for validation/public-route security, mocked Redis decisions, and a
gateway proxy fixture. They do not use real Gemini credentials, call paid AI,
read/write main databases, restart services or touch the Android app. The Flutter
tests use HTTP/repository fakes for request history, retry, navigation and layout.
A real Gemini smoke requires a separately configured key and updated services;
do not describe mock-provider results as live Gemini acceptance.

### Live check after configuration and guarded rollout

Once updated Customer/Gateway actually receive the configured environment:

```powershell
pwsh -File scripts/smoke-chatbot.ps1
```

This sends one public NÉORA coin question through Gateway and validates the
answer/action shape. It can consume one Gemini request; it never logs in,
creates orders or modifies business data. A mocked test pass is not a live pass.
The dev service manager freezes an environment snapshot: editing `.env` alone
does not update running generations. Do not manually patch its private snapshot;
use a compatible, reviewed configuration rollout before claiming AI is enabled.
Live acceptance on 2026-12-29 used the existing seven bootRun services. Google
returned HTTP503/high demand for gemini-helium. Only GEMINI_MODEL in .env was
changed to gemini-3.1-flash-lite; only verified Customer was restarted as bootRun.
Coin guidance, wallet activation and a contextual withdrawal follow-up all
returned HTTP200 through Gateway; oversized input returned400. Actions and
no-store headers were valid. All7 services were UP and the other6 process
identities unchanged. No JAR release was imported. Private receipts are under
.local-runtime/chatbot-live/f762b968-83b9-4ac7-b32b-8b43b9c6d33a.
The stale manager is stopped/detached; do not start it against occupied bootRun
ports or assume its old recorded PIDs are the current services.
