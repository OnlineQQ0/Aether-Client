package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** A server can add boss bars without end; past what fits on any screen the newest are dropped. */
@Mixin(BossHealthOverlay.class)
public abstract class BossHealthOverlayMixin {
	private static final int MAX_BARS = 32;

	@Shadow
	@Final
	Map<UUID, LerpingBossEvent> events;

	@Inject(method = "update", at = @At("TAIL"))
	private void aether$barCap(ClientboundBossEventPacket packet, CallbackInfo ci) {
		if (events.size() <= MAX_BARS || ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.limits()) return;
		Iterator<UUID> ids = events.keySet().iterator();
		for (int kept = 0; ids.hasNext(); kept++) {
			ids.next();
			if (kept >= MAX_BARS) ids.remove();
		}
	}
}
