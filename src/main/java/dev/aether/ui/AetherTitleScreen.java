package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ServerShortcuts;
import dev.aether.modules.TitleMenu;
import dev.aether.setting.ModeSetting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The main menu: the ways in over a living backdrop, with the player on an island in front of it. How the buttons stand,
 * the backdrop, the pose and the detail are chosen behind the brush next to the account.
 */
public class AetherTitleScreen extends Screen {
	private static final String MEDIUM = "inter_medium.ttf", SEMIBOLD = "inter_semibold.ttf", NAME = "space_grotesk_bold.ttf";
	private static final int WHITE = 0xFFFFFFFF, SOFT_WHITE = 0xFFD2D5DF, NIGHT = 0x14161E, DUSK = 0x231D3C;
	private static final int ONLINE = 0xFF7CC9AE, OFFLINE = 0xFFDE8088, UNKNOWN = 0xFF757986;
	/** The size everything is laid out for; all lengths below are in its units. */
	private static final float WIDE = 592, HIGH = 333;
	private static final long GLANCE_AFTER = 220;
	private static final long UNUSED = 5000;

	private static final MenuFigure FIGURE = new MenuFigure();
	private static long figureSeen;

	private record Way(String icon, String label, String more, Runnable go) {
	}

	private final HitList hits = new HitList();
	private final long openedAt = System.currentTimeMillis();
	private List<Way> ways = List.of();
	/** The way under the mouse, or the last one that was. */
	private int hot;
	private long hotSince;
	private boolean glanced = true;
	private boolean choosing, bare;
	/** Real pixels to a unit; everything is drawn in real pixels, so plates that grow don't jump. */
	private float unit = 1;

