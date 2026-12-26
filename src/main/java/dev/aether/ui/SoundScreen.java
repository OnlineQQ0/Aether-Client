package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import dev.aether.modules.SoundVolume;
import dev.aether.util.ChatEntry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A slider for each sound: the changed ones and those heard lately, and in the search every sound there is. */
public final class SoundScreen extends Screen {
	private static final int ROW = 24, PAD = 8, FIELD = 18, GAP = 6, PLAY = 20, SLIDER = 84, PERCENT = 30;
	private static final float NAME = 0.9f, ID = 0.66f, STEPS = 20;

	/** @param words what it is found by, folded like the query */
	private record Entry(Identifier id, String name, String words) {
	}

	private final SoundVolume volumes;
	private final Screen from;
	/** The key that opened it, until it is let go: held down it would go on into the field. */
	private int held;

	private final HitList hits = new HitList();
	private final Widgets widgets = new Widgets(hits);
	private final Scroller scroller = new Scroller();
	private final TextField query = new TextField(60, c -> c >= ' ' && c != 127, text -> filter());
	private final List<Entry> atHand = new ArrayList<>();
	/** Every sound there is, put together on another thread while the list opens: there are about two thousand. */
	private CompletableFuture<List<Entry>> all;
	private List<Entry> shown;
	private String count = "";

	private int left, top, right, bottom, listY, rows;
	private SoundInstance playing;
	/** Its slider is held: it is played once the slider is let go. */
	private Identifier turned;

	public SoundScreen(SoundVolume volumes, Screen from, int key) {
		super(Component.literal(L.tr("aether.sounds.search", "Find sounds")));
		this.volumes = volumes;
		this.from = from;
		this.held = key;
		query.focused = true;
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	@Override
	protected void init() {
		int wide = Mth.clamp(width - 40, 240, 340);
		rows = Mth.clamp((height - 40 - PAD * 2 - FIELD - GAP) / ROW, 3, 11);
		int high = PAD * 2 + FIELD + GAP + rows * ROW;
		left = (width - wide) / 2;
		top = (height - high) / 2;
		right = left + wide;
		bottom = top + high;
		listY = top + PAD + FIELD + GAP;
		if (shown == null) {
			for (Identifier sound : volumes.atHand()) atHand.add(entry(sound));
			shown = atHand;
			all = CompletableFuture.supplyAsync(this::everything, Util.backgroundExecutor());
		}
		place();
	}

	private List<Entry> everything() {
		List<Entry> entries = new ArrayList<>();
		for (Identifier sound : minecraft.getSoundManager().getAvailableSounds()) entries.add(entry(sound));
		entries.sort(Comparator.comparing(Entry::name).thenComparing(Entry::id));
		return entries;
	}

	private void place() {
		scroller.place(right - PAD - Scroller.WIDTH, listY, listY + rows * ROW, (shown.size() - rows) * ROW);
	}

	private Entry entry(Identifier sound) {
		WeighedSoundEvents events = minecraft.getSoundManager().getSoundEvent(sound);
		String plain = sound.getPath().replace('.', ' ').replace('_', ' ').replace('/', ' ');
		String name = events == null || events.getSubtitle() == null ? plain : events.getSubtitle().getString();
		return new Entry(sound, name, ChatEntry.fold(FormattedText.of(name + '\n' + plain + '\n' + sound)));
	}

	private void filter() {
		scroller.toTop();
		if (query.value.isBlank()) {
			shown = atHand;
			count = "";
		} else {
			String[] wanted = ChatEntry.fold(FormattedText.of(query.value.strip())).split("\\s+");
			shown = new ArrayList<>();
			for (Entry entry : all.join()) if (matches(entry, wanted)) shown.add(entry);
			count = Integer.toString(shown.size());
		}
		place();
	}

	private static boolean matches(Entry entry, String[] wanted) {
		for (String word : wanted) if (!entry.words.contains(word)) return false;
		return true;
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			super.renderBackground(g, mouseX, mouseY, delta);
			return;
		}
		if (t().blur) renderBlurredBackground(g);
		g.fillGradient(0, 0, width, height, 0x90050510, 0xB0050510);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		int offset = scroller.glide();
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale();
		Draw.fade = 1;
		widgets.beginFrame();
		hits.begin(mouseX, mouseY);
		Draw.begin(g);
		Draw.menuPanel(g, left, top, right, bottom);
		Draw.glassPlate(g, left + PAD, top + PAD, right - PAD, top + PAD + FIELD, 1, t().inset());
		Draw.icon(g, "search", left + PAD + 6, top + PAD + 4, 10, t().textDim());
		Draw.end(g);
		int textX = left + PAD + 21, textY = top + PAD + 5, countX = right - PAD - 7;
		query.render(g, textX, textY, countX - textX - 26, "", t().text(), t().textMuted(), t().accent());
		if (query.value.isEmpty()) Draw.text(g, getTitle().getString(), textX + 3, textY, t().textMuted());
		if (!count.isEmpty()) Draw.textRight(g, count, countX, textY, t().textDim());

		if (shown.isEmpty()) {
			String nothing = query.value.isBlank() ? L.tr("aether.sounds.empty", "Nothing heard yet") : L.ui("picker.nothing", "Nothing found");
			Draw.textCenter(g, nothing, width / 2, (listY + bottom) / 2 - 8, t().textMuted());
		}
		int end = listY + rows * ROW, first = offset / ROW, last = Math.min(shown.size(), first + rows + 1);
		g.enableScissor(left, listY, right, end);
		hits.clip(left, listY, right, end);
		for (int i = first; i < last; i++) drawRow(g, shown.get(i), listY + i * ROW - offset);
		hits.unclip();
		g.disableScissor();
		scroller.draw(g, mouseX, mouseY);
		hits.end();
	}

