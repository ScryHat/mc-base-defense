package com.scryhat.basedefense.debug;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.scryhat.basedefense.BaseDefense;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/**
 * Test layouts: save a built area (a base around a Ward Core, say) and put it back after mobs have been at
 * it, without rebuilding it by hand.
 *
 * <ul>
 * <li>{@code /basedefense layout save <name> <from> <to>}: saves every block in the box, air included.</li>
 * <li>{@code /basedefense layout load <name> [<pos>]}: puts it back where it was saved (or with its low
 * corner at {@code pos}), refilling anything dug out. Entities are left alone.</li>
 * <li>{@code /basedefense layout convert <name> <from> <to>}: turns every {@code from} block in the layout's
 * box into {@code to}, in the world (the saved copy is unchanged).</li>
 * <li>{@code /basedefense layout swap <name> <a> <b>}: swaps two kinds of block in the layout's box.</li>
 * <li>{@code /basedefense layout list}.</li>
 * </ul>
 *
 * <p>The blocks are saved as a structure template ({@code basedefense:layout/<name>}, in the world's
 * {@code generated} folder, so {@code /place template} works with it too); where each layout came from is
 * kept in the world's saved data.
 */
public final class TestLayouts {
	/** Largest box, per side, a layout may cover. */
	private static final int MAX_SIDE = 128;

	private static final SimpleCommandExceptionType TOO_BIG = new SimpleCommandExceptionType(
			Component.literal("A layout can be at most " + MAX_SIDE + " blocks on each side"));
	private static final DynamicCommandExceptionType UNKNOWN = new DynamicCommandExceptionType(
			name -> Component.literal("No layout called " + name));
	private static final DynamicCommandExceptionType BAD_NAME = new DynamicCommandExceptionType(
			name -> Component.literal("Layout names may use a-z, 0-9, _ and - only: " + name));

	private TestLayouts() {
	}

