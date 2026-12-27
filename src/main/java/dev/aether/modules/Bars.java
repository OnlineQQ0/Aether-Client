package dev.aether.modules;

import dev.aether.config.ConfigManager;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.ItemIcon;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/**
 * The hotbar, health, food, armour, air and experience in the client's look: quiet plates and bars that glide instead of
 * jumping. Each takes the place of the game's own element in Fabric's list, so what other mods put before and after them
 * stays, and what they draw onto the game's hearts goes away together with the hearts.
 */
public class Bars extends Module {
	private final BoolSetting hotbar = bool("hotbar", "Hotbar", true);
	private final BoolSetting vitals = bool("vitals", "Health and food", true);
	private final BoolSetting numbers = bool("numbers", "Numbers", true).visibleWhen(vitals::get);
	private final BoolSetting experience = bool("experience", "Experience", true);

	/** The same on every theme: these lie on the world and not on a page. */
	private static final int GROUND = 0x9C14161E, EDGE = 0x16FFFFFF, CHOSEN = 0xE05F6474, CHOSEN_EDGE = 0x38FFFFFF, BETWEEN = 0x0EFFFFFF;
	private static final int HEALTH = 0xFFBE5E6C, POISONED = 0xFF7D9E57, WITHERED = 0xFF6C6878, FROZEN = 0xFF83B1D0, ABSORBED = 0xFFD3AC5C, LOST = 0xFFE6C6CA;
	private static final int FOOD = 0xFFC08A54, HUNGRY = 0xFF8A9550, SATURATED = 0xFFF0D7A6, MOUNT = 0xFFB08470;
	private static final int ARMOR = 0xFFA6B0C6, AIR = 0xFF7DB0D6;
	private static final int TEXT = 0xFFF1EFF6;

	private static final Identifier ATTACK = Identifier.withDefaultNamespace("hud/hotbar_attack_indicator_background");
	private static final Identifier ATTACK_DONE = Identifier.withDefaultNamespace("hud/hotbar_attack_indicator_progress");

	/** Half the width of the hotbar, the gap in the middle where the level stands, and where things start above the bottom edge. */
	private static final int HALF = 91, GAP = 10, HOTBAR = 24, EXPERIENCE = 29, VITALS = 40, LINES = 45;
	private static final int OFFHAND = 9;

	/** A number on the way to another one: it covers most of what is left within {@code millis}, at any frame rate. */
	private static final class Glide {
		private final float millis;
		private float value = Float.NaN;
		private long at;

		Glide(float millis) {
			this.millis = millis;
		}

		float to(float target) {
			long now = Util.getMillis();
			float left = target - value;
			if (Float.isNaN(value) || Math.abs(left) < 0.002f) value = target;
			else value += left * (1 - (float) Math.exp((at - now) / millis));
			at = now;
			return value;
		}
	}

	private Player whose;
	private Glide slot, health, lost, absorbed, whole, food, saturation, mount, armor, air, airShown, level;
	private float lastHealth;
	private long hitAt;

	private final ItemStack[] held = new ItemStack[10];
	private final ItemIcon[] icons = new ItemIcon[10];

	public Bars() {
		super("bars", "Hotbar and Bars", "The hotbar, health and food in the client's look", Category.HUD, "activity");
	}

	public void install() {
		replace(VanillaHudElements.HOTBAR, hotbar, this::drawHotbar);
		replace(VanillaHudElements.ARMOR_BAR, vitals, this::drawArmor);
		replace(VanillaHudElements.HEALTH_BAR, vitals, this::drawHealth);
		replace(VanillaHudElements.FOOD_BAR, vitals, this::drawFood);
		replace(VanillaHudElements.MOUNT_HEALTH, vitals, this::drawMount);
		replace(VanillaHudElements.AIR_BAR, vitals, this::drawAir);
		replace(VanillaHudElements.EXPERIENCE_LEVEL, experience, this::drawLevel);
	}

