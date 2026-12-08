package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The main menu in the client's look: a glass panel over the vanilla panorama with the usual ways in, plus
 * one click back to the last server.
 */
public class AetherTitleScreen extends Screen {
	private final HitList hits = new HitList();
	private final Widgets w = new Widgets(hits);
	private final long openedAt = System.currentTimeMillis();
	private float scale = 1;

	public AetherTitleScreen() {
		super(Component.literal("Aether"));
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		// the backdrop crisp, without the menu blur on top
		if (ModuleManager.TITLE_MENU.customBackground()) MenuBackground.render(g, width, height);
		else super.renderBackground(g, mouseX, mouseY, delta);
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	/** Another mod's screen (Mod Menu, In-Game Account Switcher) if it's installed, else null. */
	private Screen external(String className) {
		try {
			return (Screen) Class.forName(className).getConstructor(Screen.class).newInstance(this);
		} catch (ReflectiveOperationException | LinkageError e) {
			return null;
		}
	}

	private static boolean installed(String modId) {
		return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(modId);
	}

	private static final int SHORTCUTS_W = 150;

	/** Text cut to a width, for the sharp font. */
	private static String fit(String s, String font, float em, float width) {
		while (s.length() > 3 && Draw.crispWidth(s, font, em) > width) s = s.substring(0, s.length() - 2).stripTrailing() + "…";
		return s;
	}

	/** The shortcuts beside the main column, in the same glass as its buttons: server online and ping, one click in. */
	private void drawShortcuts(GuiGraphics g, int panelX, int panelY, int panelH) {
		var module = ModuleManager.SERVER_SHORTCUTS;
		if (!module.panelShown()) return;
		// narrower on a small screen rather than gone
		int rowH = 24, x2 = panelX - 10, pw = Math.min(SHORTCUTS_W, x2 - 6), x1 = x2 - pw;
		if (pw < 100) return;
		List<dev.aether.modules.ServerShortcuts.Shortcut> list = module.shortcuts;
		int rows = Math.min(list.size(), 6);
		if (rows == 0) return;
		int h = 18 + (rows == 0 ? 34 : rows * rowH + 4);
		int y1 = panelY + Math.max(0, (panelH - h) / 2);
		Draw.round(g, x1, y1, x2, y1 + h, 11, glass(false));
		Draw.outline(g, x1, y1, x2, y1 + h, 11, Draw.withAlpha(t().text(), 0x22));
		text(g, L.ui("title.shortcuts", "Quick join").toUpperCase(), MEDIUM, x1 + 10, y1 + 10, 5.2f, t().textMuted());
		for (int i = 0; i < rows; i++) {
			var s = list.get(i);
			int ry = y1 + 18 + i * rowH, rx1 = x1 + 4, rx2 = x2 - 4;
			if (hits.hovered(rx1, ry, rx2, ry + rowH - 2)) Draw.round(g, rx1, ry, rx2, ry + rowH - 2, 8, t().accent(0x30));
			g.pose().pushMatrix();
			g.pose().translate(rx1 + 5, ry + 5);
			g.pose().scale(0.75f, 0.75f);
			g.renderItem(s.iconStack(), 0, 0);
			g.pose().popMatrix();
			var status = module.status(s.ip);
			String ping = status.online() >= 0 && status.ping() >= 0 ? status.ping() + " ms" : "";
			float pingW = ping.isEmpty() ? 0 : Draw.crispWidth(ping, MEDIUM, 5.4f) + 6;
			text(g, fit(s.name, MEDIUM, 6.6f, rx2 - rx1 - 28 - pingW), MEDIUM, rx1 + 22, ry + 7, 6.6f, t().text());
			String online = status.online() >= 0 ? L.tr("aether.title.online", "%s online", String.valueOf(status.online())) : status.offline() ? L.ui("title.offline", "No connection") : "...";
			text(g, fit(online, MEDIUM, 5.4f, rx2 - rx1 - 28), MEDIUM, rx1 + 22, ry + 16, 5.4f, status.offline() ? 0xFFFF7A7A : t().textDim());
			if (!ping.isEmpty()) {
				long ms = status.ping();
				text(g, ping, MEDIUM, rx2 - 6 - (pingW - 6), ry + 7, 5.4f, ms < 80 ? 0xFF5FE0B8 : ms < 160 ? 0xFFFFD34D : 0xFFFF4D5E);
			}
			hits.add(rx1, ry, rx2, ry + rowH - 2, (mx, my, b) -> {
				module.prepare(s);
				ServerData data = new ServerData(s.name, s.ip, ServerData.Type.OTHER);
				s.applyTo(data);
				ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(s.ip), data, false, null);
			});
		}
	}

