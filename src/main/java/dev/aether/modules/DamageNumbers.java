package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.util.Projection;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Floating numbers of the damage (and optionally healing) an entity takes, worked out from its health. */
public class DamageNumbers extends Module {
	private final BoolSetting onlyMine = bool("only_mine", "Only from my hits", true);
	private final BoolSetting hearts = bool("hearts", "Count in hearts", false);
	private final BoolSetting heals = bool("heals", "Show healing", false);
	private final NumberSetting size = number("size", "Text size", 1, 0.5, 2.5, 0.1, "x");

	/** The text is written once: a number on screen doesn't change, it only floats up. */
	private record Popup(Vec3 at, float amount, String text, int width, long born) {
	}

	private Popup popup(Vec3 at, float amount, long born) {
		float shown = Math.abs(amount) / (hearts.get() ? 2 : 1);
		String text = (amount > 0 ? "-" : "+") + String.format(shown >= 10 ? "%.0f" : "%.1f", shown);
		return new Popup(at, amount, text, Draw.width(text), born);
	}

	private final Map<Integer, Float> lastHealth = new HashMap<>();
	private final Map<Integer, Long> hitAt = new HashMap<>();
	private final List<Popup> popups = new ArrayList<>();

	public DamageNumbers() {
		super("damage_numbers", "Damage Numbers", "Floating damage over whatever you hit", Category.EFFECTS, "activity");
	}

	public void onHit(Entity entity) {
		hitAt.put(entity.getId(), System.currentTimeMillis());
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		Map<Integer, Float> seen = new HashMap<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity living) || e == mc.player || e.distanceToSqr(mc.player) > 48 * 48) continue;
			float hp = living.getHealth() + living.getAbsorptionAmount();
			seen.put(e.getId(), hp);
			Float before = lastHealth.get(e.getId());
			if (before == null) continue;
			float delta = before - hp;
			boolean mine = now - hitAt.getOrDefault(e.getId(), 0L) < 1500;
			if (delta > 0.05f && (!onlyMine.get() || mine) || delta < -0.05f && heals.get() && (!onlyMine.get() || mine)) {
				Vec3 at = e.position().add((Math.random() - 0.5) * 0.6, e.getBbHeight() * 0.75, (Math.random() - 0.5) * 0.6);
				popups.add(popup(at, delta, now));
			}
		}
		lastHealth.clear();
		lastHealth.putAll(seen);
		hitAt.values().removeIf(t -> now - t > 3000);
	}

	@Override
	public void onDisable() {
		popups.clear();
		lastHealth.clear();
	}

	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || popups.isEmpty()) return;
		long now = System.currentTimeMillis();
		for (Iterator<Popup> it = popups.iterator(); it.hasNext(); ) {
			Popup p = it.next();
			float age = (now - p.born) / 1000f;
			if (age > 1.1f) {
				it.remove();
				continue;
			}
			float[] s = Projection.toScreen(p.at.add(0, age * 0.7, 0), g.guiWidth(), g.guiHeight());
			if (s == null) continue;
			int alpha = (int) (255 * Math.min(1, (1.1f - age) / 0.35f));
			// pop in a little bigger, then settle
			float scale = size.floatValue() * (1 + Math.max(0, 0.25f - age) * 1.6f);
			int rgb = p.amount < 0 ? 0x5FE0B8 : Draw.mix(0xFFFFD34D, 0xFFFF4D5E, Math.min(1, Math.abs(p.amount) / 10f)) & 0xFFFFFF;
			g.pose().pushMatrix();
			g.pose().translate(s[0], s[1]);
			g.pose().scale(scale, scale);
			Draw.textShadow(g, p.text, -p.width / 2, -4, (Math.max(4, alpha) << 24) | rgb);
			g.pose().popMatrix();
		}
	}
}
