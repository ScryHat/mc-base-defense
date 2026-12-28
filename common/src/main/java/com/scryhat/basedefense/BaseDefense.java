package com.scryhat.basedefense;

import com.mojang.brigadier.CommandDispatcher;
import com.scryhat.basedefense.block.WardCoreSidebar;
import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.TestForts;
import com.scryhat.basedefense.debug.TestLayouts;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.registry.ModAttachments;
import java.util.UUID;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The loader-neutral half of the mod. The Fabric and NeoForge entrypoints set up the
 * {@link com.scryhat.basedefense.platform.Platform}, call {@link #init}, register the blocks
 * ({@link com.scryhat.basedefense.registry.ModBlocks}, {@link com.scryhat.basedefense.registry.ModBlockEntities})
 * when their loader allows it, and route their loader's events to the hooks below.
 */
public final class BaseDefense {
	public static final String MOD_ID = "basedefense";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private BaseDefense() {
	}

	/** Runs while the mod is being constructed, once the platform is set. */
	public static void init() {
		ModAttachments.init();
		LOGGER.info("Base Defense loaded{}", WardCoreDebug.enabled() ? " (debug mode on)" : "");
	}

	/** The datapack reload listener that reads {@code waves.json}, registered under {@link #WAVE_SETTINGS_LISTENER}. */
	public static ResourceManagerReloadListener waveSettingsListener() {
		return WaveSettings.reloadListener();
	}

	public static final Identifier WAVE_SETTINGS_LISTENER = id("wave_settings");

	/** Registers the {@code /basedefense} commands. */
	public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext buildContext) {
		WardCoreDebug.registerCommand(dispatcher);
		TestLayouts.registerCommand(dispatcher, buildContext);
		TestForts.registerCommand(dispatcher);
	}

	/** A player left the server: the Ward Core sidebar is sent per player, so forget what they were shown. */
	public static void onPlayerDisconnect(UUID player) {
		WardCoreSidebar.forget(player);
	}

	public static void onServerStopped() {
		WardCoreSidebar.forgetAll();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
