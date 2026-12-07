package dev.aether.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads what a server's login plugin says: whether it asks to log in. A message that names /login is a login prompt
 * even when it mentions registering too, as in "this account was already registered … /login <password>"; one that
 * only asks to register is left alone, since registering is never done for the player.
 */
public final class LoginPrompt {
	/** The login command named outright: "/login Пароль", "/l <password>", "use /login". */
	private static final Pattern LOGIN_COMMAND = Pattern.compile("/l(?:ogin)?(?:\\s|$|[<\\[({])", Pattern.UNICODE_CHARACTER_CLASS);
	/** Words of a login prompt without the command: "Авторизуйтесь", "Please, login with...". */
	private static final Pattern LOGIN_WORDS = Pattern.compile("авториз|войдите в (?:аккаунт|игру)|залогин|введите пароль|please,? log ?in|log ?in with", Pattern.UNICODE_CHARACTER_CLASS);
	/** A request to register: the command, or the imperative ("зарегистрируйтесь", "please register"). */
	private static final Pattern REGISTER = Pattern.compile("/reg(?:ister)?\\b|зарегистрируй|пройдите регистрац|please,? register|register with", Pattern.UNICODE_CHARACTER_CLASS);
	/** "Вы успешно авторизовались" says "авториз" too. */
	private static final Pattern DONE = Pattern.compile("успешн|уже авториз|already logged|logged in successfully|successful", Pattern.UNICODE_CHARACTER_CLASS);

	private LoginPrompt() {
	}

	public static boolean asksToLogIn(String message) {
		String text = message.toLowerCase(Locale.ROOT);
		if (DONE.matcher(text).find()) return false;
		if (LOGIN_COMMAND.matcher(text).find()) return true;
		return !REGISTER.matcher(text).find() && LOGIN_WORDS.matcher(text).find();
	}
}
