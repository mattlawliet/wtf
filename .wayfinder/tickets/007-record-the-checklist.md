---
id: "007"
title: Record the checklist
type: task
status: open
assignee:
blocked_by: ["006"]
parent: map
---

## Question

`CHECKLIST.md` is a nine-scenario manual test plan whose **Recording table has never had a single
row filled in**, and proto.1's changelog carries seven more "needs in-game verification" items
that have never been recorded either. Between them they are the only coverage for the three
paths that still resolve identity outside the shared ladder.

This is the map's verification gate: the fixes are believed, this is where they are **shown**.

The nine: place, break-and-pick-up, drop-and-pick-up, hopper extraction to last-known, retrieve
from last-known, two same-named boxes not swapping, an untracked box in a chest, a resync not
producing a false last-known, cross-container recovery.

proto.1's seven: corrupt a save by hand, recover from `.bak` with the primary deleted, server A
to server B with no carry-over, resize the window with a chest open (the close handler must run
once), an ender chest opened while turning away on a laggy server, two identical unnamed boxes in
one chest across a relog, and the checklist itself.

Open inside that:

- **Which of the sixteen need a live server** and which the dev client can stage. Hopper timing
  and resync behaviour are the honest server cases; the rest are local.
- **What a failure does to this map.** A failed scenario is a new real defect, which means a new
  ticket and this gate reopening - that is the point of it being a gate.
- **Whether the recording lives in `CHECKLIST.md`** (the table is right there, blank) or on this
  ticket. The table, probably: it outlives the map.

## Settle

Sixteen scenarios run, each with a pass/fail and the `transition:`/`close:` lines that prove it,
written into `CHECKLIST.md`'s table.
