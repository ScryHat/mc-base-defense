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
