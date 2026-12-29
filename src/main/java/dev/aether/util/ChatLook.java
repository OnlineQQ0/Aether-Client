package dev.aether.util;

import dev.aether.config.ConfigManager;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ChatPlus;
import dev.aether.ui.Draw;
import dev.aether.ui.Quads;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;

/**
 * How Chat+ draws the chat: heads beside the messages, one plate under all of them, and new messages that glide in. It
 * stands between the game's chat and whatever that writes on, the screen or the search for what is under the mouse, so
 * a click lands where the text is drawn. The game goes on deciding which lines there are and how strong each one is.
 */
public final class ChatLook implements ChatComponent.ChatGraphicsAccess {
	/** A head and the gap after it. */
	public static final int HEAD = 10;
	private static final long GLIDE = 180_000_000, BURST = 250_000_000;
	/** Lines that glide in at once; when more come, they are simply there. */
	private static final int MOST = 3;
	/** The plate is a little larger than the lines, and stands where the input line begins. */
	private static final int MARGIN = 2;
	private static final Consumer<Matrix3x2f> INDENT = pose -> pose.translate(HEAD, 0), OUTDENT = pose -> pose.translate(-HEAD, 0), OFF_THE_EDGE = pose -> pose.translate(MARGIN, 0);

	private enum Part {GROUNDS, LINES, REST}

	private record Fresh(int lines, long at) {
	}

	private final List<GuiMessage.Line> all;
	private ChatComponent.ChatGraphicsAccess real;
	/** Null while the text under the mouse is looked for. */
	private GuiGraphics graphics;
	private Part part = Part.REST;
	private boolean glass, indented;
	/** The bottom of the chat, the height of a line, where its text begins, how wide it is and how far it is scrolled. */
	private int bottom, step, text, width, scroll;
	private float opacity;
	/** The plate as the lines ask for it: how many of them it holds, and how strong it is. */
	private float plateLines, plateAlpha;

	/** Messages that came in within the last moment, the newest first. */
	private final ArrayDeque<Fresh> fresh = new ArrayDeque<>();
	/** By how many lines the chat was still too low when the last message came in. */
	private float low;
	private long lowAt, burstEnd;
	private long now;

	public ChatLook(List<GuiMessage.Line> lines) {
		all = lines;
	}

	// ------------------------------------------------------------------ messages coming in

	/** The newest message has added its lines at the bottom, maybe in place of the lines of the one it repeats. */
	public void arrived(int added, int gone) {
		now = System.nanoTime();
		if (gone > 0) {
			if (added != gone) settle();
			return;
		}
		forgetOld();
		float still = shift();
		if (now < burstEnd || still + added > MOST) {
			settle();
			burstEnd = now + BURST;
			return;
		}
		fresh.addFirst(new Fresh(added, now));
		low = still + added;
		lowAt = now;
	}

	/** Everything is where it belongs at once. */
	public void settle() {
		fresh.clear();
		low = 0;
	}

	private void forgetOld() {
		while (!fresh.isEmpty() && now - fresh.peekLast().at >= GLIDE) fresh.removeLast();
	}

	/** By how many lines the chat is too low right now. */
	private float shift() {
		if (low == 0) return 0;
		float left = 1 - Math.min(1, (now - lowAt) / (float) GLIDE);
		return low * left * left * left;
	}

	private float shown(int line) {
		if (fresh.isEmpty()) return 1;
		int below = 0;
		for (Fresh message : fresh) {
			below += message.lines;
			if (line >= below) continue;
			float left = 1 - Math.min(1, (now - message.at) / (float) GLIDE);
			return 1 - left * left;
		}
		return 1;
	}

	// ------------------------------------------------------------------ a frame

	/** Whether lines are on their way in and would stick out below the chat. */
	public boolean moving() {
		if (fresh.isEmpty()) return false;
		now = System.nanoTime();
		forgetOld();
		if (fresh.isEmpty()) low = 0;
		return !fresh.isEmpty();
	}

	/** Below this nothing of the chat is drawn while it moves, in units of the screen. */
	public static int edge(int height, float scale) {
		return Mth.ceil((Mth.floor((height - 40) / scale) + MARGIN) * scale);
	}

	public ChatLook over(ChatComponent.ChatGraphicsAccess real, GuiGraphics graphics) {
		this.real = real;
		this.graphics = graphics;
		part = Part.REST;
		glass = ModuleManager.CHAT_PLUS.glass();
		return this;
	}