	@Override
	public void tick() {
		ModuleManager.SERVER_SHORTCUTS.tickStatus();
	}

	@Override
	public void removed() {
		ModuleManager.SERVER_SHORTCUTS.stopStatus();
	}

	/** The main action with the aurora flowing around its edge, the others dark glass (see Draw). */
	private void pill(GuiGraphics g, int x, int y, int w, int h, String icon, String label, boolean primary, Runnable onClick) {
		float hover = Draw.eased("title:" + icon, hits.hovered(x, y, x + w, y + h));
		if (primary) Draw.auroraButton(g, x, y, x + w, y + h, 7, hover);
		else Draw.glassPlate(g, x, y, x + w, y + h, hover, glass(false));
		int color = t().text();
		String font = primary ? SEMIBOLD : MEDIUM;
		String text = label;
		while (text.length() > 4 && Draw.crispWidth(text, font, LABEL_EM) > w - 44) text = text.substring(0, text.length() - 2).stripTrailing() + "…";
		float tw = Draw.crispWidth(text, font, LABEL_EM), total = tw + 15, tx = x + (w - total) / 2;
		Draw.icon(g, icon, Math.round(tx), y + (h - 10) / 2, 10, color);
		text(g, text, font, tx + 15, y + h / 2f, LABEL_EM, color);
		hits.add(x, y, x + w, y + h, (mx, my, b) -> onClick.run());
	}

	private static final String MEDIUM = "inter_medium.ttf", SEMIBOLD = "inter_semibold.ttf";

	/** Gets the menu's fonts and icons ready off the render thread, see Tex.warmUp. */
	public static void warmUp() {
		Tex.warmUp(List.of(MEDIUM, SEMIBOLD, "space_grotesk_bold.ttf"),
				List.of("arrow-up-right", "globe", "log-out", "logo", "logo-inner", "package", "sliders-horizontal", "swords", "user", "users"));
	}
	private static final float LABEL_EM = 7.6f;

	/** Sharp text from the font file, vertically centred on {@code centerY}. */
	private static float text(GuiGraphics g, String s, String font, float x, float centerY, float em, int color) {
		return Draw.crisp(g, s, font, x, centerY - em * 0.62f, em, color);
	}

	private static void textCenter(GuiGraphics g, String s, String font, float cx, float centerY, float em, int color) {
		text(g, s, font, cx - Draw.crispWidth(s, font, em) / 2, centerY, em, color);
	}

	/** Wide enough for the longest label, within reason. */
	private static int pillWidth(String... labels) {
		float max = 0;
		for (String l : labels) max = Math.max(max, Draw.crispWidth(l, SEMIBOLD, LABEL_EM));
		return Math.max(150, Math.min(240, Math.round(max) + 15 + 44));
	}

	/** A dark, mostly opaque glass that stands out over a bright backdrop. */
	private int glass(boolean hover) {
		int dark = Draw.mix(0xFF000000, t().bg() | 0xFF000000, 0.6f);
		return Draw.withAlpha(hover ? Draw.mix(dark, t().accent(), 0.18f) : dark, hover ? 0xE0 : 0xC8);
	}

