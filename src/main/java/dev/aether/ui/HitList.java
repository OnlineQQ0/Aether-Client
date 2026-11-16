package dev.aether.ui;

import java.util.ArrayList;
import java.util.List;

/** Clickable areas and scroll regions registered while drawing a frame. */
public final class HitList {
	public interface Click {
		void click(double mx, double my, int button);
	}

	public record Hit(int x1, int y1, int x2, int y2, Click click) {
		boolean contains(double mx, double my) {
			return mx >= x1 && mx < x2 && my >= y1 && my < y2;
		}
	}

	public record Scroll(int x1, int y1, int x2, int y2, java.util.function.DoubleConsumer by) {
	}

	private List<Hit> building = new ArrayList<>();
	private List<Hit> active = new ArrayList<>();
	private List<Scroll> scrollBuilding = new ArrayList<>();
	private List<Scroll> scrollActive = new ArrayList<>();
	private int[] clip;
	private int overlayStart = Integer.MAX_VALUE;
	private int overlayStartActive = Integer.MAX_VALUE;
	public double mouseX, mouseY;
	/** Menu scale, for converting back to real screen coordinates (tooltips). */
	public float scale = 1;
	public Widgets.DragHandler dragging;

	public void begin(double mouseX, double mouseY) {
		this.mouseX = mouseX;
		this.mouseY = mouseY;
		building = new ArrayList<>();
		scrollBuilding = new ArrayList<>();
		clip = null;
		overlayStart = Integer.MAX_VALUE;
	}

	public void end() {
		active = building;
		scrollActive = scrollBuilding;
		overlayStartActive = overlayStart;
	}

	/** Areas registered after this belong to the overlay (dropdowns). */
	public void beginOverlay() {
		clip = null;
		overlayStart = building.size();
	}

	/** Only the overlay's own areas react while it is open. */
	public void clickOverlay(double mx, double my, int button) {
		for (int i = active.size() - 1; i >= overlayStartActive && i >= 0; i--) {
			Hit h = active.get(i);
			if (h.contains(mx, my)) {
				h.click.click(mx, my, button);
				return;
			}
		}
	}

	public void clip(int x1, int y1, int x2, int y2) {
		clip = new int[]{x1, y1, x2, y2};
	}

	public void unclip() {
		clip = null;
	}

	public void add(int x1, int y1, int x2, int y2, Click click) {
		if (clip != null) {
			x1 = Math.max(x1, clip[0]);
			y1 = Math.max(y1, clip[1]);
			x2 = Math.min(x2, clip[2]);
			y2 = Math.min(y2, clip[3]);
		}
		if (x2 <= x1 || y2 <= y1) return;
		building.add(new Hit(x1, y1, x2, y2, click));
	}

	public void scroll(int x1, int y1, int x2, int y2, java.util.function.DoubleConsumer by) {
		scrollBuilding.add(new Scroll(x1, y1, x2, y2, by));
	}

	public boolean hovered(int x1, int y1, int x2, int y2) {
		if (clip != null && !(mouseX >= clip[0] && mouseX < clip[2] && mouseY >= clip[1] && mouseY < clip[3])) return false;
		return mouseX >= x1 && mouseX < x2 && mouseY >= y1 && mouseY < y2;
	}

	/** Last registered area wins, so things drawn on top get the click. */
	public boolean click(double mx, double my, int button) {
		for (int i = active.size() - 1; i >= 0; i--) {
			Hit h = active.get(i);
			if (h.contains(mx, my)) {
				h.click.click(mx, my, button);
				return true;
			}
		}
		return false;
	}

	public boolean scrollAt(double mx, double my, double amount) {
		for (int i = scrollActive.size() - 1; i >= 0; i--) {
			Scroll s = scrollActive.get(i);
			if (mx >= s.x1() && mx < s.x2() && my >= s.y1() && my < s.y2()) {
				s.by().accept(amount);
				return true;
			}
		}
		return false;
	}
}
