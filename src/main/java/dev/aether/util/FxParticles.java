package dev.aether.util;

import dev.aether.ui.Draw;
import dev.aether.ui.Tex;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * The client's own particles: simulated in the world, drawn over the HUD where they project to, with smooth
 * per-frame motion (not tied to the 20 tick rate) and their own shapes and animations. Only you see them.
 */
public final class FxParticles {
	public enum Kind {SPARK, STAR, RING, SHARD, ORB, HEART, FLASH, SLASH}

	private static final class P {
		Kind kind;
		double x, y, z, vx, vy, vz;
		float gravity, drag;
		float size, life, age;
		float rot, spin;
		int color;
		/** Orbs circle this point. */
		double cx, cz, radius, angle, angularSpeed;
	}

	private static final List<P> LIVE = new ArrayList<>();
	private static final Random RANDOM = new Random();
	private static final int MAX = 900;
	private static long lastFrame;

	private FxParticles() {
	}

	public static Random random() {
		return RANDOM;
	}

	public static void clear() {
		LIVE.clear();
	}

	private static P add(Kind kind, Vec3 at, double vx, double vy, double vz, float size, float life, int color) {
		P p = new P();
		p.kind = kind;
		p.x = at.x;
		p.y = at.y;
		p.z = at.z;
		p.vx = vx;
		p.vy = vy;
		p.vz = vz;
		p.size = size;
		p.life = life;
		p.color = color;
		p.rot = RANDOM.nextFloat() * (float) Math.PI * 2;
		if (LIVE.size() >= MAX) LIVE.remove(0);
		LIVE.add(p);
		return p;
	}

	/** A random direction, pushed toward {@code bias} (a unit vector, or null) by {@code strength}. */
	private static Vec3 dir(Vec3 bias, double strength) {
		Vec3 d = new Vec3(RANDOM.nextGaussian(), RANDOM.nextGaussian(), RANDOM.nextGaussian()).normalize();
		if (bias != null) d = d.add(bias.scale(strength)).normalize();
		return d;
	}

	// ------------------------------------------------------------------ effects

	/** Hot streaks flying out of the hit, falling and fading, with a flash at the impact. */
	public static void sparks(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		add(Kind.FLASH, at, 0, 0, 0, 0.9f * scale, 0.16f, palette.pick(RANDOM));
		for (int i = 0; i < count; i++) {
			Vec3 d = dir(away, 0.8);
			double speed = 3 + RANDOM.nextDouble() * 5;
			P p = add(Kind.SPARK, at, d.x * speed, d.y * speed + 1.2, d.z * speed, (0.05f + RANDOM.nextFloat() * 0.04f) * scale, 0.3f + RANDOM.nextFloat() * 0.35f, palette.pick(RANDOM));
			p.gravity = 11;
			p.drag = 3.2f;
		}
	}

	/** Twinkling four-point stars that pop out, spin and shrink away. */
	public static void stars(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		for (int i = 0; i < count; i++) {
			Vec3 d = dir(away, 0.4);
			double speed = 1.2 + RANDOM.nextDouble() * 2.4;
			P p = add(Kind.STAR, at, d.x * speed, d.y * speed + 0.6, d.z * speed, (0.16f + RANDOM.nextFloat() * 0.14f) * scale, 0.55f + RANDOM.nextFloat() * 0.4f, palette.pick(RANDOM));
			p.drag = 4.5f;
			p.gravity = -0.4f;
			p.spin = (RANDOM.nextBoolean() ? 1 : -1) * (3 + RANDOM.nextFloat() * 4);
		}
	}

	/** A shockwave ring facing the camera, plus a few sparks. */
	public static void ring(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		int color = palette.pick(RANDOM);
		add(Kind.RING, at, 0, 0, 0, 1.3f * scale, 0.42f, color);
		add(Kind.RING, at, 0, 0, 0, 0.8f * scale, 0.32f, palette.pick(RANDOM));
		add(Kind.FLASH, at, 0, 0, 0, 0.7f * scale, 0.14f, color);
		sparks(at, away, Math.max(2, count / 3), scale * 0.8f, palette);
	}

	/** Crystal shards that tumble out and drop. */
	public static void shards(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		for (int i = 0; i < count; i++) {
			Vec3 d = dir(away, 0.6);
			double speed = 2 + RANDOM.nextDouble() * 3.5;
			P p = add(Kind.SHARD, at, d.x * speed, d.y * speed + 2.5, d.z * speed, (0.07f + RANDOM.nextFloat() * 0.07f) * scale, 0.7f + RANDOM.nextFloat() * 0.4f, palette.pick(RANDOM));
			p.gravity = 14;
			p.drag = 1.2f;
			p.spin = (RANDOM.nextBoolean() ? 1 : -1) * (6 + RANDOM.nextFloat() * 10);
		}
	}

