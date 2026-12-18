# TRI-25: The middle canvas's spurious on-screen menu

18 December 2026, on the Dining Room middle canvas (57042, 192.168.1.161).

## Can Triptyque tell when the menu is showing?

No. With the menu closed, and again two seconds after opening it with one "up" key
(`/remote/control_command/set_key/up/`, as the Home page's direction pad sends), nothing in any of these
changed apart from the clock, light level and Wi-Fi signal:

- `control_check/system/`, `sleep/`, `video/`, `als/`, `backlight/`
- `identify/`, `get_gallery_status_json/`, `get_frame_items_by_gallery_json/1/`

Guessed endpoints (`control_check/menu`, `info`, `informationcard`, `overlay`, `ui`, `status`) answer
`{"status":"fail"}`. Meural's cloud record of the canvas has no menu state either. So detect-and-cancel
isn't possible.

## What was done instead

The menu is the overlay the canvas's gesture sensor brings up; a false gesture would explain it appearing
"at random" on one canvas. On the middle canvas only, through Meural's API (`PUT /devices/57042`):

| Setting | Was | Now |
| --- | --- | --- |
| `overlayDuration` (seconds the overlay stays up) | 120 | 10 |
| `gestureFeedback` (on-screen feedback when the sensor sees a gesture) | on | off |
| `gestureFeedbackHelp` (hints with that feedback) | on | off |

Gestures themselves still work. Schedules save and restore only `previewDuration`, `galleryRotation` and
`schedulerEnabled`, so switching a schedule off leaves these alone. To undo: set them back in the Meural app
(or `PUT` the old values).
