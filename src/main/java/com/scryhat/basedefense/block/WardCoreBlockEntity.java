package com.scryhat.basedefense.block;

import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.entity.ai.WardCoreAttractGoal;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModTags;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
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
import org.jspecify.annotations.Nullable;

public class WardCoreBlockEntity extends BlockEntity {
	/** Ticks of operation one fuel item provides (5 minutes). */
	public static final int TICKS_PER_FUEL = 5 * 60 * 20;
	/** Debug mode: fuel added within this many ticks of the last is logged as one line. */
	private static final int FUEL_LOG_QUIET_TICKS = 20;
	/** Most fuel items the core can hold at once. */
	public static final int MAX_FUEL_ITEMS = 64;
	public static final int MAX_FUEL_TICKS = TICKS_PER_FUEL * MAX_FUEL_ITEMS;
	/** How often (in ticks) to re-check the column above for sky access. */
	private static final int SKY_CHECK_INTERVAL = 20;
	/** How far (in blocks, any direction) a powered core calls hostile mobs from. */
	public static final double ATTRACT_RADIUS = 64.0;
	/** How often (in ticks) to call nearby hostile mobs toward the core. */
	private static final int ATTRACT_INTERVAL = 20;
	/** Players this close (horizontally) to a core with a run going see its wave bar. */
	private static final double WAVE_BAR_RANGE = ATTRACT_RADIUS;
	/** How often (in ticks) the wave bar's countdown and its list of players are brought up to date. */
	private static final int WAVE_BAR_INTERVAL = 10;

