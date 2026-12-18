package com.grays.familiar.voice;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;

/**
 * Short-lived, in-memory ring buffer of each player's microphone audio.
 * Nothing here is ever written to disk.
 */
public final class VoiceVault {
	private static final int MAX_FRAMES = 1000; // 20 seconds at 20 ms per Opus frame (hard cap)
	private static final Map<UUID, Track> TRACKS = new ConcurrentHashMap<>();
	private static volatile VoicechatServerApi api;

	private VoiceVault() {
	}

	public static void setApi(VoicechatServerApi serverApi) {
		api = serverApi;
	}

	public static void capture(UUID player, byte[] opus) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null || opus == null || opus.length == 0) {
			return;
		}
		Track track = TRACKS.computeIfAbsent(player, id -> new Track(serverApi.createDecoder()));
		track.push(opus);
	}

	/** Concatenated PCM from the last {@code maxFrames} Opus frames, or an empty array. */
	public static short[] snapshot(UUID player, int maxFrames) {
		Track track = TRACKS.get(player);
		return track == null ? new short[0] : track.snapshot(maxFrames);
	}

	/** Grab an older 1s snippet from rolling history, for bleed-through/echo. */
	public static short[] snapshotOld(UUID player, int ageFrames, int lengthFrames) {
		Track track = TRACKS.get(player);
		return track == null ? new short[0] : track.snapshotRange(ageFrames, lengthFrames);
	}

	public static boolean hasVoice(UUID player) {
		return snapshot(player, 60).length >= 960 * 20;
	}

	public static void clear(UUID player) {
		Track track = TRACKS.remove(player);
		if (track != null) {
			track.close();
		}
	}

	public static void clearAll() {
		TRACKS.values().forEach(Track::close);
		TRACKS.clear();
	}

	private static final class Track {
		private final OpusDecoder decoder;
		private final short[][] frames = new short[MAX_FRAMES][];
		private int head;
		private int size;

		private Track(OpusDecoder decoder) {
			this.decoder = decoder;
		}

		private synchronized void push(byte[] opus) {
			short[] pcm;
			try {
				pcm = this.decoder.decode(opus);
			} catch (RuntimeException exception) {
				return;
			}
			if (pcm == null || pcm.length == 0) {
				return;
			}
			this.frames[this.head] = pcm;
			this.head = (this.head + 1) % MAX_FRAMES;
			if (this.size < MAX_FRAMES) {
				this.size++;
			}
		}

		private synchronized short[] snapshot(int maxFrames) {
			int count = Math.min(this.size, Math.max(0, maxFrames));
			if (count <= 0) {
				return new short[0];
			}
			int total = 0;
			int first = (this.head - count + MAX_FRAMES) % MAX_FRAMES;
			for (int i = 0; i < count; i++) {
				total += this.frames[(first + i) % MAX_FRAMES].length;
			}
			short[] out = new short[total];
			int offset = 0;
			for (int i = 0; i < count; i++) {
				short[] frame = this.frames[(first + i) % MAX_FRAMES];
				System.arraycopy(frame, 0, out, offset, frame.length);
				offset += frame.length;
			}
			return out;
		}

		private synchronized short[] snapshotRange(int ageFrames, int lengthFrames) {
			int endFromHead = Math.max(0, ageFrames);
			int count = Math.max(0, Math.min(lengthFrames, this.size - endFromHead));
			if (count <= 0) return new short[0];
			int first = (this.head - endFromHead - count + MAX_FRAMES * 4) % MAX_FRAMES;
			int total = 0;
			for (int i = 0; i < count; i++) {
				short[] frame = this.frames[(first + i) % MAX_FRAMES];
				if (frame != null) total += frame.length;
			}
			short[] out = new short[total];
			int offset = 0;
			for (int i = 0; i < count; i++) {
				short[] frame = this.frames[(first + i) % MAX_FRAMES];
				if (frame == null) continue;
				System.arraycopy(frame, 0, out, offset, frame.length);
				offset += frame.length;
			}
			return out;
		}

		private synchronized void close() {
			try {
				this.decoder.close();
			} catch (RuntimeException ignored) {
			}
		}
	}
}
