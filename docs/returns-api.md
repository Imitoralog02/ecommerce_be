# Return requests (Customer service)

Gateway base: `/api/v1`. All routes require Bearer authentication. Customer V7
adds the `aftersale` schema without changing existing orders, reviews or media.
Responses and evidence use `Cache-Control: no-store`; photos are JPEG/nosniff.

## Customer endpoints

| Method | Path | Behavior |
| --- | --- | --- |
| GET | `/returns/eligibility?orderId=...` | Owned order, delivery deadline and remaining quantity per exact product/size/color. |
| POST | `/returns` | Submit with UUID `Idempotency-Key`; returns 201 and stored request. |
| GET | `/returns?orderId=...&page=0&size=20` | Owner-only history; order filter optional, size capped at 50. |
| GET | `/returns/{id}` | Owner-only request, item snapshots and status history. |
| POST | `/returns/{id}/cancel` | Cancel SUBMITTED only. Repeating cancellation is idempotent. |
| GET | `/returns/{id}/images/{imageId}` | Owner-only private evidence snapshot. Both request and image IDs must match. |

Submission:

```json
{
  "orderId": "owned-order-id",
  "items": [{"productId":"product-id","selectedSize":"M","selectedColor":"Black","quantity":1,"targetSize":"L"}],
  "reason": "SIZE",
  "solution": "EXCHANGE",
  "note": "Please exchange the size",
  "imageIds": ["uploaded-private-media-uuid"]
}
```

Reasons: SIZE, QUALITY, NOT_AS_DESCRIBED, CHANGE_OF_MIND, OTHER. Solution:
EXCHANGE or REFUND. OTHER requires at least 10 trimmed Unicode code points.
Note is at most 2000 characters; 1..50 distinct variant lines, quantities 1..100,
and at most five distinct media IDs. REFUND has no target size. EXCHANGE requires
a different size which exists in current Catalog. This is a requested size,
not an inventory reservation; availability is confirmed during manual processing.
No wallet payout, instant refund or promised turnaround is exposed.

Customer forwards the original customer Bearer to owned Order GET and events
GET. Order must be DELIVERED; the earliest recorded DELIVERED event establishes
the 30-day period. Exact deadline is excluded. Missing/future delivery evidence
cannot establish eligibility; no fabricated date fallback for legacy orders.
The server checks item identity, purchased quantity and price from Order, never
client author, status or amount. It also checks used quantity across all requests
except CANCELLED/REJECTED. Owner row locks serialize concurrent submissions,
cancellations and admin updates so different keys cannot over-return a variant.

Requests normalize note/target size and sort variant lines for UUID-key retries.
Same owner/key and body returns the original result even after the window closes
or Order becomes unavailable. Reusing a key with changed content returns 409.
The Flutter form keeps one key for identical retry attempts while open; after
restart use server history to find an existing request. Quantity guards remain
authoritative if a client loses its key.

Photos must be owned RETURN_EVIDENCE or ATTACHMENT uploads. Copies are made
atomically under separate private IDs, not public review IDs. Foreign, deleted,
missing or REVIEW-purpose images roll back the entire new request. Deleting the
private original does not erase submitted evidence. Customers and authorized
admins can read it; no anonymous/public evidence URL exists. Cancellation retains
the private case/audit record. Automated retention/account deletion is future work.

## Response

`id`, `orderId`, `reason`, `solution`, `note`, `status`, `maxRefundAmount`,
nullable `refundAmount`, nullable `resolutionReference`, `createdAt`, `updatedAt`,
`items`, private `imageIds` and ordered `events`. Events expose sequence, status,
note and createdAt, not internal actor IDs. Item snapshots include title, product,
original size/color, quantity and optional requested size. Pages expose content,
page, size, totalElements and totalPages. Owner identity/contact is not included.

Money is VND. `maxRefundAmount` bounds selected goods after proportionally
allocating the order discount, rounded down; shipping is excluded. It is a cap,
not a promise or transfer. `refundAmount` is present only after an administrator
records an already executed external refund with a positive amount <= cap and
a transaction reference. References for recorded refunds are unique in storage.

## Admin endpoints

ADMIN role is checked before reading any case or evidence. Other authenticated
roles receive JSON 403 (not 401 or a container error dispatch).

- GET `/admin/returns?page=0&size=20`
- GET `/admin/returns/{id}`
- GET `/admin/returns/{id}/images/{imageId}`
- PATCH `/admin/returns/{id}/status`

Status body: `status`, nonblank `note` (3..1000 trimmed characters), optional
`reference` (<=100 characters), optional integer `amount`.

Allowed transitions:

```text
SUBMITTED -> APPROVED -> RETURN_IN_TRANSIT -> RECEIVED
          -> REJECTED                         -> EXCHANGE_SHIPPED -> COMPLETED
          -> CANCELLED (customer only)        -> REFUND_RECORDED
```

The RECEIVED branch is determined by the request solution. EXCHANGE_SHIPPED
requires a shipment reference; REFUND_RECORDED requires a transaction reference
and bounded amount. Amount is rejected at all other steps; unrelated references
are rejected. Same current step and same input is idempotent, different input or
skipped/backward/terminal transitions return 409. A row lock and ordered audit
events prevent duplicate concurrent transitions. Refund recording does not call
a bank, payment gateway, demo wallet or stock service. Receiving goods, shipping
the replacement, reconciliation and payment execution remain manual operations.
The purchasing app contains no admin status-edit controls.

## Errors and checks

401 unauthenticated/expired session; 403 forbidden admin route; 404 foreign/missing
order/case/photo; 400 invalid body/size/evidence duplicates; 409 window, overlap,
key conflict or invalid transition; 503 unavailable Order/Catalog verification.

New tests cover real disposable PostgreSQL snapshots, owner isolation, rollback,
idempotent/concurrent creation, cancellation and quantity release, refund bounds,
exchange/rejection, pages, delivery window, Catalog sizes, real HTTP Order/events
Bearer forwarding, role checks/403 serialization and Gateway forwarding. No main
customer orders were delivered or refunded to test this workflow. Positive create
uses a fake Order/Catalog boundary plus isolated real persistence. Gateway local
smoke checks reads, access denial and invalid inputs using a temporary test account.

Not implemented here: automatic payout/webhook, stock reservation/restocking,
carrier pickup integration, push notifications or a retention policy.

## Admin UI integration

The existing `../ecommerce_admin` project now provides live case pages/detail, private evidence viewing and confirmed manual status/refund recording. See its `docs/returns-integration.md`. The purchasing app remains separate. This UI connection required no backend migration or source changes; it does not execute payments, shipments or inventory operations.
