package dev.aether.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.*;
import dev.aether.util.ProjectileSim;
import dev.aether.util.ProjectileSim.Physics;
import dev.aether.util.RenderTypes3D;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Vector4f;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Trajectories extends Module {
	// what to track
	private final BoolSetting flying = bool("flying", "Flying projectiles", true);
	private final BoolSetting preview = bool("preview", "Held item preview", true);
	private final BoolSetting arrows = bool("arrows", "Arrows & tridents", true);
	private final BoolSetting pearls = bool("pearls", "Ender pearls", true);
	private final BoolSetting potions = bool("potions", "Potions & XP", true);
	private final BoolSetting throwables = bool("throwables", "Snowballs & eggs", true);
	private final BoolSetting windCharges = bool("wind_charges", "Wind charges", true);
	private final NumberSetting maxTicks = number("max_ticks", "Simulation length", 200, 40, 600, 20, " ticks");

	// line
	private final ModeSetting style = mode("style", "Line style", "Solid", "Solid", "Dashed", "Dotted");
	private final NumberSetting width = number("width", "Line width", 2.5, 1, 10, 0.5, "px");
	private final ColorSetting lineColor = color("line_color", "Line color", 0xFF8A5CFF);
	private final BoolSetting gradient = bool("gradient", "Gradient to end", true);
	private final ColorSetting endColor = color("end_color", "End color", 0xFF3DDC84);
	private final BoolSetting fade = bool("fade", "Fade in near hand", true);
	private final BoolSetting throughWalls = bool("through_walls", "Through walls", true);
	private final ModeSetting hiddenStyle = mode("hidden_style", "Behind blocks", "Dotted", "Dotted", "Dashed", "Faint", "Same").visibleWhen(throughWalls::get);
	private final ColorSetting hiddenColor = color("hidden_color", "Behind blocks color", 0xFFB4B8C6).visibleWhen(() -> throughWalls.get() && !hiddenStyle.is("Same"));
	private final NumberSetting hiddenAlpha = number("hidden_alpha", "Behind blocks opacity", 55, 10, 100, 5, "%").visibleWhen(() -> throughWalls.get() && !hiddenStyle.is("Same"));

	// landing
	private final ModeSetting marker = mode("marker", "Landing marker", "Circle", "Circle", "Box", "Cross", "None");
	private final NumberSetting markerSize = number("marker_size", "Marker size", 0.5, 0.2, 2, 0.1, "m");
	private final BoolSetting markerFill = bool("marker_fill", "Filled marker", true);
	private final ColorSetting markerColor = color("marker_color", "Marker color", 0xFF3DDC84);
	private final BoolSetting highlightEntity = bool("highlight_entity", "Highlight hit entity", true);
	private final BoolSetting danger = bool("danger", "Warn if landing near me", true);
	private final NumberSetting dangerRadius = number("danger_radius", "Danger radius", 4, 1, 12, 0.5, "m");
	private final ColorSetting dangerColor = color("danger_color", "Danger color", 0xFFFF4D5E);

	// text
	private final BoolSetting info = bool("info", "Info label", true);
	private final BoolSetting showType = bool("show_type", "Show projectile", true).visibleWhen(info::get);
	private final BoolSetting showOwner = bool("show_owner", "Show thrower", true).visibleWhen(info::get);
	private final BoolSetting showTime = bool("show_time", "Show time to land", true).visibleWhen(info::get);
	private final BoolSetting showDistance = bool("show_distance", "Show distance", false).visibleWhen(info::get);
	private final NumberSetting textScale = number("text_scale", "Text scale", 1, 0.5, 2.5, 0.1, "x").visibleWhen(info::get);
	private final ColorSetting textColor = color("text_color", "Text color", 0xFFFFFFFF).visibleWhen(info::get);

	// chat alerts (local only, nothing is sent to the server)
	private final BoolSetting alerts = bool("alerts", "Chat alerts", true);
	private final BoolSetting alertPearls = bool("alert_pearls", "Alert: ender pearls", true).visibleWhen(alerts::get);
	private final BoolSetting alertArrows = bool("alert_arrows", "Alert: arrows & tridents", false).visibleWhen(alerts::get);
	private final BoolSetting alertPotions = bool("alert_potions", "Alert: potions", false).visibleWhen(alerts::get);
	private final BoolSetting alertWind = bool("alert_wind", "Alert: wind charges", false).visibleWhen(alerts::get);
	private final BoolSetting alertOthers = bool("alert_others", "Only from other players", true).visibleWhen(alerts::get);
	private final NumberSetting alertRange = number("alert_range", "Alert range", 64, 8, 256, 8, "m").visibleWhen(alerts::get);
	private final BoolSetting alertSound = bool("alert_sound", "Alert sound", true).visibleWhen(alerts::get);

	private record Track(ProjectileSim.Result result, String type, String owner, boolean own, Entity entity, ItemStack icon) {
	}

	/** A label to draw on the HUD this frame, anchored at a world position. */
	private record Label(Vec3 at, ItemStack icon, List<String> lines, int color) {
	}

	private final List<Label> labels = new ArrayList<>();
	private final java.util.Set<Integer> alerted = new java.util.HashSet<>();
	private final org.joml.Matrix4f view = new org.joml.Matrix4f();
	private final org.joml.Matrix4f projection = new org.joml.Matrix4f();
	private Vec3 cameraPos = Vec3.ZERO;

	/** Flying projectiles are simulated once per tick, the held preview every frame. */
	private final Map<Integer, Track> flyingTracks = new HashMap<>();

	public Trajectories() {
		super("trajectories", "Trajectories", "Predicts where projectiles land", Category.RENDER, "trajectory");
	}

	@Override
	public void onTick() {
		flyingTracks.clear();
		java.util.Set<Integer> alive = new java.util.HashSet<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof Projectile p)) continue;
			boolean draw = flying.get() && tracked(p);
			boolean alert = alerts.get() && !alerted.contains(p.getId()) && alertWanted(p);
			alive.add(p.getId());
			if (!draw && !alert) continue;
			if (p instanceof AbstractArrow arrow && (arrowInGround(arrow) || arrow.getDeltaMovement().lengthSqr() < 1.0E-4)) continue;
			ProjectileSim.Result r = ProjectileSim.run(p.position(), p.getDeltaMovement(), Physics.of(p), p, p.getOwner(), maxTicks.intValue());
			Entity owner = p.getOwner();
			String ownerName = owner == null ? L.tr("aether.traj.unknown", "Unknown") : owner == mc.player ? L.tr("aether.traj.you", "You") : owner.getName().getString();
			Track track = new Track(r, typeName(p), ownerName, owner == mc.player, p, iconOf(p));
			if (draw) flyingTracks.put(p.getId(), track);
			if (alert) {
				alerted.add(p.getId());
				sendAlert(track);
			}
		}
		alerted.retainAll(alive);
	}

	private boolean alertWanted(Projectile p) {
		if (alertOthers.get() && p.getOwner() == mc.player) return false;
		if (p.distanceTo(mc.player) > alertRange.get()) return false;
		if (p instanceof ThrownEnderpearl) return alertPearls.get();
		if (p instanceof AbstractArrow) return alertArrows.get();
		if (p instanceof AbstractThrownPotion) return alertPotions.get();
		if (p instanceof AbstractWindCharge) return alertWind.get();
		return false;
	}

	private void sendAlert(Track t) {
		Vec3 end = t.result.end();
		String text = L.tr("aether.traj.alert", "%s thrown by %s -> lands at %d %d %d in %.1fs",
			t.type, t.owner, (int) Math.floor(end.x), (int) Math.floor(end.y), (int) Math.floor(end.z), t.result.ticks() / 20.0);
		mc.gui.getChat().addMessage(net.minecraft.network.chat.Component.literal("[Aether] ").withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE)
			.append(net.minecraft.network.chat.Component.literal(text).withStyle(net.minecraft.ChatFormatting.GRAY)));
		if (alertSound.get()) mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f, 0.6f));
	}

	private static ItemStack iconOf(Entity e) {
		if (e instanceof net.minecraft.world.entity.projectile.ItemSupplier supplier) return supplier.getItem().copy();
		if (e instanceof ThrownTrident) return new ItemStack(Items.TRIDENT);
		if (e instanceof net.minecraft.world.entity.projectile.arrow.SpectralArrow) return new ItemStack(Items.SPECTRAL_ARROW);
		if (e instanceof AbstractArrow) return new ItemStack(Items.ARROW);
		if (e instanceof AbstractWindCharge) return new ItemStack(Items.WIND_CHARGE);
		return ItemStack.EMPTY;
	}

	private static boolean arrowInGround(AbstractArrow arrow) {
		// in ground arrows stop moving; the protected flag isn't reachable, so check movement against last tick
		return arrow.position().distanceToSqr(arrow.xo, arrow.yo, arrow.zo) < 1.0E-6 && arrow.tickCount > 1;
	}

	private boolean tracked(Projectile p) {
		if (p instanceof AbstractArrow) return arrows.get();
		if (p instanceof ThrownEnderpearl) return pearls.get();
		if (p instanceof AbstractThrownPotion || p instanceof ThrownExperienceBottle) return potions.get();
		if (p instanceof Snowball || p instanceof ThrownEgg) return throwables.get();
		if (p instanceof AbstractWindCharge) return windCharges.get();
		return false;
	}

	private static String typeName(Entity e) {
		// the entity's own name is already translated by the game
		return e.getName().getString();
	}

	/** Preview for what the player is holding, or null if it isn't something that can be thrown/shot. */
	private Track previewTrack(float partialTick) {
		return previewTrack(partialTick, false);
	}

	/** What the held bow / throwable would hit right now, whatever this module's own settings say. */
	public Entity predictHeldHit() {
		if (mc.player == null || mc.level == null) return null;
		Track t = previewTrack(1f, true);
		return t == null ? null : t.result.hitEntity();
	}

	private static boolean shootable(ItemStack stack) {
		Item item = stack.getItem();
		return item instanceof BowItem || item instanceof CrossbowItem || item instanceof TridentItem || item instanceof EnderpearlItem
			|| item instanceof ThrowablePotionItem || item instanceof ExperienceBottleItem || item instanceof SnowballItem
			|| item instanceof EggItem || item instanceof WindChargeItem;
	}

	/** any: ignore which projectile kinds are switched on here. */
	private Track previewTrack(float partialTick, boolean any) {
		var player = mc.player;
		ItemStack stack = player.getMainHandItem();
		java.util.function.Predicate<ItemStack> ok = any ? Trajectories::shootable : this::isPreviewable;
		if (!ok.test(stack)) stack = player.getOffhandItem();
		if (!ok.test(stack)) return null;
		Item item = stack.getItem();

		float pitchOffset = 0;
		float power;
		Physics physics;
		String type;
		if (item instanceof BowItem) {
			if (!player.isUsingItem() || player.getUseItem() != stack) return null;
			power = BowItem.getPowerForTime(player.getTicksUsingItem()) * 3.0f;
			if (power < 0.3f) return null;
			physics = Physics.ARROW;
			type = "Arrow";
		} else if (item instanceof CrossbowItem) {
			if (!CrossbowItem.isCharged(stack)) return null;
			power = 3.15f;
			physics = Physics.ARROW;
			type = "Arrow";
		} else if (item instanceof TridentItem) {
			if (!player.isUsingItem() || player.getUseItem() != stack) return null;
			power = 2.5f;
			physics = Physics.TRIDENT;
			type = "Trident";
		} else if (item instanceof EnderpearlItem) {
			power = 1.5f;
			physics = Physics.THROWABLE;
			type = "Ender Pearl";
		} else if (item instanceof ThrowablePotionItem) {
			power = 0.5f;
			pitchOffset = -20;
			physics = Physics.POTION;
			type = "Potion";
		} else if (item instanceof ExperienceBottleItem) {
			power = 0.7f;
			pitchOffset = -20;
			physics = Physics.EXPERIENCE;
			type = "XP Bottle";
		} else if (item instanceof WindChargeItem) {
			power = 1.5f;
			physics = Physics.STRAIGHT;
			type = "Wind Charge";
		} else {
			power = 1.5f;
			physics = Physics.THROWABLE;
			type = item instanceof EggItem ? "Egg" : "Snowball";
		}

		Vec3 eye = player.getEyePosition(partialTick);
		Vec3 start = new Vec3(eye.x, eye.y - 0.1, eye.z);
		Vec3 velocity = ProjectileSim.shootVelocity(player, player.getXRot(partialTick), player.getYRot(partialTick), pitchOffset, power);
		ProjectileSim.Result r = ProjectileSim.run(start, velocity, physics, null, player, maxTicks.intValue());
		ItemStack icon = item instanceof BowItem || item instanceof CrossbowItem ? new ItemStack(Items.ARROW) : stack.copyWithCount(1);
		return new Track(r, icon.getHoverName().getString(), L.tr("aether.traj.you", "You"), true, null, icon);
	}

	private boolean isPreviewable(ItemStack stack) {
		Item item = stack.getItem();
		if (item instanceof BowItem || item instanceof CrossbowItem || item instanceof TridentItem) return arrows.get();
		if (item instanceof EnderpearlItem) return pearls.get();
		if (item instanceof ThrowablePotionItem || item instanceof ExperienceBottleItem) return potions.get();
		if (item instanceof SnowballItem || item instanceof EggItem) return throwables.get();
		if (item instanceof WindChargeItem) return windCharges.get();
		return false;
	}

	/** Camera matrices of the frame being rendered, used to place HUD labels over world positions. */
	public void captureCamera(net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext context) {
		view.set(context.viewMatrix());
		projection.set(context.cullProjectionMatrix());
		cameraPos = context.camera().position();
	}

	public void render(WorldRenderContext context) {
		labels.clear();
		if (!isEnabled() || !inGame()) return;
		float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		List<Track> tracks = new ArrayList<>(flyingTracks.values());
		Track held = null;
		if (preview.get() && !mc.options.getCameraType().isMirrored()) {
			held = previewTrack(partialTick);
			if (held != null) tracks.add(held);
		}
		if (tracks.isEmpty()) return;

		Camera camera = mc.gameRenderer.getMainCamera();
		Vec3 cam = camera.position();
		PoseStack pose = context.matrices();
		MultiBufferSource consumers = context.consumers();
		pose.pushPose();
		pose.translate(-cam.x, -cam.y, -cam.z);

		for (Track t : tracks) {
			boolean isHeld = t == held;
			List<Vec3> points = new ArrayList<>(t.result.points());
			if (t.entity != null) {
				// start the line where the projectile is drawn this frame, not where it was last tick
				Vec3 lerped = t.entity.getPosition(partialTick);
				points.set(0, lerped);
			}
			boolean dangerous = danger.get() && !t.own && t.result.end().distanceTo(mc.player.position()) <= dangerRadius.get();
			drawLine(pose, consumers, points, isHeld, dangerous, cam);
			drawMarker(pose, consumers, t, dangerous);
			if (info.get()) addLabel(t, dangerous);
		}
		pose.popPose();
	}

	/** Is the point hidden from the camera by blocks? */
	private boolean occluded(Vec3 cam, Vec3 point) {
		var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(cam, point, net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
		return hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getLocation().distanceToSqr(cam) < cam.distanceToSqr(point) - 0.04;
	}

	private void drawLine(PoseStack pose, MultiBufferSource consumers, List<Vec3> points, boolean isHeld, boolean dangerous, Vec3 cam) {
		// with "through walls" the parts behind blocks are found with a ray from the camera and drawn in their own style
		boolean split = throughWalls.get() && !hiddenStyle.is("Same");
		VertexConsumer buffer = consumers.getBuffer(RenderTypes3D.lines(throughWalls.get()));
		PoseStack.Pose last = pose.last();
		int count = points.size();
		float lineWidth = width.floatValue();
		Vec3 handOffset = Vec3.ZERO;
		if (isHeld) {
			// pull the first few points toward the hand so the line doesn't start inside the camera
			Vec3 look = mc.player.getViewVector(1f);
			Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
			boolean leftHand = mc.player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
			handOffset = right.scale(leftHand ? -0.25 : 0.25).add(0, -0.12, 0);
		}

		double travelled = 0;
		for (int i = 0; i < count - 1; i++) {
			Vec3 a = offset(points.get(i), handOffset, i);
			Vec3 b = offset(points.get(i + 1), handOffset, i + 1);
			double length = a.distanceTo(b);
			travelled += length;
			int color = colorAt(i, count, isHeld, dangerous);
			if (split && occluded(cam, a.add(b).scale(0.5))) {
				// own color, and never the same pattern as the visible part, so the two can't be confused
				int hidden = dangerous ? dangerColor.get() : hiddenColor.get();
				int alpha = (int) ((color >>> 24) / 255.0 * (hidden >>> 24) * hiddenAlpha.get() / 100.0);
				int c = (alpha << 24) | (hidden & 0xFFFFFF);
				String look = hiddenStyle.get();
				if (look.equals(style.get())) look = look.equals("Dotted") ? "Dashed" : "Dotted";
				if (look.equals("Dotted")) pattern(buffer, last, a, b, travelled - length, 0.3, 0.08, c, lineWidth * 0.8f);
				else if (look.equals("Dashed")) pattern(buffer, last, a, b, travelled - length, 0.8, 0.45, c, lineWidth * 0.8f);
				else segment(buffer, last, a, b, c, lineWidth * 0.7f);
				continue;
			}
			if (style.is("Dashed")) pattern(buffer, last, a, b, travelled - length, 0.8, 0.45, color, lineWidth);
			else if (style.is("Dotted")) pattern(buffer, last, a, b, travelled - length, 0.35, 0.12, color, lineWidth);
			else segment(buffer, last, a, b, color, lineWidth);
		}
	}

	/**
	 * Dashes cut by distance along the whole path (start is how far along the path a is), so the pattern
	 * stays put from frame to frame instead of whole segments popping in and out as the path is recomputed.
	 */
	private static void pattern(VertexConsumer buffer, PoseStack.Pose pose, Vec3 a, Vec3 b, double start, double period, double on, int color, float lineWidth) {
		double length = a.distanceTo(b);
		if (length < 1.0E-6) return;
		Vec3 dir = b.subtract(a).scale(1 / length);
		// walk dash by dash using whole dash indices, so rounding can never stall the loop
		long first = (long) Math.floor(start / period), last = (long) Math.floor((start + length) / period);
		for (long k = first; k <= last && k - first < 4096; k++) {
			double from = Math.max(0, k * period - start), to = Math.min(length, k * period + on - start);
			if (to - from > 1.0E-4) segment(buffer, pose, a.add(dir.scale(from)), a.add(dir.scale(to)), color, lineWidth);
		}
	}

	private static Vec3 offset(Vec3 point, Vec3 handOffset, int index) {
		if (handOffset == Vec3.ZERO || index > 8) return point;
		return point.add(handOffset.scale(1 - index / 8.0));
	}

	private int colorAt(int index, int count, boolean isHeld, boolean dangerous) {
		float t = count <= 1 ? 0 : index / (float) (count - 1);
		int color = dangerous ? dangerColor.get() : gradient.get() ? lerpColor(lineColor.get(), endColor.get(), t) : lineColor.get();
		if (fade.get() && isHeld && index < 6) {
			int alpha = (int) ((color >>> 24) * (index / 6f));
			color = (alpha << 24) | (color & 0xFFFFFF);
		}
		return color;
	}

	private static void segment(VertexConsumer buffer, PoseStack.Pose pose, Vec3 a, Vec3 b, int color, float lineWidth) {
		Vector3f normal = new Vector3f((float) (b.x - a.x), (float) (b.y - a.y), (float) (b.z - a.z));
		if (normal.lengthSquared() < 1.0E-8f) return;
		normal.normalize();
		buffer.addVertex(pose, (float) a.x, (float) a.y, (float) a.z).setColor(color).setNormal(pose, normal).setLineWidth(lineWidth);
		buffer.addVertex(pose, (float) b.x, (float) b.y, (float) b.z).setColor(color).setNormal(pose, normal).setLineWidth(lineWidth);
	}

	private void drawMarker(PoseStack pose, MultiBufferSource consumers, Track t, boolean dangerous) {
		int color = dangerous ? dangerColor.get() : markerColor.get();
		PoseStack.Pose last = pose.last();
		VertexConsumer lines = consumers.getBuffer(RenderTypes3D.lines(throughWalls.get()));
		float lineWidth = width.floatValue();

		if (t.result.hitEntity() != null && highlightEntity.get()) {
			AABB box = t.result.hitEntity().getBoundingBox();
			box(lines, last, box, color, lineWidth);
			if (markerFill.get()) fillBox(consumers.getBuffer(RenderTypes3D.fill(throughWalls.get())), last, box, withAlpha(color, 0x30));
			return;
		}
		if (marker.is("None") || t.result.hit() == null) return;

		Vec3 end = t.result.end();
		Direction face = t.result.face().orElse(Direction.UP);
		double size = markerSize.get();
		// two axes spanning the face the projectile lands on
		Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
		Vec3 u = face.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
		Vec3 v = n.cross(u);
		Vec3 center = end.add(n.scale(0.01));

		switch (marker.get()) {
			case "Circle" -> {
				int segments = 32;
				Vec3[] ring = new Vec3[segments + 1];
				for (int i = 0; i <= segments; i++) {
					double a = Math.PI * 2 * i / segments;
					ring[i] = center.add(u.scale(Math.cos(a) * size)).add(v.scale(Math.sin(a) * size));
				}
				// asking for the fill buffer ends the lines buffer, so the fill goes first and the lines are fetched again after
				if (markerFill.get()) {
					VertexConsumer fill = consumers.getBuffer(RenderTypes3D.fill(throughWalls.get()));
					int fc = withAlpha(color, 0x40);
					for (int i = 0; i < segments; i++) {
						vertex(fill, last, center, fc);
						vertex(fill, last, ring[i], fc);
						vertex(fill, last, ring[i + 1], fc);
						vertex(fill, last, ring[i + 1], fc);
					}
					lines = consumers.getBuffer(RenderTypes3D.lines(throughWalls.get()));
				}
				for (int i = 0; i < segments; i++) segment(lines, last, ring[i], ring[i + 1], color, lineWidth);
			}
			case "Box" -> {
				AABB box = new AABB(end.subtract(size / 2, size / 2, size / 2), end.add(size / 2, size / 2, size / 2));
				box(lines, last, box, color, lineWidth);
				if (markerFill.get()) fillBox(consumers.getBuffer(RenderTypes3D.fill(throughWalls.get())), last, box, withAlpha(color, 0x40));
			}
			case "Cross" -> {
				segment(lines, last, center.add(u.scale(size)).add(v.scale(size)), center.subtract(u.scale(size)).subtract(v.scale(size)), color, lineWidth);
				segment(lines, last, center.add(u.scale(size)).subtract(v.scale(size)), center.subtract(u.scale(size)).add(v.scale(size)), color, lineWidth);
			}
			default -> {
			}
		}
	}

	private void addLabel(Track t, boolean dangerous) {
		List<String> lines = new ArrayList<>();
		if (showType.get()) lines.add(t.type);
		if (showOwner.get() && t.entity != null) lines.add(t.owner);
		StringBuilder stats = new StringBuilder();
		if (showTime.get()) stats.append(String.format(java.util.Locale.ROOT, "%.2fs", t.result.ticks() / 20.0));
		if (showDistance.get()) {
			if (!stats.isEmpty()) stats.append("  ");
			stats.append(String.format(java.util.Locale.ROOT, "%.1fm", mc.player.position().distanceTo(t.result.end())));
		}
		if (!stats.isEmpty()) lines.add(stats.toString());
		if (t.result.hitEntity() != null) lines.add("\u2192 " + t.result.hitEntity().getName().getString());
		if (lines.isEmpty() && t.icon.isEmpty()) return;
		labels.add(new Label(t.result.end(), t.icon, lines, dangerous ? dangerColor.get() : textColor.get()));
	}

	/** Labels at the landing points: item icon plus info, drawn flat on the HUD. */
	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || labels.isEmpty()) return;
		float guiScale = (float) mc.getWindow().getGuiScale();
		float scale = textScale.floatValue();
		for (Label label : labels) {
			Vec3 rel = label.at.add(0, 0.25, 0).subtract(cameraPos);
			Vector4f clip = new Vector4f((float) rel.x, (float) rel.y, (float) rel.z, 1f);
			view.transform(clip);
			projection.transform(clip);
			if (clip.w <= 0.05f) continue;
			float sx = (clip.x / clip.w * 0.5f + 0.5f) * g.guiWidth();
			float sy = (1 - (clip.y / clip.w * 0.5f + 0.5f)) * g.guiHeight();
			if (sx < -50 || sy < -50 || sx > g.guiWidth() + 50 || sy > g.guiHeight() + 50) continue;

			int textW = 0;
			for (String line : label.lines) textW = Math.max(textW, Draw.boldWidth(line));
			boolean hasIcon = !label.icon.isEmpty();
			int w = textW + (hasIcon ? 25 : 10), h = Math.max(22, label.lines.size() * 10 + 6);
			g.pose().pushMatrix();
			g.pose().translate(sx, sy);
			g.pose().scale(scale, scale);
			Draw.pixelScale = guiScale * scale;
			int x = -w / 2, y = -h - 6;
			Draw.panel(g, x, y, x + w, y + h, 5, 0xC8101018, Draw.withAlpha(label.color, 0x80));
			// pointer down to the landing point
			g.fill(0, y + h, 1, -1, Draw.withAlpha(label.color, 0x80));
			Draw.circle(g, 0, 0, 2, label.color);
			int tx = x + 5;
			if (hasIcon) {
				g.renderItem(label.icon, x + 4, y + (h - 16) / 2);
				tx = x + 23;
			}
			int ty = y + (h - label.lines.size() * 10) / 2 + 1;
			for (int i = 0; i < label.lines.size(); i++) {
				String line = label.lines.get(i);
				if (i == 0) Draw.bold(g, line, tx, ty, label.color);
				else Draw.text(g, line, tx, ty, Draw.withAlpha(label.color, 0xB0));
				ty += 10;
			}
			g.pose().popMatrix();
		}
		Draw.pixelScale = guiScale;
	}

	private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, Vec3 p, int color) {
		buffer.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color);
	}

	private static void box(VertexConsumer buffer, PoseStack.Pose pose, AABB b, int color, float w) {
		Vec3[] c = {
			new Vec3(b.minX, b.minY, b.minZ), new Vec3(b.maxX, b.minY, b.minZ), new Vec3(b.maxX, b.minY, b.maxZ), new Vec3(b.minX, b.minY, b.maxZ),
			new Vec3(b.minX, b.maxY, b.minZ), new Vec3(b.maxX, b.maxY, b.minZ), new Vec3(b.maxX, b.maxY, b.maxZ), new Vec3(b.minX, b.maxY, b.maxZ)
		};
		int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
		for (int[] e : edges) segment(buffer, pose, c[e[0]], c[e[1]], color, w);
	}

	private static void fillBox(VertexConsumer buffer, PoseStack.Pose pose, AABB b, int color) {
		float x0 = (float) b.minX, y0 = (float) b.minY, z0 = (float) b.minZ, x1 = (float) b.maxX, y1 = (float) b.maxY, z1 = (float) b.maxZ;
		float[][] faces = {
			{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, {x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0},
			{x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0}, {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1},
			{x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0}, {x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1}
		};
		for (float[] f : faces) {
			for (int i = 0; i < 12; i += 3) buffer.addVertex(pose, f[i], f[i + 1], f[i + 2]).setColor(color);
		}
	}

	private static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	private static int lerpColor(int a, int b, float t) {
		int aa = a >>> 24, ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
		int ba = b >>> 24, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
		return (int) (aa + (ba - aa) * t) << 24 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
	}
}