	/** Glowing orbs spiralling up around the target. */
	public static void orbs(Vec3 at, Vec3 center, double width, int count, float scale, Palette palette) {
		for (int i = 0; i < count; i++) {
			P p = add(Kind.ORB, at, 0, 0.5 + RANDOM.nextDouble() * 1.2, 0, (0.07f + RANDOM.nextFloat() * 0.06f) * scale, 0.8f + RANDOM.nextFloat() * 0.5f, palette.pick(RANDOM));
			p.cx = center.x;
			p.cz = center.z;
			p.radius = width * (0.45 + RANDOM.nextDouble() * 0.35);
			p.angle = RANDOM.nextDouble() * Math.PI * 2;
			p.angularSpeed = (RANDOM.nextBoolean() ? 1 : -1) * (3 + RANDOM.nextDouble() * 2.5);
			p.y = at.y - 0.4 + RANDOM.nextDouble() * 0.6;
		}
	}

	/** Hearts that pop and float up, swaying. */
	public static void hearts(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		for (int i = 0; i < count; i++) {
			Vec3 d = dir(away, 0.3);
			P p = add(Kind.HEART, at, d.x * 1.4, 0.9 + RANDOM.nextDouble() * 1.1, d.z * 1.4, (0.13f + RANDOM.nextFloat() * 0.09f) * scale, 0.8f + RANDOM.nextFloat() * 0.4f, palette.pick(RANDOM));
			p.drag = 2.5f;
			p.rot = (RANDOM.nextFloat() - 0.5f) * 0.6f;
		}
	}

	/** A quick blade streak across the target, with a few sparks. */
	public static void slash(Vec3 at, Vec3 away, int count, float scale, Palette palette) {
		P p = add(Kind.SLASH, at, 0, 0, 0, 1.6f * scale, 0.26f, palette.pick(RANDOM));
		p.rot = (float) ((RANDOM.nextBoolean() ? -1 : 1) * (0.35 + RANDOM.nextDouble() * 0.5));
		sparks(at, away, Math.max(2, count / 3), scale * 0.7f, palette);
	}

	// ------------------------------------------------------------------ simulation and drawing

	private static void step(float dt) {
		for (Iterator<P> it = LIVE.iterator(); it.hasNext(); ) {
			P p = it.next();
			p.age += dt;
			if (p.age >= p.life) {
				it.remove();
				continue;
			}
			if (p.kind == Kind.ORB) {
				p.angle += p.angularSpeed * dt;
				p.radius *= Math.exp(-0.5 * dt);
				p.x = p.cx + Math.cos(p.angle) * p.radius;
				p.z = p.cz + Math.sin(p.angle) * p.radius;
				p.y += p.vy * dt;
				continue;
			}
			double damp = Math.exp(-p.drag * dt);
			p.vx *= damp;
			p.vz *= damp;
			p.vy = p.vy * damp - p.gravity * dt;
			p.x += p.vx * dt;
			p.y += p.vy * dt;
			p.z += p.vz * dt;
			p.rot += p.spin * dt;
		}
	}

	private static float easeOut(float t) {
		float u = 1 - t;
		return 1 - u * u * u;
	}

