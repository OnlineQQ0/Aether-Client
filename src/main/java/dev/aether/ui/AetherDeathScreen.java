package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import dev.aether.modules.InstantReplay;
import dev.aether.util.Deaths;
import dev.aether.util.Journal;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.List;
import java.util.function.Consumer;

/**
 * The death screen in the client's look. It stays the game's own screen: the game opens and closes it, its two buttons
 * do what they always do and come alive when they always do, and ours only press them.
 */
public class AetherDeathScreen extends DeathScreen {
	/** The game's buttons: respawn (or spectate) and the way to the menu. */
	public interface GameButtons {
		List<Button> aether$buttons();
	}

	private static final String TITLE = "space_grotesk_bold.ttf";
	private static final int WIDTH = 220, KILLER = 36, ROW = 20, BUTTON = 24, GAP = 6, CLIP = 72;
	private static final long FADE = 250_000_000, COPIED = 1_500;

	private final Component message;
	private final boolean hardcore;
	private final long since;
	private final Plate respawn = new Plate(this::press, true), copy = new Plate(input -> copyPlace(), false), leave = new Plate(input -> game(1).onPress(input), false), clip = new Plate(input -> openClip(), false);

	/** What is known of the death; the server's word on it may come a moment after the screen. */
	private Deaths.Death death;
	private PlayerInfo killer;
	private ItemIcon weapon;
	private String place, lived, health;
	private List<String> cause = List.of();
	private InstantReplay.Clip replay;
	private int left, top;
	private long copiedAt;

