package dev.aether.arena;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Rounds on the arena world's server: a countdown, the fight, a short pause with the result, then the arena is
 * rebuilt and everyone gets fresh gear. Nobody really dies here: a lethal hit on the player ends the round, a bot lies
 * down for its death animation and comes back next round.
 */
final class ArenaSession {
	enum Phase {WAITING, EDIT, COUNTDOWN, FIGHT, END}

	private static final int COUNTDOWN_TICKS = 60, END_TICKS = 50;

	final MinecraftServer server;
	private final ServerLevel level;
	private final int floorY;
	private final List<ArenaBot> bots = new ArrayList<>();
	private ArenaSettings settings = ArenaSettings.get().snapshot();
	private ArenaSettings pending;
	private ServerPlayer player;
	private Phase phase = Phase.WAITING;
	private int phaseTicks, layoutSaveTicks;
	private boolean editRequested;
	volatile int wins, losses;

	ArenaSession(MinecraftServer server) {
		this.server = server;
		this.level = server.overworld();
		// the default flat world: bedrock, two dirt, grass on top
		this.floorY = level.getMinY() + 3;
		setRules();
	}

	ArenaSettings settings() {
		return settings;
	}

	ServerPlayer target() {
		return player;
	}

	boolean fighting() {
		return phase == Phase.FIGHT;
	}

	Phase phase() {
		return phase;
	}

	void restart(ArenaSettings next) {
		pending = next;
	}

	/** Gives the player the kit to lay out in peace: no damage, bots standing, until the inventory closes. */
	void editLayout() {
		editRequested = true;
	}

	void finishLayout() {
		// a tick for the close of the inventory to reach the server and drop the stack held on the cursor back in
		if (phase == Phase.EDIT) layoutSaveTicks = 2;
	}

	private void setRules() {
		GameRules rules = level.getGameRules();
		for (GameRule<Boolean> off : List.of(GameRules.ADVANCE_TIME, GameRules.ADVANCE_WEATHER, GameRules.SPAWN_MOBS, GameRules.SPAWN_MONSTERS,
				GameRules.SPAWN_PATROLS, GameRules.SPAWN_PHANTOMS, GameRules.SPAWN_WANDERING_TRADERS, GameRules.SHOW_DEATH_MESSAGES,
				GameRules.SHOW_ADVANCEMENT_MESSAGES, GameRules.BLOCK_DROPS, GameRules.ENTITY_DROPS)) {
			rules.set(off, false, server);
		}
		rules.set(GameRules.KEEP_INVENTORY, true, server);
		rules.set(GameRules.IMMEDIATE_RESPAWN, true, server);
		level.setDayTime(6000);
		level.setWeatherParameters(12000, 0, false, false);
		server.setDifficulty(Difficulty.NORMAL, true);
	}

