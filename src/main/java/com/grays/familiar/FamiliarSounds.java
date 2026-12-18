package com.grays.familiar;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * Every sound the mod can make. The ids are dotted for clean translation keys,
 * while the actual ogg files live in nested folders.
 */
public final class FamiliarSounds {
	private static final Map<String, SoundEvent> BY_KEY = new HashMap<>();

	public static final SoundEvent AMBIENT_DREAD_LOW = register("ambient.dread_low", "ambient/dread_low");
	public static final SoundEvent AMBIENT_DREAD_HIGH = register("ambient.dread_high", "ambient/dread_high");
	public static final SoundEvent AMBIENT_CHASE = register("ambient.chase", "ambient/chase");
	public static final SoundEvent AMBIENT_RADIO = register("ambient.radio", "ambient/radio");
	public static final SoundEvent AMBIENT_BELL = register("ambient.bell", "ambient/bell");

	public static final SoundEvent BODY_HEARTBEAT = register("body.heartbeat", "body/heartbeat");
	public static final SoundEvent BODY_HEARTBEAT_FAST = register("body.heartbeat_fast", "body/heartbeat_fast");
	public static final SoundEvent BODY_BREATH = register("body.breath", "body/breath");
	public static final SoundEvent BODY_BREATH_CLOSE = register("body.breath_close", "body/breath_close");
	public static final SoundEvent BODY_WAKE = register("body.wake", "body/wake");

	public static final SoundEvent FOLEY_KNOCK = register("foley.knock", "foley/knock");
	public static final SoundEvent FOLEY_BONE_CRACK = register("foley.bone_crack", "foley/bone_crack");
	public static final SoundEvent FOLEY_WET_STEP = register("foley.wet_step", "foley/wet_step");
	public static final SoundEvent FOLEY_DOOR_CREAK = register("foley.door_creak", "foley/door_creak");
	public static final SoundEvent FOLEY_STATIC_BURST = register("foley.static_burst", "foley/static_burst");
	public static final SoundEvent FOLEY_GLITCH = register("foley.glitch", "foley/glitch");

	public static final SoundEvent STING_SCREAM = register("sting.scream", "sting/scream");
	public static final SoundEvent STING_HIT = register("sting.hit", "sting/hit");
	public static final SoundEvent STING_JUMPSCARE = register("sting.jumpscare", "sting/jumpscare");

	public static final SoundEvent ENTITY_IDLE = register("entity.idle", "entity/idle");
	public static final SoundEvent ENTITY_HURT = register("entity.hurt", "entity/hurt");
	public static final SoundEvent ENTITY_DEATH = register("entity.death", "entity/death");

	public static final SoundEvent WHISPER_BEHIND_YOU = register("whisper.behind_you", "whisper/behind_you");
	public static final SoundEvent WHISPER_DONT_LOOK = register("whisper.dont_look", "whisper/dont_look");
	public static final SoundEvent WHISPER_I_SEE_YOU = register("whisper.i_see_you", "whisper/i_see_you");
	public static final SoundEvent WHISPER_YOUR_NAME = register("whisper.your_name", "whisper/your_name");
	public static final SoundEvent WHISPER_LET_ME_IN = register("whisper.let_me_in", "whisper/let_me_in");
	public static final SoundEvent WHISPER_HELLO = register("whisper.hello", "whisper/hello");
	public static final SoundEvent WHISPER_IM_SORRY = register("whisper.im_sorry", "whisper/im_sorry");
	public static final SoundEvent WHISPER_LOOK_AT_ME = register("whisper.look_at_me", "whisper/look_at_me");
	public static final SoundEvent WHISPER_WHY_DID_YOU_LEAVE = register("whisper.why_did_you_leave", "whisper/why_did_you_leave");
	public static final SoundEvent WHISPER_SHOULDNT_COME = register("whisper.shouldnt_come", "whisper/shouldnt_come");
	public static final SoundEvent WHISPER_SO_DARK = register("whisper.so_dark", "whisper/so_dark");
	public static final SoundEvent WHISPER_ALREADY_INSIDE = register("whisper.already_inside", "whisper/already_inside");
	public static final SoundEvent WHISPER_DONT_TURN_AROUND = register("whisper.dont_turn_around", "whisper/dont_turn_around");
	public static final SoundEvent WHISPER_I_CAN_HEAR_YOU = register("whisper.i_can_hear_you", "whisper/i_can_hear_you");
	public static final SoundEvent WHISPER_STAY = register("whisper.stay", "whisper/stay");
	public static final SoundEvent WHISPER_WAKE_UP = register("whisper.wake_up", "whisper/wake_up");
	public static final SoundEvent WHISPER_NOT_ALONE = register("whisper.not_alone", "whisper/not_alone");
	public static final SoundEvent WHISPER_CLOSER = register("whisper.closer", "whisper/closer");
	public static final SoundEvent WHISPER_BEHIND_YOU_REV = register("whisper.behind_you_rev", "whisper/behind_you_rev");
	public static final SoundEvent WHISPER_YOUR_NAME_REV = register("whisper.your_name_rev", "whisper/your_name_rev");
	public static final SoundEvent WHISPER_CHORUS = register("whisper.chorus", "whisper/chorus");

	private FamiliarSounds() {
	}

	public static void init() {
		// Class loading is the registration.
	}

	private static SoundEvent register(String key, String path) {
		Identifier id = FamiliarMod.id(path);
		SoundEvent event = Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
		BY_KEY.put(key, event);
		return event;
	}

	/** Look up a sound by its dotted key, for network payloads. */
	public static SoundEvent get(String key) {
		return BY_KEY.get(key);
	}

	/** Every registered FAMILIAR sound id, for stopping only our own audio. */
	public static Collection<Identifier> ids() {
		return BY_KEY.values().stream().map(SoundEvent::getId).toList();
	}
}
