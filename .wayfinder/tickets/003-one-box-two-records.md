---
id: "003"
title: One box, two records
type: task
status: open
assignee:
blocked_by: []
parent: map
---

## Question

The grid screenshot from 2026-09-14 22:32 shows **two rows named `_with tools`** under EXTERNAL
INVENTORY. The boss confirms it was **one physical box**. So one box had two records, and the
second is an orphan.

The likely culprit is already dead. Before the fix landed that evening, an anvil rename produced
no ledger lines at all - `resolveUUID` was stamp-or-ledger only, the stamp had been wiped by a
resync, so the rename bridge never ran and the renamed box was adopted by the next scan as a new
entry (`scan: new shulker discovered in hotbar:1, assigned UUID 4122f2ac`) while the old record
went stale. The fingerprint fallback added afterwards carried 46 consecutive renames on one uuid
with zero orphans.

So this ticket is mostly **proof**, plus a decision about the wreckage:

- **Can a duplicate still be created?** Try the paths that lose a stamp and then re-identify:
  anvil rename, hopper extraction, a server resync while a box sits in a chest, relog with a box
  in the ender. The measure is one record per physical box afterwards.
- **What happens to orphans already in the saves.** Every hash in every save on this machine is
  currently distinct, so there is nothing to clean *today* - the boss deleted the stale records
  by hand. The question is whether the mod should be able to find that state itself (two records
  whose contents are identical and only one of which is present anywhere) and say so, or whether
  manual removal through the grid is the answer and the mod stays out of it.
- **Whether "one box, two records" is even detectable in general.** Two records with the same
  content hash are either an orphan pair or two genuinely identical boxes. The mod cannot tell
  those apart - which is the same ceiling the potential pile keeps running into.

## Settle

Either a demonstrated way to still create a duplicate (which becomes a fix), or evidence across
the stamp-losing paths that it no longer happens, plus a decision on existing orphans.
