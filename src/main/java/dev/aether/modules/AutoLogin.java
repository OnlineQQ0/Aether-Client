package dev.aether.modules;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import dev.aether.util.LoginVault;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.multiplayer.ServerData;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Types the server's /login for you when the server asks for it, so getting back in after a kick or overnight
 * reconnect doesn't stop at the password. The password is remembered when you log in by hand once, kept encrypted
 * (see LoginVault) and only ever sent to the server and nick it was typed for. Registering is never done for you.
 */
public class AutoLogin extends Module {
	/** What servers' login plugins say: "/login <password>", "Авторизуйтесь", "Please, login with...". */
	private static final Pattern ASKS = Pattern.compile("/l(?:ogin)?\\s*[<\\[({]|/login\\b|авториз|войдите в (?:аккаунт|игру)|залогин|введите пароль|please,? log ?in|log ?in with|use /login", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern REGISTER = Pattern.compile("/reg|зарегистр|регистрац|register", Pattern.UNICODE_CHARACTER_CLASS);
	/** "Вы успешно авторизовались" says "авториз" too. */
	private static final Pattern DONE = Pattern.compile("успешн|уже авториз|already logged|logged in successfully|successful", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern WRONG = Pattern.compile("(?:неверный|неправильный) пароль|пароль (?:неверн|неправильн|не подходит)|wrong password|incorrect password|invalid password", Pattern.UNICODE_CHARACTER_CLASS);
	/** Commands that carry the password: /login and its short forms, /register, /changepassword. */
	private static final Pattern LOGIN = Pattern.compile("(?i)(l|log|login)\\s+(\\S+)\\s*");
	private static final Pattern REGISTERED = Pattern.compile("(?i)(reg|register)\\s+(\\S+)(?:\\s+\\2)?\\s*");
	private static final Pattern CHANGED = Pattern.compile("(?i)(changepassword|changepass|cp)\\s+\\S+\\s+(\\S+)\\s*");
	private static final Pattern SECRET = Pattern.compile("(?i)^/?(l|log|login|reg|register|changepassword|changepass|cp)\\s.*");

	private static final long RESEND_AFTER = 15_000, WRONG_WITHIN = 10_000;
	private static final int TRIES = 2;

	private final BoolSetting remember = bool("remember", "Remember the password typed in /login", true);

	private Object level;
	private int tries;
	private long sentAt;
	private LoginVault.Login sent;

	public AutoLogin() {
		super("auto_login", "Auto Login", "Logs in with the saved password when the server asks", Category.CHAT, "key-round");
		enabledByDefault = true;
		ClientSendMessageEvents.COMMAND.register(this::onCommand);
	}

	/** Whether a command carries a password, so it is kept out of the command history and the packet log. */
	public static boolean isSecret(String command) {
		return SECRET.matcher(command).matches();
	}

	/** The command with the password replaced, for the packet log. */
	public static String masked(String command) {
		String bare = command.startsWith("/") ? command.substring(1) : command;
		if (!isSecret(bare)) return command;
		int space = bare.indexOf(' ');
		return (command.startsWith("/") ? "/" : "") + bare.substring(0, space) + " •••";
	}

	private String server() {
		ServerData data = mc.getCurrentServer();
		return data == null || mc.isLocalServer() ? null : ConfigManager.serverKey(data.ip);
	}

	private String nick() {
		return mc.getUser().getName();
	}

	private void onCommand(String command) {
		if (!isEnabled() || !remember.get() || !LoginVault.available()) return;
		String server = server();
		if (server == null) return;
		Matcher login = LOGIN.matcher(command);
		Matcher registered = REGISTERED.matcher(command);
		Matcher changed = CHANGED.matcher(command);
		String verb, password;
		if (login.matches()) {
			verb = login.group(1).toLowerCase(Locale.ROOT);
			password = login.group(2);
		} else if (registered.matches()) {
			verb = "login";
			password = registered.group(2);
		} else if (changed.matches()) {
			LoginVault.Login saved = LoginVault.find(server, nick());
			if (saved == null) return;
			verb = saved.command();
			password = changed.group(2);
		} else return;
		LoginVault.Login saved = LoginVault.find(server, nick());
		if (saved != null && password.equals(LoginVault.open(saved))) return;
		LoginVault.put(server, nick(), verb, password);
		AetherClient.LOG.info("Auto Login: password for {} on {} saved", nick(), server);
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.auto_login.saved", "Password for %s saved, encrypted for this computer", server));
	}

	/** A line from the server: answer a request to log in, or notice that the saved password didn't fit. */
	public void onMessage(String text) {
		if (!isEnabled() || mc.player == null) return;
		String lower = text.toLowerCase(Locale.ROOT);
		long now = System.currentTimeMillis();
		if (sent != null && now - sentAt < WRONG_WITHIN && WRONG.matcher(lower).find()) {
			AetherClient.LOG.info("Auto Login: the saved password for {} on {} was refused, forgotten", sent.nick(), sent.server());
			LoginVault.remove(sent);
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.auto_login.wrong", "The saved password for %s didn't fit and was forgotten", sent.server()));
			sent = null;
			tries = TRIES;
			return;
		}
		if (!ASKS.matcher(lower).find() || REGISTER.matcher(lower).find() || DONE.matcher(lower).find()) return;
		if (mc.level != level) {
			level = mc.level;
			tries = 0;
			sentAt = 0;
		}
		if (tries >= TRIES || now - sentAt < RESEND_AFTER) return;
		String server = server();
		if (server == null || !LoginVault.available()) return;
		LoginVault.Login login = LoginVault.find(server, nick());
		if (login == null) return;
		String password = LoginVault.open(login);
		if (password == null) return;
		tries++;
		sentAt = now;
		sent = login;
		AetherClient.LOG.info("Auto Login: logging in on {} as {}", server, login.nick());
		mc.player.connection.sendCommand(login.command() + " " + password);
	}
}