	public AetherDeathScreen(Component message, boolean hardcore, LocalPlayer player, long since) {
		super(message, hardcore, player);
		this.message = message;
		this.hardcore = hardcore;
		this.since = since;
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	/** Dark enough to read on, clear enough to see what goes on around. */
	public static void veil(GuiGraphics g, int width, int height, float shown) {
		g.fill(0, 0, width, height, Draw.withAlpha(t().base.background, Math.round((t().light() ? 0xD6 : 0xB4) * shown)));
	}

	private float shown() {
		float left = 1 - Math.min(1, (System.nanoTime() - since) / (float) FADE);
		return t().animations ? 1 - left * left * left : 1;
	}

	// ------------------------------------------------------------------ what there is to say

	@Override
	protected void init() {
		super.init();
		for (Button button : ((GameButtons) this).aether$buttons()) removeWidget(button);
		arrange();
	}

	private Button game(int which) {
		return ((GameButtons) this).aether$buttons().get(which);
	}

	private void arrange() {
		for (Plate plate : List.of(respawn, copy, clip, leave)) removeWidget(plate);
		death = Deaths.latest();
		replay = death == null ? null : ModuleManager.INSTANT_REPLAY.clip(death.at());
		boolean named = death != null && death.killer() != null && !death.kind().equals("self");
		killer = named && death.kind().equals("player") && minecraft.getConnection() != null ? minecraft.getConnection().getPlayerInfo(death.killer()) : null;
		weapon = !named || death.weapon().isEmpty() ? null : new ItemIcon(death.weapon());
		health = named && death.health() > 0 ? death.health() >= 10 ? String.valueOf(Math.round(death.health())) : String.format("%.1f", death.health()) : null;
		Component told = death != null && death.message() != null ? death.message() : message;
		String text = named || told == null ? null : Journal.plain(told.getString());
		cause = text == null ? List.of() : Draw.wrap(text, WIDTH, 3);
		if (death != null) {
			place = death.x() + " " + death.y() + " " + death.z();
			long seconds = death.lived() / 1000;
			String time = seconds >= 3600 ? String.format("%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60) : String.format("%d:%02d", seconds / 60, seconds % 60);
			lived = L.tr("aether.death.lived", "Lived %s", time);
		}

		int middle = named ? KILLER : cause.size() * 11;
		int h = 32 + (middle == 0 ? 0 : middle + GAP) + (death == null ? 0 : ROW + GAP) + 4 + BUTTON + GAP + 14;
		left = (width - WIDTH) / 2;
		top = Math.max(8, (height - h) / 2 - height / 20);
		int y = top + 32 + (middle == 0 ? 0 : middle + GAP);
		if (death != null) {
			String where = world(death.dimension());
			copy.place(left, y, Math.min(WIDTH - Draw.width(lived) - 12, Draw.width(place + (where == null ? "" : "  " + where)) + 28), ROW);
			copy.label = where == null ? place : place + "  " + where;
			addRenderableWidget(copy);
			y += ROW + GAP;
		}
		y += 4;
		int main = replay == null ? WIDTH : WIDTH - CLIP - GAP;
		respawn.label = hardcore ? L.ui("death.spectate", "Spectate") : L.ui("death.respawn", "Respawn");
		respawn.place(left, y, main, BUTTON);
		addRenderableWidget(respawn);
		if (replay != null) {
			clip.label = L.ui("death.clip", "Clip");
			clip.place(left + WIDTH - CLIP, y, CLIP, BUTTON);
			addRenderableWidget(clip);
		}
		leave.label = L.ui("death.menu", "Main menu");
		int bare = Draw.width(leave.label) + 16;
		leave.place((width - bare) / 2, y + BUTTON + GAP, bare, 14);
		addRenderableWidget(leave);
		// the game puts its mark of an unfinished report on its own button
		game(1).setRectangle(bare, 14, leave.getX(), leave.getY());
		wake();
	}

	/** Null for the Overworld, where it goes without saying. */
	private static String world(String dimension) {
		return switch (dimension) {
			case "minecraft:overworld" -> null;
			case "minecraft:the_nether" -> L.tr("advancements.nether.root.title", "Nether");
			case "minecraft:the_end" -> L.tr("advancements.end.root.title", "The End");
			default -> dimension.substring(dimension.indexOf(':') + 1);
		};
	}

	private void wake() {
		respawn.active = game(0).active;
		leave.active = game(1).active;
		clip.active = replay != null && replay.file() != null;
	}

	@Override
	public void tick() {
		super.tick();
		if (Deaths.latest() != null && Deaths.latest() != death) arrange();
		else wake();
	}

	// ------------------------------------------------------------------ buttons

	private void press(InputWithModifiers input) {
		game(0).onPress(input);
		wake();
	}

	private void copyPlace() {
		minecraft.keyboardHandler.setClipboard(place);
		copiedAt = Util.getMillis();
	}

	private void openClip() {
		if (replay.file() != null) Util.getPlatform().openPath(replay.file());
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		veil(g, width, height, shown());
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		float shown = shown();
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale();
		Draw.fade = shown;
		g.pose().pushMatrix();
		g.pose().translate(0, (1 - shown) * 6);
		String title = hardcore ? L.ui("death.title_hardcore", "Game over") : L.ui("death.title", "You died");
		Draw.crisp(g, title, TITLE, (width - Draw.crispWidth(title, TITLE, 22)) / 2, top - 2, 22, t().text());
		int y = top + 32;
		if (cause.isEmpty() && death != null && death.killer() != null && !death.kind().equals("self")) drawKiller(g, y);
		for (String line : cause) {
			Draw.textCenter(g, line, width / 2, y, t().textDim());
			y += 11;
		}
		if (death != null) Draw.textRight(g, lived, left + WIDTH, copy.getY() + 6, t().textDim());
		super.render(g, mouseX, mouseY, delta);
		g.pose().popMatrix();
		Draw.fade = 1;
	}

	private void drawKiller(GuiGraphics g, int y) {
		int right = left + WIDTH, x = left + 8;
		Draw.glassPlate(g, left, y, right, y + KILLER, 0, Draw.withAlpha(t().inset(), 0x90));
		if (killer != null) {
			PlayerFaceRenderer.draw(g, killer.getSkin(), x, y + 8, 20, Math.round(255 * Draw.fade) << 24 | 0xFFFFFF);
			x += 28;
		}
		if (health != null) {
			right -= Draw.width(health) + 8;
			Draw.text(g, health, right, y + 14, t().text());
			right -= 13;
			Draw.icon(g, "heart", right, y + 13, 10, 0xFFDE8088);
		}
		String by = death.weaponName();
		int room = right - 6 - x;
		Draw.bold(g, Draw.ellipsize(death.killer(), room), x, by == null ? y + 14 : y + 8, t().text());
		if (by == null) return;
		int from = x;
		if (weapon != null) {
			g.pose().pushMatrix();
			g.pose().translate(x, y + 19);
			g.pose().scale(0.7f, 0.7f);
			weapon.draw(g, 0, 0);
			g.pose().popMatrix();
			from += 14;
		}
		Draw.scaled(g, Draw.ellipsize(by, room - (from - x), 0.85f), from, y + 21, 0.85f, t().textDim(), false);
	}

	/** One of our buttons; the primary one is filled as soon as it does something. */
	private final class Plate extends AbstractButton {
		private final Consumer<InputWithModifiers> action;
		private final boolean primary;
		private String label = "";

		private Plate(Consumer<InputWithModifiers> action, boolean primary) {
			super(0, 0, 0, 0, Component.empty());
			this.action = action;
			this.primary = primary;
		}

		private void place(int x, int y, int width, int height) {
			setRectangle(width, height, x, y);
			setMessage(Component.literal(label));
		}

		@Override
		public void onPress(InputWithModifiers input) {
			action.accept(input);
		}

		@Override
		protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
			int x1 = getX(), y1 = getY(), x2 = x1 + width, y2 = y1 + height, text = y1 + (height - 8) / 2;
			float lit = Draw.eased(this, active && isHoveredOrFocused()), fade = Draw.fade;
			if (this == leave) {
				Draw.textCenter(g, label, x1 + width / 2, text, Draw.mix(t().textMuted(), t().text(), lit));
				return;
			}
			if (this == copy) {
				Draw.glassPlate(g, x1, y1, x2, y2, lit, Draw.withAlpha(t().inset(), 0x90));
				boolean copied = Util.getMillis() - copiedAt < COPIED;
				Draw.icon(g, copied ? "check" : "copy", x1 + 7, y1 + 5, 10, copied ? t().successColor() : t().textDim());
				Draw.text(g, Draw.ellipsize(label, width - 28), x1 + 22, text, t().text());
				return;
			}
			float awake = Draw.eased(label, active);
			Draw.fade = fade * (0.45f + 0.55f * awake);
			if (primary) Draw.primaryButton(g, x1, y1, x2, y2, 6, lit);
			else Draw.glassPlate(g, x1, y1, x2, y2, lit, Draw.withAlpha(t().inset(), 0x90));
			Draw.textCenter(g, label, x1 + width / 2, text, primary ? Draw.ON_PRIMARY : t().text());
			Draw.fade = fade;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}
}
