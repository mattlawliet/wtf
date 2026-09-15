---
id: "008"
title: Ship it into the instance
type: task
status: open
assignee:
blocked_by: ["007"]
parent: map
---

## Question

The destination: the build lands in `~/.local/share/PandoraLauncher/instances/26.2-1` and gets
played. Standing rule is that nothing is copied into that instance unless the boss asks - this
ticket is the asking.

- **What the version is called.** `2.4.0-proto.4`, or is the prototype line over and this is
  `2.4.0`? proto.3 is what is installed there now. The argument for dropping "proto" is that the
  map's gate has been passed; the argument against is that Modrinth still has `2.3.1` and a
  `2.4.0` in the instance that never shipped is confusing later.
- **What the changelog says.** proto.2 and proto.3's entries are written for us. If this becomes
  `2.4.0`, the entry a stranger reads is a different document, and that is a real piece of work -
  though publishing it is out of scope.
- **What happens to the save already in the instance.** It is `version: 16` and was written by
  proto.2. Loading it under the new build exercises
  [the normalizer](../../src/client/kotlin/dev/matt/wtf/client/WTFClient.kt) for real. Back it up
  before the first launch: that file is the boss's actual marks.
- **Which server proves it.** `mc.haphazarddamage.com` has the twelve identically-named boxes, so
  it is the honest test of the fingerprint ceiling. `play.provim.org` and
  `matt.swiftservers.org` are the other live saves.
- **What "played" means before this ticket can close.** A session where marks survive normal
  play: chests opened and closed, boxes moved, a relog, and the markers still right afterwards.

## Settle

The jar is in `26.2-1`, the pre-install save is backed up, and the boss has played a session
without the mod lying to him.
