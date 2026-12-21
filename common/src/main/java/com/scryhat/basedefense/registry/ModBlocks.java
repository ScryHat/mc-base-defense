package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.block.WardCoreBlock;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/**
 * The mod's blocks and their items. Fabric registers them at startup, NeoForge while each registry is open
 * for registration (blocks before items), so the fields are set by {@link #registerBlocks} and
 * {@link #registerItems} rather than at class load.
 */
public final class ModBlocks {
	// Set before use by the register methods; JDT cannot see that, hence "null".
	@SuppressWarnings("null")
	public static Block WARD_CORE;
	@SuppressWarnings("null")
	public static Item WARD_CORE_ITEM;

	private ModBlocks() {
	}

	public static void registerBlocks() {
		WARD_CORE = registerBlock("ward_core", new WardCoreBlock(properties("ward_core")
				.mapColor(MapColor.COLOR_CYAN)
				// Mines like stone, but resists explosions like obsidian, so creepers that blow up at the
				// core only knock it out.
				.strength(3.0F, 1200.0F)
				.lightLevel(state -> state.getValue(WardCoreBlock.POWERED) ? 12 : 0)));
	}

	public static void registerItems() {
		WARD_CORE_ITEM = registerBlockItem("ward_core", WARD_CORE);
	}

	private static ResourceKey<Block> blockKey(String name) {
		return ResourceKey.create(Registries.BLOCK, BaseDefense.id(name));
	}

	private static BlockBehaviour.Properties properties(String name) {
		return BlockBehaviour.Properties.of().setId(blockKey(name));
	}

	private static Block registerBlock(String name, Block block) {
		return Registry.register(BuiltInRegistries.BLOCK, blockKey(name), block);
	}

	private static Item registerBlockItem(String name, Block block) {
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, BaseDefense.id(name));
		return Registry.register(BuiltInRegistries.ITEM, itemKey,
				new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
	}
}