	public void grounds(int bottom, int step, int text, int width, int scroll) {
		this.bottom = bottom;
		this.step = step;
		this.text = text;
		this.width = width;
		this.scroll = scroll;
		opacity = Minecraft.getInstance().options.textBackgroundOpacity().get().floatValue();
		plateLines = plateAlpha = 0;
		part = Part.GROUNDS;
		if (!glass) lower(1);
	}

	public void groundsDone() {
		part = Part.REST;
		if (!glass) lower(-1);
		else if (graphics != null && plateAlpha > 0) {
			float top = bottom - (plateLines - shift()) * step - MARGIN;
			// the letters are the server's, in colours made for a dark ground: the plate is dark in the light theme too
			int ground = ConfigManager.THEME.light() ? 0x181B24 : ConfigManager.THEME.base.sidebar;
			if (top < bottom + MARGIN) Draw.round(graphics, -4f, top, width + 8, bottom + MARGIN, 4, ARGB.color(plateAlpha, ground));
		}
	}

	public void lines() {
		part = Part.LINES;
		indented = false;
		lower(1);
	}

	public void linesDone() {
		indent(false);
		lower(-1);
		part = Part.REST;
	}

	private void lower(int by) {
		float down = shift() * step * by;
		if (down != 0) real.updatePose(pose -> pose.translate(0, down));
	}

	private void indent(boolean head) {
		if (head == indented) return;
		indented = head;
		real.updatePose(head ? INDENT : OUTDENT);
	}

	// ------------------------------------------------------------------ what the game writes

	@Override
	public void updatePose(Consumer<Matrix3x2f> change) {
		real.updatePose(change);
		if (glass) real.updatePose(OFF_THE_EDGE);
	}

	@Override
	public void fill(int x1, int y1, int x2, int y2, int color) {
		if (part != Part.GROUNDS) {
			real.fill(x1, y1, x2, y2, color);
			return;
		}
		float shown = shown((bottom - y2) / step + scroll), alpha = (color >>> 24) / 255f;
		if (!glass) {
			real.fill(x1, y1, x2, y2, shown == 1 ? color : Draw.alpha(color, shown));
			return;
		}
		if (opacity == 0) return;
		// the plate gets shorter only once the text of its uppermost line is as good as gone
		plateLines += Math.min(1, alpha / opacity * 6);
		plateAlpha = Math.max(plateAlpha, alpha * shown);
	}

	@Override
	public boolean handleMessage(int y, float alpha, FormattedCharSequence content) {
		int at = part == Part.LINES ? (bottom - text - y) / step + scroll : -1;
		if (at < 0 || at >= all.size()) return real.handleMessage(y, alpha, content);
		float shown = alpha * shown(at);
		ChatFace face = ChatFace.of(all.get(at));
		PlayerInfo writer = face.aether$writer();
		indent(false);
		if (writer != null) {
			if (graphics != null && face.aether$headed()) head(writer, y, shown);
			indent(true);
		}
		return real.handleMessage(y, shown, content);
	}

	/** The face and what the skin wears over it. */
	private void head(PlayerInfo writer, int y, float alpha) {
		AbstractTexture skin = Minecraft.getInstance().getTextureManager().getTexture(writer.getSkin().body().texturePath());
		Quads head = new Quads(graphics, TextureSetup.singleTexture(skin.getTextureView(), skin.getSampler()), 2);
		int color = ARGB.white(alpha);
		head.add(0, y, 8, y + 8, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, color);
		head.add(0, y, 8, y + 8, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f, color);
		head.submit(graphics);
	}

	@Override
	public void handleTag(int x1, int y1, int x2, int y2, float alpha, GuiMessageTag tag) {
		int back = indented ? HEAD : 0;
		alpha *= shown((bottom - y2) / step + scroll);
		// a bar at the very edge of the plate would stick out of its corners
		if (glass) real.handleTag(x1 + 1 - back, y1 + 1, x2 - back, y2 - 1, alpha, tag);
		else real.handleTag(x1 - back, y1, x2 - back, y2, alpha, tag);
	}

	@Override
	public void handleTagIcon(int x, int y, boolean lit, GuiMessageTag tag, GuiMessageTag.Icon icon) {
		real.handleTagIcon(x, y, lit, tag, icon);
	}

	/** Whether Chat+ draws the chat in a way of its own. */
	public static boolean wanted() {
		ChatPlus chat = ModuleManager.CHAT_PLUS;
		return chat != null && chat.isEnabled() && chat.ownLook();
	}
}
