package dev.aether.ui;

import dev.aether.arena.Arena;
import dev.aether.arena.ArenaSettings;
import dev.aether.arena.ArenaSettings.Preset;
import dev.aether.arena.ArenaSettings.Skill;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Picks what the training arena plays: style, map, how many bots and how well they fight. */
public class ArenaScreen extends Screen {
	private static final int ROW_H = 22, LABEL_W = 70, CHIP_H = 15;

	private final Screen parent;
	private final HitList hits = new HitList();
	private final Widgets w = new Widgets(hits);
	private final long openedAt = Util.getMillis();
	private final ArenaSettings settings = ArenaSettings.get();
	private float scale = 1;

	public ArenaScreen(Screen parent) {
		super(Component.literal("Arena"));
		this.parent = parent;
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	public void onClose() {
		settings.save();
		minecraft.setScreen(parent);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			if (ModuleManager.TITLE_MENU.customBackground()) MenuBackground.render(g, width, height);
			else super.renderBackground(g, mouseX, mouseY, delta);
			return;
		}
		if (t().blur) renderBlurredBackground(g);
		if (t().dimBackground) g.fillGradient(0, 0, width, height, 0x99050510, 0xCC050510);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		scale = AetherScreen.menuScale(width, height);
		int vw = (int) (width / scale), vh = (int) (height / scale);
		int pw = Math.min(vw - 30, 420), ph = Math.min(vh - 30, 318), px = (vw - pw) / 2, py = (vh - ph) / 2;
		w.beginFrame();
		hits.begin(mouseX / scale, mouseY / scale);
		hits.scale = scale;
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale() * scale;
		float open = t().animations ? Mth.clamp((Util.getMillis() - openedAt) / 420f, 0, 1) : 1;
		float eased = 1 - (1 - open) * (1 - open) * (1 - open);
		Draw.fade = eased;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);
		g.pose().translate(0, (1 - eased) * 6);

		int solid = t().bg();
		Draw.hgradient(g, px, py, px + pw, py + ph, t().radius + 7, solid, Draw.alpha(solid, 0.72f));
		Draw.outline(g, px, py, px + pw, py + ph, t().radius + 7, Draw.alpha(t().border(), 0.8f));

		int pad = 16, x1 = px + pad, x2 = px + pw - pad, y = py + 14;
		Draw.title(g, L.ui("arena", "Arena"), x1, y, 1.35f, t().text());
		int[] score = Arena.score();
		if (score != null) Draw.boldRightScaled(g, score[0] + " : " + score[1], x2, y + 4, 1.1f, t().textDim());
		y += 32;

		y = choices(g, x1, x2, y, L.tr("aether.arena.style", "Style"), List.of(ArenaSettings.Style.values()), settings.style,
				s -> L.tr("aether.arena.style." + key(s), s.title), s -> settings.style = s);
		y = choices(g, x1, x2, y, L.tr("aether.arena.map", "Map"), List.of(ArenaSettings.MapKind.values()), settings.map,
				m -> L.tr("aether.arena.map." + key(m), m.title), m -> settings.map = m);
		y = choices(g, x1, x2, y, L.tr("aether.arena.bots", "Bots"), List.of(1, 2, 3, 4), settings.bots,
				String::valueOf, n -> settings.bots = n);
		y = choices(g, x1, x2, y, L.tr("aether.arena.skill", "Difficulty"), List.of(Preset.values()), settings.preset,
				p -> L.tr("aether.arena.preset." + key(p), p.title), settings::usePreset);
		y += 6;

		Skill skill = settings.skill;
		int colW = (x2 - x1 - 18) / 2, cx2 = x1 + colW + 18;
		slider(g, x1, y, colW, "reaction", "Reaction", skill.reactionMs + " ms", (skill.reactionMs - 50) / 550.0, f -> skill.reactionMs = (int) Math.round(50 + f * 550));
		slider(g, cx2, y, colW, "aim", "Aim", skill.aim, f -> skill.aim = f);
		y += 27;
		slider(g, x1, y, colW, "timing", "Hit timing", skill.timing, f -> skill.timing = f);
		slider(g, cx2, y, colW, "strafe", "Strafing", skill.strafe, f -> skill.strafe = f);
		y += 27;
		slider(g, x1, y, colW, "wtap", "W-tap", skill.wtap, f -> skill.wtap = f);
		slider(g, cx2, y, colW, "shield", "Shield", skill.shield, f -> skill.shield = f);
		y += 27;
		slider(g, x1, y, colW, "heal", "Healing", skill.heal, f -> skill.heal = f);
		slider(g, cx2, y, colW, "dodge", "Dodging", skill.dodge, f -> skill.dodge = f);

