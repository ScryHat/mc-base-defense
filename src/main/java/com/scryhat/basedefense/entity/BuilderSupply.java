package com.scryhat.basedefense.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.scryhat.basedefense.registry.ModAttachments;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The planks and ladders a builder (a wave pillager) carries to bridge gaps and climb walls with. Kept on
 * the mob ({@link ModAttachments#BUILDER_SUPPLY}), so it survives the world being saved and loaded. A mob
 * without one (e.g. a pillager that wandered in rather than coming with a wave) has nothing to build with.
 *
 * <p>The mob shows what it is building with in its off hand; that item is only for show and never drops.
 */
public record BuilderSupply(int planks, int ladders) {
	public static final int STARTING_PLANKS = 32;
	public static final int STARTING_LADDERS = 32;
	public static final BuilderSupply EMPTY = new BuilderSupply(0, 0);

	public static final Codec<BuilderSupply> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("planks").forGetter(BuilderSupply::planks),
			Codec.INT.fieldOf("ladders").forGetter(BuilderSupply::ladders)
	).apply(instance, BuilderSupply::new));

	/** Hands {@code mob} a builder's starting supply. */
	public static void equip(Mob mob) {
		mob.setAttached(ModAttachments.BUILDER_SUPPLY, new BuilderSupply(STARTING_PLANKS, STARTING_LADDERS));
		show(mob, Items.OAK_PLANKS);
	}

	/** What {@code mob} has left to build with. */
	public static BuilderSupply of(Mob mob) {
		return mob.getAttachedOrElse(ModAttachments.BUILDER_SUPPLY, EMPTY);
	}

	/** How many of {@code item} (oak planks or ladders) {@code mob} has left. */
	public static int count(Mob mob, Item item) {
		BuilderSupply supply = of(mob);
		return item == Items.LADDER ? supply.ladders : item == Items.OAK_PLANKS ? supply.planks : 0;
	}

	/** Uses up one of {@code item}, and shows what the mob still has. */
	public static void use(Mob mob, Item item) {
		BuilderSupply supply = of(mob);
		BuilderSupply left = item == Items.LADDER
				? new BuilderSupply(supply.planks, Math.max(0, supply.ladders - 1))
				: new BuilderSupply(Math.max(0, supply.planks - 1), supply.ladders);
		mob.setAttached(ModAttachments.BUILDER_SUPPLY, left);
		show(mob, item);
	}

	/** Puts {@code preferred} in the mob's off hand if it has any left, else whatever else it has, else nothing. */
	public static void show(Mob mob, Item preferred) {
		if (!mob.hasAttached(ModAttachments.BUILDER_SUPPLY)) {
			return;
		}
		Item other = preferred == Items.LADDER ? Items.OAK_PLANKS : Items.LADDER;
		Item shown = count(mob, preferred) > 0 ? preferred : count(mob, other) > 0 ? other : null;
		ItemStack held = mob.getItemBySlot(EquipmentSlot.OFFHAND);
		if (shown == null ? held.isEmpty() : held.is(shown)) {
			return;
		}
		mob.setItemSlot(EquipmentSlot.OFFHAND, shown == null ? ItemStack.EMPTY : new ItemStack(shown));
		mob.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
	}
}
