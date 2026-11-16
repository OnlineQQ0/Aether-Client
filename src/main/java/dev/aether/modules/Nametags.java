package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.util.Projection;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Player name tags drawn in the menu's style instead of the vanilla ones: name (with friend color, totem pops,
 * timers), health, ping, and the armor and items they hold.
 */
public class Nametags extends Module {
	private static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
	private static final EquipmentSlot[] GEAR = {EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND};

	private final BoolSetting health = bool("health", "Health", true);
	private final BoolSetting ping = bool("ping", "Ping", true);
	private final BoolSetting items = bool("items", "Armor and held items", true);
	private final BoolSetting throughWalls = bool("through_walls", "Show through walls", false);
	private final NumberSetting size = number("size", "Size", 1, 0.5, 2, 0.05, "x");
	private final NumberSetting background = number("background", "Background opacity", 60, 0, 100, 5, "%");
	private final NumberSetting range = number("range", "Max distance", 64, 8, 128, 4, "m");
	private final ModeSetting crowd = mode("crowd", "Overlapping tags", "Fade", "Fade", "Hide", "Show all");
	private final NumberSetting detailRange = number("detail_range", "Ping and gear only closer than", 16, 4, 128, 2, "m");
	private final NumberSetting max = number("max", "At most", 20, 1, 60, 1, "");

	/** A tag to draw this frame. */
	private static final class Tag {
		Player player;
		float x, y, scale;
		boolean details, faded;
		float x1, y1, x2, y2;
	}

	public Nametags() {
		super("nametags", "Nametags", "Clean player tags with health and gear", Category.RENDER, "tag");
	}

	/** Vanilla player name tags step aside while this is on. */
	public boolean hidesVanilla() {
		return isEnabled();
	}

