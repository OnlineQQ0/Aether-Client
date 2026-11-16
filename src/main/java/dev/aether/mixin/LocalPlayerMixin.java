package dev.aether.mixin;

import dev.aether.friends.Friends;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Predicate;

/** The crosshair looks through friends (unless /friend pvp is on), so a friend in the way doesn't eat the hit. */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
	@ModifyArg(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;"),
		index = 4)
	private static Predicate<Entity> aether$skipFriends(Predicate<Entity> original) {
		return original.and(e -> !Friends.passThrough(e));
	}

	@ModifyArg(method = "raycastHitResult",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/AttackRange;getClosesetHit(Lnet/minecraft/world/entity/Entity;FLjava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;"),
		index = 2)
	private Predicate<Entity> aether$skipFriendsRanged(Predicate<Entity> original) {
		return original.and(e -> !Friends.passThrough(e));
	}
}
