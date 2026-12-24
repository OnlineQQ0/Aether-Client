package dev.aether.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A cape of the client's own on you (seen in third person, in the inventory and on elytra), or any 64x32 picture from
 * config/aether/cape.png. Only your own screen shows it: other players see your real cape.
 */
public class Cosmetics extends Module {
	private static final Path CUSTOM = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("cape.png");
	private static final Identifier CUSTOM_ID = Identifier.fromNamespaceAndPath("aether", "cape/custom_file");

	private final ModeSetting cape = mode("cape", "Cape", "Aether", "Aether", "Night", "Obsidian", "From file");
	private final dev.aether.setting.BoolSetting flexible = bool("flexible", "Cape bends like cloth (every player's)", true);
	private final dev.aether.setting.NumberSetting wave = number("wave", "Cape waves", 100, 0, 200, 10, "%");

	private long customLoaded = -1;
	private boolean customOk;

	public Cosmetics() {
		super("cosmetics", "Cosmetics", "A cape of the client's own, seen by you", Category.RENDER, "sparkles");
	}

	/** Capes drawn as cloth; it works without the client's own cape too, on every player's cape. */
	public boolean flexible() {
		return isEnabled() && flexible.get();
	}

	public float wave() {
		return wave.get().floatValue() / 100f;
	}

	/** The skin with the chosen cape put in; the same skin when there is nothing to put in. */
	public PlayerSkin dress(PlayerSkin skin) {
		if (!isEnabled()) return skin;
		// the skin is asked for several times a frame; the file is looked at once a second
		long now = net.minecraft.util.Util.getMillis();
		boolean look = cape.is("From file") && now - fileSeen > 1000;
		if (skin.equals(plain) && cape.get().equals(dressedIn) && !look) return dressed;
		if (look) fileSeen = now;
		plain = skin;
		dressedIn = cape.get();
		return dressed = withCape(skin);
	}

	private PlayerSkin plain, dressed;
	private String dressedIn;
	private long fileSeen;

	private PlayerSkin withCape(PlayerSkin skin) {
		ClientAsset.Texture texture = switch (cape.get()) {
			case "Night" -> resource("night");
			case "Obsidian" -> resource("obsidian");
			case "From file" -> custom();
			default -> resource("aether");
		};
		// elytra left empty: the game draws the wings with the cape's picture then
		return texture == null ? skin : new PlayerSkin(skin.body(), texture, null, skin.model(), skin.secure());
	}

	private static ClientAsset.Texture resource(String name) {
		return new ClientAsset.ResourceTexture(Identifier.fromNamespaceAndPath("aether", "cape/" + name));
	}

	/** The picture from the file, loaded again when the file changes; null while there is none or it doesn't read. */
	private ClientAsset.Texture custom() {
		long changed = CUSTOM.toFile().lastModified();
		if (changed != customLoaded) {
			customLoaded = changed;
			customOk = false;
			if (Files.isRegularFile(CUSTOM)) {
				try (InputStream in = Files.newInputStream(CUSTOM)) {
					NativeImage image = NativeImage.read(in);
					Identifier path = CUSTOM_ID.withPath(p -> "textures/" + p + ".png");
					mc.getTextureManager().register(path, new DynamicTexture(() -> "Aether cape", image));
					customOk = true;
				} catch (Exception e) {
					AetherClient.LOG.warn("The cape picture {} doesn't read: {}", CUSTOM, e.toString());
				}
			}
		}
		return customOk ? new ClientAsset.ResourceTexture(CUSTOM_ID) : null;
	}
}