	public AetherTitleScreen() {
		super(Component.literal("Aether"));
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	private static TitleMenu look() {
		return ModuleManager.TITLE_MENU;
	}

	/** Gets the menu's fonts and icons ready off the render thread, see Tex.warmUp. */
	public static void warmUp() {
		Tex.warmUp(List.of(MEDIUM, SEMIBOLD, NAME),
				List.of("arrow-up-right", "brush", "chevron-right", "globe", "log-out", "logo", "logo-inner", "package", "sliders-horizontal", "user"));
	}

	/** In a world nothing of the figure is needed; called now and then. */
	public static void releaseUnused() {
		if (figureSeen == 0 || System.currentTimeMillis() - figureSeen < UNUSED) return;
		figureSeen = 0;
		FIGURE.close();
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (!look().customBackground()) {
			super.renderBackground(g, mouseX, mouseY, delta);
			return;
		}
		LiveBackdrop.Scene scene = MenuBackground.scene();
		if (scene == null || t().menuImage) MenuBackground.render(g, width, height);
		else MenuBackground.living(g, width, height, scene);
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public void tick() {
		ModuleManager.SERVER_SHORTCUTS.tickStatus();
		look().watchSpeed();
	}

	@Override
	public void removed() {
		ModuleManager.SERVER_SHORTCUTS.stopStatus();
	}

	@Override
	protected void init() {
		ways = ways();
		hot = Math.min(hot, ways.size() - 1);
	}

	private List<Way> ways() {
		List<Way> all = new ArrayList<>();
		String ip = ConfigManager.UI.lastServerIp;
		if (!ip.isEmpty()) {
			String name = ConfigManager.UI.lastServerName.isEmpty() ? ip : ConfigManager.UI.lastServerName;
			all.add(new Way("arrow-up-right", L.ui("title.continue", "Continue"), name.equalsIgnoreCase(ip) ? ConfigManager.UI.address(name) : name, () -> join(new ServerData(name, ip, ServerData.Type.OTHER))));
		}
		all.add(new Way("user", L.tr("menu.singleplayer", "Singleplayer"), "", () -> minecraft.setScreen(new SelectWorldScreen(this))));
		all.add(new Way("globe", L.tr("menu.multiplayer", "Multiplayer"), "", () -> minecraft.setScreen(new JoinMultiplayerScreen(this))));
		all.add(new Way("logo", L.ui("title.client", "Client menu"), "", () -> minecraft.setScreen(new AetherScreen())));
		if (installed("modmenu")) all.add(new Way("package", L.ui("title.mods", "Mods"), "", () -> open("com.terraformersmc.modmenu.gui.ModsScreen")));
		all.add(new Way("sliders-horizontal", L.ui("title.options", "Options"), "", () -> minecraft.setScreen(new OptionsScreen(this, minecraft.options))));
		all.add(new Way("log-out", L.tr("menu.quit", "Quit Game"), "", minecraft::stop));
		return all;
	}

	private static boolean installed(String modId) {
		return FabricLoader.getInstance().isModLoaded(modId);
	}

	/** Another mod's screen (Mod Menu, In-Game Account Switcher). */
	private void open(String className) {
		try {
			minecraft.setScreen((Screen) Class.forName(className).getConstructor(Screen.class).newInstance(this));
		} catch (ReflectiveOperationException | LinkageError e) {
			AetherClient.LOG.warn("A mod's screen did not open: " + className, e);
		}
	}

	private void join(ServerData server) {
		ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(server.ip), server, false, null);
	}

	private void join(ServerShortcuts.Shortcut shortcut) {
		ModuleManager.SERVER_SHORTCUTS.prepare(shortcut);
		ServerData server = new ServerData(shortcut.name, shortcut.ip, ServerData.Type.OTHER);
		shortcut.applyTo(server);
		join(server);
	}

	private int px(float units) {
		return Math.round(units * unit);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		int w = minecraft.getWindow().getWidth(), h = minecraft.getWindow().getHeight(), gui = minecraft.getWindow().getGuiScale();
		unit = Math.min(h / HIGH, w / WIDE) * Mth.clamp(t().menuScale, 0.7f, 1.1f);
		hits.begin(minecraft.mouseHandler.xpos() * w / Math.max(1, minecraft.getWindow().getScreenWidth()), minecraft.mouseHandler.ypos() * h / Math.max(1, minecraft.getWindow().getScreenHeight()));
		Draw.pixelScale = 1;
		float open = t().animations ? Math.min(1, (System.currentTimeMillis() - openedAt) / 420f) : 1, shown = 1 - (1 - open) * (1 - open) * (1 - open);
		String buttons = look().buttons().get();

		g.pose().pushMatrix();
		g.pose().scale(1f / gui, 1f / gui);
		Draw.fade = shown;
		if (!bare) veil(g, w, h, Draw.eased("title-cards", buttons.equals("Cards")));
		figure(g, buttons, shown);
		if (!bare) {
			g.nextStratum();
			g.pose().translate(0, (1 - shown) * px(6));
			wordmark(g);
			switch (buttons) {
				case "Orbit" -> orbit(g, w, h);
				case "Cards" -> cards(g, w, h);
				default -> rows(g);
			}
			if (!buttons.equals("Cards")) shortcuts(g, h);
			version(g, w, h);
			account(g, w);
		}
		g.pose().popMatrix();
		Draw.fade = 1;
		hits.end();
		glance(h);
	}

	private void figure(GuiGraphics g, String buttons, float shown) {
		Pose pose = switch (look().pose().get()) {
			case "Fishes" -> Pose.FISHES;
			case "Stands" -> Pose.STANDS;
			case "Waves" -> Pose.WAVES;
			case "Floats" -> Pose.FLOATS;
			case "Nobody" -> null;
			default -> Pose.SITS;
		};
		if (pose == null) return;
		figureSeen = System.currentTimeMillis();
		MenuFigure.Spot spot = switch (buttons) {
			// the rod needs room inside the circle
			case "Orbit" -> pose == Pose.FISHES ? new MenuFigure.Spot(0.53f, -0.1f, 1.15f) : new MenuFigure.Spot(0.36f, -0.12f, 1.35f);
			case "Cards" -> new MenuFigure.Spot(0.02f, 0.24f, 1.15f);
			default -> new MenuFigure.Spot(0.40f, -0.16f, 1.55f);
		};
		LiveBackdrop.Scene scene = look().customBackground() && !t().menuImage ? MenuBackground.scene() : null;
		FIGURE.draw(g, pose, spot, scene, look().detailNow().equals("Low"), shown);
	}

	/** Looks at the way that was just chosen, once the mouse has stayed on it for a moment. */
	private void glance(int h) {
		if (glanced || System.currentTimeMillis() - hotSince < GLANCE_AFTER) return;
		glanced = true;
		FIGURE.glance((float) (hits.mouseY / h));
	}

	private void heat(int way) {
		if (way == hot) return;
		hot = way;
		hotSince = System.currentTimeMillis();
		glanced = false;
	}

	/** Darkens the side the buttons are on, with nothing to see where it ends. */
	private void veil(GuiGraphics g, int w, int h, float below) {
		boolean clouds = look().backdrop().is("Clouds");
		float side = (1 - below) * (clouds ? 0.58f : 0.62f), reach = clouds ? 0.82f : 0.78f, bottom = below * 0.7f;
		int color = clouds ? DUSK : NIGHT, steps = 16;
		Draw.begin(g);
		for (int i = 0; i < steps; i++) {
			float a = i / (float) steps, b = (i + 1) / (float) steps;
			if (side > 0) {
				int near = Draw.withAlpha(color, dim(side, a)), far = Draw.withAlpha(color, dim(side, b));
				Draw.solid(g, w * reach * a, 0, w * reach * b, h, near, near, far, far);
			}
			if (bottom > 0) {
				int near = Draw.withAlpha(NIGHT, dim(bottom, a)), far = Draw.withAlpha(NIGHT, dim(bottom, b));
				Draw.solid(g, 0, h * (1 - 0.6f * b), w, h * (1 - 0.6f * a), far, near, near, far);
			}
		}
		Draw.end(g);
	}

	private static int dim(float most, float at) {
		return Math.round(255 * most * (1 + Mth.cos(Mth.PI * at)) / 2);
	}

	private void wordmark(GuiGraphics g) {
		int x = px(30), y = px(24), mark = px(19);
		Draw.icon(g, "logo", x, y, mark, WHITE);
		Draw.icon(g, "logo-inner", x, y, mark, t().accent());
		text(g, "AETHER", NAME, x + mark + px(6), y + mark / 2f, 22, WHITE);
	}

	/** Sharp text from the font file, vertically centred on {@code centerY}; its size in units, places in pixels. */
	private float text(GuiGraphics g, String s, String font, float x, float centerY, float em, int color) {
		return Draw.crisp(g, s, font, x, centerY - px(em) * 0.62f, px(em), color);
	}

	private float textWidth(String s, String font, float em) {
		return Draw.crispWidth(s, font, px(em));
	}

	private String fit(String s, String font, float em, float width) {
		while (s.length() > 3 && textWidth(s, font, em) > width) s = s.substring(0, s.length() - 2).stripTrailing() + "\u2026";
		return s;
	}

	/** A plate over the picture, dark enough for its text on any backdrop. */
	private void plate(GuiGraphics g, int x1, int y1, int x2, int y2, int r, float lit) {
		boolean light = t().light();
		int under = Draw.withAlpha(t().bg(), light ? 0xE0 : 0xD8);
		int fill = light ? Draw.over(under, Draw.withAlpha(WHITE, Math.round(0x50 + 0xA0 * lit))) : Draw.over(under, Draw.withAlpha(WHITE, Math.round(0x08 + 0x20 * lit)));
		Draw.begin(g);
		Draw.round(g, x1, y1, x2, y2, r, fill);
		Draw.outline(g, x1, y1, x2, y2, r, Draw.withAlpha(light ? 0xFF000000 : WHITE, Math.round((light ? 0x18 : 0x14) + 0x18 * lit)));
		Draw.end(g);
	}

	private String more(Way way) {
		if (way.more.isEmpty()) return "";
		String ip = ConfigManager.UI.lastServerIp;
		for (ServerShortcuts.Shortcut shortcut : ModuleManager.SERVER_SHORTCUTS.shortcuts) {
			if (!shortcut.ip.equalsIgnoreCase(ip)) continue;
			int online = ModuleManager.SERVER_SHORTCUTS.status(ip).online();
			return online < 0 ? way.more : way.more + " \u00b7 " + L.tr("aether.title.online", "%s online", String.valueOf(online));
		}
		return way.more;
	}

	// ---- a column of plates; the one under the mouse opens to the right

	private void rows(GuiGraphics g) {
		int x = px(30), y = px(66);
		for (int i = 0; i < ways.size(); i++) {
			Way way = ways.get(i);
			float lit = Draw.eased("title-row" + i, i == hot);
			int h = px(i == 0 ? 33 : 23), x2 = x + px(142 + 16 * lit), r = px(8);
			if (hits.hovered(x, y, x2, y + h)) heat(i);
			if (i == 0) Draw.primaryButton(g, x, y, x2, y + h, r, lit);
			else plate(g, x, y, x2, y + h, r, lit);
			int color = i == 0 ? Draw.ON_PRIMARY : t().text(), icon = px(11);
			icon(g, way, x + px(10), y + (h - icon) / 2, icon, i == 0 ? color : Draw.mix(t().textDim(), color, lit));
			String more = i == 0 ? more(way) : "";
			float left = x + px(30), room = px(98), middle = y + h / 2f;
			text(g, fit(way.label, SEMIBOLD, 8.8f, room), SEMIBOLD, left, more.isEmpty() ? middle : middle - px(4.4f), 8.8f, color);
			if (!more.isEmpty()) text(g, fit(more, MEDIUM, 6, room), MEDIUM, left, middle + px(6.2f), 6, Draw.withAlpha(color, 0xC8));
			int arrow = px(9);
			Draw.icon(g, "chevron-right", x2 - px(8) - arrow - px(5 * (1 - lit)), y + (h - arrow) / 2, arrow, Draw.alpha(color, lit));
			hits.add(x, y, x2, y + h, (mx, my, b) -> way.go.run());
			y += h + px(4.5f);
		}
	}

	private static void icon(GuiGraphics g, Way way, int x, int y, int size, int color) {
		Draw.icon(g, way.icon, x, y, size, color);
		if (way.icon.equals("logo")) Draw.icon(g, "logo-inner", x, y, size, color);
	}

	// ---- places on a circle around the player

	private void orbit(GuiGraphics g, int w, int h) {
		float cx = w * 0.68f, cy = h * 0.54f, radius = 125 * unit;
		Draw.begin(g, 1000);
		ring(g, cx, cy, radius, 0, 1, 0.35f * unit, 0x33FFFFFF);
		ring(g, cx, cy, radius, System.currentTimeMillis() % 26000 / 26000f, 0.05f, 0.55f * unit, 0x99FFFFFF);
		Draw.end(g);
		for (int i = 0; i < ways.size(); i++) {
			Way way = ways.get(i);
			float angle = (180 - (i - (ways.size() - 1) / 2f) * -19.5f) * Mth.DEG_TO_RAD, lit = Draw.eased("title-orbit" + i, i == hot);
			int x = Math.round(cx + Mth.cos(angle) * radius), y = Math.round(cy - Mth.sin(angle) * radius);
			String more = i == 0 ? more(way) : "";
			String label = fit(way.label, SEMIBOLD, 8.4f, px(110)), under = more.isEmpty() ? "" : fit(more, MEDIUM, 6, px(110));
			float textW = Math.max(textWidth(label, SEMIBOLD, 8.4f), under.isEmpty() ? 0 : textWidth(under, MEDIUM, 6));
			int half = px(15), left = Math.round(x - px(24) - textW);
			if (hits.hovered(left, y - half, x + half, y + half)) heat(i);
			grown(g, x, y, 1 + 0.24f * lit, () -> {
				plate(g, x - half, y - half, x + half, y + half, half, 0);
				Draw.round(g, x - half, y - half, x + half, y + half, half, Draw.alpha(t().primary(0), lit));
				icon(g, way, x - px(5.5f), y - px(5.5f), px(11), Draw.mix(t().text(), Draw.ON_PRIMARY, lit));
			});
			float right = x - px(24) - px(5) * lit;
			int color = Draw.mix(SOFT_WHITE, WHITE, lit);
			grown(g, right, y, 1 + 0.18f * lit, () -> {
				float line = under.isEmpty() ? y : y - px(4.2f);
				text(g, label, SEMIBOLD, right - textWidth(label, SEMIBOLD, 8.4f), line, 8.4f, color);
				if (!under.isEmpty()) text(g, under, MEDIUM, right - textWidth(under, MEDIUM, 6), y + px(5.8f), 6, 0xC0FFFFFF);
			});
			hits.add(left, y - half, x + half, y + half, (mx, my, b) -> way.go.run());
		}
	}

	/** Grown by the pose and not by its sizes: icons and letters are pictures made for one size each. */
	private static void grown(GuiGraphics g, float x, float y, float by, Runnable drawing) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(by, by);
		g.pose().translate(-x, -y);
		drawing.run();
		g.pose().popMatrix();
	}

