package dev.aether.mixin;

import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Chat+ search: the lines about how a command is written, shown when there is no list of suggestions. */
@Mixin(CommandSuggestions.class)
public interface CommandSuggestionsAccessor {
	@Accessor("commandUsage")
	List<FormattedCharSequence> aether$usage();
}