	/** Draws a white texture centred on cx, cy, w x h GUI units, rotated, tinted. */
	private static void sprite(GuiGraphics g, Identifier tex, float cx, float cy, float w, float h, float rot, int color) {
		if ((color >>> 24) < 2 || w < 0.2f || h < 0.2f) return;
		g.pose().pushMatrix();
		g.pose().translate(cx, cy);
		if (rot != 0) g.pose().rotate(rot);
		g.pose().scale(w / 64f, h / 64f);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, -32, -32, 0, 0, 64, 64, 64, 64, 64, 64, color);
		g.pose().popMatrix();
	}

	public static void render(GuiGraphics g) {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (LIVE.isEmpty()) return;
		step(dt);
		int gw = g.guiWidth(), gh = g.guiHeight();
		Identifier glow = Tex.shape("glow");
		for (P p : LIVE) {
			float[] s = Projection.toScreen(new Vec3(p.x, p.y, p.z), gw, gh);
			if (s == null) continue;
			float t = p.age / p.life, unit = s[2];
			float px = Math.min(80, p.size * unit);
			float fade = 1 - t * t;
			switch (p.kind) {
				case SPARK -> {
					// a streak along the on-screen velocity
					float[] tail = Projection.toScreen(new Vec3(p.x - p.vx * 0.045, p.y - p.vy * 0.045, p.z - p.vz * 0.045), gw, gh);
					if (tail == null) continue;
					float dx = s[0] - tail[0], dy = s[1] - tail[1];
					float len = Math.max(px * 1.6f, (float) Math.sqrt(dx * dx + dy * dy) * 1.4f);
					float rot = (float) Math.atan2(dy, dx);
					float cx = (s[0] + tail[0]) / 2, cy = (s[1] + tail[1]) / 2;
					sprite(g, glow, cx, cy, len * 1.5f, px * 3.2f, rot, Draw.alpha(p.color, 0.45f * fade));
					sprite(g, glow, cx, cy, len, px * 1.3f, rot, Draw.alpha(Draw.mix(p.color, 0xFFFFFFFF, 0.6f), fade));
				}
				case STAR -> {
					float pop = t < 0.15f ? easeOut(t / 0.15f) * 1.25f : 1.25f - 0.25f * Math.min(1, (t - 0.15f) / 0.2f);
					float twinkle = 0.75f + 0.25f * (float) Math.sin(p.age * 22 + p.rot * 5);
					float size = px * pop * (1 - t * 0.6f) * 2.2f;
					sprite(g, glow, s[0], s[1], size * 1.8f, size * 1.8f, 0, Draw.alpha(p.color, 0.35f * fade));
					sprite(g, Tex.shape("star"), s[0], s[1], size, size, p.rot, Draw.alpha(Draw.mix(p.color, 0xFFFFFFFF, 0.35f), fade * twinkle));
				}
				case RING -> {
					float size = px * 2 * (0.15f + 0.85f * easeOut(t));
					float a = (1 - t) * (1 - t);
					sprite(g, glow, s[0], s[1], size * 1.1f, size * 1.1f, 0, Draw.alpha(p.color, 0.18f * a));
					sprite(g, Tex.shape("ring"), s[0], s[1], size, size, 0, Draw.alpha(p.color, 0.95f * a));
				}
				case SHARD -> {
					float size = px * 2.4f * (t < 0.1f ? easeOut(t / 0.1f) : 1);
					// tumbling: the width breathes as it turns
					float turn = 0.35f + 0.65f * Math.abs((float) Math.cos(p.rot * 0.7f));
					sprite(g, glow, s[0], s[1], size * 1.6f, size * 1.6f, 0, Draw.alpha(p.color, 0.25f * fade));
					sprite(g, Tex.shape("diamond"), s[0], s[1], size * 0.55f * turn, size, p.rot, Draw.alpha(Draw.mix(p.color, 0xFFFFFFFF, 0.25f), fade));
				}
				case ORB -> {
					float size = px * 2.4f * (t < 0.12f ? easeOut(t / 0.12f) : 1 - (t - 0.12f) * 0.7f);
					sprite(g, glow, s[0], s[1], size * 2.4f, size * 2.4f, 0, Draw.alpha(p.color, 0.4f * fade));
					sprite(g, glow, s[0], s[1], size, size, 0, Draw.alpha(Draw.mix(p.color, 0xFFFFFFFF, 0.7f), fade));
				}
				case HEART -> {
					float pop = t < 0.18f ? 0.4f + easeOut(t / 0.18f) * 0.85f : 1.25f - 0.25f * Math.min(1, (t - 0.18f) / 0.15f);
					float size = px * 2 * pop;
					float sway = (float) Math.sin(p.age * 7 + p.rot * 10) * 0.25f;
					sprite(g, glow, s[0], s[1], size * 1.8f, size * 1.8f, 0, Draw.alpha(p.color, 0.3f * fade));
					sprite(g, Tex.shape("heart"), s[0], s[1], size, size, p.rot + sway, Draw.alpha(p.color, fade));
				}
				case FLASH -> {
					float size = px * 2 * (0.6f + 0.8f * easeOut(t));
					sprite(g, glow, s[0], s[1], size, size, 0, Draw.alpha(Draw.mix(p.color, 0xFFFFFFFF, 0.5f), 0.8f * (1 - t)));
				}
				case SLASH -> {
					// sweeps open quickly, then thins out
					float grow = easeOut(Math.min(1, t / 0.4f));
					float len = px * 2 * grow, thick = px * 0.16f * (1 - t);
					sprite(g, glow, s[0], s[1], len * 1.1f, thick * 4, p.rot, Draw.alpha(p.color, 0.4f * (1 - t)));
					sprite(g, glow, s[0], s[1], len, thick, p.rot, Draw.alpha(0xFFFFFFFF, 1 - t));
				}
			}
		}
	}

	// ------------------------------------------------------------------ colors

	/** Where particle colors come from. */
	public interface Palette {
		int pick(Random random);

		static Palette of(String mode, int custom) {
			return switch (mode) {
				case "Rainbow" -> r -> Draw.hsv(r.nextFloat(), 0.65f, 1);
				case "Custom" -> r -> Draw.mix(custom | 0xFF000000, 0xFFFFFFFF, r.nextFloat() * 0.3f);
				case "Fire" -> r -> Draw.mix(0xFFFF5A1F, 0xFFFFD34D, r.nextFloat());
				case "Ice" -> r -> Draw.mix(0xFF5FC8FF, 0xFFE6F7FF, r.nextFloat());
				case "Love" -> r -> Draw.mix(0xFFFF4D7A, 0xFFFF9EC4, r.nextFloat());
				default -> r -> Draw.mix(0xFFB79CFF, 0xFF6FB7FF, r.nextFloat());
			};
		}
	}
}
