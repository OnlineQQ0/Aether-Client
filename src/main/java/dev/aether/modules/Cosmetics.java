package dev.aether.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.util.CapeChain;
import dev.aether.util.FlexCape;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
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
	private final dev.aether.setting.BoolSetting living = bool("living", "Living", true).visibleWhen(flexible::get);
	private final dev.aether.setting.NumberSetting wave = number("wave", "Cape waves", 100, 0, 200, 10, "%");

	/** Pixels of the player model to a block, which the game draws a little smaller than its own sixteen. */
	private static final float PIXELS = 16 / 0.9375f;

	private final CapeChain chain = new CapeChain();
	private final CapeChain.Motion motion = new CapeChain.Motion();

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

	/** The living shape of the player's own cape, the same one in the world and in the inventory; null for the formula. */
	public FlexCape.Shape living(AvatarRenderState state) {
		if (!living.get()) return null;
		if (mc.player == null) return FlexCape.hanging(state.ageInTicks, wave());
		if (state.id != mc.player.getId()) return null;
		return FlexCape.of(chain, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
	}

	@Override
	public void onEnable() {
		chain.hang();
	}

	@Override
	public void onTick() {
		if (!living.get() || !flexible.get() || mc.isPaused()) return;
		LocalPlayer player = mc.player;
		if (player.isSleeping() || player.isDeadOrDying()) {
			chain.hang();
			return;
		}
		float yaw = player.yBodyRot * Mth.DEG_TO_RAD, sin = Mth.sin(yaw), cos = Mth.cos(yaw);
		double dx = player.getX() - player.xo, dz = player.getZ() - player.zo;
		motion.left = (float) (dx * cos + dz * sin) * PIXELS;
		motion.back = (float) (dx * sin - dz * cos) * PIXELS;
		motion.down = (float) (player.yo - player.getY()) * PIXELS;
		motion.turned = Mth.wrapDegrees(player.yBodyRot - player.yBodyRotO) * Mth.DEG_TO_RAD;
		motion.tilt += (tilt(player) - motion.tilt) * 0.5f;
		motion.riding = player.isPassenger();
		float walking = motion.riding ? 0 : 1.4f * player.walkAnimation.speed() * (1 - player.getSwimAmount(1));
		motion.legs += (Math.min(0.75f, walking) - motion.legs) * 0.4f;

		float storm = mc.level.getRainLevel(1) + mc.level.getThunderLevel(1);
		if (storm > 0 && !mc.level.canSeeSky(BlockPos.containing(player.getEyePosition()))) storm = 0;
		float now = player.tickCount, gust = storm * (0.9f + 0.45f * Mth.sin(now * 0.061f) + 0.35f * Mth.sin(now * 0.147f + 1));
		float from = 0.4f * Mth.sin(now * 0.011f), east = Mth.cos(from) * gust, south = Mth.sin(from) * gust;
		motion.windLeft = east * cos + south * sin;
		motion.windBack = east * sin - south * cos;
		motion.flutter = wave() * (1 + 2 * storm);
		chain.tick(motion);
	}

	/** How far the body leans forward, the way the game's model does. */
	private static float tilt(LocalPlayer player) {
		float level = Mth.HALF_PI + player.getXRot() * Mth.DEG_TO_RAD;
		if (player.isFallFlying() || player.isAutoSpinAttack()) return level;
		float swimming = player.getSwimAmount(1);
		if (swimming > 0) return swimming * (player.isInWater() ? level : Mth.HALF_PI);
		return player.isCrouching() ? 0.5f : 0;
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
