# Verified product reviews

Customer service owns review data; Gateway routes nested product review paths
to Customer before the general Catalog /products route.

| Method | Path after /api/v1 | Access |
| --- | --- | --- |
| GET | /products/{productId}/reviews?page=0&size=20&filter=ALL | Public, optional session supplies mine/helpfulByMe |
| POST | /products/{productId}/reviews | Authenticated owner of a delivered order |
| PUT | /reviews/{id}/helpful | Authenticated, idempotent; no self vote |
| DELETE | /reviews/{id}/helpful | Authenticated, idempotent removal |
| DELETE | /reviews/{id} | Author only; removes published images and votes |
| GET | /reviews/{reviewId}/images/{imageId} | Public JPEG snapshot explicitly published with review |

POST body:

```json
{
  "orderId": "owned-delivered-order-id",
  "selectedSize": "M",
  "selectedColor": "Đen",
  "rating": 5,
  "comment": "Chất vải mềm và đường may rất đẹp",
  "fit": "TRUE_TO_SIZE",
  "heightCm": null,
  "weightKg": null,
  "imageIds": [],
  "publishImages": false
}
```

Ratings 1..5; trimmed comment 10..2000 characters; fit SMALL/TRUE_TO_SIZE/LARGE;
optional height80..250/weight20..300. At most five distinct private image UUIDs.
Photo publication requires publishImages=true. Only the author's REVIEW or
ATTACHMENT images can be copied; RETURN_EVIDENCE images are never implicitly
published. Original /media/images/{id} stays owner-only. Published copies use
different UUIDs and are served only by the review-specific image endpoint.

The author's Bearer is forwarded to GET /orders/{id} on Order service, which
enforces ownership. It must return the matching order ID, status DELIVERED and
an exact product/size/color match. Missing/foreign orders return404; not yet
delivered409; wrong variant400; unavailable Order service503. No caller-provided
buyer name, reward, verified flag or user ID is trusted or stored publicly.
Public buyer labels are generic; contact, account and order IDs are not exposed.

V6 adds review.product_reviews, published_images and helpful_votes in Customer
PostgreSQL. One review per owner/order/product/size/color. Repeating the same
submission returns the existing review; changing an existing one returns409.
Authors can delete and write again. Customer row locks serialize duplicate
submissions/votes; votes have an independent unique key. Publication snapshots
are atomic and survive deletion of a private original. Deleting the review
cascades copies/votes; subsequent image reads404. GET metadata/image responses
use no-store. The private library warns that private deletion does not withdraw
an already published review copy.

GET pages contain content, page, size, totalElements, totalPages and summary.
Filters: ALL, WITH_IMAGES, FIVE_STARS, MEASURED. summary always aggregates all
reviews for that product (count, averageRating, ratingCounts1..5), independently
of filtering/paging. No sample catalog counts are added. Legacy Catalog seed
rating fields are not rewritten; Flutter uses review API summary for review UI
and hides the old seed rating badge in Home's essentials edit.

Flutter enables review entry on delivered orders, with item/variant selection
for multi-item orders. Product details link to real reviews with loading/error/
retry, pagination, filter, author deletion and helpful votes. Photos and body
measurements require explicit sharing choices; no demo coin reward is credited
for a real submission. Mock repositories remain available for previews/tests.

Return/refund submission, moderation/reporting, account deletion, loyalty rewards
and aggregate propagation to other services are outside this implementation.
