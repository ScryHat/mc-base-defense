package com.scryhat.basedefense.neoforge;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.entity.WaveMobDrops;
import com.scryhat.basedefense.platform.Platform;
import com.scryhat.basedefense.registry.ModBlockEntities;
import com.scryhat.basedefense.registry.ModBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** NeoForge entrypoint: wires the common mod into NeoForge's event buses. */
@Mod(BaseDefense.MOD_ID)
public final class BaseDefenseNeoForge {
	public BaseDefenseNeoForge(IEventBus modBus) {
		Platform.set(new NeoForgePlatform(modBus));
		BaseDefense.init();

		// NeoForge only opens a registry while its RegisterEvent runs; blocks come before items and block
		// entity types.
		modBus.addListener(RegisterEvent.class, event -> {
			if (event.getRegistryKey().equals(Registries.BLOCK)) {
				ModBlocks.registerBlocks();
			} else if (event.getRegistryKey().equals(Registries.ITEM)) {
				ModBlocks.registerItems();
			} else if (event.getRegistryKey().equals(Registries.BLOCK_ENTITY_TYPE)) {
				ModBlockEntities.register();
			}
		});

		modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
			if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
				event.insertAfter(new ItemStack(Items.BEACON), new ItemStack(ModBlocks.WARD_CORE_ITEM),
						CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
			}
		});

		IEventBus bus = NeoForge.EVENT_BUS;
		bus.addListener(AddServerReloadListenersEvent.class,
				event -> event.addListener(BaseDefense.WAVE_SETTINGS_LISTENER, BaseDefense.waveSettingsListener()));
		bus.addListener(RegisterCommandsEvent.class,
				event -> BaseDefense.registerCommands(event.getDispatcher(), event.getBuildContext()));
		bus.addListener(PlayerEvent.PlayerLoggedOutEvent.class,
				event -> BaseDefense.onPlayerDisconnect(event.getEntity().getUUID()));
		bus.addListener(ServerStoppedEvent.class, event -> BaseDefense.onServerStopped());
		// Last in line and only if nothing cancelled the death, to match Fabric's AFTER_DEATH.
		bus.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class,
				event -> WaveMobDrops.onDeath(event.getEntity(), event.getSource()));
	}
}
