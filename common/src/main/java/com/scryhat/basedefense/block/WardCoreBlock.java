package com.scryhat.basedefense.block;

import com.mojang.serialization.MapCodec;
import com.scryhat.basedefense.config.WaveSettings;
import com.scryhat.basedefense.debug.WardCoreDebug;
import com.scryhat.basedefense.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * A single-block core that runs on fuel and only operates with a clear view of the sky
 * (same rule as a beacon beam: nothing fully opaque above it, except bedrock).
 *
 * <p>Fuel is counted in waves: each fuel item (see {@link WaveSettings#fuel()}) pays for some number of
 * waves. Right-click with one to add it; sneak-right-click to add the whole stack. Right-click with an
 * empty hand to see its status.
 *
 * <p>Each wave the core holds out through banks rewards (see {@link WaveSettings#rewards()}), shown on the
 * sidebar of players nearby. The bank is paid out on top of the core when the run ends, or when a player
 * sneak-right-clicks it with an empty hand to cash out early (unused fuel stays; sneak-right-click again to
 * start a new run). A strike loses the bank along with the fuel.
 *
 * <p>While powered it calls every hostile mob within {@link WardCoreBlockEntity#ATTRACT_RADIUS} blocks to it.
 * If one reaches the core and strikes it, the core shuts off and all of its fuel is lost. Mobs go for a
 * nearby player they can see first, and dig through walls in their way to the core (see
 * {@link com.scryhat.basedefense.entity.ai.WardCoreAttractGoal}).
 *
 * <p>It also summons its own waves of mobs around it while powered (see {@link WardCoreWaves}), one per
 * wave of fuel, on a timer. The run ends once the last wave's time is up, or when the core is struck;
 * the next run starts over from wave 1.
 */
public class WardCoreBlock extends BaseEntityBlock {
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

	public WardCoreBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(POWERED, false));
	}

	/**
	 * Required up to Minecraft 26.2, gone (so no {@code @Override}) from 26.3. The game only uses it to describe block
	 * types in data reports.
	 */
	protected MapCodec<WardCoreBlock> codec() {
		return MapCodec.unit(this);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWERED);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new WardCoreBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null : createTickerHelper(type, ModBlockEntities.WARD_CORE, WardCoreBlockEntity::serverTick);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
			InteractionHand hand, BlockHitResult hit) {
		WaveSettings.FuelEntry fuel = WaveSettings.get().fuelFor(stack);
		if (fuel == null) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!(level.getBlockEntity(pos) instanceof WardCoreBlockEntity core)) {
			return InteractionResult.PASS;
		}

		int wanted = player.isShiftKeyDown() ? stack.getCount() : 1;
		int added = core.addFuel(fuel, wanted);
		if (added == 0) {
			player.sendOverlayMessage(Component.translatable("block.basedefense.ward_core.full"));
			return InteractionResult.FAIL;
		}
		if (!player.getAbilities().instabuild) {
			stack.shrink(added);
		}
		player.sendOverlayMessage(core.statusMessage());
		return InteractionResult.SUCCESS_SERVER;
	}

	/** An arrow (or other projectile) from a hostile mob that hits a powered core knocks it out. */
	@Override
	protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile) {
		if (level.isClientSide() || !(projectile.getOwner() instanceof Mob owner) || !(owner instanceof Enemy)) {
			return;
		}
		if (level.getBlockEntity(hit.getBlockPos()) instanceof WardCoreBlockEntity core && core.isPowered()) {
			WardCoreDebug.log("{} shot Ward Core {}", WardCoreDebug.describe(owner), WardCoreDebug.describe(hit.getBlockPos()));
			core.onStruck();
		}
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (level.getBlockEntity(pos) instanceof WardCoreBlockEntity core) {
			if (player.isShiftKeyDown() && core.cashOut()) {
				player.sendOverlayMessage(Component.translatable("block.basedefense.ward_core.cashed_out"));
			} else {
				if (player.isShiftKeyDown()) {
					core.start();
				}
				player.sendOverlayMessage(core.statusMessage());
			}
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
