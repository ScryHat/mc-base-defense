package com.scryhat.basedefense.entity.ai;

import com.scryhat.basedefense.block.WardCoreBlockEntity;
import com.scryhat.basedefense.mixin.MobAccessor;
import com.scryhat.basedefense.registry.ModTags;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Pulls a hostile mob toward a powered Ward Core and makes it strike the core once it is in reach.
 *
 * <p>The core hands this goal its position every scan ({@link #lure}); if no core has called the mob
 * recently (e.g. the core lost power or was broken), the goal lets go and the mob's normal AI resumes.
 *
 * <p>It runs at the highest priority, but steps aside while the mob is targeting a player it can see
 * nearby, so players near a mob still get attacked first. When the mob cannot make progress toward the
 * core it digs through the blocks in its way (needs the {@code mobGriefing} game rule; blocks in
 * {@link ModTags#WARD_CORE_MOB_PROOF} and unbreakable blocks are never broken). A core beyond the mob's
 * follow range is approached in short legs, without digging, until it is close enough to path to.
 */
public class WardCoreAttractGoal extends Goal {
	/** A lure lasts this long without being refreshed by the core. */
	private static final int LURE_TIMEOUT = 40;
	/** Ticks a mob must spend in reach before its blow lands (gives the player a moment to react). */
	private static final int ATTACK_WINDUP = 20;
	private static final int REPATH_INTERVAL = 10;
	private static final double SPEED = 1.0;

	/** A player the mob is targeting within this many blocks, and can see, takes priority over the core. */
	private static final double PLAYER_PRIORITY_RANGE = 16.0;

	/** Ticks without getting closer before the mob starts digging, when it has no full path to the core. */
	private static final int STUCK_TICKS = 30;
	/** Same, while it is still following a path that does reach the core (it may just be walking around). */
	private static final int STUCK_TICKS_ON_PATH = 100;
	/** Squared distance the mob must close for it to count as progress. */
	private static final double PROGRESS_EPSILON_SQR = 0.25;
	/** Break time per point of block hardness (stone, 1.5, takes 45 ticks). */
	private static final float BREAK_TICKS_PER_HARDNESS = 30.0F;
	private static final int MIN_BREAK_TICKS = 10;
	/** The mob gives up on a block if it ends up farther than this from it. */
	private static final double BREAK_REACH_SQR = 3.0 * 3.0;
	private static final int BREAK_SWING_INTERVAL = 8;

	/** Path straight to the core only when it is this much inside the mob's follow range. */
	private static final double PATH_RANGE_MARGIN = 4.0;
	/** Mobs with a tiny follow range still path straight to a core this close. */
	private static final double MIN_DIRECT_RANGE = 12.0;
	/** Length of each leg when walking toward a far-off core. */
	private static final int MIN_LEG_LENGTH = 6;
	private static final int MAX_LEG_LENGTH = 16;
	private static final int WAYPOINT_VERTICAL_RANGE = 7;
	private static final double WAYPOINT_ARRIVED_SQR = 2.0 * 2.0;

	private final Mob mob;
	private Vec3 waypoint;
	private BlockPos corePos;
	private long luredUntil;
	private int repathCooldown;
	private int windup;

	private double bestDistSqr;
	private int noProgressTicks;
	private BlockPos breakPos;
	private int breakTicks;
	private int breakTime;
	private int lastBreakStage;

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

	/** True while the mob is after a survival-mode player that is close by and in its line of sight. */
	private boolean hasNearbyPlayerTarget() {
		LivingEntity target = mob.getTarget();
		return target instanceof Player player
				&& player.isAlive()
				&& !player.isCreative()
				&& !player.isSpectator()
				&& mob.distanceToSqr(player) <= PLAYER_PRIORITY_RANGE * PLAYER_PRIORITY_RANGE
				&& mob.getSensing().hasLineOfSight(player);
	}

	@Override
	public boolean canUse() {
		return mob.isAlive() && !hasNearbyPlayerTarget() && activeCore() != null;
	}

	@Override
	public boolean canContinueToUse() {
		return canUse();
	}

	@Override
	public void start() {
		repathCooldown = 0;
		windup = 0;
		resetProgress();
	}

	@Override
	public void stop() {
		mob.getNavigation().stop();
		waypoint = null;
		windup = 0;
		cancelBreaking();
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

		if (inReach()) {
			cancelBreaking();
			mob.getLookControl().setLookAt(x, y, z);
			mob.getNavigation().stop();
			if (++windup >= ATTACK_WINDUP) {
				mob.swingForAttack(InteractionHand.MAIN_HAND);
				core.onStruck();
			}
			return;
		}
		windup = 0;

		if (breakPos != null) {
			tickBreaking();
			return;
		}

		mob.getLookControl().setLookAt(x, y, z);

		if (isBeyondPathRange()) {
			tickTravel();
			return;
		}
		waypoint = null;

		if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			mob.getNavigation().moveTo(x, corePos.getY(), z, SPEED);
		}

		if (isStuck()) {
			BlockPos obstacle = findObstacle();
			if (obstacle != null) {
				startBreaking(obstacle);
			} else {
				resetProgress();
			}
		}
	}

	/** Roughly melee reach: the mob's hitbox, grown by a block sideways, touches the core. */
	private boolean inReach() {
		return mob.getBoundingBox().inflate(1.0, 0.5, 1.0).intersects(new AABB(corePos));
	}

	// --- Travelling from far away -------------------------------------------------------------------

	/** The mob's follow range: how far its pathfinder will plan. */
	private double followRange() {
		return mob.getAttributeValue(Attributes.FOLLOW_RANGE);
	}

	/** True when the core is too far for the mob to plan a path straight to it. */
	private boolean isBeyondPathRange() {
		double range = Math.max(MIN_DIRECT_RANGE, followRange() - PATH_RANGE_MARGIN);
		return mob.distanceToSqr(Vec3.atCenterOf(corePos)) > range * range;
	}

	/**
	 * Walks toward a far-off core one leg at a time: picks a reachable spot a short way toward the core,
	 * walks there, then picks the next. No digging out here; if a leg gets stuck it just picks another.
	 */
	private void tickTravel() {
		boolean stuck = isStuck();
		boolean arrived = waypoint != null && mob.distanceToSqr(waypoint) < WAYPOINT_ARRIVED_SQR;
		if (waypoint == null || arrived || stuck || (mob.getNavigation().isDone() && repathCooldown <= 1)) {
			waypoint = pickWaypoint();
			repathCooldown = 0;
			if (stuck) {
				resetProgress();
			}
		}
		if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			mob.getNavigation().moveTo(waypoint.x, waypoint.y, waypoint.z, SPEED);
		}
	}

	private Vec3 pickWaypoint() {
		Vec3 target = Vec3.atCenterOf(corePos);
		int leg = Math.clamp((long) (followRange() - PATH_RANGE_MARGIN), MIN_LEG_LENGTH, MAX_LEG_LENGTH);
		if (mob instanceof PathfinderMob pathfinder) {
			Vec3 pos = LandRandomPos.getPosTowards(pathfinder, leg, WAYPOINT_VERTICAL_RANGE, target);
			if (pos != null) {
				return pos;
			}
		}
		// Not a land pathfinder, or no good spot found: head straight toward the core at the mob's height.
		Vec3 here = mob.position();
		Vec3 flat = new Vec3(target.x - here.x, 0.0, target.z - here.z);
		if (flat.lengthSqr() < 1.0E-4) {
			return target;
		}
		return here.add(flat.normalize().scale(leg));
	}

	// --- Getting stuck -------------------------------------------------------------------------------

	private void resetProgress() {
		bestDistSqr = corePos == null ? Double.MAX_VALUE : mob.distanceToSqr(Vec3.atCenterOf(corePos));
		noProgressTicks = 0;
	}

	/** Counts ticks the mob has not got any closer to the core; enough of them in a row means it is stuck. */
	private boolean isStuck() {
		double distSqr = mob.distanceToSqr(Vec3.atCenterOf(corePos));
		if (distSqr < bestDistSqr - PROGRESS_EPSILON_SQR) {
			bestDistSqr = distSqr;
			noProgressTicks = 0;
			return false;
		}
		noProgressTicks++;
		Path path = mob.getNavigation().getPath();
		boolean followingFullPath = path != null && path.canReach() && !mob.getNavigation().isDone();
		return noProgressTicks >= (followingFullPath ? STUCK_TICKS_ON_PATH : STUCK_TICKS);
	}

	// --- Digging -------------------------------------------------------------------------------------

	/**
	 * Picks the next block to break on the way to the core: the column in front of the mob (toward the
	 * core along its main axis, then the other axis), plus headroom to climb up or the floor to drop down
	 * when the core is higher or lower. Returns null if there is nothing it can break.
	 */
	private BlockPos findObstacle() {
		if (!canGrief()) {
			return null;
		}
		BlockPos feet = mob.blockPosition();
		int dx = corePos.getX() - feet.getX();
		int dy = corePos.getY() - feet.getY();
		int dz = corePos.getZ() - feet.getZ();
		int height = Math.max(1, Mth.ceil(mob.getBbHeight()));

		if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
			// Right beside or above/below the core: dig straight down toward it.
			if (dy < 0 && canBreak(feet.below())) {
				return feet.below();
			}
			if (dx == 0 && dz == 0) {
				return null;
			}
		}

		Direction xDir = dx > 0 ? Direction.EAST : Direction.WEST;
		Direction zDir = dz > 0 ? Direction.SOUTH : Direction.NORTH;
		boolean xFirst = Math.abs(dx) >= Math.abs(dz);
		Direction primary = xFirst ? xDir : zDir;
		Direction secondary = xFirst ? (dz != 0 ? zDir : null) : (dx != 0 ? xDir : null);

		BlockPos found = findObstacleToward(feet, primary, dy, height);
		if (found == null && secondary != null) {
			found = findObstacleToward(feet, secondary, dy, height);
		}
		return found;
	}

	private BlockPos findObstacleToward(BlockPos feet, Direction dir, int dy, int height) {
		BlockPos front = feet.relative(dir);
		if (dy > 0) {
			// Climbing: clear headroom above the mob and above the step in front, keep the step itself.
			if (canBreak(feet.above(height))) {
				return feet.above(height);
			}
			for (int i = height; i >= 1; i--) {
				if (canBreak(front.above(i))) {
					return front.above(i);
				}
			}
			return null;
		}
		for (int i = height - 1; i >= 0; i--) {
			if (canBreak(front.above(i))) {
				return front.above(i);
			}
		}
		if (dy < 0 && canBreak(front.below())) {
			// Descending: open the floor ahead so the mob drops down a step.
			return front.below();
		}
		return null;
	}

	private boolean canGrief() {
		ServerLevel level = getServerLevel(mob);
		return level.getGameRules().get(GameRules.MOB_GRIEFING);
	}

	private boolean canBreak(BlockPos pos) {
		if (pos.equals(corePos)) {
			return false;
		}
		Level level = mob.level();
		BlockState state = level.getBlockState(pos);
		return !state.isAir()
				&& !state.getCollisionShape(level, pos).isEmpty()
				&& state.getDestroySpeed(level, pos) >= 0.0F
				&& !state.is(ModTags.WARD_CORE_MOB_PROOF);
	}

	private void startBreaking(BlockPos pos) {
		Level level = mob.level();
		float hardness = level.getBlockState(pos).getDestroySpeed(level, pos);
		breakPos = pos.immutable();
		breakTicks = 0;
		breakTime = Math.max(MIN_BREAK_TICKS, Mth.ceil(hardness * BREAK_TICKS_PER_HARDNESS));
		lastBreakStage = -1;
		mob.getNavigation().stop();
	}

	private void tickBreaking() {
		Level level = mob.level();
		if (!canBreak(breakPos) || !canGrief()
				|| mob.distanceToSqr(Vec3.atCenterOf(breakPos)) > BREAK_REACH_SQR) {
			cancelBreaking();
			resetProgress();
			return;
		}

		mob.getNavigation().stop();
		mob.getLookControl().setLookAt(breakPos.getX() + 0.5, breakPos.getY() + 0.5, breakPos.getZ() + 0.5);

		BlockState state = level.getBlockState(breakPos);
		if (breakTicks % BREAK_SWING_INTERVAL == 0) {
			mob.swingForAttack(InteractionHand.MAIN_HAND);
			BlockSoundSet sounds = state.getSounds(level);
			sounds.hitSound().ifPresent(hit -> level.playSound(null, breakPos.getX() + 0.5, breakPos.getY() + 0.5,
					breakPos.getZ() + 0.5, hit, SoundSource.HOSTILE, (sounds.volume() + 1.0F) / 8.0F, sounds.pitch() * 0.5F));
		}

		breakTicks++;
		int stage = (int) ((float) breakTicks / breakTime * 10.0F);
		if (stage != lastBreakStage) {
			level.destroyBlockProgress(mob.getId(), breakPos, stage);
			lastBreakStage = stage;
		}

		if (breakTicks >= breakTime) {
			level.destroyBlock(breakPos, true, mob);
			cancelBreaking();
			resetProgress();
			repathCooldown = 0;
		}
	}

	private void cancelBreaking() {
		if (breakPos != null) {
			mob.level().destroyBlockProgress(mob.getId(), breakPos, -1);
			breakPos = null;
		}
		breakTicks = 0;
	}
}
