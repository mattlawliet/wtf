---
id: "015"
title: The offhand swap nobody sees
type: defect
status: open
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
