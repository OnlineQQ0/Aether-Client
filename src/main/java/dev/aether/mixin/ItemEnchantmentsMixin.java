package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.module.ModuleManager;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Enchant Icons: a picture in front of each enchantment line of an item's description. */
@Mixin(ItemEnchantments.class)
public abstract class ItemEnchantmentsMixin {
	@WrapOperation(method = "addToTooltip",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/Enchantment;getFullname(Lnet/minecraft/core/Holder;I)Lnet/minecraft/network/chat/Component;"))
	private Component aether$icon(Holder<Enchantment> enchantment, int level, Operation<Component> original) {
		Component line = original.call(enchantment, level);
		return ModuleManager.ENCHANT_ICONS == null ? line : ModuleManager.ENCHANT_ICONS.decorate(enchantment, line);
	}
}
