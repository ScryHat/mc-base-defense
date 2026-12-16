package com.scryhat.basedefense.block;

import com.scryhat.basedefense.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class WardCoreBlockEntity extends BlockEntity {
	/** Ticks of operation one fuel item provides (10 seconds while testing). */
	public static final int TICKS_PER_FUEL = 200;
	/** Most fuel items the core can hold at once. */
	public static final int MAX_FUEL_ITEMS = 64;
	public static final int MAX_FUEL_TICKS = TICKS_PER_FUEL * MAX_FUEL_ITEMS;
	/** How often (in ticks) to re-check the column above for sky access. */
	private static final int SKY_CHECK_INTERVAL = 20;

	private int fuelTicks;
	private boolean hasSky;
	private int tickCounter;

	public WardCoreBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.WARD_CORE, pos, state);
	}

	public static void serverTick(Level level, BlockPos pos, BlockState state, WardCoreBlockEntity core) {
		if (core.tickCounter++ % SKY_CHECK_INTERVAL == 0) {
			core.hasSky = hasSkyAccess(level, pos);
		}

		boolean powered = core.hasSky && core.fuelTicks > 0;
		if (powered) {
			core.fuelTicks--;
			core.setChanged();
			powered = core.fuelTicks > 0;
		}

		if (state.getValue(WardCoreBlock.POWERED) != powered) {
			level.setBlock(pos, state.setValue(WardCoreBlock.POWERED, powered), Block.UPDATE_ALL);
		}
	}

	/**
	 * Same rule as a beacon: every block between this one and the top of the world must let light through
	 * (glass, leaves, etc. are fine); bedrock is ignored so it works under the Nether ceiling's top layer.
	 */
	public static boolean hasSkyAccess(Level level, BlockPos pos) {
		int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
		BlockPos.MutableBlockPos cursor = pos.mutable();
		for (int y = pos.getY() + 1; y < top; y++) {
			cursor.setY(y);
			BlockState above = level.getBlockState(cursor);
			if (above.getLightDampening() >= 15 && !above.is(Blocks.BEDROCK)) {
				return false;
			}
		}
		return true;
	}

	/** Adds up to {@code items} fuel items and returns how many were actually accepted. */
	public int addFuel(int items) {
		int room = (MAX_FUEL_TICKS - fuelTicks) / TICKS_PER_FUEL;
		int accepted = Math.max(0, Math.min(items, room));
		if (accepted > 0) {
			fuelTicks += accepted * TICKS_PER_FUEL;
			setChanged();
		}
		return accepted;
	}

	public int getFuelTicks() {
		return fuelTicks;
	}

	public Component statusMessage() {
		int seconds = (fuelTicks + 19) / 20;
		String key;
		if (!hasSkyAccess(level, worldPosition)) {
			key = "block.basedefense.ward_core.status.no_sky";
		} else if (fuelTicks <= 0) {
			key = "block.basedefense.ward_core.status.no_fuel";
		} else {
			key = "block.basedefense.ward_core.status.powered";
		}
		return Component.translatable(key, seconds);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		fuelTicks = Math.clamp(input.getIntOr("fuel_ticks", 0), 0, MAX_FUEL_TICKS);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("fuel_ticks", fuelTicks);
	}
}
