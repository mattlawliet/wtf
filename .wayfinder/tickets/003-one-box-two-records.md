---
id: "003"
title: One box, two records
type: task
status: closed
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

## Checked 2026-09-15: the save survey, and the premise it corrects

Every `moods.json` on this machine read at once - 12 saves, 113 entries, the two `.trash`
copies and the `PandoraLauncher.bak` tree excluded.

**"Every hash in every save is currently distinct" is not true.** One save,
`26.1.2/local_flatso`, holds 18 entries across 7 shared hashes. Every 26.2 save - both servers,
both local worlds, and the dev client's - is collision-free, which is where the original claim
came from.

The collisions split cleanly in two, and that split is the answer to the third bullet:

- **14 entries: same hash, different `slotIndex`, same container.** Four boxes named `Kitt` at
  slots 7, 1, 5 and 3 of the chest at `-14,-60,-2`, and so on. Genuinely four identical boxes,
  each tracked correctly. Nothing to clean.
- **4 entries: same hash, `coords=''`, `slotIndex=-1`, `lastLocation` absent**, two pairs, all
  four `from=keybind-toggle`. Same name, same contents, no recorded position of any kind. These
  are the only ones nothing can separate.

So **"one box, two records" is detectable after all**, narrowly: two records sharing a hash are
distinguishable whenever their recorded positions differ, and ambiguous only when both have lost
position entirely. The mod does not need to guess between identical boxes to spot this - it needs
to notice two positionless records that agree on everything. Four entries in 113, in an
out-of-scope 26.1.2 world.

That does not settle whether the mod should act on it. It does mean the detector, if we build
one, is a small rule rather than the impossible content-comparison this bullet assumed.

### Fixed on the way past: lastLocation written as ":"

`scan:cleanup` set `lastLocation = "${entry.dim}:${entry.coords}"` unconditionally. With both
halves empty that stored the literal `":"` - 20 entries across two saves - which renders in the
debug status line as a location the mod knows. Now only written when there is something to
remember; null otherwise. Existing `":"` values are harmless and left alone.

## 2026-09-17: the anvil rename path, shown clean

Free evidence from the 005 session rather than a run of its own. A tracked box taken into an
anvil and renamed `1159159` -> `11591592`:

```
rename: 1159159 -> 11591592 (6e1a200c)
```

Same uuid before and after, and **zero** `scan: new shulker discovered` / `assigned UUID` lines
after it. The rename bridge ran and no orphan was minted - which is the exact path this ticket
named as the likely culprit, now shown rather than argued. One of the four re-identification
paths the ticket lists; hopper extraction, resync-in-a-chest and ender-relog are still unrun.

## Closed 2026-09-24: no duplicate on any stamp-losing path; no detector

All four paths now shown, each as a client gametest against a dedicated server:

- **anvil rename** - 2026-09-17, above.
- **hopper extraction** - a marked box moved into chest A, a locked hopper under it opened
  onto chest B; opening B found the same record (`chest seed s0 -> <uuid> (hash)`), one record.
- **full resync with the chest open** - `sendAllDataToRemote()` from the server while the box
  sat in the chest and a second marked box stayed in the hotbar. The resync did wipe stamps
  (the hotbar box logged `restamped`); both records survived, one each.
- **relog with the box in the ender chest** - one record, same uuid, still marked.

**Decision on orphans: no detector.** The only positionless look-alike pairs on disk are in the
out-of-scope 26.1.2 world, none of the paths above produces one, and manual removal through the
grid already exists. Reopen if a 26.2 save ever grows one.

Found on the way, fixed in 016: position memory handing an identity to a *different* box.
