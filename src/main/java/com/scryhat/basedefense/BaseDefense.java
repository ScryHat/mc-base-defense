package com.scryhat.basedefense;

import com.scryhat.basedefense.block.WardCoreSidebar;
import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.TestForts;
import com.scryhat.basedefense.debug.TestLayouts;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.entity.WaveMobDrops;
import com.scryhat.basedefense.registry.ModAttachments;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModBlocks;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;

import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BaseDefense implements ModInitializer {
	public static final String MOD_ID = "basedefense";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		ModBlocks.init();
		ModBlockEntities.init();
		ModAttachments.init();

		ResourceLoader.get(PackType.SERVER_DATA).registerReloadListener(id("wave_settings"), WaveSettings.reloadListener());

		// The Ward Core sidebar is sent per player; forget what a player was shown once their client is gone.
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> WardCoreSidebar.forget(handler.getPlayer().getUUID()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> WardCoreSidebar.forgetAll());

		ServerLivingEntityEvents.AFTER_DEATH.register(WaveMobDrops::onDeath);

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
				.register(output -> output.insertAfter(Blocks.BEACON, ModBlocks.WARD_CORE));

		CommandRegistrationCallback.EVENT.register(
				(dispatcher, registryAccess, environment) -> {
					WardCoreDebug.registerCommand(dispatcher);
					TestLayouts.registerCommand(dispatcher);
					TestForts.registerCommand(dispatcher);
				});

		LOGGER.info("Base Defense loaded{}", WardCoreDebug.enabled() ? " (debug mode on)" : "");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
