# Base Defense

A Fabric mod for Minecraft 26.4.

## Requirements
- JDK 25 (Eclipse Temurin)

## Build & run
```
./gradlew build        # jar ends up in build/libs/
./gradlew runClient    # launch Minecraft with the mod loaded
./gradlew runServer    # launch a dedicated dev server
./gradlew runGametest  # headless check that the mod loads (datapacks, commands) and its game tests pass
```

Versions (Minecraft, Fabric Loader, Fabric API, Loom) live in `gradle.properties`.
Scaffolded from the official [Fabric example mod](https://github.com/FabricMC/fabric-example-mod).

## Configuring waves
Ward Core wave timing, size, spawn ring and mob list live in
`src/main/resources/data/basedefense/ward_core/waves.json`, with each default explained in comments.
To change them in a world, copy that file into a datapack at `data/basedefense/ward_core/waves.json`
and run `/reload`.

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
changed and its timers apply again once debug mode is off. On by default in `runClient`/`runServer`,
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
