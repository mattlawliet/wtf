---
id: "007"
title: Record the checklist
type: task
status: closed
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

## Closed 2026-09-16: 15 pass, 1 blocked

Run against a dedicated server (`./gradlew runServer`, flat/creative/offline, driven from a FIFO
on its stdin so setup came from the console rather than by hand). Both tables in `CHECKLIST.md`
are filled in with the lines that prove each row.

Run **out of order** - this ticket was blocked by the triage, and the boss chose to run it first.
That turned out to matter: five of the seven potential items in
[Triage the potential pile](006-triage-the-potential-pile.md) are about identity paths this run
exercised directly, so the triage now has evidence instead of speculation.

**Every failure was in what the mod records, never in what it does.** The state machine was
correct in all sixteen; what kept breaking was the ability to prove it.

Five defects, all fixed:

- the place path read `entry.state` *after* overwriting it, so it could only ever print
  `block → block` - scenario 1's opening line said nothing had happened (`6d6fa97`);
- `transferToInv` left the from-state out of its format string entirely (`6d6fa97`);
- breaking a placed box changed state and logged it outside the `transition:` format, so
  scenario 2 could not pass however correctly the mod behaved (`5b68aff`);
- `lastLocation` was hand-built at nine sites and one of them checked whether there was a
  location, so entries stored a bare `minecraft:overworld:` (`5b68aff`);
- **the screen lifecycle** (`71b3f7e`): Fabric recreates its screen events on every `init()`, so
  the `firstInit` guard registered the close handler once and the first window resize deleted it -
  `handleChestClosed` stopped running and chest ledgers stopped committing, silently, for the rest
  of the session. The same swap fixed `handleChestScreen` re-resolving the open container from
  `mc.hitResult` on every re-init: 549 of 566 calls had been resolving that way, against 6 of 6
  from the recorded click afterwards.

Six expectations were wrong and are corrected in the rows. `from=block_break` does not exist
anywhere in the mod. A gate whose expected output the code cannot produce certifies nothing, so
these mattered as much as the pass/fail column.

**All sixteen ran.** Item 14 was called blocked on the grounds that `tc netem` needs root - true of
the kernel path, and irrelevant: a ~30-line userspace TCP relay injects latency with no privileges
at all. Proxying 25566 to 25565 at 300ms a hop also lands in its own world id, so it disturbed
nothing. It passes, and the margin says why the scenario existed at all was misdiagnosed:
`USED_BLOCK_TTL` is 3 seconds, so 600ms never threatened it. What actually expired the recorded
click was `handleChestScreen` re-running on every re-init - the item 13 defect.
