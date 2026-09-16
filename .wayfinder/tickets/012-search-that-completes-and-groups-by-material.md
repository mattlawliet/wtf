---
id: "012"
title: Search that completes and groups by material
type: task
status: open
assignee:
blocked_by: ["008"]
parent: map
---

## Question

Two additions to the grid's search box, asked for 2026-09-16. Both are **features**, not
defects - this map's destination is every real defect fixed and the build played, so this ticket
exists to stop the idea evaporating, not to widen the gate. Blocked by
[Ship it into the instance](008-ship-it-into-the-instance.md) deliberately.

**Completion.** The search field is a vanilla `EditBox`, and `setSuggestion(String)` is public in
26.2 - it draws grey ghost text after the cursor for free. Feeding it costs a candidate list and
a prefix scan, ~20 lines with tab-to-accept through `keyPressed`.

**Material groups.** `item.builtInRegistryHolder().tags()` gives every `TagKey`, and
`.location().path` turns them into `ores`, `logs`, `planks`, `ingots` - vanilla's tags plus the
`c:` convention ones already on the classpath. Collecting them is about five lines inside the
`searchNamesById.getOrPut` block that already builds the per-item search text.

**Decided before writing anything: tags do not go into the existing search string.** Today each
item contributes `"<display name> <id> <id without namespace>"` to one blob, and
`fuzzyMatchPercent` scores `query.length / span` across it. An item can carry a dozen tags, so
appending them inflates every item's string, stretches the spans the score is computed over, and
quietly changes what the `MIN_MATCH` 0.5 threshold means. Free-text search would get noisier to
buy a feature that is not free-text. Tags live in their own per-entry set instead, matched by
prefix under a `#` sigil:

```
#ores      boxes holding anything tagged ores
#logs      "
cobble     unchanged - name/id fuzzy search, exactly as calibrated today
```

That also gives completion the case where it earns its keep: nobody can guess tag names, so
`#or` -> `#ores` is worth more than completing a word you were already typing.

Open inside that:

- **What the candidate pool is.** Box names are few and useful. Item names are hundreds, and
  suggesting one every keystroke may read as noise rather than help. Tags are the strongest
  candidates and the smallest set. Possibly: tags always, box names always, item names never.
- **Tags are server data.** They arrive with the registry sync, so on a fresh join - and in any
  window where the client has not been told - `tags()` can come back empty. The group search has
  to degrade to "no matches" rather than to an exception or an empty candidate list that looks
  like a bug.
- **`location().path` drops the namespace**, so `c:ores` and `minecraft:ores` both read as
  `ores`. Almost certainly what a player wants, and worth writing down as a choice rather than
  discovering it as a collision later.
- **Which key accepts.** Vanilla chat uses tab; the grid may already want tab for something else.
- **Whether the cache is rebuilt correctly.** `searchNamesById` is keyed by entry id and pruned
  against `liveIds`; a tag set alongside it has to be pruned the same way or it leaks entries
  that no longer exist.

## Settle

Typing a prefix suggests a completion that is actually reachable, `#<tag>` finds boxes by what is
inside them, and `MIN_MATCH` still means what it meant before - demonstrated by the existing
free-text searches returning the same rows they do today.
