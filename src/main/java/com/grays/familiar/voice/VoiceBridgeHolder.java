package com.grays.familiar.voice;

public final class VoiceBridgeHolder {
	private static volatile VoiceBridge bridge = VoiceBridge.NONE;

	private VoiceBridgeHolder() {
	}

	public static VoiceBridge get() {
		return bridge;
	}

	public static void install(VoiceBridge value) {
		bridge = value == null ? VoiceBridge.NONE : value;
	}
}
