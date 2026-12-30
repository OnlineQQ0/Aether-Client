package dev.aether.modules;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.authlib.yggdrasil.ProfileNotFoundException;
import com.mojang.authlib.yggdrasil.ProfileResult;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.StringSetting;
import dev.aether.ui.AetherScreen;
import dev.aether.ui.L;
import dev.aether.util.Combat;
import dev.aether.util.Notify;
import dev.aether.util.SafeFile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * The skin of a licensed account, known by its nick, on whoever plays: in the main menu and in the world for the player's own eyes,
 * and for everybody on servers that have a /skin command. What was found is kept, so a start of the game asks nobody.
 */
public class AccountSkin extends Module {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("skin.json");
	private static final Pattern NICK = Pattern.compile("\\w{2,16}");
	/** A nick is looked up when nobody has typed for that long. */
	private static final long TYPED = 1000;
	private static final long FRESH = 3_600_000, AGAIN = 60_000;
	/** A server first moves a player around and asks for the password; the command waits for the end of that. */
	private static final long SETTLED = 10_000, TRY_AGAIN = 60_000;
	private static final int TRIES = 2;

	private final StringSetting nick = add(new StringSetting("nick", "Nick", "", 16, ""));
	private final BoolSetting servers = bool("servers", "On servers too", true);

	private record Found(String nick, GameProfile owner, long at) {
	}

	private Found found;
	private PlayerSkin worn;
	private CompletableFuture<Optional<PlayerSkin>> loading;

	private String typed = "";
	private long typedAt, askedAt;
	private boolean asking, missing;

	private Object level;
	private long settledAt;
	private int tries;

	public AccountSkin() {
		super("skin", "Skin", "The skin of a licensed account", Category.RENDER, "user");
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> read());
		// modules tick only inside a world, and the main menu shows the skin as well
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (isEnabled()) follow();
		});
		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> tries = 0);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> client.execute(() -> level = null));
	}

	/** Null while the module is off or the skin isn't there yet. */
	public PlayerSkin worn() {
		return isEnabled() ? worn : null;
	}

	@Override
	public void onDisable() {
		typed = "";
		level = null;
	}

	private void follow() {
		String wanted = nick.get().trim();
		long now = Util.getMillis();
		if (!wanted.equals(typed)) {
			typed = wanted;
			typedAt = now;
			askedAt = 0;
			missing = false;
		}
		if (found != null && !found.nick.equalsIgnoreCase(wanted)) {
			found = null;
			worn = null;
			loading = null;
		}
		if (found != null && worn == null && loading == null) loading = mc.getSkinManager().get(found.owner);
		if (loading != null && loading.isDone()) {
			// a picture that couldn't be fetched is tried again with the next look at the account
			worn = loading.exceptionally(failed -> Optional.empty()).join().orElse(null);
			loading = null;
			if (worn == null) found = null;
		}
		if (asking || missing || now - typedAt < TYPED || !NICK.matcher(wanted).matches()) return;
		if (found != null && System.currentTimeMillis() - found.at < FRESH || askedAt != 0 && now - askedAt < AGAIN) return;
		askedAt = now;
		asking = true;
		CompletableFuture.supplyAsync(() -> lookUp(wanted), Util.nonCriticalIoPool()).whenCompleteAsync((owner, failed) -> {
			asking = false;
			if (failed == null) arrived(wanted, owner);
			else AetherClient.LOG.warn("Skin: could not ask for {}: {}", wanted, failed.getMessage());
		}, mc);
	}

	/** Empty when there is no such account; without an answer it throws. */
	private Optional<GameProfile> lookUp(String name) {
		UUID[] id = new UUID[1];
		mc.services().profileRepository().findProfilesByNames(new String[]{name}, new ProfileLookupCallback() {
			@Override
			public void onProfileLookupSucceeded(String known, UUID account) {
				id[0] = account;
			}

			@Override
			public void onProfileLookupFailed(String unknown, Exception why) {
				if (!(why instanceof ProfileNotFoundException)) throw new IllegalStateException(why);
			}
		});
		if (id[0] == null) return Optional.empty();
		ProfileResult account = mc.services().sessionService().fetchProfile(id[0], true);
		if (account == null) throw new IllegalStateException("no answer about the account");
		return Optional.of(account.profile());
	}

	private void arrived(String name, Optional<GameProfile> owner) {
		if (!name.equals(typed)) return;
		if (owner.isEmpty()) {
			missing = true;
			found = null;
			worn = null;
			loading = null;
			String text = L.ui("skin.missing", "No such account") + ": " + name;
			if (mc.screen instanceof AetherScreen menu) menu.toast(text);
			else if (mc.level != null) Notify.show(Notify.Kind.CLIENT, text);
			return;
		}
		boolean same = found != null && found.nick.equalsIgnoreCase(name) && textures(found.owner).equals(textures(owner.get()));
		found = new Found(name, owner.get(), System.currentTimeMillis());
		// the text about an account's textures has the time in it, so the picture is only taken anew when it is another one
		if (!same) loading = mc.getSkinManager().get(found.owner);
		tries = 0;
		String text = write(found).toString();
		SafeFile.later(FILE, () -> text);
	}

	private String textures(GameProfile owner) {
		var skin = mc.services().sessionService().getTextures(owner).skin();
		return skin == null ? "" : skin.getUrl();
	}

	@Override
	public void onTick() {
		if (!servers.get() || worn == null || tries >= TRIES || mc.isLocalServer() || mc.getConnection() == null) return;
		long now = Util.getMillis();
		if (mc.level != level) {
			level = mc.level;
			settledAt = now + SETTLED;
		}
		if (now < settledAt || mc.screen != null || Combat.active()) return;
		settledAt = now + TRY_AGAIN;
		PlayerInfo me = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		if (me == null || me.getSkin().body().equals(worn.body())) return;
		if (mc.getConnection().getCommands().getRoot().getChild("skin") == null) return;
		tries++;
		mc.getConnection().sendCommand("skin " + found.nick);
	}

	private void read() {
		if (!SafeFile.exists(FILE)) return;
		try {
			JsonObject kept = JsonParser.parseString(SafeFile.read(FILE)).getAsJsonObject();
			String name = kept.get("nick").getAsString();
			// an account that never chose a skin has no textures
			PropertyMap properties = !kept.has("textures") ? PropertyMap.EMPTY
					: new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", kept.get("textures").getAsString(), kept.get("signature").getAsString())));
			found = new Found(name, new GameProfile(UUID.fromString(kept.get("id").getAsString()), name, properties), kept.get("at").getAsLong());
		} catch (IOException | JsonParseException | IllegalStateException | IllegalArgumentException | NullPointerException e) {
			AetherClient.LOG.warn("Skin: {} can't be read, the account is looked up again", FILE.getFileName(), e);
		}
	}

	private static JsonObject write(Found found) {
		JsonObject kept = new JsonObject();
		kept.addProperty("nick", found.nick);
		kept.addProperty("id", found.owner.id().toString());
		found.owner.properties().get("textures").stream().findFirst().ifPresent(textures -> {
			kept.addProperty("textures", textures.value());
			kept.addProperty("signature", textures.signature() == null ? "" : textures.signature());
		});
		kept.addProperty("at", found.at);
		return kept;
	}
}
