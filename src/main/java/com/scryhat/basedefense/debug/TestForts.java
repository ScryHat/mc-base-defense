package com.scryhat.basedefense.debug;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.registry.ModBlocks;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Ready-made test forts, each built to test one thing, around an (unfueled) Ward Core.
 *
 * <p>{@code /basedefense fort <name> [<pos>]} builds one centred on {@code pos} (default: where the command
 * is run), the core at {@code pos} unless the fort puts it higher or lower, and saves it as layout
 * {@code <name>}, so {@code /basedefense layout load <name>} puts it back after mobs have been at it.
 * {@code /basedefense fort list} describes them.
 *
 * <p>Every fort fills the same box: {@value #RADIUS} blocks out from the core each way, {@value #DEPTH}
 * down and {@value #HEIGHT} up. Below ground is solid stone under a grass top; above it is cleared to air.
 * That keeps the whole fort inside the wave spawn ring (24 blocks out by default), so waves come at it from
 * open ground. A flat world works best: the ground around the box is left as it is.
 */
public final class TestForts {
	/** Blocks out from the core, each way, that a fort takes up. */
	public static final int RADIUS = 12;
	/** Blocks below and above ground level a fort takes up. */
	public static final int DEPTH = 12;
	public static final int HEIGHT = 12;

	/** Height of fort walls. */
	private static final int WALL = 5;

	private TestForts() {
	}

	/** A test fort: what it is called, what it tests, and how to build it. */
	private record Fort(String name, String tests, Consumer<Builder> build) {
	}

	private static final List<Fort> FORTS = List.of(
			new Fort("open", "the core on open ground: walking up, archers shooting, creepers blowing up in range",
					b -> b.core(0, 0, 0)),
			new Fort("wall", "a cobblestone wall, 5 high: diggers dig through, builders ladder up and down it",
					b -> {
						b.ring(6, 6, 0, WALL - 1, Blocks.COBBLESTONE);
						b.core(0, 0, 0);
					}),
			new Fort("obsidian_wall", "the same wall in mob-proof obsidian: only builders, endermen, creepers and spiders get in",
					b -> {
						b.ring(6, 6, 0, WALL - 1, Blocks.OBSIDIAN);
						b.core(0, 0, 0);
					}),
			new Fort("overhang", "a cobblestone wall with a lip jutting out at the top: builders can't ladder it and dig instead",
					b -> {
						b.ring(6, 6, 0, WALL - 1, Blocks.COBBLESTONE);
						b.ring(7, 7, WALL - 1, WALL - 1, Blocks.COBBLESTONE);
						b.core(0, 0, 0);
					}),
			new Fort("moat", "a water moat, 3 wide and 2 deep: swimming across, builders bridging",
					b -> {
						b.ring(5, 7, -2, -1, Blocks.WATER);
						b.core(0, 0, 0);
					}),
			new Fort("lava_moat", "a lava moat, 3 wide and 2 deep: builders bridging (the planks catch fire), creepers",
					b -> {
						b.ring(5, 7, -2, -1, Blocks.LAVA);
						b.core(0, 0, 0);
					}),
			new Fort("ravine", "a dry ravine, 3 wide and 10 deep, round the core: builders bridging, diggers climbing out",
					b -> {
						b.ring(5, 7, -10, -1, Blocks.AIR);
						b.core(0, 0, 0);
					}),
			new Fort("pillar", "the core on top of a 3x3 obsidian pillar, 6 high: builders laddering up, archers",
					b -> {
						b.fill(-1, 0, -1, 1, 5, 1, Blocks.OBSIDIAN);
						b.core(0, 6, 0);
					}),
			new Fort("pit", "the core at the bottom of a 5x5 pit, 6 deep: builders laddering down, diggers ramping down",
					b -> {
						b.fill(-2, -6, -2, 2, -1, 2, Blocks.AIR);
						b.core(0, -6, 0);
					}),
			new Fort("gauntlet", "a ravine, 2 wide and 10 deep, then a cobblestone wall, 5 high: a builder's whole run",
					b -> {
						b.ring(9, 10, -10, -1, Blocks.AIR);
						b.ring(6, 6, 0, WALL - 1, Blocks.COBBLESTONE);
						b.core(0, 0, 0);
					}));

	/** Sets blocks relative to the fort's centre at ground level (the core's spot on open ground). */
	private static final class Builder {
		private final ServerLevel level;
		private final BlockPos centre;
		@Nullable BlockPos core;

		Builder(ServerLevel level, BlockPos centre) {
			this.level = level;
			this.centre = centre;
		}

		void set(int x, int y, int z, BlockState state) {
			// Known shapes, no neighbour updates: fluids stay put and nothing breaks off while it's built.
			level.setBlock(centre.offset(x, y, z), state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}

		void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
			BlockState state = block.defaultBlockState();
			for (int x = x1; x <= x2; x++) {
				for (int y = y1; y <= y2; y++) {
					for (int z = z1; z <= z2; z++) {
						set(x, y, z, state);
					}
				}
			}
		}

		/** A square ring round the centre, {@code inner} to {@code outer} blocks out (both included). */
		void ring(int inner, int outer, int y1, int y2, Block block) {
			BlockState state = block.defaultBlockState();
			for (int x = -outer; x <= outer; x++) {
				for (int z = -outer; z <= outer; z++) {
					int out = Math.max(Math.abs(x), Math.abs(z));
					if (out < inner) {
						continue;
					}
					for (int y = y1; y <= y2; y++) {
						set(x, y, z, state);
					}
				}
			}
		}

		void core(int x, int y, int z) {
			set(x, y, z, ModBlocks.WARD_CORE.defaultBlockState());
			core = centre.offset(x, y, z);
		}

		/** Stone underground, a grass top, open air above. */
		void ground() {
			fill(-RADIUS, -DEPTH, -RADIUS, RADIUS, -2, RADIUS, Blocks.STONE);
			fill(-RADIUS, -1, -RADIUS, RADIUS, -1, RADIUS, Blocks.GRASS_BLOCK);
			fill(-RADIUS, 0, -RADIUS, RADIUS, HEIGHT, RADIUS, Blocks.AIR);
		}
	}

	public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
		LiteralArgumentBuilder<CommandSourceStack> fort = Commands.literal("fort")
				.then(Commands.literal("list").executes(TestForts::list));
		for (Fort each : FORTS) {
			fort.then(Commands.literal(each.name())
					.executes(context -> build(context, each, BlockPos.containing(context.getSource().getPosition())))
					.then(Commands.argument("pos", BlockPosArgument.blockPos())
							.executes(context -> build(context, each, BlockPosArgument.getLoadedBlockPos(context, "pos")))));
		}
		dispatcher.register(Commands.literal(BaseDefense.MOD_ID)
				.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
				.then(fort));
	}

	private static int build(CommandContext<CommandSourceStack> context, Fort fort, BlockPos centre)
			throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerLevel level = source.getLevel();
		BlockPos low = centre.offset(-RADIUS, -DEPTH, -RADIUS);
		BlockPos high = centre.offset(RADIUS, HEIGHT, RADIUS);
		if (!level.isLoaded(low) || !level.isLoaded(high) || level.isOutsideBuildHeight(low)
				|| level.isOutsideBuildHeight(high)) {
			source.sendFailure(Component.literal("Fort " + fort.name() + " needs the whole area loaded and inside build height: "
					+ low.toShortString() + " to " + high.toShortString()));
			return 0;
		}
		Builder builder = new Builder(level, centre);
		builder.ground();
		fort.build().accept(builder);

		Vec3i size = new Vec3i(2 * RADIUS + 1, DEPTH + HEIGHT + 1, 2 * RADIUS + 1);
		boolean saved = TestLayouts.store(source, fort.name(), low, size);
		BlockPos core = builder.core;
		String coreAt = core != null ? "; Ward Core at " + core.toShortString() + " (add fuel to start waves)" : "";
		source.sendSuccess(() -> Component.literal("Built fort " + fort.name() + coreAt
				+ (saved ? ". Reset it with /basedefense layout load " + fort.name() : "")), true);
		return 1;
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		for (Fort fort : FORTS) {
			context.getSource().sendSuccess(() -> Component.literal(fort.name() + ": " + fort.tests()), false);
		}
		return FORTS.size();
	}
}
