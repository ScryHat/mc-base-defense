package com.scryhat.basedefense.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scryhat.basedefense.BaseDefense;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jspecify.annotations.Nullable;

/**
 * Ward Core wave settings, read from {@code data/basedefense/ward_core/waves.json}.
 *
 * <p>A datapack overrides them by shipping its own copy of that file; the highest pack wins, and any
 * key it leaves out (or gets wrong) keeps the default below. The file may hold {@code //} comments.
 * Reloaded with {@code /reload}.
 */
public record WaveSettings(
		int firstWaveDelay,
		int waveInterval,
		int baseWaveSize,
		double waveGrowth,
		double minSpawnDistance,
		double maxSpawnDistance,
		int spawnAttempts,
		List<MobEntry> mobs,
		int maxFuelWaves,
		List<FuelEntry> fuel,
		List<RewardEntry> rewards,
		double bonusXpPerWave,
		List<RewardEntry> mobDrops) {

	/**
	 * One kind of wave mob: picked {@code weight} times as often as a weight-1 entry, from wave
	 * {@code fromWave} on.
	 */
	public record MobEntry(EntityType<?> type, int weight, int fromWave) {
	}

	/**
	 * One kind of fuel: each item pays for {@code waves} waves. If it is added while no run is going, the run
	 * starts at wave {@code startWave} instead of wave 1 (when that is later).
	 */
	public record FuelEntry(Item item, int waves, int startWave) {
	}

	/**
	 * A reward loot table, rolled into the core's bank each time it holds out through a wave from
	 * {@code fromWave} to {@code toWave}, every {@code every} waves counting from {@code fromWave}.
	 */
	public record RewardEntry(ResourceKey<LootTable> lootTable, int fromWave, int toWave, int every) {
		public boolean appliesTo(int wave) {
			return wave >= fromWave && wave <= toWave && (wave - fromWave) % every == 0;
		}
	}

	/** By id, because the class that holds the entity type constants isn't the same in every Minecraft version. */
	private static MobEntry mob(String id, int weight, int fromWave) {
		return new MobEntry(BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.withDefaultNamespace(id)).orElseThrow(),
				weight, fromWave);
	}

	/** The built-in values; keep in step with the mod's own waves.json. */
	public static final WaveSettings DEFAULTS = new WaveSettings(600, 1200, 5, 4.0, 24.0, 40.0, 10, List.of(
			mob("zombie", 10, 1),
			mob("skeleton", 6, 3),
			mob("vindicator", 2, 4),
			mob("spider", 5, 5),
			mob("pillager", 3, 6),
			mob("witch", 2, 7),
			mob("creeper", 3, 8),
			mob("enderman", 2, 12),
			mob("ravager", 1, 15)),
			50, List.of(
			new FuelEntry(Items.REDSTONE, 1, 1),
			new FuelEntry(Items.AMETHYST_SHARD, 2, 1),
			new FuelEntry(Items.EMERALD, 5, 1),
			new FuelEntry(Items.OMINOUS_BOTTLE, 10, 5)),
			List.of(
			reward("wave_early", 1, 4, 1),
			reward("wave_mid", 5, 9, 1),
			reward("wave_high", 10, 14, 1),
			reward("wave_late", 15, Integer.MAX_VALUE, 1),
			reward("milestone_5", 5, 5, 1),
			reward("milestone_10", 10, 10, 1),
			reward("milestone_15", 15, Integer.MAX_VALUE, 5)),
			0.5, List.of(
			reward("mob_mid", 5, 9, 1),
			reward("mob_high", 10, 14, 1),
			reward("mob_late", 15, Integer.MAX_VALUE, 1)));

	/** Extra experience a mob from wave {@code wave} drops when it dies: {@code round(bonus_xp_per_wave * wave)}. */
	public int bonusXp(int wave) {
		return (int) Math.round(bonusXpPerWave * wave);
	}

	private static RewardEntry reward(String table, int fromWave, int toWave, int every) {
		return new RewardEntry(ResourceKey.create(Registries.LOOT_TABLE, BaseDefense.id("ward_core/" + table)),
				fromWave, toWave, every);
	}

	public static final Identifier FILE = BaseDefense.id("ward_core/waves.json");

	private static volatile WaveSettings current = DEFAULTS;

	public static WaveSettings get() {
		return current;
	}

	/** How many mobs wave {@code wave} (counting from 1) sends: {@code base + round(growth * ln wave)}. */
	public int waveSize(int wave) {
		return baseWaveSize + (int) Math.round(waveGrowth * Math.log(Math.max(1, wave)));
	}

	/**
	 * The mobs wave {@code wave} may pick from: every entry whose {@code from_wave} it has reached. If a wave
	 * comes before every entry's {@code from_wave}, it uses the earliest entries, so a wave is never empty.
	 */
	public List<MobEntry> mobsForWave(int wave) {
		List<MobEntry> eligible = mobs.stream().filter(entry -> entry.fromWave() <= wave).toList();
		if (!eligible.isEmpty()) {
			return eligible;
		}
		int earliest = mobs.stream().mapToInt(MobEntry::fromWave).min().orElse(1);
		return mobs.stream().filter(entry -> entry.fromWave() == earliest).toList();
	}

	/** What {@code stack} is worth as fuel, or null if the core doesn't take it. */
	public @Nullable FuelEntry fuelFor(ItemStack stack) {
		for (FuelEntry entry : fuel) {
			if (stack.is(entry.item())) {
				return entry;
			}
		}
		return null;
	}

	/** Reads the settings again whenever datapacks load. */
	public static ResourceManagerReloadListener reloadListener() {
		return manager -> current = load(manager);
	}

	private static WaveSettings load(ResourceManager manager) {
		Optional<Resource> resource = manager.getResource(FILE);
		if (resource.isEmpty()) {
			BaseDefense.LOGGER.warn("No {} found; using default wave settings", FILE);
			return DEFAULTS;
		}
		try (Reader reader = resource.get().openAsReader()) {
			// JsonParser reads leniently, so // and /* */ comments are allowed.
			JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
			return parse(json);
		} catch (Exception e) {
			BaseDefense.LOGGER.error("Could not read {}; using default wave settings", FILE, e);
			return DEFAULTS;
		}
	}

	private static WaveSettings parse(JsonObject json) {
		WaveSettings d = DEFAULTS;
		int firstWaveDelay = readInt(json, "first_wave_delay", d.firstWaveDelay, 1);
		int waveInterval = readInt(json, "wave_interval", d.waveInterval, 1);
		int baseWaveSize = readInt(json, "base_wave_size", d.baseWaveSize, 0);
		double waveGrowth = readDouble(json, "wave_growth", d.waveGrowth, 0.0);
		double minDistance = readDouble(json, "min_spawn_distance", d.minSpawnDistance, 0.0);
		double maxDistance = readDouble(json, "max_spawn_distance", d.maxSpawnDistance, 0.0);
		if (maxDistance < minDistance) {
			BaseDefense.LOGGER.warn("{}: max_spawn_distance is below min_spawn_distance; using defaults for both", FILE);
			minDistance = d.minSpawnDistance;
			maxDistance = d.maxSpawnDistance;
		}
		int spawnAttempts = readInt(json, "spawn_attempts", d.spawnAttempts, 1);
		List<MobEntry> mobs = readMobs(json, d.mobs);
		int maxFuelWaves = readInt(json, "max_fuel_waves", d.maxFuelWaves, 1);
		List<FuelEntry> fuel = readFuel(json, d.fuel);
		List<RewardEntry> rewards = readRewards(json, "rewards", d.rewards);
		double bonusXpPerWave = readDouble(json, "bonus_xp_per_wave", d.bonusXpPerWave, 0.0);
		List<RewardEntry> mobDrops = readRewards(json, "mob_drops", d.mobDrops);
		return new WaveSettings(firstWaveDelay, waveInterval, baseWaveSize, waveGrowth, minDistance, maxDistance,
				spawnAttempts, mobs, maxFuelWaves, fuel, rewards, bonusXpPerWave, mobDrops);
	}

	private static int readInt(JsonObject json, String key, int fallback, int min) {
		JsonElement value = json.get(key);
		if (value == null) {
			return fallback;
		}
		try {
			int read = value.getAsInt();
			if (read >= min) {
				return read;
			}
		} catch (RuntimeException ignored) {
		}
		BaseDefense.LOGGER.warn("{}: {} must be a whole number of at least {}; using {}", FILE, key, min, fallback);
		return fallback;
	}

	private static double readDouble(JsonObject json, String key, double fallback, double min) {
		JsonElement value = json.get(key);
		if (value == null) {
			return fallback;
		}
		try {
			double read = value.getAsDouble();
			if (read >= min && Double.isFinite(read)) {
				return read;
			}
		} catch (RuntimeException ignored) {
		}
		BaseDefense.LOGGER.warn("{}: {} must be a number of at least {}; using {}", FILE, key, min, fallback);
		return fallback;
	}

	/**
	 * Reads the mob list. Each entry is an object ({@code type}, optional {@code weight} and
	 * {@code from_wave}) or just an entity id, which means weight 1 from wave 1.
	 */
	private static List<MobEntry> readMobs(JsonObject json, List<MobEntry> fallback) {
		JsonElement value = json.get("mobs");
		if (value == null) {
			return fallback;
		}
		if (!value.isJsonArray()) {
			BaseDefense.LOGGER.warn("{}: mobs must be a list; using defaults", FILE);
			return fallback;
		}
		JsonArray array = value.getAsJsonArray();
		List<MobEntry> mobs = new ArrayList<>(array.size());
		for (JsonElement element : array) {
			MobEntry entry = readMob(element);
			if (entry != null) {
				mobs.add(entry);
			}
		}
		if (mobs.isEmpty()) {
			BaseDefense.LOGGER.warn("{}: mobs has no usable entries; using defaults", FILE);
			return fallback;
		}
		return List.copyOf(mobs);
	}

	private static @Nullable MobEntry readMob(JsonElement element) {
		JsonElement typeElement = element;
		int weight = 1;
		int fromWave = 1;
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			typeElement = object.get("type");
			weight = readInt(object, "weight", 1, 1);
			fromWave = readInt(object, "from_wave", 1, 1);
		}
		Optional<EntityType<?>> type = Optional.empty();
		if (typeElement != null && typeElement.isJsonPrimitive()) {
			Identifier id = Identifier.tryParse(typeElement.getAsString());
			type = id == null ? Optional.empty() : BuiltInRegistries.ENTITY_TYPE.getOptional(id);
		}
		if (type.isEmpty()) {
			BaseDefense.LOGGER.warn("{}: unknown mob {} in mobs; skipped", FILE, element);
			return null;
		}
		return new MobEntry(type.get(), weight, fromWave);
	}

	/** Reads the fuel list: objects with {@code item}, optional {@code waves} (default 1) and {@code start_wave}. */
	private static List<FuelEntry> readFuel(JsonObject json, List<FuelEntry> fallback) {
		JsonElement value = json.get("fuel");
		if (value == null) {
			return fallback;
		}
		if (!value.isJsonArray()) {
			BaseDefense.LOGGER.warn("{}: fuel must be a list; using defaults", FILE);
			return fallback;
		}
		List<FuelEntry> fuel = new ArrayList<>();
		for (JsonElement element : value.getAsJsonArray()) {
			JsonElement itemElement = element;
			int waves = 1;
			int startWave = 1;
			if (element.isJsonObject()) {
				JsonObject object = element.getAsJsonObject();
				itemElement = object.get("item");
				waves = readInt(object, "waves", 1, 1);
				startWave = readInt(object, "start_wave", 1, 1);
			}
			Optional<Item> item = Optional.empty();
			if (itemElement != null && itemElement.isJsonPrimitive()) {
				Identifier id = Identifier.tryParse(itemElement.getAsString());
				item = id == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(id);
			}
			if (item.isEmpty() || item.get() == Items.AIR) {
				BaseDefense.LOGGER.warn("{}: unknown item {} in fuel; skipped", FILE, element);
				continue;
			}
			fuel.add(new FuelEntry(item.get(), waves, startWave));
		}
		if (fuel.isEmpty()) {
			BaseDefense.LOGGER.warn("{}: fuel has no usable entries; using defaults", FILE);
			return fallback;
		}
		return List.copyOf(fuel);
	}

	/**
	 * Reads a list of loot tables by wave ({@code rewards} or {@code mob_drops}): objects with {@code loot_table} and optional {@code from_wave} (default 1),
	 * {@code to_wave} (default no end) and {@code every} (default 1). An empty list means no rewards.
	 */
	private static List<RewardEntry> readRewards(JsonObject json, String key, List<RewardEntry> fallback) {
		JsonElement value = json.get(key);
		if (value == null) {
			return fallback;
		}
		if (!value.isJsonArray()) {
			BaseDefense.LOGGER.warn("{}: {} must be a list; using defaults", FILE, key);
			return fallback;
		}
		List<RewardEntry> rewards = new ArrayList<>();
		for (JsonElement element : value.getAsJsonArray()) {
			JsonElement table = element.isJsonObject() ? element.getAsJsonObject().get("loot_table") : null;
			Identifier id = table != null && table.isJsonPrimitive() ? Identifier.tryParse(table.getAsString()) : null;
			if (id == null) {
				BaseDefense.LOGGER.warn("{}: {} entry {} needs a loot_table id; skipped", FILE, key, element);
				continue;
			}
			JsonObject object = element.getAsJsonObject();
			int fromWave = readInt(object, "from_wave", 1, 1);
			int toWave = readInt(object, "to_wave", Integer.MAX_VALUE, fromWave);
			int every = readInt(object, "every", 1, 1);
			rewards.add(new RewardEntry(ResourceKey.create(Registries.LOOT_TABLE, id), fromWave, toWave, every));
		}
		return List.copyOf(rewards);
	}
}