	void tick() {
		if (player == null || player.isRemoved() || player.hasDisconnected()) {
			player = findPlayer();
			phase = Phase.WAITING;
			if (player == null) return;
		}
		if (phase == Phase.WAITING) {
			if (!player.connection.hasClientLoaded()) return;
			reset();
			if (Arena.takeEditOnJoin()) phase = Phase.EDIT;
			return;
		}
		if (pending != null) {
			if (pending.style != settings.style || pending.map != settings.map) {
				wins = 0;
				losses = 0;
			}
			settings = pending;
			pending = null;
			reset();
			return;
		}
		if (editRequested) {
			editRequested = false;
			reset();
			phase = Phase.EDIT;
			player.connection.send(new ClientboundClearTitlesPacket(true));
			return;
		}
		feed(player);
		for (ArenaBot bot : bots) feed(bot);
		switch (phase) {
			case COUNTDOWN -> {
				if (phaseTicks % 20 == 0) {
					title(Component.literal(String.valueOf(phaseTicks / 20)), Component.empty(), 0, 25, 0);
					level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 1, 1);
				}
				if (--phaseTicks == 0) {
					phase = Phase.FIGHT;
					player.connection.send(new ClientboundClearTitlesPacket(true));
					level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 1, 1.6f);
				}
			}
			case END -> {
				if (--phaseTicks == 0) reset();
			}
			case EDIT -> {
				if (layoutSaveTicks > 0 && --layoutSaveTicks == 0) saveLayout();
			}
			case FIGHT, WAITING -> {
			}
		}
	}

	private ServerPlayer findPlayer() {
		for (ServerPlayer candidate : level.players()) if (!(candidate instanceof ArenaBot)) return candidate;
		return null;
	}

	/** Hunger stays full but without saturation: health comes back slowly, as on a server with hunger on. */
	private static void feed(ServerPlayer who) {
		who.getFoodData().setFoodLevel(20);
		who.getFoodData().setSaturation(0);
	}

	private void reset() {
		// UHC heals only from apples and heads
		level.getGameRules().set(GameRules.NATURAL_HEALTH_REGENERATION, settings.style != ArenaSettings.Style.UHC, server);
		ArenaMaps.build(level, settings.map, floorY);
		for (Entity loose : level.getEntities((Entity) null, ArenaMaps.bounds(floorY), e -> !(e instanceof Player))) loose.discard();

		while (bots.size() > settings.bots) bots.removeLast().leave();
		for (int slot = bots.size(); slot < settings.bots; slot++) {
			Vec3 at = ArenaMaps.botSpawn(floorY, slot);
			bots.add(ArenaBot.join(server, level, slot, at, 180));
		}
		for (ArenaBot bot : bots) {
			bot.deathTime = 0;
			restore(bot, ArenaMaps.botSpawn(floorY, bot.slot), 180);
			bot.show();
			bot.brain = new BotBrain(bot, this);
		}
		if (player.gameMode() != GameType.SURVIVAL) player.setGameMode(GameType.SURVIVAL);
		restore(player, ArenaMaps.playerSpawn(floorY), 0);
		phase = Phase.COUNTDOWN;
		phaseTicks = COUNTDOWN_TICKS;
	}

	private void saveLayout() {
		var layout = Kits.layoutOf(player, settings.style);
		settings.layouts.put(settings.style.name(), layout);
		Arena.storeLayout(settings.style, layout);
		reset();
	}

	private void restore(ServerPlayer who, Vec3 at, float yaw) {
		who.stopUsingItem();
		who.removeAllEffects();
		who.clearFire();
		who.setAbsorptionAmount(0);
		who.setHealth(who.getMaxHealth());
		who.resetFallDistance();
		who.setDeltaMovement(Vec3.ZERO);
		feed(who);
		Kits.give(who, settings.style, who == player ? settings.layouts.get(settings.style.name()) : null);
		who.teleportTo(level, at.x, at.y, at.z, Set.of(), yaw, 0, true);
	}

	void stop() {
		for (ArenaBot bot : bots) bot.leave();
		bots.clear();
	}

	boolean allowDamage(LivingEntity victim) {
		if (victim != player && !(victim instanceof ArenaBot)) return true;
		return phase == Phase.FIGHT;
	}

	/**
	 * A lethal hit. A totem in hand still saves whoever holds it. Otherwise the player's round is lost and their health
	 * comes back at once; a bot is left at zero health, which plays its death animation without dying for real.
	 */
	boolean allowDeath(LivingEntity victim) {
		if (victim != player && !(victim instanceof ArenaBot)) return true;
		if (victim.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || victim.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return true;
		level.playSound(null, victim.blockPosition(), SoundEvents.PLAYER_DEATH, SoundSource.PLAYERS, 1, 1);
		if (victim == player) {
			player.setHealth(player.getMaxHealth());
			if (phase == Phase.FIGHT) end(false);
			return false;
		}
		if (phase == Phase.FIGHT && bots.stream().noneMatch(LivingEntity::isAlive)) end(true);
		return false;
	}

	private void end(boolean won) {
		if (won) wins++;
		else losses++;
		phase = Phase.END;
		phaseTicks = END_TICKS;
		Component result = Component.translatable(won ? "aether.arena.won" : "aether.arena.lost");
		title(result, Component.literal(wins + " : " + losses), 5, 35, 10);
		if (won) level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1);
	}

	private void title(Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
		player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
		player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
		player.connection.send(new ClientboundSetTitleTextPacket(title));
	}
}
