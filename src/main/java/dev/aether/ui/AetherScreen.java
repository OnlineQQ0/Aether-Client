package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.config.UiState;
import dev.aether.friends.Friends;
import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.modules.FastUse;
import dev.aether.setting.*;
import dev.aether.util.NetUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AetherScreen extends Screen {
	private static final String PAGE_CONFIGS = "CONFIGS";
	private static final String PAGE_THEMES = "THEMES";
	private static final String PAGE_FRIENDS = "FRIENDS";
	private static final String PAGE_EARTH = "EARTH";
	private static final String PAGE_PACKETS = "PACKETS";
	private static final EarthGlobe GLOBE = new EarthGlobe();
	private boolean earthGlided;
	private static final String[] FILTERS = {"ALL", "ENABLED", "DISABLED", "FAVORITES"};
	private static final int BAR_H = 0;
	private static final int CARD_H = 29;

	private final HitList hits = new HitList();
	private final Widgets w = new Widgets(hits);
	private final UiState state = ConfigManager.UI;

	private final TextField search = new TextField(32, c -> c >= 32 && c != 127, s -> state.gridScroll = 0);
	private final TextField configName = new TextField(24, c -> Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ' ', s -> {
	});
	private final TextField hexField = new TextField(9, c -> Character.digit(c, 16) >= 0 || c == '#', s -> {
	});
	private final TextField friendName = new TextField(16, c -> c < 128 && (Character.isLetterOrDigit(c) || c == '_'), s -> {
	});
	private final TextField friendSearch = new TextField(16, c -> c >= 32 && c != 127, s -> state.gridScroll = 0);
	private final TextField packetSearch = new TextField(40, c -> c >= 32 && c != 127, s -> packetScroll = 0);
	private final TextField packetInput = new TextField(256, c -> c >= 32 && c != 127 && c != '\u00a7', s -> {
	});
	private final List<TextField> fields = new ArrayList<>(List.of(search, configName, hexField, friendName, friendSearch, packetSearch, packetInput));
	private static final List<String> PACKET_FILTERS = List.of("All", "Incoming", "Outgoing", "Chat");
	private String packetFilter = "All";
	private boolean showFrequent;
	private double packetScroll;
	private dev.aether.util.PacketLog.Entry packetTop;
	/** What was sent from the packet page this session, oldest first; up and down in the field walk it. */
	private static final List<String> SENT = new ArrayList<>();
	private int sentAt;
	private final java.util.Map<String, TextField> stringFields = new java.util.HashMap<>();

	/** Id of the expanded color picker, if any. */
	private String openPicker;
	/** Overlay drawn above everything (dropdowns); clicks outside close it. */
	private java.util.function.Consumer<GuiGraphics> overlay;
	private String pendingDelete;
	private long pendingDeleteAt;
	private String toast;
	private long toastAt;

	private int gridMaxScroll;
	private float pendingMenuScale = -1;
	private int settingsMaxScroll;

	// animation clocks
	private final long openedAt = Util.getMillis();
	private String animPage;
	private long pageAt;
	private String animModule;
	private long moduleAt;

	public AetherScreen() {
		super(Component.literal("Aether"));
		hexField.onSubmit(w::submitHex);
		configName.onSubmit(this::createConfig);
		friendName.onSubmit(n -> addFriend(n, false));
		packetInput.onSubmit(this::sendFromPacketPage);
		sentAt = SENT.size();
		if (pageCategory() == null && !List.of(PAGE_CONFIGS, PAGE_THEMES, PAGE_FRIENDS, PAGE_EARTH, PAGE_PACKETS).contains(state.page)) state.page = Category.COMBAT.name();
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	private Category pageCategory() {
		for (Category c : Category.values()) if (c.name().equals(state.page)) return c;
		return null;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void removed() {
		w.cancelCapture();
		ConfigManager.saveAll();
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			super.renderBackground(g, mouseX, mouseY, delta);
			return;
		}
		if (t().blur) renderBlurredBackground(g);
		float e = ease(openedAt, 0, 260);
		if (t().dimBackground) g.fillGradient(0, 0, width, height, Draw.alpha(0x99050510, e), Draw.alpha(0xCC050510, e));
	}

	private static final int FADE_MS = 320;

	private float pageFade() {
		return ease(pageAt, 0, FADE_MS);
	}

	/** Content of a freshly opened page: fades in while rising the last few units into place. */
	private void beginPageFade(GuiGraphics g) {
		float e = pageFade();
		Draw.fade = e;
		g.pose().pushMatrix();
		g.pose().translate(0, (1 - e) * 5);
	}

	private void endFade(GuiGraphics g) {
		g.pose().popMatrix();
		Draw.fade = 1;
	}

	/** 0 to 1 with an ease-out, starting delay ms after since and taking ms; always 1 with animations off. */
	private static float ease(long since, int delay, int ms) {
		if (!t().animations) return 1;
		float x = Mth.clamp((Util.getMillis() - since - delay) / (float) ms, 0, 1);
		float k = 1 - x;
		return 1 - k * k * k;
	}

	// ------------------------------------------------------------------ layout

	private int px, py, pw, ph, sidebarW, settingsW;
	/** The menu lays itself out in a virtual space of vw x vh, drawn scaled by {@link #scale}. */
	private int vw, vh;
	private float scale = 1;

	/**
	 * The 660x420 menu takes at most about 60% of the screen's width and 70% of its height whatever the GUI scale
	 * is, then the theme's menu scale applies.
	 */
	static float menuScale(int width, int height) {
		float fit = Math.min(1f, Math.min(width * 0.62f / 520f, height * 0.72f / 340f));
		return fit * ConfigManager.THEME.menuScale;
	}

	private void layout() {
		pw = Math.min(vw - 30, 520);
		ph = Math.min(vh - 30, 340);
		px = (vw - pw) / 2;
		py = (vh - ph) / 2;
		sidebarW = 34;
		// a module's settings take the list's place instead of a column of their own
		settingsW = 0;
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		scale = menuScale(width, height);
		vw = (int) (width / scale);
		vh = (int) (height / scale);
		layout();
		w.beginFrame();
		Draw.fade = 1;
		hits.begin(mouseX / scale, mouseY / scale);
		hits.scale = scale;
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale() * scale;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);
		// opening: the panel rises and grows into place
		float open = ease(openedAt, 0, 420);
		if (open < 1) g.pose().translate(0, (1 - open) * 6);
		if (!state.page.equals(animPage)) {
			if (animPage != null) pageAt = Util.getMillis();
			animPage = state.page;
		}
		if (!java.util.Objects.equals(state.selectedModule, animModule)) {
			if (animModule != null || pageAt == 0) moduleAt = Util.getMillis();
			animModule = state.selectedModule;
		}
		java.util.function.Consumer<GuiGraphics> pendingOverlay = overlay;

		drawChrome(g);
		drawSidebar(g);
		Category category = pageCategory();
		if (category != null) {
			Module selected = state.selectedModule == null ? null : ModuleManager.byId(state.selectedModule);
			if (selected != null && selected.category != category) selected = null;
			{
				beginPageFade(g);
				drawModules(g, category, px + sidebarW, py, px + pw - settingsW, py + ph - BAR_H);
				endFade(g);
				if (settingsW > 0) {
					if (selected != null) drawSettings(g, selected, px + pw - settingsW, py, px + pw, py + ph - BAR_H);
					else drawSettingsEmpty(g, px + pw - settingsW, py, px + pw, py + ph - BAR_H);
				}
			}
		} else {
			beginPageFade(g);
			if (PAGE_CONFIGS.equals(state.page)) drawConfigs(g, px + sidebarW, py, px + pw, py + ph - BAR_H);
			else if (PAGE_FRIENDS.equals(state.page)) drawFriends(g, px + sidebarW, py, px + pw, py + ph - BAR_H);
			else if (PAGE_EARTH.equals(state.page)) drawEarth(g, px + sidebarW, py, px + pw, py + ph - BAR_H);
			else if (PAGE_PACKETS.equals(state.page)) drawPackets(g, px + sidebarW, py, px + pw, py + ph - BAR_H);
			else drawThemes(g, px + sidebarW, py, px + pw, py + ph - BAR_H);
			endFade(g);
		}
		drawToast(g);
		drawRailTip(g);

		if (pendingOverlay != null && overlay == pendingOverlay) {
			hits.beginOverlay();
			pendingOverlay.accept(g);
		}
		g.pose().popMatrix();
		hits.end();
	}

	// ------------------------------------------------------------------ frame

	private void drawChrome(GuiGraphics g) {
		// a pale panel fading out lets the night picture through and turns grey, so it stays even
		int solid = t().bg(), clear = Draw.alpha(solid, t().light() ? 1f : 0.72f);
		Draw.hgradient(g, px, py, px + pw, py + ph, t().radius + 7, solid, clear);
		Draw.outline(g, px, py, px + pw, py + ph, t().radius + 7, Draw.alpha(t().border(), 0.8f));
	}

	private void drawSidebar(GuiGraphics g) {
		int x1 = px, x2 = px + sidebarW, y1 = py, y2 = py + ph;
		Draw.vline(g, x2, y1 + 1, y2 - 1, t().border());
		railTip = null;
		drawLogo(g, x1 + (sidebarW - 13) / 2 + 1, y1 + 11);

		int y = y1 + 31;
		List<String> pages = new ArrayList<>();
		for (Category c : Category.values()) pages.add(c.name());
		pages.addAll(List.of(PAGE_FRIENDS, PAGE_EARTH, PAGE_PACKETS, PAGE_CONFIGS, PAGE_THEMES));
		int activeIndex = pages.indexOf(state.page);
		int bx1 = x1 + (sidebarW - NAV_H) / 2;
		if (activeIndex >= 0) {
			int target = y + activeIndex * NAV_STEP + (activeIndex >= Category.values().length ? NAV_DIVIDER : 0);
			float sy = w.follow("side:selection", target, 10);
			g.pose().pushMatrix();
			g.pose().translate(0, sy);
			Draw.round(g, bx1, 0, bx1 + NAV_H, NAV_H, t().radius + 1, t().accent(0x2A));
			g.pose().popMatrix();
		}
		for (Category c : Category.values()) y = sidebarItem(g, c.name(), icon(c), categoryTitle(c), y);
		Draw.hline(g, x1 + 12, y + NAV_DIVIDER / 2 - 1, x2 - 12, t().border());
		y += NAV_DIVIDER;
		y = sidebarItem(g, PAGE_FRIENDS, "users", L.ui("friends", "Friends"), y);
		y = sidebarItem(g, PAGE_EARTH, "globe", L.ui("earth", "Earth"), y);
		y = sidebarItem(g, PAGE_PACKETS, "arrow-left-right", L.ui("packets", "Packets"), y);
		y = sidebarItem(g, PAGE_CONFIGS, "folder", L.ui("configs", "Configs"), y);
		y = sidebarItem(g, PAGE_THEMES, "palette", L.ui("themes", "Themes"), y);

		// your face; hover for fps, ping and config, click to switch configs
		int fy = y2 - 26;
		if (fy < y + 4) return;
		int fx = x1 + (sidebarW - 14) / 2;
		boolean hover = hits.hovered(fx - 3, fy - 3, fx + 17, fy + 17);
		if (hover) Draw.round(g, fx - 3, fy - 3, fx + 17, fy + 17, t().radius + 1, t().hover(1));
		net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, skin(), fx + 1, fy + 1, 12);
		if (hover) {
			String ping = minecraft.hasSingleplayerServer() || minecraft.getConnection() == null ? "" : "  ·  " + NetUtil.ping() + " ms";
			tip(minecraft.getUser().getName() + "  ·  " + minecraft.getFps() + " fps" + ping + "  ·  " + ConfigManager.active(), fy + 7);
		}
		hits.add(fx - 3, fy - 3, fx + 17, fy + 17, (mx, my, b) -> overlay = gg -> drawConfigDropdown(gg, px + sidebarW + 4, fy + 17));
	}

	private String railTip, shownTip;
	private int railTipY;
	private long tipSince;

	private void tip(String text, int centerY) {
		railTip = text;
		railTipY = centerY;
	}

	/**
	 * The hovered rail icon's name, to the right of the rail, above everything else. It waits a moment before showing,
	 * so moving the pointer across the rail doesn't flash names over the page.
	 */
	private void drawRailTip(GuiGraphics g) {
		long now = net.minecraft.util.Util.getMillis();
		if (railTip == null || overlay != null) {
			shownTip = null;
			return;
		}
		if (!railTip.equals(shownTip)) {
			// sliding from one icon to the next keeps the name up; coming to the rail starts the wait
			tipSince = shownTip != null && now - tipSince >= TIP_DELAY ? now - TIP_DELAY : now;
			shownTip = railTip;
		}
		float shown = Mth.clamp((now - tipSince - TIP_DELAY) / 120f, 0, 1);
		if (shown <= 0) return;
		float old = Draw.fade;
		Draw.fade = old * shown;
		int x = px + sidebarW + 6, tw = (int) (Draw.width(railTip) * 0.8f) + 12, y = railTipY - 7;
		Draw.menuPanel(g, x, y, x + tw, y + 14);
		Draw.scaled(g, railTip, x + 6, y + 4, 0.8f, Draw.fa(t().text()), false);
		Draw.fade = old;
	}

	private static final int TIP_DELAY = 350;

	private static final int NAV_H = 20, NAV_STEP = 22, NAV_DIVIDER = 7;

	private void drawLogo(GuiGraphics g, int x, int y) {
		Draw.icon(g, "logo", x - 1, y - 1, 13, t().text());
		Draw.icon(g, "logo-inner", x - 1, y - 1, 13, t().accent());
	}

	/** The local player's skin (or the default one while it loads). */
	private net.minecraft.world.entity.player.PlayerSkin skin() {
		if (minecraft.getConnection() != null && minecraft.player != null) {
			var info = minecraft.getConnection().getPlayerInfo(minecraft.player.getUUID());
			if (info != null) return info.getSkin();
		}
		return minecraft.getSkinManager().createLookup(minecraft.getGameProfile(), false).get();
	}

	private static String categoryTitle(Category c) {
		return L.tr("aether.category." + c.name().toLowerCase(Locale.ROOT), c.title);
	}

	private int sidebarItem(GuiGraphics g, String page, String icon, String title, int y) {
		int x1 = px + (sidebarW - NAV_H) / 2, x2 = x1 + NAV_H, h = NAV_H;
		boolean active = page.equals(state.page);
		boolean hovered = hits.hovered(x1, y, x2, y + h);
		float hover = w.anim("side:" + page, hovered && !active);
		if (!active && hover > 0) Draw.round(g, x1, y, x2, y + h, t().radius + 1, t().hover(hover));
		Draw.icon(g, icon, x1 + 6, y + 6, 10, active ? t().text() : Draw.mix(t().textMuted(), t().text(), hover));
		// the page you are on is already named by its title
		if (hovered && !active) tip(title, y + h / 2);
		hits.add(x1, y, x2, y + h, (mx, my, b) -> {
			if (!state.page.equals(page)) {
				state.page = page;
				state.gridScroll = 0;
				openPicker = null;
				ConfigManager.markDirty();
			}
		});
		return y + NAV_STEP;
	}

	private static String icon(Category c) {
		return switch (c) {
			case COMBAT -> "swords";
			case PLAYER -> "user";
			case RENDER -> "eye";
			case EFFECTS -> "sparkles";
			case HUD -> "layout-grid";
			case CHAT -> "message-square";
			case MISC -> "sliders-horizontal";
		};
	}

	private static String moduleIcon(String icon) {
		return switch (icon) {
			case "target" -> "crosshair";
			case "bow" -> "bow-arrow";
			case "totem" -> "shield-plus";
			case "slots" -> "layout-grid";
			case "pearl" -> "orbit";
			case "bolt" -> "zap";
			case "trajectory" -> "spline";
			case "cursor" -> "mouse-pointer-click";
			case "compass" -> "compass";
			case "friends" -> "users";
			case "bell", "timer", "package", "skull", "message-square", "shield-alert", "sun", "hourglass", "shield", "activity", "tag", "move",
				"chevrons-right", "cloud", "scan", "monitor", "bot", "log-out", "sparkles", "refresh-cw", "home", "camera", "users", "clock" -> icon;
			default -> "info";
		};
	}

	// ------------------------------------------------------------------ module grid

	private void header(GuiGraphics g, int x, int y, String title, String subtitle) {
		Draw.title(g, title, x, y, 1.35f, t().text());
		Draw.scaled(g, subtitle, x, y + 17, 0.75f, t().textMuted(), false);
	}

	private List<Module> visibleModules(Category category) {
		String query = search.value.trim().toLowerCase(Locale.ROOT);
		List<Module> list = new ArrayList<>();
		// with a search query, search every category
		for (Module m : query.isEmpty() ? ModuleManager.in(category) : ModuleManager.all()) {
			String hay = (m.name + " " + m.description + " " + L.module(m) + " " + L.description(m)).toLowerCase(Locale.ROOT);
			if (!query.isEmpty() && !hay.contains(query)) continue;
			boolean keep = switch (state.filter) {
				case "ENABLED" -> m.isEnabled();
				case "DISABLED" -> !m.isEnabled();
				case "FAVORITES" -> m.favorite;
				default -> true;
			};
			if (keep) list.add(m);
		}
		return list;
	}

	private void drawModules(GuiGraphics g, Category category, int x1, int y1, int x2, int y2) {
		int pad = 12;
		String title = categoryTitle(category);
		Draw.title(g, title, x1 + pad, y1 + 11, 1.2f, t().text());

		// search box
		int sw = Math.min(110, (x2 - x1) / 3), sx = x2 - pad - sw, sy = y1 + 8, sh = 16;
		Draw.glassPlate(g, sx, sy, sx + sw, sy + sh, Draw.eased(search, search.focused), Draw.withAlpha(t().inset(), 0xC0));
		Draw.icon(g, "search", sx + 6, sy + 4, 9, t().textMuted());
		search.render(g, sx + 19, sy + 5, sw - 44, L.ui("search", "Search"), t().text(), t().textMuted(), t().accent(), 0.8f);
		if (!search.value.isEmpty()) {
			Draw.icon(g, "x", sx + sw - 14, sy + 5, 9, t().textDim());
			hits.add(sx + sw - 16, sy, sx + sw, sy + sh, (mx, my, b) -> search.set(""));
		} else {
			Draw.scaled(g, "Ctrl F", sx + sw - 7 - Draw.width("Ctrl F") * 0.66f, sy + 6, 0.66f, t().textMuted(), false);
		}
		hits.add(sx, sy, sx + sw - 16, sy + sh, (mx, my, b) -> focus(search));

		// filter chips: only the active one gets a quiet background, gliding between them
		int cx = x1 + pad - 7, cy = y1 + 29, chipH = 14;
		int ax = cx;
		for (String f : FILTERS) {
			int cw = (int) (Draw.width(filterLabel(f)) * 0.8f) + 14;
			if (f.equals(state.filter)) chipHighlight = new float[]{w.follow("chip:x", ax, 10), w.follow("chip:w", cw, 10)};
			else if (hits.hovered(ax, cy, ax + cw, cy + chipH)) Draw.glassPlate(g, ax, cy, ax + cw, cy + chipH, 0, Draw.withAlpha(t().inset(), 0x90));
			ax += cw + 2;
		}
		if (chipHighlight != null) {
			int hw = Math.round(chipHighlight[1]);
			g.pose().pushMatrix();
			g.pose().translate(chipHighlight[0], 0);
			Draw.selectedPlate(g, 0, cy, hw, cy + chipH, 1);
			g.pose().popMatrix();
		}
		for (String f : FILTERS) {
			String label = filterLabel(f);
			int cw = (int) (Draw.width(label) * 0.8f) + 14;
			boolean active = f.equals(state.filter);
			if (active) Draw.scaledBold(g, label, cx + 7, cy + 4, 0.8f, t().text());
			else Draw.scaled(g, label, cx + 7, cy + 4, 0.8f, t().textMuted(), false);
			hits.add(cx, cy, cx + cw, cy + chipH, (mx, my, b) -> {
				state.filter = f;
				state.gridScroll = 0;
				ConfigManager.markDirty();
			});
			cx += cw + 2;
		}
		List<Module> modules = visibleModules(category);
		List<Module> all = search.value.isBlank() ? ModuleManager.in(category) : modules;
		long enabled = all.stream().filter(Module::isEnabled).count();
		String count = L.tr("aether.ui.count_short", "%d of %d on", enabled, all.size());
		float titleEnd = x1 + pad + Draw.width(title) * 1.2f + 6;
		if (titleEnd + Draw.width(count) * 0.7f < sx - 8) Draw.scaled(g, count, titleEnd, y1 + 14, 0.7f, t().textMuted(), false);

		// grid
		int gx1 = x1 + pad, gx2 = x2 - pad, gy1 = cy + 19, gy2 = y2 - 8;
		int gap = 4, cols = Math.max(1, (gx2 - gx1 + gap) / (176 + gap));
		int cardW = (gx2 - gx1 - gap * (cols - 1)) / cols;
		int rows = (modules.size() + cols - 1) / cols;

		// the open module's settings unfold under its row and fold away again
		int selIndex = -1;
		for (int i = 0; i < modules.size(); i++) if (modules.get(i).id.equals(state.selectedModule)) selIndex = i;
		String target = selIndex >= 0 ? state.selectedModule : null;
		if (target != null && !target.equals(expandedId)) {
			expandedId = target;
			w.set("expand", 0);
			revealExpand = true;
		}
		float expandH = w.follow("expand", target != null ? expandFullH : 0, 14);
		int expIndex = -1;
		if (expandedId != null) for (int i = 0; i < modules.size(); i++) if (modules.get(i).id.equals(expandedId)) expIndex = i;
		if (expIndex < 0 || target == null && expandH < 0.5f) {
			expandedId = null;
			expIndex = -1;
		}
		int expRow = expIndex < 0 ? Integer.MAX_VALUE : expIndex / cols;
		int panelH = expIndex < 0 ? 0 : Math.round(expandH);
		// the gap under the panel shrinks with it: a gap that vanished only at the end made the rows below jump
		int extra = expIndex < 0 ? 0 : Math.round(expandH * (expandFullH + gap) / Math.max(1, expandFullH));
		int contentH = rows * (CARD_H + gap) + (target != null ? expandFullH + gap : extra);
		int viewH = gy2 - gy1;
		gridMaxScroll = Math.max(0, contentH - viewH);
		if (revealExpand && target != null && expIndex >= 0) {
			// bring the unfolding settings into view, but never scroll the card itself away
			int bottom = (expRow + 1) * (CARD_H + gap) + expandFullH;
			double want = Math.min(expRow * (CARD_H + gap), Math.max(state.gridScroll, bottom - viewH));
			state.gridScroll += (want - state.gridScroll) * 0.25;
			if (Math.abs(want - state.gridScroll) < 0.5) revealExpand = false;
		}
		state.gridScroll = Mth.clamp(state.gridScroll, 0, gridMaxScroll);
		int scroll = (int) state.gridScroll;

		g.enableScissor(gx1 - 2, gy1, gx2 + 2, gy2);
		hits.clip(gx1 - 2, gy1, gx2 + 2, gy2);
		for (int i = 0; i < modules.size(); i++) {
			int col = i % cols, row = i / cols;
			int x = gx1 + col * (cardW + gap), y = gy1 + row * (CARD_H + gap) - scroll + (row > expRow ? extra : 0);
			if (y + CARD_H < gy1 || y > gy2) continue;
			float e = ease(pageAt, Math.min(i, 6) * 20, FADE_MS), base = Draw.fade;
			Draw.fade = Math.min(base, e);
			g.pose().pushMatrix();
			g.pose().translate(0, (1 - e) * 4);
			drawCard(g, modules.get(i), x, y, x + cardW, y + CARD_H);
			g.pose().popMatrix();
			Draw.fade = base;
		}
		if (expIndex >= 0 && panelH > 1) {
			int ey = gy1 + (expRow + 1) * (CARD_H + gap) - scroll;
			if (ey < gy2 && ey + panelH > gy1) {
				int full = drawExpanded(g, modules.get(expIndex), gx1, ey, gx2, panelH, new int[]{gx1 - 2, gy1, gx2 + 2, gy2});
				if (target != null) expandFullH = full;
			}
		}
		if (modules.isEmpty()) {
			Draw.textCenter(g, L.ui("no_match", "No modules match."), (gx1 + gx2) / 2, gy1 + 30, t().textMuted());
		}
		hits.unclip();
		g.disableScissor();
		hits.scroll(gx1, gy1, gx2, gy2, a -> state.gridScroll = Mth.clamp(state.gridScroll - a * 24, 0, gridMaxScroll));
		scrollbar(g, gx2 + 4, gy1, gy2, state.gridScroll, gridMaxScroll, gy2 - gy1);
	}

	private float[] chipHighlight;
	/** The module whose settings are unfolded in the grid (stays set while they fold away). */
	private String expandedId;
	private int expandFullH = 80;
	private boolean revealExpand;

	/** A module's settings in a panel under its card: two columns when there's room, then extras and a footer. Returns the full height. */
	private int drawExpanded(GuiGraphics g, Module m, int x1, int y1, int x2, int visibleH, int[] gridClip) {
		Draw.round(g, x1, y1, x2, y1 + visibleH, t().radius + 4, t().hover(0.6f));
		g.enableScissor(x1, y1, x2, y1 + visibleH);
		hits.clip(Math.max(x1, gridClip[0]), Math.max(y1, gridClip[1]), Math.min(x2, gridClip[2]), Math.min(y1 + visibleH, gridClip[3]));
		int pad = 12, colGap = 18, inner = x2 - x1 - pad * 2;
		boolean two = inner >= 340;
		int colW = two ? (inner - colGap) / 2 : inner;
		int ax1 = x1 + pad, ax2 = ax1 + colW, bx1 = ax2 + colGap, bx2 = x2 - pad;
		// reading order: left to right, then down; each pair of settings shares a row
		List<Setting<?>> list = new ArrayList<>();
		for (Setting<?> s : m.getSettings()) if (s.isVisible()) list.add(s);
		int y = y1 + 9;
		if (two) {
			int ya = rowBind(g, ax1, ax2, y, L.ui("toggle_bind", "Toggle keybind"), "togglebind:" + m.id, m.bind, v -> m.bind = v);
			int yb = list.isEmpty() ? y : drawSetting(g, m, list.get(0), bx1, bx2, y);
			y = Math.max(ya, yb);
			for (int i = 1; i < list.size(); i += 2) {
				ya = drawSetting(g, m, list.get(i), ax1, ax2, y);
				yb = i + 1 < list.size() ? drawSetting(g, m, list.get(i + 1), bx1, bx2, y) : y;
				y = Math.max(ya, yb);
			}
		} else {
			y = rowBind(g, ax1, ax2, y, L.ui("toggle_bind", "Toggle keybind"), "togglebind:" + m.id, m.bind, v -> m.bind = v);
			for (Setting<?> s : list) y = drawSetting(g, m, s, ax1, ax2, y);
		}
		y = drawSettingsExtras(g, m, x1 + pad, x2 - pad, y);

		// footer: reset on the left, fold up on the right
		Draw.hline(g, x1 + pad, y + 2, x2 - pad, Draw.alpha(t().border(), 0.7f));
		int fy = y + 9;
		String reset = L.ui("reset_defaults", "Reset to defaults");
		int rw = (int) (Draw.width(reset) * 0.72f);
		boolean resetHover = hits.hovered(x1 + pad - 2, fy - 3, x1 + pad + rw + 2, fy + 9);
		Draw.scaled(g, reset, x1 + pad, fy, 0.72f, resetHover ? t().text() : t().textMuted(), false);
		hits.add(x1 + pad - 2, fy - 3, x1 + pad + rw + 2, fy + 9, (mx, my, b) -> {
			m.resetSettings();
			openPicker = null;
			ConfigManager.markDirty();
			toast(L.ui("reset_done", "Settings reset to defaults"));
		});
		String fold = L.ui("collapse", "Collapse");
		int fw = (int) (Draw.width(fold) * 0.72f) + 13, fx = x2 - pad - fw;
		boolean foldHover = hits.hovered(fx - 3, fy - 3, x2 - pad + 2, fy + 9);
		int foldColor = foldHover ? t().text() : t().textMuted();
		Draw.scaled(g, fold, fx, fy, 0.72f, foldColor, false);
		Draw.icon(g, "chevron-up", x2 - pad - 9, fy - 2, 9, foldColor);
		hits.add(fx - 3, fy - 3, x2 - pad + 2, fy + 9, (mx, my, b) -> {
			state.selectedModule = null;
			openPicker = null;
			ConfigManager.markDirty();
		});
		y = fy + 14;

		g.disableScissor();
		hits.clip(gridClip[0], gridClip[1], gridClip[2], gridClip[3]);
		return y - y1;
	}

	private static String filterLabel(String f) {
		return L.ui("filter." + f.toLowerCase(Locale.ROOT), f.charAt(0) + f.substring(1).toLowerCase(Locale.ROOT));
	}

	private void drawCard(GuiGraphics g, Module m, int x1, int y1, int x2, int y2) {
		boolean selected = m.id.equals(state.selectedModule);
		float hover = w.anim("card:" + m.id, hits.hovered(x1, y1, x2, y2));

		// whole card first, so the controls drawn on top get the clicks
		hits.add(x1, y1, x2, y2, (mx, my, b) -> {
			if (b == 1) {
				m.toggle();
				ConfigManager.markDirty();
			} else if (selected) {
				state.selectedModule = null;
				openPicker = null;
				ConfigManager.markDirty();
			} else {
				selectModule(m);
			}
		});

		// dark glass that lights up under the pointer; the open one is the selected plate
		if (selected) Draw.selectedPlate(g, x1, y1, x2, y2, 1);
		else Draw.glassPlate(g, x1, y1, x2, y2, hover * 0.6f, t().hover(0.55f));
		int mid = y1 + (y2 - y1) / 2;
		Draw.icon(g, moduleIcon(m.icon), x1 + 10, mid - 5, 10, m.isEnabled() ? t().accent() : t().textMuted());

		int tx = x2 - 30;
		w.toggle(g, tx, mid - 6, m.id, m.isEnabled(), () -> {
			m.toggle();
			ConfigManager.markDirty();
		});
		int right = tx - 6;
		String bindId = "modbind:" + m.id;
		boolean capturing = bindId.equals(w.capturingBind);
		if (hover > 0.01f || m.favorite) {
			int starX = right - 10, sy = mid - 5;
			boolean starHover = hits.hovered(starX - 2, sy - 2, starX + 11, sy + 11);
			Draw.icon(g, "star", starX, sy, 9, m.favorite ? t().accent() : Draw.alpha(starHover ? t().text() : t().textMuted(), hover));
			hits.add(starX - 2, sy - 2, starX + 11, sy + 11, (mx, my, b) -> {
				m.favorite = !m.favorite;
				ConfigManager.markDirty();
			});
			right = starX - 5;
		}
		if (capturing || m.bind != Bind.NONE || hover > 0.01f) {
			String bindText = capturing ? "..." : m.bind == Bind.NONE ? L.ui("bind.short", "Bind") : Bind.name(m.bind);
			int bw = Draw.labelWidth(bindText), bx = right - bw, by = mid - 3;
			if (bx > x1 + 70) {
				Draw.label(g, bindText, bx, by, capturing ? t().accent() : Draw.alpha(t().textMuted(), m.bind != Bind.NONE || capturing ? 1 : hover));
				hits.add(bx - 3, by - 4, bx + bw + 3, by + 9, (mx, my, b) -> {
					if (b == 1) {
						m.bind = Bind.NONE;
						ConfigManager.markDirty();
						return;
					}
					w.capturingBind = bindId;
					w.captureTarget = v -> m.bind = v;
				});
				right = bx - 5;
			}
		}

		int textX = x1 + 27, textW = right - textX;
		Draw.scaledBold(g, Draw.ellipsize(L.module(m), textW, 0.86f), textX, y1 + 6.5f, 0.84f, t().text());
		Draw.scaled(g, Draw.ellipsize(L.description(m), textW, 0.66f), textX, y1 + 17, 0.64f, t().textMuted(), false);
	}

	private void scrollbar(GuiGraphics g, int x, int y1, int y2, double scroll, int max, int view) {
		if (max <= 0) return;
		int track = y2 - y1;
		int thumb = Math.max(16, (int) (track * view / (double) (view + max)));
		int ty = y1 + (int) ((track - thumb) * (scroll / max));
		Draw.round(g, x, ty, x + 2, ty + thumb, 1, Draw.alpha(t().textMuted(), 0.6f));
	}

	private void selectModule(Module m) {
		if (!m.id.equals(state.selectedModule)) {
			state.selectedModule = m.id;
			state.settingsScroll = 0;
			openPicker = null;
		}
		state.page = m.category.name();
		ConfigManager.markDirty();
	}

	// ------------------------------------------------------------------ settings panel

	private void drawSettingsEmpty(GuiGraphics g, int x1, int y1, int x2, int y2) {
		Draw.roundCorners(g, x1 + 1, y1 + 1, x2 - 1, y2 - 1, t().radius + 3, 0x22000000, false, true, false, true);
		Draw.vline(g, x1, y1 + 1, y2 - 1, t().border());
		Draw.fade = Math.min(pageFade(), ease(moduleAt, 0, FADE_MS));
		Draw.icon(g, "sliders-horizontal", (x1 + x2) / 2 - 8, (y1 + y2) / 2 - 30, 16, t().textMuted());
		Draw.textCenter(g, L.ui("select_module", "Select a module"), (x1 + x2) / 2, (y1 + y2) / 2 - 8, t().textDim());
		String sub = L.ui("select_module2", "to see its settings");
		Draw.scaled(g, sub, (x1 + x2) / 2f - Draw.width(sub) * 0.425f, (y1 + y2) / 2f + 4, 0.85f, t().textMuted(), false);
		Draw.fade = 1;
	}

	private void drawSettings(GuiGraphics g, Module m, int x1, int y1, int x2, int y2) {
		if (settingsW > 0) {
			Draw.roundCorners(g, x1 + 1, y1 + 1, x2 - 1, y2 - 1, t().radius + 3, 0x22000000, false, true, false, true);
			Draw.vline(g, x1, y1 + 1, y2 - 1, t().border());
		}
		float e = Math.min(pageFade(), ease(moduleAt, 0, FADE_MS));
		Draw.fade = e;
		g.pose().pushMatrix();
		g.pose().translate((1 - e) * 5, 0);
		drawSettingsContent(g, m, x1, y1, x2, y2);
		g.pose().popMatrix();
		Draw.fade = 1;
	}

	private void drawSettingsContent(GuiGraphics g, Module m, int x1, int y1, int x2, int y2) {
		int pad = 13, cx1 = x1 + pad, cx2 = x2 - pad;
		Draw.title(g, Draw.ellipsize(L.module(m), cx2 - cx1 - 44, 1.3f), cx1, y1 + 14, 1.3f, t().text());
		w.toggle(g, cx2 - 38, y1 + 15, "panel:" + m.id, m.isEnabled(), () -> {
			m.toggle();
			ConfigManager.markDirty();
		});
		boolean closeHover = hits.hovered(cx2 - 11, y1 + 12, cx2 + 2, y1 + 28);
		Draw.icon(g, "x", cx2 - 9, y1 + 16, 9, closeHover ? t().text() : t().textMuted());
		hits.add(cx2 - 12, y1 + 12, cx2 + 3, y1 + 28, (mx, my, b) -> {
			state.selectedModule = null;
			openPicker = null;
			ConfigManager.markDirty();
		});
		int descLines = Draw.wrapped(g, L.description(m), cx1, y1 + 31, cx2 - cx1, 0.72f, t().textMuted());

		int top = y1 + 38 + descLines * 7, bottom = y2 - 24;
		int scroll = (int) state.settingsScroll;
		g.enableScissor(x1 + 1, top, x2, bottom);
		hits.clip(x1 + 1, top, x2, bottom);
		int y = top + 4 - scroll;
		int start = y;

		y = rowBind(g, cx1, cx2, y, L.ui("toggle_bind", "Toggle keybind"), "togglebind:" + m.id, m.bind, v -> m.bind = v);
		for (Setting<?> s : m.getSettings()) {
			if (!s.isVisible()) continue;
			y = drawSetting(g, m, s, cx1, cx2, y);
		}
		y = drawSettingsExtras(g, m, cx1, cx2, y);

		int contentH = y - start + 8;
		settingsMaxScroll = Math.max(0, contentH - (bottom - top));
		state.settingsScroll = Mth.clamp(state.settingsScroll, 0, settingsMaxScroll);
		hits.unclip();
		g.disableScissor();
		hits.scroll(x1, top, x2, bottom, a -> state.settingsScroll = Mth.clamp(state.settingsScroll - a * 24, 0, settingsMaxScroll));
		scrollbar(g, x2 - 5, top, bottom, state.settingsScroll, settingsMaxScroll, bottom - top);

		String reset = L.ui("reset_defaults", "Reset to defaults");
		int rw = (int) (Draw.width(reset) * 0.72f);
		boolean resetHover = hits.hovered(cx1 - 2, y2 - 18, cx1 + rw + 2, y2 - 6);
		Draw.scaled(g, reset, cx1, y2 - 15, 0.72f, resetHover ? t().text() : t().textMuted(), false);
		hits.add(cx1 - 2, y2 - 18, cx1 + rw + 2, y2 - 6, (mx, my, b) -> {
			m.resetSettings();
			openPicker = null;
			ConfigManager.markDirty();
			toast(L.ui("reset_done", "Settings reset to defaults"));
		});
		String saved = ConfigManager.isDirty() ? L.ui("saving", "Saving...") : L.ui("saved", "All changes saved");
		Draw.textRightScaled(g, saved, cx2, y2 - 15, 0.66f, t().textMuted());
	}

	private int drawSettingsExtras(GuiGraphics g, Module m, int cx1, int cx2, int y) {
		if (m instanceof FastUse fastUse) y = drawFastUse(g, fastUse, cx1, cx2, y);
		if (m instanceof dev.aether.modules.MenuNavigator navigator) {
			y = drawNavigatorRoute(g, navigator, cx1, cx2, y);
		}
		if (m instanceof dev.aether.modules.ServerShortcuts shortcuts) {
			y = drawShortcuts(g, shortcuts, cx1, cx2, y);
		}
		if (m instanceof dev.aether.modules.AutoLogin) y = drawSavedLogins(g, cx1, cx2, y);
		if (m instanceof dev.aether.modules.TrainingBot bot) {
			y += 4;
			int half = (cx2 - cx1 - 5) / 2;
			w.button(g, cx1, y, cx2 - cx1, 22, L.ui("bot.spawn", "Spawn a bot in front of me"), true, () -> {
				if (minecraft.player == null) {
					toast(L.ui("hud.need_world", "Join a world first"));
					return;
				}
				if (!bot.isEnabled()) bot.setEnabled(true);
				bot.spawn(minecraft.player.getName().getString());
				onClose();
			});
			y += 27;
			w.button(g, cx1, y, half, 20, L.ui("bot.equip", "Give my gear"), false, () -> {
				bot.equipLikeMe();
				toast(L.ui("bot.equipped", "Bots wear your gear"));
			});
			w.button(g, cx1 + half + 5, y, cx2 - cx1 - half - 5, 20, L.ui("bot.remove", "Remove bots"), false, () -> {
				bot.removeAll();
				toast(L.ui("bot.removed", "Bots removed"));
			});
			y += 26;
			Draw.scaled(g, L.ui("bot.hint", "/bot spawn <skin>  •  /bot equip  •  /bot health <hp>"), cx1, y, 0.72f, t().textMuted(), false);
			y += 14;
		}
		if (m instanceof dev.aether.modules.ItemHud) {
			y += 4;
			w.button(g, cx1, y, cx2 - cx1, 22, L.ui("hud.edit", "Arrange on screen..."), true, () -> {
				if (minecraft.player != null) minecraft.setScreen(new HudEditorScreen(this));
				else toast(L.ui("hud.need_world", "Join a world to arrange the HUD"));
			});
			y += 30;
		}
		return y;
	}

	private static final float LABEL = 0.8f;

	private int drawSetting(GuiGraphics g, Module m, Setting<?> s, int x1, int x2, int y) {
		String id = m.id + "." + s.id;
		String name = L.setting(m, s);
		if (s instanceof BoolSetting b) {
			int extra = (Draw.wrap(name, (int) ((x2 - x1 - 30) / LABEL), 3).size() - 1) * 9;
			Draw.wrapped(g, name, x1, y + 2, x2 - x1 - 30, LABEL, t().textDim());
			w.toggle(g, x2 - 22, y + extra / 2, id, b.get(), () -> {
				b.toggle();
				ConfigManager.markDirty();
			});
			return y + 21 + extra;
		}
		if (s instanceof NumberSetting n) {
			int valueW = (int) (Draw.boldWidth(n.display()) * LABEL);
			int extra = (Draw.wrapped(g, name, x1, y, x2 - x1 - valueW - 6, LABEL, t().textDim()) - 1) * 9;
			Draw.boldRightScaled(g, n.display(), x2, y, LABEL, t().text());
			y += extra;
			w.slider(g, x1, y + 14, x2 - x1, n.fraction(), f -> {
				n.set(n.min + f * (n.max - n.min));
				ConfigManager.markDirty();
			});
			Draw.scaled(g, n.format(n.min), x1, y + 23, 0.67f, t().textMuted(), false);
			Draw.textRightScaled(g, n.format(n.max), x2, y + 23, 0.67f, t().textMuted());
			return y + 36;
		}
		if (s instanceof ModeSetting mode) {
			y += (Draw.wrapped(g, name, x1, y, x2 - x1, LABEL, t().textDim()) - 1) * 9;
			if (mode.modes.size() <= 4) {
				w.segmented(g, x1, y + 13, x2 - x1, 21, mode.modes, mode.get(), v -> {
					mode.set(v);
					ConfigManager.markDirty();
				});
			} else {
				dropdown(g, x1, y + 13, x2 - x1, mode);
			}
			return y + 42;
		}
		if (s instanceof ColorSetting c) {
			boolean open = id.equals(openPicker);
			int extra = (Draw.wrapped(g, name, x1, y + 4, x2 - x1 - 90, LABEL, t().textDim()) - 1) * 9;
			int sx = x2 - 34;
			Draw.round(g, sx, y, x2, y + 16, t().radius, 0xFF000000 | c.get());
			Draw.outline(g, sx, y, x2, y + 16, t().radius, open ? t().accent() : t().border());
			Draw.label(g, String.format("#%06X", c.rgb()), sx - 5 - Draw.labelWidth("#000000"), y + 5, t().textMuted());
			hits.add(x1, y, x2, y + 16 + extra, (mx, my, b) -> openPicker = open ? null : id);
			y += 24 + extra;
			if (open) {
				w.colorPicker(g, x1, y, x2 - x1, id, c.get(), c.alpha, v -> {
					c.set(v);
					ConfigManager.markDirty();
				}, hexField);
				y += w.pickerHeight(c.alpha) + 8;
			}
			return y;
		}
		if (s instanceof BindSetting b) {
			return rowBind(g, x1, x2, y, name, id, b.get(), b::set);
		}
		if (s instanceof StringSetting str) {
			TextField field = stringFields.computeIfAbsent(id, k -> {
				TextField f = new TextField(str.maxLength, c -> c >= 32 && c != 127, v -> {
					str.set(v);
					ConfigManager.markDirty();
				});
				fields.add(f);
				return f;
			});
			if (!field.focused) field.set(str.get());
			y += (Draw.wrapped(g, name, x1, y, x2 - x1, LABEL, t().textDim()) - 1) * 9;
			Draw.glassPlate(g, x1, y + 13, x2, y + 33, Draw.eased(field, field.focused), t().inset());
			field.render(g, x1 + 6, y + 19, x2 - x1 - 12, str.placeholder, t().text(), t().textMuted(), t().accent());
			hits.add(x1, y + 13, x2, y + 33, (mx, my, b) -> focus(field));
			return y + 42;
		}
		return y;
	}

	private int rowBind(GuiGraphics g, int x1, int x2, int y, String name, String id, int bind, java.util.function.IntConsumer set) {
		int bw = Math.min(92, (x2 - x1) / 2);
		int extra = (Draw.wrap(name, (int) ((x2 - x1 - bw - 4) / LABEL), 3).size() - 1) * 9;
		Draw.wrapped(g, name, x1, y + 5, x2 - x1 - bw - 4, LABEL, t().textDim());
		w.bindBox(g, x2 - bw, y + extra / 2, bw, 18, id, bind, v -> {
			set.accept(v);
			ConfigManager.markDirty();
		});
		return y + 26 + extra;
	}

	private void dropdown(GuiGraphics g, int x, int y, int width, ModeSetting mode) {
		Draw.glassPlate(g, x, y, x + width, y + 16, Draw.eased("dropdown:" + mode.id, hits.hovered(x, y, x + width, y + 16)), t().inset());
		Draw.text(g, L.mode(mode.get()), x + 6, y + 4, t().text());
		Draw.icon(g, "chevron-down", x + width - 13, y + 3, 10, t().textDim());
		hits.add(x, y, x + width, y + 16, (mx, my, b) -> overlay = og -> dropdownList(og, x, y, width, mode));
	}

	private void dropdownList(GuiGraphics g, int x, int y, int width, ModeSetting mode) {
		{
			int oy = y + 18;
			Draw.menuPanel(g, x, oy, x + width, oy + mode.modes.size() * 14 + 4);
			for (int i = 0; i < mode.modes.size(); i++) {
				String opt = mode.modes.get(i);
				int ry = oy + 2 + i * 14;
				if (hits.hovered(x, ry, x + width, ry + 14)) Draw.round(g, x + 2, ry, x + width - 2, ry + 14, t().radius, t().border());
				Draw.text(g, L.mode(opt), x + 6, ry + 3, opt.equals(mode.get()) ? t().accent() : t().text());
				hits.add(x, ry, x + width, ry + 14, (mx2, my2, b2) -> {
					mode.set(opt);
					overlay = null;
					ConfigManager.markDirty();
				});
			}
		}
	}

	// ------------------------------------------------------------------ server shortcuts

	private int drawShortcuts(GuiGraphics g, dev.aether.modules.ServerShortcuts module, int x1, int x2, int y) {
		y += 4;
		boolean recording = module.recording();
		w.button(g, x1, y, x2 - x1, 22, recording ? L.ui("shortcuts.cancel", "Cancel recording") : L.ui("shortcuts.record", "Record a shortcut"), !recording, () -> {
			if (recording) {
				module.cancelRecording();
			} else if (minecraft.getCurrentServer() == null || minecraft.player == null) {
				toast(L.ui("shortcuts.need_server", "Join the server's hub first"));
			} else {
				if (!module.isEnabled()) module.setEnabled(true);
				module.startRecording();
				onClose();
			}
		});
		y += 27;
		y += 4;
		for (var s : List.copyOf(module.shortcuts)) {
			Draw.glassPlate(g, x1, y, x2, y + 30, 0, t().card());
			g.renderItem(s.iconStack(), x1 + 6, y + 7);
			Draw.bold(g, Draw.ellipsize(s.name, x2 - x1 - 116), x1 + 27, y + 5, t().text());
			Draw.scaled(g, Draw.ellipsize(ConfigManager.UI.address(s.ip), (int) ((x2 - x1 - 116) / 0.78f), 0.78f), x1 + 27, y + 17, 0.78f, t().textDim(), false);
			String pack = L.ui("shortcuts.server_pack", "Server pack");
			Draw.scaled(g, pack, x2 - 50 - Draw.width(pack) * 0.72f, y + 12, 0.72f, t().textDim(), false);
			w.toggle(g, x2 - 46, y + 9, "shortcut-pack:" + System.identityHashCode(s), s.serverPack, () -> module.setServerPack(s, !s.serverPack));
			boolean hover = hits.hovered(x2 - 19, y + 8, x2 - 5, y + 22);
			Draw.icon(g, "trash-2", x2 - 17, y + 10, 10, hover ? 0xFFFF4D5E : t().textDim());
			hits.add(x2 - 19, y + 8, x2 - 5, y + 22, (mx, my, b) -> {
				module.remove(s);
				toast(L.tr("aether.ui.shortcuts.removed", "Removed %s", s.name));
			});
			y += 34;
		}
		return y;
	}

	/** Auto Login's saved passwords: which server and nick each is for, never the password itself. */
	private int drawSavedLogins(GuiGraphics g, int x1, int x2, int y) {
		if (!dev.aether.util.LoginVault.available()) {
			Draw.scaled(g, L.ui("auto_login.unavailable", "Saving passwords works on Windows only"), x1, y + 6, 0.78f, t().textDim(), false);
			return y + 20;
		}
		y += 4;
		for (var login : dev.aether.util.LoginVault.all()) {
			Draw.glassPlate(g, x1, y, x2, y + 24, 0, t().card());
			Draw.bold(g, Draw.ellipsize(login.server(), x2 - x1 - 120), x1 + 8, y + 4, t().text());
			Draw.scaled(g, Draw.ellipsize(login.nick(), (int) ((x2 - x1 - 120) / 0.78f), 0.78f), x1 + 8, y + 14, 0.78f, t().textDim(), false);
			boolean hover = hits.hovered(x2 - 19, y + 5, x2 - 5, y + 19);
			Draw.icon(g, "trash-2", x2 - 17, y + 7, 10, hover ? 0xFFFF4D5E : t().textDim());
			hits.add(x2 - 19, y + 5, x2 - 5, y + 19, (mx, my, b) -> {
				dev.aether.util.LoginVault.remove(login);
				toast(L.ui("auto_login.forgotten", "Password forgotten"));
			});
			y += 28;
		}
		return y;
	}

	/** Menu Navigator's one route: recorded like a shortcut, shown as a row with what it clicks. */
	private int drawNavigatorRoute(GuiGraphics g, dev.aether.modules.MenuNavigator navigator, int x1, int x2, int y) {
		var shortcuts = dev.aether.module.ModuleManager.SERVER_SHORTCUTS;
		var route = navigator.route();
		y += 4;
		boolean recording = shortcuts.recording();
		String label = recording ? L.ui("shortcuts.cancel", "Cancel recording") : route == null ? L.ui("navigator.record", "Record the route") : L.ui("navigator.rerecord", "Record again");
		w.button(g, x1, y, x2 - x1, 22, label, !recording && route == null, () -> {
			if (recording) {
				shortcuts.cancelRecording();
			} else if (minecraft.getCurrentServer() == null || minecraft.player == null) {
				toast(L.ui("shortcuts.need_server", "Join the server's hub first"));
			} else {
				if (!navigator.isEnabled()) navigator.setEnabled(true);
				// recording and walking the route are Server Shortcuts' work
				if (!shortcuts.isEnabled()) shortcuts.setEnabled(true);
				shortcuts.startRecording(true);
				onClose();
			}
		});
		y += 31;
		if (route == null) return y;
		Draw.glassPlate(g, x1, y, x2, y + 30, 0, t().card());
		g.renderItem(route.iconStack(), x1 + 6, y + 7);
		Draw.bold(g, Draw.ellipsize(route.name, x2 - x1 - 46), x1 + 27, y + 5, t().text());
		StringBuilder path = new StringBuilder();
		for (var step : route.steps) path.append(path.isEmpty() ? "" : "  ›  ").append(step.name().trim());
		Draw.scaled(g, Draw.ellipsize(path.toString(), (int) ((x2 - x1 - 46) / 0.78f), 0.78f), x1 + 27, y + 17, 0.78f, t().textDim(), false);
		boolean hover = hits.hovered(x2 - 19, y + 8, x2 - 5, y + 22);
		Draw.icon(g, "trash-2", x2 - 17, y + 10, 10, hover ? 0xFFFF4D5E : t().textDim());
		hits.add(x2 - 19, y + 8, x2 - 5, y + 22, (mx, my, b) -> shortcuts.forgetNavigatorRoute());
		return y + 34;
	}

	// ------------------------------------------------------------------ FastUse entries

	private int drawFastUse(GuiGraphics g, FastUse module, int x1, int x2, int y) {
		y += 4;
		Draw.hline(g, x1, y, x2, t().border());
		y += 8;
		Draw.label(g, L.ui("fu.title", "Item actions"), x1, y + 2, t().accent());
		String total = L.tr("aether.ui.fu.total", "%d total", module.entries.size());
		Draw.label(g, total, x2 - Draw.labelWidth(total), y + 2, t().textMuted());
		y += 14;
		w.button(g, x1, y, x2 - x1, 18, "+  " + L.ui("fu.add", "Add item"), true, () -> minecraft.setScreen(new ItemPickerScreen(this, module)));
		y += 24;
		if (module.entries.isEmpty()) {
			Draw.scaled(g, L.ui("fu.empty", "No items yet. Add one to bind it."), x1, y, 0.85f, t().textMuted(), false);
			return y + 14;
		}
		for (int i = 0; i < module.entries.size(); i++) {
			FastUse.Entry e = module.entries.get(i);
			int rowH = 84;
			String key = String.valueOf(System.identityHashCode(e));
			Draw.glassPlate(g, x1, y, x2, y + rowH, 0, e.enabled ? t().card() : Draw.alpha(t().card(), 0.5f));
			ItemStack shown = e.display();
			g.renderItem(shown, x1 + 4, y + 4);
			if (hits.hovered(x1 + 4, y + 4, x1 + 20, y + 20)) g.setTooltipForNextFrame(Draw.font(), shown, (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			int nameW = x2 - x1 - 24 - 46;
			Draw.bold(g, Draw.ellipsize(shown.getHoverName().getString(), nameW), x1 + 24, y + 8, e.enabled ? t().text() : t().textMuted());
			w.toggle(g, x2 - 42, y + 6, "fu:" + key, e.enabled, () -> {
				e.enabled = !e.enabled;
				ConfigManager.markDirty();
			});
			boolean delHover = hits.hovered(x2 - 15, y + 4, x2 - 2, y + 18);
			Draw.icon(g, "trash-2", x2 - 14, y + 7, 10, delHover ? 0xFFFF4D5E : t().textDim());
			final int index = i;
			hits.add(x2 - 16, y + 3, x2 - 1, y + 19, (mx, my, b) -> {
				if (index < module.entries.size()) module.entries.remove(index);
				ConfigManager.markDirty();
			});
			y = drawEntryOptions(g, e, key, x1 + 4, x2 - 4, y + 24) + 6;
		}
		return y;
	}

	/** Action / hand / shift / return / bind controls of one FastUse rule. Shared look with the item picker. */
	private int drawEntryOptions(GuiGraphics g, FastUse.Entry e, String key, int x1, int x2, int y) {
		// action: click cycles, right-click goes back
		Draw.glassPlate(g, x1, y, x2, y + 16, 0, t().bg());
		Draw.text(g, Draw.ellipsize(actionLabel(e.action), x2 - x1 - 20), x1 + 5, y + 4, t().text());
		Draw.icon(g, "chevron-down", x2 - 13, y + 3, 10, t().textDim());
		hits.add(x1, y, x2, y + 16, (mx, my, b) -> {
			FastUse.Action[] values = FastUse.Action.values();
			e.action = values[Math.floorMod(e.action.ordinal() + (b == 1 ? -1 : 1), values.length)];
			ConfigManager.markDirty();
		});
		if (hits.hovered(x1, y, x2, y + 16)) g.setTooltipForNextFrame(Draw.font(), Draw.c(actionHint(e.action)), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
		y += 19;
		int third = (x2 - x1 - 6) / 3;
		boolean handMatters = e.action != FastUse.Action.EQUIP;
		chip(g, x1, y, third, e.offhand ? L.ui("fu.offhand", "Offhand") : L.ui("fu.mainhand", "Main hand"), handMatters, e.offhand, () -> e.offhand = !e.offhand);
		chip(g, x1 + third + 3, y, third, "Shift", e.action.uses(), e.sneak, () -> e.sneak = !e.sneak);
		chip(g, x1 + 2 * (third + 3), y, x2 - x1 - 2 * (third + 3), L.ui("fu.return", "Return"), e.action.canReturn(), e.returnAfter, () -> e.returnAfter = !e.returnAfter);
		y += 19;
		if (e.hasTemplate()) {
			int half = (x2 - x1 - 3) / 2;
			chip(g, x1, y, half, L.ui("fu.exact", "Exact item"), true, e.exact, () -> e.exact = !e.exact);
			chip(g, x1 + half + 3, y, x2 - x1 - half - 3, L.ui("fu.fallback", "Else any of type"), e.exact, e.fallback, () -> e.fallback = !e.fallback);
			if (hits.hovered(x1, y, x2, y + 16)) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("fu.exact.hint", "Exact: same name, enchantments and head skin (durability ignored). Else any of type: if the exact item is gone, take any item of this type.")), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			y += 19;
		}
		w.bindBox(g, x1, y, x2 - x1, 16, "fubind:" + key, e.bind, v -> {
			e.bind = v;
			ConfigManager.markDirty();
		});
		return y + 16;
	}

	private void chip(GuiGraphics g, int x, int y, int width, String text, boolean available, boolean on, Runnable flip) {
		if (on && available) Draw.selectedPlate(g, x, y, x + width, y + 16, 1);
		else Draw.glassPlate(g, x, y, x + width, y + 16, 0, !available ? Draw.alpha(t().card(), 0.4f) : t().bg());
		Draw.textCenter(g, Draw.ellipsize(text, width - 4), x + width / 2, y + 4, !available ? t().textMuted() : on ? t().text() : t().textDim());
		if (available) hits.add(x, y, x + width, y + 16, (mx, my, b) -> {
			flip.run();
			ConfigManager.markDirty();
		});
	}

	static String actionLabel(FastUse.Action a) {
		return L.tr("aether.fu.action." + a.name().toLowerCase(Locale.ROOT), a.label);
	}

	static String actionHint(FastUse.Action a) {
		return L.tr("aether.fu.action." + a.name().toLowerCase(Locale.ROOT) + ".hint", a.hint);
	}

	// ------------------------------------------------------------------ configs page

	private void drawConfigs(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int pad = 16;
		header(g, x1 + pad, y1 + 14, L.ui("configs", "Configs"), L.ui("configs.desc", "Create, switch, save and delete setups."));

		int fy = y1 + 54, fx2 = x2 - pad - 224;
		Draw.glassPlate(g, x1 + pad, fy, fx2, fy + 20, Draw.eased(configName, configName.focused), t().card());
		configName.render(g, x1 + pad + 6, fy + 6, fx2 - x1 - pad - 12, L.ui("configs.name", "New config name..."), t().text(), t().textMuted(), t().accent());
		hits.add(x1 + pad, fy, fx2, fy + 20, (mx, my, b) -> focus(configName));
		w.button(g, fx2 + 6, fy, 70, 20, L.ui("configs.create", "Create"), true, () -> createConfig(configName.value));
		w.button(g, fx2 + 154, fy, 70, 20, L.ui("configs.import", "Import"), false, () -> {
			String imported = ConfigManager.importLine(minecraft.keyboardHandler.getClipboard());
			toast(imported == null ? L.ui("configs.import_bad", "No config line in the clipboard") : L.tr("aether.ui.configs.imported", "Imported %s", imported));
		});
		w.button(g, fx2 + 80, fy, 70, 20, L.ui("configs.folder", "Folder"), false, () -> Util.getPlatform().openPath(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("configs")));

		int ly1 = fy + 30, ly2 = y2 - 12;
		List<String> names = ConfigManager.list();
		g.enableScissor(x1 + pad, ly1, x2 - pad, ly2);
		hits.clip(x1 + pad, ly1, x2 - pad, ly2);
		int y = ly1 - (int) state.gridScroll;
		for (String name : names) {
			boolean active = name.equals(ConfigManager.active());
			if (active) Draw.selectedPlate(g, x1 + pad, y, x2 - pad, y + 30, 1);
			else Draw.glassPlate(g, x1 + pad, y, x2 - pad, y + 30, Draw.eased("config:" + name, hits.hovered(x1 + pad, y, x2 - pad, y + 30)) * 0.7f, t().card());
			Draw.icon(g, "folder", x1 + pad + 9, y + 9, 12, active ? t().accent() : t().textDim());
			Draw.bold(g, name, x1 + pad + 28, y + 6, t().text());
			List<String> bound = new ArrayList<>();
			ConfigManager.UI.serverConfigs.forEach((server, config) -> {
				if (config.equals(name)) bound.add(server);
			});
			String status = !bound.isEmpty() ? L.tr("aether.ui.configs.servers", "Servers: %s", ConfigManager.UI.hideIps ? String.valueOf(bound.size()) : String.join(", ", bound)) : active ? L.ui("configs.active", "Active - autosaves") : L.ui("configs.inactive", "Click load to switch");
			Draw.label(g, Draw.ellipsize(status, x2 - pad - 8 - 64 - 68 - 68 - 96 - (x1 + pad + 32)), x1 + pad + 28, y + 18, active ? t().successColor() : t().textMuted());

			int bx = x2 - pad - 8;
			boolean confirming = name.equals(pendingDelete) && System.currentTimeMillis() - pendingDeleteAt < 3000;
			bx -= 64;
			w.button(g, bx, y + 6, 64, 18, confirming ? L.ui("configs.confirm", "Confirm?") : L.ui("configs.delete", "Delete"), false, () -> {
				if (name.equals(pendingDelete) && System.currentTimeMillis() - pendingDeleteAt < 3000) {
					pendingDelete = null;
					if (ConfigManager.delete(name)) toast(L.tr("aether.ui.configs.deleted", "Deleted %s", name));
					else toast(L.ui("configs.only", "Can't delete the only config"));
				} else {
					pendingDelete = name;
					pendingDeleteAt = System.currentTimeMillis();
				}
			});
			bx -= 68;
			if (active) {
				w.button(g, bx, y + 6, 64, 18, L.ui("configs.save", "Save"), true, () -> {
					ConfigManager.saveAll();
					toast(L.tr("aether.ui.saved_to", "Saved to %s", name));
				});
			} else {
				w.button(g, bx, y + 6, 64, 18, L.ui("configs.load", "Load"), true, () -> {
					ConfigManager.switchTo(name);
					toast(L.tr("aether.ui.loaded", "Loaded %s", name));
				});
			}
			bx -= 68;
			w.button(g, bx, y + 6, 64, 18, L.ui("configs.export", "Export"), false, () -> {
				String line = ConfigManager.exportLine(name);
				if (line != null) minecraft.keyboardHandler.setClipboard(line);
				toast(line != null ? L.ui("configs.exported", "Copied: config and theme") : L.ui("configs.export_bad", "Could not export"));
			});
			String server = ConfigManager.currentServer();
			if (!server.isEmpty()) {
				boolean mine = name.equals(ConfigManager.UI.serverConfigs.get(server));
				bx -= 96;
				w.button(g, bx, y + 6, 92, 18, mine ? L.ui("configs.unbind", "Unbind server") : L.ui("configs.bind", "For this server"), mine, () -> {
					ConfigManager.toggleServer(name, server);
					toast(mine ? L.tr("aether.ui.configs.unbound", "%s no longer switches a config", server) : L.tr("aether.ui.configs.bound", "%s will use %s", server, name));
				});
			}
			y += 36;
		}
		hits.unclip();
		g.disableScissor();
		int max = Math.max(0, names.size() * 36 - (ly2 - ly1));
		state.gridScroll = Mth.clamp(state.gridScroll, 0, max);
		hits.scroll(x1, ly1, x2, ly2, a -> state.gridScroll = Mth.clamp(state.gridScroll - a * 24, 0, max));
	}

	private void createConfig(String name) {
		if (!ConfigManager.isValidName(name)) {
			toast(L.ui("configs.bad_name", "Use 1-24 letters, digits, space, - or _"));
			return;
		}
		if (ConfigManager.exists(name.trim())) {
			toast(L.ui("configs.exists", "A config with that name exists"));
			return;
		}
		ConfigManager.create(name);
		configName.set("");
		configName.focused = false;
		toast(L.tr("aether.ui.configs.created", "Created %s", name.trim()));
	}

	// ------------------------------------------------------------------ packets page

	private void drawPackets(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int pad = 19;
		int[] rate = dev.aether.util.PacketLog.rates();
		boolean paused = dev.aether.util.PacketLog.paused();
		String subtitle = paused ? L.ui("packets.paused", "Recording paused") : L.tr("aether.ui.packets.rate", "%d/s in  ·  %d/s out", rate[0], rate[1]);
		header(g, x1 + pad, y1 + 20, L.ui("packets", "Packets"), subtitle);

		int bx = x2 - pad - 20, by = y1 + 24;
		iconButton(g, bx, by, "trash-2", L.ui("packets.clear", "Clear"), () -> {
			dev.aether.util.PacketLog.clear();
			packetScroll = 0;
		});
		bx -= 24;
		iconButton(g, bx, by, "download", L.ui("packets.save", "Save to a file"), this::savePacketLog);
		bx -= 24;
		iconButton(g, bx, by, paused ? "play" : "pause", paused ? L.ui("packets.resume", "Resume") : L.ui("packets.pause", "Pause"), () -> dev.aether.util.PacketLog.setPaused(!paused));

		// filters
		int fy = y1 + 56, fh = 20;
		int segW = Math.min(240, (x2 - x1) / 2 - pad);
		w.segmented(g, x1 + pad, fy, segW, fh, PACKET_FILTERS, packetFilter, f -> {
			packetFilter = f;
			packetScroll = 0;
		});
		boolean chatOnly = "Chat".equals(packetFilter);
		int sw = Math.min(140, (x2 - x1) / 4), sx = x2 - pad - sw;
		Draw.glassPlate(g, sx, fy, sx + sw, fy + fh, Draw.eased(packetSearch, packetSearch.focused), Draw.withAlpha(t().inset(), 0xC0));
		Draw.icon(g, "search", sx + 7, fy + 5, 10, t().textDim());
		packetSearch.render(g, sx + 21, fy + 7, sw - 36, L.ui("packets.search", "Search..."), t().text(), t().textMuted(), t().accent(), 0.8f);
		if (!packetSearch.value.isEmpty()) {
			Draw.icon(g, "x", sx + sw - 15, fy + 5, 10, t().textDim());
			hits.add(sx + sw - 17, fy, sx + sw, fy + fh, (mx, my, b) -> packetSearch.set(""));
		}
		hits.add(sx, fy, sx + sw - 17, fy + fh, (mx, my, b) -> focus(packetSearch));
		if (!chatOnly) {
			String label = L.ui("packets.frequent", "Frequent");
			int tx = sx - 12 - 22;
			w.toggle(g, tx, fy + 4, "packets:frequent", showFrequent, () -> showFrequent = !showFrequent);
			float lx = tx - 7 - Draw.width(label) * 0.8f;
			Draw.scaled(g, label, lx, fy + 7, 0.8f, t().textDim(), false);
			if (hits.hovered((int) lx, fy, tx + 22, fy + fh)) tooltip(g, L.ui("packets.frequent_hint", "Movement, chunks, sounds, particles and other packets that come dozens a second"));
		}

		// the log, newest on top
		String query = packetSearch.value.trim().toLowerCase(Locale.ROOT);
		String filter = packetFilter;
		boolean frequent = showFrequent || chatOnly;
		List<dev.aether.util.PacketLog.Entry> rows = dev.aether.util.PacketLog.newestFirst(chatOnly, e ->
				(!"Incoming".equals(filter) || !e.outgoing()) && (!"Outgoing".equals(filter) || e.outgoing())
						&& (frequent || !dev.aether.util.PacketLog.FREQUENT.contains(e.type()))
						&& (query.isEmpty() || e.type().contains(query) || e.detail().toLowerCase(Locale.ROOT).contains(query)));
		int rowH = 13, iy = y2 - 32, ih = 22;
		int lx1 = x1 + pad, lx2 = x2 - pad, ly1 = fy + fh + 8, ly2 = iy - 8;
		// while scrolled down, new packets on top would push the rows away: keep the ones in view still
		if (packetScroll > 0 && packetTop != null && !rows.isEmpty() && rows.get(0) != packetTop) {
			int shifted = 0;
			for (var e : rows) {
				if (e == packetTop) break;
				shifted++;
			}
			if (shifted < rows.size()) packetScroll += shifted * rowH;
		}
		packetTop = rows.isEmpty() ? null : rows.get(0);
		Draw.glassPlate(g, lx1, ly1, lx2, ly2, 0, Draw.withAlpha(t().inset(), 0x90));
		int view = ly2 - ly1 - 6, max = Math.max(0, rows.size() * rowH - view);
		packetScroll = Mth.clamp(packetScroll, 0, max);
		g.enableScissor(lx1 + 1, ly1 + 3, lx2 - 1, ly2 - 3);
		hits.clip(lx1 + 1, ly1 + 3, lx2 - 1, ly2 - 3);
		int first = (int) (packetScroll / rowH);
		int timeX = lx1 + 8, arrowX = lx1 + 58, typeX = lx1 + 72, detailX = lx1 + 186, detailW = lx2 - 10 - detailX;
		for (int i = first; i < rows.size(); i++) {
			int y = ly1 + 3 + i * rowH - (int) packetScroll;
			if (y > ly2) break;
			var e = rows.get(i);
			boolean hover = hits.hovered(lx1 + 2, y, lx2 - 2, y + rowH);
			if (hover) Draw.round(g, lx1 + 3, y, lx2 - 3, y + rowH, t().radius, t().hover(1));
			String time = java.time.Instant.ofEpochMilli(e.at()).atZone(java.time.ZoneId.systemDefault()).format(PACKET_TIME);
			Draw.scaled(g, time, timeX, y + 3.5f, 0.72f, t().textMuted(), false);
			Draw.icon(g, e.outgoing() ? "arrow-up-right" : "arrow-down-left", arrowX, y + 2, 9, e.outgoing() ? t().accent() : t().accent2());
			Draw.scaled(g, Draw.ellipsize(e.type(), detailX - typeX - 8, 0.78f), typeX, y + 3, 0.78f, e.chat() ? t().text() : t().textDim(), false);
			String detail = Draw.ellipsize(e.detail(), detailW, 0.78f);
			Draw.scaled(g, detail, detailX, y + 3, 0.78f, e.chat() ? t().text() : t().textDim(), false);
			if (hover) tooltip(g, detail.equals(e.detail()) ? L.ui("packets.row_hint", "Click: copy  •  Right-click: into the field") : e.detail());
			hits.add(lx1 + 2, y, lx2 - 2, y + rowH, (mx, my, b) -> {
				if (b == 1) {
					if (e.outgoing() && e.chat()) {
						packetInput.set(e.detail());
						focus(packetInput);
					}
					return;
				}
				minecraft.keyboardHandler.setClipboard(e.line());
				toast(L.ui("packets.copied", "Copied"));
			});
		}
		hits.unclip();
		g.disableScissor();
		if (rows.isEmpty()) Draw.textCenterScaled(g, paused ? L.ui("packets.paused", "Recording paused") : L.ui("packets.empty", "Nothing here"), (lx1 + lx2) / 2f, (ly1 + ly2) / 2f - 4, 0.85f, t().textMuted());
		hits.scroll(lx1, ly1, lx2, ly2, a -> packetScroll = Mth.clamp(packetScroll - a * rowH * 3, 0, max));
		scrollbar(g, lx2 + 4, ly1 + 3, ly2 - 3, packetScroll, max, view);

		// sending: a command with a slash, a chat message without
		int ix2 = lx2 - 26;
		Draw.glassPlate(g, lx1, iy, ix2, iy + ih, Draw.eased(packetInput, packetInput.focused), Draw.withAlpha(t().inset(), 0x90));
		packetInput.render(g, lx1 + 9, iy + 8, ix2 - lx1 - 14, L.ui("packets.input", "/command or message"), t().text(), t().textMuted(), t().accent(), 0.82f);
		hits.add(lx1, iy, ix2, iy + ih, (mx, my, b) -> focus(packetInput));
		boolean sendHover = hits.hovered(lx2 - 22, iy, lx2, iy + ih);
		Draw.round(g, lx2 - 22, iy, lx2, iy + ih, t().radius + 1, sendHover ? t().accent(0x55) : t().accent(0x2A));
		Draw.icon(g, "send", lx2 - 16, iy + 6, 10, sendHover ? t().text() : t().accent());
		hits.add(lx2 - 22, iy, lx2, iy + ih, (mx, my, b) -> sendFromPacketPage(packetInput.value));
	}

	private static final java.time.format.DateTimeFormatter PACKET_TIME = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

	private void iconButton(GuiGraphics g, int x, int y, String icon, String tip, Runnable onClick) {
		boolean hover = hits.hovered(x, y, x + 20, y + 20);
		if (hover) {
			Draw.round(g, x, y, x + 20, y + 20, t().radius, t().hover(1));
			tooltip(g, tip);
		}
		Draw.icon(g, icon, x + 5, y + 5, 10, hover ? t().text() : t().textDim());
		hits.add(x, y, x + 20, y + 20, (mx, my, b) -> onClick.run());
	}

	private void tooltip(GuiGraphics g, String text) {
		if (overlay == null) g.setTooltipForNextFrame(Draw.font(), Draw.c(text), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
	}

	private void sendFromPacketPage(String typed) {
		String line = typed.trim();
		if (line.isEmpty()) return;
		var connection = minecraft.getConnection();
		if (connection == null || minecraft.player == null) {
			toast(L.ui("packets.offline", "Join a world or a server"));
			return;
		}
		if (line.startsWith("/")) connection.sendCommand(line.substring(1));
		else connection.sendChat(line);
		SENT.remove(line);
		SENT.add(line);
		sentAt = SENT.size();
		packetInput.set("");
	}

	/** Up and down in the send field walk what was sent before, like the chat does. */
	private void walkSent(int step) {
		if (SENT.isEmpty()) return;
		sentAt = Mth.clamp(sentAt + step, 0, SENT.size());
		packetInput.set(sentAt == SENT.size() ? "" : SENT.get(sentAt));
	}

	private void savePacketLog() {
		try {
			var file = dev.aether.util.PacketLog.save(minecraft.gameDirectory.toPath());
			toast(L.tr("aether.ui.packets.saved", "Saved: %s", "logs/" + file.getFileName()));
		} catch (java.io.IOException e) {
			AetherClient.LOG.warn("Could not save the packet log", e);
			toast(L.ui("packets.save_failed", "Couldn't save"));
		}
	}

	// ------------------------------------------------------------------ earth page

	private void drawEarth(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int pad = 16;
		header(g, x1 + pad, y1 + 14, L.ui("earth", "Earth"), L.ui("earth.desc", "Where you are and where the server is."));
		int colW = 196, top = y1 + 54, bottom = y2 - 10;
		int colX = x2 - pad - colW;
		int areaW = colX - 10 - (x1 + pad), areaH = bottom - top;
		int radius = Math.max(40, Math.min(areaW, areaH) / 2 - 12);
		int cx = x1 + pad + areaW / 2, cy = top + areaH / 2;

		boolean lookup = ConfigManager.UI.earthLookup;
		if (lookup) dev.aether.util.GeoLookup.update();
		var me = lookup ? dev.aether.util.GeoLookup.me() : null;
		var server = lookup ? dev.aether.util.GeoLookup.server() : null;
		if (me != null && !earthGlided) {
			// show both ends of the route, once
			double midLat = server == null ? me.lat() : (me.lat() + server.lat()) / 2;
			double midLon = server == null ? me.lon() : me.lon() + Mth.wrapDegrees(server.lon() - me.lon()) / 2;
			GLOBE.glideTo((float) Mth.wrapDegrees(midLon), (float) Mth.clamp(midLat, -60, 60));
			if (server != null || dev.aether.util.GeoLookup.serverState() != dev.aether.util.GeoLookup.State.LOADING) earthGlided = true;
		}

		if (!GLOBE.draw(g, cx, cy, radius)) Draw.textCenter(g, L.ui("earth.no_map", "The map couldn't be loaded"), cx, cy, t().textMuted());
		hits.add(cx - radius, cy - radius, cx + radius, cy + radius, (mx, my, b) -> {
			double[] last = {mx, my};
			hits.dragging = (x, y) -> {
				GLOBE.drag(x - last[0], y - last[1], radius);
				last[0] = x;
				last[1] = y;
			};
		});
		if (me != null && server != null) drawRoute(g, me, server, cx, cy, radius);
		if (server != null) drawPlace(g, server.city(), server.lat(), server.lon(), cx, cy, radius, t().accent());
		if (me != null) drawPlace(g, L.ui("earth.you", "You"), me.lat(), me.lon(), cx, cy, radius, t().accent2());

		int y = top;
		if (!lookup) {
			List<String> ask = Draw.wrap(L.ui("earth.ask.text", "The service ipwho.is is asked where your IP and the server's are. It sees both addresses. Nothing is sent until you press the button."), (int) ((colW - 20) / 0.78f), 8);
			y = earthCard(g, colX, y, colW, 58 + ask.size() * 8);
			Draw.bold(g, L.ui("earth.ask.title", "Find the places?"), colX + 10, top + 8, t().text());
			for (int i = 0; i < ask.size(); i++) Draw.scaled(g, ask.get(i), colX + 10, top + 21 + i * 8, 0.78f, t().textDim(), false);
			w.button(g, colX + 10, y - 34, colW - 20, 20, L.ui("earth.ask.button", "Show on the map"), true, () -> {
				ConfigManager.UI.earthLookup = true;
				ConfigManager.markDirty();
			});
		} else {
			y = drawPlaceCard(g, colX, y, colW, "user", L.ui("earth.you", "You"), me, dev.aether.util.GeoLookup.meState(), null, t().accent2());
			String host = dev.aether.util.GeoLookup.serverHost();
			y = drawPlaceCard(g, colX, y, colW, "monitor", L.ui("earth.server", "Server"), server, dev.aether.util.GeoLookup.serverState(), host, t().accent());
			if (me != null && server != null) {
				double km = dev.aether.util.GeoLookup.distanceKm(me, server);
				y = earthCard(g, colX, y, colW, 44);
				Draw.text(g, L.tr("aether.ui.earth.distance", "Distance: about %s km", String.format(Locale.ROOT, "%,d", Math.round(km)).replace(',', ' ')), colX + 10, y - 38, t().text());
				String lowest = L.tr("aether.ui.earth.lowest", "Ping can't be under ~%d ms", Math.round(km / 100));
				Draw.scaled(g, lowest, colX + 10, y - 24, 0.78f, t().textDim(), false);
				if (minecraft.getConnection() != null && minecraft.getCurrentServer() != null) {
					Draw.scaled(g, L.tr("aether.ui.earth.ping", "Yours now: %d ms", dev.aether.util.NetUtil.ping()), colX + 10, y - 14, 0.78f, t().textDim(), false);
				}
			}
			w.button(g, colX, y, colW / 2 - 3, 18, L.ui("earth.refresh", "Refresh"), false, () -> {
				dev.aether.util.GeoLookup.refresh();
				earthGlided = false;
			});
			w.button(g, colX + colW / 2 + 3, y, colW / 2 - 3, 18, L.ui("earth.turn_off", "Turn off"), false, () -> {
				ConfigManager.UI.earthLookup = false;
				dev.aether.util.GeoLookup.refresh();
				earthGlided = false;
				GLOBE.spin = true;
				ConfigManager.markDirty();
			});
			y += 24;
		}
		y = themeToggle(g, colX, colX + colW, y + 2, L.ui("earth.hide", "Hide IP addresses"), "hideips", ConfigManager.UI.hideIps, () -> ConfigManager.UI.hideIps = !ConfigManager.UI.hideIps);
	}

	/** Draws a card and returns the y below it. */
	private int earthCard(GuiGraphics g, int x, int y, int w, int h) {
		Draw.glassPlate(g, x, y, x + w, y + h, 0, t().card());
		return y + h + 6;
	}

	private int drawPlaceCard(GuiGraphics g, int x, int y, int cw, String icon, String title, dev.aether.util.GeoLookup.Place place, dev.aether.util.GeoLookup.State state, String host, int color) {
		int h = host != null ? 66 : 56;
		int after = earthCard(g, x, y, cw, h);
		Draw.icon(g, icon, x + 10, y + 8, 11, color);
		Draw.bold(g, title, x + 26, y + 9, t().text());
		int ty = y + 23;
		if (host != null) {
			Draw.scaled(g, Draw.ellipsize(ConfigManager.UI.address(host), (int) ((cw - 20) / 0.78f), 0.78f), x + 10, ty, 0.78f, t().textDim(), false);
			ty += 10;
		}
		if (place != null) {
			String where = place.city().isEmpty() ? place.country() : place.city() + ", " + place.country();
			Draw.text(g, Draw.ellipsize(where, cw - 20), x + 10, ty, t().text());
			Draw.scaled(g, Draw.ellipsize(ConfigManager.UI.address(place.ip()) + (place.isp().isEmpty() ? "" : "  •  " + place.isp()), (int) ((cw - 20) / 0.72f), 0.72f), x + 10, ty + 12, 0.72f, t().textMuted(), false);
		} else {
			String text = switch (state) {
				case LOADING -> L.ui("earth.loading", "Looking...");
				case ERROR -> L.ui("earth.failed", "Couldn't find out");
				case LOCAL -> L.ui("earth.local", "Local world or network");
				default -> L.ui("earth.none", "Not connected");
			};
			Draw.text(g, text, x + 10, ty, state == dev.aether.util.GeoLookup.State.ERROR ? 0xFFFF7A7A : t().textDim());
		}
		return after;
	}

	private void drawPlace(GuiGraphics g, String label, double lat, double lon, int cx, int cy, int radius, int color) {
		float[] p = GLOBE.project(lat, lon, cx, cy, radius, 0);
		if (p[2] <= 0) return;
		float pulse = (System.currentTimeMillis() % 1800) / 1800f;
		int x = Math.round(p[0]), y = Math.round(p[1]);
		int ring = 4 + Math.round(pulse * 11);
		Draw.outline(g, x - ring, y - ring, x + ring, y + ring, ring, Draw.withAlpha(color, (int) (170 * (1 - pulse))));
		Draw.glow(g, x, y, 11, 11, Draw.withAlpha(color, 0xA0));
		Draw.circle(g, x, y, 3, 0xFF000000 | color);
		Draw.circle(g, x, y, 1, 0xFFFFFFFF);
		int tw = (int) (Draw.width(label) * 0.8f) + 10;
		Draw.round(g, x - tw / 2, y - 21, x + tw / 2, y - 8, 3, Draw.withAlpha(t().bg(), 0xE0));
		Draw.textCenterScaled(g, label, x, y - 18, 0.8f, t().text());
	}

	/** The great circle between two places, arched above the ground, with a light running along it. */
	private void drawRoute(GuiGraphics g, dev.aether.util.GeoLookup.Place a, dev.aether.util.GeoLookup.Place b, int cx, int cy, int radius) {
		double la1 = Math.toRadians(a.lat()), lo1 = Math.toRadians(a.lon()), la2 = Math.toRadians(b.lat()), lo2 = Math.toRadians(b.lon());
		double ax = Math.cos(la1) * Math.cos(lo1), ay = Math.cos(la1) * Math.sin(lo1), az = Math.sin(la1);
		double bx = Math.cos(la2) * Math.cos(lo2), by = Math.cos(la2) * Math.sin(lo2), bz = Math.sin(la2);
		double angle = Math.acos(Mth.clamp(ax * bx + ay * by + az * bz, -1, 1));
		if (angle < 1e-3) return;
		int steps = Math.max(12, (int) (angle * 40));
		float runner = (System.currentTimeMillis() % 2200) / 2200f;
		for (int i = 0; i <= steps; i++) {
			double t0 = i / (double) steps;
			double s1 = Math.sin((1 - t0) * angle) / Math.sin(angle), s2 = Math.sin(t0 * angle) / Math.sin(angle);
			double x = s1 * ax + s2 * bx, y = s1 * ay + s2 * by, z = s1 * az + s2 * bz;
			double lift = Math.sin(t0 * Math.PI) * Math.min(0.32, 0.06 + angle * 0.11);
			float[] p = GLOBE.project(Math.toDegrees(Math.asin(Mth.clamp(z, -1, 1))), Math.toDegrees(Math.atan2(y, x)), cx, cy, radius, lift);
			boolean behind = p[2] < 0 && Math.hypot(p[0] - cx, p[1] - cy) < radius;
			if (behind) continue;
			float near = Math.max(0, 1 - Math.abs((float) t0 - runner) * steps / 3f);
			int color = Draw.mix(t().accent(), t().accent2(), (float) t0);
			int size = 1 + Math.round(near * 3);
			g.pose().pushMatrix();
			g.pose().translate(p[0], p[1]);
			Draw.glow(g, 0, 0, size + 2, size + 2, Draw.withAlpha(color, 0x70 + (int) (near * 0x80)));
			Draw.circle(g, 0, 0, 1, Draw.mix(color, 0xFFFFFFFF, near));
			g.pose().popMatrix();
		}
	}

	// ------------------------------------------------------------------ friends page

	private void addFriend(String name, boolean temporary) {
		name = name.trim();
		if (!Friends.isValidName(name)) {
			toast(L.ui("friends.bad_name", "Enter a player name (letters, digits, _)"));
			return;
		}
		boolean added = temporary ? Friends.addTemp(name) : Friends.add(name);
		if (!added) toast(L.tr("aether.friend.already", "%s is already a friend", name));
		else toast(L.tr(temporary ? "aether.ui.friends.added_temp" : "aether.ui.friends.added", temporary ? "%s added until you leave" : "%s added to friends", name));
		friendName.set("");
	}

	private boolean online(String name) {
		return minecraft.getConnection() != null && minecraft.getConnection().getPlayerInfoIgnoreCase(name) != null;
	}

	private net.minecraft.world.entity.player.PlayerSkin skinOf(String name) {
		if (minecraft.getConnection() != null) {
			var info = minecraft.getConnection().getPlayerInfoIgnoreCase(name);
			if (info != null) return info.getSkin();
		}
		return net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin();
	}

	/** Online players (tab list) matching what's typed: names starting with it first, then containing it. */
	private List<String> friendSuggestions() {
		String q = friendName.value.trim().toLowerCase(Locale.ROOT);
		List<String> out = new ArrayList<>();
		if (q.isEmpty() || minecraft.getConnection() == null) return out;
		List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
		String self = minecraft.player == null ? "" : minecraft.player.getName().getString();
		for (var info : minecraft.getConnection().getOnlinePlayers()) {
			String n = info.getProfile().name();
			if (n.equalsIgnoreCase(self) || Friends.isPermanent(n) || n.equalsIgnoreCase(q)) continue;
			String low = n.toLowerCase(Locale.ROOT);
			if (low.startsWith(q)) starts.add(n);
			else if (low.contains(q)) contains.add(n);
		}
		starts.sort(String.CASE_INSENSITIVE_ORDER);
		contains.sort(String.CASE_INSENSITIVE_ORDER);
		out.addAll(starts);
		out.addAll(contains);
		return out.size() > 6 ? out.subList(0, 6) : out;
	}

	private void drawFriendSuggestions(GuiGraphics g, int x1, int y, int x2) {
		List<String> names = friendSuggestions();
		if (names.isEmpty()) return;
		// the rest of the first match, greyed after the text, like the chat's tab completion
		String typed = friendName.value;
		String first = names.get(0);
		if (first.toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT)) && !typed.isEmpty()) {
			Draw.scaled(g, first.substring(typed.length()), x1 + 24 + Draw.width(typed) * 0.82f, y - 2 - 24 + 9, 0.82f, Draw.alpha(t().textMuted(), 0.8f), false);
		}
		int rowH = 17, h = names.size() * rowH + 4;
		Draw.menuPanel(g, x1, y, x2, y + h);
		for (int i = 0; i < names.size(); i++) {
			String n = names.get(i);
			int ry = y + 2 + i * rowH;
			boolean hover = hits.hovered(x1, ry, x2, ry + rowH);
			if (hover || i == 0 && !hits.hovered(x1, y, x2, y + h)) Draw.round(g, x1 + 2, ry, x2 - 2, ry + rowH, t().radius, Draw.alpha(t().border(), hover ? 1f : 0.6f));
			net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, skinOf(n), x1 + 7, ry + 3, 11);
			int at = n.toLowerCase(Locale.ROOT).indexOf(typed.trim().toLowerCase(Locale.ROOT));
			float tx = x1 + 24;
			if (at >= 0 && !typed.isBlank()) {
				// the typed part in the accent color
				String before = n.substring(0, at), match = n.substring(at, at + typed.trim().length()), after = n.substring(at + typed.trim().length());
				Draw.scaled(g, before, tx, ry + 5, 0.85f, t().text(), false);
				tx += Draw.width(before) * 0.85f;
				Draw.scaledBold(g, match, tx, ry + 5, 0.85f, t().accent());
				tx += Draw.boldWidth(match) * 0.85f;
				Draw.scaled(g, after, tx, ry + 5, 0.85f, t().text(), false);
			} else {
				Draw.scaled(g, n, tx, ry + 5, 0.85f, t().text(), false);
			}
			if (i == 0) Draw.label(g, "Tab", x2 - 10 - Draw.labelWidth("Tab"), ry + 6, t().textMuted());
			hits.add(x1, ry, x2, ry + rowH, (mx, my, b) -> {
				friendName.set(n);
				focus(friendName);
			});
		}
	}

	private void drawFriends(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int pad = 19;
		header(g, x1 + pad, y1 + 20, L.ui("friends", "Friends"), L.ui("friends.desc", "Your hits pass through friends, so they never take a stray swing."));

		// search
		int sw = Math.min(153, (x2 - x1) / 3), sx = x2 - pad - sw, sy = y1 + 23, sh = 24;
		Draw.glassPlate(g, sx, sy, sx + sw, sy + sh, Draw.eased(friendSearch, friendSearch.focused), Draw.withAlpha(t().inset(), 0xC0));
		Draw.icon(g, "search", sx + 8, sy + 7, 11, t().textDim());
		friendSearch.render(g, sx + 24, sy + 9, sw - 40, L.ui("friends.search", "Find a friend..."), t().text(), t().textMuted(), t().accent(), 0.82f);
		if (!friendSearch.value.isEmpty()) {
			Draw.icon(g, "x", sx + sw - 16, sy + 7, 10, t().textDim());
			hits.add(sx + sw - 18, sy, sx + sw, sy + sh, (mx, my, b) -> friendSearch.set(""));
		}
		hits.add(sx, sy, sx + sw - 18, sy + sh, (mx, my, b) -> focus(friendSearch));

		// add by name
		int ay = y1 + 62, ah = 24, bw1 = 92, bw2 = 104;
		int fx1 = x1 + pad, fx2 = x2 - pad - bw1 - bw2 - 10;
		Draw.glassPlate(g, fx1, ay, fx2, ay + ah, Draw.eased(friendName, friendName.focused), Draw.withAlpha(t().inset(), 0x90));
		Draw.icon(g, "user-plus", fx1 + 8, ay + 7, 11, t().textDim());
		friendName.render(g, fx1 + 24, ay + 9, fx2 - fx1 - 30, L.ui("friends.name", "Player name..."), t().text(), t().textMuted(), t().accent(), 0.82f);
		hits.add(fx1, ay, fx2, ay + ah, (mx, my, b) -> focus(friendName));
		w.button(g, fx2 + 5, ay, bw1, ah, L.ui("friends.add", "Add"), true, () -> addFriend(friendName.value, false));
		w.button(g, fx2 + 10 + bw1, ay, bw2, ah, L.ui("friends.add_temp", "Temporary"), false, () -> addFriend(friendName.value, true));

		// players around who aren't friends yet: click adds, right-click adds for this session
		int cy = ay + 34, chipH = 18, cx = x1 + pad;
		List<String> around = new ArrayList<>();
		if (minecraft.level != null) {
			for (var p : minecraft.level.players()) {
				String n = p.getName().getString();
				if (p != minecraft.player && !Friends.isFriend(n)) around.add(n);
			}
		}
		String pvpLabel = L.ui("friends.pvp", "Hit friends");
		int toggleX = x2 - pad - 22;
		String glowLabel = L.ui("friends.highlight", "Highlight");
		int glowToggleX = toggleX - (int) (Draw.width(pvpLabel) * 0.82f) - 16 - 22 - 14;
		int chipsEnd = glowToggleX - (int) (Draw.width(glowLabel) * 0.82f) - 16;
		Draw.label(g, L.ui("friends.around", "Nearby"), cx, cy + 6, t().textMuted());
		cx += Draw.labelWidth(L.ui("friends.around", "Nearby")) + 8;
		if (around.isEmpty()) {
			Draw.scaled(g, L.ui("friends.nobody", "nobody in sight"), cx, cy + 6, 0.78f, t().textMuted(), false);
		}
		for (String n : around) {
			int cw = (int) (Draw.width(n) * 0.82f) + 26;
			if (cx + cw > chipsEnd) break;
			boolean hover = hits.hovered(cx, cy, cx + cw, cy + chipH);
			Draw.glassPlate(g, cx, cy, cx + cw, cy + chipH, Draw.eased("friend-chip:" + n, hover), Draw.withAlpha(t().card(), 0x90));
			Draw.icon(g, "plus", cx + 6, cy + 5, 8, hover ? t().accent() : t().textDim());
			Draw.scaled(g, n, cx + 17, cy + 6, 0.82f, hover ? t().text() : t().textDim(), false);
			hits.add(cx, cy, cx + cw, cy + chipH, (mx, my, b) -> addFriend(n, b == 1));
			if (hover) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("friends.chip_hint", "Click: add as friend   •   Right-click: temporary")), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			cx += cw + 4;
		}
		Draw.scaled(g, glowLabel, glowToggleX - 8 - Draw.width(glowLabel) * 0.82f, cy + 6, 0.82f, t().textDim(), false);
		var glow = ModuleManager.FRIEND_HIGHLIGHT;
		w.toggle(g, glowToggleX, cy + 3, "friends:glow", glow.isEnabled(), () -> {
			glow.toggle();
			ConfigManager.markDirty();
		});
		if (hits.hovered(glowToggleX - 50, cy, glowToggleX + 22, cy + chipH)) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("friends.highlight_hint", "Friend Highlight: friend-colored name and an outline through walls. More options in Render.")), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
		Draw.scaled(g, pvpLabel, toggleX - 8 - Draw.width(pvpLabel) * 0.82f, cy + 6, 0.82f, t().textDim(), false);
		w.toggle(g, toggleX, cy + 3, "friends:pvp", Friends.pvp, () -> Friends.setPvp(!Friends.pvp));
		if (hits.hovered(toggleX - 70, cy, x2 - pad, cy + chipH)) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("friends.pvp_hint", "Off: your hits go through friends to whoever is behind them. Same as /friend pvp.")), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));

		// list: permanent first, then temporary
		String query = friendSearch.value.trim().toLowerCase(Locale.ROOT);
		List<String> rows = new ArrayList<>();
		for (String n : Friends.permanent()) if (n.toLowerCase(Locale.ROOT).contains(query)) rows.add(n);
		for (String n : Friends.temporary()) if (n.toLowerCase(Locale.ROOT).contains(query)) rows.add(n);
		int total = Friends.permanent().size() + Friends.temporary().size();
		int ly1 = cy + 42, ly2 = y2 - 28, rowH = 34, gap = 6;
		String count = L.tr("aether.ui.friends.count", "%d friends  /  %d temporary", Friends.permanent().size(), Friends.temporary().size());
		Draw.scaled(g, count, x1 + pad, ly1 - 14, 0.78f, t().textMuted(), false);

		int max = Math.max(0, rows.size() * (rowH + gap) - (ly2 - ly1));
		state.gridScroll = Mth.clamp(state.gridScroll, 0, max);
		g.enableScissor(x1 + pad - 2, ly1, x2 - pad + 2, ly2);
		hits.clip(x1 + pad - 2, ly1, x2 - pad + 2, ly2);
		int y = ly1 - (int) state.gridScroll;
		int rx1 = x1 + pad, rx2 = x2 - pad;
		for (int i = 0; i < rows.size(); i++, y += rowH + gap) {
			if (y + rowH < ly1 || y > ly2) continue;
			String n = rows.get(i);
			boolean temp = Friends.isTemp(n), on = online(n);
			float e = ease(pageAt, Math.min(i, 6) * 20, FADE_MS), base = Draw.fade;
			Draw.fade = Math.min(base, e);
			g.pose().pushMatrix();
			g.pose().translate(0, (1 - e) * 4);
			float hover = w.anim("friend:" + n, hits.hovered(rx1, y, rx2, y + rowH));
			Draw.glass(g, rx1, y, rx2, y + rowH, t().radius + 2, Draw.mix(t().card(), t().border(), hover * 0.35f), Draw.mix(t().border(), t().accent(0x88), hover * 0.5f));
			Draw.round(g, rx1 + 8, y + 7, rx1 + 28, y + 27, t().radius, t().accent(0x40));
			net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, skinOf(n), rx1 + 10, y + 9, 16);
			Draw.title(g, n, rx1 + 36, y + 8, 1.0f, t().text());
			int statusColor = on ? t().successColor() : t().textMuted();
			Draw.round(g, rx1 + 36, y + 22, rx1 + 39, y + 25, 1, statusColor);
			String status = on ? L.ui("friends.online", "Online") : L.ui("friends.offline", "Offline");
			Draw.label(g, status, rx1 + 43, y + 21, statusColor);
			if (temp) {
				int tx = rx1 + 43 + Draw.labelWidth(status) + 8, tw = Draw.labelWidth(L.ui("friends.temp", "Temporary")) + 18;
				Draw.panel(g, tx, y + 18, tx + tw, y + 29, 2, Draw.withAlpha(t().accent2(), 0x24), Draw.withAlpha(t().accent2(), 0x70));
				Draw.icon(g, "clock", tx + 3, y + 19, 9, t().accent2());
				Draw.label(g, L.ui("friends.temp", "Temporary"), tx + 14, y + 21, t().accent2());
			}

			// actions on the right
			int bx = rx2 - 26;
			boolean delHover = hits.hovered(bx, y + 7, bx + 20, y + 27);
			if (delHover) Draw.round(g, bx, y + 7, bx + 20, y + 27, t().radius, Draw.withAlpha(0xFF4D5E, 0x26));
			Draw.icon(g, "trash-2", bx + 5, y + 12, 10, delHover ? 0xFFFF4D5E : t().textDim());
			hits.add(bx, y + 7, bx + 20, y + 27, (mx, my, b) -> {
				Friends.remove(n);
				toast(L.tr("aether.friend.removed", "Removed %s from friends", n));
			});
			if (temp) {
				String keep = L.ui("friends.keep", "Keep");
				// icon and label laid out side by side inside an empty button, so they can't overlap
				int textW = (int) (Draw.width(keep) * 0.82f);
				int kw = textW + 32, kx = bx - 6 - kw;
				w.button(g, kx, y + 7, kw, 20, "", false, () -> {
					Friends.add(n);
					toast(L.tr("aether.ui.friends.added", "%s added to friends", n));
				});
				Draw.icon(g, "user-plus", kx + 10, y + 12, 10, t().textDim());
				Draw.scaled(g, keep, kx + 24, y + 14, 0.82f, t().text(), false);
			}
			g.pose().popMatrix();
			Draw.fade = base;
		}
		if (rows.isEmpty()) {
			int mid = (rx1 + rx2) / 2, my = (ly1 + ly2) / 2 - 20;
			Draw.icon(g, "users", mid - 9, my - 22, 18, t().textMuted());
			Draw.textCenter(g, total == 0 ? L.ui("friends.empty", "No friends yet") : L.ui("friends.no_match", "Nobody matches"), mid, my, t().textDim());
			if (total == 0) Draw.textCenterScaled(g, L.ui("friends.empty2", "Add one by name above or with /friend add <name>"), mid, my + 13, 0.82f, t().textMuted());
		}
		hits.unclip();
		g.disableScissor();
		hits.scroll(x1, ly1, x2, ly2, a -> state.gridScroll = Mth.clamp(state.gridScroll - a * 24, 0, max));
		scrollbar(g, rx2 + 4, ly1, ly2, state.gridScroll, max, ly2 - ly1);

		if (friendName.focused) drawFriendSuggestions(g, fx1, ay + ah + 2, fx2);
		Draw.scaled(g, "/friend add <" + L.ui("friends.nick", "name") + ">   •   /friend tempadd *   •   /friend tempclear   •   /friend pvp", rx1, y2 - 17, 0.78f, t().textMuted(), false);
	}

	// ------------------------------------------------------------------ themes page

	private void drawThemes(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int pad = 16;
		header(g, x1 + pad, y1 + 14, L.ui("themes", "Themes"), L.ui("themes.desc", "Make the menu yours."));
		int top = y1 + 58, bottom = y2 - 8;
		g.enableScissor(x1 + 1, top, x2, bottom);
		hits.clip(x1 + 1, top, x2, bottom);
		int y = top - (int) state.gridScroll;
		int cx1 = x1 + pad, cx2 = x2 - pad;

		Draw.label(g, L.ui("themes.base", "Base"), cx1, y, t().textMuted());
		y += 10;
		Theme.Base[] bases = Theme.Base.values();
		int gap = 6, cw = (cx2 - cx1 - gap * (bases.length - 1)) / bases.length;
		for (int i = 0; i < bases.length; i++) {
			Theme.Base b = bases[i];
			int bx = cx1 + i * (cw + gap);
			boolean active = t().base == b;
			Draw.panel(g, bx, y, bx + cw, y + 44, t().radius + 1, 0xFF000000 | b.background, active ? t().accent() : 0xFF000000 | b.border);
			Draw.round(g, bx + 6, y + 6, bx + 20, y + 30, 2, 0xFF000000 | b.sidebar);
			Draw.round(g, bx + 24, y + 6, bx + cw - 6, y + 16, 2, 0xFF000000 | b.card);
			Draw.round(g, bx + 24, y + 19, bx + cw / 2 + 10, y + 23, 1, t().accent());
			Draw.scaled(g, L.tr("aether.theme." + b.name().toLowerCase(Locale.ROOT), b.label), bx + 6, y + 33, 0.8f, 0xFF000000 | b.text, false);
			hits.add(bx, y, bx + cw, y + 44, (mx, my, btn) -> {
				t().base = b;
				ConfigManager.markDirty();
			});
		}
		y += 54;

		Draw.label(g, L.ui("themes.accent", "Accent"), cx1, y, t().textMuted());
		y += 10;
		int sx = cx1;
		for (int preset : Theme.ACCENT_PRESETS) {
			boolean active = t().accent == preset;
			Draw.round(g, sx, y, sx + 18, y + 18, 9, 0xFF000000 | preset);
			if (active) Draw.outline(g, sx - 2, y - 2, sx + 20, y + 20, 10, t().text());
			hits.add(sx, y, sx + 18, y + 18, (mx, my, b) -> {
				t().accent = preset;
				ConfigManager.markDirty();
			});
			sx += 24;
		}
		boolean customOpen = "theme.accent".equals(openPicker);
		w.button(g, sx + 4, y, 70, 18, customOpen ? L.ui("themes.close", "Close") : L.ui("themes.custom", "Custom"), false, () -> openPicker = customOpen ? null : "theme.accent");
		y += 26;
		if (customOpen) {
			int pw2 = Math.min(220, cx2 - cx1);
			w.colorPicker(g, cx1, y, pw2, "theme.accent", 0xFF000000 | t().accent, false, v -> {
				t().accent = v & 0xFFFFFF;
				ConfigManager.markDirty();
			}, hexField);
			y += w.pickerHeight(false) + 8;
		}

		int colW = Math.min(260, cx2 - cx1);
		y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.accent2", "Second accent"), "theme.accent2", t().accent2, v -> t().accent2 = v);
		if (t().base == Theme.Base.CUSTOM) {
			Theme.Base c = Theme.Base.CUSTOM;
			y += 4;
			Draw.label(g, L.ui("themes.own_colors", "Your colors"), cx1, y, t().textMuted());
			y += 12;
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.background", "Background"), "theme.c.bg", c.background, v -> c.background = v);
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.sidebar", "Sidebar"), "theme.c.side", c.sidebar, v -> c.sidebar = v);
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.card", "Cards"), "theme.c.card", c.card, v -> c.card = v);
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.border", "Borders"), "theme.c.border", c.border, v -> c.border = v);
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.text", "Text"), "theme.c.text", c.text, v -> c.text = v);
			y = themeColor(g, cx1, cx1 + colW, y, L.ui("themes.c.dim", "Secondary text"), "theme.c.dim", c.textDim, v -> {
				c.textDim = v;
				c.textMuted = Draw.mix(0xFF000000 | v, 0xFF000000 | c.background, 0.35f) & 0xFFFFFF;
			});
		}
		y += 4;

		Draw.label(g, L.ui("themes.picture", "Main menu picture"), cx1, y, t().textMuted());
		y += 12;
		w.button(g, cx1, y, 126, 18, L.ui("themes.picture.choose", "Choose picture..."), true, () -> MenuImage.choose(() -> toast(L.ui("themes.picture.done", "Picture set"))));
		if (t().menuImage) {
			w.button(g, cx1 + 132, y, colW - 132, 18, L.ui("themes.picture.remove", "Remove"), false, () -> {
				t().menuImage = false;
				ConfigManager.markDirty();
			});
		}
		y += 24;
		if (t().menuImage) {
			Draw.text(g, L.ui("themes.picture.dim", "Darken"), cx1, y, t().textDim());
			Draw.textRight(g, Math.round(t().menuImageDim / 2.55f) + "%", cx1 + colW, y, t().text());
			w.slider(g, cx1, y + 13, colW, t().menuImageDim / 200.0, f -> {
				t().menuImageDim = (int) Math.round(f * 200);
				ConfigManager.markDirty();
			});
			y += 26;
			y = themeToggle(g, cx1, cx1 + colW, y, L.ui("themes.picture.effects", "Specks over the picture"), "picfx", t().menuImageEffects, () -> t().menuImageEffects = !t().menuImageEffects);
		}
		y += 4;

		Draw.label(g, L.ui("themes.panel", "Panel"), cx1, y, t().textMuted());
		y += 12;
		Draw.text(g, L.ui("themes.opacity", "Opacity"), cx1, y, t().textDim());
		Draw.textRight(g, Math.round(t().opacity / 2.55f) + "%", cx1 + colW, y, t().text());
		w.slider(g, cx1, y + 13, colW, (t().opacity - 120) / 135.0, f -> {
			t().opacity = (int) Math.round(120 + f * 135);
			ConfigManager.markDirty();
		});
		y += 26;
		Draw.text(g, L.ui("themes.radius", "Corner radius"), cx1, y, t().textDim());
		Draw.textRight(g, t().radius + "px", cx1 + colW, y, t().text());
		w.slider(g, cx1, y + 13, colW, t().radius / 8.0, f -> {
			t().radius = (int) Math.round(f * 8);
			ConfigManager.markDirty();
		});
		y += 28;
		Draw.text(g, L.ui("themes.size", "Menu size"), cx1, y, t().textDim());
		Draw.textRight(g, Math.round((pendingMenuScale > 0 ? pendingMenuScale : t().menuScale) * 100) + "%", cx1 + colW, y, t().text());
		w.slider(g, cx1, y + 13, colW, ((pendingMenuScale > 0 ? pendingMenuScale : t().menuScale) - 0.6) / 0.8, f -> {
			// applied when the mouse is released, so the slider doesn't move under the cursor
			pendingMenuScale = (float) (Math.round((0.6 + f * 0.8) * 20) / 20.0);
		});
		y += 28;
		y = themeToggle(g, cx1, cx1 + colW, y, L.ui("themes.dim", "Dim game behind menu"), "dim", t().dimBackground, () -> t().dimBackground = !t().dimBackground);
		y = themeToggle(g, cx1, cx1 + colW, y, L.ui("themes.blur", "Blur game behind menu"), "blur", t().blur, () -> t().blur = !t().blur);
		y = themeToggle(g, cx1, cx1 + colW, y, L.ui("themes.animations", "Animations"), "anim", t().animations, () -> t().animations = !t().animations);
		y += 6;
		w.button(g, cx1, y, 130, 18, L.ui("themes.reset", "Reset theme"), false, () -> {
			Theme d = new Theme();
			t().load(d.save());
			ConfigManager.markDirty();
			toast(L.ui("themes.reset_done", "Theme reset"));
		});
		y += 26;

		hits.unclip();
		g.disableScissor();
		int contentH = y + (int) state.gridScroll - top;
		int max = Math.max(0, contentH - (bottom - top));
		state.gridScroll = Mth.clamp(state.gridScroll, 0, max);
		hits.scroll(x1, top, x2, bottom, a -> state.gridScroll = Mth.clamp(state.gridScroll - a * 24, 0, max));
		scrollbar(g, x2 - 6, top, bottom, state.gridScroll, max, bottom - top);
	}

	/** A labelled color swatch that opens the picker below it. */
	private int themeColor(GuiGraphics g, int x1, int x2, int y, String name, String id, int rgb, java.util.function.IntConsumer set) {
		boolean open = id.equals(openPicker);
		Draw.text(g, name, x1, y + 3, t().textDim());
		Draw.round(g, x2 - 30, y, x2, y + 14, 3, 0xFF000000 | rgb);
		Draw.outline(g, x2 - 30, y, x2, y + 14, 3, open ? t().accent() : t().border());
		hits.add(x1, y, x2, y + 14, (mx, my, b) -> openPicker = open ? null : id);
		y += 19;
		if (open) {
			w.colorPicker(g, x1, y, x2 - x1, id, 0xFF000000 | rgb, false, v -> {
				set.accept(v & 0xFFFFFF);
				ConfigManager.markDirty();
			}, hexField);
			y += w.pickerHeight(false) + 8;
		}
		return y;
	}

	private int themeToggle(GuiGraphics g, int x1, int x2, int y, String name, String id, boolean on, Runnable flip) {
		Draw.text(g, name, x1, y + 2, t().textDim());
		w.toggle(g, x2 - 22, y, "theme:" + id, on, () -> {
			flip.run();
			ConfigManager.markDirty();
		});
		return y + 20;
	}

	// ------------------------------------------------------------------ status bar & toast

	private static final float ST = 0.82f;

	private void drawConfigDropdown(GuiGraphics g, int x, int barY) {
		List<String> names = ConfigManager.list();
		int rowH = 14, width = 130;
		int h = names.size() * rowH + 4 + 16;
		int y = barY - h - 2;
		Draw.menuPanel(g, x, y, x + width, barY - 2);
		for (int i = 0; i < names.size(); i++) {
			String n = names.get(i);
			int ry = y + 2 + i * rowH;
			if (hits.hovered(x, ry, x + width, ry + rowH)) Draw.round(g, x + 2, ry, x + width - 2, ry + rowH, t().radius, t().border());
			Draw.text(g, Draw.ellipsize(n, width - 20), x + 6, ry + 3, n.equals(ConfigManager.active()) ? t().accent() : t().text());
			hits.add(x, ry, x + width, ry + rowH, (mx, my, b) -> {
				ConfigManager.switchTo(n);
				overlay = null;
				toast(L.tr("aether.ui.loaded", "Loaded %s", n));
			});
		}
		int my = y + 2 + names.size() * rowH;
		Draw.text(g, L.ui("manage_configs", "Manage configs..."), x + 6, my + 4, t().textDim());
		hits.add(x, my, x + width, my + 16, (mx, my2, b) -> {
			state.page = PAGE_CONFIGS;
			state.gridScroll = 0;
			overlay = null;
		});
	}

	private void toast(String message) {
		toast = message;
		toastAt = System.currentTimeMillis();
	}

	private void drawToast(GuiGraphics g) {
		if (toast == null) return;
		long age = System.currentTimeMillis() - toastAt;
		if (age > 2200) {
			toast = null;
			return;
		}
		float a = age > 1900 ? (2200 - age) / 300f : 1;
		int tw = Draw.width(toast) + 20;
		int x = vw / 2 - tw / 2, y = py + ph - 26 + Math.round((1 - ease(toastAt, 0, 360)) * 5);
		float old = Draw.fade;
		Draw.fade = old * a;
		Draw.menuPanel(g, x, y, x + tw, y + 18);
		Draw.fade = old;
		Draw.textCenter(g, toast, vw / 2, y + 5, Draw.alpha(t().text(), Math.max(0.05f, a)));
	}

	// ------------------------------------------------------------------ input

	private void focus(TextField field) {
		for (TextField f : fields) f.focused = f == field;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x() / scale, my = event.y() / scale;
		int button = event.button();
		if (w.capturingBind != null) {
			// left click outside cancels, any other mouse button becomes the bind
			if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) w.cancelCapture();
			else w.finishCapture(Bind.mouse(button));
			return true;
		}
		boolean hexWasFocused = hexField.focused;
		for (TextField f : fields) f.focused = false;
		if (overlay != null) {
			var before = overlay;
			hits.clickOverlay(mx, my, button);
			if (overlay == before) overlay = null;
			return true;
		}
		if (hexWasFocused && !hexField.value.isEmpty()) w.submitHex(hexField.value);
		hits.click(mx, my, button);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (hits.dragging != null) {
			hits.dragging.drag(event.x() / scale, event.y() / scale);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (pendingMenuScale > 0) {
			t().menuScale = pendingMenuScale;
			pendingMenuScale = -1;
		}
		if (hits.dragging != null) {
			hits.dragging = null;
			ConfigManager.markDirty();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
		if (overlay != null) return true;
		return hits.scrollAt(mx / scale, my / scale, vertical);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		w.swallowChar = false;
		if (w.capturingBind != null) {
			w.swallowChar = true;
			int key = event.key();
			if (key == GLFW.GLFW_KEY_ESCAPE) w.cancelCapture();
			else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) w.finishCapture(Bind.NONE);
			else w.finishCapture(key);
			return true;
		}
		if (packetInput.focused && (event.key() == GLFW.GLFW_KEY_UP || event.key() == GLFW.GLFW_KEY_DOWN)) {
			walkSent(event.key() == GLFW.GLFW_KEY_UP ? -1 : 1);
			return true;
		}
		if (friendName.focused && event.key() == GLFW.GLFW_KEY_TAB) {
			List<String> names = friendSuggestions();
			if (!names.isEmpty()) friendName.set(names.get(0));
			return true;
		}
		for (TextField f : fields) {
			if (f.focused) return f.keyPressed(event);
		}
		if (overlay != null && event.key() == GLFW.GLFW_KEY_ESCAPE) {
			overlay = null;
			return true;
		}
		if (AetherClient.openMenu.matches(event)) {
			onClose();
			return true;
		}
		if (event.isSelectAll() || (event.hasControlDown() && event.key() == GLFW.GLFW_KEY_F)) {
			focus(search);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (w.swallowChar) {
			w.swallowChar = false;
			return true;
		}
		for (TextField f : fields) {
			if (f.focused) return f.charTyped(event);
		}
		return false;
	}
}
