package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import net.minecraft.client.gui.Gui;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.HashMap;
import java.util.Map;

/**
 * A small picture in front of every enchantment in an item's description, so a set of enchantments reads at a glance.
 * The pictures are glyphs of the font {@code aether:ench}; enchantments it doesn't know get a common sparkle.
 */
public class EnchantIcons extends Module {
	private static final Style FONT = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("aether", "ench"))).withColor(0xFFFFFF);
	/** Same order as the glyphs in the font texture. */
	private static final String[] ORDER = {"protection", "fire_protection", "blast_protection", "projectile_protection", "feather_falling", "respiration",
			"aqua_affinity", "thorns", "depth_strider", "frost_walker", "binding_curse", "soul_speed", "swift_sneak", "sharpness", "smite",
			"bane_of_arthropods", "knockback", "fire_aspect", "looting", "sweeping_edge", "efficiency", "silk_touch", "unbreaking", "fortune", "power",
			"punch", "flame", "infinity", "luck_of_the_sea", "lure", "loyalty", "impaling", "riptide", "channeling", "multishot", "quick_charge",
			"piercing", "density", "breach", "wind_burst", "lunge", "mending", "vanishing_curse", "unknown"};
	private static final Map<String, String> GLYPHS = new HashMap<>();
	private final BoolSetting enchants = bool("enchants", "Enchantments", true);
	private final BoolSetting potions = bool("potions", "Potion effects", true);

	static {
		for (int i = 0; i < ORDER.length; i++) GLYPHS.put(ORDER[i], String.valueOf((char) (0xE000 + i)));
	}

	public EnchantIcons() {
		super("enchant_icons", "Enchant Icons", "Pictures next to enchantments and potion effects in item descriptions", Category.RENDER, "star");
		enabledByDefault = true;
	}

	/** The enchantment's line with its picture in front; the line itself when the module is off. */
	public Component decorate(Holder<Enchantment> enchantment, Component line) {
		if (!isEnabled() || !enchants.get()) return line;
		String path = enchantment.unwrapKey().map(key -> key.identifier().getPath()).orElse("unknown");
		String glyph = GLYPHS.getOrDefault(path, GLYPHS.get("unknown"));
		// an empty root, so the name after the picture doesn't inherit the picture font
		return Component.empty().append(Component.literal(glyph).withStyle(FONT)).append(" ").append(line);
	}

	/** A potion's effect line with the effect's own icon in front: the same sprite the HUD shows, so it follows the resource pack. */
	public Component decorateEffect(Holder<MobEffect> effect, Component line) {
		if (!isEnabled() || !potions.get()) return line;
		return Component.empty().append(Component.object(new AtlasSprite(AtlasIds.GUI, Gui.getMobEffectSprite(effect)))).append(" ").append(line);
	}
}
