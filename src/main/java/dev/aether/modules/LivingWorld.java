package dev.aether.modules;

import dev.aether.living.Dust;
import dev.aether.living.FallingLeaves;
import dev.aether.living.Fireflies;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.util.Glow;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Small life around the player: fireflies, leaves and dust. Each looks for its places with a few lookups a tick. */
public class LivingWorld extends Module {
	private final BoolSetting fireflies = bool("fireflies", "Fireflies", true);
	private final BoolSetting leaves = bool("leaves", "Leaves", true);
	private final BoolSetting dust = bool("dust", "Dust", true);

	private final Fireflies flies = new Fireflies();
	private final FallingLeaves falling = new FallingLeaves();
	private final Dust clouds = new Dust();
	private final RandomSource random = RandomSource.create();

	public LivingWorld() {
		super("living_world", "Living World", "Fireflies, falling leaves and dust", Category.RENDER, "leaf");
		ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, level) -> forget());
		WorldRenderEvents.AFTER_ENTITIES.register(this::render);
	}

	@Override
	public void onDisable() {
		forget();
	}

	/** Nothing of a world stays once it is left. */
	public void forget() {
		flies.clear();
		falling.clear();
		clouds.clear();
	}

	@Override
	public void onTick() {
		if (mc.isPaused()) return;
		ClientLevel level = mc.level;
		boolean outside = level.dimension() != Level.NETHER && level.dimension() != Level.END && level.dimensionType().hasSkyLight();
		Vec3 player = mc.player.position();
		if (fireflies.get() && outside) flies.tick(level, player, random);
		else flies.clear();
		if (leaves.get() && outside) falling.tick(level, player, random);
		else falling.clear();
		if (dust.get()) clouds.tick(level, player, random);
		else clouds.clear();
	}

	private void render(WorldRenderContext context) {
		if (!isEnabled() || flies.isEmpty() && falling.isEmpty() && clouds.isEmpty()) return;
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Glow glow = Glow.in(context);
		falling.draw(glow, partial);
		clouds.draw(glow, partial);
		flies.draw(glow, partial);
	}
}
