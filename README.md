# Sailworks

A Create: Aeronautics addon that adds **kinetically furled, multi-anchor sails**.

A sail is defined by one *controller* block and three or more *anchor* blocks.
The controller takes rotational input from Create's kinetic network:

- rotation speed sets how fast the sail unfurls / furls;
- rotation direction selects unfurl (clockwise) or furl (counter-clockwise);
- with no rotation the sail holds its current size;
- stress use follows Create's native rule `base impact × |RPM|`;
- the sail surface is a dynamic cloth mesh rendered by the controller;
- when fully or partly unfurled, it applies a small thrust along the sail normal,
  scaled by the area enclosed by the anchors.

Decoration comes first: the thrust is deliberately modest and configurable.

## Target platform

| Component | Version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.247 (min 21.1.228) |
| Java | 21 |
| Create | 6.0.10-280 |
| Sable | 2.0.4-37 (range `[2.0.0,3.0.0)`) |
| Simulated / Aeronautics | 1.3.2 |

## Development

```bash
# 1. Download the pinned runtime mods and unpack compile-time classes
./scripts/fetch-deps.sh

# 2. Build (adds the mirror init script and uses the local Gradle)
./scripts/dev-build.sh build

# 3. Run a dev client (the build also copies the mods into runs/client/mods)
./scripts/dev-build.sh runClient
```

In PowerShell, where `bash` may not be on `PATH`, the wrapper has a twin:

```powershell
.\scripts\dev-build.ps1 build
.\scripts\dev-build.ps1 runClient
```

Dependencies are intentionally **not** published to a Maven repository by the
upstream project, so `scripts/fetch-deps.sh` downloads the pinned release jars
from Modrinth and extracts the nested jars needed for compilation.

### Networks that cannot reach maven.neoforged.net

ModDevGradle resolves the NeoForge userdev and its NeoForm runtime from
`maven.neoforged.net`. Where that host is filtered, pass the init script:

```bash
gradle -I scripts/neoforged-mirror.init.gradle build
```

It rewrites any repository URL on that host to the CDN alias that fronts it
(same paths, same content). It is a developer convenience only — never a build
requirement, and never shipped in the jar.

## License and upstream boundaries

This project is MIT-licensed. It is an independent addon and does not contain
any code or assets from Create: Aeronautics / Simulated.

- Create Aeronautics code is MIT, but its `assets/` are All Rights Reserved:
  all textures, models, sounds and translations in this mod are original.
- Sable is PolyForm Shield 1.0.0: this addon is complementary, not a competing
  physics implementation, and does not redistribute Sable.
- The upstream `AGENTS.md` asks AI assistants not to work on their source code.
  This repository only uses their published binary API and public documentation.

## Using it in game

1. Place one **Sail Controller** and at least three **Sail Anchors** within
   `maxSpan` blocks of it (default 16). The controller's brass-fitted face is
   the side the shaft connects to; the sail hangs off the rotation axis.
2. Right-click each anchor with the **Sail Link** to add it to the selection
   (the action bar counts them), then right-click the controller to bind the
   selection to that sail. Shift-right-click the controller to clear it.
   Anchors can be bound one sail at a time, and broken anchors drop out
   automatically within a second.
3. Feed rotation into either end of the controller's axis. Clockwise unfurls,
   counter-clockwise furls, no rotation holds. The sail costs
   `impact × |RPM|` stress, so a big sail at high speed is expensive.
4. Right-click with any dye to colour the cloth.
5. Wear Create's engineer's goggles to read unfurl, anchor count, area and
   extent. Plain right-click on the controller repeats the short version.

The sail plane is fitted through the anchors: it contains the controller's
rotation axis and the direction the anchors spread along, so a symmetric square
sail works as well as a lopsided one. The cloth outline is the anchors' convex
hull in that plane, which is also the area that scales stress and thrust.
Thrust acts along the plane's normal; flipping the controller around (so it
faces the opposite way) reverses it.

## Checks

The geometry is the only part that can be verified outside a game:

```bash
./scripts/geometry-check/run.sh
```

It compiles the real `SailGeometry` against Gradle's compile classpath and
asserts the hull, area and normal cases. `gradle printCompileClasspath` exists
only to hand that classpath to the script.

## Status

- M0/M1 skeleton, sub-level probe hook (shift-use with a stick on the
  controller queues one impulse; see `PROBE_LOG_PHYSICS`).
- M2 manual anchor binding with the sail link, convex-hull sail polygon,
  enclosed area.
- M3 kinetic furling: RPM magnitude sets the rate, sign selects furling or
  unfurling, zero RPM holds.
- M4 thrust along the sail normal, Create-native stress scaling with area and
  RPM.
- M5 canvas texture, dyeing, cloth rustle, goggles readout, recipes, loot
  tables, mining tags.
- M6 sail plane fitted from the anchors themselves (a symmetric square sail no
  longer degenerates), radial cloth mesh instead of a three-triangle fan,
  direction marker on the controller, generated block and item textures.

Not verified in game yet — the two open assumptions are that Sable's
`RigidBodyHandle.applyImpulseAtPoint` takes plot coordinates for the point, and
that textures loaded for `RenderType.entityCutoutNoCull` wrap as `GL_REPEAT`
(the sail's UVs rely on it to tile). Both are cheap to check from a dev client.
