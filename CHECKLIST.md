# Shulker State Machine Test Checklist

## Log Filtering
```
tail -f debug.log | grep "transition:"
```

---

## 1. Place shulker in world
**Steps:**
1. Hold tracked shulker in hand
2. Right-click to place
3. Check `transition:` lines

| Expect | Log |
|---|---|
| Existing tracked shulker placed | `transition: MyBox (abcd1234) inv → block from=place:existing slot=X` |
| New shulker placed (first time) | `transition: MyBox (abcd1234) new → block from=place:new slot=X` |

---

## 2. Break shulker block → pick up
**Steps:**
1. Break placed shulker block
2. Wait for item entity to appear
3. Walk over to pick it up
4. Check `transition:` lines

| Expect | Log |
|---|---|
| Drop from block | `transition: MyBox (abcd1234) block → item from=block_break` |
| Pick up | `transition: MyBox (abcd1234) item → inv from=entity_removed` |

---

## 3. Drop shulker → pick up
**Steps:**
1. Hold shulker, press Q to drop
2. Walk over to pick it up
3. Check `transition:` lines

| Expect | Log |
|---|---|
| Entity spawns as drop | `transition: MyBox (abcd1234) inv → item from=spawn:drop` |
| Pick up | `transition: MyBox (abcd1234) item → inv from=entity_removed` |

---

## 4. Hopper extraction → last known (ex-inv)
**Steps:**
1. Place shulker in chest with hopper below
2. Hopper sucks it out
3. Close chest
4. Check `transition:` lines

| Expect | Log |
|---|---|
| Scan finds it gone from inv | `transition: MyBox (abcd1234) inv → ex-inv from=chest:vanished_on_insert` |
| Scan cleanup catches it | `transition: MyBox (abcd1234) inv → ex-inv from=scan:cleanup lastKnown=false` |

---

## 5. Retrieve LK shulker from same chest
**Steps:**
1. Open chest where shulker was LK'd
2. Take shulker out
3. Close chest
4. Check `transition:` lines

| Expect | Log |
|---|---|
| Self-correction recovers it | Need to check: either `chest:take_to_inv` or `scan:ex_inv_recovery` |
| If recovery: | `transition: MyBox (abcd1234) ex-inv → inv from=scan:ex_inv_recovery lastKnown=true` |

---

## 6. Two same-name different-content shulkers (no swap)
**Steps:**
1. Have A (tracked) and B (untracked, same name, different contents)
2. Put A in hopper chest → A gets LK'd
3. B in inventory
4. Close chest
5. Check `transition:` lines

| Expect | Log |
|---|---|
| A transitions to ex-inv | `transition: A (uuidA) inv → ex-inv from=chest:vanished_on_insert` |
| B gets own UUID (new entry) | `scan: new shulker discovered B (uuidB) ...` |
| **NO** identity swap | No `transition: A ...` → `inv` from B's slot |

---

## 7. Untracked shulker in chest (no toast)
**Steps:**
1. Open chest with untracked shulker inside
2. Close chest
3. Check screen — no toast notification

| Expect | Log |
|---|---|
| No toast on screen | (visual check) |
| Logged at debug level | `handleChestClosed: new untracked shulker discovered in chest` |

---

## 8. Server sync UUID wipe → no false LK
**Steps:**
1. Place multiple shulkers in inventory
2. Open chest (triggers server CUSTOM_DATA wipe)
3. Close chest
4. Check `transition:` lines

| Expect | Log |
|---|---|
| Bystander shulkers (not moved) stay inv | No `transition:` lines for them, or only `from=scan:uuid (noop)` |
| Only the shulker moved to chest transitions | `transition: MyBox (abcd1234) inv → ex-inv from=chest:vanished_on_insert` |
| No false `lastKnown=true` on bystanders | All bystander log lines show `lastKnown=false` if any appear |

---

## 9. Content-hash recovery across containers
**Steps:**
1. Have shulker A get ex-inv'd (in hopper chest)
2. Move identical-content shulker B to player inventory
3. Run inventory scan
4. Check `transition:` lines

| Expect | Log |
|---|---|
| B gets A's UUID injected | `transition: B (uuidA) ex-inv → inv from=scan:ex_inv_recovery lastKnown=true/false` |
| A's state recovers to inv | B now carries A's identity |

