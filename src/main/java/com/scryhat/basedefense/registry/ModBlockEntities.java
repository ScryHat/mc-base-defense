package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.block.WardCoreBlockEntity;
import java.util.Set;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class ModBlockEntities {
	public static final BlockEntityType<WardCoreBlockEntity> WARD_CORE = Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE, BaseDefense.id("ward_core"),
			new BlockEntityType<>(WardCoreBlockEntity::new, Set.of(ModBlocks.WARD_CORE)));

	private ModBlockEntities() {
	}

	public static void init() {
	}
}
