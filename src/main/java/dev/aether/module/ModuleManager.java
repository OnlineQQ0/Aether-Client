package dev.aether.module;

import dev.aether.modules.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ModuleManager {
	private static final List<Module> MODULES = new ArrayList<>();

	public static HitRegFix HIT_REG;
	public static ArrowFix ARROW_FIX;
	public static TotemFix TOTEM_FIX;
	public static SlotFix SLOT_FIX;
	public static Kits KITS;
	public static ChestMemory CHEST_MEMORY;
	public static ClickPearl CLICK_PEARL;
	public static FastUse FAST_USE;
	public static Trajectories TRAJECTORIES;
	public static AutoInput AUTO_INPUT;
	public static MenuNavigator MENU_NAVIGATOR;
	public static FriendlyFire FRIENDLY_FIRE;
	public static TotemPops TOTEM_POPS;
	public static PearlTimer PEARL_TIMER;
	public static FriendHighlight FRIEND_HIGHLIGHT;
	public static ItemHud ITEM_HUD;
	public static Bars BARS;
	public static FriendAlerts FRIEND_ALERTS;
	public static AutoGG AUTO_GG;
	public static Fullbright FULLBRIGHT;
	public static EnemyTimers ENEMY_TIMERS;
	public static ShieldIndicator SHIELD_INDICATOR;
	public static DamageNumbers DAMAGE_NUMBERS;
	public static Nametags NAMETAGS;
	public static Freelook FREELOOK;
	public static AutoSprint AUTO_SPRINT;
	public static ClientWorld CLIENT_WORLD;
	public static CleanScreen CLEAN_SCREEN;
	public static StretchedRes STRETCHED_RES;
	public static TrainingBot TRAINING_BOT;
	public static LeaveConfirm LEAVE_CONFIRM;
	public static Protection PROTECTION;
	public static HitEffects HIT_EFFECTS;
	public static JuicyHits JUICY_HITS;
	public static MotionBlur MOTION_BLUR;
	public static CustomFog CUSTOM_FOG;
	public static LootHighlight LOOT_HIGHLIGHT;
	public static CustomSky CUSTOM_SKY;
	public static ItemPhysics ITEM_PHYSICS;
	public static EnchantIcons ENCHANT_ICONS;
	public static ItemEditor ITEM_EDITOR;
	public static ViewModel VIEW_MODEL;
	public static Cosmetics COSMETICS;
	public static DiscordStatus DISCORD_STATUS;
	public static ItemTips ITEM_TIPS;
	public static SoundVolume SOUND_VOLUME;
	public static TabList TAB_LIST;
	public static ServerShortcuts SERVER_SHORTCUTS;
	public static EventTimers EVENT_TIMERS;
	public static ChatPlus CHAT_PLUS;
	public static AutoReconnect AUTO_RECONNECT;
	public static AutoLogin AUTO_LOGIN;
	public static InstantReplay INSTANT_REPLAY;
	public static Notifications NOTIFICATIONS;
	public static KillEffect KILL_EFFECT;
	public static TitleMenu TITLE_MENU;
	public static Screenshots SCREENSHOTS;
	public static BlockOutline BLOCK_OUTLINE;
	public static ColorGrade COLOR_GRADE;
	public static Glint GLINT;
	public static Nature NATURE;
	public static Crystals CRYSTALS;
	public static TotemFlash TOTEM_FLASH;
	public static Explosions EXPLOSIONS;
	public static Trails TRAILS;
	public static AccountSkin SKIN;
	public static ItemWindows ITEM_WINDOWS;
	public static DeathScreen DEATH_SCREEN;
	public static SwingTrail SWING_TRAIL;
	public static LivingWorld LIVING_WORLD;

	private ModuleManager() {
	}

	public static void init() {
		dev.aether.util.RenderTypes3D.prepare();
		HIT_REG = add(new HitRegFix());
		ARROW_FIX = add(new ArrowFix());
		TOTEM_FIX = add(new TotemFix());
		SLOT_FIX = add(new SlotFix());
		KITS = add(new Kits());
		CHEST_MEMORY = add(new ChestMemory());
		CLICK_PEARL = add(new ClickPearl());
		FAST_USE = add(new FastUse());
		TRAJECTORIES = add(new Trajectories());
		AUTO_INPUT = add(new AutoInput());
		MENU_NAVIGATOR = add(new MenuNavigator());
		FRIENDLY_FIRE = add(new FriendlyFire());
		TOTEM_POPS = add(new TotemPops());
		PEARL_TIMER = add(new PearlTimer());
		FRIEND_HIGHLIGHT = add(new FriendHighlight());
		ITEM_HUD = add(new ItemHud());
		BARS = add(new Bars());
		FRIEND_ALERTS = add(new FriendAlerts());
		AUTO_GG = add(new AutoGG());
		FULLBRIGHT = add(new Fullbright());
		ENEMY_TIMERS = add(new EnemyTimers());
		SHIELD_INDICATOR = add(new ShieldIndicator());
		DAMAGE_NUMBERS = add(new DamageNumbers());
		NAMETAGS = add(new Nametags());
		FREELOOK = add(new Freelook());
		AUTO_SPRINT = add(new AutoSprint());
		CLIENT_WORLD = add(new ClientWorld());
		CLEAN_SCREEN = add(new CleanScreen());
		STRETCHED_RES = add(new StretchedRes());
		TRAINING_BOT = add(new TrainingBot());
		LEAVE_CONFIRM = add(new LeaveConfirm());
		PROTECTION = add(new Protection());
		HIT_EFFECTS = add(new HitEffects());
		JUICY_HITS = add(new JuicyHits());
		MOTION_BLUR = add(new MotionBlur());
		CUSTOM_FOG = add(new CustomFog());
		LOOT_HIGHLIGHT = add(new LootHighlight());
		CUSTOM_SKY = add(new CustomSky());
		ITEM_PHYSICS = add(new ItemPhysics());
		ENCHANT_ICONS = add(new EnchantIcons());
		ITEM_EDITOR = add(new ItemEditor());
		VIEW_MODEL = add(new ViewModel());
		COSMETICS = add(new Cosmetics());
		DISCORD_STATUS = add(new DiscordStatus());
		CHAT_PLUS = add(new ChatPlus());
		AUTO_RECONNECT = add(new AutoReconnect());
		AUTO_LOGIN = add(new AutoLogin());
		INSTANT_REPLAY = add(new InstantReplay());
		NOTIFICATIONS = add(new Notifications());
		KILL_EFFECT = add(new KillEffect());
		TITLE_MENU = add(new TitleMenu());
		SCREENSHOTS = add(new Screenshots());
		ITEM_TIPS = add(new ItemTips());
		SOUND_VOLUME = add(new SoundVolume());
		TAB_LIST = add(new TabList());
		SERVER_SHORTCUTS = add(new ServerShortcuts());
		EVENT_TIMERS = add(new EventTimers());
		BLOCK_OUTLINE = add(new BlockOutline());
		COLOR_GRADE = add(new ColorGrade());
		GLINT = add(new Glint());
		NATURE = add(new Nature());
		CRYSTALS = add(new Crystals());
		TOTEM_FLASH = add(new TotemFlash());
		EXPLOSIONS = add(new Explosions());
		TRAILS = add(new Trails());
		SKIN = add(new AccountSkin());
		ITEM_WINDOWS = add(new ItemWindows());
		DEATH_SCREEN = add(new DeathScreen());
		SWING_TRAIL = add(new SwingTrail());
		LIVING_WORLD = add(new LivingWorld());
	}

	private static <M extends Module> M add(M module) {
		MODULES.add(module);
		return module;
	}

	public static List<Module> all() {
		return Collections.unmodifiableList(MODULES);
	}

	public static List<Module> in(Category category) {
		return MODULES.stream().filter(m -> m.category == category).toList();
	}

	public static Module byId(String id) {
		for (Module m : MODULES) if (m.id.equals(id)) return m;
		return null;
	}
}