	private int fuelTicks;
	private boolean hasSky;
	private int tickCounter;
	/** Waves sent this run (0 before the first). */
	private int wave;
	/** Ticks until the next wave; -1 means the run has not started. */
	private int waveCooldown = -1;
	/** Debug mode: fuel items added since the last fuel log line, and the game time of the latest. Not saved. */
	private int unloggedFuelItems;
	private long lastFuelTime;
	/**
	 * The boss bar showing the wave count and the countdown to the next wave, while a run is going; null
	 * otherwise. Not saved: it is rebuilt from the wave state.
	 */
	private @Nullable ServerBossEvent waveBar;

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
			if (powered) {
				WardCoreDebug.log("Ward Core {} powered on ({} of fuel)", WardCoreDebug.describe(pos),
						formatTime(core.fuelTicks));
			} else {
				WardCoreDebug.log("Ward Core {} powered off: {}", WardCoreDebug.describe(pos),
						core.fuelTicks > 0 ? "no sky access (waves paused)" : "out of fuel");
			}
			level.setBlock(pos, state.setValue(WardCoreBlock.POWERED, powered), Block.UPDATE_ALL);
		}

		if (core.unloggedFuelItems > 0 && level.getGameTime() - core.lastFuelTime >= FUEL_LOG_QUIET_TICKS) {
			WardCoreDebug.log("Ward Core {} fueled with {} item(s): {} of fuel", WardCoreDebug.describe(pos),
					core.unloggedFuelItems, formatTime(core.fuelTicks));
			core.unloggedFuelItems = 0;
		}

		if (powered && core.tickCounter % ATTRACT_INTERVAL == 0) {
			attractMonsters(level, pos);
		}

		if (powered) {
			core.tickWaves(level, pos);
		} else if (core.fuelTicks <= 0) {
			core.resetWaves();
		}

		if (core.tickCounter % WAVE_BAR_INTERVAL == 0 && level instanceof ServerLevel serverLevel) {
			core.updateWaveBar(serverLevel, pos, powered);
		}
	}

	/**
	 * Shows the run to players nearby as a boss bar: "Wave X" (or the first wave to come) with the time to
	 * the next wave, the bar running down as it nears. While the core is out of the sky the countdown is
	 * paused, and the bar says so. Gone once the run ends.
	 */
	private void updateWaveBar(ServerLevel level, BlockPos pos, boolean powered) {
		if (waveCooldown < 0) {
			clearWaveBar();
			return;
		}
		ServerBossEvent bar = waveBar;
		if (bar == null) {
			bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.RED,
					BossEvent.BossBarOverlay.PROGRESS);
			waveBar = bar;
		}
		String time = formatTime(waveCooldown);
		Component name;
		if (!powered) {
			name = wave == 0
					? Component.translatable("block.basedefense.ward_core.wave_bar.first_paused")
					: Component.translatable("block.basedefense.ward_core.wave_bar.paused", wave);
		} else {
			name = wave == 0
					? Component.translatable("block.basedefense.ward_core.wave_bar.first", time)
					: Component.translatable("block.basedefense.ward_core.wave_bar.next", wave, time);
		}
		bar.setName(name);
		bar.setColor(powered ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
		int length = Math.max(waveCooldown, wave == 0 ? WardCoreDebug.firstWaveDelay() : WardCoreDebug.waveInterval());
		bar.setProgress(Math.clamp((float) waveCooldown / Math.max(1, length), 0.0F, 1.0F));

		double rangeSqr = WAVE_BAR_RANGE * WAVE_BAR_RANGE;
		double x = pos.getX() + 0.5;
		double z = pos.getZ() + 0.5;
		for (ServerPlayer player : level.players()) {
			double dx = player.getX() - x;
			double dz = player.getZ() - z;
			if (dx * dx + dz * dz <= rangeSqr) {
				bar.addPlayer(player);
			} else {
				bar.removePlayer(player);
			}
		}
		// Players who left this dimension (or the game) since the last update.
		for (ServerPlayer player : List.copyOf(bar.getPlayers())) {
			if (player.level() != level || player.isRemoved()) {
				bar.removePlayer(player);
			}
		}
	}

	private void clearWaveBar() {
		ServerBossEvent bar = waveBar;
		if (bar != null) {
			bar.removeAllPlayers();
			waveBar = null;
		}
	}

	@Override
	public void setRemoved() {
		super.setRemoved();
		// Broken, or its chunk unloaded: take the bar down (it comes back when the core next ticks).
		clearWaveBar();
	}

	/** Counts down to the next wave and spawns it. Paused (not reset) while the core has fuel but no sky. */
	private void tickWaves(Level level, BlockPos pos) {
		if (waveCooldown < 0) {
			waveCooldown = WardCoreDebug.firstWaveDelay();
			WardCoreDebug.log("Ward Core {} run started: first wave in {}s", WardCoreDebug.describe(pos),
					waveCooldown / 20);
		} else if (WardCoreDebug.enabled() && waveCooldown > WardCoreDebug.WAVE_INTERVAL) {
			// Debug mode switched on mid-countdown: don't sit out the rest of the normal timer.
			waveCooldown = WardCoreDebug.WAVE_INTERVAL;
		}
		if (--waveCooldown <= 0 && level instanceof ServerLevel serverLevel) {
			wave++;
			WardCoreWaves.spawnWave(serverLevel, pos, wave);
			waveCooldown = WardCoreDebug.waveInterval();
			WardCoreDebug.log("Ward Core {} next wave ({}) in {}s", WardCoreDebug.describe(pos), wave + 1,
					waveCooldown / 20);
		}
		setChanged();
	}

	/** Out of fuel or struck: the next run starts over from wave 1. */
	private void resetWaves() {
		if (wave != 0 || waveCooldown != -1) {
			WardCoreDebug.log("Ward Core {} run reset after {} wave(s); next run starts at wave 1",
					WardCoreDebug.describe(worldPosition), wave);
			wave = 0;
			waveCooldown = -1;
			setChanged();
		}
		clearWaveBar();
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
		Level level = this.level;
		if (level == null || level.isClientSide()) {
			return;
		}
		if (fuelTicks > 0) {
			WardCoreDebug.log("Ward Core {} knocked out at wave {}: {} of fuel lost",
					WardCoreDebug.describe(worldPosition), wave, formatTime(fuelTicks));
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
			// Logged by serverTick once the player stops adding fuel, so holding right-click gives one line.
			unloggedFuelItems += accepted;
			if (level != null) {
				lastFuelTime = level.getGameTime();
			}
		}
		return accepted;
	}

	/** {@code ticks} as a clock, rounded up to the second: {@code 0:09}, {@code 4:59}, {@code 1:02:30}. */
	public static String formatTime(int ticks) {
		int total = (Math.max(0, ticks) + 19) / 20;
		int hours = total / 3600;
		int minutes = total / 60 % 60;
		int seconds = total % 60;
		return hours > 0
				? String.format("%d:%02d:%02d", hours, minutes, seconds)
				: String.format("%d:%02d", minutes, seconds);
	}

	public int getFuelTicks() {
		return fuelTicks;
	}

	public Component statusMessage() {
		String key;
		Level level = this.level;
		if (level == null || !hasSkyAccess(level, worldPosition)) {
			key = "block.basedefense.ward_core.status.no_sky";
		} else if (fuelTicks <= 0) {
			key = "block.basedefense.ward_core.status.no_fuel";
		} else {
			key = "block.basedefense.ward_core.status.powered";
		}
		return Component.translatable(key, formatTime(fuelTicks));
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