	/** Where a layout was saved from: its low corner and its size. */
	public record Layout(BlockPos origin, Vec3i size) {
		static final Codec<Layout> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				BlockPos.CODEC.fieldOf("origin").forGetter(Layout::origin),
				Vec3i.CODEC.fieldOf("size").forGetter(Layout::size)).apply(instance, Layout::new));

		BlockPos max() {
			return origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
		}
	}

	/** The saved layouts of a world, by name. */
	public static final class Data extends SavedData {
		static final Codec<Data> CODEC = Codec.unboundedMap(Codec.STRING, Layout.CODEC)
				.xmap(Data::new, data -> data.layouts);
		static final SavedDataType<Data> TYPE = new SavedDataType<>(BaseDefense.id("test_layouts"), Data::new, CODEC,
				// Must not be null: loading runs the type's data fixes. Command storage holds free-form data, so its
				// fixes leave ours alone.
				DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

		final Map<String, Layout> layouts;

		Data() {
			this(Map.of());
		}

		Data(Map<String, Layout> layouts) {
			this.layouts = new TreeMap<>(layouts);
		}
	}

	private static Data data(CommandSourceStack source) {
		return source.getServer().getDataStorage().computeIfAbsent(Data.TYPE);
	}

	private static Identifier templateId(String name) throws CommandSyntaxException {
		if (!name.matches("[a-z0-9_-]+")) {
			throw BAD_NAME.create(name);
		}
		return BaseDefense.id("layout/" + name);
	}

	private static Layout layout(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
		Layout layout = data(context.getSource()).layouts.get(name);
		if (layout == null) {
			throw UNKNOWN.create(name);
		}
		return layout;
	}

	/**
	 * Suggests saved layout names. The command tree only takes suggestions it can describe to the client, so this
	 * is a server-only suggestion: the client asks the server, which answers from the world's saved layouts.
	 */
	private static final ServerOnlyCustomSuggestion LAYOUT_NAME_SUGGESTION = (server, context, builder) -> {
		String typed = builder.getRemaining();
		server.getDataStorage().computeIfAbsent(Data.TYPE).layouts.keySet().stream()
				.filter(name -> name.startsWith(typed))
				.forEach(builder::suggest);
		return builder.buildFuture();
	};
	private static final SuggestionProvider<CommandSourceStack> LAYOUT_NAMES = LAYOUT_NAME_SUGGESTION.toBrigadier();

	public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal(BaseDefense.MOD_ID)
				.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
				.then(Commands.literal("layout")
						.then(Commands.literal("list").executes(TestLayouts::list))
						.then(Commands.literal("save")
								.then(Commands.argument("name", StringArgument.word()).suggests(LAYOUT_NAMES)
										.then(Commands.argument("from", BlockPosArgument.blockPos())
												.then(Commands.argument("to", BlockPosArgument.blockPos())
														.executes(TestLayouts::save)))))
						.then(Commands.literal("load")
								.then(Commands.argument("name", StringArgument.word()).suggests(LAYOUT_NAMES)
										.executes(context -> load(context, null))
										.then(Commands.argument("pos", BlockPosArgument.blockPos())
												.executes(context -> load(context,
														BlockPosArgument.getLoadedBlockPos(context, "pos"))))))
						.then(Commands.literal("convert")
								.then(Commands.argument("name", StringArgument.word()).suggests(LAYOUT_NAMES)
										.then(Commands.argument("from", BlockStateArgument.block())
												.then(Commands.argument("to", BlockStateArgument.block())
														.executes(context -> replace(context, false))))))
						.then(Commands.literal("swap")
								.then(Commands.argument("name", StringArgument.word()).suggests(LAYOUT_NAMES)
										.then(Commands.argument("from", BlockStateArgument.block())
												.then(Commands.argument("to", BlockStateArgument.block())
														.executes(context -> replace(context, true))))))));
	}

	private static int save(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		String name = StringArgument.getString(context, "name");
		templateId(name); // Checks the name before anything else.
		BlockPos a = BlockPosArgument.getLoadedBlockPos(context, "from");
		BlockPos b = BlockPosArgument.getLoadedBlockPos(context, "to");
		BlockPos origin = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
		Vec3i size = new Vec3i(Math.abs(a.getX() - b.getX()) + 1, Math.abs(a.getY() - b.getY()) + 1,
				Math.abs(a.getZ() - b.getZ()) + 1);
		if (size.getX() > MAX_SIDE || size.getY() > MAX_SIDE || size.getZ() > MAX_SIDE) {
			throw TOO_BIG.create();
		}
		if (!store(source, name, origin, size)) {
			return 0;
		}

		String where = origin.toShortString() + " to " + new Layout(origin, size).max().toShortString();
		source.sendSuccess(() -> Component.literal("Saved layout " + name + " (" + size.getX() + "x" + size.getY() + "x"
				+ size.getZ() + ", " + where + ")"), true);
		return 1;
	}

	/**
	 * Saves the box at {@code origin} as layout {@code name}, replacing any layout of that name. Reports a
	 * failure to {@code source} and returns false if it can't be written.
	 */
	static boolean store(CommandSourceStack source, String name, BlockPos origin, Vec3i size) throws CommandSyntaxException {
		Identifier id = templateId(name);
		ServerLevel level = source.getLevel();
		StructureTemplateManager manager = level.getServer().getStructureTemplateManager();
		StructureTemplate template = StructureTemplate.createFromWorld(level, origin, size, source.getTextName(), false,
				java.util.List.of());
		manager.store(id, template);
		if (!manager.save(id)) {
			source.sendFailure(Component.literal("Could not write layout " + name + " to disk"));
			return false;
		}
		Data data = data(source);
		data.layouts.put(name, new Layout(origin, size));
		data.setDirty();
		return true;
	}

	private static int load(CommandContext<CommandSourceStack> context, @Nullable BlockPos at) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		String name = StringArgument.getString(context, "name");
		Layout layout = layout(context, name);
		BlockPos origin = at != null ? at : layout.origin();
		ServerLevel level = source.getLevel();
		StructureTemplate template = level.getServer().getStructureTemplateManager().get(templateId(name)).orElse(null);
		if (template == null) {
			source.sendFailure(Component.literal("The blocks for layout " + name + " are missing from the world folder"));
			return 0;
		}
		StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true).setKnownShape(true);
		template.placeInWorld(level, origin, origin, settings, level.getRandom(), Block.UPDATE_CLIENTS);
		source.sendSuccess(() -> Component.literal("Loaded layout " + name + " at " + origin.toShortString()), true);
		return 1;
	}

	/**
	 * {@code convert}: every {@code from} block (any state of it) in the layout's box becomes {@code to}.
	 * {@code swap}: the same, and every {@code to} block becomes {@code from} at the same time.
	 */
	private static int replace(CommandContext<CommandSourceStack> context, boolean swap) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		String name = StringArgument.getString(context, "name");
		Layout layout = layout(context, name);
		BlockState from = BlockStateArgument.getBlock(context, "from").getState();
		BlockState to = BlockStateArgument.getBlock(context, "to").getState();
		ServerLevel level = source.getLevel();

		Map<BlockPos, BlockState> changes = new HashMap<>();
		for (BlockPos pos : BlockPos.betweenClosed(layout.origin(), layout.max())) {
			BlockState state = level.getBlockState(pos);
			if (state.is(from.getBlock())) {
				changes.put(pos.immutable(), to);
			} else if (swap && state.is(to.getBlock())) {
				changes.put(pos.immutable(), from);
			}
		}
		changes.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_ALL));

		String fromId = BuiltInRegistries.BLOCK.getKey(from.getBlock()).toString();
		String toId = BuiltInRegistries.BLOCK.getKey(to.getBlock()).toString();
		int count = changes.size();
		source.sendSuccess(() -> Component.literal((swap ? "Swapped " + fromId + " and " + toId : "Turned " + fromId
				+ " into " + toId) + " in layout " + name + ": " + count + " block(s)"), true);
		return count;
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		Map<String, Layout> layouts = data(context.getSource()).layouts;
		if (layouts.isEmpty()) {
			context.getSource().sendSuccess(() -> Component.literal("No layouts saved"), false);
			return 0;
		}
		layouts.forEach((name, layout) -> context.getSource().sendSuccess(() -> Component.literal(name + ": "
				+ layout.origin().toShortString() + " to " + layout.max().toShortString()), false));
		return layouts.size();
	}
}
