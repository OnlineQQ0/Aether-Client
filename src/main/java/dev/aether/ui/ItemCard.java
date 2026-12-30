package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.mixin.ClientTextTooltipAccessor;
import dev.aether.util.WindowTitle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.pip.GuiEntityRenderState;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTextTooltip;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * An item's tooltip as a card. The list of lines stays the game's, with whatever other mods put into it; only the first
 * one, the name, is drawn by the card, and a last one of no height carries the player's model. So the game goes on
 * placing the tooltip and drawing the rest.
 */
public final class ItemCard {
	/** Dark in every theme: the colours of lore are chosen for the game's black tooltip and would be lost on white. */
	private static final int GROUND = 0xF61C1F29, TEXT = 0xFFE4E6EE, HAIRLINE = 0x12FFFFFF;
	private static final int MODEL = 24, MODEL_GAP = 7, NAME_HEIGHT = 26, PLAIN_HEIGHT = 10;
	private static final int BODY_WIDTH = 44, BODY_HEIGHT = 72, BODY_GAP = 8;
	private static final int PAD = 6, RADIUS = 6;
	/** The game keeps a tooltip this far from the edges and the mouse. */
	private static final int MARGIN = 28;

	private static final Minecraft mc = Minecraft.getInstance();
	/** The item the next tooltip is about: the game hands over only its lines. */
	private static ItemStack about;
	private static ItemCard card;

	private final ItemStack stack;
	private final int count, lines;
	private final Component hoverName;
	private final FormattedCharSequence name;
	private final int nameWidth, edge;
	private TrackingItemStackRenderState model;
	private long lookedAt;
	private final EquipmentSlot worn;
	private AvatarRenderState body;

	private Quads plate;
	private int plateX, plateY, plateWidth, plateHeight;
	private float plateScale;

	private ItemCard(ItemStack stack, int lines, FormattedCharSequence text) {
		this.stack = stack;
		this.lines = lines;
		count = stack.getCount();
		hoverName = stack.getHoverName();
		name = WindowTitle.named(text, GROUND, TEXT);
		boolean blank = name.accept((index, style, codePoint) -> Character.isWhitespace(codePoint));
		nameWidth = blank ? 0 : mc.font.width(name);
		edge = edge(text);
		look();
		worn = wornOn(stack);
	}

	private void look() {
		model = new TrackingItemStackRenderState();
		mc.getItemModelResolver().updateForTopItem(model, stack, ItemDisplayContext.GUI, mc.level, mc.player, 0);
		lookedAt = Util.getMillis();
	}

	/** Says which item the tooltip set next belongs to; null after it. */
	public static void about(ItemStack stack) {
		about = stack;
	}

	/** Called by the game with the lines of a tooltip on their way to the screen. */
	public static List<ClientTooltipComponent> dress(Font font, List<ClientTooltipComponent> tooltip, boolean ownStyle, boolean onBody) {
		ItemStack stack = about;
		about = null;
		if (stack == null || ownStyle || tooltip.isEmpty() || !(tooltip.getFirst() instanceof ClientTextTooltip title)) return tooltip;
		if (card == null || !card.fits(stack, tooltip.size())) card = new ItemCard(stack, tooltip.size(), ((ClientTextTooltipAccessor) title).aether$text());
		// the face of a head comes from the network, often only after the card
		if (stack.has(DataComponents.PROFILE) && Util.getMillis() - card.lookedAt > 250) card.look();
		return card.lines(font, tooltip, onBody);
	}

	public static void forget() {
		card = null;
		about = null;
	}

	private boolean fits(ItemStack stack, int lines) {
		return this.stack == stack && count == stack.getCount() && this.lines == lines && hoverName.equals(stack.getHoverName());
	}

