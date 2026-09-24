---
id: "015"
title: The offhand swap nobody sees
type: defect
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

Press F with no GUI open and a tracked box moves between the selected hotbar slot and
the offhand. The mod says nothing: no `click:` line, no chat `moved` line, and no
`transition:` (the state is `inv` before and after). Found while running the 2.4.1
release tests on 2026-09-17.

The move is not lost - `coords` does follow it - but it is followed by the weakest
rung of the ladder:

```
scan: hash-matched offhand (hash=8a13cdbd) to tracked UUID e1cca381-...
scan: hash-matched hotbar:2 (hash=8a13cdbd) to tracked UUID e1cca381-...
```

Two questions, and the second is the one that matters:

- **Why nothing is printed.** F inside a GUI goes through `AbstractContainerMenu.clicked`,
  so `onMenuClickPost` builds the ledger move and logs it. F outside a GUI never touches a
  menu at all - vanilla sends `ServerboundPlayerActionPacket(SWAP_ITEM_WITH_OFFHAND)` - so
  the only thing that notices is the next scan, whose re-find line is verbose-level.
- **Why it resolves by hash.** The server's swap wipes the client stamp, and position
  memory cannot help: the entry's `coords` still says `hotbar:2` while the box is now in
  the offhand, so no remembered slot matches. Content hash is what is left. For two boxes
  with the same type, name and contents that is ticket 010's coin flip, and this gesture is
  the one place a player hits it without opening anything.

## Fork

- **Observe the packet.** A mixin on the client's swap keybind, or on the outgoing
  `ServerboundPlayerActionPacket`, could record the intended move before the server
  answers - the same shape as the SWAP click the ledger already handles, where slot and
  offhand are both named up front rather than inferred.
- **Or teach position memory the swap.** Cheaper: when a scan finds a tracked entry's
  remembered slot empty and the offhand holding a box of the same type, prefer that over
  the hash. Narrower, and it does nothing for the missing log line.

## Settle

Pressing F outside a GUI logs the move in the same spelling a GUI swap does, and a box
with an identical twin survives the swap without the two records trading places.

## Closed 2026-09-24: the packet fork, and a worse case than the ticket named

Measured before fixing, in the new client gametests (`src/gametest`, a real client against a
real dedicated server): with a marked box in **each** hand, F made the two records trade places
outright - pass 0 still trusted the old slots, and stamped each hand with the other box's
record. Not a coin flip: every time, for boxes that differ.

**The fix is the first fork.** A mixin on the outgoing `ServerboundPlayerActionPacket
(SWAP_ITEM_WITH_OFFHAND)` records who was in each hand and the two `ItemStack` objects. When the
server has replaced both - a slot packet swaps the object, nothing else here does - and the new
hands hold what the old ones did, both records move and their stamps go back on, before any
scan can read the old slots. Logged as `click: hotbar:3 > offhand Left (8a2f613b)`, the GUI
spelling. Nothing is predicted locally: a plugin can cancel the swap, and then no answer comes
and the pending swap times out with nothing moved. Two identical boxes swapped get no answer
either (the server sees no change), which is also correct.

Scenarios, all passing: two marked boxes swapped; the ticket's own case with an identical twin
placed nearby (no hash match is reached any more); F inside the inventory screen, which still
goes through the click ledger.
