package dev.aether.launcher;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JScrollBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Look of the launcher: the client's Midnight theme, its fonts, and a few hand-painted controls. */
final class Ui {
	static final Color BG = new Color(0x0E1016), CARD = new Color(0x171A24), LINE = new Color(0x2A2E3A), TEXT = Color.WHITE,
			MUTED = new Color(0xA4A8B4), DIM = new Color(0x686B76), ACCENT = new Color(0x8A5CFF), OK = new Color(0x5FE0B8), BAD = new Color(0xEF6B6B);
	private static final Map<String, Font> FONTS = new HashMap<>();

	private Ui() {
	}

	private static Font font(String file, float size) {
		Font base = FONTS.computeIfAbsent(file, f -> {
			try (InputStream in = Ui.class.getResourceAsStream("/font/" + f)) {
				Font created = Font.createFont(Font.TRUETYPE_FONT, in);
				// registered so that HTML text (mod descriptions) can use it by family name
				java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(created);
				return created;
			} catch (Exception e) {
				return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
			}
		});
		return base.deriveFont(size);
	}

	static Font body(float size) {
		return font("inter_medium.ttf", size);
	}

	static Font bold(float size) {
		return font("inter_semibold.ttf", size);
	}

	static Font title(float size) {
		return font("space_grotesk_bold.ttf", size);
	}

	static Graphics2D aa(Graphics g) {
		Graphics2D g2 = (Graphics2D) g;
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		return g2;
	}

	static Color alpha(Color c, int a) {
		return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
	}

