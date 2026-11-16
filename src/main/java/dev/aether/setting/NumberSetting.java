package dev.aether.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.util.Mth;

public class NumberSetting extends Setting<Double> {
	public final double min;
	public final double max;
	public final double step;
	public final String unit;

	public NumberSetting(String id, String name, double defaultValue, double min, double max, double step, String unit) {
		super(id, name, defaultValue);
		this.min = min;
		this.max = max;
		this.step = step;
		this.unit = unit;
	}

	@Override
	public void set(Double value) {
		double v = Mth.clamp(value, min, max);
		if (step > 0) v = Math.round((v - min) / step) * step + min;
		this.value = Mth.clamp(v, min, max);
	}

	public int intValue() {
		return (int) Math.round(value);
	}

	public float floatValue() {
		return value.floatValue();
	}

	public double fraction() {
		return (value - min) / (max - min);
	}

	public String format(double v) {
		String number = step >= 1 ? String.valueOf((long) Math.round(v)) : String.format(java.util.Locale.ROOT, step >= 0.1 ? "%.1f" : "%.2f", v);
		return unit.isEmpty() ? number : number + unit;
	}

	public String display() {
		return format(value);
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement element) {
		if (element.isJsonPrimitive()) set(element.getAsDouble());
	}
}
