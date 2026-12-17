package com.scryhat.basedefense.block;

import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.entity.ai.WardCoreAttractGoal;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

public class WardCoreBlockEntity extends BlockEntity {
	/** Ticks of operation one fuel item provides (10 seconds while testing). */
	public static final int TICKS_PER_FUEL = 200;
	/** Most fuel items the core can hold at once. */
	public static final int MAX_FUEL_ITEMS = 64;
	public static final int MAX_FUEL_TICKS = TICKS_PER_FUEL * MAX_FUEL_ITEMS;
	/** How often (in ticks) to re-check the column above for sky access. */
	private static final int SKY_CHECK_INTERVAL = 20;
	/** How far (in blocks, any direction) a powered core calls hostile mobs from. */
	public static final double ATTRACT_RADIUS = 64.0;
	/** How often (in ticks) to call nearby hostile mobs toward the core. */
	private static final int ATTRACT_INTERVAL = 20;

	private int fuelTicks;
	private boolean hasSky;
	private int tickCounter;
	/** Waves sent this run (0 before the first). */
	private int wave;
	/** Ticks until the next wave; -1 means the run has not started. */
	private int waveCooldown = -1;

	public WardCoreBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.WARD_CORE, pos, state);
	}

	public static void serverTick(Level level, BlockPos pos, BlockState state, WardCoreBlockEntity core) {
		if (core.tickCounter++ % SKY_CHECK_INTERVAL == 0) {
			core.hasSky = hasSkyAccess(level, pos);
		}

		boolean powered = core.hasSky && core.fuelTicks > 0;
		if (powered) {
			core.fuelTicks--;
			core.setChanged();
			powered = core.fuelTicks > 0;
		}

		if (state.getValue(WardCoreBlock.POWERED) != powered) {
			level.setBlock(pos, state.setValue(WardCoreBlock.POWERED, powered), Block.UPDATE_ALL);
		}

		if (powered && core.tickCounter % ATTRACT_INTERVAL == 0) {
			attractMonsters(level, pos);
		}

		if (powered) {
			core.tickWaves(level, pos);
		} else if (core.fuelTicks <= 0) {
			core.resetWaves();
		}
	}

	/** Counts down to the next wave and spawns it. Paused (not reset) while the core has fuel but no sky. */
	private void tickWaves(Level level, BlockPos pos) {
		if (waveCooldown < 0) {
			waveCooldown = WaveSettings.get().firstWaveDelay();
		}
		if (--waveCooldown <= 0 && level instanceof ServerLevel serverLevel) {
			wave++;
			WardCoreWaves.spawnWave(serverLevel, pos, wave);
			waveCooldown = WaveSettings.get().waveInterval();
		}
		setChanged();
	}

	/** Out of fuel or struck: the next run starts over from wave 1. */
	private void resetWaves() {
		if (wave != 0 || waveCooldown != -1) {
			wave = 0;
			waveCooldown = -1;
			setChanged();
		}
	}

	/** Calls every hostile mob in range (except those in {@link ModTags#WARD_CORE_IGNORED}) toward the core. */
	private static void attractMonsters(Level level, BlockPos pos) {
		AABB area = new AABB(pos).inflate(ATTRACT_RADIUS);
		for (Mob mob : level.getEntitiesOfClass(Mob.class, area,
				mob -> mob instanceof Enemy && mob.isAlive() && !mob.isNoAi()
						&& !mob.typeHolder().is(ModTags.WARD_CORE_IGNORED))) {
			WardCoreAttractGoal.lure(mob, pos);
		}
	}

	public boolean isPowered() {
		return !isRemoved() && getBlockState().getValue(WardCoreBlock.POWERED);
	}

	/** A mob has hit the core: it shuts off at once and all of its fuel is lost. */
	public void onStruck() {
		if (level == null || level.isClientSide()) {
			return;
		}
		fuelTicks = 0;
		resetWaves();
		setChanged();
		BlockState state = getBlockState();
		if (state.getValue(WardCoreBlock.POWERED)) {
			level.setBlock(worldPosition, state.setValue(WardCoreBlock.POWERED, false), Block.UPDATE_ALL);
		}
		level.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 1.0F);
		if (level instanceof ServerLevel serverLevel) {
			serverLevel.sendParticles(ParticleTypes.LARGE_SMOKE, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0,
					worldPosition.getZ() + 0.5, 12, 0.3, 0.2, 0.3, 0.02);
		}
	}

	/**
	 * Same rule as a beacon: every block between this one and the top of the world must let light through
	 * (glass, leaves, etc. are fine); bedrock is ignored so it works under the Nether ceiling's top layer.
	 */
	public static boolean hasSkyAccess(Level level, BlockPos pos) {
		int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
		BlockPos.MutableBlockPos cursor = pos.mutable();
		for (int y = pos.getY() + 1; y < top; y++) {
			cursor.setY(y);
			BlockState above = level.getBlockState(cursor);
			if (above.getLightDampening() >= 15 && !above.is(Blocks.BEDROCK)) {
				return false;
			}
		}
		return true;
	}

	/** Adds up to {@code items} fuel items and returns how many were actually accepted. */
	public int addFuel(int items) {
		int room = (MAX_FUEL_TICKS - fuelTicks) / TICKS_PER_FUEL;
		int accepted = Math.max(0, Math.min(items, room));
		if (accepted > 0) {
			fuelTicks += accepted * TICKS_PER_FUEL;
			setChanged();
		}
		return accepted;
	}

	public int getFuelTicks() {
		return fuelTicks;
	}

	public Component statusMessage() {
		int seconds = (fuelTicks + 19) / 20;
		String key;
		if (!hasSkyAccess(level, worldPosition)) {
			key = "block.basedefense.ward_core.status.no_sky";
		} else if (fuelTicks <= 0) {
			key = "block.basedefense.ward_core.status.no_fuel";
		} else {
			key = "block.basedefense.ward_core.status.powered";
		}
		return Component.translatable(key, seconds);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		fuelTicks = Math.clamp(input.getIntOr("fuel_ticks", 0), 0, MAX_FUEL_TICKS);
		wave = Math.max(0, input.getIntOr("wave", 0));
		waveCooldown = Math.max(-1, input.getIntOr("wave_cooldown", -1));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("fuel_ticks", fuelTicks);
		output.putInt("wave", wave);
		output.putInt("wave_cooldown", waveCooldown);
	}
}
