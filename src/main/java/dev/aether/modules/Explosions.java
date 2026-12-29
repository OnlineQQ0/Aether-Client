package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.util.Glow;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Explosions as a short flash and a thin wave instead of a cloud of smoke, so whoever stands behind one is in sight again
 * at once. Sound, damage and knockback are the game's.
 */
public class Explosions extends Module {
	private final BoolSetting noDust = bool("no_dust", "No dust", true);

	private static final float WAVE = 0.32f, FLASH = 0.2f;
	private static final int MAX = 32;
	private static final int CORE = 0xFFF0DC, HALO = 0xE9B27C, FRONT = 0xF4E8DA;

	/** {@code floor} is the ground right under it, if there is any; {@code flat} whether the wave runs along that. */
	private record Blast(Vec3 at, float power, Vec3 floor, boolean flat, long since) {
	}

	private final ArrayDeque<Blast> blasts = new ArrayDeque<>();

	public Explosions() {
		super("explosions", "Clean Explosions", "A flash and a wave instead of smoke", Category.EFFECTS, "sun");
		WorldRenderEvents.AFTER_ENTITIES.register(this::render);
	}

	@Override
	public void onDisable() {
		blasts.clear();
	}

	/** An explosion arrived; true when it is drawn here and the game's own sprite is left out. */
	public boolean onExplosion(ParticleOptions sprite, Vec3 at, float power) {
		if (!isEnabled() || mc.level == null || mc.player == null) return false;
		if (!smoke(sprite)) return false;
		if (blasts.size() == MAX) blasts.removeFirst();
		Vec3 floor = floorUnder(at);
		// a wave along the ground is only seen from above it
		Vec3 eye = mc.gameRenderer.getMainCamera().position();
		boolean flat = floor != null && eye.y - floor.y > 0.3 * eye.distanceTo(floor);
		blasts.add(new Blast(at, Mth.clamp(power, 1.5f, 8), floor, flat, System.nanoTime()));
		return true;
	}

	public boolean hidesDust(ParticleOptions sprite) {
		return isEnabled() && noDust.get() && smoke(sprite);
	}

	/** The game's own explosions. A wind charge's gust is a puff of air and stays, as does what a server makes up. */
	private static boolean smoke(ParticleOptions sprite) {
		return sprite.getType() == ParticleTypes.EXPLOSION || sprite.getType() == ParticleTypes.EXPLOSION_EMITTER;
	}

	/** The top of the ground right under an explosion, or null when it went off in the air. */
	private Vec3 floorUnder(Vec3 at) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (double below = 0.05; below <= 1.05; below += 1) {
			pos.set(at.x, at.y - below, at.z);
			VoxelShape shape = mc.level.getBlockState(pos).getCollisionShape(mc.level, pos);
			if (shape.isEmpty()) continue;
			double top = pos.getY() + shape.max(Direction.Axis.Y);
			return top <= at.y + 0.1 ? new Vec3(at.x, top + 0.04, at.z) : null;
		}
		return null;
	}

	private void render(WorldRenderContext context) {
		if (blasts.isEmpty()) return;
		long now = System.nanoTime();
		Glow glow = Glow.in(context);
		for (Iterator<Blast> each = blasts.iterator(); each.hasNext(); ) {
			Blast blast = each.next();
			float age = (now - blast.since) / 1e9f;
			if (age >= WAVE) {
				each.remove();
				continue;
			}
			Vec3 at = blast.at;
			float flash = 1 - age / FLASH, rest = 1 - age / WAVE;
			if (flash > 0) {
				float radius = blast.power * (0.12f + 0.27f * flash * flash);
				// right in front of the eyes it would blind instead of flashing
				float seen = Mth.clamp((float) glow.distance(at.x, at.y, at.z) / (blast.power * 0.6f) - 0.25f, 0, 1);
				// lifted off the ground, which would cut it in half, and the ground lit up instead
				double middle = blast.floor == null ? at.y : Math.max(at.y, blast.floor.y + radius * 0.45);
				if (blast.floor != null) glow.light(at.x, blast.floor.y, at.z, radius * 1.8f, true, Glow.tint(HALO, 0.8f * flash * seen, 0.3f));
				glow.light(at.x, middle, at.z, radius * 1.7f, false, Glow.tint(HALO, 0.5f * flash * seen, 0.3f));
				glow.light(at.x, middle, at.z, radius, false, Glow.tint(CORE, Math.min(1, 1.3f * flash) * seen, 0.75f));
			}
			float run = 1 - rest * rest * rest;
			float front = blast.power * (0.12f + 0.5f * run);
			glow.ring(at.x, blast.flat ? blast.floor.y : at.y, at.z, front, blast.power * (0.03f + 0.09f * rest), blast.flat, Glow.tint(FRONT, 0.75f * rest * rest, 0.6f));
		}
	}
}