	private List<ClientTooltipComponent> lines(Font font, List<ClientTooltipComponent> tooltip, boolean onBody) {
		int width = 0, height = 0;
		for (int i = 1; i < tooltip.size(); i++) {
			width = Math.max(width, tooltip.get(i).getWidth(font));
			height += tooltip.get(i).getHeight(font);
		}
		int screenWidth = mc.getWindow().getGuiScaledWidth(), screenHeight = mc.getWindow().getGuiScaledHeight();
		boolean large = nameWidth > 0 && NAME_HEIGHT + height + 2 * PAD <= screenHeight && MODEL + MODEL_GAP + nameWidth + 2 * PAD <= screenWidth;
		Name first = new Name(large);
		List<ClientTooltipComponent> dressed = new ArrayList<>(tooltip.size() + 1);
		dressed.add(first);
		dressed.addAll(tooltip.subList(1, tooltip.size()));

		width = Math.max(width, first.getWidth(font));
		// wide enough for either side of the mouse wherever it is, so the figure doesn't come and go under it
		boolean room = width + BODY_GAP + BODY_WIDTH <= screenWidth / 2 - MARGIN && BODY_HEIGHT + 2 * PAD <= screenHeight;
		if (large && onBody && worn != null && room && mc.player != null && mc.player.getItemBySlot(worn) != stack) {
			dressed.add(new Body(width + BODY_GAP + BODY_WIDTH, Math.max(0, BODY_HEIGHT - NAME_HEIGHT - height)));
		}
		return dressed;
	}

	/** The card behind the lines, if these are one's; otherwise the tooltip keeps its own background. */
	public static boolean drawPlate(GuiGraphics g, List<ClientTooltipComponent> tooltip, int x, int y, int width, int height) {
		if (tooltip.isEmpty() || !(tooltip.getFirst() instanceof Name name)) return false;
		name.card().plate(g, x, y, width, height);
		return true;
	}

	private void plate(GuiGraphics g, int x, int y, int width, int height) {
		// a tooltip is drawn in the game's own units, whatever the screen under it has left here
		float before = Draw.pixelScale;
		Draw.pixelScale = mc.getWindow().getGuiScale();
		if (!Draw.usable(plate) || x != plateX || y != plateY || width != plateWidth || height != plateHeight || Draw.pixelScale != plateScale) {
			plateX = x;
			plateY = y;
			plateWidth = width;
			plateHeight = height;
			plateScale = Draw.pixelScale;
			int right = x + width + PAD, bottom = y + height + PAD - 2;
			plate = Draw.begin(g);
			Draw.round(g, x - PAD, y - PAD, right, bottom, RADIUS, GROUND);
			Draw.outline(g, x - PAD, y - PAD, right, bottom, RADIUS, edge);
			Draw.end(g);
		} else {
			plate.submit(g);
		}
		Draw.pixelScale = before;
	}

