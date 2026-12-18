package com.scryhat.basedefense.gametest;

import com.scryhat.basedefense.block.WardCoreBlockEntity;
import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.registry.ModAttachments;
import com.scryhat.basedefense.registry.ModBlocks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Game tests for the Ward Core's fuel and reward bank, run by {@code ./gradlew runGametest}.
 *
 * <p>That run is a development environment, so debug mode is on: the first wave comes the tick after the
 * core powers up and the next one 15 seconds later. Wave mobs are cleared every tick so nothing strikes
 * the core unless a test means it to.
 */
public class WardCoreGameTests {
	/** Long enough for one full wave interval and a little over. */
	private static final int RUN_TICKS = WardCoreDebug.WAVE_INTERVAL + 100;
	private static final BlockPos CORE = new BlockPos(3, 1, 3);

	/** Every reward table in the settings exists, and the milestones give enchanted books. */
	@GameTest
	public void rewardTablesRoll(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		LootParams params = new LootParams.Builder(level)
				.withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(helper.absolutePos(CORE)))
				.create(LootContextParamSets.CHEST);
		for (WaveSettings.RewardEntry entry : WaveSettings.get().rewards()) {
			LootTable table = level.getServer().reloadableRegistries().getLootTable(entry.lootTable());
			helper.assertTrue(table != LootTable.EMPTY, "missing reward table " + entry.lootTable().identifier());
			for (int roll = 0; roll < 20; roll++) {
				List<ItemStack> items = table.getRandomItems(params);
				helper.assertFalse(items.isEmpty(), entry.lootTable().identifier() + " rolled nothing");
				if (entry.lootTable().identifier().getPath().startsWith("ward_core/milestone")) {
					helper.assertTrue(items.stream().anyMatch(stack -> stack.is(Items.ENCHANTED_BOOK)),
							entry.lootTable().identifier() + " gave no enchanted book: " + items);
				}
			}
		}
		helper.succeed();
	}

	/** One wave of fuel: the core sends wave 1, holds out through it, and pays the bank out on top of itself. */
	@GameTest(maxTicks = RUN_TICKS, skyAccess = true)
	public void fullRunPaysOut(GameTestHelper helper) {
		WardCoreBlockEntity core = placeCore(helper, Items.REDSTONE, 1);
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertFalse(core.isRunning(), "run still going"))
				.thenExecute(() -> {
					helper.assertTrue(core.getRewards().isEmpty(), "bank not emptied");
					helper.assertTrue(itemsNear(helper) > 0, "nothing paid out");
					helper.assertValueEqual(core.getFuelWaves(), 0, "fuel left");
				})
				.thenSucceed();
	}

	/** A strike after a wave has banked rewards loses them along with the fuel; nothing drops. */
	@GameTest(maxTicks = RUN_TICKS, skyAccess = true)
	public void strikeLosesBank(GameTestHelper helper) {
		WardCoreBlockEntity core = placeCore(helper, Items.AMETHYST_SHARD, 1);
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertFalse(core.getRewards().isEmpty(), "nothing banked yet"))
				.thenExecute(core::onStruck)
				.thenExecute(() -> {
					helper.assertTrue(core.getRewards().isEmpty(), "bank survived the strike");
					helper.assertFalse(core.isRunning(), "still running after the strike");
					helper.assertValueEqual(core.getFuelWaves(), 0, "fuel left after the strike");
					helper.assertValueEqual(itemsNear(helper), 0, "items dropped on a strike");
				})
				.thenSucceed();
	}

	/** Cashing out pays the bank out, keeps unused fuel and leaves the core idle until started again. */
	@GameTest(maxTicks = RUN_TICKS, skyAccess = true)
	public void cashOutKeepsFuel(GameTestHelper helper) {
		WardCoreBlockEntity core = placeCore(helper, Items.EMERALD, 1);
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertFalse(core.getRewards().isEmpty(), "nothing banked yet"))
				.thenExecute(() -> {
					// Wave 1 has been held out through and wave 2 sent: 5 - 2 waves of fuel left.
					helper.assertTrue(core.cashOut(), "cash out refused");
					helper.assertTrue(core.getRewards().isEmpty(), "bank not emptied");
					helper.assertTrue(itemsNear(helper) > 0, "nothing paid out");
					helper.assertValueEqual(core.getFuelWaves(), 3, "fuel left after cashing out");
					helper.assertTrue(core.isStopped(), "not stopped");
					helper.assertFalse(core.isRunning(), "still running after cashing out");
				})
				.thenIdle(5)
				.thenExecute(() -> helper.assertFalse(core.isPowered(), "powered while stopped"))
				.thenExecute(() -> helper.assertTrue(core.start(), "start refused"))
				.thenExecute(() -> helper.assertTrue(core.isRunning(), "not running after start"))
				.thenSucceed();
	}

	/** An ominous bottle in an idle core starts the run at wave 5. */
	@GameTest(skyAccess = true)
	public void ominousFuelSkipsAhead(GameTestHelper helper) {
		WardCoreBlockEntity core = placeCore(helper, Items.OMINOUS_BOTTLE, 1);
		helper.assertValueEqual(core.getFuelWaves(), 10, "fuel from one ominous bottle");
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertValueEqual(core.getWave(), 5, "first wave sent"))
				.thenSucceed();
	}

	/** A wave 20 mob drops its bonus experience when it dies; an untagged one doesn't. */
	@GameTest
	public void waveMobsDropBonusXp(GameTestHelper helper) {
		Zombie waveMob = helper.spawn(EntityTypes.ZOMBIE, new BlockPos(1, 1, 1));
		waveMob.setAttached(ModAttachments.WAVE, 20);
		Zombie plainMob = helper.spawn(EntityTypes.ZOMBIE, new BlockPos(6, 1, 6));
		waveMob.kill(helper.getLevel());
		plainMob.kill(helper.getLevel());
		helper.assertValueEqual(xpNear(helper, new BlockPos(1, 1, 1)), WaveSettings.get().bonusXp(20), "bonus xp");
		helper.assertValueEqual(xpNear(helper, new BlockPos(6, 1, 6)), 0, "xp from an untagged mob");
		for (WaveSettings.RewardEntry entry : WaveSettings.get().mobDrops()) {
			helper.assertTrue(helper.getLevel().getServer().reloadableRegistries().getLootTable(entry.lootTable())
					!= LootTable.EMPTY, "missing mob drop table " + entry.lootTable().identifier());
		}
		helper.succeed();
	}

	private static int xpNear(GameTestHelper helper, BlockPos relative) {
		return helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, new AABB(helper.absolutePos(relative)).inflate(2))
				.stream().mapToInt(ExperienceOrb::getValue).sum();
	}

	/** Places a core, fuels it with {@code count} of {@code fuel}, and clears wave mobs every tick. */
	private static WardCoreBlockEntity placeCore(GameTestHelper helper, Item fuel, int count) {
		helper.setBlock(CORE, ModBlocks.WARD_CORE);
		BlockPos pos = helper.absolutePos(CORE);
		if (!(helper.getLevel().getBlockEntity(pos) instanceof WardCoreBlockEntity core)) {
			throw new IllegalStateException("no Ward Core block entity at " + pos);
		}
		WaveSettings.FuelEntry entry = WaveSettings.get().fuelFor(new ItemStack(fuel));
		if (entry == null) {
			throw new IllegalStateException(fuel + " is not Ward Core fuel");
		}
		helper.assertValueEqual(core.addFuel(entry, count), count, "fuel items taken");
		helper.onEachTick(() -> {
			for (Mob mob : new ArrayList<>(helper.getLevel().getEntitiesOfClass(Mob.class, new AABB(pos).inflate(80)))) {
				mob.discard();
			}
		});
		return core;
	}

	private static int itemsNear(GameTestHelper helper) {
		return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(CORE)).inflate(3)).size();
	}
}
