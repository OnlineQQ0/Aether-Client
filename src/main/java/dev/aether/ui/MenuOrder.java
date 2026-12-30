package dev.aether.ui;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The order of the cards in the menu: what belongs together stands together under a small caption, the most used first. */
final class MenuOrder {
	/** name is null in a section too small for captions. */
	record Group(String id, String name) {
		String caption() {
			return L.ui("group." + id, name);
		}
	}

	private static final Map<String, Group> GROUP_OF = new HashMap<>();
	private static final Map<String, Integer> PLACE = new HashMap<>();
	private static final Map<Category, List<Module>> SECTIONS = new EnumMap<>(Category.class);

	static {
		group("hits", "Hits", "hit_reg", "arrow_fix", "friendly_fire", "training_bot");
		group("enemies", "Enemies and totems", "totem_fix", "totem_pops", "enemy_timers", "shield_indicator");

		group("controls", "Controls", "auto_sprint", "freelook", "click_pearl", "fast_use", "slot_fix", "auto_input");
		group("items", "Items", "kits", "chest_memory", "item_tips", "item_editor");

		group("world", "World", "custom_sky", "client_world", "custom_fog", "fullbright", "nature", "living_world", "crystals");
		group("screen", "Screen", "clean_screen", "motion_blur", "color_grade", "stretched_res");
		group("players", "Players", "nametags", "friend_highlight", "skin", "cosmetics", "view_model");
		group("things", "Things", "item_physics", "loot_highlight", "enchant_icons", "glint");
		group("aim", "Aim", "trajectories", "block_outline");

		group("blows", "Blows", "hit_effects", "juicy_hits", "swing_trail", "damage_numbers", "kill_effect");
		group("flashes", "Flashes", "totem_flash", "explosions", "trails");

		group("hud", null, "item_hud", "bars", "item_windows", "notifications", "event_timers", "pearl_timer");

		group("chat", "Chat and players", "chat_plus", "tab_list", "friend_alerts", "auto_gg");
		group("entry", "Getting in", "auto_login", "auto_reconnect", "server_shortcuts", "menu_navigator");
		group("session", "Session", "protection", "leave_confirm", "discord_status");

		group("client", null, "title_menu", "death_screen", "sound_volume", "screenshots", "instant_replay");
	}

	private MenuOrder() {
	}

	private static void group(String id, String name, String... modules) {
		Group group = new Group(id, name);
		for (String module : modules) {
			PLACE.put(module, PLACE.size());
			GROUP_OF.put(module, group);
		}
	}

	/** The modules of a section; one nobody gave a place comes last. */
	static List<Module> in(Category category) {
		return SECTIONS.computeIfAbsent(category, section -> {
			List<Module> modules = new ArrayList<>(ModuleManager.in(section));
			modules.sort(Comparator.comparingInt(module -> PLACE.getOrDefault(module.id, Integer.MAX_VALUE)));
			return modules;
		});
	}

	static Group groupOf(Module module) {
		return GROUP_OF.get(module.id);
	}
}
