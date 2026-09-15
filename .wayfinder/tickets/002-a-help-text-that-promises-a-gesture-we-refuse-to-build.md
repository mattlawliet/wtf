---
id: "002"
title: A help text that promises a gesture we refuse to build
type: task
status: open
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
