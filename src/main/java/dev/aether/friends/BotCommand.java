package dev.aether.friends;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.aether.module.ModuleManager;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** /bot spawn [skin], /bot equip, /bot undress, /bot health <hp>, /bot remove. */
public final class BotCommand {
	private BotCommand() {
	}

	private static boolean ready() {
		if (!ModuleManager.TRAINING_BOT.isEnabled()) ModuleManager.TRAINING_BOT.setEnabled(true);
		return Minecraft.getInstance().level != null;
	}

	private static int spawn(CommandContext<FabricClientCommandSource> ctx, String name) {
		if (!ready() || ModuleManager.TRAINING_BOT.spawn(name) == null) return 0;
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, L.tr("aether.training_bot.spawned", "Bot spawned. Only you can see it. /bot equip gives it your gear"));
		return 1;
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("bot")
			.executes(ctx -> {
				dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, "/bot spawn [skin], /bot equip, /bot undress, /bot health <hp>, /bot remove");
				return 1;
			})
			.then(literal("spawn").executes(ctx -> spawn(ctx, "Bot"))
				.then(argument("skin", StringArgumentType.greedyString())
					.suggests((ctx, b) -> {
						var conn = Minecraft.getInstance().getConnection();
						return SharedSuggestionProvider.suggest(conn == null ? java.util.List.of() : conn.getOnlinePlayers().stream().map(i -> i.getProfile().name()).toList(), b);
					})
					.executes(ctx -> spawn(ctx, StringArgumentType.getString(ctx, "skin").trim()))))
			.then(literal("equip").executes(ctx -> {
				ModuleManager.TRAINING_BOT.equipLikeMe();
				dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, L.tr("aether.training_bot.equipped", "Bots now wear your gear"));
				return 1;
			}))
			.then(literal("undress").executes(ctx -> {
				ModuleManager.TRAINING_BOT.undress();
				return 1;
			}))
			.then(literal("health").then(argument("hp", DoubleArgumentType.doubleArg(1, 200)).executes(ctx -> {
				ModuleManager.TRAINING_BOT.setHealth(DoubleArgumentType.getDouble(ctx, "hp"));
				return 1;
			})))
			.then(literal("remove").executes(ctx -> {
				ModuleManager.TRAINING_BOT.removeAll();
				dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, L.tr("aether.training_bot.removed", "Bots removed"));
				return 1;
			})));
	}
}
