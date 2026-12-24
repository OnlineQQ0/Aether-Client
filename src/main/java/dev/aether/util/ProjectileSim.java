package dev.aether.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Re-runs the vanilla projectile tick without spawning anything. The two families move differently:
 * arrows move first and then slow down and fall, throwables (pearls, snowballs, potions) fall and slow
 * down first and then move.
 */
public final class ProjectileSim {
	public enum Physics {
		ARROW(0.05, 0.99, 0.6, true),
		TRIDENT(0.05, 0.99, 0.99, true),
		THROWABLE(0.03, 0.99, 0.8, false),
		POTION(0.05, 0.99, 0.8, false),
		EXPERIENCE(0.07, 0.99, 0.8, false),
		STRAIGHT(0.0, 1.0, 1.0, false);

		public final double gravity;
		public final double drag;
		public final double waterDrag;
		final boolean moveFirst;

		Physics(double gravity, double drag, double waterDrag, boolean moveFirst) {
			this.gravity = gravity;
			this.drag = drag;
			this.waterDrag = waterDrag;
			this.moveFirst = moveFirst;
		}

		public static Physics of(Entity projectile) {
			if (projectile instanceof ThrownTrident) return TRIDENT;
			if (projectile instanceof AbstractArrow) return ARROW;
			if (projectile instanceof ThrownExperienceBottle) return EXPERIENCE;
			if (projectile instanceof AbstractThrownPotion) return POTION;
			if (projectile instanceof AbstractHurtingProjectile) return STRAIGHT;
			return THROWABLE;
		}
	}

	public record Result(List<Vec3> points, HitResult hit, Entity hitEntity, int ticks) {
		public Vec3 end() {
			return points.getLast();
		}

		public Optional<Direction> face() {
			return hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? Optional.of(b.getDirection()) : Optional.empty();
		}
	}

	private ProjectileSim() {
	}

	/**
	 * @param self   the projectile itself (ignored for collisions), or null for a preview
	 * @param owner  the shooter; a projectile can't hit its shooter during the first ticks
	 */
	public static Result run(Vec3 pos, Vec3 velocity, Physics physics, Entity self, Entity owner, int maxTicks) {
		Level level = Minecraft.getInstance().level;
		List<Vec3> points = new ArrayList<>(64);
		points.add(pos);
		Vec3 vel = velocity;
		CollisionContext context = CollisionContext.of(self != null ? self : Minecraft.getInstance().player);
		BlockPos.MutableBlockPos block = new BlockPos.MutableBlockPos();
		List<Entity> near = List.of();
		boolean askedInWater = false;
		int askedUntil = 0;

		for (int tick = 0; tick < maxTicks; tick++) {
			boolean inWater = level.getFluidState(block.set(pos.x, pos.y, pos.z)).is(FluidTags.WATER);
			if (tick >= askedUntil || inWater != askedInWater) {
				// what the next stretch of the path passes is asked for once, not for every step of it
				near = level.getEntities(self, stretch(pos, vel, physics, inWater), e -> e.isPickable() && !e.isSpectator() && e.isAlive());
				askedInWater = inWater;
				askedUntil = tick + STRETCH;
			}
			if (!physics.moveFirst) {
				vel = vel.subtract(0, physics.gravity, 0).scale(inWater ? physics.waterDrag : physics.drag);
			} else if (inWater) {
				vel = vel.scale(physics.waterDrag);
			}

			Vec3 next = pos.add(vel);
			BlockHitResult blockHit = level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
			Vec3 limit = blockHit.getType() != HitResult.Type.MISS ? blockHit.getLocation() : next;

			Entity hitEntity = null;
			Vec3 entityHit = null;
			double best = Double.MAX_VALUE;
			for (Entity e : near) {
				// a projectile can't hit its shooter during the first ticks
				if (tick < 2 && e == owner) continue;
				Optional<Vec3> clip = e.getBoundingBox().inflate(0.3).clip(pos, limit);
				if (clip.isEmpty()) continue;
				double d = pos.distanceToSqr(clip.get());
				if (d < best) {
					best = d;
					hitEntity = e;
					entityHit = clip.get();
				}
			}

			if (hitEntity != null) {
				points.add(entityHit);
				return new Result(points, null, hitEntity, tick + 1);
			}
			if (blockHit.getType() != HitResult.Type.MISS) {
				points.add(blockHit.getLocation());
				return new Result(points, blockHit, null, tick + 1);
			}

			pos = next;
			points.add(pos);
			if (physics.moveFirst) {
				if (!inWater) vel = vel.scale(physics.drag);
				vel = vel.subtract(0, physics.gravity, 0);
			}
			if (pos.y < level.getMinY() - 64) break;
		}
		return new Result(points, null, null, maxTicks);
	}

	private static final int STRETCH = 12;

	/** The box around the next steps of the path as long as nothing is in the way, with room for what stands beside it. */
	private static AABB stretch(Vec3 pos, Vec3 vel, Physics physics, boolean inWater) {
		double x = pos.x, y = pos.y, z = pos.z, vx = vel.x, vy = vel.y, vz = vel.z, drag = inWater ? physics.waterDrag : physics.drag;
		double x1 = x, y1 = y, z1 = z, x2 = x, y2 = y, z2 = z;
		for (int i = 0; i < STRETCH; i++) {
			// the exact order of the steps doesn't matter here: the box has a block to spare on every side
			vy -= physics.gravity;
			vx *= drag;
			vy *= drag;
			vz *= drag;
			x += vx;
			y += vy;
			z += vz;
			x1 = Math.min(x1, x);
			y1 = Math.min(y1, y);
			z1 = Math.min(z1, z);
			x2 = Math.max(x2, x);
			y2 = Math.max(y2, y);
			z2 = Math.max(z2, z);
		}
		return new AABB(x1, y1, z1, x2, y2, z2).inflate(1.5);
	}

	/** Initial velocity of a projectile shot with {@code Projectile.shootFromRotation}. */
	public static Vec3 shootVelocity(Entity shooter, float xRot, float yRot, float pitchOffset, float power) {
		float rad = (float) (Math.PI / 180.0);
		double x = -Math.sin(yRot * rad) * Math.cos(xRot * rad);
		double y = -Math.sin((xRot + pitchOffset) * rad);
		double z = Math.cos(yRot * rad) * Math.cos(xRot * rad);
		Vec3 v = new Vec3(x, y, z).normalize().scale(power);
		Vec3 motion = shooter.getDeltaMovement();
		return v.add(motion.x, shooter.onGround() ? 0.0 : motion.y, motion.z);
	}
}
