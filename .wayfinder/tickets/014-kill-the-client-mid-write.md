---
id: "014"
title: Kill the client mid-write
type: task
status: open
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
