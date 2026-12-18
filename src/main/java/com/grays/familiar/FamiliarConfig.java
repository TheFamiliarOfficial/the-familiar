package com.grays.familiar;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

public final class FamiliarConfig {
	public enum WorldModificationLevel { FULL, COSMETIC_ONLY, NONE }

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("familiar.json");

	private static volatile WorldModificationLevel worldModificationLevel = WorldModificationLevel.FULL;
	private static volatile boolean enableLogArgEntries = true;
	private static volatile float eventCooldownMultiplier = 1.0F;

	// Meta-horror layers (all optional)
	private static volatile boolean enableVoiceMimicry = true;
	private static volatile boolean enableSensoryManipulation = true;

	// Pacing / feel (tuned so a fresh world feels tense in 20-30 min)
	private static volatile int minSpawnDelaySeconds = 45;      // after grace, min gap
	private static volatile int maxSpawnDelaySeconds = 180;     // after grace, max gap
	private static volatile int watchUnlockDay = 1;             // day 1 night / day 2 tension
	private static volatile int closeSightingUnlockDay = 3;     // days 0-2: distant fog silhouettes only
	private static volatile int activeStalkDay = 3;             // days 3-5 active stalking
	private static volatile int aggroDay = 6;                   // day 6+ full escalation
	private static volatile float ambientVolume = 0.8F;
	private static volatile float scareVolume = 1.0F;
	private static volatile float whisperVolume = 0.6F;
	private static volatile boolean enableAntiCheese = true;
	private static volatile boolean enableLures = true;
	private static volatile boolean enableBaseMemory = true;

	// Visibility limit. The Familiar keeps the world misted in around this many
	// blocks. 96 is the dense 6-chunk atmospheric default (oppressive horizon, readable silhouettes).
	private static volatile float maxFogDistanceBlocks = 96.0F;

	private FamiliarConfig() {}

	public static void load() {
		try {
			if (Files.notExists(PATH)) {
				save();
				return;
			}
			try (Reader reader = Files.newBufferedReader(PATH)) {
				JsonObject obj = JsonParser.parseReader(reader).getAsJsonObject();
				if (obj.has("worldModificationLevel")) {
					try { worldModificationLevel = WorldModificationLevel.valueOf(obj.get("worldModificationLevel").getAsString().trim().toUpperCase()); }
					catch (Exception ignored) {}
				}
				if (obj.has("enableLogArgEntries")) enableLogArgEntries = obj.get("enableLogArgEntries").getAsBoolean();
				if (obj.has("eventCooldownMultiplier")) eventCooldownMultiplier = clamp(obj.get("eventCooldownMultiplier").getAsFloat(), 0.25F, 5.0F);
				if (obj.has("enableVoiceMimicry")) enableVoiceMimicry = obj.get("enableVoiceMimicry").getAsBoolean();
				if (obj.has("enableSensoryManipulation")) enableSensoryManipulation = obj.get("enableSensoryManipulation").getAsBoolean();
				if (obj.has("minSpawnDelaySeconds")) minSpawnDelaySeconds = clampInt(obj.get("minSpawnDelaySeconds").getAsInt(), 15, 900);
				if (obj.has("maxSpawnDelaySeconds")) maxSpawnDelaySeconds = clampInt(obj.get("maxSpawnDelaySeconds").getAsInt(), 20, 1800);
				if (obj.has("watchUnlockDay")) watchUnlockDay = clampInt(obj.get("watchUnlockDay").getAsInt(), 0, 30);
				if (obj.has("closeSightingUnlockDay")) closeSightingUnlockDay = clampInt(obj.get("closeSightingUnlockDay").getAsInt(), 0, 60);
				if (obj.has("activeStalkDay")) activeStalkDay = clampInt(obj.get("activeStalkDay").getAsInt(), 0, 60);
				if (obj.has("aggroDay")) aggroDay = clampInt(obj.get("aggroDay").getAsInt(), 0, 120);
				if (obj.has("ambientVolume")) ambientVolume = clamp(obj.get("ambientVolume").getAsFloat(), 0.0F, 2.0F);
				if (obj.has("scareVolume")) scareVolume = clamp(obj.get("scareVolume").getAsFloat(), 0.0F, 2.0F);
				if (obj.has("whisperVolume")) whisperVolume = clamp(obj.get("whisperVolume").getAsFloat(), 0.0F, 2.0F);
				if (obj.has("enableAntiCheese")) enableAntiCheese = obj.get("enableAntiCheese").getAsBoolean();
				if (obj.has("enableLures")) enableLures = obj.get("enableLures").getAsBoolean();
				if (obj.has("enableBaseMemory")) enableBaseMemory = obj.get("enableBaseMemory").getAsBoolean();
				if (obj.has("maxFogDistanceBlocks")) {
					float configured = obj.get("maxFogDistanceBlocks").getAsFloat();
					// Migrate old 10/20-block defaults from earlier playtests; explicit custom values are kept.
					if (Math.abs(configured - 10.0F) < 0.01F || Math.abs(configured - 20.0F) < 0.01F) {
						maxFogDistanceBlocks = 96.0F;
					} else {
						maxFogDistanceBlocks = clamp(configured, 24.0F, 160.0F);
					}
				}
			}
			save(); // write any missing keys
		} catch (Exception e) {
			FamiliarMod.LOGGER.warn("Failed to load familiar config, using defaults", e);
		}
	}

