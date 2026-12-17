package com.scryhat.basedefense.block;

import com.scryhat.basedefense.entity.ai.WardCoreAttractGoal;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Wave schedule and spawning for a powered Ward Core.
 *
 * <p>Everything about what a wave holds and when it comes lives here so it can be tuned in one place.
 * The values are placeholders for now: mob types, counts and timing are still to be designed.
 */
public final class WardCoreWaves {
	/** Ticks from the core powering up to its first wave (30 seconds). */
	public static final int FIRST_WAVE_DELAY = 600;
	/** Ticks between the start of one wave and the next (1 minute). */
	public static final int WAVE_INTERVAL = 1200;

	/** Mobs in the first wave. */
	private static final int BASE_WAVE_SIZE = 5;
	/** How steeply waves grow: wave N adds round(WAVE_GROWTH * ln N) mobs to the first wave's size. */
	private static final double WAVE_GROWTH = 4.0;

	/** Wave mobs appear this far (horizontally, in blocks) from the core. */
	private static final double MIN_SPAWN_DISTANCE = 24.0;
	private static final double MAX_SPAWN_DISTANCE = 40.0;
	/** Places tried for each mob before it is skipped. */
	private static final int SPAWN_ATTEMPTS = 10;

	private WardCoreWaves() {
	}

	/**
	 * How many mobs wave {@code wave} (counting from 1) sends. Grows logarithmically, so it keeps
	 * ramping but each step gets smaller: 5, 8, 9, 11, 11, ... 14 at wave 10, 17 at 20, 21 at 50.
	 */
	public static int waveSize(int wave) {
		return BASE_WAVE_SIZE + (int) Math.round(WAVE_GROWTH * Math.log(Math.max(1, wave)));
	}

	/** What wave {@code wave} (counting from 1) sends. Placeholder: zombies only for now. */
	public static List<EntityType<? extends Mob>> mobsForWave(int wave, RandomSource random) {
		int count = waveSize(wave);
		List<EntityType<? extends Mob>> mobs = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			mobs.add(EntityTypes.ZOMBIE);
		}
		return mobs;
	}

	/** Spawns wave {@code wave} around the core at {@code corePos} and sends it at the core. Returns how many spawned. */
	public static int spawnWave(ServerLevel level, BlockPos corePos, int wave) {
		RandomSource random = level.getRandom();
		int spawned = 0;
		for (EntityType<? extends Mob> type : mobsForWave(wave, random)) {
			if (spawnOne(level, corePos, type, random)) {
				spawned++;
			}
		}
		level.playSound(null, corePos, SoundEvents.RAID_HORN, SoundSource.HOSTILE, 4.0F, 1.0F);
		return spawned;
	}

	/**
	 * Base gear for a wave mob. Mobs that burn in daylight get a leather helmet so daytime waves still
	 * arrive (a helmet the mob already spawned with is kept).
	 *
	 * <p>No gear a wave mob spawns with ever drops, ours or vanilla's, so waves can't be farmed for it.
	 * Items it picks up later (e.g. a player's dropped sword) still drop as usual.
	 */
	private static void equip(Mob mob) {
		if (mob.typeHolder().is(EntityTypeTags.BURN_IN_DAYLIGHT) && mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
			mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
		}
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			mob.setDropChance(slot, 0.0F);
		}
	}

	private static boolean spawnOne(ServerLevel level, BlockPos corePos, EntityType<? extends Mob> type, RandomSource random) {
		for (int attempt = 0; attempt < SPAWN_ATTEMPTS; attempt++) {
			double angle = random.nextDouble() * Math.PI * 2.0;
			double distance = Mth.lerp(random.nextDouble(), MIN_SPAWN_DISTANCE, MAX_SPAWN_DISTANCE);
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
			Mob mob = type.spawn(level, pos, EntitySpawnReason.EVENT);
			if (mob != null) {
				mob.setPersistenceRequired();
				equip(mob);
				WardCoreAttractGoal.lure(mob, corePos);
				return true;
			}
		}
		return false;
	}
}