	/** A part of a circle as a line with soft sides; {@code from} and {@code part} of the way around. */
	private static void ring(GuiGraphics g, float cx, float cy, float radius, float from, float part, float half, int color) {
		color = Draw.fa(color);
		int clear = color & 0xFFFFFF, steps = Math.max(8, Math.round(180 * part));
		float[] at = {radius - half - 0.5f, radius - half + 0.5f, radius + half - 0.5f, radius + half + 0.5f};
		Atlas.Spot white = Atlas.current().white;
		for (int i = 0; i < steps; i++) {
			float a = (from + part * i / steps) * Mth.TWO_PI, b = (from + part * (i + 1) / steps) * Mth.TWO_PI;
			float ax = Mth.cos(a), ay = Mth.sin(a), bx = Mth.cos(b), by = Mth.sin(b);
			for (int line = 0; line < 3; line++) {
				float in = at[line], out = at[line + 1];
				Draw.begin(g).addFree(white, cx + bx * out, cy + by * out, cx + ax * out, cy + ay * out, cx + ax * in, cy + ay * in, cx + bx * in, cy + by * in, line == 2 ? clear : color, line == 0 ? clear : color);
				Draw.end(g);
			}
		}
	}

	// ---- cards along the lower edge; the one under the mouse opens

	private void cards(GuiGraphics g, int w, int h) {
		int n = ways.size(), gap = px(6), high = px(84), y1 = h - px(20) - high;
		float[] lit = new float[n];
		int all = gap * (n - 1);
		for (int i = 0; i < n; i++) {
			lit[i] = Draw.eased("title-card" + i, i == hot);
			all += px(54 + 96 * lit[i]);
		}
		int x = (w - all) / 2;
		for (int i = 0; i < n; i++) {
			Way way = ways.get(i);
			int x2 = x + px(54 + 96 * lit[i]);
			if (hits.hovered(x, y1, x2, y1 + high)) heat(i);
			plate(g, x, y1, x2, y1 + high, px(11), lit[i]);
			icon(g, way, x + px(10), y1 + px(10), px(14), Draw.mix(t().textDim(), t().text(), lit[i]));
			float words = Mth.clamp(lit[i] * 2 - 1, 0, 1);
			if (words > 0) {
				String more = i == 0 ? more(way) : "";
				float bottom = y1 + high - px(more.isEmpty() ? 14 : 21);
				text(g, fit(way.label, SEMIBOLD, 9.4f, px(130)), SEMIBOLD, x + px(10), bottom, 9.4f, Draw.alpha(t().text(), words));
				if (!more.isEmpty()) text(g, fit(more, MEDIUM, 6, px(130)), MEDIUM, x + px(10), y1 + high - px(11), 6, Draw.alpha(t().textDim(), words));
			}
			hits.add(x, y1, x2, y1 + high, (mx, my, b) -> way.go.run());
			x = x2 + gap;
		}
	}

