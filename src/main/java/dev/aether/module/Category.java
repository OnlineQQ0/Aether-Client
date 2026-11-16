package dev.aether.module;

public enum Category {
	COMBAT("Combat", "Precision in every encounter."),
	PLAYER("Player", "Inventory and item handling, done right."),
	RENDER("Render", "See what is coming before it lands."),
	EFFECTS("Effects", "Every hit and kill, felt."),
	HUD("HUD", "What you need on screen, where you want it."),
	CHAT("Chat & Server", "Chat, servers and your session."),
	MISC("Misc", "The client itself: menus and screenshots.");

	public final String title;
	public final String subtitle;

	Category(String title, String subtitle) {
		this.title = title;
		this.subtitle = subtitle;
	}
}
