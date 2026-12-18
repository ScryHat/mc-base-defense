# Base Defense

A Fabric mod for Minecraft 26.4.

## Requirements
- JDK 25 (Eclipse Temurin)

## Build & run
```
./gradlew build        # jar ends up in build/libs/
./gradlew runClient    # launch Minecraft with the mod loaded
./gradlew runServer    # launch a dedicated dev server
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