	// ---- around the buttons

	/** The recorded ways to game modes: a light for the server, its players and ping under the mouse, one click in. */
	private void shortcuts(GuiGraphics g, int h) {
		ServerShortcuts module = ModuleManager.SERVER_SHORTCUTS;
		if (!module.panelShown()) return;
		float x = px(30), end = px(300);
		int y = h - px(26), dot = Math.max(1, px(1.7f));
		for (ServerShortcuts.Shortcut shortcut : module.shortcuts) {
			String name = fit(shortcut.name, SEMIBOLD, 7.4f, px(90));
			float wide = px(7.4f) + textWidth(name, SEMIBOLD, 7.4f);
			if (x + wide > end) return;
			ServerShortcuts.Status status = module.status(shortcut.ip);
			boolean hover = hits.hovered(Math.round(x) - px(6), y - px(9), Math.round(x + wide) + px(6), y + px(9));
			Draw.circle(g, Math.round(x) + dot, y, dot, status.online() >= 0 ? ONLINE : status.offline() ? OFFLINE : UNKNOWN);
			text(g, name, SEMIBOLD, x + px(7.4f), y, 7.4f, Draw.mix(SOFT_WHITE, WHITE, Draw.eased(shortcut, hover)));
			if (hover) text(g, state(status), MEDIUM, x + px(7.4f), y - px(11), 6, 0xC0FFFFFF);
			hits.add(Math.round(x) - px(6), y - px(9), Math.round(x + wide) + px(6), y + px(9), (mx, my, b) -> join(shortcut));
			x += wide + px(18);
		}
	}

