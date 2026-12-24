package dev.aether.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.setting.StringSetting;
import dev.aether.util.RenderTypes3D;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Makes the drops that matter hard to miss: chosen items lying on the ground are drawn larger and get a column
 * of light. The column is hidden by walls like anything else in the world.
 */
public class LootHighlight extends Module {
	private final BoolSetting elytra = bool("elytra", "Elytra", true);
	private final BoolSetting totems = bool("totems", "Totems", true);
	private final BoolSetting netherite = bool("netherite", "Netherite gear", true);
	private final BoolSetting gapples = bool("gapples", "Enchanted golden apples", true);
	private final BoolSetting enchanted = bool("enchanted", "Any enchanted item", false);
	private final StringSetting extra = add(new StringSetting("extra", "Other items, comma separated", "", 200, "mace, ender_pearl"));
	private final NumberSetting scale = number("scale", "Size", 200, 100, 400, 25, "%");
	private final BoolSetting beam = bool("beam", "Column of light", true);
	private final NumberSetting beamHeight = number("beam_height", "Column height", 3, 1, 8, 0.5, "").visibleWhen(beam::get);
	private final ColorSetting color = color("color", "Colour", 0xFF8A5CFF).visibleWhen(beam::get);

	private String parsedFrom;
	private final Set<String> extraIds = new HashSet<>();

	public LootHighlight() {
		super("loot_highlight", "Loot Highlight", "Valuable drops are bigger and marked", Category.RENDER, "package");
	}

	private Set<String> extraIds() {
		String text = extra.get();
		if (!text.equals(parsedFrom)) {
			parsedFrom = text;
			extraIds.clear();
			for (String part : text.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
				String id = part.replace("minecraft:", "").trim();
				if (!id.isEmpty()) extraIds.add(id);
			}
		}
		return extraIds;
	}

	/** The answer for each kind of item; asked about every drop on every frame, it only changes with the settings. */
	private final Map<Item, Boolean> kinds = new IdentityHashMap<>();
	/** Drops worth a column in this tick. */
	private final List<ItemEntity> marked = new ArrayList<>();

	public boolean matches(ItemStack stack) {
		if (stack.isEmpty()) return false;
		if (enchanted.get() && stack.isEnchanted()) return true;
		return kinds.computeIfAbsent(stack.getItem(), this::matchesKind);
	}

	private boolean matchesKind(Item item) {
		if (item == Items.ELYTRA) return elytra.get();
		if (item == Items.TOTEM_OF_UNDYING) return totems.get();
		if (item == Items.ENCHANTED_GOLDEN_APPLE) return gapples.get();
		String id = BuiltInRegistries.ITEM.getKey(item).getPath();
		return netherite.get() && id.startsWith("netherite_") && !id.equals("netherite_scrap") || extraIds().contains(id);
	}

	@Override
	public void onTick() {
		// once a tick, so a changed setting shows right away
		kinds.clear();
		marked.clear();
		if (!beam.get()) return;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof ItemEntity item && matches(item.getItem()) && item.distanceToSqr(mc.player) < 100 * 100) marked.add(item);
		}
	}

	@Override
	public void onDisable() {
		marked.clear();
	}

	/** How much larger this dropped item is drawn. */
	public float scaleFor(ItemStack stack) {
		return isEnabled() && matches(stack) ? scale.floatValue() / 100f : 1;
	}

	public void render(WorldRenderContext context) {
		if (!isEnabled() || marked.isEmpty() || mc.level == null || mc.player == null) return;
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 cam = mc.gameRenderer.getMainCamera().position();
		PoseStack pose = context.matrices();
		VertexConsumer lines = context.consumers().getBuffer(RenderTypes3D.lines(false));
		int rgb = color.rgb() & 0xFFFFFF;
		float height = beamHeight.floatValue();
		// every column goes straight up: where up is on the screen is worked out once, not at each of its twelve points
		Matrix4f view = pose.last().pose();
		Vector3f up = pose.last().transformNormal(0, 1, 0, new Vector3f());
		float ux = view.m10() * height, uy = view.m11() * height, uz = view.m12() * height;
		Vector3f foot = new Vector3f();
		for (ItemEntity item : marked) {
			if (item.isRemoved()) continue;
			float x = (float) (Mth.lerp(partial, item.xo, item.getX()) - cam.x), z = (float) (Mth.lerp(partial, item.zo, item.getZ()) - cam.z);
			float y = (float) (Mth.lerp(partial, item.yo, item.getY()) - cam.y) + 0.25f;
			if (x * x + y * y + z * z > 96 * 96) continue;
			view.transformPosition(x, y, z, foot);
			// bright at the item, fading out toward the top
			for (int i = 0; i < STEPS; i++) {
				float a = i / (float) STEPS, b = (i + 1) / (float) STEPS;
				int argb = Math.round(230 * (1 - a) * (1 - a)) + 12 << 24 | rgb;
				float width = 7f - 4.5f * a;
				lines.addVertex(foot.x + ux * a, foot.y + uy * a, foot.z + uz * a).setColor(argb).setNormal(up.x, up.y, up.z).setLineWidth(width);
				lines.addVertex(foot.x + ux * b, foot.y + uy * b, foot.z + uz * b).setColor(argb).setNormal(up.x, up.y, up.z).setLineWidth(width);
			}
		}
	}

	private static final int STEPS = 6;
}
