package dev.aether.friends;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.aether.module.ModuleManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** /aether_shot open|copy|folder|delete <file>, what the screenshot chat buttons run. */
public final class ShotCommand {
	private ShotCommand() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("aether_shot").then(argument("action", StringArgumentType.word()).then(argument("file", StringArgumentType.greedyString()).executes(ctx -> {
			ModuleManager.SCREENSHOTS.run(StringArgumentType.getString(ctx, "action"), StringArgumentType.getString(ctx, "file").trim());
			return 1;
		}))));
	}
}
