package com.scryhat.basedefense.debug;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.config.WaveSettings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Debug mode for testing Ward Core waves.
 *
 * <p>While it is on, every Ward Core event (power, fuel, waves, lured mobs, digging, endermen moving blocks,
 * strikes on the core) is written to the log with a {@code [debug]} prefix, and the wave timers are cut
 * short: the first wave comes as soon as a core powers up, the rest every {@link #WAVE_INTERVAL} ticks.
 * The timers in {@code waves.json} are left as they are and apply again once debug mode is off.
 *
 * <p>On by default in a development run ({@code runClient} / {@code runServer}), off otherwise. Toggled with
 * {@code /basedefense debug on|off}; not saved, so a restart goes back to the default.
 */
public final class WardCoreDebug {
	/** Ticks from a core powering up to its first wave, in debug mode: next tick. */
	public static final int FIRST_WAVE_DELAY = 1;
	/** Ticks between waves in debug mode (15 seconds). */
	public static final int WAVE_INTERVAL = 15 * 20;

	private static volatile boolean enabled = FabricLoader.getInstance().isDevelopmentEnvironment();

	private WardCoreDebug() {
	}

	public static boolean enabled() {
		return enabled;
	}

	public static int firstWaveDelay() {
		return enabled ? FIRST_WAVE_DELAY : WaveSettings.get().firstWaveDelay();
	}

	public static int waveInterval() {
		return enabled ? WAVE_INTERVAL : WaveSettings.get().waveInterval();
	}

	/** Writes {@code message} (slf4j {@code {}} placeholders) to the log, only in debug mode. */
	public static void log(String message, Object... args) {
		if (enabled) {
			BaseDefense.LOGGER.info("[debug] " + message, args);
		}
	}

	/** {@code minecraft:zombie#123 @ 4, 64, -10}. */
	public static String describe(Entity entity) {
		return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()) + "#" + entity.getId() + " @ "
				+ entity.blockPosition().toShortString();
	}

	/** {@code minecraft:stone @ 4, 64, -10}. */
	public static String describe(BlockState state, BlockPos pos) {
		return BuiltInRegistries.BLOCK.getKey(state.getBlock()) + " @ " + pos.toShortString();
	}

	public static String describe(BlockPos pos) {
		return pos.toShortString();
	}

	/** {@code /basedefense debug [on|off]}: shows or sets debug mode. Needs cheat (game master) permission. */
	public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal(BaseDefense.MOD_ID)
				.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
				.then(Commands.literal("debug")
						.executes(WardCoreDebug::report)
						.then(Commands.literal("on").executes(context -> set(context, true)))
						.then(Commands.literal("off").executes(context -> set(context, false)))));
	}

	private static int set(CommandContext<CommandSourceStack> context, boolean on) {
		enabled = on;
		BaseDefense.LOGGER.info("[debug] Debug mode {}", on ? "on" : "off");
		return report(context);
	}

	private static int report(CommandContext<CommandSourceStack> context) {
		String text = enabled
				? "Base Defense debug mode is on: Ward Core events are logged, first wave right away, then every "
						+ WAVE_INTERVAL / 20 + "s"
				: "Base Defense debug mode is off";
		context.getSource().sendSuccess(() -> Component.literal(text), true);
		return enabled ? 1 : 0;
	}
}
