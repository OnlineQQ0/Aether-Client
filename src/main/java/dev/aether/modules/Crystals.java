package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.CrystalTexture;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;

/** How end crystals look: colour, size, spinning and bobbing. Where they stand, what one hits and how they explode stays the game's. */
public class Crystals extends Module {
	private final BoolSetting tinted = bool("tinted", "Own color", true);
	private final ColorSetting color = add(new ColorSetting("color", "Color", 0xFF9D8CF0, false)).visibleWhen(tinted::get);
	private final NumberSetting size = number("size", "Size", 100, 50, 150, 5, "%");
	private final NumberSetting spin = number("spin", "Spin speed", 100, 0, 300, 10, "%");
	private final BoolSetting bob = bool("bob", "Bobbing", true);

	/** The middle of the game's own bobbing. */
	private static final float STILL = -1.05f;

	/** The colour the texture was made with; -1 before the first one. */
	private int made = -1;
	private RenderType recolored;

	public Crystals() {
		super("crystals", "End Crystals", "How end crystals look", Category.RENDER, "gem");
	}

	@Override
	public void onTick() {
		if (!tinted.get() || color.rgb() == made) return;
		made = color.rgb();
		mc.getTextureManager().registerAndLoad(CrystalTexture.ID, new CrystalTexture(made));
		if (recolored == null) recolored = RenderTypes.entityCutoutNoCull(CrystalTexture.ID);
	}

	public RenderType renderType(RenderType vanilla) {
		return isEnabled() && tinted.get() && recolored != null ? recolored : vanilla;
	}

	public float size() {
		return isEnabled() ? size.floatValue() / 100 : 1;
	}

	public float spin() {
		return isEnabled() ? spin.floatValue() / 100 : 1;
	}

	public float height(float vanilla) {
		return isEnabled() && !bob.get() ? STILL : vanilla;
	}

	/** The beams start at a crystal's middle, which the game takes to be two blocks over this height. */
	public float beam(float height) {
		return (height + 2) * size() - 2;
	}
}