	static Color mix(Color a, Color b, float t) {
		return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
				Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t), Math.round(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t));
	}

	/** The client's mark: an open "A". */
	static void logo(Graphics2D g, float x, float y, float size, Color color) {
		float s = size / 24f;
		Path2D.Float p = new Path2D.Float();
		float[][] pts = {{12, 0.4f}, {23.8f, 22.4f}, {18.6f, 22.4f}, {12, 10}, {5.4f, 22.4f}, {0.2f, 22.4f}};
		p.moveTo(x + pts[0][0] * s, y + pts[0][1] * s);
		for (int i = 1; i < pts.length; i++) p.lineTo(x + pts[i][0] * s, y + pts[i][1] * s);
		p.closePath();
		g.setColor(color);
		g.fill(p);
	}

	/** Cuts text with an ellipsis so it fits the width. */
	static String fit(String s, FontMetrics fm, int width) {
		if (fm.stringWidth(s) <= width) return s;
		while (s.length() > 1 && fm.stringWidth(s + "…") > width) s = s.substring(0, s.length() - 1);
		return s.trim() + "…";
	}

	enum Kind {PRIMARY, GLASS, TAB, CHIP, ICON}

	/** A pill button with a soft hover. */
	static final class Btn extends JComponent {
		String text;
		final Kind kind;
		boolean selected;
		/** A chip whose game is running: a green dot before the name. */
		boolean live;
		private float hover;
		private boolean over, pressed;
		private final Timer anim;
		private Runnable action;

		Btn(String text, Kind kind, Runnable action) {
			this.text = text;
			this.kind = kind;
			this.action = action;
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			anim = new Timer(15, e -> {
				float target = over && isEnabled() ? 1 : 0;
				hover += (target - hover) * 0.3f;
				if (Math.abs(target - hover) < 0.02f) {
					hover = target;
					((Timer) e.getSource()).stop();
				}
				repaint();
			});
			addMouseListener(new MouseAdapter() {
				@Override
				public void mouseEntered(MouseEvent e) {
					over = true;
					anim.start();
				}

				@Override
				public void mouseExited(MouseEvent e) {
					over = false;
					anim.start();
				}

				@Override
				public void mousePressed(MouseEvent e) {
					pressed = true;
					repaint();
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					pressed = false;
					repaint();
					if (isEnabled() && contains(e.getPoint()) && Btn.this.action != null) Btn.this.action.run();
				}
			});
		}

		void set(String text, Runnable action) {
			this.text = text;
			this.action = action;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = aa(g0);
			int w = getWidth(), h = getHeight();
			float off = isEnabled() ? 1 : 0.45f;
			switch (kind) {
				case PRIMARY -> {
					g.setColor(alpha(mix(ACCENT, Color.WHITE, hover * 0.14f), (int) (255 * off)));
					g.fillRoundRect(0, 0, w, h, h, h);
					g.setFont(bold(15f));
				}
				case GLASS -> {
					// a dark glass under the light one, so the button holds its own over the bright aurora
					g.setColor(alpha(new Color(10, 8, 20), (int) (190 * off)));
					g.fillRoundRect(0, 0, w, h, h, h);
					g.setColor(alpha(mix(Color.WHITE, ACCENT, hover * 0.35f), (int) ((14 + hover * 26) * off)));
					g.fillRoundRect(0, 0, w, h, h, h);
					g.setColor(alpha(Color.WHITE, (int) ((48 + hover * 30) * off)));
					g.drawRoundRect(0, 0, w - 1, h - 1, h, h);
					g.setFont(body(13f));
				}
				case TAB -> {
					// the chosen tab's light is drawn by the window, so it can slide between tabs
					if (!selected && hover > 0) {
						g.setColor(alpha(Color.WHITE, (int) (hover * 16)));
						g.fillRoundRect(0, 0, w, h, h, h);
					}
					g.setFont(bold(13f));
				}
				case CHIP -> {
					// lit like the chosen version in the sidebar, so the profile in use reads at a glance
					if (selected) {
						g.setColor(alpha(ACCENT, 38));
						g.fillRoundRect(0, 0, w, h, h, h);
						g.setColor(alpha(ACCENT, 130));
						g.drawRoundRect(0, 0, w - 1, h - 1, h, h);
					} else if (hover > 0) {
						g.setColor(alpha(Color.WHITE, (int) (hover * 16)));
						g.fillRoundRect(0, 0, w, h, h, h);
					}
					g.setFont(bold(13f));
				}
				case ICON -> {
					if (hover > 0) {
						g.setColor(alpha("✕".equals(text) ? BAD : Color.WHITE, (int) (hover * ("✕".equals(text) ? 200 : 26))));
						g.fillRoundRect(0, 0, w, h, 10, 10);
					}
					g.setFont(body(13f));
				}
			}
			// a pressed button sinks a little
			if (pressed && isEnabled() && (kind == Kind.PRIMARY || kind == Kind.GLASS)) {
				g.setColor(alpha(Color.BLACK, 46));
				g.fillRoundRect(0, 0, w, h, h, h);
			}
			if (kind == Kind.ICON) {
				// drawn, not typed: the fonts have no glyphs for window buttons
				g.setColor(TEXT);
				g.setStroke(new java.awt.BasicStroke(1.4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				float cx = w / 2f, cy = h / 2f, r = 4.5f;
				if ("✕".equals(text)) {
					g.draw(new java.awt.geom.Line2D.Float(cx - r, cy - r, cx + r, cy + r));
					g.draw(new java.awt.geom.Line2D.Float(cx - r, cy + r, cx + r, cy - r));
				} else {
					g.draw(new java.awt.geom.Line2D.Float(cx - r, cy, cx + r, cy));
				}
				return;
			}
			Color fg = (kind == Kind.TAB || kind == Kind.CHIP) && !selected ? mix(MUTED, TEXT, hover) : TEXT;
			FontMetrics fm = g.getFontMetrics();
			int dot = live ? 12 : 0;
			String s = fit(text, fm, w - 16 - dot);
			float x = (w - fm.stringWidth(s) - dot) / 2f;
			if (live) {
				g.setColor(alpha(OK, (int) (255 * off)));
				g.fillOval(Math.round(x), h / 2 - 3, 6, 6);
			}
			g.setColor(alpha(fg, (int) (255 * off)));
			g.drawString(s, x + dot, (h - fm.getHeight()) / 2f + fm.getAscent());
		}
	}

	/**
	 * A list of actions dropped under a button: the launcher's card with a glass wash on the row under the pointer.
	 * Pressing the same button again, clicking anywhere else or Esc puts it away.
	 */
	static final class Menu extends JComponent {
		record Item(String label, Runnable action, boolean enabled) {
		}

		private static final int ROW = 32, INSET = 4, SIDE = 14;
		private static Menu open;

		private final JComponent anchor;
		private final List<Item> items;
		private final AWTEventListener outside = this::outside;
		private int hovered = -1;

		private Menu(JComponent anchor, List<Item> items) {
			this.anchor = anchor;
			this.items = items;
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			MouseAdapter mouse = new MouseAdapter() {
				@Override
				public void mouseMoved(MouseEvent e) {
					int row = row(e.getY());
					if (row != hovered) {
						hovered = row;
						repaint();
					}
				}

				@Override
				public void mouseExited(MouseEvent e) {
					hovered = -1;
					repaint();
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					int row = row(e.getY());
					if (row < 0 || !items.get(row).enabled()) return;
					close();
					items.get(row).action().run();
				}
			};
			addMouseListener(mouse);
			addMouseMotionListener(mouse);
		}

		static void toggle(JComponent anchor, List<Item> items) {
			boolean same = open != null && open.anchor == anchor;
			close();
			if (same) return;
			JLayeredPane layer = SwingUtilities.getRootPane(anchor).getLayeredPane();
			Menu menu = new Menu(anchor, items);
			FontMetrics fm = anchor.getFontMetrics(body(13f));
			int width = anchor.getWidth();
			for (Item item : items) width = Math.max(width, fm.stringWidth(item.label()) + 2 * (SIDE + INSET));
			Point at = SwingUtilities.convertPoint(anchor, 0, anchor.getHeight() + 6, layer);
			menu.setBounds(at.x, at.y, width, items.size() * ROW + 2 * INSET);
			layer.add(menu, JLayeredPane.POPUP_LAYER);
			Toolkit.getDefaultToolkit().addAWTEventListener(menu.outside, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
			open = menu;
			menu.repaint();
		}

		static void close() {
			if (open == null) return;
			Menu menu = open;
			open = null;
			Toolkit.getDefaultToolkit().removeAWTEventListener(menu.outside);
			java.awt.Container parent = menu.getParent();
			if (parent == null) return;
			Rectangle area = menu.getBounds();
			parent.remove(menu);
			parent.repaint(area.x, area.y, area.width, area.height);
		}

		private int row(int y) {
			int row = (y - INSET) / ROW;
			return y < INSET || row >= items.size() ? -1 : row;
		}

		private void outside(AWTEvent event) {
			if (event instanceof KeyEvent key) {
				if (key.getID() == KeyEvent.KEY_PRESSED && key.getKeyCode() == KeyEvent.VK_ESCAPE) close();
				return;
			}
			if (!(event instanceof MouseEvent mouse) || mouse.getID() != MouseEvent.MOUSE_PRESSED) return;
			java.awt.Component source = mouse.getComponent();
			// presses on the menu are its own; on the button, the button's action does the closing
			if (source == null || SwingUtilities.isDescendingFrom(source, this) || SwingUtilities.isDescendingFrom(source, anchor)) return;
			close();
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = aa(g0);
			int w = getWidth(), h = getHeight();
			g.setColor(alpha(CARD, 250));
			g.fillRoundRect(0, 0, w, h, 12, 12);
			g.setColor(alpha(Color.WHITE, 34));
			g.drawRoundRect(0, 0, w - 1, h - 1, 12, 12);
			g.setFont(body(13f));
			FontMetrics fm = g.getFontMetrics();
			for (int i = 0; i < items.size(); i++) {
				Item item = items.get(i);
				int y = INSET + i * ROW;
				if (i == hovered && item.enabled()) {
					g.setColor(alpha(Color.WHITE, 18));
					g.fillRoundRect(INSET, y, w - 2 * INSET, ROW, 8, 8);
				}
				g.setColor(item.enabled() ? TEXT : alpha(TEXT, 115));
				g.drawString(item.label(), INSET + SIDE, y + (ROW - fm.getHeight()) / 2f + fm.getAscent());
			}
		}
	}

	/** An on/off switch. */
	static final class Toggle extends JComponent {
		boolean on;
		private float pos;
		private final Timer anim;

		Toggle(boolean on, Runnable changed) {
			this.on = on;
			pos = on ? 1 : 0;
			setPreferredSize(new Dimension(34, 20));
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			anim = new Timer(15, e -> {
				float target = this.on ? 1 : 0;
				pos += (target - pos) * 0.35f;
				if (Math.abs(target - pos) < 0.02f) {
					pos = target;
					((Timer) e.getSource()).stop();
				}
				// the whole switch in one go: a deferred repaint of a see-through window can be split into strips, and a
				// strip drawn a frame late showed as a line across the middle
				paintImmediately(0, 0, getWidth(), getHeight());
			});
			addMouseListener(new MouseAdapter() {
				@Override
				public void mouseReleased(MouseEvent e) {
					if (!isEnabled()) return;
					Toggle.this.on = !Toggle.this.on;
					anim.start();
					changed.run();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = aa(g0);
			int w = getWidth(), h = getHeight();
			g.setColor(mix(new Color(0x30343F), ACCENT, pos));
			g.fillRoundRect(0, 0, w, h, h, h);
			g.setColor(isEnabled() ? Color.WHITE : MUTED);
			float d = h - 6, x = 3 + (w - d - 6) * pos;
			g.fill(new java.awt.geom.Ellipse2D.Float(x, 3, d, d));
		}
	}

	/** A thin, borderless scrollbar. */
	static void slim(JScrollBar bar) {
		bar.setPreferredSize(new Dimension(8, 8));
		bar.setOpaque(false);
		bar.setUnitIncrement(24);
		bar.setUI(new BasicScrollBarUI() {
			private JButton none() {
				JButton b = new JButton();
				b.setPreferredSize(new Dimension(0, 0));
				return b;
			}

			@Override
			protected JButton createDecreaseButton(int o) {
				return none();
			}

			@Override
			protected JButton createIncreaseButton(int o) {
				return none();
			}

			@Override
			protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
			}

			@Override
			protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
				Graphics2D g2 = aa(g);
				g2.setColor(alpha(Color.WHITE, isDragging ? 90 : 50));
				g2.fillRoundRect(r.x + 2, r.y, r.width - 4, r.height, 4, 4);
			}
		});
	}
}
