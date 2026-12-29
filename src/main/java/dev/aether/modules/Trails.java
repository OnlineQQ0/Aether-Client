package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.util.Glow;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A thin tail behind what flies. Where a projectile was is written down once a tick; the head of the tail is the
 * projectile itself, wherever it is drawn in this frame, so the tail is as smooth as the flight. One that has landed
 * stays where it is and runs out.
 */
public class Trails extends Module {
	private final BoolSetting pearls = bool("pearls", "Ender pearls", true);
	private final BoolSetting arrows = bool("arrows", "Arrows and tridents", true);
	private final BoolSetting rest = bool("rest", "Wind charges and potions", true);

	private static final int LONGEST = 15, MAX = 64;
	private static final int PEARL = 0xA892E0, ARROW = 0xDCD8E6, WIND = 0xA9D3EC;

	private static final class Tail {
		final Entity projectile;
		/** From the entity's place up to the middle of what is drawn there. */
		final float middle;
		/** How many ticks a point of the tail lives. */
		final int life;
		final float width;
		int color;
		/** Where it was at the end of the last ticks, the latest first: x, y, z one after another. */
		final double[] was = new double[(LONGEST + 2) * 3];
		int known = 1;
		/** Ticks since it last moved. */
		int still;

		Tail(Entity projectile, float middle, int life, float width, int color) {
			this.projectile = projectile;
			this.middle = middle;
			this.life = life;
			this.width = width;
			this.color = color;
			write();
		}

		private void write() {
			was[0] = projectile.getX();
			was[1] = projectile.getY();
			was[2] = projectile.getZ();
		}

		void tick() {
			System.arraycopy(was, 0, was, 3, was.length - 3);
			known = Math.min(known + 1, life + 2);
			if (!projectile.isRemoved()) write();
			double dx = was[0] - was[3], dy = was[1] - was[4], dz = was[2] - was[5];
			double moved = dx * dx + dy * dy + dz * dz;
			still = moved < 1e-6 ? still + 1 : 0;
			// a teleport is not a flight
			if (moved > 16 * 16) known = 1;
			if (known > 2 && moved >= 1e-6) straighten(dx, dy, dz, moved);
		}

		/** The server's first corrections put a projectile a little back or aside, which would stay in the tail as a kink. */
		private void straighten(double dx, double dy, double dz, double moved) {
			double px = was[3] - was[6], py = was[4] - was[7], pz = was[5] - was[8];
			double along = dx * px + dy * py + dz * pz;
			if (along > 0 && along * along > 0.5 * moved * (px * px + py * py + pz * pz)) return;
			for (int i = 0; i < 3; i++) was[3 + i] = (was[i] + was[6 + i]) / 2;
		}
	}

	private final List<Tail> tails = new ArrayList<>();
	private final double[] points = new double[(LONGEST + 3) * 3];
	private final float[] widths = new float[LONGEST + 3];
	private final int[] colors = new int[LONGEST + 3];

	public Trails() {
		super("trails", "Projectile Trails", "A thin tail behind pearls, arrows and potions", Category.EFFECTS, "spline");
		ClientEntityEvents.ENTITY_LOAD.register(this::onAppeared);
		WorldRenderEvents.AFTER_ENTITIES.register(this::render);
	}

	@Override
	public void onDisable() {
		tails.clear();
	}

	/** The world is left: its projectiles must not be kept. */
	public void forget() {
		tails.clear();
	}

	private void onAppeared(Entity entity, ClientLevel level) {
		if (!isEnabled()) return;
		Tail tail = tails.size() < MAX ? tailFor(entity) : null;
		if (tail != null) tails.add(tail);
	}

	private Tail tailFor(Entity entity) {
		return switch (entity) {
			case ThrownEnderpearl pearl when pearls.get() -> new Tail(pearl, 0.12f, 14, 0.11f, PEARL);
			case AbstractArrow arrow when arrows.get() -> new Tail(arrow, 0, 8, 0.05f, ARROW);
			case AbstractWindCharge charge when rest.get() -> new Tail(charge, 0, 10, 0.12f, WIND);
			// what is in the bottle arrives right after the bottle itself
			case AbstractThrownPotion potion when rest.get() -> new Tail(potion, 0.12f, 10, 0.09f, 0);
			default -> null;
		};
	}

	@Override
	public void onTick() {
		if (tails.isEmpty() || mc.isPaused()) return;
		for (int i = tails.size() - 1; i >= 0; i--) {
			Tail tail = tails.get(i);
			tail.tick();
			if (tail.color == 0) tail.color = colorOf((AbstractThrownPotion) tail.projectile);
			if (tail.still > tail.life || tail.projectile.level() != mc.level) tails.remove(i);
		}
	}

	/** A little paler than the liquid, so dark potions show as well. */
	private static int colorOf(AbstractThrownPotion potion) {
		int liquid = potion.getItem().getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).getColor();
		return Draw.mix(liquid | 0xFF000000, 0xFFFFFFFF, 0.3f);
	}

	private void render(WorldRenderContext context) {
		if (tails.isEmpty()) return;
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Glow glow = null;
		for (Tail tail : tails) {
			if (tail.known < 2 || tail.projectile.isInvisible() || tail.projectile.level() != mc.level) continue;
			if (glow == null) glow = Glow.in(context);
			draw(glow, tail, partial);
		}
	}

	private void draw(Glow glow, Tail tail, float partial) {
		int count = 0;
		double x, y, z;
		if (tail.projectile.isRemoved()) {
			x = Mth.lerp(partial, tail.was[3], tail.was[0]);
			y = Mth.lerp(partial, tail.was[4], tail.was[1]);
			z = Mth.lerp(partial, tail.was[5], tail.was[2]);
		} else {
			Vec3 now = tail.projectile.getPosition(partial);
			x = now.x;
			y = now.y;
			z = now.z;
		}
		for (int i = 0; i < tail.known; i++) {
			// the latest point written down lies ahead: the projectile is still on its way there
			if (i > 0) {
				double px = tail.was[i * 3], py = tail.was[i * 3 + 1], pz = tail.was[i * 3 + 2];
				if (Mth.square(px - x) + Mth.square(py - y) + Mth.square(pz - z) < 1e-4) continue;
				x = px;
				y = py;
				z = pz;
			}
			float left = Math.max(0, 1 - (i == 0 ? 0 : i - 1 + partial) / tail.life);
			points[count * 3] = x;
			points[count * 3 + 1] = y + tail.middle;
			points[count * 3 + 2] = z;
			widths[count] = tail.width * (0.25f + 0.75f * left);
			// next to the eye, where one's own throws begin, it would be a band across the screen
			float near = Mth.clamp((float) glow.distance(x, y, z) / 3 - 0.5f, 0, 1);
			colors[count++] = Glow.tint(tail.color, 0.8f * left * left * near, 0.7f);
			if (left == 0) break;
		}
		glow.ribbon(points, widths, colors, count);
	}
}
