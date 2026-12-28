# Base Defense

A Minecraft 26.4 mod (26.4.1 included) for **Fabric** and **NeoForge**, built from one codebase with
[Architectury](https://docs.architectury.dev/) (build tooling only: players don't need Architectury API).

## Requirements
- JDK 25 (Eclipse Temurin)

## Layout
- `common/`: the mod itself (blocks, waves, mob AI, commands, data and assets). Plain Minecraft code only: anything
  loader-specific goes through `com.scryhat.basedefense.platform.Platform`.
- `fabric/`: the Fabric entrypoint, Fabric API events, data attachments, `fabric.mod.json` and the game tests.
- `neoforge/`: the NeoForge entrypoint, events, data attachments and `META-INF/neoforge.mods.toml`.

## Build & run
```
./gradlew build                # release jars, named basedefense_<MC version>_<loader>_<version>.jar:
                               #   fabric/build/libs/basedefense_26.4_fabric_0.2.1.jar
                               #   neoforge/build/libs/basedefense_26.4_neoforge_0.2.1.jar
./gradlew :fabric:runClient    # launch Minecraft with the mod on Fabric
./gradlew :neoforge:runClient  # ... or on NeoForge
./gradlew :fabric:runServer    # dedicated dev server (also :neoforge:runServer)
./gradlew :fabric:runGametest  # headless check that the mod loads (datapacks, commands) and its game tests pass
```
The game tests run on Fabric only. The NeoForge dev server (`:neoforge:runServer`) doesn't exit after `stop`:
close it with Ctrl+C. Real NeoForge servers stop normally.

Base Defense is built for the first release of a major Minecraft version, and the same jars run on its patches (26.4.1).
Add `-Pnewest_patch` to any run command to use the newest patch instead; CI tests both. When a new patch comes out,
update the `newest_*` versions in `gradle.properties`. Only if a patch breaks the mod does it need jars of its own.

Versions (Minecraft, Fabric Loader, Fabric API, NeoForge, Architectury Loom) live in `gradle.properties`.
On a Minecraft update, check https://docs.architectury.dev/api/getting-started/setup/ for the matching
Loom and plugin versions.

## Releasing
CI (`.github/workflows/basedefense.yml`) builds and checks both jars on every push and pull request. To release,
bump `mod_version` in `gradle.properties`, add a `## <version>` section to `CHANGELOG.md`, and push to `main`:
CI publishes the jars to [scryhat-mc-mods](https://github.com/ScryHat/scryhat-mc-mods) and updates its READMEs
and `mod.json` there (`.github/catalog.py`). Pushes that don't bump the version publish nothing. Publishing
needs the `SCRYHAT_MODS_TOKEN` secret, a token with Contents write on scryhat-mc-mods only.

## The Ward Core
Crafted from amethyst shards, emeralds, gold ingots and an ominous bottle:
```
A E A    A = amethyst shard, E = emerald
G O G    G = gold ingot, O = ominous bottle
A E A
```
Place it under open sky and right-click it with fuel (sneak to add the whole stack). Fuel is counted in
waves: redstone 1, amethyst shard 2, emerald 5, ominous bottle 10 (a run fueled with an ominous bottle
starts at wave 5). It holds up to 50. Waves come on a timer, each using up one wave of fuel; once the fuel
is gone the last wave still has its full time, and then the run is over.

Each wave the core holds out through banks rewards, better as the run goes on, with milestones at waves
5, 10, 15, 20 and so on. Players nearby see the bank on the sidebar. It is paid out on top of the core when
the run ends, or early if you sneak-right-click the core with an empty hand (fuel left over stays; do it
again to start a new run). **If a mob strikes the core, the bank and the fuel are both lost.**

Wave mobs are worth more the later they come: each drops extra experience by its wave, and from wave 5
some drop an emerald (more often later on), however they die.

## Configuring waves
Ward Core wave timing, size, spawn ring, mob list, fuel and rewards live in
`common/src/main/resources/data/basedefense/ward_core/waves.json`, with each default explained in comments.
To change them in a world, copy that file into a datapack at `data/basedefense/ward_core/waves.json`
and run `/reload`. Reward loot tables are in `data/basedefense/loot_table/ward_core/`, overridable the same way.

Which blocks lured mobs can get through is set by block tags, overridable the same way:
- `data/basedefense/tags/block/ward_core_mob_proof.json`: blocks no mob will dig through.
  Endermen ignore this list and lift these blocks out of their way.
- `data/basedefense/tags/block/ward_core_enderman_proof.json`: blocks endermen won't lift either.
  Empty by default, so endermen are the counter to walls nothing else can get through.

## Debug mode
`/basedefense debug on|off` (cheats needed; `/basedefense debug` shows the current state).
While on, Ward Core events (power, fuel, waves, lured mobs, digging, endermen moving blocks,
strikes on the core) are logged with a `[debug]` prefix, and wave timers are cut short for testing:
the first wave comes as soon as a core powers up, then one every 15 seconds. `waves.json` is not
changed and its timers apply again once debug mode is off. On by default in dev runs (`runClient`/`runServer`/`runGametest`),
off in a normal install; not saved across restarts.

## Test layouts
Save a build (e.g. a base around a Ward Core) and put it back after mobs have been at it. Cheats needed.
- `/basedefense layout save <name> <from> <to>`: saves every block in the box, air included.
- `/basedefense layout load <name> [<pos>]`: puts it back where it was saved (or with its low corner at `pos`),
  refilling anything dug out. Mobs and items in the area are left alone.
- `/basedefense layout convert <name> <from> <to>`: turns every `from` block in the layout's box into `to`
  (e.g. `minecraft:stone minecraft:obsidian`). Changes the world, not the saved copy.
- `/basedefense layout swap <name> <a> <b>`: swaps two kinds of block in the layout's box.
- `/basedefense layout list`

### Test forts
Ready-made forts, each testing one thing, built round an unfueled Ward Core (add fuel to start waves). Cheats needed.
- `/basedefense fort <name> [<pos>]`: builds the fort centred on `pos` (default: where you stand) and saves it as
  layout `<name>`, so `/basedefense layout load <name>` resets it. Replaces any layout of that name.
- `/basedefense fort list`: what each one tests.

`open`, `wall`, `obsidian_wall`, `overhang`, `moat`, `lava_moat`, `ravine`, `pillar`, `pit`, `gauntlet`.
Each takes a 25x25 area, 12 blocks down and 12 up from ground level (stone below, air above), inside the wave
spawn ring. Best in a flat world.

Layouts are kept per world: the blocks as a structure template in the world's `generated/basedefense/structure/layout/`
folder (also usable with `/place template basedefense:layout/<name>`), and where each came from in its saved data.
