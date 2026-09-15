---
id: "004"
title: Names carrying invisible characters
type: task
status: open
assignee:
blocked_by: []
parent: map
---

## Question

Twelve entries in the live save for `mc.haphazarddamage.com` have this stored name:

```
Shulker Box\uF840\uF820\uF810§f\uE011      (escapes shown; the file holds the real characters)
```

Those are Private Use Area characters. `notify()` already strips them before printing, with the
reason in the code: some resource packs (Redstone Tweaks is named) map that range to large
guide-table bitmaps, so a name containing them blows up chat. But the strip happens **only** at
the chat boundary. The raw name is what gets **stored**, what the grid **renders**, and what the
name-match ladder **compares**.

**Decided (grilled 2026-09-15):** sanitize at capture, so the stored name never contains them,
and keep a strip at render as the net. Existing entries get swept once on load.

Open inside that:

- **Where "capture" actually is.** `entry.name` is written in five or six places - the two
  toggles, `handleShulkerScreen`, the chest-close path, `adoptRename`, `scan:new`. One helper
  that every one of them calls, or the sanitize lives inside the single `getString`/display-name
  helper they all already share.
- **What the sweep does to identity.** `contentHash` is computed over **type + name + contents**,
  so changing a stored name changes the fingerprint. Sweeping twelve names on load without
  recomputing their hashes would leave twelve entries whose hash matches nothing - the exact
  orphaning [One box, two records](003-one-box-two-records.md) is about. The sweep and the
  re-fingerprint are one operation or neither happens.
- **Whether the boxes' real names in game still carry the characters.** If the server's copy of
  the item has them, every fresh fingerprint will too, and stripping locally means the local hash
  can never match the item. That would make this a **render-only** fix after all - which is why
  this bullet is the first thing to check, before writing anything.

## Settle

A name that is matched on is the name you see, with the fingerprint consequences settled rather
than discovered later.
