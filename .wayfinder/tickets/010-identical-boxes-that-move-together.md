---
id: "010"
title: Identical boxes that move together
type: grilling
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

Three unnamed boxes with identical contents, moved in one gesture (itemscroller's alt-click,
which fires one `clicked` per stack). Afterwards only one of them tracked correctly; the other
two stayed recorded as having left the inventory. Demonstrated 2026-09-15, save and log both
kept.

Every layer refuses to guess, and each refusal is individually correct:

- `fingerprintOwner` (the click ledger's last resort) returns `singleOrNull`, so a hash shared by
  three entries resolves to **nothing**. Deliberate: guessing would hand one box's identity to
  another.
- The scan's hash match **excludes `ex-inv`** entirely - it only considers `inv`, `item`,
  `enderchest`, `block` - so an entry that has been declared gone cannot be hash-matched back.
- The separate ex-inv recovery pass demands an **exact slot match**, because without one an
  arbitrary pick "recovers" a box that is still sitting in a chest just because an unrelated
  stack in the inventory happens to share its contents. A bulk move never lands in the slot the
  box left from, so that never fires.

Sum of three correct refusals: the boxes are in your hand and the mod says they are elsewhere.

**The question to settle: are indistinguishable boxes interchangeable?**

If two boxes have the same type, the same name and the same contents, nothing the player can
observe distinguishes them - so assigning identity A to the box that used to be B is wrong only
in a way nobody can ever detect, *while the ambiguity lasts*. Against that: the moment one of
them is renamed or its contents change, the identities separate again, and whichever record
happens to be attached inherits the history - including a location that may now be a lie.

If the answer is yes, the shape is a **counting** rule rather than a matching one: if the
inventory holds k stacks of hash H and the mod has m entries with hash H of which j are already
accounted for as `inv`, then up to k-j `ex-inv` entries with hash H can be claimed, oldest
`firstSeen` first. That preserves the protection the current guard exists for - a box genuinely
still in a chest is only claimed when the count says a stack is otherwise unaccounted for.

Also open: whether the answer differs for **marked** boxes (where a wrong guess shows a marker on
the wrong box, visible immediately) versus unmarked ones (where nothing is displayed at all).

## Settle

A decision on interchangeability, written down with its reasoning; if yes, the counting rule
implemented and demonstrated against three identical boxes moved in one gesture.

## Decision 2026-09-15: no. Indistinguishable boxes are not interchangeable

The counting rule is not built. Every layer keeps refusing, and the three refusals stay as they
are: `fingerprintOwner`'s `singleOrNull`, the scan's exclusion of `ex-inv` from hash matching,
and the ex-inv recovery pass's demand for an exact slot.

**The reasoning.** "Wrong only in a way nobody can detect" holds for exactly as long as the boxes
stay identical, and the mod's whole job is to survive the moment they stop being identical. A
rename or a content change separates them, and whichever record happened to be attached inherits
a history and a location that are now someone else's. That is a silent, permanent wrong answer
written into the save, traded for a bulk move that the player can redo by hand.

**Why the same trick is right for markers and wrong here.** The marker allocation shipped the
same day does allocate by count - one marked entry means one marker, even if it briefly sits on
the wrong twin. The difference is what the guess costs. A marker is display state, recomputed
every tick and corrected by the next scan; being wrong for 200ms is invisible and free. Identity
is stored state: a wrong guess is written to disk, inherited, and never revisited. **Guess where
the answer is recomputed; refuse where it is recorded.**

**The cost, accepted and stated plainly.** Move several identical boxes in one gesture and the
ones that are not matched stay recorded as having left the inventory until something re-identifies
them - a scan that sees a stamp, a rename, a content change. The boxes are in your hand and the
mod says they are elsewhere. Reproducible on demand; save and log from 2026-09-15 kept.

Pairs with [The stamp makes identical boxes different items](011-the-stamp-makes-identical-boxes-different-items.md),
which the same ceiling drove to the opposite-looking answer for the same reason: the stamp stays
because it is the only thing that tells identical boxes apart, and it is worth its cost.

## Reversed 2026-09-15: claim by count at the recovery site

The boss reopened this the same day he closed it - *"lets not refuse it then, I might have answered
without knowing the whole context."* Two things had changed between the answer and the reversal:

- **The ambiguous set shrank.** Recovery now compares the **name** as well as the hash and the
  slot, so boxes that merely share contents are separated without any guess. What still needs one
  is the true case: same type, same name, same contents.
- **The cost became concrete.** He watched records strand themselves with no way back, and
  `mc.haphazarddamage.com` carries twelve boxes that all read "Shulker Box" - there the
  indistinguishable case is not a corner, it is most of the storage.

**What changed in the code.** The ex-inv recovery pass ended in `singleOrNull()`, refusing whenever
more than one record could be the box. It now falls back to the oldest `firstSeen`, tiebroken by
uuid so the pick cannot depend on `HashMap` order. Reaching that line already means the stack in
hand is unaccounted for, so the count says some record is owed a box; `foundUUIDs` stops one record
answering for two stacks in a scan. That is 010's counting rule, applied where it was demonstrated
to hurt.

**What did not change.** `fingerprintOwner` still returns `singleOrNull`. It runs on the click path,
where its answer is adopted in the same tick - stamp, name and content hash together - and
2026-09-15 spent an afternoon proving that path is where a wrong identity does the most damage. The
scan's hash match still excludes `ex-inv`; recovery is the way back in, and it now works.

**The price, recorded rather than discovered later.** With two genuinely identical boxes the claim
can land on the wrong record, permanently, and the first rename afterwards inherits the wrong
history. The count stays right, which is what the player reads.

**Still to demonstrate:** three identical boxes moved in one gesture, coming back with three
records rather than one and two ghosts.

## Closed 2026-09-24: demonstrated, at 3 and at 27

The open demo, run in the client gametests against a dedicated server: three identical marked
boxes shift-clicked into a chest in **one tick**, then out again in one tick - three records
come back, same three uuids, three distinct slots, all still marked. Then the same at full
size: 27 identical unmarked boxes each way, one tick per direction - 27 records, identities
neither minted nor lost. With itemscroller, malilib, tweakeroo and peek loaded, the same.
The recovery pass's claim-the-oldest rule was never reached in either: the click ledger carried
every box, which is the path that matters for a mass move.
