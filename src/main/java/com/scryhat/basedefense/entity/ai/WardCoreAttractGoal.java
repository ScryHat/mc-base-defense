package com.scryhat.basedefense.entity.ai;

import com.scryhat.basedefense.block.WardCoreBlockEntity;
import com.scryhat.basedefense.mixin.MobAccessor;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.phys.AABB;

/**
 * Pulls a hostile mob toward a powered Ward Core and makes it strike the core once it is in reach.
 *
 * <p>The core hands this goal its position every scan ({@link #lure}); if no core has called the mob
 * recently (e.g. the core lost power or was broken), the goal lets go and the mob's normal AI resumes.
 * It runs at the highest priority, so a lured mob ignores players and heads for the core.
 */
public class WardCoreAttractGoal extends Goal {
	/** A lure lasts this long without being refreshed by the core. */
	private static final int LURE_TIMEOUT = 40;
	/** Ticks a mob must spend in reach before its blow lands (gives the player a moment to react). */
	private static final int ATTACK_WINDUP = 20;
	private static final int REPATH_INTERVAL = 10;
	private static final double SPEED = 1.0;

	private final Mob mob;
	private BlockPos corePos;
	private long luredUntil;
	private int repathCooldown;
	private int windup;

	public WardCoreAttractGoal(Mob mob) {
		this.mob = mob;
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
	}

	/** Calls {@code mob} toward the core at {@code pos}, adding this goal to it the first time. */
	public static void lure(Mob mob, BlockPos pos) {
		GoalSelector selector = ((MobAccessor) mob).basedefense$getGoalSelector();
		WardCoreAttractGoal goal = null;
		for (WrappedGoal wrapped : selector.getAvailableGoals()) {
			if (wrapped.getGoal() instanceof WardCoreAttractGoal existing) {
				goal = existing;
				break;
			}
		}
		if (goal == null) {
			goal = new WardCoreAttractGoal(mob);
			selector.addGoal(0, goal);
		}
		goal.setCore(pos);
	}

	private void setCore(BlockPos pos) {
		long now = mob.level().getGameTime();
		// Stick with the current core while it is still calling; otherwise switch to whichever core called.
		if (corePos == null || corePos.equals(pos) || now > luredUntil) {
			corePos = pos.immutable();
		}
		if (corePos.equals(pos)) {
			luredUntil = now + LURE_TIMEOUT;
		}
	}

	private WardCoreBlockEntity activeCore() {
		if (corePos == null || mob.level().getGameTime() > luredUntil) {
			return null;
		}
		if (mob.level().getBlockEntity(corePos) instanceof WardCoreBlockEntity core && core.isPowered()) {
			return core;
		}
		return null;
	}

	@Override
	public boolean canUse() {
		return mob.isAlive() && activeCore() != null;
	}

	@Override
	public boolean canContinueToUse() {
		return canUse();
	}

	@Override
	public void start() {
		repathCooldown = 0;
		windup = 0;
	}

	@Override
	public void stop() {
		mob.getNavigation().stop();
		windup = 0;
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		WardCoreBlockEntity core = activeCore();
		if (core == null) {
			return;
		}
		double x = corePos.getX() + 0.5;
		double y = corePos.getY() + 0.5;
		double z = corePos.getZ() + 0.5;
		mob.getLookControl().setLookAt(x, y, z);

		if (inReach()) {
			mob.getNavigation().stop();
			if (++windup >= ATTACK_WINDUP) {
				mob.swingForAttack(InteractionHand.MAIN_HAND);
				core.onStruck();
			}
			return;
		}

		windup = 0;
		if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			mob.getNavigation().moveTo(x, corePos.getY(), z, SPEED);
		}
	}

	/** Roughly melee reach: the mob's hitbox, grown by a block sideways, touches the core. */
	private boolean inReach() {
		return mob.getBoundingBox().inflate(1.0, 0.5, 1.0).intersects(new AABB(corePos));
	}
}