	private void replace(Identifier element, BoolSetting part, HudElement ours) {
		HudElementRegistry.replaceElement(element, theirs -> (g, delta) -> {
			if (takes(part)) ours.render(g, delta);
			else theirs.render(g, delta);
		});
	}

	private boolean takes(BoolSetting part) {
		if (!isEnabled() || !part.get() || player() == null) return false;
		if (whose != player()) begin();
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		return true;
	}

	private static Player player() {
		return mc.getCameraEntity() instanceof Player player ? player : null;
	}

	/** Another player, or the same one alive again: everything stands where it is at once. */
	private void begin() {
		whose = player();
		slot = new Glide(40);
		health = new Glide(60);
		lost = new Glide(160);
		absorbed = new Glide(90);
		whole = new Glide(90);
		food = new Glide(120);
		saturation = new Glide(120);
		mount = new Glide(90);
		armor = new Glide(120);
		air = new Glide(120);
		airShown = new Glide(80);
		level = new Glide(120);
		lastHealth = whose.getHealth();
		hitAt = 0;
	}

	@Override
	public void onDisable() {
		whose = null;
	}

	@Override
	public void onTick() {
		Player player = player();
		if (player == null || !hotbar.get()) return;
		for (int i = 0; i < held.length; i++) take(i, i == OFFHAND ? player.getOffhandItem() : player.getInventory().getItem(i));
	}

	private void take(int i, ItemStack stack) {
		held[i] = stack;
		icons[i] = stack.isEmpty() ? null : new ItemIcon(stack);
	}

	// ---- the hotbar

	private void drawHotbar(GuiGraphics g, DeltaTracker delta) {
		Player player = player();
		int left = g.guiWidth() / 2 - HALF, top = g.guiHeight() - HOTBAR;
		boolean leftHand = player.getMainArm() == HumanoidArm.RIGHT;
		int offhand = leftHand ? left - 29 : left + 2 * HALF + 7;
		boolean twoHands = !player.getOffhandItem().isEmpty();
		float chosen = left + 1 + slot.to(player.getInventory().getSelectedSlot()) * 20;

		Draw.begin(g, 32);
		Draw.panel(g, left, top, left + 2 * HALF, top + 22, 5, GROUND, EDGE);
		for (int i = 1; i < 9; i++) Draw.vline(g, left + 1 + i * 20, top + 7, top + 15, BETWEEN);
		if (twoHands) Draw.panel(g, offhand, top, offhand + 22, top + 22, 5, GROUND, EDGE);
		Draw.end(g);
		// a plate of its own: the places of the pieces are taken as they are added
		g.pose().pushMatrix();
		g.pose().translate(chosen, top + 1);
		Draw.panel(g, 0, 0, 20, 20, 4, CHOSEN, CHOSEN_EDGE);
		g.pose().popMatrix();

		for (int i = 0; i < 9; i++) item(g, delta, i, player.getInventory().getItem(i), left + 3 + i * 20, top + 3);
		if (twoHands) item(g, delta, OFFHAND, player.getOffhandItem(), offhand + 3, top + 3);

		if (mc.options.attackIndicator().get() != AttackIndicatorStatus.HOTBAR) return;
		float ready = mc.player.getAttackStrengthScale(0);
		if (ready >= 1) return;
		int x = leftHand ? left + 2 * HALF + 6 : left - 22, y = top + 2, done = (int) (ready * 19);
		g.blitSprite(RenderPipelines.GUI_TEXTURED, ATTACK, x, y, 18, 18);
		g.blitSprite(RenderPipelines.GUI_TEXTURED, ATTACK_DONE, 18, 18, 0, 18 - done, x, y + 18 - done, 18, done);
	}

