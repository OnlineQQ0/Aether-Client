package dev.aether.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where a chest window is on screen, to draw beside it. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
	@Accessor("leftPos")
	int aether$left();

	@Accessor("topPos")
	int aether$top();

	@Accessor("imageWidth")
	int aether$width();

	@Accessor("imageHeight")
	int aether$height();

	@Accessor("playerInventoryTitle")
	Component aether$inventoryTitle();
}
