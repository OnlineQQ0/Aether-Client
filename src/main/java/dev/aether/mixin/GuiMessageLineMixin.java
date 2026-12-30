package dev.aether.mixin;

import dev.aether.util.ChatFace;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Chat+ heads: a line carries the writer of its message. */
@Mixin(GuiMessage.Line.class)
public abstract class GuiMessageLineMixin implements ChatFace {
	@Unique
	private PlayerInfo aether$writer;
	@Unique
	private boolean aether$headed;

	@Override
	public PlayerInfo aether$writer() {
		return aether$writer;
	}

	@Override
	public boolean aether$headed() {
		return aether$headed;
	}

	@Override
	public void aether$write(PlayerInfo writer, boolean headed) {
		aether$writer = writer;
		aether$headed = headed;
	}
}
