package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.ItemIcon;
import dev.aether.util.Glow;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Objects;

/**
 * A totem going off as a moment of light. One's own: warm edges of the screen and the number of totems left, in place
 * of the totem spinning over half of it. Someone else's: a light behind the body and a thin ring around it, in place of
 * the cloud of particles that hides the fight.
 */
public class TotemFlash extends Module {
	private final BoolSetting mine = bool("mine", "Mine", true);
	private final BoolSetting others = bool("others", "Others", true);

	private static final int WARM = 0xFFD9A05C, LIGHT = 0xF3D9A0, RING = 0xFFF0CC;
	private static final float EDGES = 0.35f, BODY = 0.3f, LEFT_SHOWN = 1.15f;
	private static final int COLUMNS = 24, ROWS = 14;
	/** How strongly the light lies on each point of a grid over the screen: nothing in the middle, all of it in the corners. */
	private static final float[] FALLOFF = new float[(COLUMNS + 1) * (ROWS + 1)];

	static {
		for (int row = 0, i = 0; row <= ROWS; row++) {
			for (int column = 0; column <= COLUMNS; column++, i++) {
				double x = Math.abs(column * 2.0 / COLUMNS - 1), y = Math.abs(row * 2.0 / ROWS - 1);
				float out = (float) Mth.clamp((Math.pow(Math.pow(x, 3) + Math.pow(y, 3), 1 / 3.0) - 0.62) / 0.6, 0, 1);
				FALLOFF[i] = out * out * (3 - 2 * out);
			}
		}
	}

	private record Pop(Player player, long since) {
	}

	private final ArrayDeque<Pop> pops = new ArrayDeque<>();
	private long mineSince;
	private boolean mineShown;
	private ItemIcon icon;
	private int left, ticksSince;
	private String leftText = "";

