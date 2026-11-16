package dev.aether.friends;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.aether.ui.L;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * /friend add|remove|list|clear|pvp, /friend temp add|remove|list|clear and the /friend tempadd shortcut.
 * "*" in place of a name means every other player in render range.
 */
public final class FriendCommand {
	private FriendCommand() {
	}

	private static List<String> online() {
		List<String> names = new ArrayList<>();
		Minecraft mc = Minecraft.getInstance();
		if (mc.getConnection() == null) return names;
		mc.getConnection().getOnlinePlayers().forEach(info -> {
			String n = info.getProfile().name();
			if (mc.player == null || !n.equalsIgnoreCase(mc.player.getName().getString())) names.add(n);
		});
		return names;
	}

	private static SuggestionProvider<FabricClientCommandSource> names(Supplier<List<String>> source, boolean star) {
		return (ctx, builder) -> {
			List<String> list = new ArrayList<>(source.get());
			if (star) list.add("*");
			return SharedSuggestionProvider.suggest(list, builder);
		};
	}

	private static MutableComponent prefix() {
		return Component.literal("[Aether] ").withStyle(ChatFormatting.LIGHT_PURPLE);
	}

	private static int say(CommandContext<FabricClientCommandSource> ctx, String text) {
		ctx.getSource().sendFeedback(prefix().append(Component.literal(text).withStyle(ChatFormatting.GRAY)));
		return 1;
	}

	private static int fail(CommandContext<FabricClientCommandSource> ctx, String text) {
		ctx.getSource().sendError(prefix().append(Component.literal(text)));
		return 0;
	}

	private static String name(CommandContext<FabricClientCommandSource> ctx) {
		return StringArgumentType.getString(ctx, "name").trim();
	}

	private static RequiredArgumentBuilder<FabricClientCommandSource, String> nameArg(Supplier<List<String>> suggestions, boolean star, Function<CommandContext<FabricClientCommandSource>, Integer> run) {
		return argument("name", StringArgumentType.greedyString()).suggests(names(suggestions, star)).executes(run::apply);
	}

	private static int add(CommandContext<FabricClientCommandSource> ctx) {
		String n = name(ctx);
		if (!Friends.isValidName(n)) return fail(ctx, L.tr("aether.friend.bad_name", "Not a valid player name: %s", n));
		if (!Friends.add(n)) return fail(ctx, L.tr("aether.friend.already", "%s is already a friend", n));
		return say(ctx, L.tr("aether.friend.added", "Added %s to friends", n));
	}

	private static int remove(CommandContext<FabricClientCommandSource> ctx) {
		String n = name(ctx);
		if (!Friends.remove(n)) return fail(ctx, L.tr("aether.friend.not_friend", "%s is not a friend", n));
		return say(ctx, L.tr("aether.friend.removed", "Removed %s from friends", n));
	}

	private static int tempAdd(CommandContext<FabricClientCommandSource> ctx) {
		String n = name(ctx);
		if (n.equals("*")) return say(ctx, L.tr("aether.friend.temp_around", "Added %d nearby players as temporary friends", Friends.addTempAround()));
		if (!Friends.isValidName(n)) return fail(ctx, L.tr("aether.friend.bad_name", "Not a valid player name: %s", n));
		if (Friends.isPermanent(n)) return fail(ctx, L.tr("aether.friend.already", "%s is already a friend", n));
		if (!Friends.addTemp(n)) return fail(ctx, L.tr("aether.friend.temp_already", "%s is already a temporary friend", n));
		return say(ctx, L.tr("aether.friend.temp_added", "Added %s as a temporary friend until you leave", n));
	}

	private static int tempRemove(CommandContext<FabricClientCommandSource> ctx) {
		String n = name(ctx);
		if (n.equals("*")) {
			Friends.clearTemp();
			return say(ctx, L.tr("aether.friend.temp_cleared", "Temporary friends cleared"));
		}
		if (!Friends.removeTemp(n)) return fail(ctx, L.tr("aether.friend.not_temp", "%s is not a temporary friend", n));
		return say(ctx, L.tr("aether.friend.removed", "Removed %s from friends", n));
	}

	private static int list(CommandContext<FabricClientCommandSource> ctx) {
		List<String> perm = Friends.permanent(), temp = Friends.temporary();
		if (perm.isEmpty() && temp.isEmpty()) return say(ctx, L.tr("aether.friend.none", "No friends yet. /friend add <name>"));
		if (!perm.isEmpty()) say(ctx, L.tr("aether.friend.list", "Friends (%d): %s", perm.size(), String.join(", ", perm)));
		if (!temp.isEmpty()) say(ctx, L.tr("aether.friend.list_temp", "Temporary (%d): %s", temp.size(), String.join(", ", temp)));
		return 1;
	}

	private static int tempList(CommandContext<FabricClientCommandSource> ctx) {
		List<String> temp = Friends.temporary();
		if (temp.isEmpty()) return say(ctx, L.tr("aether.friend.temp_none", "No temporary friends"));
		return say(ctx, L.tr("aether.friend.list_temp", "Temporary (%d): %s", temp.size(), String.join(", ", temp)));
	}

	private static int pvp(CommandContext<FabricClientCommandSource> ctx) {
		Friends.setPvp(!Friends.pvp);
		return say(ctx, Friends.pvp
			? L.tr("aether.friend.pvp_on", "PvP with friends ON: your hits land on friends again")
			: L.tr("aether.friend.pvp_off", "PvP with friends OFF: your hits pass through friends"));
	}

	private static int help(CommandContext<FabricClientCommandSource> ctx) {
		say(ctx, "/friend add|remove <name>, /friend list, /friend clear");
		say(ctx, "/friend temp add|remove <name|*>, /friend tempadd <name|*>, /friend tempclear, /friend temp list|clear");
		return say(ctx, "/friend pvp  -  " + (Friends.pvp ? L.tr("aether.friend.pvp_state_on", "friends can be hit") : L.tr("aether.friend.pvp_state_off", "hits pass through friends")));
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		LiteralArgumentBuilder<FabricClientCommandSource> temp = literal("temp")
			.executes(FriendCommand::tempList)
			.then(literal("add").then(nameArg(FriendCommand::online, true, FriendCommand::tempAdd)))
			.then(literal("remove").then(nameArg(Friends::temporary, true, FriendCommand::tempRemove)))
			.then(literal("list").executes(FriendCommand::tempList))
			.then(literal("clear").executes(ctx -> {
				Friends.clearTemp();
				return say(ctx, L.tr("aether.friend.temp_cleared", "Temporary friends cleared"));
			}));
		dispatcher.register(literal("friend")
			.executes(FriendCommand::help)
			.then(literal("add").then(nameArg(FriendCommand::online, false, FriendCommand::add)))
			.then(literal("remove").then(nameArg(Friends::permanent, false, FriendCommand::remove)))
			.then(literal("del").then(nameArg(Friends::permanent, false, FriendCommand::remove)))
			.then(literal("list").executes(FriendCommand::list))
			.then(literal("clear").executes(ctx -> {
				Friends.clear();
				return say(ctx, L.tr("aether.friend.cleared", "Friends list cleared"));
			}))
			.then(literal("pvp").executes(FriendCommand::pvp))
			.then(literal("tempadd").then(nameArg(FriendCommand::online, true, FriendCommand::tempAdd)))
			.then(literal("tempclear").executes(ctx -> {
				Friends.clearTemp();
				return say(ctx, L.tr("aether.friend.temp_cleared", "Temporary friends cleared"));
			}))
			.then(temp));
	}
}
