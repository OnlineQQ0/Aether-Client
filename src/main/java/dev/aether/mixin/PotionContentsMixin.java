package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.module.ModuleManager;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** Enchant Icons: the effect's picture in front of each effect line of a potion, tipped arrow or stew. */
@Mixin(PotionContents.class)
public abstract class PotionContentsMixin {
	@WrapOperation(method = "addPotionTooltip", at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V", ordinal = 0))
	private static void aether$icon(Consumer<Object> lines, Object line, Operation<Void> original, @Local MobEffectInstance effect) {
		original.call(lines, ModuleManager.ENCHANT_ICONS == null ? line : ModuleManager.ENCHANT_ICONS.decorateEffect(effect.getEffect(), (Component) line));
	}
}
