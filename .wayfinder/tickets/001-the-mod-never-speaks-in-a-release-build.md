---
id: "001"
title: The mod never speaks in a release build
type: task
status: open
assignee:
blocked_by: []
parent: map
---

## Question

`notify()` opens with `if (!debugMode) return`. There are **27 call sites** and every one of them
is dead in a release jar. The mod has no other chat output, so on Modrinth's `2.3.1` the mod is
mute: no "marked", no "unmarked", no "can't mark a stack - split to a single box first", no
"can't mark an empty unnamed box", no last-known warnings, and no "could not read your WTF save".

A refusal that never prints is indistinguishable from a broken keybind. That is exactly what
happened on 2026-09-14: the boss pressed the toggle key, the handler returned early, and nothing
said so - `toggle: hoveredSlot=38 ... item=minecraft:air` in the log, silence in game.

**Decided (grilled 2026-09-15):** split the two kinds of message.

- `notify()` - things the user **did** or was **refused**. Always on, release included.
- `trace()` (new) - state churn the user did not ask about (`chest ← ex-inv`, `[LK] → inv`,
  `moved X: inv:22 → ender slot 1`). Debug only, as today.

Open inside that:

- **Classify all 27 sites.** Some are obvious; the interesting ones are the warnings that fire
  without a user action but that a user must see anyway - the corrupt-save message, the
  save-failed message, "shulker not yet tracked". Those are `notify()` even though the user did
  not press anything: silence there loses data.
- **Whether `trace()` is worth being chat at all**, or is just `log()` under a friendlier name.
  If every `trace()` call already logs, the second call is noise.
- **The sanitizer.** `notify()` strips Private Use Area characters before printing. If that
  sanitization is the only thing standing between a resource pack and a blown-up chat, `trace()`
  needs it too - and see [Names carrying invisible characters](004-names-carrying-invisible-characters.md),
  which argues the strip belongs further upstream anyway.

## Settle

Release-path messages print in a normal (non-debug) build, verified by running the dev client
with debug off. State churn stays quiet. One check left behind.