		int bw = 96, bh = 20, by = py + ph - pad - bh + 4;
		String action = Arena.active() ? L.tr("aether.arena.apply", "Apply") : L.tr("aether.arena.play", "Play");
		float hover = Draw.eased("arena:play", hits.hovered(x2 - bw, by, x2, by + bh));
		Draw.auroraButton(g, x2 - bw, by, x2, by + bh, 7, hover);
		Draw.textCenterScaled(g, action, x2 - bw / 2f, by + (bh - 7) / 2f, 0.9f, 0xFFFFFFFF);
		hits.add(x2 - bw, by, x2, by + bh, (mx, my, b) -> Arena.enter(minecraft, parent));
		int lx2 = x2 - bw - 6, lx1 = lx2 - bw;
		float layoutHover = Draw.eased("arena:layout", hits.hovered(lx1, by, lx2, by + bh));
		Draw.glassPlate(g, lx1, by, lx2, by + bh, layoutHover, Draw.withAlpha(t().inset(), 0xC0));
		Draw.textCenterScaled(g, L.tr("aether.arena.layout", "Layout"), lx1 + bw / 2f, by + (bh - 7) / 2f, 0.9f, t().text());
		hits.add(lx1, by, lx2, by + bh, (mx, my, b) -> Arena.editLayout(minecraft, parent));

		g.pose().popMatrix();
		Draw.fade = 1;
		hits.end();
	}

	private static String key(Enum<?> value) {
		return value.name().toLowerCase(Locale.ROOT);
	}

	/** A label and a row of choices: the chosen one on the selected plate, the rest bare text lit on hover. */
	private <T> int choices(GuiGraphics g, int x1, int x2, int y, String label, List<T> options, T chosen,
			java.util.function.Function<T, String> name, Consumer<T> pick) {
		Draw.label(g, label, x1, y + 4, t().textMuted());
		int cx = x1 + LABEL_W;
		for (T option : options) {
			String text = name.apply(option);
			int cw = Math.round(Draw.width(text) * 0.8f) + 14;
			if (cx + cw > x2) {
				cx = x1 + LABEL_W;
				y += CHIP_H + 4;
			}
			boolean on = option.equals(chosen);
			boolean hovered = hits.hovered(cx, y, cx + cw, y + CHIP_H);
			if (on) Draw.selectedPlate(g, cx, y, cx + cw, y + CHIP_H, 1);
			else {
				float lit = Draw.eased("arena:" + label + ":" + text, hovered);
				if (lit > 0) Draw.glassPlate(g, cx, y, cx + cw, y + CHIP_H, lit * 0.6f, Draw.withAlpha(t().inset(), 0x90));
			}
			if (on) Draw.scaledBold(g, text, cx + 7, y + 4, 0.8f, t().text());
			else Draw.scaled(g, text, cx + 7, y + 4, 0.8f, hovered ? t().text() : t().textDim(), false);
			hits.add(cx, y, cx + cw, y + CHIP_H, (mx, my, b) -> {
				pick.accept(option);
				settings.save();
			});
			cx += cw + 3;
		}
		return y + ROW_H;
	}

	private void slider(GuiGraphics g, int x, int y, int width, String id, String fallback, float fraction, Consumer<Float> set) {
		slider(g, x, y, width, id, fallback, Math.round(fraction * 100) + "%", fraction, f -> set.accept((float) f));
	}

	/** A difficulty slider; moving it turns the preset into Custom. */
	private void slider(GuiGraphics g, int x, int y, int width, String id, String fallback, String value, double fraction, java.util.function.DoubleConsumer set) {
		Draw.scaled(g, L.tr("aether.arena.skill." + id, fallback), x, y, 0.8f, t().textDim(), false);
		Draw.boldRightScaled(g, value, x + width, y, 0.8f, t().text());
		w.slider(g, x, y + 13, width, fraction, f -> {
			set.accept(f);
			settings.preset = Preset.CUSTOM;
		});
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		hits.click(event.x() / scale, event.y() / scale, event.button());
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (hits.dragging == null) return false;
		hits.dragging.drag(event.x() / scale, event.y() / scale);
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (hits.dragging == null) return false;
		hits.dragging = null;
		settings.save();
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
			Arena.enter(minecraft, parent);
			return true;
		}
		return super.keyPressed(event);
	}
}
