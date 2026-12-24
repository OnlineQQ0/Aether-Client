package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.ItemIcon;
import dev.aether.ui.Label;
import dev.aether.util.Projection;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

	/**
	 * A player's tag. What it says and whether walls hide it is worked out with the ticks; a frame only moves it to where
	 * the player's head is on the screen.
	 */
	private static final class Tag {
		final Player player;
		Component text;
		Label name;
		String hp, ping;
		int hpColor, tick = -1;
		boolean friend, seen;
		final List<ItemIcon> gear = new ArrayList<>(6);
		/** Gear that has a number or a wear bar to show on top of the picture. */
		final List<ItemStack> marks = new ArrayList<>(6);

		float x, y, scale;
		double distance;
		boolean details, faded;
		float x1, y1, x2, y2;

		Tag(Player player) {
			this.player = player;
		}
	}

	private final Map<Integer, Tag> known = new HashMap<>();
	private final List<Tag> tags = new ArrayList<>(), placed = new ArrayList<>();
	private final float[] at = new float[3];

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

	@Override
	public void onTick() {
		// players that left, and everyone after a change of world
		known.values().removeIf(tag -> tag.player.isRemoved() || tag.player.level() != mc.level);
	}

	@Override
	public void onDisable() {
		known.clear();
	}

	/** What the tag says now; once a tick for every player on the screen. */
	private void refresh(Tag t, Vec3 cam, Vec3 head) {
		Player p = t.player;
		t.tick = mc.player.tickCount;
		t.seen = throughWalls.get() || visible(cam, head);
		if (!t.seen) return;
		t.friend = Friends.isFriend(p);
		Component text = Component.empty().withStyle(Draw.UI).append(p.getDisplayName());
		if (!text.equals(t.text)) t.text = text;
		t.name = Label.of(t.text, true);
		if (health.get()) {
			float total = p.getHealth() + p.getAbsorptionAmount();
			t.hp = total >= 10 ? String.valueOf(Math.round(total)) : String.format("%.1f", total);
			t.hpColor = p.getAbsorptionAmount() > 0 ? 0xFFFFD34D : Draw.mix(0xFFFF4D5E, 0xFF5FE0B8, Math.min(1, p.getHealth() / Math.max(1, p.getMaxHealth())));
		} else {
			t.hp = null;
		}
		var info = ping.get() && mc.getConnection() != null ? mc.getConnection().getPlayerInfo(p.getUUID()) : null;
		t.ping = info == null ? null : info.getLatency() + "ms";
		t.gear.clear();
		t.marks.clear();
		if (!items.get() || t.distance > detailRange.get() && !t.details) return;
		for (EquipmentSlot slot : GEAR) {
			ItemStack stack = p.getItemBySlot(slot);
			if (stack.isEmpty()) continue;
			t.gear.add(new ItemIcon(stack));
			t.marks.add(stack.getCount() != 1 || stack.isBarVisible() ? stack : ItemStack.EMPTY);
		}
	}

	public void renderHud(GuiGraphics g, float partial) {
		if (!isEnabled() || mc.level == null || mc.options.hideGui) return;
		Vec3 cam = Projection.camera();
		int w = g.guiWidth(), h = g.guiHeight(), now = mc.player.tickCount;
		double reach = range.get() * range.get();
		boolean self = !mc.options.getCameraType().isFirstPerson();
		tags.clear();
		for (Player p : mc.level.players()) {
			if (p == mc.player && !self || p.distanceToSqr(mc.player) > reach || p.isInvisibleTo(mc.player)) continue;
			double hx = Mth.lerp(partial, p.xo, p.getX()), hz = Mth.lerp(partial, p.zo, p.getZ());
			double hy = Mth.lerp(partial, p.yo, p.getY()) + p.getBbHeight() + (p.isCrouching() ? 0.25 : 0.4);
			if (!Projection.toScreen(hx, hy, hz, w, h, at) || at[0] < -200 || at[0] > w + 200 || at[1] < -100 || at[1] > h + 100) continue;
			Tag t = known.get(p.getId());
			if (t == null || t.player != p) known.put(p.getId(), t = new Tag(p));
			t.distance = Math.sqrt(cam.distanceToSqr(hx, hy, hz));
			if (t.tick != now) refresh(t, cam, new Vec3(hx, hy, hz));
			if (!t.seen) continue;
			t.x = at[0];
			t.y = at[1];
			t.scale = size.floatValue() * (float) Math.max(0.55, Math.min(1.1, 1.25 - t.distance / 45));
			t.details = t.distance <= detailRange.get();
			t.faded = false;
			tags.add(t);
		}
		if (tags.isEmpty()) return;
		// who gets the space first: the one you're aiming at, then the nearest
		Tag aimed = null;
		float best = 30 * 30, cx = w / 2f, cy = h / 2f;
		for (Tag t : tags) {
			float d = (t.x - cx) * (t.x - cx) + (t.y - cy) * (t.y - cy);
			if (d < best) {
				best = d;
				aimed = t;
			}
		}
		if (aimed != null) {
			aimed.distance = -1;
			aimed.details = true;
		}
		tags.sort(NEAREST);
		placed.clear();
		boolean all = crowd.is("Show all"), hide = crowd.is("Hide");
		for (Tag t : tags) {
			if (placed.size() >= max.intValue()) break;
			bounds(t);
			if (!all && overlaps(t)) {
				if (hide) continue;
				t.faded = true;
				t.details = false;
			}
			placed.add(t);
		}
		// draw back to front: faded and far ones first, so the clear ones end up on top
		for (int i = placed.size() - 1; i >= 0; i--) if (placed.get(i).faded) render(g, placed.get(i));
		for (int i = placed.size() - 1; i >= 0; i--) if (!placed.get(i).faded) render(g, placed.get(i));
	}

	private static final Comparator<Tag> NEAREST = Comparator.comparingDouble(t -> t.distance);

	private boolean overlaps(Tag t) {
		for (Tag o : placed) if (!o.faded && t.x1 < o.x2 && t.x2 > o.x1 && t.y1 < o.y2 && t.y2 > o.y1) return true;
		return false;
	}

	private static int width(Tag t, boolean details) {
		int w = t.name.width;
		if (t.hp != null) w += 6 + 10 + Draw.shadowedWidth(t.hp);
		if (details && t.ping != null) w += 6 + Draw.shadowedWidth(t.ping);
		return w;
	}

	/** Screen rectangle a tag will cover. */
	private void bounds(Tag t) {
		int w = width(t, t.details);
		boolean gear = t.details && !t.gear.isEmpty();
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
		draw(g, t);
		Draw.pixelScale = before;
		Draw.fade = fadeBefore;
		g.pose().popMatrix();
	}

	private void draw(GuiGraphics g, Tag t) {
		int nameW = t.name.width, w = width(t, t.details), x = -w / 2, y = -10;
		int bg = (int) (background.get() * 2.55);
		Draw.begin(g);
		if (bg > 0) Draw.round(g, x - 4, y - 3, x + w + 4, y + 11, 3, (bg << 24) | 0x0B0D14);
		if (t.friend && ModuleManager.FRIEND_HIGHLIGHT.isEnabled()) Draw.outline(g, x - 4, y - 3, x + w + 4, y + 11, 3, 0xC0000000 | ModuleManager.FRIEND_HIGHLIGHT.outlineColor());
		Draw.end(g);
		t.name.draw(g, x, y, Draw.fa(0xFFFFFFFF));
		int cx = x + nameW;
		if (t.hp != null) {
			cx += 6;
			g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART, cx, y - 1, 9, 9, Draw.fa(0xFFFFFFFF));
			Draw.textShadow(g, t.hp, cx + 10, y, t.hpColor);
			cx += 10 + Draw.shadowedWidth(t.hp);
		}
		if (!t.details) return;
		if (t.ping != null) Draw.textShadow(g, t.ping, cx + 6, y, 0xFF8A8F9C);
		if (t.gear.isEmpty()) return;
		float k = 0.75f;
		int gw = Math.round(t.gear.size() * 17 * k);
		g.pose().pushMatrix();
		g.pose().translate(-gw / 2f, y - 4 - 16 * k);
		g.pose().scale(k, k);
		for (int i = 0; i < t.gear.size(); i++) {
			t.gear.get(i).draw(g, i * 17, 0);
			if (!t.marks.get(i).isEmpty()) g.renderItemDecorations(Draw.font(), t.marks.get(i), i * 17, 0);
		}
		g.pose().popMatrix();
	}
}
