package dev.aether.util;

import dev.aether.module.ModuleManager;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Who killed the player, with what and where, for the journal and the clip of a death. The server says who dealt each
 * hit; the last one before a death, or the game's own death message, names the killer. A death shows up as the combat
 * kill packet, as health at zero, or as both in either order, and is told once.
 */
public final class Deaths {
	/** A hit this recent is what killed. */
	private static final long FATAL_WITHIN = 3_000;
	/** Falling, burning or drowning this soon after a player's hit is that player's kill. */
	private static final long CREDIT_WITHIN = 10_000;
	/** How long health at zero waits for the packet with the message. */
	private static final long MESSAGE_WITHIN = 1_000;
	private static final long SAME_DEATH = 1_500;

	private record Hit(long at, String name, String kind, String weapon, String cause) {
	}

	private record Place(long at, int x, int y, int z, String dimension, String server) {
	}

	private static Hit last, byPlayer;
	private static boolean dead;
	private static long toldAt;
	/** Health is at zero and the message may still come. */
	private static Place unexplained;

	private Deaths() {
	}

	static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			onRespawn();
			// joined on the death screen, that is an old death; health above zero says otherwise
			dead = true;
			last = byPlayer = null;
		});
	}

	/** A hit on the player themselves. */
	public static void onDamage(DamageSource source) {
		Entity attacker = source.getEntity();
		LocalPlayer me = Minecraft.getInstance().player;
		String kind = attacker == null ? kindByType(source) : attacker == me ? "self" : attacker instanceof Player ? "player" : "mob";
		ItemStack weapon = attacker != me && attacker instanceof LivingEntity living ? living.getMainHandItem() : ItemStack.EMPTY;
		String cause = source.typeHolder().unwrapKey().map(type -> type.identifier().toShortString()).orElse(source.getMsgId());
		last = new Hit(System.currentTimeMillis(), attacker == null ? null : nameOf(attacker), kind, weapon.isEmpty() ? null : Journal.plain(weapon.getHoverName().getString()), cause);
		if (!kind.equals("player")) return;
		byPlayer = last;
		Combat.blow();
	}

	/** The attacker can be too far away for the client to know them; the type still says what they are. */
	private static String kindByType(DamageSource source) {
		if (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.PLAYER_EXPLOSION)) return "player";
		return source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_PROJECTILE) ? "mob" : "world";
	}

	private static String nameOf(Entity entity) {
		return entity instanceof Player player ? player.getGameProfile().name() : Journal.plain(entity.getName().getString());
	}

	public static void onKilled(Component message) {
		if (dead) return;
		tell(unexplained != null ? unexplained : here(), message);
	}

	public static void onHealth(float health) {
		if (health > 0) {
			if (unexplained == null) dead = false;
			return;
		}
		// the last life's zero can still be on its way after an instant respawn
		if (dead || unexplained != null || System.currentTimeMillis() - toldAt < SAME_DEATH) return;
		Place place = here();
		unexplained = place;
		CompletableFuture.delayedExecutor(MESSAGE_WITHIN, TimeUnit.MILLISECONDS, Minecraft.getInstance()).execute(() -> {
			if (unexplained == place) tell(place, null);
		});
	}

	public static void onRespawn() {
		if (unexplained != null) tell(unexplained, null);
		dead = false;
	}

	private static Place here() {
		Minecraft mc = Minecraft.getInstance();
		var server = Journal.online() ? mc.getCurrentServer() : null;
		return new Place(System.currentTimeMillis(), mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ(),
				mc.player.level().dimension().identifier().toString(), server == null ? null : server.ip);
	}

	private static void tell(Place place, Component message) {
		dead = true;
		toldAt = System.currentTimeMillis();
		unexplained = null;
		Hit fatal = last != null && place.at - last.at < FATAL_WITHIN ? last : null;
		Hit killer = fatal;
		if (killer == null || killer.name == null) {
			Hit named = named(message);
			boolean byWorld = killer == null || killer.kind.equals("world");
			boolean credit = byPlayer != null && place.at - byPlayer.at < CREDIT_WITHIN;
			// the hit knows the weapon, the message mostly doesn't
			if (credit && (named == null ? byWorld : named.name.equals(byPlayer.name))) killer = byPlayer;
			else if (named != null) killer = named;
		}
		last = byPlayer = null;
		if (place.server != null) {
			Journal.addAt(place.at, "death", "killer", killer == null ? null : killer.name, "killerKind", killer == null ? "world" : killer.kind,
					"weapon", killer == null ? null : killer.weapon, "cause", fatal != null ? fatal.cause : causeOf(message),
					"message", message == null ? null : Journal.plain(message.getString()),
					"x", place.x, "y", place.y, "z", place.z, "dimension", place.dimension, "server", place.server);
		}
		ModuleManager.INSTANT_REPLAY.onDeath(place.at, place.server != null);
	}

	/** The killer as the game's own message names them: its second argument, and the weapon as the third. */
	private static Hit named(Component message) {
		TranslatableContents death = deathMessage(message);
		// "[Intentional Game Design]" stands in the killer's place there
		if (death == null || death.getArgs().length < 2 || death.getKey().endsWith(".message")) return null;
		String name = Journal.plain(death.getArgument(1).getString());
		String kind = "mob";
		if (death.getArgs()[1] instanceof Component who && who.getStyle().getHoverEvent() instanceof HoverEvent.ShowEntity(HoverEvent.EntityTooltipInfo entity)) {
			if (entity.type == EntityType.PLAYER) kind = "player";
			// the name on show can carry a rank or a clan
			if (entity.name.isPresent()) name = Journal.plain(entity.name.get().getString());
		} else if (name != null && Minecraft.getInstance().getConnection() != null && Minecraft.getInstance().getConnection().getPlayerInfo(name) != null) {
			kind = "player";
		}
		if (name == null) return null;
		if (name.equals(Minecraft.getInstance().getUser().getName())) return new Hit(0, name, "self", null, null);
		String weapon = death.getArgs().length > 2 ? Journal.plain(death.getArgument(2).getString()) : null;
		if (weapon != null && weapon.length() > 2 && weapon.startsWith("[") && weapon.endsWith("]")) weapon = weapon.substring(1, weapon.length() - 1);
		return new Hit(0, name, kind, weapon, null);
	}

	/** Without a hit that explains it: what the message is about, "death.attack.drown.player" is "drown". */
	private static String causeOf(Component message) {
		TranslatableContents death = deathMessage(message);
		if (death == null) return "generic";
		if (death.getKey().startsWith("death.fell.")) return "fall";
		String[] parts = death.getKey().split("\\.");
		return parts.length > 2 ? parts[2] : "generic";
	}

	private static TranslatableContents deathMessage(Component message) {
		return message != null && message.getContents() instanceof TranslatableContents translatable && translatable.getKey().startsWith("death.") ? translatable : null;
	}
}