	/**
	 * The colour of the edge: that of the name, which is its rarity or what a server gave it, brought down to a quiet
	 * tone. Several colours make their average, and a name in white or grey has the ordinary hairline.
	 */
	private static int edge(FormattedCharSequence name) {
		long[] sum = new long[4];
		name.accept((index, style, codePoint) -> {
			if (style.getColor() == null || Character.isWhitespace(codePoint)) return true;
			int color = style.getColor().getValue();
			int r = ARGB.red(color), g = ARGB.green(color), b = ARGB.blue(color);
			if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 40) return true;
			sum[0] += r;
			sum[1] += g;
			sum[2] += b;
			sum[3]++;
			return true;
		});
		if (sum[3] == 0) return HAIRLINE;
		int color = ARGB.color((int) (sum[0] / sum[3]), (int) (sum[1] / sum[3]), (int) (sum[2] / sum[3]));
		return Draw.withAlpha(Draw.mix(color, 0xFF9A9FB0, 0.35f), 0x8C);
	}

	/** Where armour goes on the player; null for everything else, blocks and heads too, which servers use as pictures in their menus. */
	private static EquipmentSlot wornOn(ItemStack stack) {
		Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
		if (equippable == null || equippable.assetId().isEmpty() || !equippable.canBeEquippedBy(EntityType.PLAYER)) return null;
		return equippable.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? equippable.slot() : null;
	}

	/** The player as they look now, standing still with empty hands and this piece on. */
	private AvatarRenderState body(LocalPlayer player) {
		if (!(mc.getEntityRenderDispatcher().getRenderer(player).createRenderState(player, 1) instanceof AvatarRenderState state)) return null;
		boolean back = worn == EquipmentSlot.CHEST && stack.has(DataComponents.GLIDER);
		state.bodyRot = back ? 28 : 208;
		state.yRot = back ? 0 : 8;
		state.xRot = 0;
		state.pose = Pose.STANDING;
		state.isCrouching = false;
		state.isFallFlying = false;
		state.isVisuallySwimming = false;
		state.isPassenger = false;
		state.isUsingItem = false;
		state.isAutoSpinAttack = false;
		state.swimAmount = 0;
		state.walkAnimationSpeed = 0;
		state.attackTime = 0;
		state.deathTime = 0;
		state.bedOrientation = null;
		state.isInvisible = false;
		state.isInvisibleToPlayer = false;
		state.hasRedOverlay = false;
		state.displayFireAnimation = false;
		state.arrowCount = 0;
		state.stingerCount = 0;
		state.nameTag = null;
		state.scoreText = null;
		state.lightCoords = 0xF000F0;
		state.outlineColor = 0;
		state.shadowPieces.clear();
		state.rightHandItemState.clear();
		state.leftHandItemState.clear();
		state.rightHandItemStack = ItemStack.EMPTY;
		state.leftHandItemStack = ItemStack.EMPTY;
		state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
		state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
		state.boundingBoxHeight = EntityType.PLAYER.getHeight();
		state.boundingBoxWidth = EntityType.PLAYER.getWidth();
		state.scale = 1;
		ItemStack piece = stack.copy();
		switch (worn) {
			case HEAD -> {
				state.headEquipment = piece;
				state.headItem.clear();
				state.wornHeadType = null;
				state.wornHeadProfile = null;
			}
			case CHEST -> state.chestEquipment = piece;
			case LEGS -> state.legsEquipment = piece;
			default -> state.feetEquipment = piece;
		}
		return state;
	}

	/** The name, with a large picture of the item beside it when there is room. */
	private final class Name implements ClientTooltipComponent {
		private final boolean large;

		Name(boolean large) {
			this.large = large;
		}

		ItemCard card() {
			return ItemCard.this;
		}

		@Override
		public int getWidth(Font font) {
			return (large ? MODEL + MODEL_GAP : 0) + nameWidth;
		}

		@Override
		public int getHeight(Font font) {
			return large ? NAME_HEIGHT : PLAIN_HEIGHT;
		}

		@Override
		public void renderText(GuiGraphics g, Font font, int x, int y) {
			if (nameWidth == 0) return;
			g.drawString(font, name, large ? x + MODEL + MODEL_GAP : x, large ? y + (MODEL - 8) / 2 : y, TEXT, false);
		}

		@Override
		public void renderImage(Font font, int x, int y, int width, int height, GuiGraphics g) {
			if (large) ItemPicture.draw(g, model, x + MODEL / 2, y + MODEL / 2, MODEL);
		}
	}

	/** The figure at the right of all the lines; it adds to the width, and to the height only what it lacks. */
	private final class Body implements ClientTooltipComponent {
		private static final float SCALE = 34;
		private final int width, height;

		Body(int width, int height) {
			this.width = width;
			this.height = height;
		}

		@Override
		public int getWidth(Font font) {
			return width;
		}

		@Override
		public int getHeight(Font font) {
			return height;
		}

		@Override
		public void renderImage(Font font, int x, int y, int width, int height, GuiGraphics g) {
			if (body == null && mc.player != null) body = body(mc.player);
			if (body == null) return;
			// what is under the name stands two units lower than the heights add up to
			int right = x + width, top = y + this.height - 2 - height;
			int y1 = top + Mth.floor((height - BODY_HEIGHT) / 2f);
			ScreenRectangle scissor = g.scissorStack.peek();
			g.guiRenderState.submitPicturesInPictureState(new GuiEntityRenderState(body, new Vector3f(0, body.boundingBoxHeight / 2, 0),
					new Quaternionf().rotateZ(Mth.PI), null, right - BODY_WIDTH, y1, right, y1 + BODY_HEIGHT, SCALE, scissor));
		}
	}
}
