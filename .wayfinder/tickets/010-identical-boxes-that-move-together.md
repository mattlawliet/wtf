---
id: "010"
title: Identical boxes that move together
type: grilling
status: open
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
