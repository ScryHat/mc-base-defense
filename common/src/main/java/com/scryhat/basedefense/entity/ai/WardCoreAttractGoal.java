package com.scryhat.basedefense.entity.ai;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.block.WardCoreBlockEntity;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.entity.BuilderSupply;
import com.scryhat.basedefense.mixin.AbstractSkeletonInvoker;
import com.scryhat.basedefense.mixin.CreeperAccessor;
import com.scryhat.basedefense.mixin.MobAccessor;
import com.scryhat.basedefense.registry.ModTags;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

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
 *
 * <p>Creepers light their fuse as soon as their blast would reach the core (in range, nothing solid in
 * between), and that blast knocks the core out; skeletons with a bow shoot at a core they can see within
 * {@value #ARCHER_SHOOT_RANGE} blocks, and an arrow that hits it knocks it out.
 *
 * <p>Some mobs handle the blocks in their way differently (see {@link Role}): creepers blow up instead of
 * digging, at any wall whatever it is made of (and at the core instead of striking it), endermen lift blocks out of the way (even mob-proof
 * ones) and set them down nearby, and skeletons hunt players from twice as far but dig at half speed. Pillagers
 * build instead of digging, while their supply lasts: they put up ladders to climb a wall in their way, lay planks
 * to bridge a gap (water, lava, a drop) toward the core, and hang ladders to climb down a drop too deep to jump.
 * Vindicators chop through wood (doors included) four times as fast as other mobs dig, but are slower on stone.
 * Ravagers are battering rams: they back off from a wall, charge it, and smash a hole as wide and tall as
 * themselves in one blow (blocks harder than {@value #RAM_POWER} take several).
 * Witches support the others: they follow the mob nearest the core, keep back from the core, and throw splash
 * potions at the mobs it is calling (healing, or harming for the undead; fire resistance; swiftness). A witch that
 * can see the core within {@value #SUPPORT_THROW_RANGE} blocks throws at the core instead, and a direct hit knocks it out.
 *
 * <p>Once a mob starts digging it keeps going: each block in its way comes straight after the last, the
 * mob stepping forward as the way opens, until nothing is left in its way or it finds a full path to the
 * core (it rechecks every so often while it digs). When the core is higher or lower, it digs a ramp: it
 * clears headroom above each step up, or opens the floor ahead to step down, and takes each step itself
 * (up onto a free step, or down a drop of a few blocks, never into lava or fire) even when its path doesn't.
 *
 * <p>When the core is walled off, the mobs spread out around the walls instead of all crowding the spot
 * nearest the core (the middle of each side of a square base): each takes its own bearing around the core,
 * away from the ones other mobs have taken, and goes for the walls there. A mob that finds nothing it can get
 * through where it stands (a wall it can't break, or other mobs in its way) tries another bearing.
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
	/**
	 * The mob gives up on a block if its hitbox ends up farther than this from the block's centre (from the
	 * hitbox, not the feet, so a tall enderman still reaches the block above its head).
	 */
	private static final double BREAK_REACH_SQR = 2.0 * 2.0;
	private static final int BREAK_SWING_INTERVAL = 8;
	/** After clearing the way ahead, ticks the mob gets to step into the gap before it looks for the next block. */
	private static final int ADVANCE_TICKS = 20;
	/** Farthest a mob drops when it takes a step down a ramp (more would hurt it). */
	private static final int MAX_RAMP_DROP = 3;
	/**
	 * A mob doesn't take a ramp from the same spot again for this many ticks: its path may lead it back
	 * there, and it would go up and down forever.
	 */
	private static final int RAMP_REPEAT_TICKS = 200;
	/** A mob this much closer to the core than the walls it was besieging has got inside them. */
	private static final double SIEGE_INSIDE_MARGIN = 1.5;

	/** Path straight to the core only when it is this much inside the mob's follow range. */
	private static final double PATH_RANGE_MARGIN = 4.0;
	/** Mobs with a tiny follow range still path straight to a core this close. */
	private static final double MIN_DIRECT_RANGE = 12.0;
	/**
	 * A mob already pathing straight to the core keeps doing so until it is this much farther out than it
	 * had to come in, so one working its way round a base's walls doesn't flip back to travelling in legs.
	 */
	private static final double PATH_RANGE_HYSTERESIS = 8.0;
	/** Length of each leg when walking toward a far-off core. */
	private static final int MIN_LEG_LENGTH = 6;
	private static final int MAX_LEG_LENGTH = 16;
	private static final int WAYPOINT_VERTICAL_RANGE = 7;
	private static final double WAYPOINT_ARRIVED_SQR = 2.0 * 2.0;

	/** While the core is walled off, the mob rechecks for a way straight to it every this many repaths. */
	private static final int SIEGE_RECHECK_REPATHS = 4;
	/** A mob takes a bearing around the core at most this far (radians) to either side of where it is. */
	private static final double SIEGE_SPREAD = Math.toRadians(100.0);
	/** Trying another bearing, a mob turns at least this far (radians) from the last. */
	private static final double SIEGE_MIN_TURN = Math.toRadians(30.0);
	/** Bearings tried when picking one; the one farthest from other mobs' bearings wins. */
	private static final int SIEGE_CANDIDATES = 8;
	/** Other mobs this much farther from the core than the walls still count when spreading out. */
	private static final double SIEGE_NEIGHBOUR_MARGIN = 12.0;

	/** How often (in ticks) a creeper or skeleton checks whether it has a clear line to the core. */
	private static final int LINE_OF_SIGHT_INTERVAL = 5;
	/** A creeper lights its fuse this much inside its blast radius of the core, in case it gets nudged. */
	private static final double CREEPER_BLAST_MARGIN = 0.5;
	/** A skeleton with a bow shoots at a core it can see within this many blocks (about a bow's reach). */
	private static final double ARCHER_SHOOT_RANGE = 16.0;
	/** Ticks a skeleton takes to draw before its first shot at the core. */
	private static final int ARCHER_DRAW_TICKS = 20;
	/** Ticks between a skeleton's shots at the core. */
	private static final int ARCHER_SHOT_INTERVAL = 40;
	/** Arrow speed, the same as a skeleton shooting a player. */
	private static final float ARROW_SPEED = 1.6F;

	/** Skeletons dig this many times slower than other mobs. */
	private static final float SKELETON_BREAK_MULTIPLIER = 2.0F;
	/** Vindicators: how long they take on wood (axe blocks), and on anything else, against other mobs. */
	private static final float BREACHER_WOOD_MULTIPLIER = 0.25F;
	private static final float BREACHER_OTHER_MULTIPLIER = 1.5F;
	/** Skeletons notice and chase players this much farther than their normal follow range (16 -> 32). */
	private static final double SKELETON_EXTRA_FOLLOW_RANGE = 16.0;
	private static final Identifier SKELETON_HUNT_MODIFIER = BaseDefense.id("ward_core_hunt");
	/** A player a skeleton is after, within this many blocks, takes priority over the core (seen or not). */
	private static final double SKELETON_PLAYER_PRIORITY_RANGE = 32.0;

	/** Ticks an enderman takes to lift a block, however hard it is. */
	private static final int ENDERMAN_LIFT_TICKS = 20;
	/** Ticks an enderman carries a lifted block before setting it down. */
	private static final int ENDERMAN_CARRY_TICKS = 10;
	/** How far (sideways, and up or down) from itself an enderman sets a lifted block down. */
	private static final int ENDERMAN_PLACE_RADIUS = 6;
	private static final int ENDERMAN_PLACE_HEIGHT = 3;
	/** How many of the spots it has dug out a mob remembers, so an enderman doesn't fill its own tunnel back in. */
	private static final int DUG_MEMORY = 64;

	/** Ravagers: how far they back off from a wall for a run-up, and the most ticks they spend doing it. */
	private static final double RAM_RUN_UP = 4.0;
	private static final int RAM_BACK_UP_TICKS = 40;
	/** Ravagers: speed of a charge (against walking at 1.0), and the most ticks one lasts before it is given up. */
	private static final double RAM_CHARGE_SPEED = 2.0;
	private static final int RAM_CHARGE_TICKS = 40;
	/** Ravagers: ticks they stand dazed after a blow before the next. */
	private static final int RAM_RECOVER_TICKS = 25;
	/**
	 * Ravagers: hardness one blow smashes through (stone, cobblestone, planks, deepslate all go at once); harder
	 * blocks take as many blows as it takes to add up to their hardness (an iron block or door, two).
	 */
	private static final float RAM_POWER = 3.0F;
	/** Ravagers: a wall this close in front of the charging mob counts as hit. */
	private static final double RAM_CONTACT = 0.35;
	/** Ravager entity event: head-butt animation and sound. */
	private static final byte RAVAGER_ATTACK_EVENT = 4;

	/** How a mob gets past blocks in its way. */
	private enum Role {
		/** Zombies and any mob without a role of its own: digs through them. */
		DIGGER,
		/** Skeletons: digs at half speed, but hunts players from farther away. */
		ARCHER,
		/** Creepers: blows up instead of digging, at any wall, even one the blast can't break. */
		SAPPER,
		/** Endermen: lifts blocks out of the way, even mob-proof ones, and sets them down nearby. */
		MOVER,
		/** Spiders: climb walls by themselves (vanilla); otherwise dig like a digger. */
		CLIMBER,
		/**
		 * Pillagers: put up ladders to climb walls and lay planks to bridge gaps, from the supply they carry
		 * ({@link BuilderSupply}). They dig only where they can't build, or once they run out.
		 */
		BUILDER,
		/**
		 * Vindicators: dig like a digger, but chop through wood (anything an axe is for, doors included) four
		 * times as fast, and get through everything else at two-thirds speed.
		 */
		BREACHER,
		/**
		 * Ravagers: battering rams. Back off from the wall in their way, charge it, and smash the whole face of it
		 * in front of them (as wide and tall as they are) in one blow; see {@link #RAM_POWER}. Dig like a digger
		 * only where there is no wall to ram (the floor, headroom for a step up).
		 */
		RAM,
		/**
		 * Witches: never strike the core or dig. They follow the mob nearest the core, keep back from the core
		 * itself, and throw splash potions to help the others along (see {@link SupportThrow}), or at the core
		 * itself once they can see it in range.
		 */
		SUPPORT;

		static Role of(Mob mob) {
			if (mob instanceof Witch) {
				return SUPPORT;
			}
			if (mob instanceof Creeper) {
				return SAPPER;
			}
			if (mob instanceof Enderman) {
				return MOVER;
			}
			if (mob instanceof AbstractSkeleton && !(mob instanceof WitherSkeleton)) {
				return ARCHER;
			}
			if (mob instanceof Spider) {
				return CLIMBER;
			}
			if (mob instanceof Pillager) {
				return BUILDER;
			}
			if (mob instanceof Vindicator) {
				return BREACHER;
			}
			if (mob instanceof Ravager) {
				return RAM;
			}
			return DIGGER;
		}
	}

	/** Builders: ticks to put each block up. */
	private static final int PLACE_TICKS = 10;
	/** Builders: highest wall they ladder up, and deepest drop they ladder down, in one go. */
	private static final int MAX_CLIMB = 32;
	/** Builders: time allowed per block climbed, on top of placing each block, before giving a build up. */
	private static final int CLIMB_TICKS_PER_BLOCK = 10;
	private static final int BUILD_TIMEOUT = 60;

	/** Support: farthest it throws a potion (a vanilla witch's attack range). */
	private static final double SUPPORT_THROW_RANGE = 10.0;
	/** Support: closest an ally can be for a throw (any nearer and the bottle would break at its own feet). */
	private static final double SUPPORT_MIN_THROW = 1.5;
	/** Support: ticks between throws (a vanilla witch's attack interval). */
	private static final int SUPPORT_THROW_INTERVAL = 60;
	/** Support: stops following the mob it is backing once this close to it. */
	private static final double SUPPORT_FOLLOW_DISTANCE = 6.0;
	/** Support: never walks closer to the core than this. */
	private static final double SUPPORT_STANDOFF = 8.0;
	/** Support: an ally missing this much health gets healed (a splash of healing restores 4). */
	private static final float SUPPORT_HEAL_MISSING = 4.0F;
	/**
	 * Support: an undead ally is healed with harming, which hurts anyone else it splashes; not thrown if the
	 * thrower or a living ally is this close to the target (a splash reaches 4 blocks).
	 */
	private static final double SUPPORT_HARMING_CLEARANCE = 4.5;

	/** A potion a support mob means to throw, at which ally, and how much that ally needs it (higher first). */
	private record SupportThrow(Mob ally, Holder<Potion> potion, int need) {
	}

	/** The parts of a ravager's ram. */
	private enum RamPhase {
		/** Backing away from the wall for a run-up. */
		BACK_UP,
		/** Running at the wall. */
		CHARGE,
		/** Dazed after the blow. */
		RECOVER
	}

	/** What a builder is putting up. */
	private enum BuildKind {
		/** A plank in the gap ahead, to step onto. */
		BRIDGE,
		/** Ladders up the wall ahead, from the mob's feet to the top; it climbs as they go up. */
		LADDER_UP,
		/** Ladders down the far side of the drop ahead, hung from its edge; it climbs down once they're up. */
		LADDER_DOWN
	}

	private final Mob mob;
	private final Role role;
	private @Nullable Vec3 waypoint;
	/** True while the core is too far to path to and the mob walks toward it in legs. */
	private boolean travelling = true;
	private BlockPos corePos = BlockPos.ZERO;
	private long luredUntil;
	private int repathCooldown;
	private int windup;

	private double bestDistSqr;
	private int noProgressTicks;
	private @Nullable BlockPos breakPos;
	private int breakTicks;
	private int breakTime;
	private int lastBreakStage;
	/** True while the mob is tunnelling: it goes from one block to the next without waiting to get stuck again. */
	private boolean digging;
	/** Whether the mob still had a full path to the core when it started tunnelling. */
	private boolean dugFromFullPath;
	/** Where the mob stood, and which way it faced (null: straight down), when it picked the block it is on. */
	private @Nullable BlockPos digFeet;
	private @Nullable Direction digDir;
	/** Ticks left to step into the gap just cleared; 0 when not stepping. */
	private int advanceTicks;
	/** Spots this mob has dug out, oldest first. */
	private final Set<BlockPos> dugOut = new LinkedHashSet<>();
	/** Where an enderman lifted the block it is carrying from (it won't put it back there); null if none. */
	private @Nullable BlockPos liftedFrom;
	private int carryTicks;
	/**
	 * While the core is walled off: the point the mob heads for, on its own bearing ({@link #siegeBearing},
	 * radians) around the core, {@link #siegeRadius} from it (about where the walls are). Its path ends at
	 * the walls nearest that point. Null when the mob has a way straight to the core.
	 */
	private @Nullable Vec3 siegeTarget;
	private double siegeBearing;
	private double siegeRadius;
	private int siegeRecheck;
	/**
	 * Skeletons and witches: whether the core was in sight at the last check. Skeletons: ticks to the next shot
	 * while shooting.
	 */
	private boolean seesCore;
	private boolean shooting;
	private int shotCooldown;
	/** Builders: what it is putting up (null: nothing), the blocks still to place in order, and with what. */
	private @Nullable BuildKind building;
	private final ArrayDeque<BlockPos> toPlace = new ArrayDeque<>();
	private BlockState placeState = Blocks.AIR.defaultBlockState();
	private Item placeItem = Items.AIR;
	/** Builders: where the mob stood when it started building, and where it will stand once it's done. */
	private BlockPos buildFrom = BlockPos.ZERO;
	private BlockPos buildGoal = BlockPos.ZERO;
	private int placeCooldown;
	private int buildTicks;
	/** Support: ticks to its next throw. */
	private int throwCooldown;
	/** Ravagers: where they are in a ram (null: not ramming), ticks spent on it, and where the charge is aimed. */
	private @Nullable RamPhase ramPhase;
	private int ramTicks;
	private Vec3 ramFrom = Vec3.ZERO;
	/** Ravagers: blows so far (in hardness) against blocks too hard to smash in one. */
	private final Map<BlockPos, Float> ramDamage = new HashMap<>();
	/** Where the mob has recently taken a ramp from, and when (game time). */
	private final Map<BlockPos, Long> rampsTaken = new HashMap<>();
	/**
	 * Debug mode: the blockages this mob has already reported (the blocking block, or {@link #NOTHING_SOLID}),
	 * so it reports each one once however often it shuffles between them.
	 */
	private final Set<Object> loggedBlockages = new LinkedHashSet<>();
	private static final Object NOTHING_SOLID = new Object();
	private static final int LOGGED_BLOCKAGE_MEMORY = 32;

	public WardCoreAttractGoal(Mob mob) {
		this.mob = mob;
		this.role = Role.of(mob);
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
		if (role == Role.ARCHER) {
			// A wider follow range makes the skeleton's own targeting spot and keep players from farther off.
			AttributeInstance followRange = mob.getAttribute(Attributes.FOLLOW_RANGE);
			if (followRange != null) {
				followRange.addOrUpdateTransientModifier(new AttributeModifier(SKELETON_HUNT_MODIFIER,
						SKELETON_EXTRA_FOLLOW_RANGE, AttributeModifier.Operation.ADD_VALUE));
			}
		}
	}

	/** Calls {@code mob} toward the core at {@code pos}, adding this goal to it the first time. */
	public static void lure(Mob mob, BlockPos pos) {
		WardCoreAttractGoal goal = find(mob);
		if (goal == null) {
			goal = new WardCoreAttractGoal(mob);
			((MobAccessor) mob).basedefense$getGoalSelector().addGoal(0, goal);
		}
		goal.setCore(pos);
	}

	/** The goal a core has given {@code mob}, if it has one. */
	private static @Nullable WardCoreAttractGoal find(Mob mob) {
		GoalSelector selector = ((MobAccessor) mob).basedefense$getGoalSelector();
		for (WrappedGoal wrapped : selector.getAvailableGoals()) {
			if (wrapped.getGoal() instanceof WardCoreAttractGoal existing) {
				return existing;
			}
		}
		return null;
	}

	private void setCore(BlockPos pos) {
		long now = mob.level().getGameTime();
		// Stick with the current core while it is still calling; otherwise switch to whichever core called.
		if (corePos.equals(pos) || now > luredUntil) {
			if (!pos.equals(corePos) || now > luredUntil) {
				WardCoreDebug.log("{} lured by Ward Core {}", WardCoreDebug.describe(mob), WardCoreDebug.describe(pos));
			}
			corePos = pos.immutable();
		}
		if (corePos.equals(pos)) {
			luredUntil = now + LURE_TIMEOUT;
		}
	}

	private @Nullable WardCoreBlockEntity activeCore() {
		if (mob.level().getGameTime() > luredUntil) {
			return null;
		}
		if (mob.level().getBlockEntity(corePos) instanceof WardCoreBlockEntity core && core.isPowered()) {
			return core;
		}
		return null;
	}

	/**
	 * True while the mob is after a survival-mode player that is close by and in its line of sight.
	 * Skeletons count a player from farther off, and keep after one that has slipped out of sight (their
	 * own targeting gives up on an unseen player after a few seconds).
	 */
	private boolean hasNearbyPlayerTarget() {
		LivingEntity target = mob.getTarget();
		boolean archer = role == Role.ARCHER;
		double range = archer ? SKELETON_PLAYER_PRIORITY_RANGE : PLAYER_PRIORITY_RANGE;
		return target instanceof Player player
				&& player.isAlive()
				&& !player.isCreative()
				&& !player.isSpectator()
				&& mob.distanceToSqr(player) <= range * range
				&& (archer || mob.getSensing().hasLineOfSight(player));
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
		siegeTarget = null;
		travelling = true;
		resetProgress();
	}

	@Override
	public void stop() {
		stopShooting();
		mob.getNavigation().stop();
		waypoint = null;
		siegeTarget = null;
		windup = 0;
		cancelBreaking();
		cancelBuilding();
		cancelRam();
		ramDamage.clear();
		endDigging();
		if (liftedFrom != null) {
			setDownCarriedBlock();
		}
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
		if (mob instanceof Creeper creeper && creeper.isIgnited()) {
			// Lit: hold still until it goes off. A blast that reaches the core (within its radius, nothing solid
			// in between) knocks the core out. Full swelling comes two ticks before the explosion, the last
			// moment this goal is sure to run.
			mob.getNavigation().stop();
			if (creeper.getSwelling(1.0F) >= 1.0F && blastReachesCore(creeper, 0.0)) {
				if (core.isRunning()) {
					WardCoreDebug.log("{} blew up {} blocks from Ward Core {}", WardCoreDebug.describe(mob),
							String.format("%.1f", Math.sqrt(new AABB(corePos).distanceToSqr(mob.position()))),
							WardCoreDebug.describe(corePos));
				}
				core.onStruck();
			}
			return;
		}
		if (liftedFrom != null && --carryTicks <= 0) {
			setDownCarriedBlock();
		}
		if (role == Role.SUPPORT) {
			tickSupport();
			return;
		}
		double x = corePos.getX() + 0.5;
		double y = corePos.getY() + 0.5;
		double z = corePos.getZ() + 0.5;

		if (inReach()) {
			cancelBreaking();
			cancelBuilding();
			cancelRam();
			endDigging();
			mob.getLookControl().setLookAt(x, y, z);
			mob.getNavigation().stop();
			if (mob instanceof Creeper creeper) {
				// No arms to hit with: it lights its fuse, and the blast knocks the core out (above).
				WardCoreDebug.log("{} lit its fuse at Ward Core {}", WardCoreDebug.describe(mob),
						WardCoreDebug.describe(corePos));
				creeper.ignite();
				return;
			}
			if (++windup >= ATTACK_WINDUP) {
				WardCoreDebug.log("{} struck Ward Core {}", WardCoreDebug.describe(mob), WardCoreDebug.describe(corePos));
				mob.swingForAttack(InteractionHand.MAIN_HAND);
				if (role == Role.RAM) {
					mob.level().broadcastEntityEvent(mob, RAVAGER_ATTACK_EVENT);
				}
				core.onStruck();
			}
			return;
		}
		windup = 0;

		if (mob instanceof Creeper creeper && mob.tickCount % LINE_OF_SIGHT_INTERVAL == 0
				&& blastReachesCore(creeper, CREEPER_BLAST_MARGIN)) {
			// Close enough for its blast to reach the core, with nothing in between: no need to get any closer.
			WardCoreDebug.log("{} lit its fuse in blast range of Ward Core {}", WardCoreDebug.describe(mob),
					WardCoreDebug.describe(corePos));
			cancelBreaking();
			endDigging();
			mob.getNavigation().stop();
			creeper.ignite();
			return;
		}

		if (role == Role.ARCHER && canShootCore()) {
			if (breakPos != null || digging) {
				cancelBreaking();
				endDigging();
			}
			tickShooting(x, y, z);
			return;
		}
		stopShooting();

		if (breakPos != null) {
			tickBreaking();
			return;
		}
		if (building != null) {
			tickBuilding();
			return;
		}
		if (ramPhase != null) {
			tickRam();
			return;
		}
		if (advanceTicks > 0) {
			tickAdvance();
			return;
		}

		mob.getLookControl().setLookAt(x, y, z);

		travelling = isBeyondPathRange();
		if (travelling) {
			if (siegeTarget != null) {
				siegeTarget = null;
				resetProgress();
			}
			tickTravel();
			return;
		}
		waypoint = null;

		if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			approachCore();
		}

		if (isStuck()) {
			boolean onFullPath = isFollowingFullPath();
			BlockPos obstacle = null;
			Direction step;
			if (role == Role.RAM) {
				Direction ram = findRamDirection();
				if (ram != null) {
					WardCoreDebug.log("{} started ramming toward Ward Core {} (full path: {})", WardCoreDebug.describe(mob),
							WardCoreDebug.describe(corePos), onFullPath);
					digging = true;
					dugFromFullPath = onFullPath;
					startRam(ram);
					return;
				}
			}
			if (role == Role.BUILDER) {
				// Builders take a free step first, then build, and dig only where they can't build.
				step = findRampStep();
				if (step == null && startBuilding()) {
					digging = true;
					dugFromFullPath = onFullPath;
					return;
				}
				if (step == null) {
					obstacle = findObstacle();
				}
			} else {
				obstacle = findObstacle();
				step = obstacle == null ? findRampStep() : null;
			}
			if (step != null) {
				// Nothing to dig, but a step up or a drop down toward the core the mob isn't taking (its path
				// doesn't lead there): it takes it, and carries on up or down the ramp from there.
				WardCoreDebug.log("{} taking a ramp {} toward Ward Core {}", WardCoreDebug.describe(mob),
						dyToCore(mob.blockPosition()) > 0 ? "up" : "down", WardCoreDebug.describe(corePos));
				digging = true;
				dugFromFullPath = onFullPath;
				takeStep(step);
			} else if (obstacle == null) {
				if (WardCoreDebug.enabled()) {
					logBlocked();
				}
				if (siegeTarget != null) {
					// Nothing to get through here (or others in the way): try somewhere else along the walls.
					turnSiegeBearing();
				}
				resetProgress();
			} else if (mob instanceof Creeper creeper) {
				// Creepers don't dig: they blow the wall open (and themselves with it).
				WardCoreDebug.log("{} lit its fuse to blow open {}", WardCoreDebug.describe(mob),
						WardCoreDebug.describe(mob.level().getBlockState(obstacle), obstacle));
				creeper.ignite();
			} else {
				WardCoreDebug.log("{} started digging toward Ward Core {} (full path: {})", WardCoreDebug.describe(mob),
						WardCoreDebug.describe(corePos), onFullPath);
				digging = true;
				dugFromFullPath = onFullPath;
				startBreaking(obstacle);
			}
		}
	}

	/**
	 * Debug mode: logs that the mob is stuck with nothing it can break, naming the first solid block in front
	 * of it (toward the core) and why it can't get through that block. Once per mob per blockage.
	 */
	private void logBlocked() {
		Level level = mob.level();
		BlockPos feet = mob.blockPosition();
		int dx = corePos.getX() - feet.getX();
		int dy = corePos.getY() - feet.getY();
		int dz = corePos.getZ() - feet.getZ();
		Direction dir = Math.abs(dx) >= Math.abs(dz)
				? (dx > 0 ? Direction.EAST : Direction.WEST)
				: (dz > 0 ? Direction.SOUTH : Direction.NORTH);
		BlockPos front = feet.relative(dir);
		BlockPos blocker = null;
		// The column the mob digs through: its own height, plus the headroom above the step when climbing.
		int top = dy > 0 ? mobHeight() : mobHeight() - 1;
		for (int i = 0; i <= top && blocker == null; i++) {
			BlockPos pos = front.above(i);
			if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
				blocker = pos.immutable();
			}
		}
		if (!loggedBlockages.add(blocker != null ? blocker : NOTHING_SOLID)) {
			return;
		}
		if (loggedBlockages.size() > LOGGED_BLOCKAGE_MEMORY) {
			Iterator<Object> oldest = loggedBlockages.iterator();
			oldest.next();
			oldest.remove();
		}

		String why;
		if (blocker == null) {
			why = "nothing solid in front of it" + (dy > 0 ? " (core is " + dy + " up: it can't climb)"
					: dy < 0 ? " (core is " + -dy + " down)" : "");
		} else {
			BlockState state = level.getBlockState(blocker);
			String block = WardCoreDebug.describe(state, blocker);
			if (!canGrief()) {
				why = block + " in the way, mobGriefing is off";
			} else if (blocker.equals(corePos)) {
				why = "the core itself in the way, but not in reach";
			} else if (state.getDestroySpeed(level, blocker) < 0.0F) {
				why = block + " in the way, unbreakable";
			} else if (role == Role.MOVER && !canLift(state)) {
				why = block + " in the way, can't be lifted";
			} else if (role != Role.MOVER && state.is(ModTags.WARD_CORE_MOB_PROOF)) {
				why = block + " in the way, mob-proof";
			} else if (state.is(BlockTags.CLIMBABLE)) {
				why = block + " in the way, climbable (never dug)";
			} else {
				why = block + " in the way, breakable but kept as a step to climb (core is " + dy + " up)";
			}
		}
		WardCoreDebug.log("{} is stuck {} blocks from Ward Core {}: {}", WardCoreDebug.describe(mob),
				Mth.floor(Math.sqrt(mob.distanceToSqr(Vec3.atCenterOf(corePos)))), WardCoreDebug.describe(corePos), why);
	}

	/** Roughly melee reach: the mob's hitbox, grown by a block sideways, touches the core. */
	private boolean inReach() {
		return mob.getBoundingBox().inflate(1.0, 0.5, 1.0).intersects(new AABB(corePos));
	}

	// --- Creepers blowing up at range, skeletons shooting ------------------------------------------------

	/**
	 * True when {@code creeper}'s blast, set off where it stands, would reach the core: the core within its
	 * blast radius less {@code margin}, and nothing solid between the creeper and the core to shield it.
	 */
	private boolean blastReachesCore(Creeper creeper, double margin) {
		double radius = ((CreeperAccessor) creeper).basedefense$getExplosionRadius() * (creeper.isPowered() ? 2.0 : 1.0)
				- margin;
		if (radius <= 0.0 || new AABB(corePos).distanceToSqr(creeper.position()) > radius * radius) {
			return false;
		}
		return hasClearLine(creeper.position().add(0.0, creeper.getBbHeight() / 2.0, 0.0));
	}

	/** True when nothing solid lies between {@code from} and the middle of the core. */
	private boolean hasClearLine(Vec3 from) {
		BlockHitResult hit = mob.level().clip(new ClipContext(from, Vec3.atCenterOf(corePos), ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, mob));
		return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(corePos);
	}

	/** Skeletons: true while it holds a bow and can see the core within range (rechecked every few ticks). */
	private boolean canShootCore() {
		if (!mob.isHolding(Items.BOW)) {
			return false;
		}
		Vec3 eyes = mob.getEyePosition();
		if (eyes.distanceToSqr(Vec3.atCenterOf(corePos)) > ARCHER_SHOOT_RANGE * ARCHER_SHOOT_RANGE) {
			seesCore = false;
			return false;
		}
		if (!shooting || mob.tickCount % LINE_OF_SIGHT_INTERVAL == 0) {
			seesCore = hasClearLine(eyes);
		}
		return seesCore;
	}

	/** Stands its ground, bow raised, and looses an arrow at the core every so often. */
	private void tickShooting(double x, double y, double z) {
		if (!shooting) {
			shooting = true;
			shotCooldown = ARCHER_DRAW_TICKS;
			mob.setAggressive(true);
			WardCoreDebug.log("{} is shooting at Ward Core {}", WardCoreDebug.describe(mob), WardCoreDebug.describe(corePos));
		}
		mob.getNavigation().stop();
		mob.getLookControl().setLookAt(x, y, z);
		if (--shotCooldown > 0) {
			return;
		}
		shotCooldown = ARCHER_SHOT_INTERVAL;
		if (!(mob instanceof AbstractSkeleton skeleton)) {
			return;
		}
		ServerLevel level = getServerLevel(mob);
		ItemStack weapon = mob.getItemInHand(ProjectileUtil.getWeaponHoldingHand(mob, Items.BOW));
		ItemStack ammo = mob.getProjectile(weapon);
		AbstractArrow arrow = ((AbstractSkeletonInvoker) skeleton).basedefense$getArrow(ammo, 1.0F, weapon);
		double dx = x - mob.getX();
		double dy = y - arrow.getY();
		double dz = z - mob.getZ();
		double flat = Math.sqrt(dx * dx + dz * dz);
		Projectile.spawnProjectileUsingShoot(arrow, level, ammo, dx, dy + flat * arrow.getTrajectoryCorrectionFactor(), dz,
				ARROW_SPEED, skeleton.rangedAttackUncertainty(level));
		mob.playSound(SoundEvents.SKELETON_SHOOT, 1.0F, 1.0F / (mob.getRandom().nextFloat() * 0.4F + 0.8F));
	}

	private void stopShooting() {
		if (shooting) {
			shooting = false;
			mob.setAggressive(false);
			repathCooldown = 0;
		}
	}

	// --- Travelling from far away -------------------------------------------------------------------

	/** The mob's follow range: how far its pathfinder will plan. */
	private double followRange() {
		return mob.getAttributeValue(Attributes.FOLLOW_RANGE);
	}

	/** True when the core is too far for the mob to plan a path straight to it. */
	private boolean isBeyondPathRange() {
		double range = Math.max(MIN_DIRECT_RANGE, followRange() - PATH_RANGE_MARGIN)
				+ (travelling ? 0.0 : PATH_RANGE_HYSTERESIS);
		return mob.distanceToSqr(Vec3.atCenterOf(corePos)) > range * range;
	}

	/**
	 * Walks toward a far-off core one leg at a time: picks a reachable spot a short way toward the core,
	 * walks there, then picks the next. No digging out here; if a leg gets stuck it just picks another.
	 */
	private void tickTravel() {
		boolean stuck = isStuck();
		Vec3 target = waypoint;
		boolean arrived = target != null && mob.distanceToSqr(target) < WAYPOINT_ARRIVED_SQR;
		if (target == null || arrived || stuck || (mob.getNavigation().isDone() && repathCooldown <= 1)) {
			target = pickWaypoint();
			waypoint = target;
			repathCooldown = 0;
			if (stuck) {
				resetProgress();
			}
		}
		if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			mob.getNavigation().moveTo(target.x, target.y, target.z, SPEED);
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

	// --- Spreading out around a walled-off core ------------------------------------------------------

	/**
	 * Paths toward the core. With no way straight to it, the mob heads for the walls on its own bearing
	 * instead of the spot nearest the core, which every other mob would be crowding too.
	 */
	private void approachCore() {
		double x = corePos.getX() + 0.5;
		double z = corePos.getZ() + 0.5;
		if (siegeTarget != null
				&& horizontalDistance(mob.position(), Vec3.atCenterOf(corePos)) < siegeRadius - SIEGE_INSIDE_MARGIN) {
			// Inside the walls it was besieging (over or through them): size things up again from here, rather
			// than being drawn back out to its old spot.
			WardCoreDebug.log("{} got inside the walls round Ward Core {}", WardCoreDebug.describe(mob),
					WardCoreDebug.describe(corePos));
			siegeTarget = null;
			resetProgress();
		}
		if (siegeTarget == null || --siegeRecheck <= 0) {
			siegeRecheck = SIEGE_RECHECK_REPATHS;
			Path direct = mob.getNavigation().createPath(x, corePos.getY(), z, 1);
			// No path at all (the pathfinder can fail for a moment, e.g. mid-jump) is no news: keep any siege going.
			if (direct == null ? siegeTarget == null : direct.canReach()) {
				if (siegeTarget != null) {
					WardCoreDebug.log("{} found a way to Ward Core {}", WardCoreDebug.describe(mob),
							WardCoreDebug.describe(corePos));
					siegeTarget = null;
					resetProgress();
				}
				if (direct != null) {
					mob.getNavigation().moveTo(direct, SPEED);
				} else {
					mob.getNavigation().moveTo(x, corePos.getY(), z, SPEED);
				}
				return;
			}
			if (siegeTarget == null) {
				// Here direct is non-null: a null path with no siege going returned above.
				startSiege(Objects.requireNonNull(direct));
			}
		}
		Vec3 target = Objects.requireNonNull(siegeTarget);
		mob.getNavigation().moveTo(target.x, target.y, target.z, SPEED);
	}

	/**
	 * The core is walled off: {@code partial} ends at the closest the mob can get, which says roughly how far
	 * out the walls are. The mob picks its bearing around the core near the side it is on.
	 */
	private void startSiege(Path partial) {
		Node end = partial.getEndNode();
		Vec3 core = Vec3.atCenterOf(corePos);
		Vec3 from = end != null ? Vec3.atCenterOf(end.asBlockPos()) : mob.position();
		// Never farther out than the mob already is: a path up out of a cave under the base can end farther out than
		// where it starts, and the mob would count as inside the walls at once and start over every tick.
		siegeRadius = Math.max(1.5, Math.min(horizontalDistance(from, core), horizontalDistance(mob.position(), core)));
		siegeBearing = pickSiegeBearing(bearingOf(mob.position()), Double.NaN);
		setSiegeTarget();
		WardCoreDebug.log("{} found Ward Core {} walled off; spreading out to bearing {}", WardCoreDebug.describe(mob),
				WardCoreDebug.describe(corePos), Math.round(Math.toDegrees(siegeBearing)));
	}

	/** Nothing to get through where the mob is: it moves round to another bearing. */
	private void turnSiegeBearing() {
		// Not logged: a mob that can't get through anywhere keeps doing this (logBlocked reports why, once).
		siegeBearing = pickSiegeBearing(bearingOf(mob.position()), siegeBearing);
		setSiegeTarget();
	}

	private void setSiegeTarget() {
		siegeTarget = new Vec3(corePos.getX() + 0.5 + Math.cos(siegeBearing) * siegeRadius, corePos.getY(),
				corePos.getZ() + 0.5 + Math.sin(siegeBearing) * siegeRadius);
		repathCooldown = 0;
		resetProgress();
	}

	/**
	 * Picks a bearing within {@link #SIEGE_SPREAD} of {@code around}, as far as it can from the bearings other
	 * mobs besieging this core have taken (and at least {@link #SIEGE_MIN_TURN} from {@code avoid}, unless NaN).
	 */
	private double pickSiegeBearing(double around, double avoid) {
		List<Double> taken = otherSiegeBearings();
		double best = around + (mob.getRandom().nextBoolean() ? SIEGE_SPREAD : -SIEGE_SPREAD);
		double bestScore = -1.0;
		for (int i = 0; i < SIEGE_CANDIDATES; i++) {
			double bearing = around + (mob.getRandom().nextDouble() * 2.0 - 1.0) * SIEGE_SPREAD;
			if (!Double.isNaN(avoid) && angleBetween(bearing, avoid) < SIEGE_MIN_TURN) {
				continue;
			}
			double score = Math.PI;
			for (double other : taken) {
				score = Math.min(score, angleBetween(bearing, other));
			}
			if (score > bestScore) {
				bestScore = score;
				best = bearing;
			}
		}
		return best;
	}

	private List<Double> otherSiegeBearings() {
		double reach = siegeRadius + SIEGE_NEIGHBOUR_MARGIN;
		AABB area = new AABB(corePos).inflate(reach, SIEGE_NEIGHBOUR_MARGIN, reach);
		List<Double> bearings = new ArrayList<>();
		for (Mob other : mob.level().getEntitiesOfClass(Mob.class, area, other -> other != mob)) {
			WardCoreAttractGoal goal = find(other);
			if (goal != null && goal.siegeTarget != null && goal.corePos.equals(corePos)) {
				bearings.add(goal.siegeBearing);
			}
		}
		return bearings;
	}

	/** Bearing (radians) of {@code pos} seen from the core. */
	private double bearingOf(Vec3 pos) {
		return Math.atan2(pos.z - (corePos.getZ() + 0.5), pos.x - (corePos.getX() + 0.5));
	}

	private static double angleBetween(double a, double b) {
		return Math.abs(Math.IEEEremainder(a - b, 2.0 * Math.PI));
	}

	private static double horizontalDistance(Vec3 a, Vec3 b) {
		return Math.sqrt(Mth.square(a.x - b.x) + Mth.square(a.z - b.z));
	}

	// --- Getting stuck -------------------------------------------------------------------------------

	/** Where the mob is trying to get: its spot along the walls while it spreads out, otherwise the core. */
	private Vec3 progressTarget() {
		return siegeTarget != null ? siegeTarget : Vec3.atCenterOf(corePos);
	}

	private void resetProgress() {
		bestDistSqr = mob.distanceToSqr(progressTarget());
		noProgressTicks = 0;
	}

	/**
	 * Counts ticks the mob has not got any closer to where it is going (the core, or its spot along the
	 * walls); enough of them in a row means it is stuck.
	 */
	private boolean isStuck() {
		double distSqr = mob.distanceToSqr(progressTarget());
		if (distSqr < bestDistSqr - PROGRESS_EPSILON_SQR) {
			bestDistSqr = distSqr;
			noProgressTicks = 0;
			return false;
		}
		noProgressTicks++;
		return noProgressTicks >= (isFollowingFullPath() ? STUCK_TICKS_ON_PATH : STUCK_TICKS);
	}

	/** True while the mob is following a path that reaches the core itself. */
	private boolean isFollowingFullPath() {
		if (siegeTarget != null) {
			return false;
		}
		Path path = mob.getNavigation().getPath();
		return path != null && path.canReach() && !mob.getNavigation().isDone();
	}

	// --- Digging -------------------------------------------------------------------------------------

	/**
	 * Picks the next block to break on the way to the core: the column in front of the mob (toward the
	 * core along its main axis, then the other axis), plus headroom to climb up or the floor to drop down
	 * when the core is higher or lower. Returns null if there is nothing it can break.
	 */
	private @Nullable BlockPos findObstacle() {
		if (!canGrief()) {
			return null;
		}
		BlockPos feet = mob.blockPosition();
		int dx = corePos.getX() - feet.getX();
		int dy = corePos.getY() - feet.getY();
		int dz = corePos.getZ() - feet.getZ();
		int height = mobHeight();

		digFeet = feet;
		digDir = null;
		if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
			// Right beside or above/below the core: dig straight down toward it.
			if (dy < 0 && canBreak(feet.below())) {
				return feet.below();
			}
			if (dx == 0 && dz == 0) {
				return null;
			}
		}

		BlockPos found = null;
		for (Direction dir : directionsToCore(feet)) {
			found = findObstacleToward(feet, dir, dy, height);
			digDir = dir;
			if (found != null) {
				break;
			}
		}
		return found;
	}

	/** The way toward the core from {@code feet} along its main axis, then along the other axis (if any). */
	private List<Direction> directionsToCore(BlockPos feet) {
		int dx = corePos.getX() - feet.getX();
		int dz = corePos.getZ() - feet.getZ();
		Direction xDir = dx > 0 ? Direction.EAST : Direction.WEST;
		Direction zDir = dz > 0 ? Direction.SOUTH : Direction.NORTH;
		boolean xFirst = Math.abs(dx) >= Math.abs(dz);
		Direction primary = xFirst ? xDir : zDir;
		Direction secondary = xFirst ? (dz != 0 ? zDir : null) : (dx != 0 ? xDir : null);
		return secondary != null ? List.of(primary, secondary) : List.of(primary);
	}

	private int dyToCore(BlockPos feet) {
		return corePos.getY() - feet.getY();
	}

	private int mobHeight() {
		return Math.max(1, Mth.ceil(mob.getBbHeight()));
	}

	private @Nullable BlockPos findObstacleToward(BlockPos feet, Direction dir, int dy, int height) {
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
		if (state.isAir() || state.getCollisionShape(level, pos).isEmpty()) {
			return false;
		}
		if (state.is(BlockTags.CLIMBABLE)) {
			// Ladders and the like: a way up (often a builder's), not a wall.
			return false;
		}
		if (role == Role.SAPPER) {
			// Creepers can't tell what a wall is made of: they blow up at any of it, even if the blast won't
			// break it.
			return true;
		}
		if (state.getDestroySpeed(level, pos) < 0.0F) {
			return false;
		}
		if (role == Role.MOVER) {
			return canLift(state);
		}
		return !state.is(ModTags.WARD_CORE_MOB_PROOF);
	}

	/**
	 * Endermen can lift mob-proof blocks too, but not ones in {@link ModTags#WARD_CORE_ENDERMAN_PROOF}, ones
	 * that hold contents (chests, etc.) or half of a two-block thing (doors, beds), since those can't be
	 * carried whole.
	 */
	private static boolean canLift(BlockState state) {
		return !state.is(ModTags.WARD_CORE_ENDERMAN_PROOF)
				&& !state.hasBlockEntity()
				&& !state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
				&& !state.hasProperty(BlockStateProperties.BED_PART);
	}

	private void startBreaking(BlockPos pos) {
		Level level = mob.level();
		float hardness = level.getBlockState(pos).getDestroySpeed(level, pos);
		breakPos = pos.immutable();
		breakTicks = 0;
		breakTime = switch (role) {
			case MOVER -> ENDERMAN_LIFT_TICKS;
			case ARCHER -> Math.max(MIN_BREAK_TICKS,
					Mth.ceil(hardness * BREAK_TICKS_PER_HARDNESS * SKELETON_BREAK_MULTIPLIER));
			case BREACHER -> Math.max(MIN_BREAK_TICKS, Mth.ceil(hardness * BREAK_TICKS_PER_HARDNESS
					* (level.getBlockState(pos).is(BlockTags.MINEABLE_WITH_AXE) ? BREACHER_WOOD_MULTIPLIER
							: BREACHER_OTHER_MULTIPLIER)));
			default -> Math.max(MIN_BREAK_TICKS, Mth.ceil(hardness * BREAK_TICKS_PER_HARDNESS));
		};
		lastBreakStage = -1;
		mob.getNavigation().stop();
	}

	private void tickBreaking() {
		Level level = mob.level();
		BlockPos breakPos = this.breakPos;
		if (breakPos == null) {
			return;
		}
		if (!canBreak(breakPos) || !canGrief()
				|| mob.getBoundingBox().distanceToSqr(Vec3.atCenterOf(breakPos)) > BREAK_REACH_SQR) {
			cancelBreaking();
			endDigging();
			return;
		}
		if (wayOpened()) {
			// A way through has opened up (the wall is breached, or a door was opened): walk it instead.
			cancelBreaking();
			endDigging();
			return;
		}

		mob.getNavigation().stop();
		mob.getLookControl().setLookAt(breakPos.getX() + 0.5, breakPos.getY() + 0.5, breakPos.getZ() + 0.5);

		if (role == Role.MOVER) {
			if (++breakTicks >= breakTime) {
				BlockPos cleared = breakPos;
				lift(cleared);
				this.breakPos = null;
				breakTicks = 0;
				onCleared(cleared);
			}
			return;
		}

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
			BlockPos cleared = breakPos;
			WardCoreDebug.log("{} broke {} ({} ticks)", WardCoreDebug.describe(mob), WardCoreDebug.describe(state, cleared),
					breakTime);
			level.destroyBlock(cleared, true, mob);
			cancelBreaking();
			onCleared(cleared);
		}
	}

	/**
	 * Keeps a tunnelling mob going after it clears a block: the rest of the column ahead comes straight
	 * after, and once that is open the mob steps into it ({@link #tickAdvance}) rather than waiting to get
	 * stuck again and pathing from scratch.
	 */
	private void onCleared(BlockPos cleared) {
		rememberDug(cleared);
		if (!digging) {
			endDigging();
			return;
		}
		Direction dir = digDir;
		if (dir != null) {
			BlockPos feet = mob.blockPosition();
			if (Objects.equals(feet, digFeet)) {
				BlockPos next = findObstacleToward(feet, dir, dyToCore(feet), mobHeight());
				if (next != null) {
					startBreaking(next);
					return;
				}
			}
		}
		startAdvance();
	}

	/** Heads into the gap just opened (or lets the mob drop, after digging down). */
	private void startAdvance() {
		advanceTicks = ADVANCE_TICKS;
		Direction dir = digDir;
		BlockPos from = digFeet;
		if (dir == null || from == null) {
			return;
		}
		BlockPos front = from.relative(dir);
		double x = front.getX() + 0.5;
		double y = front.getY() + (dyToCore(from) > 0 ? 1 : 0);
		double z = front.getZ() + 0.5;
		if (!mob.getNavigation().moveTo(x, y, z, SPEED)) {
			mob.getMoveControl().setWantedPosition(x, y, z, SPEED);
		}
	}

	/**
	 * Stepping into the gap: as soon as the mob is in a new block (or runs out of time) it picks the next
	 * block in its way and starts on it. With nothing left in its way, it goes back to walking.
	 */
	private void tickAdvance() {
		advanceTicks--;
		if (wayOpened()) {
			endDigging();
			return;
		}
		// On the ground in a new block: mid-jump up a step doesn't count yet.
		boolean moved = !Objects.equals(mob.blockPosition(), digFeet) && mob.onGround();
		if (!moved && advanceTicks > 0) {
			return;
		}
		advanceTicks = 0;
		continueOn();
	}

	/**
	 * Picks the mob's next move after a step or a build: the next block in its way, a step up or down, or
	 * (builders) something to build. With none, it goes back to walking.
	 */
	private void continueOn() {
		if (role == Role.RAM) {
			Direction ram = findRamDirection();
			if (ram != null) {
				startRam(ram);
				return;
			}
		}
		if (role == Role.BUILDER) {
			Direction step = findRampStep();
			if (step != null) {
				takeStep(step);
				return;
			}
			if (startBuilding()) {
				return;
			}
		}
		BlockPos next = findObstacle();
		if (next != null) {
			startBreaking(next);
			return;
		}
		Direction step = findRampStep();
		if (step != null) {
			takeStep(step);
		} else {
			endDigging();
		}
	}

	/** Steps from where the mob stands one block {@code dir}: up onto a step, or off the edge of a drop. */
	private void takeStep(Direction dir) {
		rampsTaken.put(mob.blockPosition().immutable(), mob.level().getGameTime());
		digFeet = mob.blockPosition();
		digDir = dir;
		startAdvance();
	}

	/**
	 * When the core is higher or lower than the mob and there is nothing in its way to dig, a step up or
	 * down it can take toward the core: a free step up (solid block in front, room above it), or a drop of
	 * at most {@link #MAX_RAMP_DROP} blocks onto a floor. Never into lava or fire. Null if there is none.
	 */
	private @Nullable Direction findRampStep() {
		BlockPos feet = mob.blockPosition();
		int dy = dyToCore(feet);
		boolean besideCore = Math.abs(corePos.getX() - feet.getX()) <= 1 && Math.abs(corePos.getZ() - feet.getZ()) <= 1;
		if (dy == 0 || besideCore || !mob.onGround()) {
			// Right above or below the core, digging straight down (or reaching up) is the way.
			return null;
		}
		long now = mob.level().getGameTime();
		rampsTaken.values().removeIf(taken -> now - taken > RAMP_REPEAT_TICKS);
		if (rampsTaken.containsKey(feet)) {
			return null;
		}
		for (Direction dir : directionsToCore(feet)) {
			if (dy > 0 ? canStepUp(feet, dir) : canStepDown(feet, dir)) {
				return dir;
			}
		}
		return null;
	}

	private boolean canStepUp(BlockPos feet, Direction dir) {
		BlockPos front = feet.relative(dir);
		int height = mobHeight();
		if (!isSolid(front) || isSolid(feet.above(height))) {
			return false;
		}
		for (int i = 1; i <= height; i++) {
			if (isSolid(front.above(i)) || isHazard(front.above(i))) {
				return false;
			}
		}
		return true;
	}

	private boolean canStepDown(BlockPos feet, Direction dir) {
		BlockPos front = feet.relative(dir);
		for (int i = 0; i < mobHeight(); i++) {
			if (isSolid(front.above(i)) || isHazard(front.above(i))) {
				return false;
			}
		}
		if (isSolid(front.below())) {
			// Level ground ahead: no drop to take (walking on is up to the mob's path).
			return false;
		}
		for (int d = 1; d <= MAX_RAMP_DROP + 1; d++) {
			BlockPos pos = front.below(d);
			if (isHazard(pos)) {
				return false;
			}
			if (isSolid(pos)) {
				return d >= 2;
			}
		}
		return false;
	}

	private boolean isSolid(BlockPos pos) {
		Level level = mob.level();
		return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	private boolean isHazard(BlockPos pos) {
		Level level = mob.level();
		BlockState state = level.getBlockState(pos);
		return state.is(Blocks.LAVA) || state.is(BlockTags.FIRE)
				|| state.is(Blocks.MAGMA_BLOCK) || state.is(BlockTags.CAMPFIRES);
	}

	/**
	 * Rechecks the way to the core every so often while tunnelling; true once there is a full path, which
	 * ends the tunnelling. Not if the mob started tunnelling while it had a full path (one it could not
	 * actually get along), or it would keep dropping the wall for that same path.
	 */
	private boolean wayOpened() {
		if (!digging || dugFromFullPath || --repathCooldown > 0) {
			return false;
		}
		repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
		Path path = mob.getNavigation().createPath(corePos.getX() + 0.5, corePos.getY(), corePos.getZ() + 0.5, 1);
		return path != null && path.canReach() && endsInReach(path);
	}

	/**
	 * Whether a mob at the end of {@code path} could strike the core ({@link #inReach}, near enough). The
	 * pathfinder counts a path ending a block or two off the core as reaching it, e.g. on top of a box built
	 * round the core: a mob that stopped digging for that path would only get stuck there and dig again.
	 */
	private boolean endsInReach(Path path) {
		Node end = path.getEndNode();
		if (end == null) {
			return false;
		}
		double width = mob.getBbWidth() / 2.0;
		Vec3 feet = Vec3.atBottomCenterOf(end.asBlockPos());
		AABB box = new AABB(feet.x - width, feet.y, feet.z - width, feet.x + width, feet.y + mob.getBbHeight(), feet.z + width);
		return box.inflate(1.0, 0.5, 1.0).intersects(new AABB(corePos));
	}

	/** Stops tunnelling and goes back to walking, pathing again right away. */
	private void endDigging() {
		if (digging) {
			WardCoreDebug.log("{} stopped digging", WardCoreDebug.describe(mob));
		}
		digging = false;
		dugFromFullPath = false;
		advanceTicks = 0;
		resetProgress();
		repathCooldown = 0;
		// The way may be open now: check for a way straight to the core on the next repath.
		siegeRecheck = 0;
	}

	private void rememberDug(BlockPos pos) {
		dugOut.remove(pos);
		dugOut.add(pos.immutable());
		if (dugOut.size() > DUG_MEMORY) {
			Iterator<BlockPos> oldest = dugOut.iterator();
			oldest.next();
			oldest.remove();
		}
	}

	private void cancelBreaking() {
		BlockPos breaking = breakPos;
		if (breaking != null) {
			mob.level().destroyBlockProgress(mob.getId(), breaking, -1);
			breakPos = null;
		}
		breakTicks = 0;
	}

	// --- Ravagers ramming walls ----------------------------------------------------------------------

	/**
	 * Ravagers: the way toward the core (main axis first) with a wall in front of the mob it could smash
	 * through, or null if there is none.
	 */
	private @Nullable Direction findRamDirection() {
		if (!canGrief()) {
			return null;
		}
		for (Direction dir : directionsToCore(mob.blockPosition())) {
			for (BlockPos pos : ramFace(dir)) {
				if (canBreak(pos)) {
					return dir;
				}
			}
		}
		return null;
	}

	/**
	 * The face of wall a ravager rams going {@code dir}: the layer of blocks just past the front of its hitbox,
	 * three wide (its width, rounded up either side of its middle) and as tall as it is. When the core is
	 * higher it rams one block up, leaving the bottom row as a step to climb.
	 */
	private List<BlockPos> ramFace(Direction dir) {
		AABB box = mob.getBoundingBox();
		int plane = switch (dir) {
			case EAST -> Mth.ceil(box.maxX - 1.0E-3);
			case WEST -> Mth.floor(box.minX + 1.0E-3) - 1;
			case SOUTH -> Mth.ceil(box.maxZ - 1.0E-3);
			default -> Mth.floor(box.minZ + 1.0E-3) - 1;
		};
		BlockPos feet = mob.blockPosition();
		boolean alongX = dir.getAxis() == Direction.Axis.X;
		int middle = alongX ? feet.getZ() : feet.getX();
		int bottom = feet.getY() + (dyToCore(feet) > 0 ? 1 : 0);
		int height = mobHeight();
		List<BlockPos> face = new ArrayList<>(3 * height);
		for (int y = bottom; y < bottom + height; y++) {
			for (int side = middle - 1; side <= middle + 1; side++) {
				face.add(alongX ? new BlockPos(plane, y, side) : new BlockPos(side, y, plane));
			}
		}
		return face;
	}

	/** Starts a ram at the wall {@code dir} of the mob: it backs off for a run-up first. */
	private void startRam(Direction dir) {
		digFeet = mob.blockPosition();
		digDir = dir;
		ramPhase = RamPhase.BACK_UP;
		ramTicks = 0;
		ramFrom = mob.position();
		Vec3 back = ramFrom.add(-dir.getStepX() * RAM_RUN_UP, 0.0, -dir.getStepZ() * RAM_RUN_UP);
		if (!mob.getNavigation().moveTo(back.x, back.y, back.z, SPEED)) {
			mob.getNavigation().stop();
			mob.getMoveControl().setWantedPosition(back.x, back.y, back.z, SPEED);
		}
	}

	/**
	 * Backs off (until it has its run-up, can go no farther, or runs out of time), roars and charges, smashes
	 * the wall when it hits it, then stands dazed a moment before ramming again or going on through the hole.
	 */
	private void tickRam() {
		Direction dir = digDir;
		RamPhase phase = ramPhase;
		if (dir == null || phase == null || !canGrief()) {
			cancelRam();
			endDigging();
			return;
		}
		ramTicks++;
		// Aim past the wall, so the charge keeps pushing until it hits.
		Vec3 aim = ramFrom.add(dir.getStepX() * RAM_RUN_UP, 0.0, dir.getStepZ() * RAM_RUN_UP);
		mob.getLookControl().setLookAt(aim.x, mob.getEyeY(), aim.z);
		switch (phase) {
			case BACK_UP -> {
				boolean backedOff = horizontalDistance(mob.position(), ramFrom) >= RAM_RUN_UP - 0.5;
				boolean cantBackOff = ramTicks > 5 && mob.getNavigation().isDone() && !backedOff;
				if (backedOff || cantBackOff || ramTicks >= RAM_BACK_UP_TICKS) {
					mob.getNavigation().stop();
					ramPhase = RamPhase.CHARGE;
					ramTicks = 0;
					mob.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.RAVAGER_ROAR,
							SoundSource.HOSTILE, 1.0F, 1.0F);
					WardCoreDebug.log("{} charging {} ({} block run-up)", WardCoreDebug.describe(mob), dir,
							String.format("%.1f", horizontalDistance(mob.position(), ramFrom)));
				}
			}
			case CHARGE -> {
				if (hitsWall(dir)) {
					smash(dir);
					mob.getNavigation().stop();
					ramPhase = RamPhase.RECOVER;
					ramTicks = 0;
				} else if (ramTicks >= RAM_CHARGE_TICKS) {
					WardCoreDebug.log("{} charged {} but hit nothing", WardCoreDebug.describe(mob), dir);
					cancelRam();
					endDigging();
				} else {
					mob.getMoveControl().setWantedPosition(aim.x, mob.getY(), aim.z, RAM_CHARGE_SPEED);
				}
			}
			case RECOVER -> {
				mob.getNavigation().stop();
				if (ramTicks >= RAM_RECOVER_TICKS) {
					ramPhase = null;
					ramTicks = 0;
					// Ram again if there is still wall in front; otherwise on through the hole.
					continueOn();
				}
			}
		}
	}

	/** True when the charging mob has reached the wall in front of it. */
	private boolean hitsWall(Direction dir) {
		AABB reach = mob.getBoundingBox().expandTowards(dir.getStepX() * RAM_CONTACT, 0.0, dir.getStepZ() * RAM_CONTACT);
		for (BlockPos pos : ramFace(dir)) {
			if (isSolid(pos) && (mob.horizontalCollision || reach.intersects(new AABB(pos)))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The blow: every block in the face in front of the mob that it could break takes {@link #RAM_POWER} of
	 * damage, and those whose damage now adds up to their hardness break (most at the first blow).
	 */
	private void smash(Direction dir) {
		Level level = mob.level();
		level.broadcastEntityEvent(mob, RAVAGER_ATTACK_EVENT);
		if (ramDamage.size() > DUG_MEMORY) {
			ramDamage.clear();
		}
		int broken = 0;
		int cracked = 0;
		for (BlockPos pos : ramFace(dir)) {
			if (!canBreak(pos)) {
				continue;
			}
			BlockState state = level.getBlockState(pos);
			float hardness = state.getDestroySpeed(level, pos);
			float damage = ramDamage.merge(pos, RAM_POWER, Float::sum);
			if (damage >= hardness) {
				ramDamage.remove(pos);
				level.destroyBlockProgress(crackId(pos), pos, -1);
				level.destroyBlock(pos, true, mob);
				rememberDug(pos);
				broken++;
			} else {
				level.destroyBlockProgress(crackId(pos), pos, Math.clamp((int) (damage / hardness * 10.0F), 0, 9));
				BlockSoundSet sounds = state.getSounds(level);
				sounds.hitSound().ifPresent(hit -> level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5,
						pos.getZ() + 0.5, hit, SoundSource.HOSTILE, sounds.volume(), sounds.pitch() * 0.5F));
				cracked++;
			}
		}
		WardCoreDebug.log("{} rammed the wall {}: {} broken, {} cracked", WardCoreDebug.describe(mob), dir, broken,
				cracked);
	}

	/** A crack id of its own for each block a ravager cracks (negative, so it is never an entity's). */
	private int crackId(BlockPos pos) {
		return Objects.hash(mob.getId(), pos) | Integer.MIN_VALUE;
	}

	private void cancelRam() {
		if (ramPhase != null) {
			ramPhase = null;
			mob.getNavigation().stop();
		}
		ramTicks = 0;
	}

	// --- Witches backing the others up ---------------------------------------------------------------

	/**
	 * Support mobs: with the core in sight and range, stands still and throws potions at it. Otherwise throws
	 * a potion at an ally that needs one, and keeps up with the ally nearest the core
	 * (stopping {@link #SUPPORT_FOLLOW_DISTANCE} short of it, and never closer than {@link #SUPPORT_STANDOFF}
	 * to the core). With no ally in range it heads for the core, the same as any mob, and waits at the
	 * standoff. It never digs, builds or strikes the core.
	 */
	private void tickSupport() {
		if (throwCooldown > 0) {
			throwCooldown--;
		}
		boolean drinking = mob instanceof Witch witch && witch.isDrinkingPotion();
		boolean coreInSight = canPotionCore();
		if (throwCooldown <= 0 && !drinking) {
			SupportThrow pick = coreInSight ? null : pickSupportThrow();
			if (coreInSight) {
				throwPotionAtCore();
				throwCooldown = SUPPORT_THROW_INTERVAL;
			} else if (pick != null) {
				throwPotion(pick);
				throwCooldown = SUPPORT_THROW_INTERVAL;
			} else {
				// Nobody needs anything: look again shortly rather than every tick.
				throwCooldown = REPATH_INTERVAL;
			}
		}

		Vec3 core = Vec3.atCenterOf(corePos);
		if (coreInSight) {
			// Stands its ground and keeps throwing at the core.
			mob.getNavigation().stop();
			mob.getLookControl().setLookAt(core.x, core.y, core.z);
			return;
		}
		boolean atStandoff = mob.distanceToSqr(core) < SUPPORT_STANDOFF * SUPPORT_STANDOFF;
		Mob front = frontAlly();
		if (front != null) {
			travelling = false;
			waypoint = null;
			mob.getLookControl().setLookAt(front);
			if (atStandoff || mob.distanceToSqr(front) < SUPPORT_FOLLOW_DISTANCE * SUPPORT_FOLLOW_DISTANCE) {
				mob.getNavigation().stop();
			} else if (--repathCooldown <= 0) {
				repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
				mob.getNavigation().moveTo(front, SPEED);
			}
			return;
		}

		travelling = isBeyondPathRange();
		if (travelling) {
			tickTravel();
			return;
		}
		waypoint = null;
		mob.getLookControl().setLookAt(core.x, core.y, core.z);
		if (atStandoff) {
			mob.getNavigation().stop();
		} else if (--repathCooldown <= 0) {
			repathCooldown = adjustedTickDelay(REPATH_INTERVAL);
			mob.getNavigation().moveTo(core.x, corePos.getY(), core.z, SPEED);
		}
	}

	/** True when {@code other} is another mob this core is calling right now. */
	private boolean isAlly(Mob other) {
		if (other == mob || !other.isAlive()) {
			return false;
		}
		WardCoreAttractGoal goal = find(other);
		return goal != null && goal.corePos.equals(corePos) && other.level().getGameTime() <= goal.luredUntil;
	}

	/** The ally (other than a support mob) within the mob's follow range that is nearest the core; null if none. */
	private @Nullable Mob frontAlly() {
		Vec3 core = Vec3.atCenterOf(corePos);
		Mob front = null;
		double frontDistSqr = Double.MAX_VALUE;
		for (Mob ally : mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(followRange()), this::isAlly)) {
			if (Role.of(ally) == Role.SUPPORT) {
				continue;
			}
			double distSqr = ally.distanceToSqr(core);
			if (distSqr < frontDistSqr) {
				front = ally;
				frontDistSqr = distSqr;
			}
		}
		return front;
	}

	/**
	 * The most needed throw at an ally the mob can see within range: healing for a hurt one first, then fire
	 * resistance for a burning one, then swiftness for one without it. Ties go to the ally nearest the core.
	 */
	private @Nullable SupportThrow pickSupportThrow() {
		Vec3 core = Vec3.atCenterOf(corePos);
		SupportThrow best = null;
		for (Mob ally : mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(SUPPORT_THROW_RANGE),
				this::isAlly)) {
			double dist = mob.distanceTo(ally);
			if (dist < SUPPORT_MIN_THROW || dist > SUPPORT_THROW_RANGE || !mob.getSensing().hasLineOfSight(ally)) {
				continue;
			}
			SupportThrow need = supportNeed(ally);
			if (need != null && (best == null || need.need() > best.need()
					|| (need.need() == best.need() && ally.distanceToSqr(core) < best.ally().distanceToSqr(core)))) {
				best = need;
			}
		}
		return best;
	}

	/** What {@code ally} most needs thrown at it, if anything. */
	private @Nullable SupportThrow supportNeed(Mob ally) {
		if (ally.getMaxHealth() - ally.getHealth() >= SUPPORT_HEAL_MISSING) {
			// Harming heals the undead (and healing hurts them).
			if (!ally.isInvertedHealAndHarm()) {
				return new SupportThrow(ally, Potions.HEALING, 3);
			}
			if (harmingIsSafe(ally)) {
				return new SupportThrow(ally, Potions.HARMING, 3);
			}
		}
		if (ally.isOnFire() && !ally.hasEffect(MobEffects.FIRE_RESISTANCE)) {
			return new SupportThrow(ally, Potions.FIRE_RESISTANCE, 2);
		}
		if (!ally.hasEffect(MobEffects.SPEED)) {
			return new SupportThrow(ally, Potions.SWIFTNESS, 1);
		}
		return null;
	}

	/** True when a splash of harming on {@code target} would hurt neither this mob nor a living (not undead) ally. */
	private boolean harmingIsSafe(Mob target) {
		return harmingIsSafe(target.getBoundingBox());
	}

	private boolean harmingIsSafe(AABB target) {
		AABB splash = target.inflate(SUPPORT_HARMING_CLEARANCE, 2.5, SUPPORT_HARMING_CLEARANCE);
		return mob.level().getEntitiesOfClass(Mob.class, splash,
				other -> !other.isInvertedHealAndHarm() && (other == mob || isAlly(other))).isEmpty();
	}

	/** Support: true while the core is within throwing range and in plain sight (rechecked every few ticks). */
	private boolean canPotionCore() {
		Vec3 eyes = mob.getEyePosition();
		if (eyes.distanceToSqr(Vec3.atCenterOf(corePos)) > SUPPORT_THROW_RANGE * SUPPORT_THROW_RANGE) {
			seesCore = false;
			return false;
		}
		if (mob.tickCount % LINE_OF_SIGHT_INTERVAL == 0) {
			seesCore = hasClearLine(eyes);
		}
		return seesCore;
	}

	/**
	 * Lobs a splash potion at the core: a direct hit knocks it out, like an arrow
	 * ({@link com.scryhat.basedefense.block.WardCoreBlock}). Harming, or weakness when harming would splash a
	 * living ally (or the thrower) near the core: either does the job, and weakness hurts nobody on its side.
	 */
	private void throwPotionAtCore() {
		Holder<Potion> potion = harmingIsSafe(new AABB(corePos)) ? Potions.HARMING : Potions.WEAKNESS;
		Vec3 aim = Vec3.atCenterOf(corePos);
		throwPotionAt(aim, potion);
		WardCoreDebug.log("{} threw {} at Ward Core {}", WardCoreDebug.describe(mob), potion.getRegisteredName(),
				WardCoreDebug.describe(corePos));
	}

	/** Lobs a splash potion at the ally, leading it the way a vanilla witch leads its target. */
	private void throwPotion(SupportThrow pick) {
		Mob ally = pick.ally();
		Vec3 motion = ally.getDeltaMovement();
		mob.getLookControl().setLookAt(ally);
		throwPotionAt(new Vec3(ally.getX() + motion.x, ally.getEyeY() - 1.1, ally.getZ() + motion.z), pick.potion());
		WardCoreDebug.log("{} threw {} at {}", WardCoreDebug.describe(mob), pick.potion().getRegisteredName(),
				WardCoreDebug.describe(ally));
	}

	/** Throws a splash potion to land at {@code aim}, the way a vanilla witch throws one at its target. */
	private void throwPotionAt(Vec3 aim, Holder<Potion> potion) {
		ServerLevel level = getServerLevel(mob);
		double dx = aim.x - mob.getX();
		double dy = aim.y - mob.getY();
		double dz = aim.z - mob.getZ();
		double flat = Math.sqrt(dx * dx + dz * dz);
		float uncertainty = mob instanceof RangedAttackMob ranged ? ranged.rangedAttackUncertainty(level) : 8.0F;
		Projectile.spawnProjectileUsingShoot(ThrownSplashPotion::new, level,
				PotionContents.createItemStack(Items.SPLASH_POTION, potion), mob, dx, dy + flat * 0.2, dz,
				flat <= 2.0 ? 0.45F : 0.75F, uncertainty);
		if (!mob.isSilent()) {
			level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WITCH_THROW, mob.getSoundSource(), 1.0F,
					0.8F + mob.getRandom().nextFloat() * 0.4F);
		}
	}

	// --- Pillagers building --------------------------------------------------------------------------

	/**
	 * Builders: starts on something to put up toward the core from where the mob stands: ladders up a wall in
	 * its way, or a plank across (or ladders down) a gap ahead. Open ground toward the core either way comes
	 * first: the mob steps onto it instead of building. False if there is nothing to build here, it can't be
	 * built, or the mob hasn't enough left to build it.
	 */
	private boolean startBuilding() {
		if (!canGrief() || !mob.onGround()) {
			return false;
		}
		BuilderSupply supply = BuilderSupply.of(mob);
		if (supply.planks() == 0 && supply.ladders() == 0) {
			return false;
		}
		BlockPos feet = mob.blockPosition();
		if (feet.getX() == corePos.getX() && feet.getZ() == corePos.getZ()) {
			// Right above or below the core: nothing to build toward.
			return false;
		}
		List<Direction> dirs = directionsToCore(feet);
		if (!rampsTaken.containsKey(feet)) {
			for (Direction dir : dirs) {
				BlockPos front = feet.relative(dir);
				if (isClear(front, mobHeight()) && isSolid(front.below())) {
					// Open ground one way toward the core: walk on rather than build along the edge of a gap
					// (or step off the ladder it just climbed onto the wall top).
					takeStep(dir);
					return true;
				}
			}
		}
		for (Direction dir : dirs) {
			if (planLadderUp(feet, dir, supply)) {
				buildFrom = feet;
				placeCooldown = PLACE_TICKS;
				mob.getNavigation().stop();
				BuilderSupply.show(mob, placeItem);
				return true;
			}
		}
		for (Direction dir : dirs) {
			if (planGapCrossing(feet, dir, supply)) {
				buildFrom = feet;
				placeCooldown = PLACE_TICKS;
				mob.getNavigation().stop();
				BuilderSupply.show(mob, placeItem);
				return true;
			}
		}
		return false;
	}

	/**
	 * A wall in the way {@code dir}: plans ladders up it, in the mob's own column against the wall, as high as
	 * the lowest spot on the wall the mob can stand on. False if there is no wall, or the ladder can't go up
	 * all the way (something overhead, a gap in the wall's face, too tall, too few ladders).
	 */
	private boolean planLadderUp(BlockPos feet, Direction dir, BuilderSupply supply) {
		BlockPos front = feet.relative(dir);
		int height = mobHeight();
		if (isClear(front, height)) {
			return false;
		}
		int top = -1;
		for (int h = 1; h <= MAX_CLIMB && top < 0; h++) {
			BlockPos overhead = feet.above(h + height - 1);
			if (isSolid(overhead) || isHazard(overhead)) {
				return false;
			}
			if (isSolid(front.above(h - 1)) && isClear(front.above(h), height)) {
				top = h;
			}
		}
		if (top < 0) {
			return false;
		}
		BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, dir.getOpposite());
		List<BlockPos> ladders = new ArrayList<>();
		for (int k = 0; k < top; k++) {
			BlockPos pos = feet.above(k);
			if (mob.level().getBlockState(pos).equals(ladder)) {
				continue;
			}
			if (!canPlace(pos, ladder)) {
				return false;
			}
			ladders.add(pos.immutable());
		}
		if (ladders.size() > supply.ladders()) {
			return false;
		}
		startBuild(BuildKind.LADDER_UP, ladders, ladder, Items.LADDER, front.above(top),
				ladders.size() * PLACE_TICKS + top * CLIMB_TICKS_PER_BLOCK);
		WardCoreDebug.log("{} putting up {} ladders to climb {} blocks toward Ward Core {}", WardCoreDebug.describe(mob),
				ladders.size(), top, WardCoreDebug.describe(corePos));
		return true;
	}

	/**
	 * A gap ahead {@code dir} (no floor in front of the mob): with the core lower and solid ground too far
	 * down to jump to, plans ladders down the gap's near side; otherwise a plank to bridge it. False if there
	 * is no gap, or it can't (or hasn't the blocks to) build either.
	 */
	private boolean planGapCrossing(BlockPos feet, Direction dir, BuilderSupply supply) {
		BlockPos front = feet.relative(dir);
		if (!isClear(front, mobHeight()) || isSolid(front.below())) {
			return false;
		}
		Level level = mob.level();
		int depth = 0;
		for (int d = 1; d <= MAX_CLIMB + 1; d++) {
			BlockPos pos = front.below(d);
			if (isHazard(pos) || !level.getFluidState(pos).isEmpty()) {
				// Lava, fire, water: nothing to climb down to.
				break;
			}
			if (isSolid(pos)) {
				depth = d;
				break;
			}
		}
		if (dyToCore(feet) < 0 && depth > 0) {
			if (depth - 1 <= MAX_RAMP_DROP) {
				// A drop the mob can take: no need to build.
				return false;
			}
			if (planLadderDown(feet, dir, depth, supply)) {
				return true;
			}
		}
		BlockState plank = Blocks.OAK_PLANKS.defaultBlockState();
		BlockPos pos = front.below();
		if (supply.planks() == 0 || !canPlace(pos, plank)) {
			return false;
		}
		startBuild(BuildKind.BRIDGE, List.of(pos.immutable()), plank, Items.OAK_PLANKS, front, PLACE_TICKS);
		return true;
	}

	/** Ladders down the near side of a drop {@code depth} blocks to the floor ahead {@code dir}, top first. */
	private boolean planLadderDown(BlockPos feet, Direction dir, int depth, BuilderSupply supply) {
		BlockPos front = feet.relative(dir);
		BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, dir);
		List<BlockPos> ladders = new ArrayList<>();
		for (int k = 1; k < depth; k++) {
			BlockPos pos = front.below(k);
			if (mob.level().getBlockState(pos).equals(ladder)) {
				continue;
			}
			if (!canPlace(pos, ladder)) {
				return false;
			}
			ladders.add(pos.immutable());
		}
		if (ladders.size() > supply.ladders()) {
			return false;
		}
		startBuild(BuildKind.LADDER_DOWN, ladders, ladder, Items.LADDER, front.below(depth - 1),
				ladders.size() * PLACE_TICKS + depth * CLIMB_TICKS_PER_BLOCK);
		WardCoreDebug.log("{} hanging {} ladders to climb down {} blocks toward Ward Core {}", WardCoreDebug.describe(mob),
				ladders.size(), depth - 1, WardCoreDebug.describe(corePos));
		return true;
	}

	private void startBuild(BuildKind kind, List<BlockPos> blocks, BlockState state, Item item, BlockPos goal,
			int ticks) {
		building = kind;
		toPlace.clear();
		toPlace.addAll(blocks);
		placeState = state;
		placeItem = item;
		buildGoal = goal.immutable();
		buildTicks = BUILD_TIMEOUT + ticks;
	}

	/**
	 * Puts the next block up once it is in reach (ladders hung down a drop are always in reach: they're let
	 * down from the top), and moves the mob along: up the ladder as it goes up, onto the plank, or down the
	 * ladder once it's all hung. Done once the mob stands where the build was taking it.
	 */
	private void tickBuilding() {
		BuildKind kind = Objects.requireNonNull(building);
		if (!canGrief() || --buildTicks <= 0) {
			WardCoreDebug.log("{} gave up building toward Ward Core {}", WardCoreDebug.describe(mob),
					WardCoreDebug.describe(corePos));
			cancelBuilding();
			endDigging();
			return;
		}
		Level level = mob.level();
		mob.getNavigation().stop();
		BlockPos next = toPlace.peekFirst();
		if (next != null) {
			mob.getLookControl().setLookAt(next.getX() + 0.5, next.getY() + 0.5, next.getZ() + 0.5);
			boolean inReach = kind == BuildKind.LADDER_DOWN
					|| mob.getBoundingBox().distanceToSqr(Vec3.atCenterOf(next)) <= BREAK_REACH_SQR;
			if (--placeCooldown <= 0 && inReach) {
				if (!level.getBlockState(next).equals(placeState)) {
					if (BuilderSupply.count(mob, placeItem) <= 0 || !canPlace(next, placeState)) {
						// Ran out, or something got in the way since it was planned.
						cancelBuilding();
						endDigging();
						return;
					}
					place(next);
				}
				toPlace.removeFirst();
				placeCooldown = PLACE_TICKS;
			}
		}

		if (kind == BuildKind.LADDER_UP) {
			// Pushing into the wall on a ladder climbs it, as high as the ladder goes so far.
			moveToward(buildGoal);
		} else if (toPlace.isEmpty()) {
			boolean onTheWayDown = kind == BuildKind.LADDER_DOWN && mob.getY() < buildFrom.getY() - 0.5;
			if (onTheWayDown) {
				// On the ladder: let it slide down. Pushing at the wall would climb it back up.
				mob.getMoveControl().setWait();
			} else {
				moveToward(buildGoal);
			}
		}

		if (toPlace.isEmpty() && mob.onGround() && arrived(kind)) {
			cancelBuilding();
			continueOn();
		}
	}

	private boolean arrived(BuildKind kind) {
		BlockPos at = mob.blockPosition();
		return switch (kind) {
			case BRIDGE -> at.equals(buildGoal);
			// Stepped off the ladder onto the wall top, not just standing at the top of the ladder.
			case LADDER_UP -> at.getY() >= buildGoal.getY() && at.getX() == buildGoal.getX() && at.getZ() == buildGoal.getZ();
			case LADDER_DOWN -> at.getY() <= buildGoal.getY();
		};
	}

	private void moveToward(BlockPos pos) {
		mob.getMoveControl().setWantedPosition(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, SPEED);
	}

	/** Room for the mob to stand at {@code pos}: nothing solid or hazardous there, or above it up to its height. */
	private boolean isClear(BlockPos pos, int height) {
		for (int i = 0; i < height; i++) {
			if (isSolid(pos.above(i)) || isHazard(pos.above(i))) {
				return false;
			}
		}
		return true;
	}

	/** Whether a builder can put {@code state} at {@code pos}: a free (or fluid) spot it can stand in, nobody in the way. */
	private boolean canPlace(BlockPos pos, BlockState state) {
		Level level = mob.level();
		return !pos.equals(corePos)
				&& level.getBlockState(pos).canBeReplaced()
				&& state.canSurvive(level, pos)
				// A ladder is thin enough not to bump the climber out of the way.
				&& (state.is(Blocks.LADDER) || level.isUnobstructed(state, pos, CollisionContext.empty()));
	}

	private void place(BlockPos pos) {
		Level level = mob.level();
		level.setBlockAndUpdate(pos, placeState);
		level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(mob, placeState));
		BlockSoundSet sounds = placeState.getSounds(level);
		sounds.placeSound().ifPresent(sound -> level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
				sound, SoundSource.HOSTILE, (sounds.volume() + 1.0F) / 2.0F, sounds.pitch() * 0.8F));
		mob.swingForAttack(InteractionHand.OFF_HAND);
		BuilderSupply.use(mob, placeItem);
		WardCoreDebug.log("{} placed {} ({} left)", WardCoreDebug.describe(mob), WardCoreDebug.describe(placeState, pos),
				BuilderSupply.count(mob, placeItem));
	}

	private void cancelBuilding() {
		building = null;
		toPlace.clear();
	}

	// --- Endermen moving blocks ----------------------------------------------------------------------

	/** The enderman takes the block at {@code pos} into its hands, leaving air behind. */
	private void lift(BlockPos pos) {
		if (!(mob instanceof Enderman enderman)) {
			return;
		}
		if (liftedFrom != null) {
			// Still holding the last block it lifted: set that one down first.
			setDownCarriedBlock();
		}
		Level level = mob.level();
		BlockState state = level.getBlockState(pos);
		BlockState own = enderman.getCarriedBlock();
		if (own != null) {
			// Already holding something of its own: put that down first.
			dropAsItem(own);
		}
		WardCoreDebug.log("{} lifted {}", WardCoreDebug.describe(mob), WardCoreDebug.describe(state, pos));
		level.removeBlock(pos, false);
		level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(mob, state));
		level.playSound(null, pos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 0.6F, 1.4F);
		enderman.setCarriedBlock(state);
		liftedFrom = pos.immutable();
		carryTicks = ENDERMAN_CARRY_TICKS;
	}

	/**
	 * Sets the lifted block down at a free spot near the enderman that is no closer to the core than the
	 * enderman is, so it doesn't wall up its own way. It keeps out of the tunnel it has dug when it can;
	 * deep in a thick wall, where the tunnel is the only room, it puts the block as far back down the
	 * tunnel as it can reach. With nowhere to put it, it drops the block as an item.
	 */
	private void setDownCarriedBlock() {
		BlockState carried = mob instanceof Enderman holder ? holder.getCarriedBlock() : null;
		if (!(mob instanceof Enderman enderman) || carried == null) {
			liftedFrom = null;
			return;
		}
		Level level = mob.level();
		BlockPos spot = findPlaceSpot(carried);
		if (spot != null) {
			BlockState placed = Block.updateFromNeighbourShapes(carried, level, spot);
			level.setBlockAndUpdate(spot, placed);
			level.gameEvent(GameEvent.BLOCK_PLACE, spot, GameEvent.Context.of(mob, placed));
			WardCoreDebug.log("{} set down {}{}", WardCoreDebug.describe(mob), WardCoreDebug.describe(placed, spot),
					dugOut.contains(spot) ? " (inside its own tunnel)" : "");
		} else {
			WardCoreDebug.log("{} had nowhere to set down {}; dropped it as an item", WardCoreDebug.describe(mob),
					BuiltInRegistries.BLOCK.getKey(carried.getBlock()));
			dropAsItem(carried);
		}
		enderman.setCarriedBlock(null);
		liftedFrom = null;
	}

	private @Nullable BlockPos findPlaceSpot(BlockState carried) {
		Level level = mob.level();
		BlockPos feet = mob.blockPosition();
		Vec3 core = Vec3.atCenterOf(corePos);
		double minDistSqr = Math.pow(Math.sqrt(mob.distanceToSqr(core)) + 1.0, 2);
		List<BlockPos> spots = new ArrayList<>();
		BlockPos farthestInTunnel = null;
		double farthestDistSqr = 0.0;
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-ENDERMAN_PLACE_RADIUS, -ENDERMAN_PLACE_HEIGHT, -ENDERMAN_PLACE_RADIUS),
				feet.offset(ENDERMAN_PLACE_RADIUS, ENDERMAN_PLACE_HEIGHT, ENDERMAN_PLACE_RADIUS))) {
			double distSqr = Vec3.atCenterOf(pos).distanceToSqr(core);
			if (Objects.equals(pos, liftedFrom) || distSqr < minDistSqr || !canPlaceAt(level, pos, carried)) {
				continue;
			}
			if (!dugOut.contains(pos)) {
				spots.add(pos.immutable());
			} else if (distSqr > farthestDistSqr) {
				farthestInTunnel = pos.immutable();
				farthestDistSqr = distSqr;
			}
		}
		return spots.isEmpty() ? farthestInTunnel : spots.get(mob.getRandom().nextInt(spots.size()));
	}

	/** Same test as a vanilla enderman setting a block down: open air on a full, solid block, nobody in the way. */
	private static boolean canPlaceAt(Level level, BlockPos pos, BlockState carried) {
		BlockPos below = pos.below();
		BlockState floor = level.getBlockState(below);
		return level.getBlockState(pos).isAir()
				&& !floor.isAir()
				&& !floor.is(Blocks.BEDROCK)
				&& floor.isCollisionShapeFullBlock(level, below)
				&& carried.canSurvive(level, pos)
				&& level.getEntities(null, AABB.unitCubeFromLowerCorner(Vec3.atLowerCornerOf(pos))).isEmpty();
	}

	private void dropAsItem(BlockState state) {
		Block.popResource(mob.level(), mob.blockPosition(), new ItemStack(state.getBlock()));
	}
}
