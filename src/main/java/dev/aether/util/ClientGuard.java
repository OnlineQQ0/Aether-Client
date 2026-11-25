package dev.aether.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aether.AetherClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FreeType;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.URL;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/** Defences against what a server can do to a client: read its mods, probe its network, hurt it with fonts or packet floods. */
public final class ClientGuard {
	private static volatile Set<String> vanillaKeys;
	private static volatile Boolean oldFreeType;

	private ClientGuard() {
	}

	// ---- text that goes back to the server

	/**
	 * Turns a component into text the way a client without mods would: only translations and key names the game itself
	 * ships resolve, everything else stays its raw key. Signs and anvils send this text to the server, which is how
	 * servers read installed mods (MC-265322). Resolving nothing at all would look different from vanilla and give the
	 * client away just as well.
	 */
	public static String asVanilla(Supplier<String> text) {
		Set<String> keys = vanillaKeys();
		if (keys.isEmpty()) return text.get();
		Language real = Language.getInstance();
		Language.inject(new VanillaOnly(real, keys));
		try {
			return text.get();
		} finally {
			Language.inject(real);
		}
	}

	public static boolean isVanillaKey(String key) {
		return vanillaKeys().contains(key);
	}

	public static boolean resolvingAsVanilla() {
		return Language.getInstance() instanceof VanillaOnly;
	}

	private static Set<String> vanillaKeys() {
		Set<String> keys = vanillaKeys;
		if (keys != null) return keys;
		keys = new HashSet<>();
		var lang = Minecraft.getInstance().getVanillaPackResources().getResource(PackType.CLIENT_RESOURCES, Identifier.withDefaultNamespace("lang/en_us.json"));
		if (lang == null) return Set.of();
		try (InputStream in = lang.get()) {
			JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			keys.addAll(json.keySet());
		} catch (Exception e) {
			AetherClient.LOG.warn("Couldn't read the game's own translation keys", e);
			return Set.of();
		}
		vanillaKeys = keys;
		return keys;
	}

	private static final class VanillaOnly extends Language {
		private final Language real;
		private final Set<String> keys;

		VanillaOnly(Language real, Set<String> keys) {
			this.real = real;
			this.keys = keys;
		}

		@Override
		public String getOrDefault(String key, String fallback) {
			return keys.contains(key) ? real.getOrDefault(key, fallback) : fallback;
		}

		@Override
		public boolean has(String key) {
			return keys.contains(key) && real.has(key);
		}

		@Override
		public boolean isDefaultRightToLeft() {
			return real.isDefaultRightToLeft();
		}

		@Override
		public FormattedCharSequence getVisualOrder(FormattedText text) {
			return real.getVisualOrder(text);
		}
	}

	// ---- server resource packs

	/**
	 * Whether a resource pack address points into the player's own machine or home network. A server can make the
	 * client fetch such an address and learn from the answer what runs there (a router, a local service, a launcher).
	 */
	public static boolean pointsInside(URL url) {
		try {
			for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
				if (isInside(address)) return true;
			}
			return false;
		} catch (Exception e) {
			// an address that doesn't resolve fails to download anyway
			return false;
		}
	}

	/** The server itself is on this machine or the home network: then its packs may be too. */
	public static boolean isInside(SocketAddress server) {
		return server instanceof InetSocketAddress socket && socket.getAddress() != null && isInside(socket.getAddress());
	}

	private static boolean isInside(InetAddress address) {
		if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress() || address.isAnyLocalAddress()
			|| address.isMulticastAddress()) return true;
		byte[] raw = address.getAddress();
		if (address instanceof Inet6Address) return (raw[0] & 0xFE) == 0xFC; // unique local fc00::/7
		// carrier-grade NAT 100.64.0.0/10
		return (raw[0] & 0xFF) == 100 && (raw[1] & 0xC0) == 64;
	}

	// ---- fonts

	/**
	 * FreeType before 2.15 lets the hinting program inside a font write past its buffer (minecraft2shell). The Aether
	 * launcher ships 2.15; started from another launcher the game may still have an old one, and then fonts are loaded
	 * without hinting, so a font's own program never runs.
	 */
	public static boolean oldFreeType() {
		if (oldFreeType != null) return oldFreeType;
		synchronized (FreeTypeUtil.LIBRARY_LOCK) {
			if (oldFreeType != null) return oldFreeType;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer major = stack.mallocInt(1), minor = stack.mallocInt(1), patch = stack.mallocInt(1);
				FreeType.FT_Library_Version(FreeTypeUtil.getLibrary(), major, minor, patch);
				oldFreeType = major.get(0) < 2 || major.get(0) == 2 && minor.get(0) < 15;
				AetherClient.LOG.info("FreeType {}.{}.{}{}", major.get(0), minor.get(0), patch.get(0), oldFreeType ? ": fonts load without hinting" : "");
			}
		}
		return oldFreeType;
	}

	// ---- packet floods

	private static final int SECOND = 1000;
	/** Packets per second no real server sends for long; joining a big server peaks at a few thousand. */
	private static final int FLOOD_RATE = 25_000, FLOOD_SECONDS = 3, BURST_RATE = 120_000;
	private static long windowStart;
	private static int windowCount, floodSeconds;

	/**
	 * Counted on the network thread for every packet from the server. Each one is queued for the game thread, so a
	 * flood fills memory faster than the game can work it off. Returns why to drop the connection, or null.
	 */
	public static String onPacket() {
		long now = System.currentTimeMillis();
		windowCount++;
		if (windowCount > BURST_RATE) return "burst";
		if (now - windowStart < SECOND) return null;
		int rate = windowCount;
		windowStart = now;
		windowCount = 0;
		floodSeconds = rate > FLOOD_RATE ? floodSeconds + 1 : 0;
		if (floodSeconds >= FLOOD_SECONDS) return rate + " packets/s for " + floodSeconds + " s";
		Runtime runtime = Runtime.getRuntime();
		double used = (double) (runtime.totalMemory() - runtime.freeMemory()) / runtime.maxMemory();
		if (rate > FLOOD_RATE / 3 && used > 0.92) return rate + " packets/s with memory " + Math.round(used * 100) + "% full";
		return null;
	}

	public static void resetFlood() {
		windowStart = System.currentTimeMillis();
		windowCount = 0;
		floodSeconds = 0;
	}
}
