package com.grays.familiar;

import java.util.Locale;

/**
 * Per-player feature toggles. Stored as a bitmask in {@link FamiliarAttachments.DreadState}.
 * A set bit means the feature is DISABLED for that player (local-only preference).
 */
public final class FamiliarFeatures {
	public static final long FOG            = 1L << 0;
	public static final long JUMPSCARES     = 1L << 1;
	public static final long STATIC_GLITCH  = 1L << 2;
	public static final long SHAKE          = 1L << 3;
	public static final long SOUNDS         = 1L << 4;  // local/whisper sounds sent as effects
	public static final long PHANTOM_BLOCKS = 1L << 5;
	public static final long REFLECTION    = 1L << 6;
	public static final long BED_SCARE      = 1L << 7;
	public static final long F3_GLITCH      = 1L << 8;
	public static final long PERIPHERAL     = 1L << 9;  // edge smoke / peripheral sightings cue
	public static final long FAKE_WEATHER   = 1L << 10;
	public static final long SENSORY        = 1L << 11; // pre-encounter desat/fog/silence
	public static final long TAB_GLITCH     = 1L << 12;
	public static final long TOOLTIP_GLITCH = 1L << 13;
	public static final long HUNT           = 1L << 14; // active hunt entity escalation
	public static final long GASLIGHT       = 1L << 15; // doors/trapdoors/gates/sign edits
	public static final long TORCH_SABOTAGE = 1L << 16;
	public static final long MIMIC_BUILDS   = 1L << 17; // mimic architecture/fake base/evidence/collision blocks
	public static final long FOOTSTEPS      = 1L << 18; // footstep node sequences / proximity footsteps
	public static final long SKINWALKER_LURE= 1L << 19; // SVC/voice lure integration
	public static final long ALL            = (1L << 20) - 1L;

	private FamiliarFeatures() {}

	public record Feature(String id, String label, long bit, String description) {}

	public static final Feature[] VALUES = new Feature[] {
		new Feature("fog", "Fog", FOG, "Dense dread fog and fog pulses"),
		new Feature("jumpscares", "Jumpscares", JUMPSCARES, "Jumpscare visuals/stings"),
		new Feature("static", "Static/Glitch", STATIC_GLITCH, "Static, glitch, flash and blackout visuals"),
		new Feature("shake", "Screen shake", SHAKE, "Camera/screen shake"),
		new Feature("sounds", "Sounds/Whispers", SOUNDS, "Local horror sounds and whispers"),
		new Feature("phantom_blocks", "Phantom blocks", PHANTOM_BLOCKS, "Fake client-side blocks"),
		new Feature("reflection", "Reflection", REFLECTION, "Mirror/reflection silhouette"),
		new Feature("bed_scare", "Bed scare", BED_SCARE, "Fake sleep/bed scare"),
		new Feature("f3_glitch", "F3 glitch", F3_GLITCH, "Fake debug-text glitch"),
		new Feature("peripheral", "Peripheral", PERIPHERAL, "Peripheral smoke/sight cues"),
		new Feature("fake_weather", "Fake weather", FAKE_WEATHER, "Fake rain/weather cues"),
		new Feature("sensory", "Sensory dread", SENSORY, "Pre-encounter sensory dread/silence"),
		new Feature("tab_glitch", "Tab glitch", TAB_GLITCH, "Player-list/tab glitch"),
		new Feature("tooltip_glitch", "Tooltip glitch", TOOLTIP_GLITCH, "Tooltip/item-name glitch"),
		new Feature("hunt", "Hunts", HUNT, "Active hunt/spider-chase escalation"),
		new Feature("gaslight", "Gaslighting", GASLIGHT, "Doors/trapdoors/gates/sign edits"),
		new Feature("torch_sabotage", "Torch sabotage", TORCH_SABOTAGE, "Torches/lanterns being broken or extinguished"),
		new Feature("mimic_builds", "Mimic builds", MIMIC_BUILDS, "Fake builds, evidence blocks, mimic architecture"),
		new Feature("footsteps", "Footsteps", FOOTSTEPS, "Footstep/proximity stalking sounds"),
		new Feature("skinwalker_lure", "Skinwalker lure", SKINWALKER_LURE, "Voice-chat (SVC) lure/skinwalker bait")
	};

	public static Feature byId(String id) {
		if (id == null) return null;
		String n = id.toLowerCase(Locale.ROOT).trim();
		for (Feature f : VALUES) if (f.id.equals(n)) return f;
		// friendly aliases
		return switch (n) {
			case "jumpscare", "scares", "no_jumpscares" -> byId("jumpscares");
			case "nofog", "ignore_fog", "ignorefog" -> byId("fog");
			case "glitch", "static_glitch" -> byId("static");
			case "phantom", "phantom_block" -> byId("phantom_blocks");
			case "f3" -> byId("f3_glitch");
			case "tab" -> byId("tab_glitch");
			case "tooltip" -> byId("tooltip_glitch");
			case "weather" -> byId("fake_weather");
			case "sound", "whispers", "whisper" -> byId("sounds");
			case "bed" -> byId("bed_scare");
			case "torches", "torch" -> byId("torch_sabotage");
			case "builds", "fake_base", "fakebuilds", "evidence" -> byId("mimic_builds");
			case "footstep" -> byId("footsteps");
			case "skinwalker", "svc_lure", "lure" -> byId("skinwalker_lure");
			case "gaslighting" -> byId("gaslight");
			case "all", "everything" -> new Feature("all", "All", ALL, "All features");
			default -> null;
		};
	}

	public static boolean isDisabled(long mask, long bit) {
		return (mask & bit) == bit;
	}

	public static long set(long mask, long bit, boolean disabled) {
		return disabled ? (mask | bit) : (mask & ~bit);
	}

	public static String summary(long mask) {
		if (mask == 0L) return "none (all features enabled)";
		if ((mask & ALL) == ALL) return "all disabled";
		StringBuilder sb = new StringBuilder();
		for (Feature f : VALUES) {
			if (isDisabled(mask, f.bit)) {
				if (sb.length() > 0) sb.append(", ");
				sb.append(f.id);
			}
		}
		return sb.length() == 0 ? "none" : sb.toString();
	}
}
