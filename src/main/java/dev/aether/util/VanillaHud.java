package dev.aether.util;

import dev.aether.mixin.BossHealthOverlayAccessor;
import dev.aether.mixin.GuiAccessor;
import dev.aether.modules.ItemHud;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import dev.aether.ui.Label;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The game's scoreboard, boss bars and titles as movable HUD elements; what they show is the game's own. */
public final class VanillaHud {
	private static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparing(PlayerScoreEntry::value).reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);
	private static final int BAR_W = 182, LINE = 9;

	private VanillaHud() {
	}

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	private record Line(Component name, Component score, int scoreWidth) {
	}

	/** The objective the game would show in the sidebar. */
	private static Objective objective() {
		if (mc().level == null || mc().player == null) return null;
		Scoreboard board = mc().level.getScoreboard();
		PlayerTeam team = board.getPlayersTeam(mc().player.getScoreboardName());
		if (team != null) {
			DisplaySlot slot = DisplaySlot.teamColorToSlot(team.getColor());
			if (slot != null && board.getDisplayObjective(slot) != null) return board.getDisplayObjective(slot);
		}
		return board.getDisplayObjective(DisplaySlot.SIDEBAR);
	}

	public static ItemHud.Custom scoreboard(boolean editing) {
		Objective objective = objective();
		Font font = mc().font;
		if (objective == null) return editing ? placeholder(L.ui("hud.scoreboard", "Scoreboard"), 110, 70) : null;
		Scoreboard board = objective.getScoreboard();
		NumberFormat format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
		List<Line> lines = new ArrayList<>();
		board.listPlayerScores(objective).stream().filter(e -> !e.isHidden()).sorted(ORDER).limit(15).forEach(e -> {
			Component name = PlayerTeam.formatNameForTeam(board.getPlayersTeam(e.owner()), e.ownerName());
			Component score = e.formatValue(format);
			lines.add(new Line(name, score, Label.of(score, false).width));
		});
		Component title = objective.getDisplayName();
		int titleW = Label.of(title, false).width, colon = font.width(": ");
		int width = titleW;
		for (Line l : lines) width = Math.max(width, Label.of(l.name, false).width + (l.scoreWidth > 0 ? colon + l.scoreWidth : 0));
		final int w = width, h = (lines.size() + 1) * LINE + 3;
		return new ItemHud.Custom() {
			@Override
			public int width() {
				return w;
			}

			@Override
			public int height() {
				return h;
			}

			@Override
			public void draw(GuiGraphics g, int x, int y, boolean background) {
				Label.of(title, !background).draw(g, x + w / 2 - titleW / 2, y, 0xFFFFFFFF);
				g.fill(x, y + LINE, x + w, y + LINE + 1, 0x30FFFFFF);
				int ly = y + LINE + 3;
				for (Line l : lines) {
					Label.of(l.name, !background).draw(g, x, ly, 0xFFFFFFFF);
					Label.of(l.score, !background).draw(g, x + w - l.scoreWidth, ly, 0xFFFFFFFF);
					ly += LINE;
				}
			}
		};
	}

	public static ItemHud.Custom bossBars(boolean editing) {
		var overlay = (BossHealthOverlayAccessor) mc().gui.getBossOverlay();
		List<LerpingBossEvent> events = new ArrayList<>(overlay.aether$events().values());
		if (events.isEmpty()) return editing ? placeholder(L.ui("hud.bossbar", "Boss bar"), BAR_W, 14) : null;
		if (events.size() > 6) events = events.subList(0, 6);
		int width = BAR_W;
		for (LerpingBossEvent e : events) width = Math.max(width, Label.of(e.getName(), true).width);
		final int w = width, h = events.size() * 19 - 5;
		final List<LerpingBossEvent> shown = events;
		return new ItemHud.Custom() {
			@Override
			public int width() {
				return w;
			}

			@Override
			public int height() {
				return h;
			}

			@Override
			public void draw(GuiGraphics g, int x, int y, boolean background) {
				int ey = y;
				for (LerpingBossEvent e : shown) {
					Label name = Label.of(e.getName(), true);
					name.draw(g, x + w / 2 - name.width / 2, ey, 0xFFFFFFFF);
					overlay.aether$drawBar(g, x + (w - BAR_W) / 2, ey + LINE, e);
					ey += 19;
				}
			}
		};
	}

	public static ItemHud.Custom title(boolean editing) {
		var gui = (GuiAccessor) mc().gui;
		Component title = gui.aether$title(), subtitle = gui.aether$subtitle();
		int time = gui.aether$titleTime();
		boolean showing = title != null && time > 0;
		if (!showing && !editing) return null;
		int alpha = 255;
		if (showing) {
			float f = time - mc().getDeltaTracker().getGameTimeDeltaPartialTick(false);
			int in = gui.aether$fadeIn(), stay = gui.aether$stay(), out = gui.aether$fadeOut();
			if (time > out + stay) alpha = (int) ((in + stay + out - f) * 255 / in);
			if (time <= out) alpha = (int) (f * 255 / out);
			alpha = Mth.clamp(alpha, 0, 255);
			if (alpha == 0 && !editing) return null;
		} else {
			title = Component.literal(L.ui("hud.title", "Title"));
			subtitle = Component.literal(L.ui("hud.subtitle", "Subtitle"));
		}
		Font font = mc().font;
		final Component main = title, sub = subtitle;
		int tw = font.width(main), sw = sub == null ? 0 : font.width(sub);
		final int w = Math.max(tw * 4, sw * 2), h = sub == null ? 36 : 58, color = ARGB.white(alpha);
		return new ItemHud.Custom() {
			@Override
			public int width() {
				return w;
			}

			@Override
			public int height() {
				return h;
			}

			@Override
			public void draw(GuiGraphics g, int x, int y, boolean background) {
				g.pose().pushMatrix();
				g.pose().translate(x + w / 2f, y);
				g.pose().pushMatrix();
				g.pose().scale(4, 4);
				g.drawStringWithBackdrop(font, main, -tw / 2, 0, tw, color);
				g.pose().popMatrix();
				if (sub != null) {
					g.pose().translate(0, 40);
					g.pose().scale(2, 2);
					g.drawStringWithBackdrop(font, sub, -sw / 2, 0, sw, color);
				}
				g.pose().popMatrix();
			}
		};
	}

	/** Stands in for an element with nothing to show yet, so it can still be placed in the editor. */
	private static ItemHud.Custom placeholder(String label, int w, int h) {
		return new ItemHud.Custom() {
			@Override
			public int width() {
				return w;
			}

			@Override
			public int height() {
				return h;
			}

			@Override
			public void draw(GuiGraphics g, int x, int y, boolean background) {
				Draw.round(g, x, y, x + w, y + h, 3, 0x30FFFFFF);
				Draw.textCenter(g, label, x + w / 2, y + (h - 8) / 2, 0xFFB0B4C0);
			}
		};
	}
}
