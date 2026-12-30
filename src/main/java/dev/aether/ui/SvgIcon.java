package dev.aether.ui;

import java.awt.*;
import java.awt.Shape;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Just enough SVG for Lucide icons (24x24 viewBox, 2px round strokes): path, circle, line, polyline, rect.
 * The shapes are stroked with Java2D anti-aliasing at the exact pixel size they are shown at.
 */
public final class SvgIcon {
	private static final Pattern ELEMENT = Pattern.compile("<(path|circle|line|polyline|polygon|rect|ellipse)\\b([^>]*)/?>");
	private static final Pattern ATTR = Pattern.compile("([a-zA-Z0-9-]+)=\"([^\"]*)\"");
	private static final Pattern NUMBER = Pattern.compile("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?");

	private final List<Shape> shapes = new ArrayList<>();
	/** Shapes that are only filled (stroke="none"). */
	private final List<Shape> unstroked = new ArrayList<>();
	/** Shapes that are filled as well as stroked (fill="currentColor" in the source). */
	private final List<Shape> filled = new ArrayList<>();

	public SvgIcon(String svg) {
		Matcher m = ELEMENT.matcher(svg);
		while (m.find()) {
			java.util.Map<String, String> a = new java.util.HashMap<>();
			Matcher am = ATTR.matcher(m.group(2));
			while (am.find()) a.put(am.group(1), am.group(2));
			Shape s = switch (m.group(1)) {
				case "path" -> parsePath(a.getOrDefault("d", ""));
				case "circle" -> new Ellipse2D.Double(num(a, "cx") - num(a, "r"), num(a, "cy") - num(a, "r"), num(a, "r") * 2, num(a, "r") * 2);
				case "ellipse" -> new Ellipse2D.Double(num(a, "cx") - num(a, "rx"), num(a, "cy") - num(a, "ry"), num(a, "rx") * 2, num(a, "ry") * 2);
				case "line" -> new Line2D.Double(num(a, "x1"), num(a, "y1"), num(a, "x2"), num(a, "y2"));
				case "rect" -> {
					double rx = a.containsKey("rx") ? num(a, "rx") : num(a, "ry");
					yield new RoundRectangle2D.Double(num(a, "x"), num(a, "y"), num(a, "width"), num(a, "height"), rx * 2, rx * 2);
				}
				default -> polyline(a.getOrDefault("points", ""), m.group(1).equals("polygon"));
			};
			if ("none".equals(a.get("stroke"))) unstroked.add(s);
			else shapes.add(s);
			if ("currentColor".equals(a.get("fill"))) filled.add(s);
		}
	}

	private static double num(java.util.Map<String, String> a, String key) {
		String v = a.get(key);
		return v == null ? 0 : Double.parseDouble(v.replace("px", ""));
	}

	private static Shape polyline(String points, boolean close) {
		Path2D.Double p = new Path2D.Double();
		Matcher n = NUMBER.matcher(points);
		boolean first = true;
		while (n.find()) {
			double x = Double.parseDouble(n.group());
			if (!n.find()) break;
			double y = Double.parseDouble(n.group());
			if (first) p.moveTo(x, y);
			else p.lineTo(x, y);
			first = false;
		}
		if (close) p.closePath();
		return p;
	}

	/** Renders the icon as white with alpha coverage, size x size pixels, ARGB. */
	public int[] render(int size, float strokeWidth) {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.scale(size / 24.0, size / 24.0);
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		for (Shape s : filled) g.fill(s);
		for (Shape s : shapes) g.draw(s);
		g.dispose();
		return img.getRGB(0, 0, size, size, null, 0, size);
	}

	// ------------------------------------------------------------------ path data

