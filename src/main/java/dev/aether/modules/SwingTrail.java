package dev.aether.modules;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.util.Glow;
import dev.aether.util.RenderTypes3D;
import dev.aether.util.Shaders;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwingAnimationType;
import net.minecraft.world.phys.HitResult;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A soft arc behind the edge of one's own weapon while it strikes. Where the blade is comes from the very matrix the item
 * is drawn with, so it follows every pack, offset and swing speed. The places are kept in the view's own space: the arc
 * belongs to the hand and doesn't smear over the screen when one turns.
 */
public class SwingTrail extends Module {
	private final ColorSetting color = color("color", "Color", 0x70E4DEF6);
	private final NumberSetting length = number("length", "Length", 100, 50, 150, 10, "%");
	private final BoolSetting crits = bool("crits", "Critical", true);

	private static final int MOST = 40, SMOOTH = 4;
	private static final float LIFE = 0.2f, GIVES_WAY = 0.06f;
	private static final int WARM = 0xFFFFE6BA;
	/** How far down the weapon the arc reaches from its end. */
	private static final float UPPER = 0.42f;

	/** One strike: where the end of the blade and the place further down were, the oldest first. */
	private static final class Arc {
		final Vector3f[] tips = new Vector3f[MOST], middles = new Vector3f[MOST];
		final float[] strength = new float[MOST];
		final double[] at = new double[MOST];
		int count;
		boolean crit;

		Arc() {
			for (int i = 0; i < MOST; i++) {
				tips[i] = new Vector3f();
				middles[i] = new Vector3f();
			}
		}

		void add(Vector3f tip, Vector3f middle, float strong, double now, float apart) {
			// the latest place follows the blade until it is far enough in time from the one before
			if (count > 1 && now - at[count - 2] < apart || count == MOST) count--;
			tips[count].set(tip);
			middles[count].set(middle);
			strength[count] = strong;
			at[count++] = now;
		}
	}

	private Arc arc = new Arc(), before = new Arc();
	/** Seconds since the client started, and when the arc began. */
	private double now, began;
	private float swung;
	private boolean striking, stab, crit;
	private int critAt, mining;
	/** The end of the weapon and the place further down, where the model has them. */
	private final Vector3f end = new Vector3f(), upper = new Vector3f();
	private final Vector3f tip = new Vector3f(), middle = new Vector3f(), last = new Vector3f(), lastMiddle = new Vector3f();
	private final Matrix4f toView = new Matrix4f(), fromView = new Matrix4f();
	private final long start = System.nanoTime();

	public SwingTrail() {
		super("swing_trail", "Swing Trail", "A soft arc behind your weapon", Category.EFFECTS, "sword");
	}

	@Override
	public void onEnable() {
		arc.count = before.count = 0;
		striking = false;
		swung = 0;
	}

	@Override
	public void onTick() {
		mining = mc.gameMode.isDestroying() ? mining + 1 : 0;
	}

	/** One's own blow at somebody, before the game carries it out: the only moment that tells a critical one. */
	public void onAttack(Player player, Entity entity) {
		if (!isEnabled() || !crits.get()) return;
		crit = player.getAttackStrengthScale(0.5f) > 0.9f && player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater()
			&& !player.isMobilityRestricted() && !player.isPassenger() && !player.isSprinting() && entity instanceof LivingEntity;
		critAt = player.tickCount;
	}

	/** Called right before the item in a hand is drawn, with the pose it gets. */
	public void beforeItem(LivingEntity holder, ItemStack stack, ItemDisplayContext context, ItemStackRenderState item, PoseStack pose, SubmitNodeCollector collector) {
		if (!(holder instanceof LocalPlayer player) || !context.firstPerson()) return;
		if (context.leftHand() != (player.getMainArm() == HumanoidArm.LEFT)) return;
		now = (System.nanoTime() - start) / 1e9;
		float swing = player.swingingArm == net.minecraft.world.InteractionHand.OFF_HAND ? 0 : player.getAttackAnim(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
		if (swing > 0 && (swing < swung || swung == 0)) begin(player, stack, item);
		swung = swing;
		float life = LIFE * length.get().floatValue() / 100;
		toView.set(RenderSystem.getModelViewMatrix());
		if (striking) follow(pose, swing, life);
		if (gone(arc, life) && gone(before, life) || Shaders.on()) return;

		toView.invert(fromView);
		// below everything else of the hand: it lies behind the item, whichever way the blade goes
		collector.order(-1).submitCustomGeometry(pose, RenderTypes3D.GLOW, (p, out) -> {
			draw(out, before, life, Mth.clamp(1 - (float) (now - began) / GIVES_WAY, 0, 1));
			draw(out, arc, life, 1);
		});
	}

	private boolean gone(Arc arc, float life) {
		return arc.count < 2 || now - arc.at[arc.count - 1] > life;
	}

	private void begin(LocalPlayer player, ItemStack stack, ItemStackRenderState item) {
		striking = isWeapon(stack) && !minesWith(stack) && measure(item);
		if (!striking) return;
		stab = stack.getSwingAnimation().type() == SwingAnimationType.STAB;
		// two arcs at the same time would pile up under fast clicking: the last one gives way
		Arc spare = before;
		before = arc;
		arc = spare;
		arc.count = 0;
		// the hand only sets off in the second tick after the blow
		int since = player.tickCount - critAt;
		arc.crit = crit && since >= 0 && since <= 3;
		crit = false;
		began = now;
	}

	private static boolean isWeapon(ItemStack stack) {
		return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS) || stack.is(Items.MACE) || stack.is(Items.TRIDENT);
	}

