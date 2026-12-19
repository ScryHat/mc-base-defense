package com.scryhat.basedefense.mixin;

import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractSkeleton.class)
public interface AbstractSkeletonInvoker {
	/** The arrow this kind of skeleton shoots (a stray's slows, a bogged's poisons). */
	@Invoker("getArrow")
	AbstractArrow basedefense$getArrow(ItemStack projectile, float power, ItemStack weapon);
}
