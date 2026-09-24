---
id: "014"
title: Kill the client mid-write
type: task
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

Promoted from [Triage the potential pile](006-triage-the-potential-pile.md), item 6. proto.2 added
four durability measures and none of them had ever been exercised. Two now have; the two that only
a killed process can reach have not.

**Already covered** by [Record the checklist](007-record-the-checklist.md) items 10 and 11:

- corrupt primary, good `.bak` → recovers, warns, all entries restored;
- corrupt primary **and** `.bak` → saves blocked, warning names the file path, **zero save
  attempts and both files byte-identical afterwards** (md5 verified). That is the one that would
  destroy data silently if it were wrong: a "recovery" that overwrites the damaged file removes
  the only copy a user could still repair by hand.

**Still untested**, all of them reachable only by killing the process at the wrong moment:

- **the `.tmp` salvage rung.** A leftover `.tmp` means the machine died between writing it and the
  rename, so it is the newest complete save there is. Nothing has ever produced one for real.
- **fsync before the rename, and the directory sync after it.** Both exist to make the rename
  durable across a power cut rather than merely ordered in page cache.
- **the refusal to rotate a zero-length file into `.bak`.** The guard that stops one bad write
  from destroying both copies - the exact scenario where a naive rotate loses everything.

The map already allows the shortcut: simulation where staging is impractical, `kill -9` mid-write
rather than waiting for a real power cut.

Open inside that:

- **How to land the kill inside the window.** The write is small and fast; hitting it blind will
  take many attempts. A loop that marks and unmarks a box to force continuous saves, killed at a
  random moment, is the cheap version. A deliberate delay compiled into a throwaway build is the
  reliable one, at the cost of not testing the shipped code path.
- **What "pass" looks like for fsync specifically.** A process kill does not test it - only power
  loss does, since the page cache survives a `kill -9`. Honest options are to test the ordering
  (`.tmp` exists and the primary is intact) and to record fsync as reasoned-but-unverified rather
  than claim coverage the test does not give.
- **Whether `.bak` should ever be written from a `.tmp` salvage.** Recovering from `.tmp` leaves
  the corrupt primary in place; the next save rotates it into `.bak`, overwriting a good backup
  with a bad one. Worth checking before the salvage path is trusted.

## Settle

A `.tmp` produced by a real interrupted write and recovered from on the next launch, the
zero-length rotate refusal demonstrated, and fsync recorded honestly as whatever the test actually
proves.

## Closed 2026-09-24: newest readable first, killed for real

**The fix.** `load()` now goes `.tmp` -> primary -> `.bak`, and the existence guard counts `.tmp`.
A `.tmp` that parses is newer than anything on disk by construction (every completed write
renames it away); one that does not parse was killed mid-write and the primary beside it is
intact. That ordering and the file handling moved to `SaveFiles.kt`, which has no Minecraft in
it so it can be tested off the game.

**The third open question - `.bak` overwritten after a salvage - was real.** Recovering from
`.bak` or `.tmp` left an unreadable primary in place, and the next save rotated it over the good
`.bak`. An unreadable primary is now moved to `moods.json.corrupt` once something else has been
recovered.

**How it was tested.** `SaveFilesTest` pins each on-disk state a kill can leave, then does it
for real: a child JVM saves in a loop through the shipped `writeAtomically` and is SIGKILLed at
random moments, 40 times, loading after each kill the way the mod does. Half the rounds widen
the between-renames window with a test-only hook (`betweenRenames`, never passed by the mod) so
the one window that matters is actually hit. Result: 21 kills between the renames, 6 mid-write,
19 with the primary in place; the newest complete save loaded every time, where the old order
would have lost it 29 times. The zero-length rotate refusal has its own case.

**fsync, recorded honestly:** not tested. A killed process keeps the page cache; only a power
cut proves the bytes reached the disk. The ordering is proven, the durability is reasoned.
