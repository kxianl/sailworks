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

# 2. Build
./gradlew build

# 3. Run a dev client (the script also copies the mods into runs/client/mods)
./gradlew runClient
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

## Status

M0/M1: project skeleton plus a sub-level rendering / force probe. The probe
decides whether the dynamic cloth renderer can run inside Sable sub-levels.
