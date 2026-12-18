package com.grays.familiar.voice;

import java.util.Arrays;
import java.util.UUID;

import com.grays.familiar.FamiliarMod;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.AudioPlayer;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Only loaded when Simple Voice Chat is present. Everything SVC-specific lives
 * behind this class.
 */
public final class VoiceIntegration {
	private static volatile VoicechatServerApi api;
	private static final VoiceBridge BRIDGE = new VoiceBridge() {
		@Override
		public boolean hasVoice(UUID player) {
			return VoiceVault.hasVoice(player);
		}

		@Override
		public boolean playMimic(ServerPlayerEntity target, double x, double y, double z) {
			return VoiceIntegration.play(target, x, y, z);
		}

		@Override
		public boolean playWhisper(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
			return VoiceIntegration.playWhisper(source, listener, x, y, z);
		}

		@Override
		public boolean playOld(ServerPlayerEntity target, double x, double y, double z, int ageFrames, float distance, float volume) {
			return VoiceIntegration.playOld(target, x, y, z, ageFrames, distance, volume);
		}

		@Override
		public boolean playShout(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
			return VoiceIntegration.playShout(source, listener, x, y, z);
		}

		@Override
		public void clear(UUID player) {
			VoiceVault.clear(player);
		}
	};

	private VoiceIntegration() {
	}

	public static void install(VoicechatServerApi serverApi) {
		api = serverApi;
		VoiceVault.setApi(serverApi);
		VoiceBridgeHolder.install(BRIDGE);
		FamiliarMod.LOGGER.info("Simple Voice Chat detected: voice mimicry armed.");
	}

	public static void onMicrophonePacket(MicrophonePacketEvent event) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) {
			return;
		}
		VoicechatConnection connection = event.getSenderConnection();
		if (connection == null || connection.getPlayer() == null) {
			return;
		}
		Object raw = connection.getPlayer().getPlayer();
		if (!(raw instanceof ServerPlayerEntity player)) {
			return;
		}
		if (!VoicePolicy.captureAllowed(player)) {
			VoiceVault.clear(player.getUuid());
			return;
		}
		VoiceVault.capture(player.getUuid(), event.getPacket().getOpusEncodedData());
	}

	public static boolean playOld(ServerPlayerEntity target, double x, double y, double z, int ageFrames, float distance, float volume) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) return false;
		short[] source = VoiceVault.snapshotOld(target.getUuid(), ageFrames, 70);
		if (source.length < 960 * 20) return false;
		short[] processed = VoiceFX.whisperize(source, new java.util.Random(target.getRandom().nextLong()));
		for (int i = 0; i < processed.length; i++) processed[i] = (short) (processed[i] * volume);
		int frames = (processed.length + 959) / 960;
		short[] padded = Arrays.copyOf(processed, frames * 960);
		return playPcm(target, x, y, z, distance, padded);
	}

	/** Play a recent snippet of the source player's real mic audio near a listener (positional). */
	public static boolean playWhisper(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) return false;
		short[] pcm = VoiceVault.snapshot(source.getUuid(), 180); // ~3.6s
		if (pcm.length < 960 * 40) return false;
		short[] processed = VoiceFX.whisperize(pcm, new java.util.Random(listener.getRandom().nextLong()));
		int frames = (processed.length + 959) / 960;
		short[] padded = Arrays.copyOf(processed, frames * 960);
		return playPcm(listener, x, y, z, 18.0F, padded);
	}

	/** Play a loud, distorted shout from the source player's captured voice at a distance. */
	public static boolean playShout(ServerPlayerEntity source, ServerPlayerEntity listener, double x, double y, double z) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) return false;
		short[] pcm = VoiceVault.snapshot(source.getUuid(), 220); // ~4.4s
		if (pcm.length < 960 * 60) return false;
		short[] processed = VoiceFX.shout(pcm, new java.util.Random(listener.getRandom().nextLong()));
		int frames = (processed.length + 959) / 960;
		short[] padded = Arrays.copyOf(processed, frames * 960);
		return playPcm(listener, x, y, z, 30.0F, padded);
	}

	private static boolean play(ServerPlayerEntity target, double x, double y, double z) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) {
			return false;
		}
		short[] source = VoiceVault.snapshot(target.getUuid(), 190);
		if (source.length < 960 * 24) {
			return false;
		}
		short[] processed = VoiceFX.terrorize(source, new java.util.Random(target.getRandom().nextLong()));
		int frames = (processed.length + 959) / 960;
		short[] padded = Arrays.copyOf(processed, frames * 960);
		return playPcm(target, x, y, z, 48.0F, padded);
	}

	private static boolean playPcm(ServerPlayerEntity target, double x, double y, double z, float distance, short[] padded) {
		VoicechatServerApi serverApi = api;
		if (serverApi == null) return false;

		LocationalAudioChannel channel = serverApi.createLocationalAudioChannel(
			UUID.randomUUID(),
			serverApi.fromServerLevel(target.getServerWorld()),
			serverApi.createPosition(x, y, z)
		);
		if (channel == null) {
			return false;
		}
		channel.setDistance(distance);
		channel.setCategory("voice");

		OpusEncoder encoder = serverApi.createEncoder();
		AudioPlayer player = serverApi.createAudioPlayer(channel, encoder, padded);
		if (player == null) {
			encoder.close();
			return false;
		}
		player.setOnStopped(() -> {
			try {
				encoder.close();
			} catch (RuntimeException ignored) {
			}
		});
		player.startPlaying();
		return true;
	}
}
