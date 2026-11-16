package dev.aether.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Optional;

/**
 * Text with colour codes typed by hand, both ways: {@code &c}, {@code &l} and the like, and {@code &#rrggbb} for any
 * colour. Used for item names and descriptions in the Item Editor and for the preview in the anvil.
 */
public final class ColorText {
	private ColorText() {
	}

	private static boolean hex(String s, int from) {
		if (from + 6 > s.length()) return false;
		for (int i = from; i < from + 6; i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
		return true;
	}

	/** The text with its codes turned into styling. Never italic unless {@code &o} asks for it. */
	public static MutableComponent parse(String s) {
		MutableComponent out = Component.empty();
		Style style = Style.EMPTY.withItalic(false);
		StringBuilder run = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '&' && i + 1 < s.length()) {
				char n = Character.toLowerCase(s.charAt(i + 1));
				Style next = null;
				int skip = 1;
				if (n == '#' && hex(s, i + 2)) {
					next = Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(Integer.parseInt(s.substring(i + 2, i + 8), 16)));
					skip = 7;
				} else {
					ChatFormatting f = ChatFormatting.getByCode(n);
					if (f == ChatFormatting.RESET) next = Style.EMPTY.withItalic(false);
					else if (f != null && f.isColor()) next = Style.EMPTY.withItalic(false).withColor(f);
					else if (f != null) next = style.applyFormat(f);
				}
				if (next != null) {
					if (!run.isEmpty()) out.append(Component.literal(run.toString()).withStyle(style));
					run.setLength(0);
					style = next;
					i += skip;
					continue;
				}
			}
			run.append(c);
		}
		if (!run.isEmpty()) out.append(Component.literal(run.toString()).withStyle(style));
		return out;
	}

	/** The codes that give a style, starting from plain text. */
	private static String codes(Style style) {
		StringBuilder sb = new StringBuilder();
		TextColor color = style.getColor();
		if (color != null) {
			ChatFormatting named = ChatFormatting.getByName(color.serialize());
			if (named != null && named.isColor()) sb.append('&').append(named.getChar());
			else sb.append("&#").append(String.format("%06x", color.getValue() & 0xFFFFFF));
		}
		if (style.isBold()) sb.append("&l");
		if (style.isItalic()) sb.append("&o");
		if (style.isUnderlined()) sb.append("&n");
		if (style.isStrikethrough()) sb.append("&m");
		if (style.isObfuscated()) sb.append("&k");
		return sb.toString();
	}

	/** A text written back as codes, so it can be edited. */
	public static String toCodes(Component text) {
		StringBuilder sb = new StringBuilder();
		String[] last = {""};
		text.visit((style, part) -> {
			if (part.isEmpty()) return Optional.empty();
			String codes = codes(style);
			if (!codes.equals(last[0])) {
				if (!sb.isEmpty() || !last[0].isEmpty()) sb.append("&r");
				sb.append(codes);
				last[0] = codes;
			}
			sb.append(part);
			return Optional.empty();
		}, Style.EMPTY);
		return sb.toString();
	}

	/** The text without any codes. */
	public static String strip(String s) {
		return parse(s).getString();
	}

	/** Each letter in its own colour, running from one colour to the other. */
	public static String gradient(String plain, int from, int to) {
		StringBuilder sb = new StringBuilder();
		int n = Math.max(1, plain.length() - 1);
		for (int i = 0; i < plain.length(); i++) {
			float t = (float) i / n;
			int r = Math.round((from >> 16 & 255) + ((to >> 16 & 255) - (from >> 16 & 255)) * t);
			int g = Math.round((from >> 8 & 255) + ((to >> 8 & 255) - (from >> 8 & 255)) * t);
			int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
			if (plain.charAt(i) != ' ') sb.append("&#").append(String.format("%02x%02x%02x", r, g, b));
			sb.append(plain.charAt(i));
		}
		return sb.toString();
	}
}
