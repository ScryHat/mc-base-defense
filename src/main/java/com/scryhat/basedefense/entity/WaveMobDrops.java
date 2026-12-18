package com.scryhat.basedefense.entity;

import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.registry.ModAttachments;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * What a Ward Core wave mob drops on top of its usual loot when it dies: extra experience that grows with
 * its wave ({@link WaveSettings#bonusXp}), and the {@code mob_drops} loot tables for its wave (emeralds,
 * by default, from wave 5).
 *
 * <p>Paid however the mob dies, so traps and moats earn it as well as swords.
 */
public final class WaveMobDrops {
	private WaveMobDrops() {
	}

	public static void onDeath(LivingEntity entity, DamageSource source) {
		Integer wave = entity.getAttached(ModAttachments.WAVE);
		if (wave == null || !(entity.level() instanceof ServerLevel level)) {
			return;
		}
		WaveSettings settings = WaveSettings.get();
		int xp = settings.bonusXp(wave);
		if (xp > 0) {
			ExperienceOrb.award(level, entity.position(), xp);
		}
		LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, entity.position())
				.create(LootContextParamSets.CHEST);
		List<ItemStack> drops = new ArrayList<>();
		for (WaveSettings.RewardEntry entry : settings.mobDrops()) {
			if (entry.appliesTo(wave)) {
				level.getServer().reloadableRegistries().getLootTable(entry.lootTable()).getRandomItems(params, drops::add);
			}
		}
		drops.forEach(stack -> entity.spawnAtLocation(level, stack));
		if (!drops.isEmpty()) {
			WardCoreDebug.log("{} (wave {}) died: {} bonus xp, dropped {}", WardCoreDebug.describe(entity), wave, xp,
					drops.stream().map(stack -> stack.getCount() + " " + stack.getHoverName().getString()).toList());
		}
	}
}