	private static Path2D parsePath(String d) {
		Path2D.Double p = new Path2D.Double();
		List<String> tokens = new ArrayList<>();
		Matcher t = Pattern.compile("[MmLlHhVvCcSsQqTtAaZz]|" + NUMBER.pattern()).matcher(d);
		while (t.find()) tokens.add(t.group());

		double x = 0, y = 0, sx = 0, sy = 0, lcx = 0, lcy = 0;
		char cmd = 'M', prev = ' ';
		int i = 0;
		while (i < tokens.size()) {
			String tok = tokens.get(i);
			if (Character.isLetter(tok.charAt(0)) && tok.length() == 1 && "eE".indexOf(tok.charAt(0)) < 0) {
				cmd = tok.charAt(0);
				i++;
				if (cmd == 'Z' || cmd == 'z') {
					p.closePath();
					x = sx;
					y = sy;
					prev = cmd;
					continue;
				}
			}
			boolean rel = Character.isLowerCase(cmd);
			double ox = rel ? x : 0, oy = rel ? y : 0;
			switch (Character.toUpperCase(cmd)) {
				case 'M' -> {
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.moveTo(x, y);
					sx = x;
					sy = y;
					// further pairs after a move are implicit line-tos
					cmd = rel ? 'l' : 'L';
				}
				case 'L' -> {
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.lineTo(x, y);
				}
				case 'H' -> {
					x = (rel ? x : 0) + n(tokens, i++);
					p.lineTo(x, y);
				}
				case 'V' -> {
					y = (rel ? y : 0) + n(tokens, i++);
					p.lineTo(x, y);
				}
				case 'C' -> {
					double x1 = ox + n(tokens, i++), y1 = oy + n(tokens, i++), x2 = ox + n(tokens, i++), y2 = oy + n(tokens, i++);
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.curveTo(x1, y1, x2, y2, x, y);
					lcx = x2;
					lcy = y2;
				}
				case 'S' -> {
					boolean smooth = "CcSs".indexOf(prev) >= 0;
					double x1 = smooth ? 2 * x - lcx : x, y1 = smooth ? 2 * y - lcy : y;
					double x2 = ox + n(tokens, i++), y2 = oy + n(tokens, i++);
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.curveTo(x1, y1, x2, y2, x, y);
					lcx = x2;
					lcy = y2;
				}
				case 'Q' -> {
					double x1 = ox + n(tokens, i++), y1 = oy + n(tokens, i++);
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.quadTo(x1, y1, x, y);
					lcx = x1;
					lcy = y1;
				}
				case 'T' -> {
					boolean smooth = "QqTt".indexOf(prev) >= 0;
					double x1 = smooth ? 2 * x - lcx : x, y1 = smooth ? 2 * y - lcy : y;
					x = ox + n(tokens, i++);
					y = oy + n(tokens, i++);
					p.quadTo(x1, y1, x, y);
					lcx = x1;
					lcy = y1;
				}
				case 'A' -> {
					double rx = n(tokens, i++), ry = n(tokens, i++), rot = n(tokens, i++);
					// flags may be written without separators ("0 01" or "011"): read them digit by digit
					int[] flags = new int[2];
					for (int f = 0; f < 2; f++) {
						String ft = tokens.get(i);
						flags[f] = ft.charAt(0) == '1' ? 1 : 0;
						if (ft.length() > 1) tokens.set(i, ft.substring(1));
						else i++;
					}
					double ex = ox + n(tokens, i++), ey = oy + n(tokens, i++);
					arc(p, x, y, rx, ry, rot, flags[0] == 1, flags[1] == 1, ex, ey);
					x = ex;
					y = ey;
				}
				default -> i++;
			}
			prev = cmd;
		}
		return p;
	}

	private static double n(List<String> tokens, int i) {
		return Double.parseDouble(tokens.get(i));
	}

	/** SVG endpoint arc to center parameterisation (SVG spec F.6.5), appended as an Arc2D. */
	private static void arc(Path2D p, double x1, double y1, double rx, double ry, double angle, boolean large, boolean sweep, double x2, double y2) {
		if (rx == 0 || ry == 0) {
			p.lineTo(x2, y2);
			return;
		}
		rx = Math.abs(rx);
		ry = Math.abs(ry);
		double phi = Math.toRadians(angle % 360), cos = Math.cos(phi), sin = Math.sin(phi);
		double dx = (x1 - x2) / 2, dy = (y1 - y2) / 2;
		double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
		double lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
		if (lambda > 1) {
			rx *= Math.sqrt(lambda);
			ry *= Math.sqrt(lambda);
		}
		double num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p;
		double den = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
		double coef = (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, num / den));
		double cxp = coef * (rx * y1p / ry), cyp = coef * -(ry * x1p / rx);
		double cx = cos * cxp - sin * cyp + (x1 + x2) / 2, cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
		double start = Math.toDegrees(Math.atan2((y1p - cyp) / ry, (x1p - cxp) / rx));
		double end = Math.toDegrees(Math.atan2((-y1p - cyp) / ry, (-x1p - cxp) / rx));
		double extent = end - start;
		if (sweep && extent < 0) extent += 360;
		else if (!sweep && extent > 0) extent -= 360;
		// Arc2D angles go counter-clockwise with y up, SVG's y points down: negate
		Arc2D.Double arc = new Arc2D.Double(cx - rx, cy - ry, rx * 2, ry * 2, -start, -extent, Arc2D.OPEN);
		Shape shape = AffineTransform.getRotateInstance(phi, cx, cy).createTransformedShape(arc);
		p.append(shape, true);
	}
}
