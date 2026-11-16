package dev.aether.config;

import com.google.gson.JsonObject;

import java.util.Map;
import java.util.TreeMap;

/** Where the menu was when it was closed, so it reopens in the same place. */
public class UiState {
	/** A category name, or CONFIGS / THEMES. */
	public String page = "COMBAT";
	public String selectedModule = "hit_reg";
	public String filter = "ALL";
	public double gridScroll;
	public double settingsScroll;
	/** The last server joined, for the main menu's "Continue" button. */
	public String lastServerName = "", lastServerIp = "";
	/** Server address to the config it switches to on joining. */
	public final Map<String, String> serverConfigs = new TreeMap<>();
	/** Agreed on the Earth page to ask an outside service where the IPs are. */
	public boolean earthLookup;
	/** Addresses are masked in the client's menus. */
	public boolean hideIps;

	/** An address as the menus should show it. */
	public String address(String address) {
		return hideIps ? "•••.•••.•••.•••" : address;
	}

	public JsonObject save() {
		JsonObject o = new JsonObject();
		o.addProperty("page", page);
		o.addProperty("selectedModule", selectedModule == null ? "" : selectedModule);
		o.addProperty("filter", filter);
		o.addProperty("gridScroll", gridScroll);
		o.addProperty("settingsScroll", settingsScroll);
		o.addProperty("lastServerName", lastServerName);
		o.addProperty("lastServerIp", lastServerIp);
		JsonObject servers = new JsonObject();
		serverConfigs.forEach(servers::addProperty);
		o.add("serverConfigs", servers);
		o.addProperty("earthLookup", earthLookup);
		o.addProperty("hideIps", hideIps);
		return o;
	}

	public void load(JsonObject o) {
		if (o.has("page")) page = o.get("page").getAsString();
		if (o.has("selectedModule")) selectedModule = o.get("selectedModule").getAsString();
		if (selectedModule != null && selectedModule.isEmpty()) selectedModule = null;
		if (o.has("filter")) filter = o.get("filter").getAsString();
		if (o.has("gridScroll")) gridScroll = o.get("gridScroll").getAsDouble();
		if (o.has("settingsScroll")) settingsScroll = o.get("settingsScroll").getAsDouble();
		if (o.has("lastServerName")) lastServerName = o.get("lastServerName").getAsString();
		if (o.has("lastServerIp")) lastServerIp = o.get("lastServerIp").getAsString();
		if (o.has("earthLookup")) earthLookup = o.get("earthLookup").getAsBoolean();
		if (o.has("hideIps")) hideIps = o.get("hideIps").getAsBoolean();
		serverConfigs.clear();
		if (o.has("serverConfigs")) o.getAsJsonObject("serverConfigs").entrySet().forEach(e -> serverConfigs.put(e.getKey(), e.getValue().getAsString()));
	}
}
