package com.grays.familiar.voice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;

public final class FamiliarVoicePlugin implements VoicechatPlugin {
	private static boolean serverSide;

	@Override
	public String getPluginId() {
		return "familiar";
	}

	@Override
	public void initialize(VoicechatApi api) {
		if (api instanceof VoicechatServerApi serverApi) {
			serverSide = true;
			VoiceIntegration.install(serverApi);
		}
	}

	@Override
	public void registerEvents(EventRegistration registration) {
		if (!serverSide) {
			return;
		}
		registration.registerEvent(MicrophonePacketEvent.class, VoiceIntegration::onMicrophonePacket);
	}
}
