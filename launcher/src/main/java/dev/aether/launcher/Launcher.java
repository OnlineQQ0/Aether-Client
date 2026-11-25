package dev.aether.launcher;

import dev.aether.launcher.Ui.Btn;
import dev.aether.launcher.Ui.Kind;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Aether Launcher: keeps the game in its own folder, builds the "Aether Client" version there (Fabric, the client,
 * mods, settings), manages mods and resource packs, and starts the game itself (see Game). Signing in to Microsoft happens in the game.
 */
public final class Launcher extends JFrame {
	record Ver(String mc, String loader) {
	}

	/** A place in the launcher, for back/forward: a tab, optionally a project page or one mod's version list on it. */
	record Nav(int tab, String project, Installer.Mod versionsOf) {
	}

	/** Versions the client is built for. A new port = a new line here and its jar in /client. */
	static final List<Ver> VERSIONS = List.of(new Ver("1.21.11", "0.20.1"));
	static final int W = 1100, H = 640, SIDE = 232, TOP = 64, PW = W - SIDE, PH = H - TOP, LIST_W = PW - 48 - 14;
	private static final int PLAY = 0, MODS = 1, CATALOG = 2, PACKS = 3, CONSOLE = 4, SETTINGS = 5, SHADERS = 6, WORLDS = 7, SHOTS = 8;

