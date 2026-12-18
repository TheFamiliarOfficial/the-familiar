package com.grays.familiar.voice;

import com.grays.familiar.FamiliarAttachments;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public final class VoicePolicy {
	private VoicePolicy() {
	}

	public static boolean captureAllowed(ServerPlayerEntity player) {
		return FamiliarAttachments.voiceAllowed(player);
	}

	public static void sendNotice(ServerPlayerEntity player) {
		player.sendMessage(Text.literal(
			"FAMILIAR: Voice mimicry is enabled. Microphone audio is held in memory for up to 15 seconds "
				+ "and is never written to disk. Run /familiar voice off to disable it.")
			.formatted(Formatting.GRAY, Formatting.ITALIC), false);
	}
}
