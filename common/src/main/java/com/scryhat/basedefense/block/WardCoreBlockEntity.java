package com.scryhat.basedefense.block;

import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.entity.ai.WardCoreAttractGoal;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModTags;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public class WardCoreBlockEntity extends BlockEntity {
	/** Debug mode: fuel added within this many ticks of the last is logged as one line. */
	private static final int FUEL_LOG_QUIET_TICKS = 20;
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

	/** Waves the core still has fuel for; each one sent uses one up. */
	private int fuelWaves;
	private boolean hasSky;
	private int tickCounter;
	/**
	 * The number of the latest wave sent this run (0 before the first). Ominous fuel can start a run further
	 * on, so this is not always the count of waves sent: see {@link #wavesSent}.
	 */
	private int wave;
	/** Waves actually sent this run. */
	private int wavesSent;
	/**
	 * Ticks until the next wave (or, with no fuel left, until the run ends); -1 means no run is going.
	 */
	private int waveCooldown = -1;
	/**
	 * Rewards banked this run, paid out when the run ends or the player cashes out, and lost if the core is
	 * struck. Stacks are kept within their usual size.
	 */
	private final List<ItemStack> rewards = new ArrayList<>();
	/** Cashed out with fuel left: idle until fuel is added or it is started again. */
	private boolean stopped;
	/** Debug mode: fuel (in waves) added since the last fuel log line, and the game time of the latest. Not saved. */
	private int unloggedFuelWaves;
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

		// Running: has fuel for another wave, or is seeing out the last wave sent.
		boolean powered = core.hasSky && core.isRunning();

		if (state.getValue(WardCoreBlock.POWERED) != powered) {
			if (powered) {
				WardCoreDebug.log("Ward Core {} powered on (fuel for {} wave(s))", WardCoreDebug.describe(pos),
						core.fuelWaves);
			} else {
				WardCoreDebug.log("Ward Core {} powered off: {}", WardCoreDebug.describe(pos),
						core.isRunning() ? "no sky access (waves paused)" : "run over");
			}
			level.setBlock(pos, state.setValue(WardCoreBlock.POWERED, powered), Block.UPDATE_ALL);
		}

		if (core.unloggedFuelWaves > 0 && level.getGameTime() - core.lastFuelTime >= FUEL_LOG_QUIET_TICKS) {
			WardCoreDebug.log("Ward Core {} fueled for {} more wave(s): {} in all", WardCoreDebug.describe(pos),
					core.unloggedFuelWaves, core.fuelWaves);
			core.unloggedFuelWaves = 0;
		}

		if (powered && core.tickCounter % ATTRACT_INTERVAL == 0) {
			attractMonsters(level, pos);
		}

		if (powered) {
			core.tickWaves(level, pos);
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
		int lastWave = wave + fuelWaves;
		Component name;
		if (!powered) {
			name = wavesSent == 0
					? Component.translatable("block.basedefense.ward_core.wave_bar.first_paused", wave + 1, lastWave)
					: Component.translatable("block.basedefense.ward_core.wave_bar.paused", wave, lastWave);
		} else if (wavesSent == 0) {
			name = Component.translatable("block.basedefense.ward_core.wave_bar.first", wave + 1, lastWave, time);
		} else if (fuelWaves > 0) {
			name = Component.translatable("block.basedefense.ward_core.wave_bar.next", wave, lastWave, time);
		} else {
			name = Component.translatable("block.basedefense.ward_core.wave_bar.last", wave, lastWave, time);
		}
		bar.setName(name);
		bar.setColor(powered ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
		int length = Math.max(waveCooldown, wavesSent == 0 ? WardCoreDebug.firstWaveDelay() : WardCoreDebug.waveInterval());
		bar.setProgress(Math.clamp((float) waveCooldown / Math.max(1, length), 0.0F, 1.0F));

		double rangeSqr = WAVE_BAR_RANGE * WAVE_BAR_RANGE;
		double x = pos.getX() + 0.5;
		double z = pos.getZ() + 0.5;
		List<ServerPlayer> viewers = new ArrayList<>();
		for (ServerPlayer player : level.players()) {
			double dx = player.getX() - x;
			double dz = player.getZ() - z;
			if (dx * dx + dz * dz <= rangeSqr) {
				bar.addPlayer(player);
				viewers.add(player);
			} else {
				bar.removePlayer(player);
			}
		}
		WardCoreSidebar.update(level.getServer(), GlobalPos.of(level.dimension(), pos), viewers,
				Component.translatable("block.basedefense.ward_core.sidebar.title").withStyle(ChatFormatting.GOLD,
						ChatFormatting.BOLD),
				sidebarLines());
		// Players who left this dimension (or the game) since the last update.
		for (ServerPlayer player : List.copyOf(bar.getPlayers())) {
			if (player.level() != level || player.isRemoved()) {
				bar.removePlayer(player);
			}
		}
	}

	/**
	 * The sidebar's lines: each reward banked (alike items together, in the order first banked), then what
	 * is at stake and how to cash out.
	 */
	private List<Component> sidebarLines() {
		// Keyed by name, so e.g. enchanted books with different enchantments count as one line.
		Map<String, RewardTotal> totals = new LinkedHashMap<>();
		for (ItemStack stack : rewards) {
			totals.computeIfAbsent(stack.getHoverName().getString(), name -> new RewardTotal(stack.getStyledHoverName()))
					.count += stack.getCount();
		}
		List<Component> lines = new ArrayList<>();
		int footer = 3;
		int room = WardCoreSidebar.MAX_LINES - footer;
		if (totals.isEmpty()) {
			lines.add(Component.translatable("block.basedefense.ward_core.sidebar.empty").withStyle(ChatFormatting.GRAY,
					ChatFormatting.ITALIC));
		}
		int shown = 0;
		for (RewardTotal total : totals.values()) {
			if (shown == room - 1 && totals.size() > room) {
				lines.add(Component.translatable("block.basedefense.ward_core.sidebar.more", totals.size() - shown)
						.withStyle(ChatFormatting.GRAY));
				break;
			}
			lines.add(Component.translatable("block.basedefense.ward_core.sidebar.reward",
					Component.literal(Integer.toString(total.count)).withStyle(ChatFormatting.YELLOW), total.name));
			shown++;
		}
		lines.add(Component.empty());
		lines.add(Component.translatable("block.basedefense.ward_core.sidebar.at_stake").withStyle(ChatFormatting.RED));
		lines.add(Component.translatable("block.basedefense.ward_core.sidebar.cash_out").withStyle(ChatFormatting.GRAY));
		return lines;
	}

	/** How many of one reward the bank holds, for the sidebar. */
	private static final class RewardTotal {
		final Component name;
		int count;

		RewardTotal(Component name) {
			this.name = name;
		}
	}

	private void clearWaveBar() {
		ServerBossEvent bar = waveBar;
		if (bar != null) {
			bar.removeAllPlayers();
			waveBar = null;
		}
		if (level instanceof ServerLevel serverLevel) {
			WardCoreSidebar.clear(serverLevel.getServer(), GlobalPos.of(serverLevel.dimension(), worldPosition));
		}
	}

	@Override
	public void setRemoved() {
		super.setRemoved();
		// Broken, or its chunk unloaded: take the bar down (it comes back when the core next ticks).
		clearWaveBar();
	}

	/**
	 * Counts down to the next wave and sends it, using up one wave of fuel. With no fuel left, the last wave
	 * sent still runs its full interval, and the run ends when it is over: holding out against the last wave
	 * is part of the run. Paused (not reset) while the core has no sky.
	 */
	private void tickWaves(Level level, BlockPos pos) {
		if (waveCooldown < 0) {
			waveCooldown = WardCoreDebug.firstWaveDelay();
			wavesSent = 0;
			WardCoreDebug.log("Ward Core {} run started: wave {} in {}s, fuel for {}", WardCoreDebug.describe(pos),
					wave + 1, waveCooldown / 20, fuelWaves);
		} else if (WardCoreDebug.enabled() && waveCooldown > WardCoreDebug.WAVE_INTERVAL) {
			// Debug mode switched on mid-countdown: don't sit out the rest of the normal timer.
			waveCooldown = WardCoreDebug.WAVE_INTERVAL;
		}
		setChanged();
		if (--waveCooldown > 0 || !(level instanceof ServerLevel serverLevel)) {
			return;
		}
		if (wavesSent > 0) {
			onWaveSurvived(serverLevel, pos, wave);
		}
		if (fuelWaves <= 0) {
			completeRun(serverLevel, pos);
			return;
		}
		fuelWaves--;
		wave++;
		wavesSent++;
		WardCoreWaves.spawnWave(serverLevel, pos, wave);
		waveCooldown = WardCoreDebug.waveInterval();
		WardCoreDebug.log("Ward Core {} {} in {}s", WardCoreDebug.describe(pos),
				fuelWaves > 0 ? "next wave (" + (wave + 1) + ")" : "run ends", waveCooldown / 20);
	}

	/**
	 * The core held out through all of wave {@code survived}'s interval: every reward loot table for that
	 * wave is rolled into the bank.
	 */
	private void onWaveSurvived(ServerLevel level, BlockPos pos, int survived) {
		LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
				.create(LootContextParamSets.CHEST);
		List<ItemStack> gained = new ArrayList<>();
		for (WaveSettings.RewardEntry entry : WaveSettings.get().rewards()) {
			if (entry.appliesTo(survived)) {
				level.getServer().reloadableRegistries().getLootTable(entry.lootTable()).getRandomItems(params, gained::add);
			}
		}
		gained.forEach(this::bank);
		setChanged();
		if (!gained.isEmpty()) {
			level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 2.0F, 1.0F);
			level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 10,
					0.4, 0.3, 0.4, 0.0);
		}
		WardCoreDebug.log("Ward Core {} held out through wave {}: banked {}", WardCoreDebug.describe(pos), survived,
				gained.stream().map(stack -> stack.getCount() + " " + stack.getHoverName().getString()).toList());
	}

	/** Adds {@code stack} to the bank, topping up stacks of the same item first. */
	private void bank(ItemStack stack) {
		for (ItemStack held : rewards) {
			if (stack.isEmpty()) {
				return;
			}
			if (ItemStack.isSameItemSameComponents(held, stack) && held.getCount() < held.getMaxStackSize()) {
				int moved = Math.min(stack.getCount(), held.getMaxStackSize() - held.getCount());
				held.grow(moved);
				stack.shrink(moved);
			}
		}
		if (!stack.isEmpty()) {
			rewards.add(stack.copy());
		}
	}

	/** Drops the bank on top of the core and empties it. */
	private void payOut(Level level, BlockPos pos) {
		for (ItemStack stack : rewards) {
			Block.popResourceFromFace(level, pos, Direction.UP, stack.copy());
		}
		rewards.clear();
		setChanged();
	}

	/** The fuel ran out and the core held out through the last wave: the bank is paid out. */
	private void completeRun(ServerLevel level, BlockPos pos) {
		WardCoreDebug.log("Ward Core {} run complete after wave {}: paying out {} stack(s)",
				WardCoreDebug.describe(pos), wave, rewards.size());
		level.playSound(null, pos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.BLOCKS, 1.0F, 1.0F);
		payOut(level, pos);
		resetWaves();
	}

	/**
	 * Stops the run early and pays out the bank; fuel not yet used stays, and the core sits idle until
	 * {@link #start started} again. Returns false if no run was going.
	 */
	public boolean cashOut() {
		Level level = this.level;
		if (level == null || waveCooldown < 0) {
			return false;
		}
		WardCoreDebug.log("Ward Core {} cashed out at wave {}: paying out {} stack(s), fuel for {} wave(s) kept",
				WardCoreDebug.describe(worldPosition), wave, rewards.size(), fuelWaves);
		level.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1.0F, 1.0F);
		payOut(level, worldPosition);
		resetWaves();
		stopped = fuelWaves > 0;
		setChanged();
		return true;
	}

	/** Starts a core that was cashed out with fuel left. Returns false if it wasn't stopped. */
	public boolean start() {
		if (!stopped || fuelWaves <= 0) {
			return false;
		}
		stopped = false;
		setChanged();
		return true;
	}

	/** True while a run is going or the core has fuel to start one (unless it was cashed out and left idle). */
	public boolean isRunning() {
		return !stopped && (fuelWaves > 0 || waveCooldown >= 0);
	}

	/** What the core has banked this run (read-only). */
	public List<ItemStack> getRewards() {
		return Collections.unmodifiableList(rewards);
	}

	public boolean isStopped() {
		return stopped && fuelWaves > 0;
	}

	/** Broken or replaced: whatever is banked drops, as if cashed out. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		Level level = this.level;
		if (level != null && !level.isClientSide() && !rewards.isEmpty()) {
			for (ItemStack stack : rewards) {
				Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack.copy());
			}
			rewards.clear();
		}
	}

	/** Run over (completed, or struck): the next run starts over from wave 1. */
	private void resetWaves() {
		if (wave != 0 || waveCooldown != -1) {
			WardCoreDebug.log("Ward Core {} run reset after wave {}; next run starts at wave 1",
					WardCoreDebug.describe(worldPosition), wave);
			wave = 0;
			wavesSent = 0;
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
		if (isRunning()) {
			WardCoreDebug.log("Ward Core {} knocked out at wave {}: fuel for {} wave(s) and {} banked stack(s) lost",
					WardCoreDebug.describe(worldPosition), wave, fuelWaves, rewards.size());
		}
		fuelWaves = 0;
		rewards.clear();
		stopped = false;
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

	/**
	 * Adds up to {@code items} items of {@code fuel} and returns how many were taken: only whole items, as many
	 * as fit under the fuel cap. Fuel that starts later added while no run is going makes the run start there.
	 */
	public int addFuel(WaveSettings.FuelEntry fuel, int items) {
		int room = (WaveSettings.get().maxFuelWaves() - fuelWaves) / fuel.waves();
		int accepted = Math.max(0, Math.min(items, room));
		if (accepted > 0) {
			fuelWaves += accepted * fuel.waves();
			stopped = false;
			if (waveCooldown < 0 && wave < fuel.startWave() - 1) {
				wave = fuel.startWave() - 1;
			}
			setChanged();
			// Logged by serverTick once the player stops adding fuel, so holding right-click gives one line.
			unloggedFuelWaves += accepted * fuel.waves();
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

	/** The latest wave sent this run (0 before the first). */
	public int getWave() {
		return wave;
	}

	public int getFuelWaves() {
		return fuelWaves;
	}

	/** "1 wave of fuel" / "N waves of fuel". */
	public static Component fuelText(int waves) {
		return waves == 1
				? Component.translatable("block.basedefense.ward_core.fuel.one")
				: Component.translatable("block.basedefense.ward_core.fuel.many", waves);
	}

	public Component statusMessage() {
		Level level = this.level;
		if (isStopped()) {
			return Component.translatable("block.basedefense.ward_core.status.stopped", fuelText(fuelWaves));
		}
		if (!isRunning()) {
			return Component.translatable("block.basedefense.ward_core.status.no_fuel");
		}
		if (level == null || !hasSkyAccess(level, worldPosition)) {
			return Component.translatable("block.basedefense.ward_core.status.no_sky", fuelText(fuelWaves));
		}
		return Component.translatable("block.basedefense.ward_core.status.powered", fuelText(fuelWaves));
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		fuelWaves = Math.max(0, input.getIntOr("fuel_waves", 0));
		wave = Math.max(0, input.getIntOr("wave", 0));
		wavesSent = Math.max(0, input.getIntOr("waves_sent", 0));
		stopped = input.getBooleanOr("stopped", false);
		rewards.clear();
		input.read("rewards", ItemStack.CODEC.listOf()).ifPresent(rewards::addAll);
		waveCooldown = Math.max(-1, input.getIntOr("wave_cooldown", -1));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("fuel_waves", fuelWaves);
		output.putInt("wave", wave);
		output.putInt("waves_sent", wavesSent);
		output.putBoolean("stopped", stopped);
		if (!rewards.isEmpty()) {
			output.store("rewards", ItemStack.CODEC.listOf(), List.copyOf(rewards));
		}
		output.putInt("wave_cooldown", waveCooldown);
	}
}