	private void item(GuiGraphics g, DeltaTracker delta, int i, ItemStack stack, int x, int y) {
		if (stack.isEmpty()) return;
		// it came between two ticks
		if (held[i] != stack || icons[i] == null) take(i, stack);
		float pop = stack.getPopTime() - delta.getGameTimeDeltaPartialTick(false);
		if (pop > 0) {
			float squeeze = 1 + pop / 5;
			g.pose().pushMatrix();
			g.pose().translate(x + 8, y + 12);
			g.pose().scale(1 / squeeze, (squeeze + 1) / 2);
			g.pose().translate(-(x + 8), -(y + 12));
		}
		icons[i].draw(g, x, y);
		if (pop > 0) g.pose().popMatrix();
		g.renderItemDecorations(mc.font, stack, x, y);
	}

	// ---- the bars

	private void drawHealth(GuiGraphics g, DeltaTracker delta) {
		Player player = player();
		float now = player.getHealth(), extra = player.getAbsorptionAmount();
		if (now < lastHealth) hitAt = Util.getMillis();
		lastHealth = now;
		float full = whole.to(Math.max(player.getMaxHealth(), now) + extra);
		float shown = health.to(now), gold = absorbed.to(extra);
		// what a hit took stays for a moment, then runs out
		float before = now >= lost.value || Util.getMillis() - hitAt > 350 ? lost.to(now) : lost.to(lost.value);

		int left = g.guiWidth() / 2 - HALF, right = left + HALF - GAP, top = g.guiHeight() - VITALS;
		int color = player.hasEffect(MobEffects.POISON) ? POISONED : player.hasEffect(MobEffects.WITHER) ? WITHERED : player.isFullyFrozen() ? FROZEN : HEALTH;
		// two hearts left: it breathes
		if (now > 0 && now + extra <= 4) color = Draw.mix(color, 0xFFF0A0AA, 0.5f + 0.5f * Mth.sin(Util.getMillis() / 140f));
		float unit = (right - left) / full;
		Draw.begin(g, 32);
		ground(g, left, top, right, top + 9);
		Draw.roundPart(g, left, top, right, top + 9, 3, left + shown * unit, left + before * unit, Draw.withAlpha(LOST, 0xA0));
		Draw.roundPart(g, left, top, right, top + 9, 3, left, left + shown * unit, color);
		Draw.roundPart(g, left, top, right, top + 9, 3, left + shown * unit, left + (shown + gold) * unit, ABSORBED);
		Draw.end(g);
		if (!numbers.get()) return;
		int hearts = Mth.ceil(now), above = Mth.ceil(extra);
		number(g, above > 0 ? hearts + " +" + above : String.valueOf(hearts), left + 4, top);
	}

	private void drawFood(GuiGraphics g, DeltaTracker delta) {
		Player player = player();
		int right = g.guiWidth() / 2 + HALF, left = right - HALF + GAP, top = g.guiHeight() - VITALS;
		int level = player.getFoodData().getFoodLevel();
		float unit = (right - left) / 20f, shown = food.to(level), stored = saturation.to(Math.min(level, player.getFoodData().getSaturationLevel()));
		int color = player.hasEffect(MobEffects.HUNGER) ? HUNGRY : FOOD;
		Draw.begin(g, 32);
		ground(g, left, top, right, top + 9);
		int more = level < 20 ? meal(player) : 0;
		if (more > 0) {
			float breath = 0.5f + 0.5f * Mth.sin(Util.getMillis() / 260f);
			Draw.roundPart(g, left, top, right, top + 9, 3, right - Math.min(20, level + more) * unit, right - shown * unit, Draw.withAlpha(color, 0x38 + (int) (0x48 * breath)));
		}
		Draw.roundPart(g, left, top, right, top + 9, 3, right - shown * unit, right, color);
		Draw.roundPart(g, left, top + 7, right, top + 9, 1, right - stored * unit, right, Draw.withAlpha(SATURATED, 0xB0));
		Draw.end(g);
		if (numbers.get()) numberRight(g, String.valueOf(level), right - 4, top);
	}

