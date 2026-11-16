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
		List<Vec3> points = new ArrayList<>();
		points.add(pos);
		Vec3 vel = velocity;
		Entity context = self != null ? self : Minecraft.getInstance().player;

		for (int tick = 0; tick < maxTicks; tick++) {
			boolean inWater = level.getFluidState(BlockPos.containing(pos)).is(FluidTags.WATER);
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
			AABB sweep = new AABB(pos, limit).inflate(1.0);
			boolean ownerImmune = tick < 2;
			for (Entity e : level.getEntities(self, sweep, e -> e.isPickable() && !e.isSpectator() && e.isAlive() && !(ownerImmune && e == owner))) {
				Optional<Vec3> clip = e.getBoundingBox().inflate(0.3).clip(pos, limit);
				if (clip.isPresent()) {
					double d = pos.distanceToSqr(clip.get());
					if (d < best) {
						best = d;
						hitEntity = e;
						entityHit = clip.get();
					}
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
