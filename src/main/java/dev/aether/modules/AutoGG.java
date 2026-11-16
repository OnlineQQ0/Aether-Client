package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.NumberSetting;
import dev.aether.setting.StringSetting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Sends a message after you kill a player: anyone you hit (melee or arrow) in the last few seconds who then
 * dies counts. {name} in the message becomes their name.
 */
public class AutoGG extends Module {
	private final StringSetting message = add(new StringSetting("message", "Message", "gg {name}", 100, "gg {name}"));
	private final NumberSetting window = number("window", "Counts as my kill for", 8, 2, 20, 1, "s");
	private final NumberSetting cooldown = number("cooldown", "Minimum gap", 5, 0, 60, 1, "s");

	/** Entity id to when we last hit it. */
	private final Map<Integer, Long> hit = new HashMap<>();
	private long lastSent;

	public AutoGG() {
		super("auto_gg", "Auto GG", "Says gg after you get a kill", Category.CHAT, "message-square");
	}

	public void onHit(Entity entity) {
		if (isEnabled() && entity instanceof Player p && p != mc.player && !Friends.isFriend(p)) hit.put(p.getId(), System.currentTimeMillis());
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		for (Iterator<Map.Entry<Integer, Long>> it = hit.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			if (now - e.getValue() > window.get() * 1000) {
				it.remove();
				continue;
			}
			Entity entity = mc.level.getEntity(e.getKey());
			if (entity instanceof Player p && p.isDeadOrDying()) {
				it.remove();
				send(p.getName().getString(), now);
			}
		}
	}

	private void send(String name, long now) {
		if (now - lastSent < cooldown.get() * 1000) return;
		String text = message.get().replace("{name}", name).trim();
		if (text.isEmpty() || mc.getConnection() == null) return;
		lastSent = now;
		if (text.startsWith("/")) mc.getConnection().sendCommand(text.substring(1));
		else mc.getConnection().sendChat(text);
	}

	@Override
	public void onDisable() {
		hit.clear();
	}
}
