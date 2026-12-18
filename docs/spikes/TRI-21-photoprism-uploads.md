# TRI-21: Uploading Photoprism photos to Meural — upfront or when shown?

Measured on 18 December 2026 against the real Photoprism (bender) and Meural account, through
Triptyque's own upload code (`POST /api/photoprism/uploads`). The 31 test uploads were deleted afterwards.

## How a photo gets onto Meural

1. Triptyque fetches the photo from Photoprism at the smallest of its fitted sizes that still fills a
   1920 × 1080 canvas turned the photo's way up: `fit_2560` for a 4:3 landscape, `fit_4096` for a 3:4 portrait,
   `fit_1280` for small photos. (`fit_1920` is only 1920 × 1200, which leaves portraits at 900 × 1200.)
2. Triptyque uploads it as one of the account's items (`POST /items`, `image` field), named after the photo.
3. Triptyque remembers which item each photo became (`photoprism-uploads.json`), so no photo is uploaded twice.

## Measurements

| What | Result |
| --- | --- |
| One photo, start to finish (10 photos, one at a time) | 1.0–2.8 s; mean ≈ 1.7 s |
| … fetching from Photoprism | 0.05–1.4 s (larger for `fit_4096` portraits) |
| … uploading to Meural | 0.9–1.5 s |
| Upload to image servable by Meural | 0.24–0.38 s |
| Size on Meural | 0.19–1.1 MB; mean 0.55 MB |
| 20 photos, 4 at a time | 9.1 s in all: 0.45 s per photo |
| Putting any item on a canvas (from TRI-18) | 10–60 s, often answered 502/504 |
| Meural storage | 6.2 GB used of 20 GB, so about 14 GB free (≈ 25,000 photos) |
| Photoprism library | about 56,000 photos and videos |

## The case: upload when first shown

- **It costs almost nothing.** About 2 s per photo, once per photo, against the 10–60 s Meural takes to
  put any item on a canvas. A schedule changes canvases every few minutes, so nobody would notice the wait.
- **It uploads only what is shown.** Left-out photos are never uploaded, and photos added to a moment or
  album later are picked up when the collection is next read, with no batch to rerun.
- **It doesn't need a big upfront job.** Uploading upfront would be quick (a 500-photo collection takes about
  4 minutes, 4 at a time), but it would spend storage on photos that may never be shown, and it would have
  to be redone whenever a collection changes. The whole Photoprism library (≈ 56,000 items) wouldn't fit in
  the 14 GB left anyway.
- **What upfront would buy** is independence from Photoprism at show time. With Triptyque deployed on
  Bender beside Photoprism (TRI-22), the two are up or down together, so that is worth little.

So Triptyque uploads a Photoprism photo the first time a schedule shows it, and reuses that Meural item
from then on.

## Left for later

- Uploaded photos stay on Meural until removed (`DELETE /api/photoprism/uploads/{uid}`). Nothing yet
  removes photos that no collection holds any more: at ≈ 0.55 MB each, 14 GB lasts ≈ 25,000 photos.
- Uploaded photos also appear in the Library under "Your uploads".
