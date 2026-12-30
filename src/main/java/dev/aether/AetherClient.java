package dev.aether;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aether.config.ConfigManager;
import dev.aether.friends.FriendCommand;
import dev.aether.friends.Friends;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.ui.AetherScreen;
import dev.aether.util.Hud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AetherClient implements ClientModInitializer {
	public static final String MOD_ID = "aether";
	public static final String VERSION = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("aether").orElseThrow().getMetadata().getVersion().getFriendlyString();
	public static final Logger LOG = LoggerFactory.getLogger("Aether");
	/** The launcher is looking for a broken mod and starts the game over and over: neither Discord nor the journal hears of it. */
	public static final boolean TRIAL = Boolean.getBoolean("aether.trial");

	public static KeyMapping openMenu;

	@Override
	public void onInitializeClient() {
		// -Daether.audit=true loads every mixin target at startup, to catch broken injections without joining a world
		if (Boolean.getBoolean("aether.audit")) org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
		// the Aether PvP resource pack, built in: switch it on in the game's resource pack list
		net.fabricmc.fabric.api.resource.ResourceManagerHelper.registerBuiltinResourcePack(
				net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "aether_pvp"),
				net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow(),
				net.minecraft.network.chat.Component.literal("Aether PvP"),
				net.fabricmc.fabric.api.resource.ResourcePackActivationType.NORMAL);
		Thread warmUp = new Thread(dev.aether.ui.AetherTitleScreen::warmUp, "Aether menu warm-up");
		warmUp.setDaemon(true);
		warmUp.start();
		dev.aether.ui.AccountChip.register();
		ModuleManager.init();
		dev.aether.util.Journal.init();
		ConfigManager.init();
		Friends.load();

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openMenu = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.aether.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMenu.consumeClick()) {
				if (client.screen == null) client.setScreen(new AetherScreen());
			}
			if (client.player != null && client.level != null) {
				for (Module m : ModuleManager.all()) {
					if (!m.isEnabled()) continue;
					try {
						m.onTick();
					} catch (RuntimeException e) {
						LOG.error("Module {} crashed while ticking, disabling it", m.id, e);
						m.setEnabled(false);
					}
				}
			}
			dev.aether.util.EcoMode.tick(client);
			dev.aether.util.GameWindow.tick(client);
			dev.aether.util.Cooldowns.tick();
			ConfigManager.tick();
			if (client.player != null) dev.aether.util.ServerLag.tick();
			if (dev.aether.util.QuickWorld.wanted()) dev.aether.util.QuickWorld.tick(client);
			if (dev.aether.util.FrameTest.active()) dev.aether.util.FrameTest.tick(client);
			if (dev.aether.util.Bench.active()) {
				try {
					dev.aether.util.Bench.tick(client);
				} catch (ReflectiveOperationException e) {
					LOG.error("Benchmark failed", e);
					client.stop();
				}
			}
		});
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
			dev.aether.util.Cooldowns.message(message.getString());
			ModuleManager.EVENT_TIMERS.onMessage(message.getString());
			ModuleManager.SERVER_SHORTCUTS.onMessage(message.getString());
			ModuleManager.AUTO_LOGIN.onMessage(message.getString());
			return overlay || ModuleManager.CHAT_PLUS.allows(message.getString());
		});
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signed, sender, params, time) -> ModuleManager.CHAT_PLUS.allows(message.getString()));
		net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> ModuleManager.ITEM_TIPS.addPrices(stack, lines));
		net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback.EVENT.register(data -> data instanceof dev.aether.ui.ContainerTooltip.Data d ? new dev.aether.ui.ContainerTooltip(d) : null);
		dev.aether.ui.ItemPicture.register();

		WorldRenderEvents.END_EXTRACTION.register(dev.aether.util.Projection::capture);
		WorldRenderEvents.AFTER_ENTITIES.register(context -> {
			ModuleManager.TRAJECTORIES.render(context);
			ModuleManager.LOOT_HIGHLIGHT.render(context);
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "hud"), Hud::render);
		ModuleManager.BARS.install();
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> {
			FriendCommand.register(dispatcher);
			dev.aether.friends.BotCommand.register(dispatcher);
			dev.aether.friends.ShotCommand.register(dispatcher);
		});
		// temporary friends last one session on one server
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			dev.aether.util.ServerLag.reset();
			Friends.clearTemp();
			ModuleManager.TOTEM_POPS.reset();
			ModuleManager.ENEMY_TIMERS.reset();
			ModuleManager.TRAINING_BOT.forget();
			dev.aether.util.Cooldowns.forgetServer();
			dev.aether.util.FxParticles.clear();
			ModuleManager.EVENT_TIMERS.reset();
			ModuleManager.AUTO_RECONNECT.onJoin();
			var server = client.getCurrentServer();
			if (server != null && !client.isLocalServer()) {
				ConfigManager.UI.lastServerName = server.name;
				ConfigManager.UI.lastServerIp = server.ip;
				ConfigManager.markDirty();
			}
			ModuleManager.FRIEND_ALERTS.onConnect();
			if (server != null && !client.isLocalServer()) ConfigManager.applyServerProfile(server.ip);
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			Friends.clearTemp();
			ModuleManager.SERVER_SHORTCUTS.onDisconnect();
			client.execute(() -> {
				ModuleManager.TOTEM_FLASH.forget();
				ModuleManager.TRAILS.forget();
				ModuleManager.LIVING_WORLD.forget();
			});
		});
		dev.aether.ui.HudEditor.installInChat();
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			ConfigManager.saveAll();
			dev.aether.util.Journal.add("stop");
			dev.aether.util.SafeFile.flush();
		});
	}
}
