package com.grays.familiar;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/**
 * A single compact message covers every client-side horror beat.
 */
public final class FamiliarNetworking {
	public static final Identifier EFFECT = FamiliarMod.id("effect");
	public static final Identifier CLIENT_EVENT = FamiliarMod.id("client_event");

	public static final byte EVENT_SCREEN_CLOSED = 1;
	public static final byte EVENT_SCREEN_OPENED = 2;
	public static final byte EVENT_TAB_OPENED = 3;

	public static final byte SYNC = 0;
	public static final byte JUMPSCARE = 1;
	public static final byte STATIC = 2;
	public static final byte BLACKOUT = 3;
	public static final byte FLASH = 4;
	public static final byte GLITCH = 6;
	public static final byte WAKE = 7;
	public static final byte LOCAL_SOUND = 8;
	public static final byte SHAKE = 9;
	public static final byte WHISPER = 10;
	public static final byte FOG = 11;
	public static final byte FAKE_WEATHER = 12;
	public static final byte FAKE_CALM = 13;
	public static final byte TAB_GLITCH = 14;
	public static final byte TOOLTIP_GLITCH = 15;
	public static final byte HUNT_TIMER = 16;
	public static final byte CLEAR = 17;
	public static final byte SENSORY = 18;
	public static final byte PERIPHERAL_SMOKE = 19;
	public static final byte PHANTOM_BLOCK = 20;
	public static final byte REFLECTION = 21;
	public static final byte BED_SCARE = 22;
	public static final byte F3_GLITCH = 23;
	public static final byte SETTINGS = 24;

	// Jumpscare variants (sent via JUMPSCARE effect; variant in sound field, ticks in duration)
	public static final int JUMPSCARE_FOG_STRIKE = 0;
	public static final int JUMPSCARE_LUNGE_SNAP = 1;
	/** Variant 2 no longer blacks out the screen: close whisper + breath + twitch only. */
	public static final int JUMPSCARE_PHANTOM_WHISPER = 2;
	/** Legacy name kept so existing tests/tools still compile. */
	public static final int JUMPSCARE_BLACKOUT_WHISPER = JUMPSCARE_PHANTOM_WHISPER;
	public static final int JUMPSCARE_GLITCH_STROBE = 3;

	private FamiliarNetworking() {
	}

	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(CLIENT_EVENT, (server, player, handler, buf, responseSender) -> {
			byte event = buf.readByte();
			server.execute(() -> FamiliarDirector.handleClientEvent(player, event));
		});
	}

	public static void send(ServerPlayerEntity player, byte effect, float intensity, int duration, String sound) {
		if (!ServerPlayNetworking.canSend(player, EFFECT)) {
			return;
		}
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeByte(effect);
		buf.writeFloat(intensity);
		buf.writeVarInt(duration);
		buf.writeString(sound == null ? "" : sound);
		ServerPlayNetworking.send(player, EFFECT, buf);
	}

	public static void sendEffect(ServerPlayerEntity player, byte effect, float intensity, int duration, String sound) {
		if (isBlocked(player, effect)) return;
		send(player, effect, intensity, duration, sound);
	}

	private static boolean isBlocked(ServerPlayerEntity player, byte effect) {
		if (player == null) return false;
		long mask;
		try {
			mask = FamiliarAttachments.get(player).disabledMask();
		} catch (Throwable ignored) {
			return false;
		}
		if (mask == 0L) return false;
		long bit = featureBitForEffect(effect);
		return bit != 0L && (mask & bit) == bit;
	}

	private static long featureBitForEffect(byte effect) {
		return switch (effect) {
			case FOG -> FamiliarFeatures.FOG;
			case JUMPSCARE -> FamiliarFeatures.JUMPSCARES;
			case STATIC, FLASH, GLITCH, BLACKOUT, WAKE -> FamiliarFeatures.STATIC_GLITCH;
			case SHAKE -> FamiliarFeatures.SHAKE;
			case LOCAL_SOUND, WHISPER -> FamiliarFeatures.SOUNDS;
			case PHANTOM_BLOCK -> FamiliarFeatures.PHANTOM_BLOCKS;
			case REFLECTION -> FamiliarFeatures.REFLECTION;
			case BED_SCARE -> FamiliarFeatures.BED_SCARE;
			case F3_GLITCH -> FamiliarFeatures.F3_GLITCH;
			case PERIPHERAL_SMOKE -> FamiliarFeatures.PERIPHERAL;
			case FAKE_WEATHER, FAKE_CALM -> FamiliarFeatures.FAKE_WEATHER;
			case SENSORY -> FamiliarFeatures.SENSORY;
			case TAB_GLITCH -> FamiliarFeatures.TAB_GLITCH;
			case TOOLTIP_GLITCH -> FamiliarFeatures.TOOLTIP_GLITCH;
			case HUNT_TIMER -> FamiliarFeatures.HUNT;
			default -> 0L;
		};
	}

	public static void sync(ServerPlayerEntity player, float dread) {
		send(player, SYNC, dread, 0, "");
	}

	public static void syncSettings(ServerPlayerEntity player, long disabledMask) {
		// duration carries low 31 bits; sound carries high bits as decimal for future-proofing.
		send(player, SETTINGS, 0.0F, (int) (disabledMask & 0x7FFFFFFFL), Long.toString(disabledMask));
	}
}
