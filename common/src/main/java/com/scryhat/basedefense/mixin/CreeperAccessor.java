package com.scryhat.basedefense.mixin;

import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Creeper.class)
public interface CreeperAccessor {
	/** The creeper's blast radius before a charged creeper's doubling (3 unless its data says otherwise). */
	@Accessor("explosionRadius")
	int basedefense$getExplosionRadius();
}
