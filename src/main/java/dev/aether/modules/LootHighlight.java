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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Locale;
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

	public boolean matches(ItemStack stack) {
		if (stack.isEmpty()) return false;
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (elytra.get() && stack.is(Items.ELYTRA)) return true;
		if (totems.get() && stack.is(Items.TOTEM_OF_UNDYING)) return true;
		if (gapples.get() && stack.is(Items.ENCHANTED_GOLDEN_APPLE)) return true;
		if (netherite.get() && id.startsWith("netherite_") && !id.equals("netherite_scrap")) return true;
		if (enchanted.get() && stack.isEnchanted()) return true;
		return extraIds().contains(id);
	}

	/** How much larger this dropped item is drawn. */
	public float scaleFor(ItemStack stack) {
		return isEnabled() && matches(stack) ? scale.floatValue() / 100f : 1;
	}

	public void render(WorldRenderContext context) {
		if (!isEnabled() || !beam.get() || mc.level == null || mc.player == null) return;
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 cam = mc.gameRenderer.getMainCamera().position();
		PoseStack pose = context.matrices();
		VertexConsumer lines = null;
		int rgb = color.rgb() & 0xFFFFFF;
		float height = beamHeight.floatValue();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof ItemEntity item) || !matches(item.getItem()) || item.distanceToSqr(cam) > 96 * 96) continue;
			if (lines == null) {
				pose.pushPose();
				pose.translate(-cam.x, -cam.y, -cam.z);
				lines = context.consumers().getBuffer(RenderTypes3D.lines(false));
			}
			Vec3 at = item.getPosition(partial);
			// bright at the item, fading out toward the top
			int steps = 6;
			for (int i = 0; i < steps; i++) {
				float a = i / (float) steps, b = (i + 1) / (float) steps;
				int alpha = Math.round(230 * (1 - a) * (1 - a)) + 12;
				segment(lines, pose.last(), at.add(0, 0.25 + height * a, 0), at.add(0, 0.25 + height * b, 0), (alpha << 24) | rgb, 7f - 4.5f * a);
			}
		}
		if (lines != null) pose.popPose();
	}

	private static void segment(VertexConsumer buffer, PoseStack.Pose pose, Vec3 a, Vec3 b, int argb, float width) {
		Vector3f normal = new Vector3f((float) (b.x - a.x), (float) (b.y - a.y), (float) (b.z - a.z)).normalize();
		buffer.addVertex(pose, (float) a.x, (float) a.y, (float) a.z).setColor(argb).setNormal(pose, normal).setLineWidth(width);
		buffer.addVertex(pose, (float) b.x, (float) b.y, (float) b.z).setColor(argb).setNormal(pose, normal).setLineWidth(width);
	}
}
