package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

public final class ModTags {
	/** Items the Ward Core accepts as fuel. Defined in data/basedefense/tags/item/ward_core_fuel.json. */
	public static final TagKey<Item> WARD_CORE_FUEL = TagKey.create(Registries.ITEM, BaseDefense.id("ward_core_fuel"));
	/**
	 * Blocks mobs lured by a Ward Core will never dig through.
	 * Defined in data/basedefense/tags/block/ward_core_mob_proof.json.
	 */
	public static final TagKey<Block> WARD_CORE_MOB_PROOF = TagKey.create(Registries.BLOCK, BaseDefense.id("ward_core_mob_proof"));

	private ModTags() {
	}
}