	private static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			JsonObject obj = new JsonObject();
			obj.addProperty("_comment", "FAMILIAR config. Timers are seconds unless noted. Lower cooldown multiplier = more frequent events.");
			obj.addProperty("worldModificationLevel", worldModificationLevel.name());
			obj.addProperty("enableLogArgEntries", enableLogArgEntries);
			obj.addProperty("eventCooldownMultiplier", eventCooldownMultiplier);
			obj.addProperty("enableVoiceMimicry", enableVoiceMimicry);
			obj.addProperty("enableSensoryManipulation", enableSensoryManipulation);
			obj.addProperty("minSpawnDelaySeconds", minSpawnDelaySeconds);
			obj.addProperty("maxSpawnDelaySeconds", maxSpawnDelaySeconds);
			obj.addProperty("watchUnlockDay", watchUnlockDay);
			obj.addProperty("closeSightingUnlockDay", closeSightingUnlockDay);
			obj.addProperty("activeStalkDay", activeStalkDay);
			obj.addProperty("aggroDay", aggroDay);
			obj.addProperty("ambientVolume", ambientVolume);
			obj.addProperty("scareVolume", scareVolume);
			obj.addProperty("whisperVolume", whisperVolume);
			obj.addProperty("enableAntiCheese", enableAntiCheese);
			obj.addProperty("enableLures", enableLures);
			obj.addProperty("enableBaseMemory", enableBaseMemory);
			obj.addProperty("maxFogDistanceBlocks", maxFogDistanceBlocks);
			try (Writer writer = Files.newBufferedWriter(PATH)) {
				GSON.toJson(obj, writer);
			}
		} catch (IOException e) {
			FamiliarMod.LOGGER.warn("Failed to save familiar config", e);
		}
	}

	private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
	private static int clampInt(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

	public static WorldModificationLevel worldModificationLevel() { return worldModificationLevel; }
	public static boolean enableLogArgEntries() { return enableLogArgEntries; }
	public static float eventCooldownMultiplier() { return eventCooldownMultiplier; }
	public static boolean canModifyWorld() { return worldModificationLevel == WorldModificationLevel.FULL; }
	public static boolean canPlaceCosmetic() { return worldModificationLevel != WorldModificationLevel.NONE; }

	public static boolean enableVoiceMimicry() { return enableVoiceMimicry; }
	public static boolean enableSensoryManipulation() { return enableSensoryManipulation; }
	public static int minSpawnDelaySeconds() { return minSpawnDelaySeconds; }
	public static int maxSpawnDelaySeconds() { return Math.max(minSpawnDelaySeconds, maxSpawnDelaySeconds); }
	public static int watchUnlockDay() { return watchUnlockDay; }
	public static int closeSightingUnlockDay() { return closeSightingUnlockDay; }
	public static int activeStalkDay() { return activeStalkDay; }
	public static int aggroDay() { return aggroDay; }
	public static float ambientVolume() { return ambientVolume; }
	public static float scareVolume() { return scareVolume; }
	public static float whisperVolume() { return whisperVolume; }
	public static boolean enableAntiCheese() { return enableAntiCheese; }
	public static boolean enableLures() { return enableLures; }
	public static boolean enableBaseMemory() { return enableBaseMemory; }
	public static float maxFogDistanceBlocks() { return maxFogDistanceBlocks; }
}