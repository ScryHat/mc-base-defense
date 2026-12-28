package com.scryhat.basedefense.block;

import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.entity.BuilderSupply;
import com.scryhat.basedefense.entity.ai.WardCoreAttractGoal;
import com.scryhat.basedefense.registry.ModAttachments;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Wave schedule and spawning for a powered Ward Core.
 *
 * <p>The numbers (timing, sizes, spawn ring, which mobs) come from {@link WaveSettings}, which a datapack
 * can override; this class holds only the logic.
 */
public final class WardCoreWaves {
	private WardCoreWaves() {
	}

	/**
	 * What wave {@code wave} (counting from 1) sends: its size from the settings, each mob picked at random,
	 * by weight, from the entries that wave has unlocked.
	 */
	public static List<EntityType<?>> mobsForWave(int wave, RandomSource random) {
		WaveSettings settings = WaveSettings.get();
		List<WaveSettings.MobEntry> pool = settings.mobsForWave(wave);
		int totalWeight = pool.stream().mapToInt(WaveSettings.MobEntry::weight).sum();
		int count = settings.waveSize(wave);
		List<EntityType<?>> mobs = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			mobs.add(pick(pool, random.nextInt(totalWeight)));
		}
		return mobs;
	}

	/** The entry {@code roll} (0 to total weight - 1) lands on. */
	private static EntityType<?> pick(List<WaveSettings.MobEntry> pool, int roll) {
		for (WaveSettings.MobEntry entry : pool) {
			roll -= entry.weight();
			if (roll < 0) {
				return entry.type();
			}
		}
		return pool.getLast().type();
	}

	/** Spawns wave {@code wave} around the core at {@code corePos} and sends it at the core. Returns how many spawned. */
	public static int spawnWave(ServerLevel level, BlockPos corePos, int wave) {
		RandomSource random = level.getRandom();
		List<EntityType<?>> planned = mobsForWave(wave, random);
		Map<String, Integer> missed = new TreeMap<>();
		int spawned = 0;
		for (EntityType<?> type : planned) {
			if (spawnOne(level, corePos, type, wave, random)) {
				spawned++;
			} else {
				missed.merge(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), 1, Integer::sum);
			}
		}
		level.playSound(null, corePos, SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 4.0F, 1.0F);
		if (WardCoreDebug.enabled()) {
			Map<String, Integer> counts = new TreeMap<>();
			planned.forEach(type -> counts.merge(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), 1, Integer::sum));
			WardCoreDebug.log("Ward Core {} wave {}: spawned {}/{} {}{}", WardCoreDebug.describe(corePos), wave, spawned,
					planned.size(), counts, missed.isEmpty() ? "" : ", found no spawn spot for " + missed);
		}
		return spawned;
	}

	/**
	 * Base gear for a wave mob. Mobs that burn in daylight get a leather helmet so daytime waves still
	 * arrive (a helmet the mob already spawned with is kept).
	 *
	 * <p>Pillagers come as builders, carrying planks and ladders ({@link BuilderSupply}).
	 *
	 * <p>No gear a wave mob spawns with ever drops, ours or vanilla's, so waves can't be farmed for it.
	 * Items it picks up later (e.g. a player's dropped sword) still drop as usual.
	 */
	private static void equip(Mob mob) {
		if (mob.typeHolder().is(EntityTypeTags.BURN_IN_DAYLIGHT) && mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
			mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
		}
		if (mob instanceof Pillager) {
			BuilderSupply.equip(mob);
		}
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			mob.setDropChance(slot, 0.0F);
		}
	}

	private static boolean spawnOne(ServerLevel level, BlockPos corePos, EntityType<?> type, int wave, RandomSource random) {
		WaveSettings settings = WaveSettings.get();
		for (int attempt = 0; attempt < settings.spawnAttempts(); attempt++) {
			double angle = random.nextDouble() * Math.PI * 2.0;
			double distance = Mth.lerp(random.nextDouble(), settings.minSpawnDistance(), settings.maxSpawnDistance());
			int x = corePos.getX() + Mth.floor(Math.cos(angle) * distance);
			int z = corePos.getZ() + Mth.floor(Math.sin(angle) * distance);
			BlockPos probe = new BlockPos(x, corePos.getY(), z);
			if (!level.isLoaded(probe)) {
				continue;
			}
			BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
			if (!SpawnPlacements.isSpawnPositionOk(type, level, pos)) {
				continue;
			}
			Entity entity = type.spawn(level, pos, EntitySpawnReason.EVENT);
			if (entity != null && !(entity instanceof Mob)) {
				// Only mobs can be lured; the settings listed something else.
				entity.discard();
				return false;
			}
			if (entity instanceof Mob mob) {
				mob.setPersistenceRequired();
				ModAttachments.WAVE.set(mob, wave);
				equip(mob);
				WardCoreAttractGoal.lure(mob, corePos);
				return true;
			}
		}
		return false;
	}
}
