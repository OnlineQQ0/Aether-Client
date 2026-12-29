package dev.aether.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.List;
import java.util.regex.Pattern;

/** What the server writes at the side of the screen. Its title is where servers with several modes say which one this is. */
public final class Sidebar {
	/** Signs a server's own font turns into pictures: outside of it they mean nothing. */
	private static final Pattern PICTURES = Pattern.compile("[\\p{Co}\\uA490-\\uA6FF]");

	private Sidebar() {
	}

	private static Objective objective() {
		var level = Minecraft.getInstance().level;
		return level == null ? null : level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
	}

	/** Null when there is none, or nothing in it one can read. */
	public static String title() {
		Objective objective = objective();
		return objective == null ? null : Journal.plain(PICTURES.matcher(objective.getDisplayName().getString()).replaceAll(""));
	}

	public static List<String> lines() {
		Objective objective = objective();
		if (objective == null) return List.of();
		Scoreboard board = objective.getScoreboard();
		return board.listPlayerScores(objective).stream().filter(score -> !score.isHidden())
			.map(score -> PlayerTeam.formatNameForTeam(board.getPlayersTeam(score.owner()), score.ownerName()).getString()).toList();
	}
}
