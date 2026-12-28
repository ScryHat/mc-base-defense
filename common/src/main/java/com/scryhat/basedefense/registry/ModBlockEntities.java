package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.block.WardCoreBlockEntity;
import com.scryhat.basedefense.platform.Platform;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class ModBlockEntities {
	/** Set by {@link #register}, before use; JDT cannot see that, hence "null". */
	@SuppressWarnings("null")
	public static BlockEntityType<WardCoreBlockEntity> WARD_CORE;

	private ModBlockEntities() {
	}

	/**
	 * Registers the block entity types, after {@link ModBlocks#registerBlocks}. Fabric calls this at startup,
	 * NeoForge while the block entity type registry is open for registration.
	 */
	public static void register() {
		WARD_CORE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, BaseDefense.id("ward_core"),
				Platform.get().blockEntityType(WardCoreBlockEntity::new, ModBlocks.WARD_CORE));
	}
}
