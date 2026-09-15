---
id: "006"
title: Triage the potential pile
type: grilling
status: open
assignee:
blocked_by: ["001", "002", "003", "004", "005"]
parent: map
---

## Question

Seven risks with no demonstrated failure. Each gets **fix / accept / defer** and a one-line
reason; only the "fix" ones become tickets. Blanket-fixing a potential pile has no bottom, which
is why this is one ticket and not seven.

1. **The fingerprint cannot separate two content-identical boxes.** Now load-bearing in three
   places: the marker cache, the click ledger (`fingerprintOwner`, which returns null on
   ambiguity by design), and the scan's hash match. Worst case is a marker on an unmarked twin,
   or a rename adopted by the wrong record. `mc.haphazarddamage.com` has twelve boxes that all
   read "Shulker Box", so this is not hypothetical there - it is just not *demonstrated*.
2. **`save()` clears both marker caches**, so every save re-fingerprints every shulker in the
   inventory on the next tick. Saves fire on chest close, on every transition, on every toggle.
   Correct, possibly wasteful.
3. **`refreshMarkerCache` runs every tick**: ~41 `hashItemAndComponents` calls plus SHA-256 for
   any slot whose contents changed. Never measured.
4. **`entry.slotIndex = slot.index` at four sites** relies on container slots being added to the
   menu before player-inventory slots. True for every vanilla container - and it is exactly the
   `Slot.index`-is-the-menu-index confusion that put markers on empty slots.
5. **Three identity paths still resolve independently** of `ShulkerIdentityResolver` -
   `performInventoryScan`, `handleShulkerScreen`, `onShulkerPlaced`. `AGENTS.md` flags them as
   candidates for the same treatment; the bug history says divergent ladders are how identities
   got swapped in the first place.
6. **The durability work has never been exercised.** proto.2 added an fsync before the rename, a
   directory sync after it, a refusal to rotate a zero-length file into `.bak`, and `.tmp` as a
   last-resort recovery source. No interrupted write has ever been staged against any of it.
   `kill -9` mid-save is cheap.
7. **`WTFClient.kt` at ~3,800 lines.** Already ruled out of scope on the map; listed so the
   triage records *why* rather than leaving it looking overlooked.

Judge each against the same bar the map uses: is there a user-visible failure, and what would it
cost to leave it.

## Settle

Seven verdicts with reasons, recorded on this ticket; a fix ticket for each "fix", wired to block
[Record the checklist](007-record-the-checklist.md).
