package dev.aether.ui;

import dev.aether.config.ConfigManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Full-screen HUD editor: everything {@link HudEditor} does, with hidden elements shown so they can be placed. */
public class HudEditorScreen extends Screen {
	private final Screen parent;
	private final HudEditor editor = new HudEditor(false).onDone(this::onClose);

	public HudEditorScreen(Screen parent) {
		super(Component.literal("HUD"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		ConfigManager.markDirty();
		ConfigManager.saveAll();
		minecraft.setScreen(parent);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		// keep the game visible: the point is to place things over it
		g.fill(0, 0, width, height, 0x30000000);
	}

	@Override
	public void render(GuiGraphics g, int mx, int my, float delta) {
		if (minecraft.player == null) {
			onClose();
			return;
		}
		super.render(g, mx, my, delta);
		editor.render(g, mx, my, width, height);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		editor.mouseClicked(event.x(), event.y(), event.button(), event.hasShiftDown());
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return editor.mouseDragged(event.x(), event.y());
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return editor.mouseReleased(event.x(), event.y());
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
		return editor.mouseScrolled(mx, my, vertical);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ESCAPE && editor.escape()) return true;
		return super.keyPressed(event);
	}
}
