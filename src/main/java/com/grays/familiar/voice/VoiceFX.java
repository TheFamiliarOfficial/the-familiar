package com.grays.familiar.voice;

import java.util.Arrays;
import java.util.Random;

/**
 * Takes a clean snippet of the player's own voice and makes it wrong:
 * slower, lower, reversed, stuttering, and dragging its own echo behind it.
 */
public final class VoiceFX {
	private VoiceFX() {
	}

	public static short[] terrorize(short[] source, Random random) {
		if (source.length < 960) {
			return source;
		}

		// Work from a random two-second window near the end of the capture so
		// repeated mimics never sound identical.
		int window = Math.min(source.length, 960 * 100);
		int start = random.nextInt(Math.max(1, source.length - window + 1));
		short[] input = Arrays.copyOfRange(source, start, start + window);

		if (random.nextFloat() < 0.5F) {
			reverse(input);
		}

		double rate = 0.78 + random.nextDouble() * 0.12;
		int outLength = Math.max(1, (int) (input.length / rate));
		short[] out = new short[outLength];
		for (int i = 0; i < outLength; i++) {
			double position = i * rate;
			int index = (int) position;
			int next = Math.min(index + 1, input.length - 1);
			double fraction = position - index;
			double value = input[index] * (1.0 - fraction) + input[next] * fraction;
			out[i] = clamp(value);
		}

		// A ghost of the same voice, slightly late and slightly quieter.
		int echo = 2400; // 50 ms at 48 kHz
		for (int i = echo; i < out.length; i++) {
			out[i] = clamp(out[i] + out[i - echo] * 0.34);
		}

		// Digital stutter, as if the thing wearing the voice is learning how.
		int stutters = 1 + random.nextInt(2);
		for (int s = 0; s < stutters; s++) {
			int length = 960 * 3 + random.nextInt(960 * 4);
			if (out.length < length * 3) {
				break;
			}
			int at = 960 * 8 + random.nextInt(out.length - length - 960 * 8);
			int repeatStart = Math.max(0, at - length);
			short[] chunk = Arrays.copyOfRange(out, repeatStart, repeatStart + length);
			System.arraycopy(chunk, 0, out, at, Math.min(length, out.length - at));
		}

		return out;
	}

	/** Distant, muffled, slightly broken whisper: used for "behind the wall" playback. */
	public static short[] whisperize(short[] source, Random random) {
		if (source.length < 960) {
			return source;
		}
		int window = Math.min(source.length, 960 * 90);
		int start = random.nextInt(Math.max(1, source.length - window + 1));
		short[] input = Arrays.copyOfRange(source, start, start + window);

		double rate = 0.84 + random.nextDouble() * 0.18;
		int outLength = Math.max(1, (int) (input.length / rate));
		short[] out = new short[outLength];
		double low = 0.0;
		for (int i = 0; i < outLength; i++) {
			double position = i * rate;
			int index = (int) position;
			int next = Math.min(index + 1, input.length - 1);
			double fraction = position - index;
			double value = input[index] * (1.0 - fraction) + input[next] * fraction;
			// low-pass + slight bit crush
			low += (value - low) * 0.18;
			double crushed = Math.round(low / 96.0) * 96.0;
			double warble = 0.92 + Math.sin(i / 180.0) * 0.06;
			out[i] = clamp(crushed * warble * 0.72);
		}

		// faint room echo
		int echo = 1800;
		for (int i = echo; i < out.length; i++) {
			out[i] = clamp(out[i] + out[i - echo] * 0.22);
		}
		return out;
	}

	/**
	 * A shout in the fog: louder, pitch-warped, overdriven and dragging a long
	 * room echo behind it. Still the player's own captured audio, never text.
	 */
	public static short[] shout(short[] source, Random random) {
		if (source.length < 960) {
			return source;
		}
		int window = Math.min(source.length, 960 * 110);
		int start = random.nextInt(Math.max(1, source.length - window + 1));
		short[] input = Arrays.copyOfRange(source, start, start + window);

		double rate = 0.74 + random.nextDouble() * 0.34;
		int outLength = Math.max(1, (int) (input.length / rate));
		short[] out = new short[outLength];
		for (int i = 0; i < outLength; i++) {
			double position = i * rate;
			int index = (int) position;
			int next = Math.min(index + 1, input.length - 1);
			double fraction = position - index;
			double value = input[index] * (1.0 - fraction) + input[next] * fraction;
			// Drive it hard, then soft-clip so it distorts instead of just clipping.
			double driven = Math.tanh((value * 1.95) / 16384.0) * 16384.0;
			out[i] = clamp(driven);
		}

		// Long, uneven room reverb.
		int[] taps = {1800, 3300, 5200, 7600};
		double[] gains = {0.46, 0.32, 0.22, 0.13};
		for (int tap = 0; tap < taps.length; tap++) {
			int echo = taps[tap];
			for (int i = echo; i < out.length; i++) {
				out[i] = clamp(out[i] + out[i - echo] * gains[tap]);
			}
		}
		return out;
	}

	private static short clamp(double value) {
		if (value > Short.MAX_VALUE) {
			return Short.MAX_VALUE;
		}
		if (value < Short.MIN_VALUE) {
			return Short.MIN_VALUE;
		}
		return (short) value;
	}

	private static void reverse(short[] data) {
		for (int i = 0, j = data.length - 1; i < j; i++, j--) {
			short tmp = data[i];
			data[i] = data[j];
			data[j] = tmp;
		}
	}
}