	public TotemFlash() {
		super("totem_flash", "Totem Flash", "A short light instead of the totem animation", Category.EFFECTS, "zap");
		WorldRenderEvents.AFTER_ENTITIES.register(this::renderWorld);
		HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("aether", "totem_flash"), this::renderHud);
	}

	@Override
	public void onDisable() {
		pops.clear();
		mineShown = false;
		icon = null;
	}

	/** The world is left: its players must not be kept. */
	public void forget() {
		pops.clear();
	}

	/** Whether this totem's particles and the item over the screen are left out. */
	public boolean replaces(Entity entity) {
		if (!isEnabled() || !(entity instanceof Player player)) return false;
		return player == mc.player ? mine.get() && plainTotem() : others.get();
	}

	/**
	 * Servers show pictures of their own with the same animation: a totem with another model is put into the hand for a
	 * moment. Those stay the game's.
	 */
	private boolean plainTotem() {
		ItemStack held = mc.player.getMainHandItem();
		if (!held.has(DataComponents.DEATH_PROTECTION)) held = mc.player.getOffhandItem();
		if (!held.has(DataComponents.DEATH_PROTECTION)) return true;
		return held.is(Items.TOTEM_OF_UNDYING) && !held.has(DataComponents.CUSTOM_MODEL_DATA)
			&& Objects.equals(held.get(DataComponents.ITEM_MODEL), Items.TOTEM_OF_UNDYING.components().get(DataComponents.ITEM_MODEL));
	}

	/** Called before the game reacts, while the totem that went off is still in the hand. */
	public void onPop(Player player) {
		if (!replaces(player)) return;
		long now = System.nanoTime();
		if (player != mc.player || !mc.options.getCameraType().isFirstPerson()) {
			if (pops.size() == 32) pops.removeFirst();
			pops.add(new Pop(player, now));
		}
		if (player != mc.player) return;
		mineSince = now;
		mineShown = true;
		ticksSince = 0;
		if (icon == null) icon = new ItemIcon(new ItemStack(Items.TOTEM_OF_UNDYING));
		showLeft(Math.max(0, totems() - 1));
	}

	private static int totems() {
		Inventory inventory = mc.player.getInventory();
		int count = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.is(Items.TOTEM_OF_UNDYING)) count += stack.getCount();
		}
		return count;
	}

	private void showLeft(int count) {
		if (count == left && !leftText.isEmpty()) return;
		left = count;
		leftText = Integer.toString(count);
	}

	@Override
	public void onTick() {
		// a minimized window draws nothing, so nothing would ever leave the list there, and every player holds a whole world
		if (!pops.isEmpty()) pops.removeIf(pop -> pop.player.level() != mc.level || System.nanoTime() - pop.since > BODY * 1e9);
		if (!mineShown) return;
		// by now the server has taken the one that went off
		if (++ticksSince > 3) showLeft(totems());
		if (System.nanoTime() - mineSince < LEFT_SHOWN * 1e9) return;
		mineShown = false;
		// made anew next time: the model isn't good for longer than a resource reload
		icon = null;
	}

	private void renderWorld(WorldRenderContext context) {
		if (pops.isEmpty()) return;
		long now = System.nanoTime();
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Glow glow = Glow.in(context);
		for (Iterator<Pop> each = pops.iterator(); each.hasNext(); ) {
			Pop pop = each.next();
			float t = (now - pop.since) / 1e9f / BODY;
			if (t >= 1 || pop.player.level() != mc.level) {
				each.remove();
				continue;
			}
			Vec3 feet = pop.player.getPosition(partial);
			float height = pop.player.getBbHeight(), rest = 1 - t, run = 1 - rest * rest * rest;
			double middle = feet.y + height * 0.5;
			// behind the body as one sees it, so that it lights the outline and hides nothing
			Vec3 behind = feet.subtract(glow.eye()).multiply(1, 0, 1).normalize().scale(0.6);
			glow.light(feet.x + behind.x, middle, feet.z + behind.z, height * (0.75f + 0.25f * run), false, Glow.tint(LIGHT, 0.75f * rest * rest, 0.25f));
			glow.ring(feet.x, middle, feet.z, 0.45f + 0.75f * run, 0.05f + 0.1f * rest, true, Glow.tint(RING, 0.9f * rest, 0.6f));
		}
	}

	private void renderHud(GuiGraphics g, DeltaTracker delta) {
		if (!mineShown || mc.options.hideGui) return;
		float age = (System.nanoTime() - mineSince) / 1e9f;
		if (age < EDGES) renderEdges(g, age / EDGES);
		if (age < LEFT_SHOWN && icon != null) renderLeft(g, age);
	}

	private static void renderEdges(GuiGraphics g, float t) {
		// up within two frames, then out
		float strength = Math.min(1, t / 0.1f) * (1 - t) * (1 - t) * 0.62f;
		float width = g.guiWidth() / (float) COLUMNS, height = g.guiHeight() / (float) ROWS;
		Draw.begin(g, COLUMNS * ROWS);
		for (int row = 0; row < ROWS; row++) {
			for (int column = 0; column < COLUMNS; column++) {
				int i = row * (COLUMNS + 1) + column, below = i + COLUMNS + 1;
				if (FALLOFF[i] + FALLOFF[i + 1] + FALLOFF[below] + FALLOFF[below + 1] == 0) continue;
				Draw.solid(g, column * width, row * height, (column + 1) * width, (row + 1) * height,
					Draw.alpha(WARM, FALLOFF[i] * strength), Draw.alpha(WARM, FALLOFF[below] * strength), Draw.alpha(WARM, FALLOFF[below + 1] * strength), Draw.alpha(WARM, FALLOFF[i + 1] * strength));
			}
		}
		Draw.end(g);
	}

	private void renderLeft(GuiGraphics g, float age) {
		float in = Math.min(1, age / 0.14f), out = Math.min(1, (LEFT_SHOWN - age) / 0.14f);
		float shown = (1 - (1 - in) * (1 - in) * (1 - in)) * out * out * (3 - 2 * out);
		if (shown < 0.05f) return;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		int width = 18 + Draw.shadowedWidth(leftText);
		g.pose().pushMatrix();
		g.pose().translate(g.guiWidth() / 2f, g.guiHeight() - 84);
		g.pose().scale(shown, shown);
		icon.draw(g, -width / 2, -8);
		Draw.textShadow(g, leftText, -width / 2 + 18, -4, Draw.alpha(left == 0 ? 0xFFDE8088 : 0xFFF1EFF6, shown));
		g.pose().popMatrix();
	}
}
