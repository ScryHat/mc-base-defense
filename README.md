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
