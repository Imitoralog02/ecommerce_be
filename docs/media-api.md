# Private customer images

Implemented in Customer service and forwarded by Gateway. Every endpoint below
requires the existing Bearer session. Images are private to the authenticated
owner, including ADMIN accounts: there is no public image URL or role bypass.

| Method | Path (after /api/v1) | Result |
| --- | --- | --- |
| POST | /media/images | multipart/form-data: file and purpose; 201 metadata |
| GET | /media/images | Owner's metadata, newest first; no binary payloads |
| GET | /media/images/{id} | Owner's canonical JPEG bytes; no-store and nosniff |
| DELETE | /media/images/{id} | Owner-only deletion; 204, subsequent reads 404 |

purpose is ATTACHMENT, REVIEW or RETURN_EVIDENCE. A response item is:

```json
{
  "id": "aabbccdd-1234-4567-89ab-123456789abc",
  "purpose": "ATTACHMENT",
  "contentType": "image/jpeg",
  "sizeBytes": 24521,
  "width": 1200,
  "height": 1600,
  "createdAt": "2026-12-21T15:00:00Z"
}
```

Input limits: one JPEG/PNG file, at most 8 MiB; maximum decoded 20,000,000 pixels
and 10,000 per source dimension. Actual decoding determines the format; filename
and claimed MIME are not trusted. Images are re-encoded without original metadata
to JPEG, long edge at most 1600px; transparent input uses a white background.
No original file, filename or arbitrary filesystem path is persisted.

Migration V5 stores metadata and normalized BYTEA together in media.images in the
Customer PostgreSQL database. Existing database backup/restore includes images.
This is bounded storage for the current MVP; a separate object store can later
replace the payload implementation behind the same authenticated contract.
Default quota is 50 images and 50 MiB of normalized bytes per owner. A transaction
locks customer.customer_users before checking/inserting, including concurrent
uploads across service instances. No catalog seed/reset is required.

Responses: 400 for missing/invalid fields or corrupt pixels; 401 without a session;
404 for absent or another owner's ID (read/delete); 409 when the image quota is
full; 413 over size; 415 when actual bytes are not JPEG/PNG. Customer multipart
limits are 8 MiB file/9 MiB request. Gateway bounds media request bodies at 10 MiB.

Flutter's main runtime uses image_picker and RemoteMediaRepository. References
stored in drafts are media:<id>; MediaReferenceImage fetches binary with the
current authenticated session and never puts access tokens in URLs. Picker
results are uploaded before returning a reference. Android lost selections and
failed uploads can be retried by their original account from the private library.

This API does not submit reviews/returns, identify image contents, publish public
review photos, or change catalog product images. Those business APIs and future
attachment/publication permissions remain separate work.

Verification: all Customer/Gateway tests (31) passed, including disposable
PostgreSQL persistence/ownership/concurrent quota tests and Gateway multipart,
binary/header and size checks. Live local Gateway smoke used two new disposable
accounts: real JPEG upload/read/list/delete, cross-owner 404, anonymous 401,
spoofed SVG 415, oversized file 413. Their rows/media were removed by exact test
IDs/emails. Existing customer data was not used for mutations.

## Review publication

The review API can copy explicitly consented owner-held REVIEW/ATTACHMENT photos to separate public snapshots. Private originals remain owner-only. Removing a private original does not withdraw the public copy; deleting its review does. See [reviews-api.md](reviews-api.md).
