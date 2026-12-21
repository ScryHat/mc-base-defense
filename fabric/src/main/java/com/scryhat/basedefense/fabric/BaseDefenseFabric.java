package com.scryhat.basedefense.fabric;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.entity.WaveMobDrops;
import com.scryhat.basedefense.platform.Platform;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModBlocks;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;

/** Fabric entrypoint: wires the common mod into Fabric API's events. */
public final class BaseDefenseFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		Platform.set(new FabricPlatform());
		BaseDefense.init();

		// Fabric's registries stay open through mod initialization, so everything registers right away.
		ModBlocks.registerBlocks();
		ModBlocks.registerItems();
		ModBlockEntities.register();

		ResourceLoader.get(PackType.SERVER_DATA).registerReloadListener(BaseDefense.WAVE_SETTINGS_LISTENER,
				BaseDefense.waveSettingsListener());

		ServerPlayConnectionEvents.DISCONNECT.register(
				(handler, server) -> BaseDefense.onPlayerDisconnect(handler.getPlayer().getUUID()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> BaseDefense.onServerStopped());

		ServerLivingEntityEvents.AFTER_DEATH.register(WaveMobDrops::onDeath);

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
				.register(output -> output.insertAfter(Blocks.BEACON, ModBlocks.WARD_CORE));

		CommandRegistrationCallback.EVENT.register(
				(dispatcher, registryAccess, environment) -> BaseDefense.registerCommands(dispatcher, registryAccess));
	}
}
