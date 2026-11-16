package dev.aether.mixin;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The anvil's name box, for the colour buttons above it. */
@Mixin(AnvilScreen.class)
public interface AnvilScreenAccessor {
	@Accessor("name")
	EditBox aether$name();
}
