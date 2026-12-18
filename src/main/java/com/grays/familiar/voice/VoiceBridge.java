package com.grays.familiar.voice;

import java.util.UUID;

import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Deliberately free of any Simple Voice Chat types so the rest of the mod can
 * call into it even when SVC is not installed.
 */
public interface VoiceBridge {
	boolean hasVoice(UUID player);

	boolean playMimic(ServerPlayerEntity target, double x, double y, double z);

	default boolean playWhisper(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
		return false;
	}

	default boolean playOld(ServerPlayerEntity target, double x, double y, double z, int ageFrames, float distance, float volume) {
		return false;
	}

	/** A loud, pitch-warped, reverberant shout at 12-25 blocks. */
	default boolean playShout(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
		return false;
	}

	void clear(UUID player);

	VoiceBridge NONE = new VoiceBridge() {
		@Override
		public boolean hasVoice(UUID player) {
			return false;
		}

		@Override
		public boolean playMimic(ServerPlayerEntity target, double x, double y, double z) {
			return false;
		}

		@Override
		public void clear(UUID player) {
		}
	};
}