	private static String state(ServerShortcuts.Status status) {
		if (status.online() < 0) return status.offline() ? L.ui("title.offline", "Offline") : "\u2026";
		String online = L.tr("aether.title.online", "%s online", String.valueOf(status.online()));
		return status.ping() < 0 ? online : online + " \u00b7 " + status.ping() + " ms";
	}

	private void version(GuiGraphics g, int w, int h) {
		String line = "Aether " + AetherClient.VERSION + " \u00b7 Minecraft " + SharedConstants.getCurrentVersion().name();
		text(g, line, MEDIUM, w - px(8) - textWidth(line, MEDIUM, 5), h - px(8), 5, 0x66FFFFFF);
	}

	/** Who one is playing as; with the account switcher installed the chip opens it. Beside it the brush. */
	private void account(GuiGraphics g, int w) {
		boolean switcher = installed("ias");
		String nick = minecraft.getUser().getName();
		int y1 = px(12), y2 = y1 + px(20), x2 = w - px(12), x1 = Math.round(x2 - textWidth(nick, SEMIBOLD, 7.4f)) - px(30), r = px(9);
		plate(g, x1, y1, x2, y2, r, switcher ? Draw.eased("title-account", hits.hovered(x1, y1, x2, y2)) : 0);
		PlayerFaceRenderer.draw(g, minecraft.getSkinManager().createLookup(minecraft.getGameProfile(), false).get(), x1 + px(7), y1 + px(4), px(12));
		text(g, nick, SEMIBOLD, x1 + px(23), (y1 + y2) / 2f, 7.4f, t().text());
		if (switcher) hits.add(x1, y1, x2, y2, (mx, my, b) -> open("ru.vidtu.ias.screen.AccountScreen"));

		int brush2 = x1 - px(7), brush1 = brush2 - px(20);
		plate(g, brush1, y1, brush2, y2, r, Draw.eased("title-brush", choosing || hits.hovered(brush1, y1, brush2, y2)));
		Draw.icon(g, "brush", brush1 + px(5), y1 + px(5), px(10), t().text());
		float open = Draw.eased("title-choices", choosing);
		if (open > 0) choices(g, x2, y2 + px(4), open);
		hits.add(brush1, y1, brush2, y2, (mx, my, b) -> choosing = !choosing);
	}

