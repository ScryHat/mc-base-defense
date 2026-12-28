package com.scryhat.basedefense;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.blocks.BlockInput;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

/** What the mod needs from Minecraft that isn't the same in every version. This one is for 26.4. */
public final class Versioned {
	private Versioned() {
	}

	// --- Commands ------------------------------------------------------------------------------------

	public static ArgumentType<String> word() {
		return StringArgument.word();
	}

	public static String getString(CommandContext<CommandSourceStack> context, String name) {
		return StringArgument.getString(context, name);
	}

	public static ArgumentType<BlockInput> block(CommandBuildContext buildContext) {
		return BlockStateArgument.block();
	}

	/** Suggests the names that {@code names} has on the server and that start with what is typed so far. */
	public static SuggestionProvider<CommandSourceStack> suggestions(Function<MinecraftServer, Collection<String>> names) {
		ServerOnlyCustomSuggestion suggestion = (server, context, builder) -> {
			names.apply(server).stream().filter(name -> name.startsWith(builder.getRemaining())).forEach(builder::suggest);
			return builder.buildFuture();
		};
		return suggestion.toBrigadier();
	}

	// --- Structure templates -------------------------------------------------------------------------

	public static StructureTemplateManager structureTemplates(MinecraftServer server) {
		return server.getStructureTemplateManager();
	}

	/** Makes the blocks in the box the template {@code id}, replacing any there is. Doesn't write it to disk. */
	public static void storeTemplate(StructureTemplateManager manager, Identifier id, ServerLevel level, BlockPos origin,
			Vec3i size, String author) {
		manager.store(id, StructureTemplate.createFromWorld(level, origin, size, author, false, List.of()));
	}

	// --- Mobs ----------------------------------------------------------------------------------------

	public static void swing(Mob mob, InteractionHand hand) {
		mob.swingForAttack(hand);
	}

	public static boolean isEnderman(Mob mob) {
		return mob instanceof Enderman;
	}

	/** The block an enderman holds; null if it holds none, or the mob isn't an enderman. */
	public static @Nullable BlockState carriedBlock(Mob mob) {
		return mob instanceof Enderman enderman ? enderman.getCarriedBlock() : null;
	}

	public static void setCarriedBlock(Mob mob, @Nullable BlockState state) {
		if (mob instanceof Enderman enderman) {
			enderman.setCarriedBlock(state);
		}
	}

	/** How far above its target a skeleton aims, per block of distance. */
	public static double arrowRise(AbstractArrow arrow) {
		return arrow.getTrajectoryCorrectionFactor();
	}

	/** How inaccurate a skeleton's shots are. */
	public static float arrowSpread(AbstractSkeleton skeleton, Level level) {
		return skeleton.rangedAttackUncertainty(level);
	}

	/** How inaccurate a mob's potion throws are. */
	public static float potionSpread(Mob mob, Level level) {
		return mob instanceof RangedAttackMob ranged ? ranged.rangedAttackUncertainty(level) : 8.0F;
	}

	// --- Blocks --------------------------------------------------------------------------------------

	public static BlockSounds sounds(BlockState state, Level level) {
		BlockSoundSet sounds = state.getSounds(level);
		return new BlockSounds(sounds.hitSound(), sounds.placeSound(), sounds.volume(), sounds.pitch());
	}
}
