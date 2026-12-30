# Base Defense releases

Keep a `## <version>` section for each version, newest first. Only `release.json` requests a release
and supplies its published changelog; see [Releasing](README.md#releasing).

## 0.2.2

- Now for Minecraft 26.1, 26.2, 26.3 and 26.4. One jar per loader covers each version and its patches.
- Nothing changes in the game from 0.2.1.

## 0.2.1

- Works on Minecraft 26.4 as well as 26.4.1, with one jar per loader for both.
- Fixed mobs under a base getting stuck: in a cave below it, they could restart their attack every tick and never dig.

## 0.2.0

- **NeoForge support**: the first release with a NeoForge jar alongside the Fabric one, both built from the same code.
- Moved to Minecraft 26.4.1 (from 26.4), the version NeoForge targets.
- No gameplay changes from 0.1.0: the Ward Core, waves, mobs, rewards and `waves.json` work the same on both loaders.
- Worlds can't be moved between Fabric and NeoForge and keep the mod's saved data (fuel, banked rewards, layouts).

## 0.1.0

First release, Fabric only.
- **Ward Core** block, crafted from amethyst shards, emeralds, gold ingots and an ominous bottle. Powered with fuel
  counted in waves (redstone 1, amethyst shard 2, emerald 5, ominous bottle 10; up to 50), it summons timed waves
  of mobs that grow and mix in more mob types as the run goes on. A boss bar shows the wave and the countdown.
- **Rewards** banked each wave the core holds out, shown on the sidebar and paid out when the run ends or on a
  sneak-right-click with an empty hand. A mob striking the core loses the bank and the fuel.
- Wave mobs drop bonus experience by wave and, from wave 5, sometimes an emerald; never the gear they spawn with.
  Those that burn in daylight spawn with a leather helmet.
- **Siege AI**: lured mobs go for nearby players first, then dig through walls and build ramps toward the core.
  Creepers blow up at walls and the core, skeletons shoot it, endermen lift blocks away, pillagers build ladders and
  bridges, vindicators (wave 4+) chop wood fast, witches (wave 7+) support other mobs and potion the core, and
  ravagers (wave 15+) ram through.
- **Datapack config**: `data/basedefense/ward_core/waves.json`, reward loot tables, and the
  `ward_core_mob_proof`, `ward_core_enderman_proof` and `ward_core_ignored` tags.
- **Commands** (cheats needed): `/basedefense debug`, `/basedefense layout ...` to save and restore builds, and
  `/basedefense fort ...` for ready-made test forts.
