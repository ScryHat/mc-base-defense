package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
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
	/**
	 * Blocks endermen lured by a Ward Core will never lift out of their way. Endermen ignore
	 * {@link #WARD_CORE_MOB_PROOF}, so they are the counter to walls no other mob can get through; this
	 * ships empty. Defined in data/basedefense/tags/block/ward_core_enderman_proof.json.
	 */
	public static final TagKey<Block> WARD_CORE_ENDERMAN_PROOF = TagKey.create(Registries.BLOCK, BaseDefense.id("ward_core_enderman_proof"));

	/**
	 * Hostile mobs a Ward Core never calls (e.g. magma cubes). Add a mob here to stop it being lured.
	 * Defined in data/basedefense/tags/entity_type/ward_core_ignored.json.
	 */
	public static final TagKey<EntityType<?>> WARD_CORE_IGNORED = TagKey.create(Registries.ENTITY_TYPE, BaseDefense.id("ward_core_ignored"));

	private ModTags() {
	}
}