	private void drawRow(GuiGraphics g, Entry entry, int y) {
		int x = left + PAD, x2 = right - PAD - Scroller.WIDTH - 6, slider = x2 - PERCENT - SLIDER, middle = y + ROW / 2;
		float volume = volumes.of(entry.id);
		boolean plays = plays(entry.id), over = hits.hovered(x, y + 2, x + PLAY - 2, y + ROW - 2);
		Draw.begin(g);
		Draw.icon(g, plays ? "pause" : "play", x + 4, middle - 5, 10, plays || over ? t().text() : t().textMuted());
		Draw.end(g);
		hits.add(x, y, x + PLAY, y + ROW, (mx, my, button) -> {
			boolean again = plays(entry.id);
			stop();
			if (!again) play(entry.id);
		});

		int room = slider - x - PLAY - 10;
		Draw.scaled(g, Draw.ellipsize(entry.name, room, NAME), x + PLAY, middle - 8, NAME, volume < 1 ? t().text() : t().textDim(), false);
		Draw.scaled(g, Draw.ellipsize(shortId(entry.id), room, ID), x + PLAY, middle + 3, ID, t().textMuted(), false);

		Draw.begin(g);
		widgets.slider(g, slider, middle - 1, SLIDER, volume, share -> {
			turned = entry.id;
			volumes.set(entry.id, Math.round((float) share * STEPS) / STEPS);
		});
		Draw.end(g);
		Draw.textRightScaled(g, Math.round(volume * 100) + "%", x2, middle - 3, 0.8f, volume < 1 ? t().text() : t().textMuted());
	}

	private static String shortId(Identifier sound) {
		return sound.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? sound.getPath() : sound.toString();
	}

	// ------------------------------------------------------------------ listening

	private boolean plays(Identifier sound) {
		return playing != null && playing.getIdentifier().equals(sound) && minecraft.getSoundManager().isActive(playing);
	}

	private void play(Identifier sound) {
		playing = new SimpleSoundInstance(sound, volumes.sourceOf(sound), 1, 1, SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
		minecraft.getSoundManager().play(playing);
	}

	private void stop() {
		if (playing != null) minecraft.getSoundManager().stop(playing);
		playing = null;
	}

	@Override
	public void removed() {
		stop();
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
		if (!scroller.press(click.x(), click.y())) hits.click(click.x(), click.y(), click.button());
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (scroller.held()) scroller.drag(click.y());
		else if (hits.dragging != null) hits.dragging.drag(click.x(), click.y());
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		scroller.release();
		hits.dragging = null;
		if (turned != null && !plays(turned)) {
			stop();
			play(turned);
		}
		turned = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sideways, double amount) {
		scroller.by(-amount * ROW * 2);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		if (key.key() == held) return true;
		held = Bind.NONE;
		switch (key.key()) {
			case GLFW.GLFW_KEY_ESCAPE -> {
				if (query.value.isEmpty()) onClose();
				else {
					query.set("");
					filter();
				}
			}
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
			}
			case GLFW.GLFW_KEY_UP -> scroller.by(-ROW);
			case GLFW.GLFW_KEY_DOWN -> scroller.by(ROW);
			case GLFW.GLFW_KEY_PAGE_UP -> scroller.by(-rows * ROW);
			case GLFW.GLFW_KEY_PAGE_DOWN -> scroller.by(rows * ROW);
			default -> query.keyPressed(key);
		}
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent key) {
		if (key.key() == held) held = Bind.NONE;
		return super.keyReleased(key);
	}

	@Override
	public boolean charTyped(CharacterEvent typed) {
		return held != Bind.NONE || query.charTyped(typed);
	}

	@Override
	public void onClose() {
		minecraft.setScreen(from);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
