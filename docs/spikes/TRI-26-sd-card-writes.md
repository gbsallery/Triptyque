# TRI-26: Can Triptyque write to a canvas's SD card?

18 December 2026, on the Dining Room middle canvas (57042, 192.168.1.161), with a 245 KB JPEG
(a 1920-wide Photoprism preview of "Portrait / Morocco / 2026", `ptise70xk0x063j9`).

## Result: no, not over the network

- **`POST /remote/postcard/`** (multipart field `photo`) is the only local endpoint that takes an image.
  It answered `{"status":"pass","response":"Postcard is ready. You can check your frame now."}` in 0.76 s.
  A postcard is shown, not stored: afterwards the SD card (`get_frame_items_by_gallery_json/1/`) still held
  its 2 videos, `free_space` was unchanged (3727 MB), the galleries were unchanged, and `galleryStatus` still
  reported the item the schedule had sent.
- **Postcards do show.** At 22:52 a Yorkshire landscape (`_DSC5689`, a 25 KB thumbnail) sent to
  `POST /remote/postcard` (no trailing slash) appeared on the middle canvas while the other two kept
  their scheduled Morocco photos (seen in the room). Two earlier sends of the Morocco portrait to
  `/remote/postcard/` (with the slash) also answered "ready", but nobody saw them: the first while nobody
  was in the room, the second perhaps mistaken for a scheduled Morocco photo, though the canvas then
  reported its scheduled item. Use the address without the slash, as Home Assistant's Meural integration
  does.
- **No upload endpoint.** A GET of a POST-only endpoint answers without acting ("This is not a post request"
  for `postcard/`), so GETs could look for others safely:
  - top-level names (`upload`, `upload_file`, `upload_image`, `upload_video`, `upload_sdcard`, `sdcard`,
    `sdcard_upload`, `save_postcard`, `file(s)`, `media`, `add_item`, `add_media`, `item(s)`, `import`,
    `copy`, `store`, `sd`, `photo`, `image`, `video`, `gallery`) all return the web server's 404 page;
  - `control_command_post/` names (`upload`, `postcard`, `upload_file`, `add_item`) answer "Undefined
    instruction", as made-up names do.
- The multi-gigabyte videos already on the cards must have been copied on with a card reader.

## What this means for video

| Route | Size limit | Stays on the canvas | Played by |
| --- | --- | --- | --- |
| Meural cloud upload (`POST /items`) | 200 MB a video (`maxVideoSize`) | fetched when shown | any canvas, as photos are now |
| SD card, copied on by hand | the card (3.7 GB free on the middle one) | yes | only the canvas holding the card |
| Postcard | an image; not tried with video | no (temporary) | the canvas it's sent to |

## Playing a chosen SD-card video (18 Dec 2026, middle canvas, watched in the room)

- `control_command/change_item/<key>` sets `current_item` to the key but blanks the screen; it doesn't play it.
- `control_command/change_gallery/1` resumes the card at the video it played last (Silbury Hill, twice), whatever
  `change_item` chose.
- `control_command/set_key/right/` while the card plays moves to its next video (Silbury Hill → Lake district rain).
- While the card plays, `current_item` is the playing video's key; `control_check/video/` isn't reliable (it read
  false while Silbury Hill played).

So Triptyque plays a chosen video by starting the card, then swiping right until `current_item` is its key
(`SdCardPlayer`), and counts it over once `current_item` moves on or the canvas leaves the card.

Built: an **SD card** source (one per canvas; tick it on Library → SD cards) whose videos schedules play only on
that canvas, each to its end: the canvas sits out changes while it plays and changes at the next check after.
A card holding a single video may loop it, in which case the canvas keeps it until it's taken off the card's
source or the schedule is switched off.
