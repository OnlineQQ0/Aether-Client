package dev.aether.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aether.config.ConfigManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Roughly where you and the server are, from their IP addresses, asked of ipwho.is only while the Earth page is
 * open and only after you agreed there. City-level at best; a server behind DDoS protection shows the protection's site.
 */
public final class GeoLookup {
	public record Place(String ip, String city, String country, String isp, double lat, double lon) {
	}

	public enum State {NONE, LOCAL, LOADING, ERROR, READY}

	private static final String SERVICE = "https://ipwho.is/";
	private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Aether location");
		t.setDaemon(true);
		return t;
	});

	private static HttpClient client;
	private static volatile Place me, server;
	private static volatile State meState = State.NONE, serverState = State.NONE;
	private static String serverHost;

	private GeoLookup() {
	}

	public static Place me() {
		return me;
	}

	public static Place server() {
		return server;
	}

	public static State meState() {
		return meState;
	}

	public static State serverState() {
		return serverState;
	}

	/** The server's name for the page: the one you're on, else the last one; null with none. */
	public static String serverHost() {
		return serverHost;
	}

	private static String currentHost(Minecraft mc) {
		var current = mc.getCurrentServer();
		if (current != null) return current.ip;
		return mc.getConnection() != null || ConfigManager.UI.lastServerIp.isEmpty() ? null : ConfigManager.UI.lastServerIp;
	}

	/** Called while the page is open: starts whatever hasn't been looked up yet. */
	public static void update() {
		Minecraft mc = Minecraft.getInstance();
		if (meState == State.NONE) {
			meState = State.LOADING;
			POOL.submit(() -> {
				Place p = ask("");
				me = p;
				meState = p == null ? State.ERROR : State.READY;
			});
		}
		String host = currentHost(mc);
		if (host == null ? serverHost == null && serverState != State.NONE : host.equals(serverHost) && serverState != State.NONE) return;
		serverHost = host;
		server = null;
		if (host == null) {
			serverState = State.LOCAL;
			return;
		}
		serverState = State.LOADING;
		InetAddress connected = connectedAddress(mc);
		POOL.submit(() -> {
			try {
				InetAddress address = connected != null ? connected : InetAddress.getByName(ServerAddress.parseString(host).getHost());
				if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
					serverState = State.LOCAL;
					return;
				}
				Place p = ask(address.getHostAddress());
				server = p;
				serverState = p == null ? State.ERROR : State.READY;
			} catch (Exception e) {
				serverState = State.ERROR;
			}
		});
	}

	public static void refresh() {
		me = server = null;
		meState = serverState = State.NONE;
		serverHost = null;
	}

	/** The address actually connected to, which beats resolving the name again. */
	private static InetAddress connectedAddress(Minecraft mc) {
		if (mc.getConnection() == null) return null;
		return mc.getConnection().getConnection().getRemoteAddress() instanceof InetSocketAddress socket ? socket.getAddress() : null;
	}

	private static Place ask(String ip) {
		try {
			if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
			HttpRequest request = HttpRequest.newBuilder(URI.create(SERVICE + ip)).timeout(Duration.ofSeconds(10)).header("Accept", "application/json").GET().build();
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) return null;
			JsonObject o = JsonParser.parseString(response.body()).getAsJsonObject();
			if (!o.has("success") || !o.get("success").getAsBoolean()) return null;
			String isp = o.has("connection") && o.getAsJsonObject("connection").has("isp") ? o.getAsJsonObject("connection").get("isp").getAsString() : "";
			return new Place(o.get("ip").getAsString(), o.get("city").getAsString(), o.get("country").getAsString(), isp, o.get("latitude").getAsDouble(), o.get("longitude").getAsDouble());
		} catch (Exception e) {
			return null;
		}
	}

	/** Kilometres along the Earth's surface. */
	public static double distanceKm(Place a, Place b) {
		double dLat = Math.toRadians(b.lat - a.lat), dLon = Math.toRadians(b.lon - a.lon);
		double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * Math.pow(Math.sin(dLon / 2), 2);
		return 2 * 6371 * Math.asin(Math.min(1, Math.sqrt(h)));
	}
}
