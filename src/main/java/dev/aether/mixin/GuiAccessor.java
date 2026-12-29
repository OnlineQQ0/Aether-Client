package dev.aether.mixin;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The title on screen, for drawing it as a movable HUD element. */
@Mixin(Gui.class)
public interface GuiAccessor {
	@Accessor("overlayMessageString")
	Component aether$overlayMessage();

	@Accessor("overlayMessageTime")
	int aether$overlayTime();

	@Accessor("title")
	Component aether$title();

	@Accessor("subtitle")
	Component aether$subtitle();

	@Accessor("titleTime")
	int aether$titleTime();

	@Accessor("titleFadeInTime")
	int aether$fadeIn();

	@Accessor("titleStayTime")
	int aether$stay();

	@Accessor("titleFadeOutTime")
	int aether$fadeOut();
}