	/** A sword that hits the ground beside somebody still strikes; an axe at a trunk works, and so does anything held down. */
	private boolean minesWith(ItemStack stack) {
		if (mining > 3) return true;
		if (mc.options.keyUse.isDown() && !mc.options.keyAttack.isDown()) return true;
		return stack.is(ItemTags.AXES) && mc.options.keyAttack.isDown() && mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK;
	}

	/** Finds the end of the weapon: the corner of its model that is farthest up from the hand, and the one opposite to it. */
	private boolean measure(ItemStackRenderState item) {
		end.zero();
		item.visitExtents(corner -> {
			if (corner.y() > 0 && corner.lengthSquared() > end.lengthSquared()) end.set(corner);
		});
		upper.set(end);
		item.visitExtents(corner -> {
			if (corner.distanceSquared(end) > upper.distanceSquared(end)) upper.set(corner);
		});
		upper.lerp(end, 1 - UPPER);
		return end.lengthSquared() > 0.01f;
	}

	private void follow(PoseStack pose, float swing, float life) {
		// only the way down is a strike, the hand coming back is not; a spear is lowered first and thrust then
		float strong = (float) (Mth.smoothstep(Mth.clamp(stab ? (swing - 0.05f) / 0.05f : swing / 0.07f, 0, 1)) * (1 - Mth.smoothstep(Mth.clamp((swing - 0.2f) / 0.14f, 0, 1))));
		if (swing > 0.34f) {
			striking = false;
			return;
		}
		Matrix4f drawn = pose.last().pose();
		toView.transformPosition(drawn.transformPosition(end, tip));
		toView.transformPosition(drawn.transformPosition(upper, middle));
		arc.add(tip, middle, strong, now, life / (MOST - 4));
	}

	private void draw(VertexConsumer out, Arc arc, float life, float all) {
		if (arc.count < 2 || all == 0) return;
		int tint = arc.crit ? Draw.mix(color.get(), WARM, 0.65f) : color.get();
		float alpha = (color.get() >>> 24) / 255f * all * (arc.crit ? 1.3f : 1);
		int lastColor = 0;
		for (int i = 0; i < arc.count; i++) {
			// few places are known of a fast strike at a low frame rate: a curve through them instead of corners
			int steps = i == 0 ? 1 : SMOOTH;
			for (int step = 1; step <= steps; step++) {
				float t = i == 0 ? 1 : step / (float) SMOOTH;
				int a = Math.max(0, i - 1);
				float left = Mth.clamp(1 - (float) (now - Mth.lerp(t, arc.at[a], arc.at[i])) / life, 0, 1);
				curve(arc.tips, a, i, arc.count, t, tip);
				curve(arc.middles, a, i, arc.count, t, middle);
				// it narrows toward the edge while it goes out
				middle.lerp(tip, 0.75f * (1 - left));
				int color = Glow.tint(tint, alpha * Mth.lerp(t, arc.strength[a], arc.strength[i]) * left * left, 0.35f);
				if (i > 0 && (color | lastColor) != 0) {
					corner(out, lastMiddle, 0, lastColor);
					corner(out, last, 1, lastColor);
					corner(out, tip, 1, color);
					corner(out, middle, 0, color);
				}
				last.set(tip);
				lastMiddle.set(middle);
				lastColor = color;
			}
		}
	}

	private static void curve(Vector3f[] places, int from, int to, int count, float t, Vector3f into) {
		Vector3f a = places[Math.max(0, from - 1)], b = places[from], c = places[to], d = places[Math.min(count - 1, to + 1)];
		into.set(Mth.catmullrom(t, a.x, b.x, c.x, d.x), Mth.catmullrom(t, a.y, b.y, c.y, d.y), Mth.catmullrom(t, a.z, b.z, c.z, d.z));
	}

	private final Vector3f put = new Vector3f();

	private void corner(VertexConsumer out, Vector3f at, float v, int color) {
		fromView.transformPosition(at, put);
		out.addVertex(put.x, put.y, put.z).setUv(Glow.WAVE, v).setColor(color);
	}
}