	private boolean visible(Vec3 cam, Vec3 point) {
		var hit = mc.level.clip(new ClipContext(cam, point, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
		return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(cam) >= cam.distanceToSqr(point) - 0.25;
	}

	public void renderHud(GuiGraphics g, float partial) {
		if (!isEnabled() || mc.level == null || mc.options.hideGui) return;
		Vec3 cam = Projection.camera();
		List<Player> players = new ArrayList<>();
		for (Player p : mc.level.players()) {
			if (p == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
			if (p.isInvisibleTo(mc.player) || p.distanceTo(mc.player) > range.get()) continue;
			players.add(p);
		}
		List<Tag> tags = new ArrayList<>();
		float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;
		for (Player p : players) {
			Vec3 head = p.getPosition(partial).add(0, p.getBbHeight() + (p.isCrouching() ? 0.25 : 0.4), 0);
			if (!throughWalls.get() && !visible(cam, head)) continue;
			float[] s = Projection.toScreen(head, g.guiWidth(), g.guiHeight());
			if (s == null || s[0] < -200 || s[0] > g.guiWidth() + 200 || s[1] < -100 || s[1] > g.guiHeight() + 100) continue;
			double dist = head.distanceTo(cam);
			Tag t = new Tag();
			t.player = p;
			t.x = s[0];
			t.y = s[1];
			t.scale = size.floatValue() * (float) Math.max(0.55, Math.min(1.1, 1.25 - dist / 45));
			t.details = dist <= detailRange.get();
			tags.add(t);
		}
		// who gets the space first: the one you're aiming at, then the nearest
		Tag aimed = null;
		float best = 30 * 30;
		for (Tag t : tags) {
			float d = (t.x - cx) * (t.x - cx) + (t.y - cy) * (t.y - cy);
			if (d < best) {
				best = d;
				aimed = t;
			}
		}
		final Tag focus = aimed;
		tags.sort(Comparator.comparingDouble(t -> t == focus ? -1 : t.player.position().distanceToSqr(cam)));
		if (focus != null) focus.details = true;
		List<Tag> placed = new ArrayList<>();
		for (Tag t : tags) {
			if (placed.size() >= max.intValue()) break;
			bounds(t);
			boolean overlaps = false;
			if (!crowd.is("Show all")) {
				for (Tag o : placed) {
					if (!o.faded && t.x1 < o.x2 && t.x2 > o.x1 && t.y1 < o.y2 && t.y2 > o.y1) {
						overlaps = true;
						break;
					}
				}
			}
			if (overlaps) {
				if (crowd.is("Hide")) continue;
				t.faded = true;
				t.details = false;
			}
			placed.add(t);
		}
		// draw back to front: faded and far ones first, so the clear ones end up on top
		for (int i = placed.size() - 1; i >= 0; i--) {
			Tag t = placed.get(i);
			if (t.faded) render(g, t);
		}
		for (int i = placed.size() - 1; i >= 0; i--) {
			Tag t = placed.get(i);
			if (!t.faded) render(g, t);
		}
	}

	/** Screen rectangle a tag will cover. */
	private void bounds(Tag t) {
		int w = width(t.player, t.details);
		boolean gear = t.details && items.get() && hasGear(t.player);
		t.x1 = t.x - (w / 2f + 4) * t.scale;
		t.x2 = t.x + (w / 2f + 4) * t.scale;
		t.y1 = t.y - (gear ? 27 : 13) * t.scale;
		t.y2 = t.y + 1 * t.scale;
	}

	private void render(GuiGraphics g, Tag t) {
		g.pose().pushMatrix();
		g.pose().translate(t.x, t.y);
		g.pose().scale(t.scale, t.scale);
		float before = Draw.pixelScale, fadeBefore = Draw.fade;
		Draw.pixelScale *= t.scale;
		if (t.faded) Draw.fade *= 0.35f;
		draw(g, t.player, t.details);
		Draw.pixelScale = before;
		Draw.fade = fadeBefore;
		g.pose().popMatrix();
	}

	private boolean hasGear(Player p) {
		for (EquipmentSlot slot : GEAR) if (!p.getItemBySlot(slot).isEmpty()) return true;
		return false;
	}

	private String hpText(Player p) {
		float total = p.getHealth() + p.getAbsorptionAmount();
		return total >= 10 ? String.format("%.0f", total) : String.format("%.1f", total);
	}

	private String pingText(Player p) {
		if (!ping.get() || mc.getConnection() == null) return null;
		var info = mc.getConnection().getPlayerInfo(p.getUUID());
		return info == null ? null : info.getLatency() + "ms";
	}

	private int width(Player p, boolean details) {
		int w = Draw.font().width(Component.empty().withStyle(Draw.UI).append(p.getDisplayName()));
		if (health.get()) w += 6 + 10 + Draw.width(hpText(p));
		String pt = details ? pingText(p) : null;
		if (pt != null) w += 6 + Draw.width(pt);
		return w;
	}

	private void draw(GuiGraphics g, Player p, boolean details) {
		Component name = Component.empty().withStyle(Draw.UI).append(p.getDisplayName());
		int nameW = Draw.font().width(name);
		String hp = null;
		int hpColor = 0;
		if (health.get()) {
			hp = hpText(p);
			float frac = Math.min(1, p.getHealth() / Math.max(1, p.getMaxHealth()));
			hpColor = p.getAbsorptionAmount() > 0 ? 0xFFFFD34D : Draw.mix(0xFFFF4D5E, 0xFF5FE0B8, frac);
		}
		String pingText = details ? pingText(p) : null;
		int w = nameW + (hp != null ? 6 + 10 + Draw.width(hp) : 0) + (pingText != null ? 6 + Draw.width(pingText) : 0);
		int x = -w / 2, y = -10;
		int bg = (int) (background.get() * 2.55);
		boolean friend = Friends.isFriend(p);
		if (bg > 0) Draw.round(g, x - 4, y - 3, x + w + 4, y + 11, 3, (bg << 24) | 0x0B0D14);
		if (friend && ModuleManager.FRIEND_HIGHLIGHT.isEnabled()) Draw.outline(g, x - 4, y - 3, x + w + 4, y + 11, 3, 0xC0000000 | ModuleManager.FRIEND_HIGHLIGHT.outlineColor());
		g.drawString(Draw.font(), name, x, y, Draw.fa(0xFFFFFFFF), true);
		int cx = x + nameW;
		if (hp != null) {
			cx += 6;
			g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART, cx, y - 1, 9, 9, Draw.fa(0xFFFFFFFF));
			Draw.textShadow(g, hp, cx + 10, y, hpColor);
			cx += 10 + Draw.width(hp);
		}
		if (pingText != null) Draw.textShadow(g, pingText, cx + 6, y, 0xFF8A8F9C);

		if (details && items.get()) {
			List<ItemStack> gear = new ArrayList<>();
			for (EquipmentSlot slot : GEAR) {
				ItemStack s = p.getItemBySlot(slot);
				if (!s.isEmpty()) gear.add(s);
			}
			if (!gear.isEmpty()) {
				float k = 0.75f;
				int gw = Math.round(gear.size() * 17 * k);
				g.pose().pushMatrix();
				g.pose().translate(-gw / 2f, y - 4 - 16 * k);
				g.pose().scale(k, k);
				for (int i = 0; i < gear.size(); i++) {
					g.renderItem(gear.get(i), i * 17, 0);
					g.renderItemDecorations(Draw.font(), gear.get(i), i * 17, 0);
				}
				g.pose().popMatrix();
			}
		}
	}
}
