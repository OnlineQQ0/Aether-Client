package dev.aether.util;

import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * "Juicy" hits: the game's own hit sounds, reshaped as they load. The piercing top is shelved down, the low
 * thump and the low mids get a little more weight, a few early reflections give a small room, and a soft clip
 * evens the level. Only 16-bit PCM is touched; anything else passes through unchanged.
 */
public final class HitSoundShaper {
	/** 0 = untouched, 1 = the full treatment. Set by the Juicy Hits module. */
	public static volatile float strength;

	private HitSoundShaper() {
	}

	public static boolean wants(String path) {
		return strength > 0 && (path.startsWith("sounds/entity/player/attack/") || path.startsWith("sounds/damage/hit"));
	}

	public static ByteBuffer process(ByteBuffer pcm, AudioFormat format) {
		if (format.getSampleSizeInBits() != 16 || format.getEncoding() != AudioFormat.Encoding.PCM_SIGNED) return pcm;
		float amount = Math.max(0, Math.min(1, strength));
		int channels = Math.max(1, format.getChannels());
		float rate = format.getSampleRate();
		ByteOrder order = format.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
		ByteBuffer in = pcm.duplicate().order(order);
		in.rewind();
		int frames = in.remaining() / 2 / channels;
		double[][] x = new double[channels][frames];
		for (int i = 0; i < frames; i++) for (int c = 0; c < channels; c++) x[c][i] = in.getShort() / 32768.0;

		double peakIn = 0;
		for (double[] ch : x) for (double v : ch) peakIn = Math.max(peakIn, Math.abs(v));
		for (int c = 0; c < channels; c++) {
			double[] dry = x[c];
			double[] y = Biquad.highShelf(rate, 4500, -5 * amount).run(dry);
			y = Biquad.peak(rate, 140, 5 * amount, 0.8).run(y);
			y = Biquad.peak(rate, 700, 2 * amount, 1.0).run(y);
			// a small room: four early reflections
			double[] wet = y.clone();
			int[] ms = {11, 19, 31, 47};
			double[] gains = {0.5, 0.35, 0.22, 0.12};
			for (int k = 0; k < ms.length; k++) {
				int d = (int) (rate * ms[k] / 1000);
				for (int i = d; i < frames; i++) wet[i] += y[i - d] * gains[k] * 0.18 * amount;
			}
			x[c] = wet;
		}
		// soft clip, then bring the peak back near the original's (a touch louder, never clipping)
		double k = 1.2, norm = Math.tanh(k), peakOut = 0;
		for (double[] ch : x) {
			for (int i = 0; i < frames; i++) {
				ch[i] = Math.tanh(ch[i] * k) / norm;
				peakOut = Math.max(peakOut, Math.abs(ch[i]));
			}
		}
		double gain = peakOut > 0 ? Math.min(0.95, Math.max(peakIn, 0.5) * 1.05) / peakOut : 1;
		ByteBuffer out = BufferUtils.createByteBuffer(frames * channels * 2).order(order);
		for (int i = 0; i < frames; i++) {
			for (int c = 0; c < channels; c++) {
				out.putShort((short) Math.round(Math.max(-1, Math.min(1, x[c][i] * gain)) * 32767));
			}
		}
		out.flip();
		return out;
	}

	/** RBJ biquad filters. */
	private record Biquad(double b0, double b1, double b2, double a1, double a2) {
		static Biquad of(double b0, double b1, double b2, double a0, double a1, double a2) {
			return new Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0);
		}

		static Biquad highShelf(double rate, double freq, double gainDb) {
			double a = Math.pow(10, gainDb / 40), w = 2 * Math.PI * freq / rate, cw = Math.cos(w), alpha = Math.sin(w) / 2 * Math.sqrt(2), sa = Math.sqrt(a);
			return of(a * ((a + 1) + (a - 1) * cw + 2 * sa * alpha), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - 2 * sa * alpha),
					(a + 1) - (a - 1) * cw + 2 * sa * alpha, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - 2 * sa * alpha);
		}

		static Biquad peak(double rate, double freq, double gainDb, double q) {
			double a = Math.pow(10, gainDb / 40), w = 2 * Math.PI * freq / rate, alpha = Math.sin(w) / (2 * q), cw = Math.cos(w);
			return of(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a);
		}

		double[] run(double[] x) {
			double[] y = new double[x.length];
			double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
			for (int i = 0; i < x.length; i++) {
				double v = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
				x2 = x1;
				x1 = x[i];
				y2 = y1;
				y1 = v;
				y[i] = v;
			}
			return y;
		}
	}
}
