package dev.aether.arena;

import com.mojang.authlib.GameProfile;
import dev.aether.mixin.ServerGamePacketListenerInvoker;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * An opponent: a real player on the world's own server, joined through a connection that goes nowhere. It takes
 * damage, knockback and potion splashes like anyone else and the game sends it to the client as a player with a
 * skin. Nobody sends it movement, so it runs its own physics each tick and its {@link BotBrain} sets the inputs.
 */
public final class ArenaBot extends ServerPlayer {
	/** All skin layers shown, as a real client asks for. */
	private static final ClientInformation LOOKS = new ClientInformation("en_us", 2, ChatVisiblity.HIDDEN, false, 0x7F, HumanoidArm.RIGHT, false, false, ParticleStatus.MINIMAL);

	final int slot;
	BotBrain brain;
	/** Out of the clients' sight after the death animation, until the next round brings it back. */
	boolean hidden;

	private ArenaBot(MinecraftServer server, ServerLevel level, GameProfile profile, int slot) {
		super(server, level, profile, LOOKS);
		this.slot = slot;
	}

	static ArenaBot join(MinecraftServer server, ServerLevel level, int slot, Vec3 at, float yaw) {
		// the same id for a slot every time: the same skin, and no new player file per round
		UUID id = UUID.nameUUIDFromBytes(("aether-arena-bot-" + slot).getBytes(StandardCharsets.UTF_8));
		GameProfile profile = new GameProfile(id, "Bot" + (slot + 1));
		ArenaBot bot = new ArenaBot(server, level, profile, slot);
		bot.snapTo(at.x, at.y, at.z, yaw, 0);
		server.getPlayerList().placeNewPlayer(new Nowhere(), bot, new CommonListenerCookie(profile, 0, LOOKS, false));
		// a real client reports when it has loaded the world; until then a player can't be hurt
		((ServerGamePacketListenerInvoker) bot.connection).aether$markClientLoaded();
		return bot;
	}

	void leave() {
		if (hidden) show();
		level().getServer().getPlayerList().remove(this);
	}

	void hide() {
		if (hidden) return;
		hidden = true;
		level().getChunkSource().removeEntity(this);
	}

	/** Back in the clients' sight as a fresh entity, so nothing of the death animation is left on their side. */
	void show() {
		if (!hidden) return;
		hidden = false;
		level().getChunkSource().addEntity(this);
	}

	@Override
	public void tick() {
		if (!hidden && tickCount % 10 == 0) level().getChunkSource().move(this);
		if (brain != null && isAlive()) brain.tick();
		super.tick();
		// what the network handler does for a real player once its movement arrives
		doTick();
	}

	/** Lies dead for the animation, then puffs away; the arena revives it for the next round. */
	@Override
	protected void tickDeath() {
		if (deathTime < 20) deathTime++;
		if (deathTime == 20 && !hidden) {
			level().broadcastEntityEvent(this, (byte) 60);
			hide();
		}
	}

	/** A connection that drops everything sent down it. */
	private static final class Nowhere extends net.minecraft.network.Connection {
		Nowhere() {
			super(PacketFlow.SERVERBOUND);
		}

		@Override
		public void send(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush) {
		}

		@Override
		public void flushChannel() {
		}

		@Override
		public boolean isConnected() {
			return true;
		}

		@Override
		public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocol, T listener) {
		}

		@Override
		public void setupOutboundProtocol(ProtocolInfo<?> protocol) {
		}

		@Override
		public void setReadOnly() {
		}

		@Override
		public void handleDisconnection() {
		}

		@Override
		public void disconnect(DisconnectionDetails details) {
		}
	}
}