	private void choices(GuiGraphics g, int x2, int y1, float open) {
		record Choice(String name, ModeSetting setting) {
		}
		TitleMenu look = look();
		List<Choice> all = List.of(new Choice("backdrop", look.backdrop()), new Choice("pose", look.pose()), new Choice("buttons", look.buttons()), new Choice("detail", look.detail()));
		float em = 5.8f;
		int line = px(13), pad = px(9), names = 0, widest = 0;
		for (Choice choice : all) {
			names = Math.max(names, Math.round(textWidth(L.setting(look, choice.setting), MEDIUM, 6.2f)) + px(9));
			int wide = 0;
			for (String mode : choice.setting.modes) wide += Math.round(textWidth(L.mode(mode), MEDIUM, em)) + px(11.5f);
			widest = Math.max(widest, wide);
		}
		int x1 = x2 - names - widest - 2 * pad, y2 = y1 + px(16) + line * all.size() + px(3) * (all.size() - 1);
		float before = Draw.fade;
		Draw.fade = before * open;
		g.nextStratum();
		g.pose().pushMatrix();
		g.pose().translate(0, -px(5) * (1 - open));
		boolean light = t().light();
		Draw.begin(g);
		Draw.round(g, x1, y1, x2, y2, px(11), light ? 0xF8FFFFFF : 0xF61C1F29);
		Draw.outline(g, x1, y1, x2, y2, px(11), light ? 0x1F000000 : 0x14FFFFFF);
		Draw.end(g);
		// a click beside the panel closes it and does nothing else
		if (choosing) {
			hits.add(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE, (mx, my, b) -> choosing = false);
			hits.add(x1, y1, x2, y2, (mx, my, b) -> {
			});
		}
		int y = y1 + px(8);
		for (Choice choice : all) {
			text(g, L.setting(look, choice.setting), MEDIUM, x1 + pad, y + line / 2f, 6.2f, t().textMuted());
			int x = x1 + pad + names;
			for (String mode : choice.setting.modes) {
				int wide = Math.round(textWidth(L.mode(mode), MEDIUM, em)) + px(10);
				boolean on = mode.equals(choice.setting == look.detail() ? look.detailNow() : choice.setting.get()), hover = hits.hovered(x, y, x + wide, y + line);
				if (on) Draw.round(g, x, y, x + wide, y + line, px(5), t().selected());
				text(g, L.mode(mode), MEDIUM, x + px(5), y + line / 2f, em, on || hover ? t().text() : t().textDim());
				if (choosing) hits.add(x, y, x + wide, y + line, (mx, my, b) -> choose(choice.setting, mode));
				x += wide + px(1.5f);
			}
			y += line + px(3);
		}
		g.pose().popMatrix();
		Draw.fade = before;
	}

	private static void choose(ModeSetting setting, String mode) {
		if (setting == look().detail()) look().chooseDetail(mode);
		else setting.set(mode);
		ConfigManager.markDirty();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		var window = minecraft.getWindow();
		if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) hits.click(event.x() * window.getGuiScale(), event.y() * window.getGuiScale(), event.button());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		switch (event.key()) {
			case GLFW.GLFW_KEY_ESCAPE -> choosing = false;
			case GLFW.GLFW_KEY_F1 -> bare = !bare;
			case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_TAB -> heat((hot + 1) % ways.size());
			case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_LEFT -> heat((hot + ways.size() - 1) % ways.size());
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> ways.get(hot).go.run();
			default -> {
				return super.keyPressed(event);
			}
		}
		return true;
	}
}
