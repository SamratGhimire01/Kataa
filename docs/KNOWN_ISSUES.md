# Known issues (ranked by how likely a real person hits them)

Last updated 2 Dec 2026 (F0). HIGH = common sentence or situation, fix before the feature closes. MEDIUM = plausible, needs
Samrat's sign-off to ship. LOW = rare phrasing, listed only. Rule from the review history: stop when only LOW remain.

## HIGH
- H1 Reminders do not ring like an alarm: no alarm-stream sound, no full-screen alarm screen, nag reminders can be swiped away.
  Without the exact-alarm permission the app silently falls back to an inexact alarm. Fix in F1.
- H2 "tomorrow at 7 pm call the dentist" (time first, task after) is read as a plain note, not a reminder. Fix in F1 (corpus line is in
  resources/corpus/sentences.tsv).
- H3 Reminder delivery on Xiaomi/Oppo/Vivo/Samsung battery savers is unverified on real phones. F1 adds the late-reminder log; F2 adds the
  reliability check screen.

## MEDIUM
- M1 "that is wrong it is in the red drawer" (a correction without "no,") is saved as a new note. F1/F4.
- M2 The online voice recognizer (Google) hears spoken passwords. Mitigation until F6: passwords should be typed; the Settings switch
  "Online voice" turns Google voice off.
- M3 Geofence firing for store reminders has never been verified on a real phone. F5.
- M4 Assistant.kt (about 1,200 lines) and MainActivity.kt (about 1,600 lines) are too large; splitting is a refactor with regression risk and is
  scheduled with F2 (screens), not F0.

## LOW
- L1 Rare phrasings found by the 18 bug-hunter passes (84 bugs fixed) will keep appearing; they go into the corpus file, not into new regexes.
- L2 Frozen extras (lists, journal, ideas, categories, timeline, car Bluetooth) are hidden but their code and tests remain; they are not part of
  any gate until reopened (F8).
