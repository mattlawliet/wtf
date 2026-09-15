---
id: "002"
title: A help text that promises a gesture we refuse to build
type: task
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

`ShulkerGridScreen.kt:853-854`, in the `?` overlay:

```
Hold or look at a shulker box, then press <key>.
Works on: box in hand, box in inventory, or placed block you're looking at.
```

The last clause is false. `toggleHappyForHoveredSlot` handles an open shulker screen, a hovered
slot in any container screen, and - as of 2026-09-15 - the main-hand box when no GUI is open.
Looking at a placed box and pressing the key does nothing, silently.

**Decided (grilled 2026-09-15): correct the text, do not build the gesture.** Not a cost call -
a hazard one. A look-to-mark keybind fires at whatever box you happen to be facing, so a stray
press near a placed box silently toggles it off, and an unmark is invisible until you go looking
for a marker that is not there.

Open inside that:

- **What the corrected text says.** It has to describe the three gestures that do work without
  implying a fourth, and "box in hand" now means the **main hand with no GUI open**, which is a
  different sentence from "hold a box".
- **Whether the rest of the overlay is honest.** Nobody has read it against the code since the
  gestures changed. Same pass should check the marker/colour/glow lines and the search help.
- **Whether a placed box has any marking path at all.** Opening it and pressing the key works
  (the `ShulkerBoxScreen` branch). If that is the answer, the text should say so rather than
  leaving the user to guess.

## Settle

The overlay describes only gestures that exist, checked line by line against the handler.

## Outcome 2026-09-15: whole overlay read against the code, four lies removed

`renderInfoOverlay` in `ShulkerGridScreen.kt` now lists exactly the three branches
`toggleHappyForHoveredSlot` has: the slot under the cursor in any container screen, the main
hand with no screen open, and the box's own screen being open. That last one is the answer to
the third bullet - a placed box **can** be marked, by opening it, and the text now says so
instead of promising a gesture at the crosshair.

The honesty pass over the rest turned up three more, none of them the reported one:

- **`Blur`** in the help, **`Blur BG`** on the button it describes.
- **The stack refusal was undocumented.** `count > 1` prints "can't mark a stack - split to a
  single box first". Nothing told the user that before they hit it.
- **Cyan claimed "external storage".** The section takes every `ex-inv` entry, and `scan:cleanup`
  produces those by clearing `coords` when a box it was tracking stops being anywhere it can
  see - "we lost it" rendered in the same colour as "it is in that chest". Now says "left your
  inventory" with both meanings spelled out, and the `§c[LK]` prefix, which appears on these rows
  and was explained nowhere, has a line.

Colours, section grouping, the search help and the other two toggles were checked and are
accurate; left alone. Dead `toggleLine` val (computed, never rendered) deleted with the rest.

Not verified in the dev client yet: the overlay is text in a `listOf`, and the box sizes itself
from the longest line, so the only thing a run can show is whether the new lines wrap oddly.
