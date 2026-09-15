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

## Checked 2026-09-15: the characters are the server's, not ours

The third bullet - the one that had to be answered before anything was written - is answered.
Read straight from the live save:

```
server_mc.haphazarddamage.com/moods.json - 14 entries, 12 carrying
'Shulker Box\uF840\uF820\uF810§f\uE011'   (escapes shown, as above)
```

`fingerprintFromItem` takes its name from `DataComponents.CUSTOM_NAME`, which is server data. The
boxes really are named that; no resource pack is adding it, a pack only draws those code points
as bitmaps. So every fresh fingerprint of one of those boxes will carry them too.

**That points at the render-only fix, against the grilled decision above.** Sanitising at capture
is still *possible* - do it inside the one name getter both `entry.name` and the fingerprint
read, and both sides stay consistent - but it changes twelve stored hashes, which means the sweep
and the re-fingerprint have to happen together on load or those entries match nothing, which is
exactly the orphaning 003 is about. Stripping at render costs none of that: stored name raw,
hash raw, both sides of every comparison raw, and the characters never reach a font.

The `PUA` regex already exists (`WTFClient.kt`), used by `chat()` and nothing else. Render-only
means calling it in the grid's name rendering as well.

**Needs the boss's call**, since it overturns a decision that was grilled. Left open.
