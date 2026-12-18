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

## Follow-up: videos on the Dining Room canvases' SD cards (18 Dec 2026)

Asked on the card: can the videos on the Dining Room canvases' SD cards be shown as a Collection?

**Short answer: they can be listed (by name, per canvas), but not previewed, and each plays only on the
canvas whose card holds it.**

What the canvases' local API says (read-only calls):

- `get_galleries_json/` lists a gallery `{"id": "1", "name": "meural1", "type": "external"}` on all three Dining
  Room canvases: the SD card. (The spike above missed it: it only looked at cloud galleries.)
- `get_frame_items_by_gallery_json/1/` lists the card's files, different on each canvas:

  | Canvas | Videos |
  |---|---|
  | Dining room left (192.168.1.254) | Lake district clouds.mp4 |
  | Dining Room middle (192.168.1.161) | Lake district rain.mp4, Silbury Hill.mp4 |
  | Dining room right (192.168.1.22) | Tamadot pond.mp4, Dusk in the gardens.mp4, Asni over pool.mp4, Garden clouds.mp4 |

  Each entry looks like `{"title": "Silbury Hill.mp4", "author": "External", "type": "video", "src": "",
  "thumb": "", "id": 2, "key": 2, "external_id": "2", "play_in_browser": false}`. `id` is the same for every file
  on a card (it seems to name the card), so a file is identified by `key` / `external_id`.
- `src` and `thumb` are empty and `play_in_browser` is false: the canvas won't hand the file over, so Triptyque
  can't make a thumbnail or preview. These videos are not in the Meural cloud either, so Meural has no item ids
  for them and the cloud's "show item" command (which schedules use) can't play them.
- `get_gallery_status_json/` reports `{"current_gallery": "1", "current_item": "2"}` while a canvas plays from
  its card, so Triptyque can tell when an SD-card video is showing, and which card it's on (not which file:
  `current_item` is the shared `id`).
- Playing one would go through the local API: `control_command/change_gallery/1` and then presumably
  `control_command/change_item/<key>`. The frame's own web UI defines `change_item` but never calls it, so what it
  expects is unconfirmed; trying it means sending commands to a real canvas.

What a "SD card" collection could therefore be:

1. **Listing**: a collection per canvas (or one, tagged by canvas) of its card's videos, titles only, with a
   placeholder instead of a thumbnail. Read-only, safe, small.
2. **Playing from Triptyque**: a Play button and/or schedules that include SD-card videos, sending the local
   commands above to the right canvas. Needs a test on a real canvas to confirm `change_item`, and schedules would
   need to know an SD-card video belongs to one canvas only.

### Playing them (tested on Dining Room middle, with permission)

- `control_command/change_gallery/1` starts the canvas on its card, carrying on from the video it played last:
  afterwards `get_gallery_status_json` reports gallery 1 and `control_check/video/` reports `true`.
- `control_command/change_item/<key>` is accepted and sets `current_item` to the key, but `control_check/video/`
  then reports `false` (and stayed `false` for 30 s), so whether it plays that video is unconfirmed: someone
  needs to watch the canvas while it's sent. Choosing an item first and then the gallery doesn't help: the
  gallery switch resumes the last-played video regardless.
- A schedule's cloud "show item" takes the canvas off its card again.

Built (TRI-5, follow-up): the Library's **SD cards** page lists each canvas's videos (no previews) and a **Play**
button sends `change_gallery`. Playing a particular video waits on the observation above.