	private void join(String name, String ip) {
		ServerData data = new ServerData(name, ip, ServerData.Type.OTHER);
		ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(ip), data, false, null);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		// the panel is much smaller than the client menu, so it sits a bit larger, still fitting the height
		// sized on its own: the main menu is meant to fill the screen more than the client menu
		float fit = Math.min(1f, Math.min(width / 700f, height / 450f)) * t().menuScale;
		scale = Math.min(fit * 1.35f, height / 300f);
		int vw = (int) (width / scale), vh = (int) (height / scale);
		w.beginFrame();
		hits.begin(mouseX / scale, mouseY / scale);
		hits.scale = scale;
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale() * scale;
		float open = t().animations ? Math.min(1, (System.currentTimeMillis() - openedAt) / 420f) : 1;
		float e = 1 - (1 - open) * (1 - open) * (1 - open);
		Draw.fade = e;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);
		g.pose().translate(0, (1 - e) * 6);

		String last = ConfigManager.UI.lastServerIp;
		boolean mods = installed("modmenu"), accounts = installed("ias");
		String continueName = null;
		if (!last.isEmpty()) {
			String name = ConfigManager.UI.lastServerName.isEmpty() ? last : ConfigManager.UI.lastServerName;
			continueName = L.tr("aether.title.continue", "Continue: %s", name.equalsIgnoreCase(last) ? ConfigManager.UI.address(name) : name);
		}
		int bw = pillWidth(continueName == null ? "" : continueName, L.tr("menu.singleplayer", "Singleplayer"), L.tr("menu.multiplayer", "Multiplayer")), bh = 22, gap = 6;
		int contentH = 44 + 16 + (last.isEmpty() ? 0 : bh + gap) + 2 * (bh + gap) + 10 + 24;
		int cx = vw / 2, y = (vh - contentH) / 2 - 6;
		if (ModuleManager.SERVER_SHORTCUTS.panelShown()) {
			// no room for the shortcuts beside a centred column: the column moves right to make it
			int left = cx - bw / 2 - 26 - 10 - SHORTCUTS_W;
			if (left < 6) cx = Math.max(cx, Math.min(cx + 6 - left, vw - bw / 2 - 12));
		}
		int bx = cx - bw / 2;
		drawShortcuts(g, bx - 26, y, contentH);

		Draw.glow(g, cx, y + contentH / 2, bw, contentH * 3 / 4, 0x70000000);

		// wordmark
		// the name rasterized from the font at its real size, so it stays sharp
		float em = 30;
		int tw = Math.round(Draw.crispWidth("AETHER", "space_grotesk_bold.ttf", em)), mark = 26, lx = cx - (mark + 9 + tw) / 2;
		// over the night sky in every theme, so always white
		Draw.icon(g, "logo", lx, y + 2, mark, 0xFFFFFFFF);
		Draw.icon(g, "logo-inner", lx, y + 2, mark, t().accent());
		Draw.crisp(g, "AETHER", "space_grotesk_bold.ttf", lx + mark + 8, y - 3, em, 0xFFFFFFFF);
		textCenter(g, L.ui("title.sub", "client  ·  ") + "v" + AetherClient.VERSION, MEDIUM, cx, y + 38, 6.4f, 0xB0FFFFFF);
		y += 44 + 16;

		if (!last.isEmpty()) {
			String name = ConfigManager.UI.lastServerName.isEmpty() ? last : ConfigManager.UI.lastServerName;
			pill(g, bx, y, bw, bh, "arrow-up-right", continueName, true, () -> join(name, last));
			y += bh + gap;
		}
		pill(g, bx, y, bw, bh, "user", L.tr("menu.singleplayer", "Singleplayer"), last.isEmpty(), () -> minecraft.setScreen(new SelectWorldScreen(this)));
		y += bh + gap;
		pill(g, bx, y, bw, bh, "globe", L.tr("menu.multiplayer", "Multiplayer"), false, () -> minecraft.setScreen(new JoinMultiplayerScreen(this)));
		y += bh + gap + 10;

		// everything else as round icon buttons, named on hover
		List<Object[]> icons = new java.util.ArrayList<>();
		icons.add(new Object[]{"sliders-horizontal", L.tr("menu.options", "Options..."), (Runnable) () -> minecraft.setScreen(new OptionsScreen(this, minecraft.options))});
		icons.add(new Object[]{"logo", L.ui("title.client", "Client menu"), (Runnable) () -> minecraft.setScreen(new AetherScreen())});
		icons.add(new Object[]{"swords", L.ui("arena", "Arena"), (Runnable) () -> minecraft.setScreen(new ArenaScreen(this))});
		if (mods) icons.add(new Object[]{"package", L.tr("aether.title.mods", "Mods (%d)", net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods().size()), (Runnable) () -> {
			Screen s = external("com.terraformersmc.modmenu.gui.ModsScreen");
			if (s != null) minecraft.setScreen(s);
		}});
		if (accounts) icons.add(new Object[]{"users", L.ui("title.accounts", "Accounts"), (Runnable) () -> {
			Screen s = external("ru.vidtu.ias.screen.AccountScreen");
			if (s != null) minecraft.setScreen(s);
		}});
		icons.add(new Object[]{"log-out", L.tr("menu.quit", "Quit Game"), (Runnable) minecraft::stop});
		int d = 24, igap = 8, rowW = icons.size() * d + (icons.size() - 1) * igap, ix = cx - rowW / 2;
		String tip = null;
		for (Object[] ic : icons) {
			boolean hover = hits.hovered(ix, y, ix + d, y + d);
			Draw.glassPlate(g, ix, y, ix + d, y + d, Draw.eased("title:" + ic[0], hover), glass(false));
			Draw.icon(g, (String) ic[0], ix + 7, y + 7, 10, t().text());
			Runnable run = (Runnable) ic[2];
			hits.add(ix, y, ix + d, y + d, (mx, my, b) -> run.run());
			if (hover) tip = (String) ic[1];
			ix += d + igap;
		}
		if (tip != null) {
			int tw2 = Math.round(Draw.crispWidth(tip, MEDIUM, 6.2f)) + 14;
			Draw.round(g, cx - tw2 / 2, y + d + 4, cx + tw2 / 2, y + d + 16, 6, glass(false));
			textCenter(g, tip, MEDIUM, cx, y + d + 10, 6.2f, t().text());
		}

		// who you're playing as; with the account switcher installed, the chip opens it
		String user = minecraft.getUser().getName();
		int cw = Math.round(Draw.crispWidth(user, SEMIBOLD, 7.4f)) + 32, cx2 = vw - 10, cx1 = cx2 - cw, cy1 = 10, cy2 = 30;
		boolean chipHover = accounts && hits.hovered(cx1, cy1, cx2, cy2);
		Draw.round(g, cx1, cy1, cx2, cy2, 10, glass(chipHover));
		net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, minecraft.getSkinManager().createLookup(minecraft.getGameProfile(), false).get(), cx1 + 5, cy1 + 4, 12);
		text(g, user, SEMIBOLD, cx1 + 23, cy1 + 10, 7.4f, t().text());
		if (accounts) hits.add(cx1, cy1, cx2, cy2, (mx, my, b) -> {
			Screen s = external("ru.vidtu.ias.screen.AccountScreen");
			if (s != null) minecraft.setScreen(s);
		});
		text(g, "Minecraft " + SharedConstants.getCurrentVersion().name(), MEDIUM, 8, vh - 11, 6.8f, t().textMuted());
		g.pose().popMatrix();
		Draw.fade = 1;
		hits.end();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		hits.click(event.x() / scale, event.y() / scale, event.button());
		return true;
	}
}
