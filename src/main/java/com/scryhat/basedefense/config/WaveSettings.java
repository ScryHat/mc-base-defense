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
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;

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
		List<EntityType<?>> mobs) {

	/** The built-in values; keep in step with the mod's own waves.json. */
	public static final WaveSettings DEFAULTS = new WaveSettings(600, 1200, 5, 4.0, 24.0, 40.0, 10, List.of(EntityTypes.ZOMBIE));

	public static final Identifier FILE = BaseDefense.id("ward_core/waves.json");

	private static volatile WaveSettings current = DEFAULTS;

	public static WaveSettings get() {
		return current;
	}

	/** How many mobs wave {@code wave} (counting from 1) sends: {@code base + round(growth * ln wave)}. */
	public int waveSize(int wave) {
		return baseWaveSize + (int) Math.round(waveGrowth * Math.log(Math.max(1, wave)));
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
		List<EntityType<?>> mobs = readMobs(json, d.mobs);
		return new WaveSettings(firstWaveDelay, waveInterval, baseWaveSize, waveGrowth, minDistance, maxDistance,
				spawnAttempts, mobs);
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

	private static List<EntityType<?>> readMobs(JsonObject json, List<EntityType<?>> fallback) {
		JsonElement value = json.get("mobs");
		if (value == null) {
			return fallback;
		}
		if (!value.isJsonArray()) {
			BaseDefense.LOGGER.warn("{}: mobs must be a list of entity ids; using defaults", FILE);
			return fallback;
		}
		JsonArray array = value.getAsJsonArray();
		List<EntityType<?>> mobs = new ArrayList<>(array.size());
		for (JsonElement element : array) {
			Identifier id = element.isJsonPrimitive() ? Identifier.tryParse(element.getAsString()) : null;
			Optional<EntityType<?>> type = id == null ? Optional.empty() : BuiltInRegistries.ENTITY_TYPE.getOptional(id);
			if (type.isPresent()) {
				mobs.add(type.get());
			} else {
				BaseDefense.LOGGER.warn("{}: unknown mob {} in mobs; skipped", FILE, element);
			}
		}
		if (mobs.isEmpty()) {
			BaseDefense.LOGGER.warn("{}: mobs has no usable entries; using defaults", FILE);
			return fallback;
		}
		return List.copyOf(mobs);
	}
}