	private final Ver ver = VERSIONS.get(0);
	private final Installer installer = new Installer(ver.mc(), ver.loader());
	private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "aether-io");
		t.setDaemon(true);
		return t;
	});
	private final Properties prefs = new Properties();

	{
		// before the pages are built: they show what is remembered
		try (InputStream in = Files.newInputStream(Installer.home().resolve("launcher.properties"))) {
			prefs.load(in);
		} catch (Exception ignored) {
		}
	}
	private final List<String> sources = new ArrayList<>();
	private final Game game = new Game(ver.mc(), ver.loader(), Installer.home(), installer.game());
	/** The games started from here, by profile ("" is the main one). Several can run at once. */
	private final Map<String, Process> runs = new java.util.concurrent.ConcurrentHashMap<>();

	{
		String last = prefs.getProperty("profile", "");
		if (!last.isEmpty() && Installer.profiles().contains(last)) {
			installer.profile = last;
			game.dir(installer.game());
		}
	}

	private boolean playing(String profile) {
		Process p = runs.get(profile);
		return p != null && p.isAlive();
	}

	/** Whether the profile being shown has its game running. */
	private boolean playing() {
		return playing(installer.profile);
	}

	private long playingCount() {
		return runs.values().stream().filter(Process::isAlive).count();
	}

	/** A setting kept apart for every profile: the main one uses the plain name. */
	private static String key(String name, String profile) {
		return profile.isEmpty() ? name : name + "@" + profile;
	}

	private String pref(String name, String profile, String fallback) {
		return prefs.getProperty(key(name, profile), profile.isEmpty() ? fallback : prefs.getProperty(name, fallback));
	}

	/** "Name", or "Name · Profile" for a profile other than the main one. */
	private String titled(String name) {
		return installer.profile.isEmpty() ? name : name + "  ·  " + installer.profile;
	}

	private static String profileName(String profile) {
		return profile.isEmpty() ? "Основной" : profile;
	}
	private final List<Nav> history = new ArrayList<>();
	private final List<Btn> actions = new ArrayList<>();
	private int at = -1, source = -1;
	private String status = "";
	private Color statusColor = Ui.MUTED;
	private boolean busy;
	private final BufferedImage backdrop = backdrop();

	private final JPanel root = new Root();
	private final PlayPage playPage = new PlayPage();
	private final ModsPage modsPage = new ModsPage();
	private final CatalogPage catalogPage = new CatalogPage();
	private final PacksPage packsPage = new PacksPage();
	private final SettingsPage setPage = new SettingsPage();
	private final ConsolePage consolePage = new ConsolePage();
	private static Launcher instance;
	private final DetailPage detailPage = new DetailPage();
	private final ShadersPage shadersPage = new ShadersPage();
	private final WorldsPage worldsPage = new WorldsPage();
	private final ShotsPage shotsPage = new ShotsPage();
	private final Btn[] tabs = new Btn[9];

	private Launcher() {
		super("Aether Launcher");
		setUndecorated(true);
		setBackground(new Color(0, 0, 0, 0));
		setSize(W, H);
		setLocationRelativeTo(null);
		setDefaultCloseOperation(EXIT_ON_CLOSE);
		try {
			setIconImage(ImageIO.read(Launcher.class.getResource("/icon.png")));
		} catch (Exception ignored) {
		}
		root.setLayout(null);
		root.setOpaque(false);
		setContentPane(root);

		Btn close = new Btn("✕", Kind.ICON, () -> System.exit(0)), min = new Btn("—", Kind.ICON, () -> setState(ICONIFIED));
		close.setBounds(W - 44, 14, 30, 26);
		min.setBounds(W - 78, 14, 30, 26);
		String[] names = {"Играть", "Моды", "Каталог", "Ресурспаки", "Консоль", "Параметры", "Шейдеры", "Миры", "Скриншоты"};
		// as wide as the words need: nine tabs share the strip up to the window buttons
		java.awt.FontMetrics tabFont = getFontMetrics(Ui.bold(13f));
		int x = SIDE + 14;
		for (int i = 0; i < tabs.length; i++) {
			int tab = i, w = tabFont.stringWidth(names[i]) + 17;
			tabs[i] = new Btn(names[i], Kind.TAB, () -> go(new Nav(tab, null, null)));
			tabs[i].setBounds(x, 18, w, 30);
			x += w + 2;
			root.add(tabs[i]);
		}
		for (JComponent c : new JComponent[]{close, min, playPage, modsPage, catalogPage, packsPage, consolePage, setPage, detailPage, shadersPage, worldsPage, shotsPage}) root.add(c);
		fade.setBounds(SIDE, TOP, PW, PH);
		fade.setVisible(false);
		root.add(fade, 0);
		for (JComponent page : new JComponent[]{playPage, modsPage, catalogPage, packsPage, consolePage, setPage, detailPage, shadersPage, worldsPage, shotsPage}) page.setBounds(SIDE, TOP, PW, PH);
		instance = this;

		MouseAdapter drag = new MouseAdapter() {
			private Point from;

			@Override
			public void mousePressed(MouseEvent e) {
				from = e.getY() < TOP ? e.getPoint() : null;
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (from != null) setLocation(e.getXOnScreen() - from.x, e.getYOnScreen() - from.y);
			}
		};
		root.addMouseListener(drag);
		root.addMouseMotionListener(drag);
		// back / forward like in a browser: the mouse's side buttons, or Alt + arrows
		Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
			if (e instanceof MouseEvent m && m.getID() == MouseEvent.MOUSE_PRESSED && (m.getButton() == 4 || m.getButton() == 5)) {
				if (m.getButton() == 4) back();
				else forward();
				m.consume();
			}
		}, AWTEvent.MOUSE_EVENT_MASK);
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
			if (e.getID() != KeyEvent.KEY_PRESSED || !e.isAltDown()) return false;
			if (e.getKeyCode() == KeyEvent.VK_LEFT) back();
			else if (e.getKeyCode() == KeyEvent.VK_RIGHT) forward();
			else return false;
			return true;
		});

		sources.addAll(Prism.instances());
		source = sources.indexOf(ver.mc()); // an instance named like the version is the likeliest one to carry over
		if (source < 0 && !sources.isEmpty()) source = 0;
		go(new Nav(PLAY, null, null));
	}

	private Btn locked(Btn b) {
		actions.add(b);
		return b;
	}

	// ---- state

	private void say(String text, Color color) {
		SwingUtilities.invokeLater(() -> {
			status = text;
			statusColor = color;
			if (!text.isEmpty() && color != Ui.MUTED) consolePage.note(text);
			root.repaint();
		});
	}

	interface Task {
		void run() throws Exception;
	}

	/** A user action that changes things: one at a time, buttons locked meanwhile. */
	private void run(Task task) {
		if (busy) return;
		busy = true;
		refresh();
		io.submit(() -> {
			try {
				task.run();
			} catch (Exception e) {
				fail("Не получилось", e);
			}
			SwingUtilities.invokeLater(() -> {
				busy = false;
				refresh();
			});
		});
	}

	/** Loading something to show: doesn't lock the buttons. */
	private void load(Task task) {
		io.submit(() -> {
			try {
				task.run();
			} catch (Exception e) {
				fail("Не удалось загрузить", e);
			}
		});
	}

	/** A short message in the status line; the full error goes to the console tab and to launcher.log. */
	private void fail(String what, Throwable e) {
		say(what + ": " + (e.getMessage() == null ? e.toString() : e.getMessage()) + ". Подробности на вкладке «Консоль»", Ui.BAD);
		record(e);
		SwingUtilities.invokeLater(() -> consolePage.trace(e));
	}

	/** One line in launcher.log. */
	private static void note(String text) {
		try {
			Files.createDirectories(Installer.home());
			Files.writeString(Installer.home().resolve("launcher.log"), java.time.LocalDateTime.now().withNano(0) + " " + text + System.lineSeparator(),
					java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (Exception ignored) {
		}
	}

	private static void record(Throwable e) {
		try {
			Files.createDirectories(Installer.home());
			java.io.StringWriter text = new java.io.StringWriter();
			e.printStackTrace(new java.io.PrintWriter(text));
			Files.writeString(Installer.home().resolve("launcher.log"), java.time.LocalDateTime.now().withNano(0) + " " + text + System.lineSeparator(),
					java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (Exception ignored) {
		}
	}

	private boolean ready() {
		return installer.installed();
	}

	private void storePrefs() {
		try {
			Files.createDirectories(Installer.home());
			try (OutputStream out = Files.newOutputStream(Installer.home().resolve("launcher.properties"))) {
				prefs.store(out, "Aether Launcher");
			}
		} catch (Exception e) {
			fail("Не удалось сохранить настройки лаунчера", e);
		}
	}

	private void refresh() {
		boolean installed = ready();
		Btn main = playPage.main;
		if (!installed) main.set("Установить", this::install);
		else main.set("Играть", this::play);
		playPage.sourceBtn.text = "Перенести моды и настройки из Prism:  " + (source < 0 ? "не переносить" : "«" + sources.get(source) + "»");
		playPage.sourceBtn.setVisible(!installed && !sources.isEmpty());
		playPage.nick.setVisible(installed);
		playPage.boost.setVisible(installed);
		playPage.folder.setVisible(installed);
		playPage.profiles(installed);
		for (int i = 1; i < tabs.length; i++) tabs[i].setEnabled(installed);
		actions.removeIf(b -> SwingUtilities.getWindowAncestor(b) == null); // buttons of rows that are gone
		for (Btn b : actions) b.setEnabled(!busy);
		root.repaint();
	}

	// ---- navigation

	private void go(Nav n) {
		if (at >= 0 && n.equals(history.get(at))) return;
		while (history.size() > at + 1) history.remove(history.size() - 1);
		history.add(n);
		at = history.size() - 1;
		show(n);
	}

	private void back() {
		if (at > 0) show(history.get(--at));
	}

	private void forward() {
		if (at < history.size() - 1) show(history.get(++at));
	}

	private JComponent[] pages() {
		return new JComponent[]{playPage, modsPage, catalogPage, packsPage, consolePage, setPage, detailPage, shadersPage, worldsPage, shotsPage};
	}

	private JComponent shownPage() {
		for (JComponent p : pages()) if (p.isVisible()) return p;
		return null;
	}

	private void show(Nav n) {
		JComponent before = fade.isVisible() ? fade.target : shownPage();
		int fromTab = shownTab;
		boolean detail = n.project() != null;
		shownTab = n.tab();
		playBackdrop = !detail && n.tab() == PLAY;
		pill.moveTo(tabs[n.tab()]);
		for (int i = 0; i < tabs.length; i++) tabs[i].selected = i == n.tab();
		playPage.setVisible(!detail && n.tab() == PLAY);
		modsPage.setVisible(!detail && n.tab() == MODS);
		catalogPage.setVisible(!detail && n.tab() == CATALOG);
		packsPage.setVisible(!detail && n.tab() == PACKS);
		setPage.setVisible(!detail && n.tab() == SETTINGS);
		consolePage.setVisible(!detail && n.tab() == CONSOLE);
		shadersPage.setVisible(!detail && n.tab() == SHADERS);
		worldsPage.setVisible(!detail && n.tab() == WORLDS);
		shotsPage.setVisible(!detail && n.tab() == SHOTS);
		detailPage.setVisible(detail);
		if (!detail && n.tab() == PLAY && ready()) updateSignInHint();
		if (detail) detailPage.open(n.project());
		else if (n.tab() == MODS && n.versionsOf() != null) modsPage.showVersions(n.versionsOf());
		else if (n.tab() == MODS) modsPage.showInstalled();
		else if (n.tab() == CATALOG) catalogPage.open();
		else if (n.tab() == PACKS) packsPage.reload();
		else if (n.tab() == SHADERS) shadersPage.reload();
		else if (n.tab() == WORLDS) worldsPage.reload();
		else if (n.tab() == SHOTS) shotsPage.reload();
		else if (n.tab() == SETTINGS) setPage.read();
		refresh();
		JComponent after = shownPage();
		if (before != null && after != null && before != after && isShowing()) fade.play(before, after, n.tab() == fromTab ? (detail ? 1 : -1) : n.tab() > fromTab ? 1 : -1);
	}

	private int shownTab = PLAY;
	private boolean playBackdrop = true;
	private final Fade fade = new Fade();
	private final Pill pill = new Pill();

	/**
	 * The change of page: the old one fades out drifting aside while the new one fades in from the other side. Both
	 * are pictures of the pages, so the live new page waits underneath, hidden, for the few frames it takes.
	 */
	private final class Fade extends JComponent {
		private static final int MS = 300;
		private static final float DRIFT = 14;
		private BufferedImage from, to;
		private JComponent target;
		private int dir;
		private long start;
		private final Timer timer = new Timer(8, e -> step());

		void play(JComponent old, JComponent now, int dir) {
			timer.stop();
			if (target != null) target.setVisible(true);
			from = snap(old);
			now.validate();
			to = snap(now);
			now.setVisible(false);
			target = now;
			this.dir = dir;
			// the clock starts on the first frame shown: the time spent taking the pictures must not eat the start
			start = 0;
			setVisible(true);
			timer.start();
		}

		private void step() {
			if (start != 0 && progress() >= 1) {
				timer.stop();
				setVisible(false);
				target.setVisible(true);
				target = null;
				from = to = null;
				root.repaint(SIDE, 0, PW, H);
				return;
			}
			root.repaint(SIDE, 0, PW, H);
		}

		private float progress() {
			return start == 0 ? 0 : Math.min(1, (System.nanoTime() - start) / 1e6f / MS);
		}

		private static BufferedImage snap(JComponent c) {
			// premultiplied: blending it every frame is cheaper
			BufferedImage img = new BufferedImage(PW, PH, BufferedImage.TYPE_INT_ARGB_PRE);
			Graphics2D g = img.createGraphics();
			c.paint(g);
			g.dispose();
			return img;
		}

		@Override
		protected void paintComponent(Graphics g0) {
			if (from == null) return;
			if (start == 0) start = System.nanoTime();
			float p = progress();
			Graphics2D g = (Graphics2D) g0.create();
			// both start on the first frame so the click answers at once; the old page is gone within the first third,
			// before the new one is bright enough for the two to show through each other
			float out = Ease.out(Math.min(1, p * 3)), in = Ease.out(p), move = in;
			// whole pixels: a fractional move is smoothed in software and costs more than the frame has; over 14 pixels
			// in 300 ms the steps don't show
			if (out < 1) {
				g.setComposite(java.awt.AlphaComposite.SrcOver.derive(1 - out));
				g.drawImage(from, Math.round(-dir * DRIFT * 0.5f * move), 0, null);
			}
			if (in > 0) {
				g.setComposite(java.awt.AlphaComposite.SrcOver.derive(in));
				g.drawImage(to, Math.round(dir * DRIFT * (1 - move)), 0, null);
			}
			g.dispose();
		}
	}

	/** Easing curves shared by the window's animations; always within 0..1, since window opacity rejects anything outside. */
	static final class Ease {
		/** Slow in, slow out. */
		static float smooth(float t) {
			return clamp(t * t * t * (t * (t * 6 - 15) + 10));
		}

		/** Fast start, soft landing. */
		static float out(float t) {
			float u = 1 - t;
			return clamp(1 - u * u * u * u);
		}

		// float rounding near the ends lands a hair outside, e.g. 1.0000001
		private static float clamp(float v) {
			return Math.max(0f, Math.min(1f, v));
		}
	}

	/** The light behind the chosen tab: it slides to the next one instead of jumping. */
	private final class Pill {
		private static final int MS = 280;
		private float x = -1, w, fx, fw, tx, tw;
		private long start;
		private final Timer timer = new Timer(8, e -> step());

		void moveTo(Btn tab) {
			if (x < 0 || !isShowing()) {
				x = tx = tab.getX();
				w = tw = tab.getWidth();
				root.repaint(SIDE, 10, PW, 46);
				return;
			}
			// from wherever it is now, even mid-slide
			fx = x;
			fw = w;
			tx = tab.getX();
			tw = tab.getWidth();
			start = System.nanoTime();
			timer.start();
		}

		private void step() {
			float p = Math.min(1, (System.nanoTime() - start) / 1e6f / MS), e = Ease.smooth(p);
			x = fx + (tx - fx) * e;
			w = fw + (tw - fw) * e;
			if (p >= 1) timer.stop();
			root.repaint(SIDE, 10, PW, 46);
		}

		void paint(Graphics2D g) {
			if (x < 0) return;
			g.setColor(Ui.alpha(Color.WHITE, 30));
			g.fill(new RoundRectangle2D.Float(x, 18, w, 30, 30, 30));
		}
	}

	// ---- actions

	private void nextSource() {
		source = source + 1 >= sources.size() ? -1 : source + 1;
		refresh();
	}

	private void install() {
		String from = source < 0 ? null : sources.get(source);
		run(() -> {
			installer.install(from, s -> say(s, Ui.MUTED));
			game.prepare(s -> say(s, Ui.MUTED));
			say("Версия установлена в " + installer.game(), Ui.OK);
		});
	}

	private void play() {
		play(null);
	}

	/** What a profile starts with: its own nickname, memory and window, the rest shared. */
	private Game.Options options(String profile, String world) {
		return new Game.Options(pref("nick", profile, "Player"), Long.parseLong(pref("memory", profile, String.valueOf(Installer.defaultMemoryMb()))),
				prefs.getProperty("jvmArgs", Installer.DEFAULT_JVM), pref("winW", profile, ""), pref("winH", profile, ""),
				"true".equals(pref("fullscreen", profile, "false")), "true".equals(prefs.getProperty("priority", "true")), profileFile(), world);
	}

	/** Starts one profile's game. Runs on the worker thread. */
	private Process launch(String profile, Game.Ready ready, String world, boolean keepOutput) throws Exception {
		Installer in = new Installer(ver.mc(), ver.loader());
		in.profile = profile;
		in.syncClient();
		Game.Options o = options(profile, world);
		long used = o.memoryMb();
		for (var e : runs.entrySet()) if (e.getValue().isAlive()) used += Long.parseLong(pref("memory", e.getKey(), "2048"));
		if (used > Installer.totalMemoryMb() - 2048) say("Играм вместе отдано " + used + " МБ из " + Installer.totalMemoryMb() + ": может не хватить памяти", Ui.BAD);
		Game g = new Game(ver.mc(), ver.loader(), Installer.home(), in.game());
		Process p = g.start(ready, o, keepOutput);
		runs.put(profile, p);
		stopping.remove(profile);
		p.onExit().thenAccept(done -> {
			SwingUtilities.invokeLater(this::refresh);
			guard(profile, done.exitValue());
		});
		return p;
	}

	/** Games closed from here on purpose: the guard leaves those alone. */
	private final Set<String> stopping = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** When the guard last restarted each profile, to give up on one that keeps falling. */
	private final Map<String, List<Long>> restarts = new java.util.concurrent.ConcurrentHashMap<>();

	private boolean guarded(String profile) {
		return "true".equals(prefs.getProperty(key("guard", profile), "false"));
	}

	/**
	 * The guard: a game that ended by itself with an error is started again after a short pause. A game closed
	 * normally (from the game's menu, or with "Close game") stays closed. Five restarts within 15 minutes and it
	 * gives up, so a profile that breaks at start doesn't loop for ever.
	 */
	private void guard(String profile, int code) {
		if (stopping.remove(profile) || code == 0 || !guarded(profile)) return;
		long now = System.currentTimeMillis();
		List<Long> times = restarts.computeIfAbsent(profile, k -> new java.util.concurrent.CopyOnWriteArrayList<>());
		times.removeIf(t -> now - t > 15 * 60_000);
		if (times.size() >= 5) {
			say("Сторож: «" + profileName(profile) + "» вылетел 5 раз за 15 минут, больше не перезапускаю. Загляни в консоль", Ui.BAD);
			return;
		}
		times.add(now);
		say("Сторож: «" + profileName(profile) + "» вылетел (код " + code + "), перезапуск через 10 секунд", Ui.BAD);
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(10_000);
				if (playing(profile)) return;
				Process p = launch(profile, game.prepare(s -> {
				}), null, profile.equals(installer.profile));
				if (profile.equals(installer.profile)) SwingUtilities.invokeLater(() -> consolePage.attach(p));
				say("Сторож перезапустил «" + profileName(profile) + "»", Ui.OK);
			} catch (Exception e) {
				fail("Сторож не смог перезапустить «" + profileName(profile) + "»", e);
			}
		}, "aether-guard");
		t.setDaemon(true);
		t.start();
	}

	private final DiscordIpc discord = new DiscordIpc().log(s -> note("Discord: " + s));
	private final long openedAt = System.currentTimeMillis() / 1000;

	/**
	 * The launcher's Discord status, every few seconds from a background thread. While a game runs the launcher steps
	 * aside: the client shows where the player is.
	 */
	private void discordLoop() {
		var worker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "aether-discord");
			t.setDaemon(true);
			return t;
		});
		worker.scheduleWithFixedDelay(() -> {
			try {
				boolean on = !"false".equals(prefs.getProperty("discord", "true"));
				if (!on || playingCount() > 0) discord.show(null);
				else discord.show(new DiscordIpc.Activity("Aether Launcher", "Профиль: " + profileName(installer.profile), openedAt, "Aether Client"));
			} catch (Exception ignored) {
			}
		}, 2, 5, java.util.concurrent.TimeUnit.SECONDS);
	}

	/** Profiles marked to start with the launcher, one after another. */
	private void autostart() {
		List<String> all = new ArrayList<>();
		all.add("");
		all.addAll(Installer.profiles());
		List<String> marked = all.stream().filter(p -> "true".equals(prefs.getProperty(key("autostart", p), "false"))).toList();
		if (marked.isEmpty()) return;
		run(() -> {
			Game.Ready ready = game.prepare(s -> say(s, Ui.MUTED));
			int started = 0;
			for (String p : marked) {
				if (playing(p)) continue;
				if (started > 0) Thread.sleep(8000);
				say("Автозапуск: " + profileName(p), Ui.MUTED);
				launch(p, ready, null, false);
				started++;
			}
			say("Автозапуск: запущено игр " + started, Ui.OK);
		});
	}

	private void play(String world) {
		String nick = playPage.nick.getText().trim(), profile = installer.profile;
		if (!nick.matches("[A-Za-z0-9_]{3,16}")) {
			say("Ник: от 3 до 16 латинских букв, цифр или знаков _", Ui.BAD);
			return;
		}
		if (playing()) {
			say("Игра этого профиля уже запущена", Ui.MUTED);
			return;
		}
		prefs.setProperty(key("nick", profile), nick);
		storePrefs();
		boolean close = "true".equals(prefs.getProperty("closeAfterLaunch", "false"));
		run(() -> {
			Game.Ready ready = game.prepare(s -> say(s, Ui.MUTED));
			Process p = launch(profile, ready, world, !close);
			say("Игра запускается: " + profileName(profile), Ui.OK);
			if (close) {
				Thread.sleep(1500);
				System.exit(0);
			}
			SwingUtilities.invokeLater(() -> consolePage.attach(p));
		});
	}

	/** Starts every profile that isn't running yet, one after another. */
	private void playAll() {
		prefs.setProperty(key("nick", installer.profile), playPage.nick.getText().trim());
		storePrefs();
		List<String> all = new ArrayList<>();
		all.add("");
		all.addAll(Installer.profiles());
		Set<String> nicks = new java.util.HashSet<>();
		for (String p : all) {
			String nick = pref("nick", p, "Player");
			if (!nick.matches("[A-Za-z0-9_]{3,16}") || !nicks.add(nick.toLowerCase())) {
				say("У профиля «" + profileName(p) + "» ник «" + nick + "» не подходит или повторяется. Выбери профиль и поправь ник", Ui.BAD);
				return;
			}
		}
		run(() -> {
			Game.Ready ready = game.prepare(s -> say(s, Ui.MUTED));
			int started = 0;
			for (String p : all) {
				if (playing(p)) continue;
				// one at a time: several games loading together starve each other
				if (started > 0) Thread.sleep(8000);
				say("Запускаю: " + profileName(p), Ui.MUTED);
				Process process = launch(p, ready, null, p.equals(installer.profile));
				if (p.equals(installer.profile)) SwingUtilities.invokeLater(() -> consolePage.attach(process));
				started++;
			}
			say(started == 0 ? "Все профили уже запущены" : "Запущено игр: " + started, Ui.OK);
		});
	}

	private void stopGame() {
		Process p = runs.get(installer.profile);
		if (p == null || !p.isAlive()) {
			say("Игра этого профиля не запущена", Ui.MUTED);
			return;
		}
		stopping.add(installer.profile);
		p.destroy();
		say("Закрываю игру: " + profileName(installer.profile), Ui.MUTED);
	}

	private void switchProfile(String profile) {
		if (busy || profile.equals(installer.profile)) return;
		prefs.setProperty(key("nick", installer.profile), playPage.nick.getText().trim());
		installer.profile = profile;
		game.dir(installer.game());
		prefs.setProperty("profile", profile);
		storePrefs();
		playPage.nick.setText(pref("nick", profile, "Player"));
		catalogPage.have = null;
		catalogPage.shown = null;
		say("Профиль: " + profileName(profile) + ". Моды, паки и параметры на вкладках теперь его", Ui.MUTED);
		refresh();
	}

	private void newProfile(boolean light) {
		List<String> have = Installer.profiles();
		int n = 1;
		while (have.contains((light ? "Твинк " : "Профиль ") + n)) n++;
		String name = (light ? "Твинк " : "Профиль ") + n, baseNick = playPage.nick.getText().trim();
		int number = have.size() + 2;
		run(() -> {
			installer.createProfile(name, light, s -> say(s, Ui.MUTED));
			String nick = baseNick.length() > 13 ? baseNick.substring(0, 13) : baseNick;
			prefs.setProperty(key("nick", name), nick + "_" + number);
			if (light) {
				prefs.setProperty(key("memory", name), "1536");
				prefs.setProperty(key("winW", name), "854");
				prefs.setProperty(key("winH", name), "480");
			}
			prefs.setProperty(key("fullscreen", name), "false");
			storePrefs();
			say("Создан профиль «" + name + "»" + (light ? ": только клиент и моды на скорость, мало памяти, окно 854×480" : ": копия модов и настроек") + ". Выбери его и проверь ник", Ui.OK);
		});
	}

	private void renameProfile(String to) {
		String from = installer.profile;
		to = to.trim();
		if (from.isEmpty()) {
			say("Основной профиль переименовать нельзя", Ui.MUTED);
			return;
		}
		if (to.isEmpty() || to.matches(".*[\\\\/:*?\"<>|].*") || to.equals("Основной") || Installer.profiles().contains(to)) {
			say("Имя пустое, занято или с символами, которых не бывает в именах папок", Ui.BAD);
			return;
		}
		if (playing()) {
			say("Сначала закрой игру этого профиля", Ui.BAD);
			return;
		}
		try {
			Installer.renameProfile(from, to);
		} catch (Exception e) {
			fail("Не удалось переименовать профиль", e);
			return;
		}
		// its own settings follow it
		for (String k : List.copyOf(prefs.stringPropertyNames())) {
			if (k.endsWith("@" + from)) prefs.setProperty(k.substring(0, k.length() - from.length()) + to, prefs.getProperty(k));
			if (k.endsWith("@" + from)) prefs.remove(k);
		}
		installer.profile = to;
		game.dir(installer.game());
		prefs.setProperty("profile", to);
		storePrefs();
		say("Профиль «" + from + "» теперь называется «" + to + "»", Ui.OK);
		refresh();
	}

	/** The profile's own launcher settings that travel with it in a profile file. */
	private static final String[] TRAVEL = {"memory", "winW", "winH", "fullscreen"};

	private void exportProfile() {
		String name = profileName(installer.profile);
		FileDialog dialog = new FileDialog(this, "Сохранить профиль в файл", FileDialog.SAVE);
		dialog.setFile(name + ProfileFile.SUFFIX);
		dialog.setVisible(true);
		if (dialog.getFile() == null) return;
		String file = dialog.getFile().endsWith(".zip") ? dialog.getFile() : dialog.getFile() + ProfileFile.SUFFIX;
		Path target = Path.of(dialog.getDirectory(), file);
		Map<String, String> settings = new java.util.LinkedHashMap<>();
		for (String k : TRAVEL) settings.put(k, pref(k, installer.profile, ""));
		run(() -> {
			ProfileFile.export(installer, name, settings, target, s -> say(s, Ui.MUTED));
			say("Профиль «" + name + "» сохранён в " + target + " (" + (Files.size(target) >> 20) + " МБ). Миры в файл не входят", Ui.OK);
		});
	}

	private void importProfile() {
		FileDialog dialog = new FileDialog(this, "Файл профиля Aether", FileDialog.LOAD);
		dialog.setFile("*.zip");
		dialog.setVisible(true);
		if (dialog.getFile() == null) return;
		Path source = Path.of(dialog.getDirectory(), dialog.getFile());
		String baseNick = playPage.nick.getText().trim();
		run(() -> {
			ProfileFile.Imported got = ProfileFile.importFrom(source, Installer.profiles(), s -> say(s, Ui.MUTED));
			got.settings().forEach((k, v) -> {
				if (List.of(TRAVEL).contains(k) && !v.isEmpty()) prefs.setProperty(key(k, got.name()), v);
			});
			String nick = baseNick.length() > 13 ? baseNick.substring(0, 13) : baseNick;
			prefs.setProperty(key("nick", got.name()), nick + "_" + (Installer.profiles().size() + 1));
			storePrefs();
			if (got.unknown() + got.refused() == 0) say("Профиль «" + got.name() + "» добавлен из файла. Выбери его и проверь ник", Ui.OK);
			else say("Профиль «" + got.name() + "» добавлен. Не с Modrinth: " + (got.unknown() + got.refused())
					+ (got.unknown() > 0 ? ", выключены на вкладке «Моды»" : ", не скачаны"), Ui.BAD);
		});
	}

	private void removeProfile() {
		String profile = installer.profile;
		if (profile.isEmpty()) {
			say("Основной профиль убрать нельзя", Ui.MUTED);
			return;
		}
		if (playing()) {
			say("Сначала закрой игру этого профиля", Ui.BAD);
			return;
		}
		switchProfile("");
		run(() -> {
			Installer.removeProfile(profile);
			say("Профиль «" + profile + "» убран. Его папка лежит в AetherLauncher\\instances-removed", Ui.OK);
		});
	}

	/** One recording per request: the switch in the settings turns itself off once it has been used. */
	private Path profileFile() {
		if (!"true".equals(prefs.getProperty("profileNext", "false"))) return null;
		prefs.setProperty("profileNext", "false");
		storePrefs();
		try {
			Path dir = Installer.home().resolve("profiles");
			Files.createDirectories(dir);
			Path file = dir.resolve("profile-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")) + ".jfr");
			say("Идёт запись профиля. Поиграй 5–10 минут и закрой игру как обычно", Ui.OK);
			lastProfile = file;
			return file;
		} catch (Exception e) {
			fail("Не удалось подготовить запись профиля", e);
			return null;
		}
	}

	private Path lastProfile;

	/** Puts a shortcut to the launcher on the desktop. */
	private void shortcut() {
		try {
			Path exe = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent().getParent().resolve("Aether Launcher.exe");
			if (!Files.isRegularFile(exe)) {
				say("Ярлык делается из установленного лаунчера (Aether Launcher.exe), а этот запущен иначе", Ui.BAD);
				return;
			}
			String script = "$s = (New-Object -ComObject WScript.Shell).CreateShortcut([Environment]::GetFolderPath('Desktop') + '\\Aether Launcher.lnk'); "
					+ "$s.TargetPath = '" + exe.toString().replace("'", "''") + "'; $s.WorkingDirectory = '" + exe.getParent().toString().replace("'", "''") + "'; $s.Save()";
			Process p = new ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script).redirectErrorStream(true).start();
			load(() -> {
				int code = p.waitFor();
				say(code == 0 ? "Ярлык «Aether Launcher» лежит на рабочем столе" : "Не удалось создать ярлык", code == 0 ? Ui.OK : Ui.BAD);
			});
		} catch (Exception e) {
			fail("Не удалось создать ярлык", e);
		}
	}

	// ---- when the game ends: did it end well

	/** What went wrong with the game, in plain words, and what can be done about it. */
	record Problem(String title, String detail, Installer.Mod suspect, Path file) {
	}

	private void ended(int code, long startedAt, String output) {
		Path crash = null;
		try {
			for (Path dir : new Path[]{installer.game().resolve("crash-reports"), installer.game()}) {
				if (!Files.isDirectory(dir)) continue;
				try (var s = Files.list(dir)) {
					for (Path f : s.toList()) {
						String n = f.getFileName().toString();
						if (!(n.startsWith("crash-") || n.startsWith("hs_err_pid")) || !Files.isRegularFile(f)) continue;
						long t = Files.getLastModifiedTime(f).toMillis();
						if (t >= startedAt && (crash == null || t > Files.getLastModifiedTime(crash).toMillis())) crash = f;
					}
				}
			}
		} catch (Exception e) {
			record(e);
		}
		if (lastProfile != null && Files.isRegularFile(lastProfile)) {
			consolePage.note("Профиль записан: " + lastProfile);
			lastProfile = null;
			if (code == 0 && crash == null) {
				say("Профиль записан в папку profiles", Ui.OK);
				return;
			}
		}
		if (code == 0 && crash == null) {
			say("Игра закрыта", Ui.MUTED);
			return;
		}
		consolePage.problem(analyze(output, crash, installer.game().resolve("logs").resolve("latest.log"), code));
	}

	/** Turns a log and a crash report into a readable cause. Known causes first, then the general case. */
	private Problem analyze(String log, Path crash, Path logFile, int code) {
		String report = "";
		try {
			if (crash != null) report = Files.readString(crash);
		} catch (Exception ignored) {
		}
		String all = log + "\n" + report;
		List<Installer.Mod> mods = installer.list();
		Installer.Mod suspect = null;
		Matcher m = Pattern.compile("Mixin apply for mod (\\S+) failed|from mod (\\S+?)[ ,)\\]]|provided by '(\\S+?)'").matcher(all);
		while (m.find() && suspect == null) {
			String id = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
			for (Installer.Mod mod : mods) {
				if (id.equals(mod.id()) && !mod.isAether()) suspect = mod;
			}
		}
		// nothing named: the mod that was added or changed last is the usual culprit
		Installer.Mod newest = null;
		try {
			for (Installer.Mod mod : mods) {
				if (mod.isAether() || !mod.enabled()) continue;
				if (newest == null || Files.getLastModifiedTime(mod.file()).compareTo(Files.getLastModifiedTime(newest.file())) > 0) newest = mod;
			}
			if (newest != null && Files.getLastModifiedTime(newest.file()).toMillis() < System.currentTimeMillis() - 24 * 3600_000L) newest = null;
		} catch (Exception ignored) {
		}
		String recent = newest == null ? "" : " Последним менялся мод «" + newest.name() + "».";
		Path file = crash != null ? crash : logFile;

		if (all.contains("Incompatible mods found") || all.contains("Mod resolution failed") || all.contains("Incompatible mod set")) {
			StringBuilder lines = new StringBuilder();
			Matcher l = Pattern.compile("(?m)^\\s+- (.+)$").matcher(log.substring(Math.max(0, log.lastIndexOf("ncompatible mod"))));
			for (int i = 0; i < 3 && l.find(); i++) lines.append(l.group(1).trim()).append("  ");
			return new Problem("Моды не подходят друг к другу или к версии игры", (lines.length() > 0 ? lines : "Подробности в консоли.") + " Нажми «Зависимости» на вкладке «Моды» или выключи лишний мод.", suspect, file);
		}
		if (all.contains("OutOfMemoryError")) {
			return new Problem("Игре не хватило памяти", "Добавь памяти на вкладке «Параметры» и запусти снова.", suspect, file);
		}
		if (crash != null) {
			Matcher d = Pattern.compile("(?m)^Description: (.+)$").matcher(report);
			Matcher ex = Pattern.compile("(?m)^([\\w.$]+(?:Exception|Error)[^\\r\\n]*)$").matcher(report);
			String what = d.find() ? d.group(1).trim() : "ошибка в Java";
			String why = ex.find() ? ex.group(1).trim() : "";
			return new Problem("Игра вылетела: " + what, why + (suspect == null ? recent : " Похоже, виноват мод «" + suspect.name() + "»."), suspect != null ? suspect : newest, file);
		}
		int at = log.lastIndexOf("/ERROR]");
		if (at >= 0) {
			int end = log.indexOf('\n', at);
			String line = log.substring(at + 8, end < 0 ? log.length() : end).trim();
			return new Problem("Игра завершилась с ошибкой", line + (suspect == null ? recent : " Похоже, виноват мод «" + suspect.name() + "»."), suspect != null ? suspect : newest, file);
		}
		return new Problem("Игра закрылась с кодом " + code, "Ошибки в выводе нет: игру закрыли принудительно или её остановила сама Java." + recent, newest, file);
	}

	private void open(Path dir) {
		try {
			Desktop.getDesktop().open(dir.toFile());
		} catch (Exception e) {
			say("Не удалось открыть папку", Ui.BAD);
		}
	}

	private void browse(String url) {
		try {
			Desktop.getDesktop().browse(URI.create(url));
		} catch (Exception e) {
			say("Открой в браузере: " + url, Ui.MUTED);
		}
	}

	private static String count(long n) {
		if (n >= 1_000_000) return String.format("%.1f млн", n / 1_000_000.0).replace(".0 ", " ");
		if (n >= 1_000) return n / 1_000 + " тыс.";
		return String.valueOf(n);
	}

	// ---- pages

	/** A scrolling list of rows over the backdrop. */
	private final class Rows {
		final JPanel list = new JPanel();
		final JScrollPane scroll;

		Rows(JPanel page, int y) {
			list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
			list.setOpaque(false);
			scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
			see(scroll);
			scroll.setBounds(28, y, PW - 48, PH - y - 44);
			page.add(scroll);
		}

		void set(List<Row> rows) {
			list.removeAll();
			add(rows);
			SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
		}

		void add(List<Row> rows) {
			for (Row r : rows) {
				list.add(r);
				list.add(Box.createVerticalStrut(6));
			}
			list.revalidate();
			list.repaint();
		}
	}

	/** A see-through scroll pane: everything is repainted on scroll instead of blitted. */
	private void see(JScrollPane scroll) {
		scroll.setBorder(null);
		scroll.setOpaque(false);
		scroll.getViewport().setOpaque(false);
		scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		scroll.getViewport().addChangeListener(e -> root.repaint());
		Ui.slim(scroll.getVerticalScrollBar());
	}

	private abstract static class Page extends JPanel {
		String title = "";

		Page() {
			setLayout(null);
			setOpaque(false);
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = Ui.aa(g0);
			g.setFont(Ui.bold(11.5f));
			g.setColor(Ui.MUTED);
			g.drawString(title, 30, 64);
		}
	}

	/** Where to sign in: the game starts not signed in, the account switcher mod does the Microsoft sign-in. */
	private String signInHint = "";

	private void updateSignInHint() {
		boolean ias = installer.list().stream().anyMatch(m -> m.enabled() && ("ias".equals(m.id()) || m.name().toLowerCase().contains("account switcher")));
		signInHint = ias ? ""
				: "Для входа в аккаунт Microsoft поставь мод In-Game Account Switcher: вкладка «Каталог», поиск «IAS»";
	}

	private final class PlayPage extends Page {
		final Btn main = locked(new Btn("", Kind.PRIMARY, null)), sourceBtn = locked(new Btn("", Kind.GLASS, Launcher.this::nextSource));
		final Btn boost = locked(new Btn("Ускорение", Kind.GLASS, () -> run(() -> {
			int added = installer.installPerformance(s -> say(s, Ui.MUTED));
			say(added == 0 ? "Все моды на производительность уже стоят" : "Добавлено модов на производительность: " + added, Ui.OK);
		})));
		final Btn folder = new Btn("Папка игры", Kind.GLASS, () -> open(installer.game()));
		final Field nick = new Field("Ник");
		final JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		final Btn menu = locked(new Btn("Профиль", Kind.GLASS, this::profileMenu));
		final Btn all = locked(new Btn("Запустить все", Kind.GLASS, Launcher.this::playAll)), stop = new Btn("Закрыть игру", Kind.GLASS, Launcher.this::stopGame);
		final Field newName = new Field("Новое имя профиля");
		final Btn renameOk = new Btn("Сохранить", Kind.PRIMARY, this::finishRename), renameCancel = new Btn("Отмена", Kind.GLASS, () -> renaming(false));
		final Ui.Toggle guard = new Ui.Toggle(false, () -> setFlag("guard")), auto = new Ui.Toggle(false, () -> setFlag("autostart"));
		private String chipsShown = "";

		/** The rarer things to do with a profile, out of sight until wanted. */
		private void profileMenu() {
			JPopupMenu m = new JPopupMenu();
			m.setBorder(BorderFactory.createLineBorder(Ui.alpha(Color.WHITE, 40)));
			m.setBackground(new Color(20, 17, 32));
			java.util.function.BiConsumer<String, Runnable> item = (text, action) -> {
				JMenuItem i = new JMenuItem(text);
				i.setFont(Ui.body(13f));
				i.setForeground(Ui.TEXT);
				i.setBackground(new Color(20, 17, 32));
				i.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 18));
				i.addActionListener(e -> action.run());
				m.add(i);
			};
			item.accept("Новый — копия этого", () -> newProfile(false));
			item.accept("Новый — лёгкий", () -> newProfile(true));
			if (!installer.profile.isEmpty()) item.accept("Переименовать", this::startRename);
			item.accept("Сохранить в файл", Launcher.this::exportProfile);
			item.accept("Добавить из файла", Launcher.this::importProfile);
			if (!installer.profile.isEmpty()) item.accept("Убрать", Launcher.this::removeProfile);
			if (busy) for (java.awt.Component c : m.getComponents()) c.setEnabled(false);
			m.show(menu, 0, menu.getHeight() + 4);
		}

		private void setFlag(String name) {
			boolean on = name.equals("guard") ? guard.on : auto.on;
			prefs.setProperty(key(name, installer.profile), String.valueOf(on));
			storePrefs();
			say(name.equals("guard") ? (on ? "Сторож включён: «" + profileName(installer.profile) + "» будет перезапускаться после вылета" : "Сторож выключен")
					: (on ? "«" + profileName(installer.profile) + "» будет запускаться вместе с лаунчером" : "Автозапуск выключен"), Ui.OK);
		}

		private void startRename() {
			if (installer.profile.isEmpty()) {
				say("Основной профиль переименовать нельзя", Ui.MUTED);
				return;
			}
			newName.setText(installer.profile);
			renaming(true);
			newName.requestFocusInWindow();
			newName.selectAll();
		}

		private void finishRename() {
			renaming(false);
			renameProfile(newName.getText());
		}

		private void renaming(boolean on) {
			newName.setVisible(on);
			renameOk.setVisible(on);
			renameCancel.setVisible(on);
			guard.setVisible(!on && ready());
			auto.setVisible(!on && ready());
			repaint();
		}

		/** The row of profiles: the chosen one is lit, a running one has a dot. */
		void profiles(boolean installed) {
			chips.setVisible(installed);
			menu.setVisible(installed);
			// shown only when there is something for them to do
			all.setVisible(installed && !Installer.profiles().isEmpty());
			stop.setVisible(installed && playing());
			if (!newName.isVisible()) renaming(false);
			guard.on = guarded(installer.profile);
			auto.on = "true".equals(prefs.getProperty(key("autostart", installer.profile), "false"));
			guard.repaint();
			auto.repaint();

			List<String> names = new ArrayList<>();
			names.add("");
			names.addAll(Installer.profiles());
			StringBuilder state = new StringBuilder(installer.profile);
			for (String p : names) state.append('|').append(p).append(playing(p));
			if (state.toString().equals(chipsShown)) return;
			chipsShown = state.toString();
			chips.removeAll();
			for (String p : names) {
				String label = (playing(p) ? "● " : "") + profileName(p);
				Btn chip = new Btn(label, Kind.TAB, () -> switchProfile(p));
				chip.selected = p.equals(installer.profile);
				chip.setPreferredSize(new Dimension(22 + getFontMetrics(Ui.bold(13f)).stringWidth(label), 30));
				chips.add(chip);
			}
			chips.revalidate();
			chips.repaint();
		}

		PlayPage() {
			chips.setOpaque(false);
			chips.setBounds(24, 30, PW - 48, 32);
			menu.setBounds(28, 70, 120, 32);
			all.setBounds(154, 70, 132, 32);
			stop.setBounds(292, 70, 124, 32);
			guard.setBounds(PW - 290, 76, 34, 20);
			auto.setBounds(PW - 160, 76, 34, 20);
			newName.setBounds(28, 112, 300, 36);
			renameOk.setBounds(336, 114, 116, 32);
			renameCancel.setBounds(458, 114, 100, 32);
			newName.addActionListener(e -> finishRename());
			guard.setToolTipText("Перезапускать игру этого профиля, если она вылетела");
			auto.setToolTipText("Запускать этот профиль вместе с лаунчером");
			for (JComponent c : new JComponent[]{chips, menu, all, stop, guard, auto, newName, renameOk, renameCancel}) add(c);
			newName.setVisible(false);
			renameOk.setVisible(false);
			renameCancel.setVisible(false);
			main.setBounds(28, PH - 104, 196, 48);
			nick.setBounds(236, PH - 98, 176, 36);
			boost.setBounds(420, PH - 98, 124, 36);
			folder.setBounds(552, PH - 98, 124, 36);
			sourceBtn.setBounds(28, PH - 152, 460, 34);
			List<String> known = Prism.accounts();
			nick.setText(pref("nick", installer.profile, known.isEmpty() ? "Player" : known.get(0)));
			for (JComponent c : new JComponent[]{main, nick, boost, folder, sourceBtn}) add(c);
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = Ui.aa(g0);
			if (chips.isVisible() && guard.isVisible()) {
				g.setFont(Ui.body(12.5f));
				g.setColor(Ui.MUTED);
				g.drawString("Сторож", PW - 246, 91);
				g.drawString("Автозапуск", PW - 116, 91);
			}
			int base = getHeight() - (sourceBtn.isVisible() ? 244 : 194);
			g.setFont(Ui.title(50f));
			g.setColor(Ui.TEXT);
			g.drawString("Aether Client", 26, base);
			g.setFont(Ui.body(14f));
			g.setColor(Ui.MUTED);
			g.drawString("Minecraft " + ver.mc(), 29, base + 28);
			g.setFont(Ui.body(12.5f));
			g.setColor(Ui.DIM);
			g.drawString(signInHint, 29, base + 50);
		}
	}

	private final class ModsPage extends Page {
		final Field filter = new Field("Фильтр по названию");
		final Rows rows = new Rows(this, 76);

		ModsPage() {
			Btn update = locked(new Btn("Обновить всё", Kind.GLASS, () -> run(() -> {
				int n = installer.updateAll(s -> say(s, Ui.MUTED));
				say(n == 0 ? "Все моды уже последних версий" : "Обновлено модов: " + n + ". Старые файлы лежат в папке aether-backup", Ui.OK);
				SwingUtilities.invokeLater(this::showInstalled);
			})));
			Btn deps = locked(new Btn("Зависимости", Kind.GLASS, () -> run(() -> {
				int added = installer.installDependencies(s -> say(s, Ui.MUTED));
				say(added == 0 ? "Все зависимости на месте" : "Докачано зависимостей: " + added, Ui.OK);
				SwingUtilities.invokeLater(this::showInstalled);
			})));
			filter.setBounds(28, 4, PW - 56 - 264, 36);
			update.setBounds(PW - 28 - 256, 4, 124, 36);
			deps.setBounds(PW - 28 - 124, 4, 124, 36);
			for (JComponent c : new JComponent[]{filter, update, deps}) add(c);
			filter.onChange(this::showInstalled);
		}

		void showInstalled() {
			String q = filter.getText().trim().toLowerCase();
			List<Row> out = new ArrayList<>();
			List<Installer.Mod> mods = installer.list();
			for (Installer.Mod m : mods) {
				if (!q.isEmpty() && !m.name().toLowerCase().contains(q)) continue;
				JComponent control = null;
				if (!m.isAether()) {
					Ui.Toggle toggle = new Ui.Toggle(m.enabled(), () -> {
						try {
							Installer.toggle(m);
							if (playing()) say("Игра запущена: мод включится или выключится после её перезапуска", Ui.MUTED);
						} catch (Exception e) {
							// a running game keeps its mod files open, so Windows refuses to rename them
							say(playing() ? "Закрой игру, чтобы переключить " + m.name() : "Не удалось переключить " + m.name(), Ui.BAD);
						}
						showInstalled();
					});
					Btn versions = new Btn("Версии", Kind.GLASS, () -> go(new Nav(MODS, null, m)));
					versions.setPreferredSize(new Dimension(80, 28));
					JPanel both = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
					both.setOpaque(false);
					both.add(versions);
					both.add(toggle);
					both.setPreferredSize(new Dimension(134, 28));
					control = both;
				}
				out.add(new Row(m.name(), m.isAether() ? "Клиент. Обновляется лаунчером" : m.description(), null, control, m.enabled(), m.isAether() ? null : () -> about(m)));
			}
			title = titled("Моды  ·  " + mods.size());
			rows.set(out);
			repaint();
		}

		/** Opens the Modrinth page of an installed mod. */
		private void about(Installer.Mod m) {
			say("Ищу «" + m.name() + "» на Modrinth…", Ui.MUTED);
			load(() -> {
				Modrinth.Version v = Modrinth.identify(m.file());
				if (v == null) say("«" + m.name() + "» нет на Modrinth, страницы для него нет", Ui.MUTED);
				else SwingUtilities.invokeLater(() -> {
					say("", Ui.MUTED);
					go(new Nav(MODS, v.project(), null));
				});
			});
		}

		/** Lists the builds of one installed mod so a specific one can be put in. */
		void showVersions(Installer.Mod mod) {
			title = "Версии «" + mod.name() + "»";
			Btn back = new Btn("Назад", Kind.GLASS, Launcher.this::back);
			back.setPreferredSize(new Dimension(104, 30));
			List<Row> head = new ArrayList<>(List.of(new Row("К списку модов", "Или боковая кнопка мыши «назад»", null, back, true, null)));
			rows.set(head);
			repaint();
			load(() -> {
				Modrinth.Version current = Modrinth.identify(mod.file());
				if (current == null) {
					say("«" + mod.name() + "» нет на Modrinth, версии для него недоступны", Ui.MUTED);
					return;
				}
				List<Modrinth.Version> versions = Modrinth.versions(current.project(), ver.mc(), "fabric");
				SwingUtilities.invokeLater(() -> {
					List<Row> out = new ArrayList<>();
					for (Modrinth.Version v : versions) {
						boolean now = v.sha1().equalsIgnoreCase(current.sha1());
						Btn put = new Btn(now ? "Стоит сейчас" : "Поставить", Kind.GLASS, null);
						put.setPreferredSize(new Dimension(116, 30));
						if (!now) locked(put).set("Поставить", () -> run(() -> {
							installer.replace(mod, v, s -> say(s, Ui.MUTED));
							installer.installDependencies(s -> say(s, Ui.MUTED));
							say(mod.name() + ": поставлена версия " + v.number() + ". Прежний файл в папке aether-backup", Ui.OK);
							SwingUtilities.invokeLater(Launcher.this::back);
						}));
						Row row = new Row(v.number(), "вышла " + v.date().substring(0, Math.min(10, v.date().length())) + "  ·  " + v.filename(), null, put, true, null);
						if (now) put.setEnabled(false);
						out.add(row);
					}
					if (history.get(at).versionsOf() == mod) rows.add(out);
				});
			});
		}
	}

	/** Everything on Modrinth for this game version, most downloaded first; a query narrows it down. */
	private final class CatalogPage extends Page {
		final Field search = new Field("Поиск");
		final Rows rows = new Rows(this, 76);
		final Btn modsKind = new Btn("Моды", Kind.TAB, () -> kind("mod")), packsKind = new Btn("Ресурспаки", Kind.TAB, () -> kind("resourcepack"));
		final Btn shadersKind = new Btn("Шейдеры", Kind.TAB, () -> kind("shader"));
		String kind = "mod", shown;
		/** Projects already in the game, so the catalog can say so. Looked up again after anything is installed. */
		volatile Set<String> have;
		int offset;
		boolean loading, more;

		CatalogPage() {
			modsKind.setBounds(28, 7, 70, 30);
			packsKind.setBounds(102, 7, 108, 30);
			shadersKind.setBounds(214, 7, 92, 30);
			search.setBounds(318, 4, PW - 28 - 318, 36);
			for (JComponent c : new JComponent[]{modsKind, packsKind, shadersKind, search}) add(c);
			search.addActionListener(e -> open());
			// the next page loads by itself near the end of the list
			rows.scroll.getVerticalScrollBar().addAdjustmentListener(e -> {
				var bar = rows.scroll.getVerticalScrollBar();
				if (more && !loading && bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 300) fetch(false);
			});
		}

		void kind(String k) {
			kind = k;
			open();
		}

		void open() {
			modsKind.selected = kind.equals("mod");
			packsKind.selected = kind.equals("resourcepack");
			shadersKind.selected = kind.equals("shader");
			repaint();
			String key = kind + "|" + search.getText().trim();
			if (!key.equals(shown)) {
				shown = key;
				fetch(true);
			}
		}

		private void fetch(boolean reset) {
			String key = shown, query = search.getText().trim(), what = kind;
			if (reset) {
				offset = 0;
				rows.set(List.of());
				title = "Загружаю…";
				repaint();
			}
			loading = true;
			int from = offset;
			load(() -> {
				List<Modrinth.Hit> hits;
				try {
					if (have == null) {
						List<Path> files = new ArrayList<>(installer.list().stream().map(Installer.Mod::file).toList());
						installer.packs().stream().filter(p -> p.file() != null && Files.isRegularFile(p.file())).forEach(p -> files.add(p.file()));
						installer.shaders().stream().filter(Files::isRegularFile).forEach(files::add);
						have = Modrinth.projectsOf(files);
					}
					hits = Modrinth.search(query, ver.mc(), what, from);
				} finally {
					loading = false;
				}
				SwingUtilities.invokeLater(() -> {
					if (!key.equals(shown)) return;
					List<Row> out = new ArrayList<>();
					for (Modrinth.Hit h : hits) {
						Btn get = locked(new Btn("Установить", Kind.GLASS, null));
						get.setPreferredSize(new Dimension(104, 30));
						if (have.contains(h.id())) get.set("Установлен", null);
						else get.set("Установить", () -> fetchProject(h.id(), h.title(), what, get));
						out.add(new Row(h.title(), count(h.downloads()) + " загрузок  ·  " + h.description(), h.icon(), get, true, () -> go(new Nav(CATALOG, h.id(), null))));
					}
					offset = from + hits.size();
					more = hits.size() == Modrinth.PAGE;
					if (from == 0) rows.set(out);
					else rows.add(out);
					String kindName = what.equals("mod") ? "Моды" : what.equals("shader") ? "Шейдеры" : "Ресурспаки";
					title = hits.isEmpty() && from == 0 ? "Ничего не найдено" : query.isEmpty() ? "Популярное" : "";
					repaint();
				});
			});
		}
	}

	/** Installs a mod or a resource pack from Modrinth; the button reports the result. */
	private void fetchProject(String id, String name, String kind, Btn button) {
		run(() -> {
			boolean ok = kind.equals("mod") ? installer.installMod(id, s -> say(s, Ui.MUTED)) : kind.equals("shader") ? installer.installShader(id, s -> say(s, Ui.MUTED)) : installer.installPack(id, s -> say(s, Ui.MUTED));
			String next = kind.equals("mod") ? "" : kind.equals("shader") ? ". Включается в игре: Настройки → Графика → Шейдеры" : ". Включи его на вкладке «Ресурспаки»";
			say(ok ? "Установлен: " + name + next : "У «" + name + "» нет сборки для " + ver.mc(), ok ? Ui.OK : Ui.BAD);
			catalogPage.have = null;
			if (ok) SwingUtilities.invokeLater(() -> button.set("Установлен", null));
		});
	}

	private final class PacksPage extends Page {
		final Rows rows = new Rows(this, 76);

		PacksPage() {
			Btn add = locked(new Btn("Добавить файл", Kind.GLASS, this::choose));
			Btn find = new Btn("Найти новые", Kind.GLASS, () -> {
				catalogPage.kind = "resourcepack";
				go(new Nav(CATALOG, null, null));
			});
			Btn folder = new Btn("Папка", Kind.GLASS, () -> open(installer.packsDir()));
			add.setBounds(28, 4, 140, 36);
			find.setBounds(176, 4, 130, 36);
			folder.setBounds(314, 4, 90, 36);
			for (JComponent c : new JComponent[]{add, find, folder}) add(c);
		}

		private void choose() {
			FileDialog dialog = new FileDialog(Launcher.this, "Ресурспак (.zip)", FileDialog.LOAD);
			dialog.setFile("*.zip");
			dialog.setVisible(true);
			if (dialog.getFile() == null) return;
			try {
				installer.addPack(Path.of(dialog.getDirectory(), dialog.getFile()));
				say("Добавлен: " + dialog.getFile() + ". Включи его переключателем", Ui.OK);
			} catch (Exception e) {
				say("Не удалось добавить файл", Ui.BAD);
			}
			reload();
		}

		void reload() {
			List<Row> out = new ArrayList<>();
			List<Installer.Pack> packs = installer.packs();
			for (Installer.Pack p : packs) {
				Ui.Toggle toggle = new Ui.Toggle(p.enabled(), () -> {
					try {
						installer.togglePack(p);
						if (playing()) say("Игра запущена и при выходе перезапишет список паков. Переключи пак после закрытия игры или в самой игре", Ui.BAD);
					} catch (Exception e) {
						say("Не удалось переключить " + p.name(), Ui.BAD);
					}
					reload();
				});
				JPanel both = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
				both.setOpaque(false);
				if (p.file() != null) {
					Btn remove = new Btn("Убрать", Kind.GLASS, () -> {
						try {
							installer.removePack(p);
							say(p.name() + " убран. Файл лежит в папке aether-backup", Ui.OK);
						} catch (Exception e) {
							say("Не удалось убрать " + p.name(), Ui.BAD);
						}
						reload();
					});
					remove.setPreferredSize(new Dimension(80, 28));
					both.add(remove);
				}
				both.add(toggle);
				both.setPreferredSize(new Dimension(p.file() != null ? 134 : 54, 28));
				out.add(new Row(p.name(), p.file() == null ? "Встроен в клиент" : p.file().getFileName().toString(), null, both, p.enabled(), null));
			}
			title = titled("Ресурспаки  ·  " + packs.size());
			rows.set(out);
			repaint();
		}
	}

	/** Shader packs of the profile. They are switched on in the game, by the Iris mod. */
	private final class ShadersPage extends Page {
		final Rows rows = new Rows(this, 76);
		final Btn iris = locked(new Btn("Поставить Iris", Kind.GLASS, () -> run(() -> {
			boolean ok = installer.installMod("iris", s -> say(s, Ui.MUTED));
			say(ok ? "Iris установлен. Шейдеры включаются в игре: Настройки → Графика → Шейдеры" : "У Iris нет сборки для " + ver.mc(), ok ? Ui.OK : Ui.BAD);
			SwingUtilities.invokeLater(this::reload);
		})));

		ShadersPage() {
			Btn find = new Btn("Найти новые", Kind.GLASS, () -> {
				catalogPage.kind = "shader";
				go(new Nav(CATALOG, null, null));
			});
			Btn folder = new Btn("Папка", Kind.GLASS, () -> {
				try {
					Files.createDirectories(installer.shadersDir());
				} catch (Exception ignored) {
				}
				open(installer.shadersDir());
			});
			find.setBounds(28, 4, 130, 36);
			folder.setBounds(166, 4, 90, 36);
			iris.setBounds(264, 4, 150, 36);
			for (JComponent c : new JComponent[]{find, folder, iris}) add(c);
		}

		void reload() {
			boolean hasIris = installer.list().stream().anyMatch(m -> m.enabled() && "iris".equals(m.id()));
			iris.setVisible(!hasIris);
			List<Row> out = new ArrayList<>();
			List<Path> packs = installer.shaders();
			for (Path p : packs) {
				String name = p.getFileName().toString();
				Btn remove = new Btn("Убрать", Kind.GLASS, () -> {
					try {
						installer.putAway(p);
						say(name + " убран. Файл лежит в папке aether-backup", Ui.OK);
					} catch (Exception e) {
						say("Не удалось убрать " + name + ". Если игра запущена, закрой её", Ui.BAD);
					}
					reload();
				});
				remove.setPreferredSize(new Dimension(80, 28));
				out.add(new Row(name.replaceFirst("\\.zip$", ""), name, null, remove, true, null));
			}
			title = titled(hasIris ? "Шейдеры  ·  " + packs.size() : "Нужен мод Iris");
			rows.set(out);
			repaint();
		}
	}

	/** The profile's single-player worlds: straight into one, or out of the way. */
	private final class WorldsPage extends Page {
		final Rows rows = new Rows(this, 76);

		WorldsPage() {
			Btn folder = new Btn("Папка", Kind.GLASS, () -> {
				try {
					Files.createDirectories(installer.game().resolve("saves"));
				} catch (Exception ignored) {
				}
				open(installer.game().resolve("saves"));
			});
			folder.setBounds(28, 4, 90, 36);
			add(folder);
		}

		void reload() {
			title = "Считаю миры…";
			repaint();
			load(() -> {
				List<Installer.World> worlds = installer.worlds();
				SwingUtilities.invokeLater(() -> {
					List<Row> out = new ArrayList<>();
					var date = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", java.util.Locale.forLanguageTag("ru"));
					for (Installer.World world : worlds) {
						JPanel both = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
						both.setOpaque(false);
						Btn remove = new Btn("Убрать", Kind.GLASS, () -> {
							try {
								installer.putAway(installer.game().resolve("saves").resolve(world.folder()));
								say("Мир «" + world.folder() + "» убран. Он лежит в папке aether-backup", Ui.OK);
							} catch (Exception e) {
								say("Не удалось убрать мир. Если игра запущена, закрой её", Ui.BAD);
							}
							reload();
						});
						Btn enter = locked(new Btn("Играть", Kind.GLASS, () -> play(world.folder())));
						remove.setPreferredSize(new Dimension(80, 28));
						enter.setPreferredSize(new Dimension(80, 28));
						both.add(remove);
						both.add(enter);
						both.setPreferredSize(new Dimension(180, 28));
						String when = java.time.Instant.ofEpochMilli(world.changed()).atZone(java.time.ZoneId.systemDefault()).format(date);
						out.add(new Row(world.folder(), "изменён " + when + "  ·  " + world.megabytes() + " МБ", null, both, true, null));
					}
					title = titled("Миры  ·  " + worlds.size());
					rows.set(out);
					repaint();
				});
			});
		}
	}

	/** Screenshots of every profile as pictures: click opens one, the buttons copy it or put it in the bin. */
	private final class ShotsPage extends Page {
		static final int TW = 190, TH = 107, GAP = 10, COLS = 4;
		final JPanel grid = new JPanel(null);
		final JScrollPane scroll = new JScrollPane(grid, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		List<Path> shots = List.of();

		ShotsPage() {
			grid.setOpaque(false);
			see(scroll);
			scroll.setBounds(28, 76, PW - 48, PH - 76 - 44);
			scroll.getVerticalScrollBar().setUnitIncrement(24);
			add(scroll);
			Btn folder = new Btn("Папка", Kind.GLASS, () -> open(installer.game().resolve("screenshots")));
			Btn refresh = new Btn("Обновить", Kind.GLASS, this::reload);
			folder.setBounds(28, 4, 90, 36);
			refresh.setBounds(126, 4, 110, 36);
			add(folder);
			add(refresh);
		}

		void reload() {
			shots = Installer.screenshots();
			grid.removeAll();
			for (int i = 0; i < shots.size(); i++) {
				Path p = shots.get(i);
				Shot s = new Shot(p);
				s.setBounds(i % COLS * (TW + GAP), i / COLS * (TH + 34 + GAP), TW, TH + 34);
				grid.add(s);
			}
			int rows = (shots.size() + COLS - 1) / COLS;
			grid.setPreferredSize(new Dimension(COLS * (TW + GAP), rows * (TH + 34 + GAP)));
			grid.revalidate();
			grid.repaint();
			title = shots.isEmpty() ? "Пока пусто" : "Скриншоты  ·  " + shots.size();
			repaint();
		}

		private final class Shot extends JComponent {
			final Path file;
			boolean over;

			Shot(Path file) {
				this.file = file;
				setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				addMouseListener(new MouseAdapter() {
					@Override
					public void mouseEntered(MouseEvent e) {
						over = true;
						repaint();
					}

					@Override
					public void mouseExited(MouseEvent e) {
						over = e.getComponent().contains(e.getPoint());
						repaint();
					}

					@Override
					public void mouseReleased(MouseEvent e) {
						if (e.getButton() != MouseEvent.BUTTON1) return;
						if (e.getY() > TH + 8 && e.getX() > TW - 92) {
							if (e.getX() > TW - 44) trash();
							else copy();
						} else {
							try {
								Desktop.getDesktop().open(file.toFile());
							} catch (Exception ex) {
								say("Не удалось открыть " + file.getFileName(), Ui.BAD);
							}
						}
					}
				});
			}

			private void copy() {
				load(() -> {
					java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(file.toFile());
					Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.Transferable() {
						public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
							return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.imageFlavor};
						}

						public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
							return java.awt.datatransfer.DataFlavor.imageFlavor.equals(f);
						}

						public Object getTransferData(java.awt.datatransfer.DataFlavor f) {
							return img;
						}
					}, null);
					say("Скриншот скопирован: вставляй в Discord или куда угодно", Ui.OK);
				});
			}

			private void trash() {
				boolean ok = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH) && Desktop.getDesktop().moveToTrash(file.toFile());
				say(ok ? file.getFileName() + " в корзине" : "Не удалось убрать " + file.getFileName(), ok ? Ui.OK : Ui.BAD);
				reload();
			}

			@Override
			protected void paintComponent(Graphics g0) {
				Graphics2D g = Ui.aa(g0);
				Images.Entry img = Images.get(file.toUri().toString(), TW, TH, this::repaint);
				g.setColor(Ui.alpha(Color.WHITE, over ? 26 : 12));
				g.fillRoundRect(0, 0, TW, TH + 34, 14, 14);
				if (img != null && img.image() != null) Images.cover(g, img.image(), 0, 0, TW, TH, 14);
				String when = java.time.format.DateTimeFormatter.ofPattern("d.MM, HH:mm").format(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(file.toFile().lastModified()), java.time.ZoneId.systemDefault()));
				String where = file.getParent().getParent().getFileName().toString();
				g.setFont(Ui.body(11.5f));
				g.setColor(Ui.MUTED);
				// the buttons take the place of the caption while the mouse is on the picture
				g.drawString(Ui.fit(when + "  ·  " + (where.equals("1.21.11") ? "Основной" : where), g.getFontMetrics(), over ? TW - 104 : TW - 16), 8, TH + 22);
				if (over) {
					g.setColor(Ui.TEXT);
					g.drawString("Копия", TW - 88, TH + 22);
					g.drawString("Удалить", TW - 46, TH + 22);
				}
			}
		}
	}

	/** The game's log as it is written, the launcher's own messages, and what went wrong when something did. */
	private final class ConsolePage extends Page {
		private final javax.swing.JTextPane out = new javax.swing.JTextPane();
		private final JScrollPane scroll = new JScrollPane(out, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		private final javax.swing.text.SimpleAttributeSet info = style(new Color(0xC6C9D4)), warn = style(new Color(0xF5C16C)), error = style(Ui.BAD), own = style(new Color(0xA98BFF));
		private javax.swing.text.AttributeSet last = info;
		private long pos = -1;
		private String carry = "";
		private boolean live;
		private Problem problem;
		private final Btn fix = locked(new Btn("", Kind.PRIMARY, null)), report = new Btn("Открыть отчёт", Kind.GLASS, null), hide = new Btn("Скрыть", Kind.GLASS, () -> problem(null));

		ConsolePage() {
			out.setEditable(false);
			out.setOpaque(false);
			out.setFont(new java.awt.Font("Consolas", java.awt.Font.PLAIN, 12));
			((javax.swing.text.DefaultCaret) out.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
			see(scroll);
			Btn copy = new Btn("Копировать всё", Kind.GLASS, () -> {
				Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(out.getText()), null);
				say("Лог скопирован", Ui.MUTED);
			});
			Btn clear = new Btn("Очистить", Kind.GLASS, () -> out.setText(""));
			Btn file = new Btn("Папка логов", Kind.GLASS, () -> open(installer.game().resolve("logs")));
			copy.setBounds(28, 4, 150, 36);
			clear.setBounds(186, 4, 110, 36);
			file.setBounds(304, 4, 130, 36);
			for (JComponent c : new JComponent[]{copy, clear, file, fix, report, hide, scroll}) add(c);
			title = "";
			problem(null);
			new Timer(400, e -> tail()).start();
		}

		private static javax.swing.text.SimpleAttributeSet style(Color c) {
			javax.swing.text.SimpleAttributeSet s = new javax.swing.text.SimpleAttributeSet();
			javax.swing.text.StyleConstants.setForeground(s, c);
			return s;
		}

		private void append(String text, javax.swing.text.AttributeSet style) {
			javax.swing.text.Document doc = out.getDocument();
			var bar = scroll.getVerticalScrollBar();
			boolean bottom = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 60;
			try {
				doc.insertString(doc.getLength(), text, style);
				if (doc.getLength() > 300_000) doc.remove(0, 100_000);
			} catch (javax.swing.text.BadLocationException ignored) {
			}
			if (bottom) SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
		}

		void note(String text) {
			append("[лаунчер] " + text + "\n", own);
		}

		void trace(Throwable e) {
			java.io.StringWriter text = new java.io.StringWriter();
			e.printStackTrace(new java.io.PrintWriter(text));
			append("[лаунчер] " + text, error);
		}

		private void line(String line) {
			if (line.startsWith("[")) last = line.contains("/ERROR]") || line.contains("/FATAL]") ? error : line.contains("/WARN]") ? warn : info;
			append(line.stripTrailing() + "\n", last);
		}

		/** Shows everything the game process prints, as it prints it, and looks at how it ended. */
		void attach(Process p) {
			live = true;
			problem(null);
			out.setText("");
			last = info;
			note("Игра запущена (процесс " + p.pid() + ")");
			long startedAt = System.currentTimeMillis() - 2000;
			java.util.concurrent.ConcurrentLinkedQueue<String> queue = new java.util.concurrent.ConcurrentLinkedQueue<>();
			StringBuilder kept = new StringBuilder(); // the end of the output, for working out what went wrong
			Timer flush = new Timer(120, null);
			Runnable drain = () -> {
				String l;
				for (int i = 0; i < 400 && (l = queue.poll()) != null; i++) {
					line(l);
					kept.append(l).append('\n');
				}
				if (kept.length() > 2_000_000) kept.delete(0, 1_000_000);
			};
			flush.addActionListener(e -> drain.run());
			flush.start();
			Thread reader = new Thread(() -> {
				try (var r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
					String l;
					while ((l = r.readLine()) != null) queue.add(l);
				} catch (java.io.IOException ignored) {
				}
				int code;
				try {
					code = p.waitFor();
				} catch (InterruptedException e) {
					return;
				}
				SwingUtilities.invokeLater(() -> {
					flush.stop();
					while (!queue.isEmpty()) drain.run();
					live = false;
					// everything up to here was already shown from the process itself
					try {
						pos = Files.size(installer.game().resolve("logs").resolve("latest.log"));
					} catch (Exception e) {
						pos = Long.MAX_VALUE;
					}
					note("Игра завершилась, код выхода " + code);
					ended(code, startedAt, kept.toString());
					refresh();
				});
			}, "aether-game-output");
			reader.setDaemon(true);
			reader.start();
		}

		/** Without a game of our own running: follows the log file (the end of the last session). */
		private void tail() {
			if (live) return;
			Path file = installer.game().resolve("logs").resolve("latest.log");
			try {
				if (!Files.isRegularFile(file)) return;
				long size = Files.size(file);
				if (pos < 0) pos = Math.max(0, size - 16_000); // first look: only the end of the last session
				if (size < pos) { // the game started again and began a new file
					pos = 0;
					carry = "";
					append("———— новый запуск ————\n", own);
				}
				if (size == pos) return;
				byte[] chunk;
				try (var ch = Files.newByteChannel(file)) {
					ch.position(pos);
					java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate((int) Math.min(size - pos, 256_000));
					while (buf.hasRemaining() && ch.read(buf) > 0) {
					}
					chunk = java.util.Arrays.copyOf(buf.array(), buf.position());
				}
				pos += chunk.length;
				String text = carry + new String(chunk, java.nio.charset.StandardCharsets.UTF_8);
				int cut = text.lastIndexOf('\n');
				carry = text.substring(cut + 1);
				for (String line : text.substring(0, cut + 1).split("\n")) line(line);
			} catch (Exception ignored) {
			}
		}

		void problem(Problem p) {
			problem = p;
			fix.setVisible(p != null && p.suspect() != null);
			report.setVisible(p != null && p.file() != null);
			hide.setVisible(p != null);
			int y = 48;
			if (p != null) {
				int x = 44;
				if (p.suspect() != null) {
					Installer.Mod mod = p.suspect();
					fix.set("Выключить «" + mod.name() + "»", () -> {
						try {
							Installer.toggle(mod);
							say("Мод «" + mod.name() + "» выключен. Попробуй запустить игру снова", Ui.OK);
						} catch (Exception e) {
							fail("Не удалось выключить мод", e);
						}
						problem(null);
					});
					fix.setBounds(x, y + 76, 280, 34);
					x += 290;
				}
				if (p.file() != null) {
					report.set("Открыть отчёт", () -> open(p.file()));
					report.setBounds(x, y + 76, 150, 34);
					x += 160;
				}
				hide.setBounds(x, y + 76, 100, 34);
				y += 132;
				note(p.title() + ". " + p.detail());
				go(new Nav(CONSOLE, null, null));
			}
			scroll.setBounds(28, y, PW - 48, PH - y - 44);
			revalidate();
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g0) {
			if (problem == null) return;
			Graphics2D g = Ui.aa(g0);
			g.setColor(new Color(0x3A1620));
			g.fillRoundRect(28, 48, PW - 56, 122, 16, 16);
			g.setColor(Ui.alpha(Ui.BAD, 150));
			g.drawRoundRect(28, 48, PW - 57, 121, 16, 16);
			g.setFont(Ui.bold(14.5f));
			g.setColor(Ui.TEXT);
			g.drawString(Ui.fit(problem.title(), g.getFontMetrics(), PW - 88), 44, 74);
			g.setFont(Ui.body(12.5f));
			g.setColor(new Color(0xE3C6CC));
			int y = 94;
			for (String line : wrap(problem.detail(), g.getFontMetrics(), PW - 88, 2)) {
				g.drawString(line, 44, y);
				y += 17;
			}
		}
	}

	/** Breaks text into at most max lines of the given width; the last one is cut with an ellipsis. */
	private static List<String> wrap(String text, FontMetrics fm, int width, int max) {
		List<String> out = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.trim().split("\\s+")) {
			if (line.length() > 0 && fm.stringWidth(line + " " + word) > width) {
				if (out.size() == max - 1) {
					line.append(' ').append(word);
					continue;
				}
				out.add(line.toString());
				line.setLength(0);
			}
			if (line.length() > 0) line.append(' ');
			line.append(word);
		}
		if (line.length() > 0) out.add(Ui.fit(line.toString(), fm, width));
		return out;
	}

	private final class SettingsPage extends Page {
		long memory;
		final Field winW = new Field("ширина"), winH = new Field("высота"), jvm = new Field("аргументы Java");
		final Ui.Toggle max = new Ui.Toggle(false, () -> {
		}), closeAfter = new Ui.Toggle(false, () -> {
		}), priority = new Ui.Toggle(true, () -> {
		}), profile = new Ui.Toggle(false, () -> {
		}), discord = new Ui.Toggle(true, () -> {
		});

		SettingsPage() {
			Btn less = new Btn("-", Kind.GLASS, () -> memory(-512)), more = new Btn("+", Kind.GLASS, () -> memory(512));
			Btn save = new Btn("Сохранить", Kind.PRIMARY, this::save), defaults = new Btn("По умолчанию", Kind.GLASS, () -> {
				memory = Installer.defaultMemoryMb();
				jvm.setText(Installer.DEFAULT_JVM);
				jvm.setCaretPosition(0);
				repaint();
			});
			Btn home = new Btn("Открыть папку лаунчера", Kind.GLASS, () -> open(Installer.home()));
			Btn shortcut = new Btn("Ярлык на рабочем столе", Kind.GLASS, Launcher.this::shortcut);
			shortcut.setBounds(246, PH - 100, 210, 36);
			add(shortcut);
			less.setBounds(28, 38, 40, 36);
			more.setBounds(190, 38, 40, 36);
			winW.setBounds(28, 128, 96, 36);
			winH.setBounds(150, 128, 96, 36);
			max.setBounds(274, 136, 34, 20);
			jvm.setBounds(28, 234, PW - 56, 36);
			closeAfter.setBounds(28, 296, 34, 20);
			priority.setBounds(28, 326, 34, 20);
			add(priority);
			profile.setBounds(28, 356, 34, 20);
			add(profile);
			discord.setBounds(28, 386, 34, 20);
			add(discord);
			save.setBounds(28, 426, 150, 40);
			defaults.setBounds(188, 428, 140, 36);
			home.setBounds(28, PH - 100, 210, 36);
			for (JComponent c : new JComponent[]{less, more, winW, winH, max, jvm, closeAfter, save, defaults, home}) add(c);
		}

		private void memory(int delta) {
			memory = Math.max(1024, Math.min(Installer.totalMemoryMb() / 512 * 512 - 1024, memory + delta));
			repaint();
		}

		void read() {
			memory = Long.parseLong(pref("memory", installer.profile, String.valueOf(Installer.defaultMemoryMb())));
			jvm.setText(prefs.getProperty("jvmArgs", Installer.DEFAULT_JVM));
			jvm.setCaretPosition(0);
			winW.setText(pref("winW", installer.profile, ""));
			winH.setText(pref("winH", installer.profile, ""));
			max.on = "true".equals(pref("fullscreen", installer.profile, "false"));
			closeAfter.on = "true".equals(prefs.getProperty("closeAfterLaunch", "false"));
			priority.on = "true".equals(prefs.getProperty("priority", "true"));
			profile.on = "true".equals(prefs.getProperty("profileNext", "false"));
			discord.on = !"false".equals(prefs.getProperty("discord", "true"));
			repaint();
		}

		private void save() {
			String w = winW.getText().trim(), h = winH.getText().trim();
			if (!(w.isEmpty() && h.isEmpty()) && !(w.matches("\\d{3,5}") && h.matches("\\d{3,5}"))) {
				say("Размер окна: два числа, например 1280 и 720, или оставь оба поля пустыми", Ui.BAD);
				return;
			}
			prefs.setProperty(key("memory", installer.profile), String.valueOf(memory));
			prefs.setProperty("jvmArgs", jvm.getText().trim());
			prefs.setProperty(key("winW", installer.profile), w);
			prefs.setProperty(key("winH", installer.profile), h);
			prefs.setProperty(key("fullscreen", installer.profile), String.valueOf(max.on));
			prefs.setProperty("closeAfterLaunch", String.valueOf(closeAfter.on));
			prefs.setProperty("priority", String.valueOf(priority.on));
			prefs.setProperty("profileNext", String.valueOf(profile.on));
			prefs.setProperty("discord", String.valueOf(discord.on));
			storePrefs();
			say("Параметры сохранены для профиля «" + profileName(installer.profile) + "». Применятся при следующем запуске игры", Ui.OK);
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = Ui.aa(g0);
			g.setFont(Ui.bold(12f));
			g.setColor(Ui.MUTED);
			g.drawString(titled("Память"), 30, 26);
			g.drawString(titled("Окно игры"), 30, 116);
			g.drawString("Аргументы Java", 30, 222);
			g.setFont(Ui.bold(15f));
			g.setColor(Ui.TEXT);
			String mem = memory + " МБ";
			g.drawString(mem, 129 - g.getFontMetrics().stringWidth(mem) / 2f, 61);
			g.setFont(Ui.body(12.5f));
			g.setColor(Ui.MUTED);
			g.drawString("из " + Installer.totalMemoryMb() + " МБ", 246, 61);
			g.drawString("×", 133, 151);
			g.drawString("Полный экран", 318, 151);
			g.drawString("Закрывать лаунчер после запуска", 72, 311);
			g.drawString("Высокий приоритет игры", 72, 341);
			g.drawString("Записать профиль производительности", 72, 371);
			g.drawString("Статус в Discord", 72, 401);
			g.setColor(Ui.DIM);

		}
	}

	/** A project's page: what it is, pictures, the full description, and an install button. */
	private final class DetailPage extends Page {
		private static final int CELL_W = (LIST_W - 10) / 2, CELL_H = CELL_W * 9 / 16;
		private final Content content = new Content();
		private final JScrollPane scroll = new JScrollPane(content, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		private final Btn back = new Btn("Назад", Kind.GLASS, Launcher.this::back), get = locked(new Btn("Установить", Kind.PRIMARY, null)),
				site = new Btn("Открыть на Modrinth", Kind.GLASS, null);
		private final JEditorPane body = new JEditorPane();
		private String opened, note = "";
		private Modrinth.Project project;
		private List<String> pictures = List.of();
		private final List<BufferedImage> shown = new ArrayList<>();
		private int galleryY;

		DetailPage() {
			HTMLEditorKit kit = new HTMLEditorKit();
			StyleSheet css = kit.getStyleSheet();
			String family = Ui.body(12f).getFamily();
			css.addRule("body { color: #C6C9D4; font-family: '" + family + "'; font-size: 13pt; margin: 0; }");
			css.addRule("h1, h2, h3, h4 { color: #FFFFFF; font-family: '" + Ui.bold(12f).getFamily() + "'; }");
			css.addRule("h1 { font-size: 20pt; } h2 { font-size: 17pt; } h3 { font-size: 15pt; }");
			css.addRule("a { color: #A98BFF; text-decoration: none; }");
			css.addRule("code, pre { color: #E4E6EE; font-size: 12pt; }");
			css.addRule("li { margin-bottom: 3px; }");
			body.setEditorKit(kit);
			body.setEditable(false);
			body.setOpaque(false);
			body.addHyperlinkListener(e -> {
				if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getURL() != null) browse(e.getURL().toString());
			});
			content.setLayout(null);
			content.setOpaque(false);
			for (JComponent c : new JComponent[]{back, get, site, body}) content.add(c);
			see(scroll);
			scroll.setBounds(28, 0, PW - 48, PH - 44);
			add(scroll);
		}

		void open(String id) {
			if (id.equals(opened)) return;
			opened = id;
			project = null;
			pictures = List.of();
			note = "Загружаю…";
			body.setText("");
			layoutContent();
			SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
			load(() -> {
				Modrinth.Project p = Modrinth.project(id);
				if (p == null) throw new java.io.IOException("страница не найдена");
				Set<String> images = new LinkedHashSet<>(p.gallery());
				String html = html(p.body(), images);
				SwingUtilities.invokeLater(() -> {
					if (!id.equals(opened)) return;
					project = p;
					pictures = new ArrayList<>(images);
					body.setText(html);
					body.setCaretPosition(0);
					Set<String> have = catalogPage.have;
					if (have != null && have.contains(p.id())) get.set("Установлен", null);
					else get.set("Установить", () -> fetchProject(p.id(), p.title(), p.kind(), get));
					site.set("Открыть на Modrinth", () -> browse("https://modrinth.com/" + p.kind() + "/" + p.slug()));
					layoutContent();
				});
			});
		}

		private void layoutContent() {
			back.setBounds(0, 0, 90, 30);
			get.setVisible(project != null);
			site.setVisible(project != null);
			body.setVisible(project != null);
			int y = 140;
			if (project != null) {
				get.setBounds(0, y, 160, 40);
				site.setBounds(172, y + 2, 200, 36);
				y += 60;
				shown.clear();
				for (String url : pictures) {
					Images.Entry e = Images.get(url, CELL_W, CELL_H, this::layoutContent);
					// small pictures in a description are badges and buttons, not screenshots
					if (e != null && e.image() != null && e.width() >= 300 && e.height() >= 150) shown.add(e.image());
					if (shown.size() == 6) break;
				}
				galleryY = y;
				if (!shown.isEmpty()) y += (shown.size() + 1) / 2 * (CELL_H + 10) + 10;
				body.setSize(LIST_W, Short.MAX_VALUE);
				int h = body.getPreferredSize().height;
				body.setBounds(0, y, LIST_W, h);
				y += h + 24;
			}
			content.setPreferredSize(new Dimension(LIST_W, y));
			content.revalidate();
			repaint();
		}

		private final class Content extends JPanel {
			@Override
			protected void paintComponent(Graphics g0) {
				Graphics2D g = Ui.aa(g0);
				if (project == null) {
					g.setFont(Ui.body(13f));
					g.setColor(Ui.MUTED);
					g.drawString(note, 2, 64);
					return;
				}
				g.setColor(Ui.alpha(Color.WHITE, 16));
				g.fillRoundRect(0, 46, 76, 76, 18, 18);
				Images.Entry icon = Images.get(project.icon(), 76, 76, this::repaint);
				if (icon != null && icon.image() != null) Images.cover(g, icon.image(), 0, 46, 76, 76, 18);
				g.setFont(Ui.title(26f));
				g.setColor(Ui.TEXT);
				g.drawString(Ui.fit(project.title(), g.getFontMetrics(), LIST_W - 96), 94, 70);
				g.setFont(Ui.body(13f));
				g.setColor(Ui.MUTED);
				g.drawString(Ui.fit(project.description(), g.getFontMetrics(), LIST_W - 96), 94, 94);
				g.setColor(Ui.DIM);
				g.drawString(count(project.downloads()) + " загрузок  ·  " + count(project.followers()) + " подписчиков  ·  "
						+ (project.kind().equals("mod") ? "мод" : "ресурспак"), 94, 116);
				for (int i = 0; i < shown.size(); i++) {
					Images.cover(g, shown.get(i), i % 2 * (CELL_W + 10), galleryY + i / 2 * (CELL_H + 10), CELL_W, CELL_H, 14);
				}
			}
		}
	}

	/** Markdown description to simple HTML for the text pane; picture addresses are collected, the tags removed. */
	private static String html(String markdown, Set<String> images) {
		String html = org.commonmark.renderer.html.HtmlRenderer.builder().build().render(org.commonmark.parser.Parser.builder().build().parse(markdown));
		Matcher m = Pattern.compile("<img[^>]*?src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
		while (m.find()) {
			if (m.group(1).startsWith("http")) images.add(m.group(1));
		}
		html = html.replaceAll("(?is)<(script|style|iframe|video|svg|picture)[^>]*>.*?</\\1>", "")
				.replaceAll("(?i)<(img|source|iframe)[^>]*>", "")
				.replaceAll("(?is)<a[^>]*>\\s*</a>", "");
		return "<html><body>" + html + "</body></html>";
	}

	// ---- controls

	private static final class Field extends JTextField {
		private final String placeholder;

		Field(String placeholder) {
			this.placeholder = placeholder;
			setOpaque(false);
			setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
			setFont(Ui.body(13f));
			setForeground(Ui.TEXT);
			setCaretColor(Ui.TEXT);
			setSelectionColor(Ui.alpha(Ui.ACCENT, 140));
			setSelectedTextColor(Ui.TEXT);
		}

		void onChange(Runnable r) {
			getDocument().addDocumentListener(new DocumentListener() {
				@Override
				public void insertUpdate(DocumentEvent e) {
					r.run();
				}

				@Override
				public void removeUpdate(DocumentEvent e) {
					r.run();
				}

				@Override
				public void changedUpdate(DocumentEvent e) {
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = Ui.aa(g0);
			int h = getHeight();
			g.setColor(Ui.alpha(Ui.BG, 170));
			g.fillRoundRect(0, 0, getWidth(), h, h, h);
			g.setColor(Ui.alpha(Color.WHITE, isFocusOwner() ? 70 : 34));
			g.drawRoundRect(0, 0, getWidth() - 1, h - 1, h, h);
			super.paintComponent(g0);
			if (getText().isEmpty()) {
				g.setColor(Ui.DIM);
				g.setFont(getFont());
				FontMetrics fm = g.getFontMetrics();
				g.drawString(Ui.fit(placeholder, fm, getWidth() - 32), 16, (h - fm.getHeight()) / 2 + fm.getAscent());
			}
		}
	}

	/** One line of a list: optional icon, name, description, a control on the right; the line itself can be clicked. */
	private static final class Row extends JPanel {
		private final String title, sub, icon;
		private final JComponent control;
		private final boolean active;
		private boolean over;

		Row(String title, String sub, String icon, JComponent control, boolean active, Runnable click) {
			this.title = title;
			this.sub = sub == null ? "" : sub;
			this.icon = icon;
			this.control = control;
			this.active = active;
			setLayout(null);
			setOpaque(false);
			Dimension size = new Dimension(LIST_W, 52);
			setPreferredSize(size);
			setMaximumSize(size);
			setMinimumSize(size);
			setAlignmentX(LEFT_ALIGNMENT);
			if (control != null) {
				Dimension c = control.getPreferredSize();
				control.setBounds(LIST_W - c.width - 14, (52 - c.height) / 2, c.width, c.height);
				add(control);
			}
			if (click != null) {
				setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				addMouseListener(new MouseAdapter() {
					@Override
					public void mouseEntered(MouseEvent e) {
						over = true;
						repaint();
					}

					@Override
					public void mouseExited(MouseEvent e) {
						over = false;
						repaint();
					}

					@Override
					public void mouseReleased(MouseEvent e) {
						if (e.getButton() == MouseEvent.BUTTON1 && contains(e.getPoint())) click.run();
					}
				});
			}
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = Ui.aa(g0);
			g.setColor(over ? Ui.alpha(new Color(0x1C2030), 210) : Ui.alpha(Ui.BG, 150));
			g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
			g.setColor(Ui.alpha(Color.WHITE, over ? 40 : 14));
			g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
			int x = 16;
			if (icon != null) {
				g.setColor(Ui.alpha(Color.WHITE, 16));
				g.fillRoundRect(10, 8, 36, 36, 10, 10);
				Images.Entry e = Images.get(icon, 36, 36, this::repaint);
				if (e != null && e.image() != null) Images.cover(g, e.image(), 10, 8, 36, 36, 10);
				x = 58;
			}
			int textW = getWidth() - x - 16 - (control == null ? 0 : control.getWidth() + 14);
			g.setFont(Ui.bold(13f));
			g.setColor(active ? Ui.TEXT : Ui.DIM);
			g.drawString(Ui.fit(title, g.getFontMetrics(), textW), x, sub.isEmpty() ? 31 : 22);
			if (!sub.isEmpty()) {
				g.setFont(Ui.body(11.5f));
				g.setColor(active ? Ui.MUTED : Ui.DIM);
				g.drawString(Ui.fit(sub, g.getFontMetrics(), textW), x, 39);
			}
		}
	}

	// ---- window

	private static BufferedImage backdrop() {
		BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setColor(Ui.BG);
		g.fillRect(0, 0, W, H);
		for (String layer : new String[]{"sky", "mountains_far", "mountains_mid", "mountains_near"}) {
			try {
				BufferedImage img = ImageIO.read(Launcher.class.getResource("/bg/" + layer + ".png"));
				double s = Math.max((double) W / img.getWidth(), (double) H / img.getHeight());
				int w = (int) Math.ceil(img.getWidth() * s), h = (int) Math.ceil(img.getHeight() * s);
				g.drawImage(img, (W - w) / 2, H - h, w, h, null);
			} catch (Exception ignored) {
			}
		}
		g.setPaint(new GradientPaint(0, H * 0.35f, new Color(8, 9, 14, 0), 0, H, new Color(8, 9, 14, 215)));
		g.fillRect(0, 0, W, H);
		g.dispose();
		return out;
	}

	private final class Root extends JPanel {
		@Override
		protected void paintComponent(Graphics g0) {
			// drawn aside and cut to the rounded shape with a smooth edge: a plain clip leaves a jagged corner, and the
			// outline's pixels outside it showed as white specks on the desktop
			if (frame == null) {
				frame = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
				shape = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
				Graphics2D m = Ui.aa(shape.createGraphics());
				m.setColor(Color.WHITE);
				m.fill(new RoundRectangle2D.Float(0, 0, W, H, 22, 22));
				m.dispose();
			}
			Graphics2D g = Ui.aa(frame.createGraphics());
			// only the part being repainted: a small switch animating shouldn't redraw the whole window every frame
			java.awt.Rectangle dirty = g0.getClipBounds();
			if (dirty != null) g.setClip(dirty);
			g.setComposite(java.awt.AlphaComposite.Clear);
			g.fillRect(0, 0, W, H);
			g.setComposite(java.awt.AlphaComposite.SrcOver);
			g.drawImage(backdrop, 0, 0, null);
			// reading pages get a darker backdrop than the play page
			if (!playBackdrop) {
				g.setColor(Ui.alpha(new Color(8, 9, 14), 150));
				g.fillRect(SIDE, 0, PW, H);
			}
			g.setColor(Ui.alpha(Ui.BG, 218));
			g.fillRect(0, 0, SIDE, H);
			pill.paint(g);
			g.setColor(Ui.alpha(Color.WHITE, 16));
			g.fillRect(SIDE, 0, 1, H);
			Ui.logo(g, 24, 22, 22, Ui.ACCENT);
			g.setFont(Ui.title(19f));
			g.setColor(Ui.TEXT);
			g.drawString("AETHER", 56, 40);
			g.setFont(Ui.bold(9.5f));
			g.setColor(Ui.DIM);
			g.drawString("L A U N C H E R", 57, 54);
			g.drawString("В Е Р С И И", 24, 100);

			boolean installed = ready();
			g.setColor(Ui.alpha(Ui.ACCENT, 38));
			g.fillRoundRect(14, 112, SIDE - 28, 56, 16, 16);
			g.setColor(Ui.alpha(Ui.ACCENT, 130));
			g.drawRoundRect(14, 112, SIDE - 29, 55, 16, 16);
			g.setFont(Ui.bold(15f));
			g.setColor(Ui.TEXT);
			g.drawString(ver.mc(), 28, 136);
			g.setColor(installed ? Ui.OK : Ui.DIM);
			g.fillOval(28, 147, 7, 7);
			g.setFont(Ui.body(11.5f));
			g.setColor(Ui.MUTED);
			g.drawString(installed ? "установлена" : "не установлена", 41, 155);
			g.setColor(Ui.DIM);

			long games = playingCount();
			boolean playing = games > 0;
			g.setColor(playing ? Ui.OK : Ui.DIM);
			g.fillOval(24, H - 33, 7, 7);
			g.setColor(Ui.MUTED);
			g.drawString(playing ? (games == 1 ? "Игра запущена" : "Запущено игр: " + games) : "Свой запуск  ·  Java " + Runtime.version().feature(), 38, H - 26);

			g.setFont(Ui.body(12.5f));
			g.setColor(statusColor);
			g.drawString(Ui.fit(busy && status.isEmpty() ? "Работаю…" : status, g.getFontMetrics(), PW - 56), SIDE + 28, H - 22);

			g.setColor(Ui.alpha(Color.WHITE, 28));
			g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, W - 1, H - 1, 22, 22));
			g.setComposite(java.awt.AlphaComposite.DstIn);
			g.drawImage(shape, 0, 0, null);
			g.dispose();
			if (dirty != null) g0.drawImage(frame, dirty.x, dirty.y, dirty.x + dirty.width, dirty.y + dirty.height, dirty.x, dirty.y, dirty.x + dirty.width, dirty.y + dirty.height, null);
			else g0.drawImage(frame, 0, 0, null);
		}

		private BufferedImage frame, shape;
	}

	/** A local port the running launcher listens on; a second copy knocks there and closes itself. */
	private static final int PORT = 45781;

	/**
	 * Whether this is the only launcher. If one is already open, it is asked to show its window and this copy quits:
	 * two launchers would fight over the same game folders and settings.
	 */
	private static boolean single() {
		try {
			java.net.ServerSocket server = new java.net.ServerSocket(PORT, 4, java.net.InetAddress.getLoopbackAddress());
			Thread t = new Thread(() -> {
				while (true) {
					try (java.net.Socket ignored = server.accept()) {
						SwingUtilities.invokeLater(() -> {
							if (instance == null) return;
							instance.setState(NORMAL);
							instance.toFront();
							instance.requestFocus();
						});
					} catch (java.io.IOException e) {
						return;
					}
				}
			}, "aether-single");
			t.setDaemon(true);
			t.start();
			return true;
		} catch (java.io.IOException busy) {
			try (java.net.Socket knock = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), PORT)) {
				return false;
			} catch (java.io.IOException nobody) {
				// the port is taken by something else: better two launchers than none
				return true;
			}
		}
	}

	public static void main(String[] args) {
		System.setProperty("awt.useSystemAAFontSettings", "on");
		// nothing the launcher does wrong should vanish silently: it is written down and shown in the console tab
		Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
			record(e);
			if (instance != null) SwingUtilities.invokeLater(() -> {
				instance.consolePage.trace(e);
				instance.say("Ошибка в лаунчере. Подробности на вкладке «Консоль» и в файле launcher.log", Ui.BAD);
			});
		});
		// "--analyze file.jfr" prints where the time went in a recorded session
		if (args.length >= 2 && args[0].equals("--analyze")) {
			try {
				System.out.println(Profile.analyze(Path.of(args[1])));
			} catch (Exception e) {
				e.printStackTrace();
				System.exit(1);
			}
			System.exit(0);
		}
		// dev: "--export <profile|-> <file>" and "--import <file>" check the profile files without the window
		if (args.length >= 2 && (args[0].equals("--export") || args[0].equals("--import"))) {
			try {
				Installer in = new Installer(VERSIONS.get(0).mc(), VERSIONS.get(0).loader());
				if (args[0].equals("--export")) {
					in.profile = args[1].equals("-") ? "" : args[1];
					ProfileFile.export(in, args[1], java.util.Map.of("memory", "2048"), Path.of(args[2]), System.out::println);
				} else {
					System.out.println("imported as " + ProfileFile.importFrom(Path.of(args[1]), Installer.profiles(), System.out::println).name());
				}
			} catch (Exception e) {
				e.printStackTrace();
				System.exit(1);
			}
			System.exit(0);
		}
		// dev: "--new-profile <name> [light]" makes a profile from the main one
		if (args.length >= 2 && args[0].equals("--new-profile")) {
			try {
				new Installer(VERSIONS.get(0).mc(), VERSIONS.get(0).loader()).createProfile(args[1], args.length > 2 && args[2].equals("light"), System.out::println);
			} catch (Exception e) {
				e.printStackTrace();
				System.exit(1);
			}
			System.exit(0);
		}
		// dev: "--prepare" fetches the game files and prints the command line; "--run <nick>" also starts the game and
		// prints its output until it has been quiet for a while
		if (args.length >= 1 && (args[0].equals("--prepare") || args[0].equals("--run"))) {
			Ver v = VERSIONS.get(0);
			try {
				Installer in = new Installer(v.mc(), v.loader());
				// dev: -Daether.profile=<name> runs another profile
				in.profile = System.getProperty("aether.profile", "");
				Game g = new Game(v.mc(), v.loader(), Installer.home(), in.game());
				Game.Ready ready = g.prepare(System.out::println);
				// dev: -Daether.world=<folder> goes straight into a world, -Daether.bench=<seconds> measures the frame rate there
				String jvm = Installer.DEFAULT_JVM + (System.getProperty("aether.bench") == null ? "" : " -Daether.bench=" + System.getProperty("aether.bench"));
				Game.Options o = new Game.Options(args.length > 1 ? args[1] : "Player", Installer.defaultMemoryMb(), jvm, "1280", "720", false, true, args.length > 2 ? Path.of(args[2]) : null, System.getProperty("aether.world"));
				List<String> cmd = g.command(ready, o);
				System.out.println("classpath entries: " + ready.classpath().size() + ", command length: " + String.join(" ", cmd).length());
				if (args[0].equals("--run")) {
					in.syncClient();
					Process p = g.start(ready, o, true);
					System.out.println("pid " + p.pid());
					try (var r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
						String line;
						while ((line = r.readLine()) != null) {
							if (line.startsWith("[")) System.out.println(line);
							// a measurement runs to the end: its result is the last thing the game says
							if (line.contains("Sound engine started") && System.getProperty("aether.bench") == null) break;
						}
					}
					if (System.getProperty("aether.bench") != null) p.waitFor();
					System.out.println(p.isAlive() ? "GAME IS UP" : "GAME EXITED " + p.exitValue());
				}
			} catch (Exception e) {
				e.printStackTrace();
				System.exit(1);
			}
			System.exit(0);
		}
		if (args.length == 0 && !single()) return;
		SwingUtilities.invokeLater(() -> {
			Launcher l = new Launcher();
			// the window comes up softly instead of popping in
			boolean soft = args.length == 0;
			if (soft) try {
				l.setOpacity(0f);
			} catch (Exception e) {
				soft = false;
			}
			l.setVisible(true);
			if (soft) {
				long born = System.nanoTime();
				Timer in = new Timer(12, null);
				in.addActionListener(e -> {
					float p = Math.min(1, (System.nanoTime() - born) / 1e6f / 320);
					l.setOpacity(Ease.smooth(p));
					if (p >= 1) in.stop();
				});
				in.start();
			}
			if (l.ready()) l.autostart();
			l.discordLoop();
			// dev: "--shot file.png [mods|catalog|packs|settings|project id]" renders the window to a file and exits
			if (args.length >= 2 && args[0].equals("--shot")) {
				String view = args.length > 2 ? args[2] : "";
				int tab = view.equals("crashtest") ? CONSOLE : List.of("", "mods", "catalog", "packs", "console", "settings", "shaders", "worlds", "shots").indexOf(view);
				if (l.ready() && !view.isEmpty()) l.go(tab >= 0 ? new Nav(tab, null, null) : new Nav(CATALOG, view, null));
				if (view.equals("crashtest")) {
					try {
						Path log = l.installer.game().resolve("logs").resolve("latest.log");
						l.consolePage.problem(l.analyze(Files.readString(log), null, log, 1));
					} catch (Exception ex) {
						ex.printStackTrace();
					}
				}
				Timer shot = new Timer(tab == CATALOG || tab < 0 ? 7000 : 800, e -> {
					if (args.length > 3) {
						l.detailPage.scroll.getVerticalScrollBar().setValue(Integer.parseInt(args[3]));
						l.detailPage.scroll.validate();
					}
					BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
					Graphics2D g = img.createGraphics();
					l.root.paint(g);
					g.dispose();
					try {
						ImageIO.write(img, "png", new File(args[1]));
					} catch (Exception ex) {
						ex.printStackTrace();
					}
					System.exit(0);
				});
				shot.setRepeats(false);
				shot.start();
			}
		});
	}
}