	/** How much the food in the hand would give. */
	private static int meal(Player player) {
		FoodProperties main = player.getMainHandItem().get(DataComponents.FOOD), off = player.getOffhandItem().get(DataComponents.FOOD);
		return main != null ? main.nutrition() : off != null ? off.nutrition() : 0;
	}

	/** The animal one rides stands where the food was. */
	private void drawMount(GuiGraphics g, DeltaTracker delta) {
		if (!(player().getVehicle() instanceof LivingEntity ridden) || !ridden.showVehicleHealth()) return;
		int right = g.guiWidth() / 2 + HALF, left = right - HALF + GAP, top = g.guiHeight() - VITALS;
		float part = mount.to(ridden.getHealth() / ridden.getMaxHealth());
		Draw.begin(g, 24);
		ground(g, left, top, right, top + 9);
		Draw.roundPart(g, left, top, right, top + 9, 3, right - (right - left) * part, right, MOUNT);
		Draw.end(g);
		if (numbers.get()) numberRight(g, String.valueOf(Mth.ceil(ridden.getHealth())), right - 4, top);
	}

	private void drawArmor(GuiGraphics g, DeltaTracker delta) {
		int left = g.guiWidth() / 2 - HALF, right = left + HALF - GAP, top = g.guiHeight() - LINES;
		float part = armor.to(Math.min(20, player().getArmorValue()) / 20f);
		if (part <= 0) return;
		line(g, left, top, right, left, left + (right - left) * part, ARMOR, Math.min(1, part * 10));
	}

	private void drawAir(GuiGraphics g, DeltaTracker delta) {
		Player player = player();
		float left = Mth.clamp(player.getAirSupply() / (float) player.getMaxAirSupply(), 0, 1), part = air.to(left);
		float shown = airShown.to(player.isEyeInFluid(FluidTags.WATER) || left < 1 ? 1 : 0);
		if (shown <= 0.02f) return;
		int right = g.guiWidth() / 2 + HALF, from = right - HALF + GAP;
		line(g, from, g.guiHeight() - LINES, right, right - (right - from) * part, right, AIR, shown);
	}

	/** The bar the game shows between the hotbar and the hearts. True when it is drawn here. */
	public boolean drawExperience(GuiGraphics g) {
		if (!takes(experience)) return false;
		int left = g.guiWidth() / 2 - HALF, right = left + 2 * HALF;
		float part = level.to(mc.player.experienceProgress);
		line(g, left, g.guiHeight() - EXPERIENCE, right, left, left + (right - left) * part, ConfigManager.THEME.accent(), 1);
		return true;
	}

	private void drawLevel(GuiGraphics g, DeltaTracker delta) {
		String text = String.valueOf(mc.player.experienceLevel);
		Draw.textShadow(g, text, g.guiWidth() / 2 - Draw.shadowedWidth(text) / 2, g.guiHeight() - VITALS, Draw.LILAC);
	}

	private static void ground(GuiGraphics g, int x1, int y1, int x2, int y2) {
		Draw.panel(g, x1, y1, x2, y2, 3, GROUND, EDGE);
	}

	/** A bar three units high. */
	private static void line(GuiGraphics g, int x1, int y, int x2, float from, float to, int color, float shown) {
		float old = Draw.fade;
		Draw.fade = old * shown;
		Draw.begin(g, 16);
		Draw.round(g, x1, y, x2, y + 3, 1, GROUND);
		Draw.roundPart(g, x1, y, x2, y + 3, 1, from, to, color);
		Draw.end(g);
		Draw.fade = old;
	}

	private static void number(GuiGraphics g, String text, int x, int top) {
		Draw.scaled(g, text, x, top + 1.2f, 0.8f, TEXT, true);
	}

	private static void numberRight(GuiGraphics g, String text, int right, int top) {
		number(g, text, right - Math.round(Draw.shadowedWidth(text) * 0.8f), top);
	}
}