---

## Recording
For each test, paste the relevant `transition:` lines below and mark pass/fail.

| # | Test | Pass/Fail | Notes |
|---|---|---|---|
| 1 | Place shulker | **PASS** 2026-09-16 | server_localhost, alpha.1+6d6fa97. `transition: Box A (4fb58966) inv → block from=place:existing slot=hotbar:1`. Failed twice before `6d6fa97`: the log read `entry.state` after setting it to `block`, so it could only print `block → block`. |
| 2 | Break → pick up | **PASS** 2026-09-16 (after `5b68aff`) 2026-09-16 | Retried after the fix: `transition: Box F (c4501c1a) block → item from=tick:found_entity entity=38` then `item → inv from=pickup:take_packet`. Originally FAILED: behaviour correct, instrument wrong. Pickup logged `transition: Box A (4fb58966) item → inv from=pickup:take_packet` — correct, and proves `6d6fa97`. But block→item sets `shulker.state = "item"` and logs only `block -> item: found entity 19 ...`, never a `transition:` line, so the grep misses a real state change. Also: this row's expected `from=block_break` does not exist in the mod at all; the real value is `tick:found_entity`. |
| 3 | Drop → pick up | **PASS** 2026-09-16 | `transition: Box A (4fb58966) inv → item from=spawn:drop` then `item → inv from=pickup:take_packet`. Both halves correct with real from-states. Expectation correction: this row says `from=entity_removed`; that path exists but `pickup:take_packet` is what actually fires. |
| 4 | Hopper → LK | **PASS** 2026-09-16 | Real dedicated server — untestable in the dev client. `close: hotbar:2 > minecraft:overworld:10_-58_-8 (last-known) Box B (e5fd6fac) source slot changed, absent from final chest scan`; save confirms `ex-inv lastKnown=true coords='10,-58,-8'`. Expectation correction: fires as a `close:` line, not `transition: ... from=chest:vanished_on_insert`. **Defect found:** `lastLocation` written as `minecraft:overworld:` — the chest-close path lacks the empty-coords guard added to `scan:cleanup`. |
| 5 | Retrieve LK | **PASS** 2026-09-16 | `transition: Box B (e5fd6fac) ex-inv → inv from=ledger:click lastKnown=true`; save `inv lk=False coords='hotbar:3'`, no duplicate minted. Harder than the row as written: the hopper had moved it to a *different* chest than the one it was pinned to. Expectation correction: recovered via `ledger:click`, not `scan:ex_inv_recovery` — the ledger followed the move so the scan never had to guess. That line only exists as of `3ac5f5d`. |
| 6 | Same-name no swap | **PASS** 2026-09-16 | Two boxes both named 'Box B', differing only in contents (3 diamonds marked / 5 emeralds unmarked). Emerald box took its own uuid `162a4aa9`; marked box pinned `ex-inv lk=true coords='10,-58,-8'`. Zero `OVERRODE`, zero `rename:` lines. Marker did **not** appear on the emerald box (visually confirmed). Failed 2026-09-15 before the swap-pairing fixes `beaca44`/`db0a10a`. |
| 7 | Untracked in chest | **PASS** 2026-09-16 | Box C written straight into the chest with `item replace block`, so the mod had never seen it and it carried no stamp. `close: (untracked) > minecraft:overworld:4_-60_-8 Box C (4506890f) discovered`. No toast on screen (visually confirmed). Expectation correction: row names `handleChestClosed: new untracked shulker discovered in chest`; actual line is `close: (untracked) > ... discovered`. |
| 8 | Sync no false LK | **PASS** 2026-09-16 | Real dedicated server — untestable in the dev client. Chest open wiped every stamp; position memory restored all four (`hotbar:1-4 ... (restamped)`). Zero `OVERRODE`. Save: Box A/D/E all `inv lk=False` at correct slots, no bystander touched. Provable only because `3ac5f5d` split `overrode stamp` into `(restamped)` vs `(OVERRODE <uuid>)`. |
| 9 | Cross-container recovery | **PASS (with cost)** 2026-09-16 | Stated expectation met: the ex-inv record `e5fd6fac` claimed the identical new box — `scan: position memory hotbar:5 -> e5fd6fac (restamped)`. First real exercise of ticket 010's reversal (`6b06c8b`); under the old `singleOrNull` refusal it could not have passed. **Cost demonstrated, not just predicted:** the original box still in the chest lost its history and was re-adopted as `2569066a` (`close: (untracked) > ... Box B (2569066a) discovered`). Count stays right, which record sits on which physical box is arbitrary. Observed as the mark jumping between the two across chest open/close. |

