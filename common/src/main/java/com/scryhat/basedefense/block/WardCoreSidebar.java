package com.scryhat.basedefense.block;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.jspecify.annotations.Nullable;

/**
 * The scoreboard sidebar a Ward Core shows to players near it during a run (the rewards it has banked).
 *
 * <p>Sent as packets to just those players, so it works with a vanilla client and leaves the world's own
 * scoreboard alone: once a player leaves (or the run ends) the sidebar the world had set, if any, comes back.
 * A player sees one core's sidebar at a time, the first in range to show one.
 */
public final class WardCoreSidebar {
	/** The objective's name on the client. Never added to the server's scoreboard. */
	private static final String OBJECTIVE = "basedefense.ward_core";
	/** Most lines the vanilla sidebar shows. */
	public static final int MAX_LINES = 15;
	/** Objectives need a scoreboard to be built; this one only ever holds packet templates. */
	private static final Scoreboard TEMPLATES = new Scoreboard();

	/** What one player is being shown, to send only what changed. */
	private record Shown(GlobalPos core, Component title, List<Component> lines) {
	}

	private static final Map<UUID, Shown> SHOWN = new HashMap<>();

	private WardCoreSidebar() {
	}

	/**
	 * Shows {@code title} and {@code lines} (top to bottom, at most {@link #MAX_LINES}) to every player in
	 * {@code viewers} not already watching another core, and takes this core's sidebar away from players no
	 * longer in {@code viewers}.
	 */
	public static void update(MinecraftServer server, GlobalPos core, Collection<ServerPlayer> viewers, Component title,
			List<Component> lines) {
		List<Component> shownLines = List.copyOf(lines.subList(0, Math.min(lines.size(), MAX_LINES)));
		Set<UUID> kept = new HashSet<>();
		for (ServerPlayer player : viewers) {
			Shown shown = SHOWN.get(player.getUUID());
			if (shown != null && !shown.core().equals(core)) {
				continue;
			}
			send(player, shown, title, shownLines);
			SHOWN.put(player.getUUID(), new Shown(core, title, shownLines));
			kept.add(player.getUUID());
		}
		for (UUID id : List.copyOf(SHOWN.keySet())) {
			if (!kept.contains(id) && SHOWN.get(id).core().equals(core)) {
				hide(server, id);
			}
		}
	}

	/** Takes this core's sidebar away from everyone watching it. */
	public static void clear(MinecraftServer server, GlobalPos core) {
		for (UUID id : List.copyOf(SHOWN.keySet())) {
			if (SHOWN.get(id).core().equals(core)) {
				hide(server, id);
			}
		}
	}

	/** The player left the game: their client's scoreboard goes with them. */
	public static void forget(UUID player) {
		SHOWN.remove(player);
	}

	/** The server stopped (e.g. a single-player world was closed). */
	public static void forgetAll() {
		SHOWN.clear();
	}

	private static Objective objective(Component title) {
		return new Objective(TEMPLATES, OBJECTIVE, ObjectiveCriteria.DUMMY, title, ObjectiveCriteria.RenderType.INTEGER,
				false, BlankFormat.INSTANCE);
	}

	private static void send(ServerPlayer player, @Nullable Shown before, Component title, List<Component> lines) {
		Objective objective = objective(title);
		if (before == null) {
			// Removing first is harmless if the client has no such objective, and adding one it already has
			// would disconnect it.
			player.connection.send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
			player.connection.send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_ADD));
			player.connection.send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, objective));
		} else if (!before.title().equals(title)) {
			player.connection.send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_CHANGE));
		}
		int oldCount = before == null ? 0 : before.lines().size();
		for (int i = 0; i < lines.size(); i++) {
			// The sidebar sorts by score, highest first: score the lines so the first is on top.
			boolean same = before != null && i < oldCount && oldCount == lines.size() && before.lines().get(i).equals(lines.get(i));
			if (!same) {
				player.connection.send(new ClientboundSetScorePacket(lineOwner(i), OBJECTIVE, lines.size() - i,
						Optional.of(lines.get(i)), Optional.empty()));
			}
		}
		for (int i = lines.size(); i < oldCount; i++) {
			player.connection.send(new ClientboundResetScorePacket(lineOwner(i), OBJECTIVE));
		}
	}

	private static String lineOwner(int line) {
		return "#line" + line;
	}

	private static void hide(MinecraftServer server, UUID id) {
		Shown shown = SHOWN.remove(id);
		ServerPlayer player = server.getPlayerList().getPlayer(id);
		if (shown == null || player == null) {
			return;
		}
		player.connection.send(new ClientboundSetObjectivePacket(objective(shown.title()), ClientboundSetObjectivePacket.METHOD_REMOVE));
		Objective worldSidebar = server.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
		if (worldSidebar != null) {
			player.connection.send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, worldSidebar));
		}
	}
}
