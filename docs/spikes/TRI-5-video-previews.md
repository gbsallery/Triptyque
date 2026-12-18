# TRI-5 spike: previews of video playing on a Meural

**Question.** When a Meural is playing video from its internal storage (SD card), can Triptyque get hold of
that video to render a preview?

**Answer.** Yes, from the cloud, not from the frame. Everything on a Canvas's internal storage is synced
from the Meural cloud, and a video item there is an **animated GIF** that any browser can play as-is. The
frame itself does not hand its media files out.

Investigated 2026-12-18 against the account's four Canvas II frames (firmware 2.3.2–2.3.3) and the cloud
API at `api.meural.com/v1`.

## What the frame exposes (local API, `http://<localIp>/remote/…`)

| Call | Result |
| --- | --- |
| `get_gallery_status_json/` | Current gallery and item ids, e.g. `{"current_gallery":"346969","current_item":"12703394"}` |
| `get_galleries_json/` | 14 galleries, all `type: "images"`, all cloud galleries (no separate SD-card or local source) |
| `get_frame_items_by_gallery_json/{id}` | Title, year, medium, description for each item, but `src` and `thumb` are **empty strings** |
| `GET /images/items/cover/<file>` (paths the frame itself advertises) | **403 Forbidden** |

So the frame tells us *what* it is showing, but will not serve the media. Some frames also time out on
the local API at times (two of four did during the spike), so it is not reliable enough to depend on alone.

## What the cloud exposes (`api.meural.com/v1`)

- Each device reports `frameStatus.currentItem` (and `currentGallery`), the same ids as the local API.
- `GET /items/{id}` for a video item returns `type: "video"`, with `image` and `originalImage` pointing
  at a signed CloudFront URL for an **animated GIF**. For the account's one video item ("Hol 0017b", 1080×1920)
  this was a 770 KB `GIF89a`; `hero`/`hero2x` are a smaller GIF.
- There is no separate video file (no MP4 URL, `srcAttrs` is empty): the GIF *is* the media the frame plays.
- Of 1,173 items in the account library, 1 is a video; the rest are images.

## How to build the preview

1. Take `frameStatus.currentItem` from `GET /user/devices` (already fetched for previews), or the
   local `get_gallery_status_json` when fresher data is needed.
2. `GET /items/{currentItem}`; if `type == "video"`, use `image` (full size) or `hero` (smaller) as
   the preview `src`. An `<img>` animates a GIF, so `MeuralFrame` needs no change.
3. Cache item lookups by id (TRI-8's library cache can serve this). The CloudFront URLs are signed and
   expire (`Expires=` in the URL, about 4 hours), so cache the item metadata and refresh URLs rather than
   storing them indefinitely.

## Not verified

- No frame was playing the video during the spike, so it's unconfirmed whether the device's
  `currentImage` already points at the GIF in that case (it may be a still). The lookup above works either way.
- Content copied onto storage by some route other than the Meural app or web upload was not tested. Nothing like
  that appeared on these frames, and the local API would not serve it if it existed.