## Recording — proto.1's seven

| # | Test | Pass/Fail | Notes |
|---|---|---|---|
| 10 | Corrupt save by hand | **PASS** 2026-09-16 | Both `moods.json` and `.bak` truncated mid-JSON, no `.tmp`. Both read attempts logged with their parse errors, then `§cCould not read your WTF save ... nothing will be overwritten§f` and `load: FAILED, saves blocked. primary=true backup=true`. **0 save attempts; both files byte-identical afterwards (md5 verified).** The warning names the file path so it can be repaired by hand. |
| 11 | Recover from .bak | **PASS** 2026-09-16 | `moods.json` deleted, `.bak` kept. `load: reading 4503 chars from moods.json.bak` / `loaded tracked_shulkers=6` / `§eSave file was unreadable - recovered from backup.§f` / `load: primary unreadable, recovered from moods.json.bak`. All 6 marks restored, warning shown. First exercise of this rung. |
| 12 | Server A → server B | **PASS** 2026-09-16 | Connected via `localhost` then `127.0.0.1` — same world, different address, so different world id. `server_localhost/moods.json` 4.6K/6 entries vs `server_127.0.0.1/moods.json` 116 bytes/empty. No marks or ledger entries carried over. |
| 13 | Resize with chest open | **PASS** 2026-09-16 (after fix) | First run **FAILED** and found two defects. Fabric's `ScreenMixin.beforeInit` calls `createRemoveEvent()` on every init, discarding registered callbacks — so the old `firstInit` guard registered the close handler once and the first resize deleted it: 566 inits, 16 removes, none after the first resize, `handleChestClosed` never running and chest ledgers never committing. The two guards were also inverted: `handleChestScreen` ran per resize frame and re-resolved the chest from `mc.hitResult` (549 of 566 calls) instead of from the recorded click. After swapping them: 329 inits → 6 `handleChestScreen` calls, 6/6 `from use`, 6 removes, 5 `close:` commits. |
| 14 | Ender chest, turning away, laggy | **PASS** 2026-09-16 | Not blocked after all — `tc netem` needs root, a userspace TCP relay does not. Proxied 25566→25565 at 300ms per hop (~600ms RTT), which gets its own world id (`server_localhost_25566`) so the other saves were untouched. Ender chest and a normal chest side by side, clicked the ender and turned away: `handleChestScreen: ender chest` both times, `close: ex-inv > Ender Chest Shulker Box (f31d3bc8) from=chest:uuid`. Nothing landed in the neighbouring chest's ledger. **Margin:** `USED_BLOCK_TTL` is 60 ticks (3s), so 600ms was never close to expiring it — latency was not the real hazard. What expired the recorded click was `handleChestScreen` re-running on every screen re-init (549 of 566 resolutions came from `mc.hitResult`), fixed by item 13 (`71b3f7e`). |
| 15 | Two identical unnamed boxes, relog | **PASS** 2026-09-16 | Two cyan boxes, unnamed, identical contents — no stamp survives a relog and the fingerprint cannot separate them. Mark held on the same chest slot (stored 25, grid shows 26 — the list renders `slotIndex + 1`). `chestSlotLedger: {"minecraft:overworld:8_-60_-4": {"s25": "f31d3bc8-..."}}`; the twin was discovered separately as `dc28022b` rather than inheriting the mark. The persisted chest ledger is the only thing that can carry identity here, and it did. |
| 16 | The checklist itself | **PASS** 2026-09-16 | 15 of 16 run against a dedicated server; 14 blocked on root. Found 5 defects (2 log-instrument, 1 screen-lifecycle, 1 lastLocation, 1 chest re-resolution) and corrected 6 stale expectations. All fixes committed. |
