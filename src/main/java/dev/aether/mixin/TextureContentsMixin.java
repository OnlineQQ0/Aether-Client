package dev.aether.mixin;

import dev.aether.util.ArmorRecolor;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Aether PvP: recolours the game's own netherite and diamond armor as it loads (see ArmorRecolor). */
@Mixin(TextureContents.class)
public abstract class TextureContentsMixin {
	@Inject(method = "load", at = @At("RETURN"))
	private static void aether$recolorArmor(ResourceManager manager, Identifier id, CallbackInfoReturnable<TextureContents> cir) {
		int[][] ramp = ArmorRecolor.rampFor(id.getPath());
		if (ramp == null || !id.getNamespace().equals("minecraft")) return;
		try {
			// only while the Aether PvP pack is on, and only the game's own texture (another pack's armor stays as drawn)
			if (manager.listPacks().noneMatch(p -> p.packId().contains("aether_pvp"))) return;
			if (!manager.getResourceOrThrow(id).sourcePackId().equals("vanilla")) return;
			ArmorRecolor.apply(cir.getReturnValue().image(), ramp);
		} catch (Exception e) {
			dev.aether.AetherClient.LOG.warn("Aether PvP: could not recolour {}", id, e);
		}
	}
}
