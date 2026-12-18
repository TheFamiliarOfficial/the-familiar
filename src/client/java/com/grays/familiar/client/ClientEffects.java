package com.grays.familiar.client;

import com.grays.familiar.FamiliarConfig;
import com.grays.familiar.FamiliarFeatures;
import com.grays.familiar.FamiliarMod;
import com.grays.familiar.FamiliarNetworking;
import com.grays.familiar.FamiliarSounds;
import com.grays.familiar.entity.FamiliarEntity;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

/**
 * Client-side horror beats: dread vignette, static, blackouts, glitches and whispers.
 */
public final class ClientEffects {
	private static final Identifier VIGNETTE = FamiliarMod.id("textures/gui/vignette.png");
	private static final Identifier STATIC = FamiliarMod.id("textures/gui/static.png");

	private static final Random RANDOM = Random.create();

	private static float dread;
	private static float dreadTarget;
	private static int ticks;
	private static long disabledMask;

	private static int jumpscareTicks;
	private static int jumpscareDuration;
	private static float jumpscarePower;
	private static int jumpscareVariant;

	private static int staticTicks;
	private static int staticDuration;
	private static float staticPower;

	private static int blackoutTicks;
	private static int blackoutDuration;
	private static float blackoutPower;

	private static int flashTicks;
	private static int flashDuration;
	private static float flashPower;

	private static int glitchTicks;
	private static int glitchDuration;
	private static float glitchPower;

	private static int wakeTicks;
	private static int wakeDuration;

	private static int shakeTicks;
	private static int shakeDuration;
	private static float shakePower;

	private static int fogTicks;
	private static int fogDuration;
	private static float fogPower;

	private static int fakeWeatherTicks;
	private static int fakeWeatherDuration;
	private static float fakeWeatherPower;
	private static String fakeWeatherKind = "";

	private static int fakeCalmTicks;
	private static int tabGlitchTicks;
	private static int tabGlitchDuration;
	private static int tooltipGlitchTicks;
	private static int tooltipGlitchDuration;
	private static int huntTimerTicks;

	// v1.5.0 psychological feature pack
	private static int bedScareTicks;
	private static int bedScareDuration;
	private static int reflectionTicks;
	private static int reflectionDuration;
	private static int f3GlitchTicks;
	private static int f3GlitchDuration;
	private static final java.util.List<PhantomBlock> PHANTOM_BLOCKS = new java.util.ArrayList<>();
	private static final class PhantomBlock {
		final net.minecraft.util.math.BlockPos pos;
		final net.minecraft.util.math.BlockPos pos2; // optional second block (doorway)
		final int kind; // 0 torch, 1 cobble doorway, 2 lantern
		final net.minecraft.block.BlockState original;
		final net.minecraft.block.BlockState original2;
		int ticks;
		final int maxTicks;
		PhantomBlock(net.minecraft.util.math.BlockPos pos, net.minecraft.util.math.BlockPos pos2, int kind,
			net.minecraft.block.BlockState original, net.minecraft.block.BlockState original2, int ticks) {
			this.pos = pos; this.pos2 = pos2; this.kind = kind; this.original = original; this.original2 = original2; this.ticks = ticks; this.maxTicks = ticks;
		}
	}
	private static float reflectionYaw;
	// Sensory manipulation (subtle)
	private static int sensoryTicks;
	private static int sensoryDuration;
	private static float sensoryPower;
	private static int silenceTicks;

	// Peripheral hallucination
	private static int peripheralTicks;
	private static int peripheralDuration;
	private static float peripheralYaw;
	private static float peripheralPitch;

	// Heartbeat proximity/sight gating
	private static int familiarSightedTicks;
	private static double familiarNearbyDistSq = Double.MAX_VALUE;

	private ClientEffects() {
	}

	public static void tick(MinecraftClient client) {
		// Never advance horror timers, heartbeat pulses or static while the game is paused.
		if (client == null || client.isPaused() || client.world == null) {
			return;
		}
		ticks++;
		dread += (dreadTarget - dread) * 0.055F;
		if (Math.abs(dreadTarget - dread) < 0.02F) {
			dread = dreadTarget;
		}
		if (jumpscareTicks > 0) jumpscareTicks--;
		if (staticTicks > 0) staticTicks--;
		if (blackoutTicks > 0) blackoutTicks--;
		if (flashTicks > 0) flashTicks--;
		if (glitchTicks > 0) glitchTicks--;
		if (wakeTicks > 0) wakeTicks--;
		if (shakeTicks > 0) shakeTicks--;
		if (bedScareTicks > 0) {
			bedScareTicks--;
		}
		if (reflectionTicks > 0) reflectionTicks--;
		if (f3GlitchTicks > 0) f3GlitchTicks--;
		if (fogTicks > 0) fogTicks--;
		if (fakeWeatherTicks > 0) fakeWeatherTicks--;
		if (fakeCalmTicks > 0) fakeCalmTicks--;
		if (tabGlitchTicks > 0) tabGlitchTicks--;
		if (tooltipGlitchTicks > 0) tooltipGlitchTicks--;
		if (huntTimerTicks > 0) huntTimerTicks--;
		if (sensoryTicks > 0) sensoryTicks--;
		if (silenceTicks > 0) silenceTicks--;
		if (peripheralTicks > 0) peripheralTicks--;
		if (familiarSightedTicks > 0) familiarSightedTicks--;
		updateFamiliarPresence();

		// Peripheral hallucination: a still figure at edge of FOV; vanishes when looked near (15 degrees).
		if (peripheralTicks > 0) {
			if (client.player != null) {
				float dy = MathHelper.wrapDegrees(peripheralYaw - client.player.getYaw());
				float dp = peripheralPitch - client.player.getPitch();
				double ang = Math.sqrt(dy * dy + dp * dp);
				if (ang < 15.0) {
					peripheralTicks = 0; // poof (despawns the instant you almost look at it)
				}
			}
		}

		tickPhantomBlocks();

		// Dead-silence moment before an encounter: mute ambient/music/cave ambience.
		if (silenceTicks > 0) {
			if (client.getSoundManager() != null) {
				client.getSoundManager().stopSounds(null, net.minecraft.sound.SoundCategory.AMBIENT);
				client.getSoundManager().stopSounds(null, net.minecraft.sound.SoundCategory.MUSIC);
			}
		}

		if (fakeCalmTicks <= 0 && dread > 24.0F && shouldPlayHeartbeat() && ticks % heartbeatInterval() == 0) {
			boolean fast = dread > 62.0F || familiarNearbyDistSq < 10.0D * 10.0D;
			float volume = 0.22F + dread / 190.0F;
			play(fast ? "body.heartbeat_fast" : "body.heartbeat", volume, 0.82F + RANDOM.nextFloat() * 0.1F);
		}

		if (ticks % 90 == 0) {
			breathNearby();
		}

		// Inventory-open breathing: when a container/inventory screen is open the
		// world is quiet and the player is still. Something breathes nearby.
		MinecraftClient breathingClient = MinecraftClient.getInstance();
		if (breathingClient.currentScreen != null && dread > 12.0F && silenceTicks <= 0
			&& !isFakeCalm() && ticks % 150 == 0 && RANDOM.nextInt(3) == 0) {
			float volume = MathHelper.clamp(0.12F + dread / 420.0F, 0.12F, 0.32F);
			play("body.breath_close", volume, 0.76F + RANDOM.nextFloat() * 0.06F);
		}
	}

	private static int heartbeatInterval() {
		// Scale tempo by dread and proximity (closer/recently sighted = faster).
		int base;
		if (dread > 80.0F) base = 32;
		else if (dread > 60.0F) base = 48;
		else if (dread > 35.0F) base = 68;
		else base = 90;
		if (familiarSightedTicks > 0) base -= 10;
		if (familiarNearbyDistSq < 8.0D * 8.0D) base -= 14;
		else if (familiarNearbyDistSq < 16.0D * 16.0D) base -= 8;
		else if (familiarNearbyDistSq < 24.0D * 24.0D) base -= 4;
		return Math.max(18, base);
	}

	private static boolean shouldPlayHeartbeat() {
		// Only when a Familiar is actually nearby or was recently sighted.
		return familiarSightedTicks > 0 || familiarNearbyDistSq <= 24.0D * 24.0D;
	}

	private static void updateFamiliarPresence() {
		MinecraftClient client = MinecraftClient.getInstance();
		familiarNearbyDistSq = Double.MAX_VALUE;
		if (client.world == null || client.player == null) return;
		Box box = client.player.getBoundingBox().expand(28.0D);
		for (FamiliarEntity entity : client.world.getEntitiesByClass(FamiliarEntity.class, box, e -> e.isAlive() && !e.isRemoved())) {
			double d = entity.squaredDistanceTo(client.player);
			if (d < familiarNearbyDistSq) familiarNearbyDistSq = d;
			if (d <= 24.0D * 24.0D && isEntitySighted(client, entity)) {
				familiarSightedTicks = 20 * 8; // recently sighted
			}
		}
	}

	private static boolean isEntitySighted(MinecraftClient client, FamiliarEntity entity) {
		if (client.player == null) return false;
		Vec3d from = client.player.getEyePos();
		Vec3d to = entity.getBoundingBox().getCenter();
		Vec3d delta = to.subtract(from);
		double len = delta.length();
		if (len < 0.001D) return true;
		double dot = client.player.getRotationVec(1.0F).dotProduct(delta.multiply(1.0D / len));
		if (dot < Math.cos(Math.toRadians(35.0D))) return false;
		return client.player.canSee(entity);
	}

	private static void breathNearby() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null) {
			return;
		}
		FamiliarEntity closest = null;
		double best = 18.0 * 18.0;
		for (FamiliarEntity entity : client.world.getEntitiesByClass(FamiliarEntity.class,
			client.player.getBoundingBox().expand(18.0), e -> true)) {
			double distance = entity.squaredDistanceTo(client.player);
			if (distance < best) {
				best = distance;
				closest = entity;
			}
		}
		if (closest == null) {
			return;
		}
		if (closest.isHunting()) {
			float volume = MathHelper.clamp(0.9F - (float) Math.sqrt(best) / 22.0F, 0.25F, 0.9F);
			play("ambient.chase", volume, 0.75F);
			return;
		}
		net.minecraft.util.math.Vec3d toEntity = closest.getPos().subtract(client.player.getPos()).normalize();
		float look = (float) client.player.getRotationVec(1.0F).dotProduct(toEntity);
		if (look < -0.15F) {
			play("body.breath_close", 0.55F, 0.8F);
		}
	}

	public static boolean isDisabled(long bit) {
		return (disabledMask & bit) == bit;
	}

	/** Alias used by mixins/checks; same semantics as isDisabled. */
	public static boolean isFeatureIgnored(long bit) {
		return isDisabled(bit);
	}

	public static void handle(byte effect, float raw, int durationIn, String sound) {
		float intensity = MathHelper.clamp(raw, 0.0F, 1.0F);
		int duration = Math.max(1, durationIn);
		switch (effect) {
			case FamiliarNetworking.SYNC -> dreadTarget = MathHelper.clamp(raw, 0.0F, 100.0F);
			case FamiliarNetworking.SETTINGS -> {
				try {
					disabledMask = sound == null || sound.isEmpty() ? (long) durationIn : Long.parseLong(sound);
				} catch (Throwable ignored) {
					disabledMask = (long) durationIn;
				}
			}
			case FamiliarNetworking.JUMPSCARE -> {
				jumpscareVariant = parseVariant(sound);
				jumpscareTicks = duration;
				jumpscareDuration = duration;
				jumpscarePower = intensity;
				shakeTicks = Math.max(shakeTicks, jumpscareVariant == FamiliarNetworking.JUMPSCARE_LUNGE_SNAP ? 14 : 8);
				shakeDuration = Math.max(shakeDuration, jumpscareVariant == FamiliarNetworking.JUMPSCARE_LUNGE_SNAP ? 14 : 8);
				shakePower = Math.max(shakePower, jumpscareVariant == FamiliarNetworking.JUMPSCARE_LUNGE_SNAP ? Math.max(0.9F, intensity) : intensity);
				if (jumpscareVariant == FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER) {
					// No blackout: just a close, distorted whisper, heavy breath and a small twitch.
					staticTicks = Math.max(staticTicks, Math.min(duration, 16));
					staticDuration = Math.max(staticDuration, Math.min(duration, 16));
					staticPower = Math.max(staticPower, 0.22F);
					shakeTicks = Math.max(shakeTicks, 7);
					shakeDuration = Math.max(shakeDuration, 7);
					shakePower = Math.max(shakePower, 0.35F * intensity);
					play("whisper.behind_you_rev", Math.min(1.0F, intensity), 0.62F);
					play("body.breath_close", 0.95F, 0.68F);
					play("body.heartbeat_fast", 0.55F, 0.72F);
				} else if (jumpscareVariant == FamiliarNetworking.JUMPSCARE_GLITCH_STROBE) {
					staticTicks = Math.max(staticTicks, duration);
					staticDuration = Math.max(staticDuration, duration);
					staticPower = Math.max(staticPower, 1.0F);
					glitchTicks = Math.max(glitchTicks, duration);
					glitchDuration = Math.max(glitchDuration, duration);
					glitchPower = Math.max(glitchPower, 1.0F);
				} else if (jumpscareVariant == FamiliarNetworking.JUMPSCARE_LUNGE_SNAP) {
					staticTicks = Math.max(staticTicks, 18);
					staticDuration = Math.max(staticDuration, 18);
					staticPower = Math.max(staticPower, 0.85F);
					play("sting.hit", 1.0F, 0.55F);
					play("ambient.dread_high", 1.0F, 0.6F);
				} else if (jumpscareVariant == FamiliarNetworking.JUMPSCARE_FOG_STRIKE) {
					staticTicks = Math.max(staticTicks, 20);
					staticDuration = Math.max(staticDuration, 20);
					staticPower = Math.max(staticPower, 0.55F);
					play("sting.jumpscare", intensity, 0.7F);
				} else {
					play("sting.jumpscare", intensity, 0.95F);
				}
			}
						case FamiliarNetworking.STATIC -> {
				staticTicks = duration;
				staticDuration = duration;
				staticPower = intensity;
			}
			case FamiliarNetworking.BLACKOUT -> {
				blackoutTicks = duration;
				blackoutDuration = duration;
				blackoutPower = intensity;
			}
			case FamiliarNetworking.FLASH -> {
				flashTicks = duration;
				flashDuration = duration;
				flashPower = intensity;
			}
			case FamiliarNetworking.GLITCH -> {
				glitchTicks = duration;
				glitchDuration = duration;
				glitchPower = intensity;
			}
			case FamiliarNetworking.WAKE -> {
				wakeTicks = duration;
				wakeDuration = duration;
			}
			case FamiliarNetworking.SHAKE -> {
				shakeTicks = duration;
				shakeDuration = duration;
				shakePower = intensity;
			}
			case FamiliarNetworking.FOG -> {
				fogTicks = duration;
				fogDuration = duration;
				fogPower = intensity;
			}
			case FamiliarNetworking.FAKE_WEATHER -> {
				fakeWeatherTicks = duration;
				fakeWeatherDuration = duration;
				fakeWeatherPower = intensity;
				fakeWeatherKind = sound == null ? "" : sound;
			}
			case FamiliarNetworking.FAKE_CALM -> {
				fakeCalmTicks = duration;
			}
			case FamiliarNetworking.TAB_GLITCH -> {
				tabGlitchTicks = duration;
				tabGlitchDuration = duration;
			}
			case FamiliarNetworking.TOOLTIP_GLITCH -> {
				tooltipGlitchTicks = duration;
				tooltipGlitchDuration = duration;
			}
			case FamiliarNetworking.HUNT_TIMER -> huntTimerTicks = Math.max(0, durationIn);
			case FamiliarNetworking.SENSORY -> {
				// Subtle desat/fog + brief dead silence before an encounter.
				sensoryTicks = duration;
				sensoryDuration = duration;
				sensoryPower = intensity;
				// tighten fog slightly
				fogTicks = Math.max(fogTicks, duration);
				fogDuration = Math.max(fogDuration, duration);
				fogPower = Math.max(fogPower, 0.35F + intensity * 0.2F);
				// dead silence moment: stop ambient/music briefly
				silenceTicks = Math.max(silenceTicks, Math.min(40, duration / 3));
				MinecraftClient client = MinecraftClient.getInstance();
				if (client.getSoundManager() != null) {
					client.getSoundManager().stopSounds(null, net.minecraft.sound.SoundCategory.AMBIENT);
					client.getSoundManager().stopSounds(null, net.minecraft.sound.SoundCategory.MUSIC);
				}
			}
			case FamiliarNetworking.CLEAR -> clearTransient();
			case FamiliarNetworking.LOCAL_SOUND -> playLocal(sound, intensity);
			case FamiliarNetworking.WHISPER -> {
				play("whisper.chorus", intensity, 0.72F);
				staticTicks = Math.max(staticTicks, 16);
				staticDuration = Math.max(staticDuration, 16);
				staticPower = Math.max(staticPower, 0.18F);
			}
			case FamiliarNetworking.PERIPHERAL_SMOKE -> {
				// A shadow at the edge of vision that is gone the instant you turn
				// your crosshair toward it. Drawn as a HUD silhouette so it works
				// with shaders/Iris too.
				MinecraftClient client = MinecraftClient.getInstance();
				if (client.player == null) {
					return;
				}
				peripheralTicks = duration;
				peripheralDuration = duration;
				peripheralYaw = client.player.getYaw() + (RANDOM.nextBoolean() ? 1.0F : -1.0F)
					* (42.0F + RANDOM.nextFloat() * 24.0F);
				peripheralPitch = client.player.getPitch() + (RANDOM.nextFloat() - 0.5F) * 14.0F;
			}
			case FamiliarNetworking.PHANTOM_BLOCK -> handlePhantomBlock(sound, duration);
			case FamiliarNetworking.REFLECTION -> {
				reflectionTicks = Math.max(10, duration);
				reflectionDuration = reflectionTicks;
				MinecraftClient c = MinecraftClient.getInstance();
				reflectionYaw = c.player != null ? c.player.getYaw() : 0.0F;
				playLocal("ambient.dread_low", 0.35F);
			}
			case FamiliarNetworking.BED_SCARE -> {
				bedScareTicks = Math.max(20, duration);
				bedScareDuration = bedScareTicks;
				playLocal("body.breath_close", 0.7F);
			}
			case FamiliarNetworking.F3_GLITCH -> {
				f3GlitchTicks = Math.max(10, duration);
				f3GlitchDuration = f3GlitchTicks;
				playLocal("foley.glitch", 0.25F);
			}
			default -> {
			}
		}
	}

	private static void playLocal(String key, float intensity) {
		if (key == null || key.isEmpty()) {
			return;
		}
		float pitch = key.startsWith("whisper.") ? 0.76F + RANDOM.nextFloat() * 0.1F : 1.0F;
		play(key, intensity, pitch);
	}

	private static int parseVariant(String sound) {
		if (sound == null || sound.isEmpty()) return FamiliarNetworking.JUMPSCARE_FOG_STRIKE;
		try {
			int v = Integer.parseInt(sound.trim());
			if (v < 0 || v > 3) return FamiliarNetworking.JUMPSCARE_FOG_STRIKE;
			return v;
		} catch (NumberFormatException ignored) {
			return FamiliarNetworking.JUMPSCARE_FOG_STRIKE;
		}
	}

	public static void reset() {
		clearTransient();
		// Stop only FAMILIAR sounds after world disconnect/join transitions.
		stopFamiliarSounds();
	}

	/** Stop lingering FAMILIAR sound instances as soon as the single-player pause screen opens. */
	public static void pauseAudio() {
		stopFamiliarSounds();
	}

	/** Never silence the whole game: match only sounds registered by this mod. */
	private static void stopFamiliarSounds() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.getSoundManager() == null) {
			return;
		}
		for (Identifier id : FamiliarSounds.ids()) {
			client.getSoundManager().stopSounds(id, null);
		}
	}

	private static void clearTransient() {
		jumpscareTicks = 0;
		jumpscareDuration = 0;
		jumpscarePower = 0.0F;
		jumpscareVariant = FamiliarNetworking.JUMPSCARE_FOG_STRIKE;
		staticTicks = 0;
		staticDuration = 0;
		staticPower = 0.0F;
		blackoutTicks = 0;
		blackoutDuration = 0;
		blackoutPower = 0.0F;
		flashTicks = 0;
		flashDuration = 0;
		flashPower = 0.0F;
		glitchTicks = 0;
		glitchDuration = 0;
		glitchPower = 0.0F;
		wakeTicks = 0;
		wakeDuration = 0;
		shakeTicks = 0;
		shakeDuration = 0;
		shakePower = 0.0F;
		fogTicks = 0;
		fogDuration = 0;
		fogPower = 0.0F;
		fakeWeatherTicks = 0;
		fakeWeatherDuration = 0;
		fakeWeatherPower = 0.0F;
		fakeWeatherKind = "";
		fakeCalmTicks = 0;
		tabGlitchTicks = 0;
		tabGlitchDuration = 0;
		tooltipGlitchTicks = 0;
		tooltipGlitchDuration = 0;
		huntTimerTicks = 0;
		sensoryTicks = 0;
		sensoryDuration = 0;
		sensoryPower = 0.0F;
		silenceTicks = 0;
		peripheralTicks = 0;
		peripheralDuration = 0;
		peripheralYaw = 0.0F;
		peripheralPitch = 0.0F;
		familiarSightedTicks = 0;
		familiarNearbyDistSq = Double.MAX_VALUE;
		bedScareTicks = 0;
		bedScareDuration = 0;
		reflectionTicks = 0;
		reflectionDuration = 0;
		reflectionYaw = 0.0F;
		f3GlitchTicks = 0;
		f3GlitchDuration = 0;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world != null) {
			for (PhantomBlock pb : PHANTOM_BLOCKS) {
				try {
					client.world.setBlockState(pb.pos, pb.original, 3);
					if (pb.pos2 != null && pb.original2 != null) client.world.setBlockState(pb.pos2, pb.original2, 3);
				} catch (Throwable ignored) {}
			}
		}
		PHANTOM_BLOCKS.clear();
		dread = 0.0F;
		dreadTarget = 0.0F;
	}

	private static void play(String key, float volume, float pitch) {
		SoundEvent sound = FamiliarSounds.get(key);
		if (sound == null) {
			return;
		}
		MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(sound, pitch, volume));
	}

	public static float shakeStrength() {
		if (shakeTicks <= 0) {
			return 0.0F;
		}
		float fade = shakeTicks / (float) Math.max(1, shakeDuration);
		return shakePower * fade * fade;
	}

	public static float dread() {
		return dread;
	}

	/**
	 * Absolute end of the visible world in blocks. Dense atmospheric fog is always
	 * active (client clamp in BackgroundRendererMixin) unless the player ignores
	 * the FOG feature. Even at Dread 0 / no entity present, the world stays hazy.
	 */
	public static float fogDistanceBlocks() {
		if (isFeatureIgnored(FamiliarFeatures.FOG)) {
			// A value above the clamp means "do not tighten fog" for any non-mixin caller.
			return 160.0F;
		}
		float configured = FamiliarConfig.maxFogDistanceBlocks();
		if (configured <= 0.0F) {
			configured = 68.0F;
		}
		float fear = isFakeCalm() ? 0.0F : MathHelper.clamp(dread / 100.0F, 0.0F, 1.0F);
		// Keep the 68-block atmosphere even at dread 0 / no entity nearby.
		float end = configured;

		// High dread (75+) smoothly tightens toward 40-48 blocks.
		if (fear >= 0.75F) {
			float t = MathHelper.clamp((fear - 0.75F) / 0.25F, 0.0F, 1.0F);
			float highDreadEnd = MathHelper.lerp(t, 48.0F, 40.0F);
			end = Math.min(end, highDreadEnd);
		} else {
			// Mild dread pressure, but keep the horizon oppressive-yet-readable.
			end = configured - (fear * 10.0F);
		}

		boolean huntActive = huntTimerTicks > 0;
		boolean stalkActive = familiarSightedTicks > 0 || familiarNearbyDistSq < 28.0D * 28.0D;
		if (huntActive) {
			end = Math.min(end, 40.0F);
		} else if (stalkActive) {
			end = Math.min(end, 48.0F);
		}

		if (sensoryTicks > 0) {
			float fade = sensoryTicks / (float) Math.max(1, sensoryDuration);
			end -= 8.0F * Math.min(1.0F, sensoryPower * fade);
		}
		if (fogTicks > 0) {
			float fade = fogTicks / (float) Math.max(1, fogDuration);
			end -= 12.0F * Math.min(1.0F, fogPower * fade);
		}

		// At baseline this is exactly the configured 68-block horizon.
		return MathHelper.clamp(end, 36.0F, 160.0F);
	}

	/** Absolute fog start in blocks (dense mist starts close: ~6-8 blocks). */
	public static float fogStartBlocks() {
		float end = fogDistanceBlocks();
		float start = 8.0F;
		if (end < 56.0F) {
			start = 7.0F;
		}
		if (huntTimerTicks > 0 || dread >= 75.0F) {
			start = 6.0F;
		}
		return MathHelper.clamp(start, 6.0F, 8.0F);
	}

	/** 0..1 amount of subtle desaturation/darkening. */
	public static float sensoryDesat() {
		if (sensoryTicks <= 0) return 0.0F;
		float fade = sensoryTicks / (float) Math.max(1, sensoryDuration);
		// 10-20% max, subtle
		return MathHelper.clamp(0.10F + sensoryPower * 0.10F, 0.0F, 0.20F) * fade;
	}

	public static boolean hasFakeWeather() {
		return fakeWeatherTicks > 0;
	}

	public static float fakeWeatherAlpha() {
		if (fakeWeatherTicks <= 0) return 0.0F;
		float fade = fakeWeatherTicks / (float) Math.max(1, fakeWeatherDuration);
		return fakeWeatherPower * fade;
	}

	public static String fakeWeatherKind() {
		return fakeWeatherKind;
	}

	public static boolean isFakeCalm() {
		return fakeCalmTicks > 0;
	}

	public static boolean hasTabGlitch() {
		return tabGlitchTicks > 0;
	}

	public static float tabGlitchAlpha() {
		if (tabGlitchTicks <= 0) return 0.0F;
		return tabGlitchTicks / (float) Math.max(1, tabGlitchDuration);
	}

	public static boolean hasTooltipGlitch() {
		return tooltipGlitchTicks > 0;
	}

	public static int ticks() {
		return ticks;
	}


	private static void handlePhantomBlock(String payload, int duration) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null || payload == null || payload.isEmpty()) return;
		try {
			String[] parts = payload.split("\\|");
			if (parts.length < 4) return;
			int kind = Integer.parseInt(parts[0]);
			int x = Integer.parseInt(parts[1]);
			int y = Integer.parseInt(parts[2]);
			int z = Integer.parseInt(parts[3]);
			net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(x, y, z);
			for (PhantomBlock pb : PHANTOM_BLOCKS) {
				if (pb.pos.equals(pos)) { pb.ticks = Math.max(pb.ticks, Math.max(80, duration)); return; }
			}
			placePhantomBlock(client, pos, kind, Math.max(80, duration));
		} catch (Throwable ignored) {
		}
	}

	private static void placePhantomBlock(MinecraftClient client, net.minecraft.util.math.BlockPos pos, int kind, int ticks) {
		if (client.world == null) return;
		net.minecraft.block.BlockState original = client.world.getBlockState(pos);
		net.minecraft.util.math.BlockPos pos2 = null;
		net.minecraft.block.BlockState original2 = null;
		net.minecraft.block.BlockState place = null;
		net.minecraft.block.BlockState place2 = null;

		if (kind == 0) { // lone torch (prefer wall torch on adjacent solid face)
			if (!original.isAir() && !original.isReplaceable()) return;
			place = net.minecraft.block.Blocks.TORCH.getDefaultState();
			// try wall torch for cave feel
			net.minecraft.util.math.Direction[] dirs = new net.minecraft.util.math.Direction[]{net.minecraft.util.math.Direction.NORTH, net.minecraft.util.math.Direction.SOUTH, net.minecraft.util.math.Direction.EAST, net.minecraft.util.math.Direction.WEST};
			for (net.minecraft.util.math.Direction d : dirs) {
				net.minecraft.util.math.BlockPos behind = pos.offset(d.getOpposite());
				net.minecraft.block.BlockState behindState = client.world.getBlockState(behind);
				if (behindState.isSolidBlock(client.world, behind)) {
					place = net.minecraft.block.Blocks.WALL_TORCH.getDefaultState().with(net.minecraft.block.WallTorchBlock.FACING, d);
					break;
				}
			}
		} else if (kind == 1) { // fake cobblestone doorway / structure hint
			if (!original.isAir() && !original.isReplaceable()) return;
			place = net.minecraft.block.Blocks.COBBLESTONE.getDefaultState();
			pos2 = pos.up();
			original2 = client.world.getBlockState(pos2);
			if (original2.isAir() || original2.isReplaceable()) {
				place2 = net.minecraft.block.Blocks.COBBLESTONE.getDefaultState();
			} else {
				pos2 = null; original2 = null;
			}
		} else { // lantern
			if (!original.isAir() && !original.isReplaceable()) return;
			place = net.minecraft.block.Blocks.LANTERN.getDefaultState();
		}

		if (place == null) return;
		// client-side only: never sent to server
		client.world.setBlockState(pos, place, 3);
		if (pos2 != null && place2 != null) {
			client.world.setBlockState(pos2, place2, 3);
		}
		PHANTOM_BLOCKS.add(new PhantomBlock(pos, pos2, kind, original, original2, ticks));
	}

	private static void tickPhantomBlocks() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null) {
			// best-effort restore
			for (PhantomBlock pb : PHANTOM_BLOCKS) {
				try {
					if (client.world != null) {
						client.world.setBlockState(pb.pos, pb.original, 3);
						if (pb.pos2 != null && pb.original2 != null) client.world.setBlockState(pb.pos2, pb.original2, 3);
					}
				} catch (Throwable ignored) {}
			}
			PHANTOM_BLOCKS.clear();
			return;
		}
		if (PHANTOM_BLOCKS.isEmpty()) return;
		java.util.Iterator<PhantomBlock> it = PHANTOM_BLOCKS.iterator();
		while (it.hasNext()) {
			PhantomBlock pb = it.next();
			pb.ticks--;
			double dx = client.player.getX() - (pb.pos.getX() + 0.5);
			double dy = client.player.getY() - (pb.pos.getY() + 0.5);
			double dz = client.player.getZ() - (pb.pos.getZ() + 0.5);
			double distSq = dx*dx + dy*dy + dz*dz;
			boolean dissolve = pb.ticks <= 0 || distSq < 8.0D * 8.0D;
			if (dissolve) {
				// restore real client world state first
				try {
					client.world.setBlockState(pb.pos, pb.original, 3);
					if (pb.pos2 != null && pb.original2 != null) client.world.setBlockState(pb.pos2, pb.original2, 3);
				} catch (Throwable ignored) {}
				// dissolve into dark smoke + low hum
				for (int i = 0; i < 12; i++) {
					double ox = (RANDOM.nextDouble() - 0.5) * 0.9;
					double oy = RANDOM.nextDouble() * 0.9;
					double oz = (RANDOM.nextDouble() - 0.5) * 0.9;
					client.world.addParticle(net.minecraft.particle.ParticleTypes.SMOKE,
						pb.pos.getX() + 0.5 + ox, pb.pos.getY() + 0.2 + oy, pb.pos.getZ() + 0.5 + oz, 0.0, 0.01, 0.0);
					client.world.addParticle(net.minecraft.particle.ParticleTypes.LARGE_SMOKE,
						pb.pos.getX() + 0.5 + ox, pb.pos.getY() + 0.3 + oy, pb.pos.getZ() + 0.5 + oz, 0.0, 0.0, 0.0);
				}
				playLocal("ambient.dread_low", 0.22F);
				it.remove();
				continue;
			}
			// subtle flicker cue for torch/lantern
			if ((pb.kind == 0 || pb.kind == 2) && pb.ticks % 18 == 0 && RANDOM.nextInt(3) == 0) {
				client.world.addParticle(net.minecraft.particle.ParticleTypes.SMOKE,
					pb.pos.getX() + 0.5, pb.pos.getY() + 0.9, pb.pos.getZ() + 0.5, 0.0, 0.01, 0.0);
			}
		}
	}

	public static boolean isBedScareActive() {
		return bedScareTicks > 0;
	}

	public static boolean hasF3Glitch() {
		return f3GlitchTicks > 0;
	}

	public static int f3GlitchTicks() {
		return f3GlitchTicks;
	}

	public static boolean hasReflection() {
		return reflectionTicks > 0;
	}

	private static void drawBedScare(DrawContext context, int width, int height) {
		float fade = Math.min(1.0F, bedScareTicks / 10.0F);
		// darken edges like eyes half-closed in bed
		int top = (int) (height * 0.18F);
		int bottom = (int) (height * 0.78F);
		context.fill(0, 0, width, top, ColorHelper.Argb.getArgb((int) (235 * fade), 0, 0, 0));
		context.fill(0, bottom, width, height, ColorHelper.Argb.getArgb((int) (245 * fade), 0, 0, 0));
		// subtle red pulse
		int pulse = (int) (35 + 20 * MathHelper.sin(ticks * 0.25F));
		context.fill(0, top, width, bottom, ColorHelper.Argb.getArgb((int) (pulse * fade), 20, 0, 0));
		// Subliminal text stays below the chat/action-bar zone (bottom-center).
		if (bedScareTicks < 18) {
			MinecraftClient client = MinecraftClient.getInstance();
			String msg = "You couldn't sleep. Something is outside.";
			Text label = Text.literal(msg);
			int y = height - 38;
			context.fill(width / 2 - client.textRenderer.getWidth(label) / 2 - 4, y - 2,
				width / 2 + client.textRenderer.getWidth(label) / 2 + 4, y + 10, 0x66000000);
			context.drawCenteredTextWithShadow(client.textRenderer, label, width / 2, y, 0xAA7777);
		}
	}

	private static void drawReflectionGlimpse(DrawContext context, int width, int height) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null) return;
		// Vanish instantly if player turns around (yaw changed significantly).
		float yawDelta = MathHelper.wrapDegrees(client.player.getYaw() - reflectionYaw);
		if (Math.abs(yawDelta) > 38.0F) {
			reflectionTicks = 0;
			return;
		}
		float fade = reflectionTicks / (float) Math.max(1, reflectionDuration);
		float alpha = MathHelper.clamp(fade * 0.65F, 0.0F, 0.65F);
		int a = (int) (alpha * 255.0F);
		// faint translucent silhouette behind the player (center-lower screen)
		int cx = width / 2 + (int) (-yawDelta * 2.0F);
		int baseY = (int) (height * 0.70F);
		int headW = 18;
		int headH = 22;
		int bodyW = 28;
		int bodyH = 55;
		// head
		context.fill(cx - headW/2, baseY - bodyH - headH, cx + headW/2, baseY - bodyH, ColorHelper.Argb.getArgb(a, 15, 18, 20));
		// shoulders/body
		context.fill(cx - bodyW/2, baseY - bodyH, cx + bodyW/2, baseY - 6, ColorHelper.Argb.getArgb(a, 10, 12, 14));
		// arms crooked
		context.fill(cx - bodyW/2 - 10, baseY - bodyH + 10, cx - bodyW/2, baseY - 20, ColorHelper.Argb.getArgb((int)(a*0.9F), 10, 12, 14));
		context.fill(cx + bodyW/2, baseY - bodyH + 18, cx + bodyW/2 + 10, baseY - 14, ColorHelper.Argb.getArgb((int)(a*0.9F), 10, 12, 14));
		// faint eyes
		int eyeA = (int) (a * 0.8F);
		context.fill(cx - 5, baseY - bodyH - headH + 8, cx - 2, baseY - bodyH - headH + 10, ColorHelper.Argb.getArgb(eyeA, 180, 190, 200));
		context.fill(cx + 2, baseY - bodyH - headH + 8, cx + 5, baseY - bodyH - headH + 10, ColorHelper.Argb.getArgb(eyeA, 180, 190, 200));
		// smear
		for (int i = 0; i < 4; i++) {
			int y = baseY - bodyH - 4 + i * 14;
			context.fill(cx - bodyW/2 - 3 - i, y, cx + bodyW/2 + 3 + i, y + 2, ColorHelper.Argb.getArgb((int)(a*0.25F), 20, 22, 24));
		}
	}

	public static void renderHud(DrawContext context, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null) {
			return;
		}
		int width = client.getWindow().getScaledWidth();
		int height = client.getWindow().getScaledHeight();
		float fear = isFakeCalm() ? 0.0F : MathHelper.clamp(dread / 100.0F, 0.0F, 1.0F);

		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();

		if (fear > 0.12F) {
			int alpha = (int) ((fear - 0.12F) * 132.0F);
			context.setShaderColor(1.0F, 1.0F, 1.0F, alpha / 255.0F);
			context.drawTexture(VIGNETTE, 0, 0, 0, 0, width, height, width, height);
			context.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
		}

		if (glitchTicks > 0) {
			drawGlitch(context, width, height);
		}

		if (staticTicks > 0) {
			float fade = staticTicks / (float) Math.max(1, staticDuration);
			float alpha = (staticPower * 185.0F * fade) / 255.0F;
			context.setShaderColor(1.0F, 1.0F, 1.0F, MathHelper.clamp(alpha, 0.0F, 1.0F));
			context.drawTexture(STATIC, 0, 0, 0, 0, width, height, width, height);
			context.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
			for (int i = 0; i < 7; i++) {
				int y = RANDOM.nextInt(Math.max(1, height));
				int bandHeight = 1 + RANDOM.nextInt(9);
				int shift = RANDOM.nextInt(9) - 4;
				int a = (int) Math.min(255, (staticPower * 185.0F * fade) + 55);
				context.fill(shift, y, shift + width, y + bandHeight, ColorHelper.Argb.getArgb(a, 40, 40, 40));
			}
		}

		if (blackoutTicks > 0) {
			float fade = blackoutTicks / (float) Math.max(1, blackoutDuration);
			int alpha = (int) (255.0F * blackoutPower * Math.min(1.0F, fade * 1.65F));
			context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(alpha, 0, 255), 0, 0, 0));
		}

		if (flashTicks > 0) {
			float fade = flashTicks / (float) Math.max(1, flashDuration);
			int alpha = (int) (220.0F * flashPower * fade);
			context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(alpha, 0, 255), 255, 255, 255));
		}

		if (fakeWeatherTicks > 0) {
			float a = fakeWeatherAlpha();
			int alpha = (int) (55.0F * a);
			context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(alpha, 0, 255), 20, 30, 45));
			for (int i = 0; i < 50; i++) {
				int x = (RANDOM.nextInt(width) + ticks * 2) % width;
				int y = (RANDOM.nextInt(height) + ticks * 8 + i * 17) % height;
				context.fill(x, y, x + 1, y + 4, ColorHelper.Argb.getArgb((int) (90 * a), 140, 160, 180));
			}
		}

		if (jumpscareTicks > 0) {
			drawJumpscare(context, width, height);
		}

		if (wakeTicks > 0) {
			float fade = wakeTicks / (float) Math.max(1, wakeDuration);
			context.fill(0, 0, width, height, ColorHelper.Argb.getArgb((int) (245.0F * fade), 0, 0, 0));
		}

		if (bedScareTicks > 0) {
			drawBedScare(context, width, height);
		}

		if (reflectionTicks > 0) {
			drawReflectionGlimpse(context, width, height);
		}

		if (peripheralTicks > 0) {
			drawPeripheralShadow(context, width, height);
		}

		// Persistent screen-edge mist. This is deliberately a HUD overlay so that
		// Iris/shader-pack users still hit a hard visibility limit even when the
		// pack replaces world fog entirely.
		{
			float mist = MathHelper.clamp(dread / 100.0F, 0.0F, 1.0F);
			if (isFakeCalm()) {
				mist = 0.0F;
			}
			boolean close = familiarNearbyDistSq < 16.0D * 16.0D || familiarSightedTicks > 0;
			boolean highDread = dread >= 75.0F;
			boolean hunt = huntTimerTicks > 0;
			if (mist > 0.06F || fogTicks > 0 || close || highDread || hunt) {
				float boost = close ? 0.30F : 0.0F;
				if (highDread) boost += 0.18F;
				if (hunt) boost += 0.22F;
				if (fogTicks > 0) {
					boost += 0.25F * (fogTicks / (float) Math.max(1, fogDuration));
				}
				int alpha = (int) MathHelper.clamp((mist * 90.0F) + boost * 90.0F, 12.0F, 150.0F);
				int edge = Math.max(22, height / 9);
				int side = Math.max(18, width / 14);
				int color = ColorHelper.Argb.getArgb(alpha, 26, 30, 38);
				context.fillGradient(0, 0, width, edge, color, 0);
				context.fillGradient(0, height - edge, width, height, 0, color);
				context.fillGradient(0, 0, side, height, color, 0);
				context.fillGradient(width - side, 0, width, height, 0, color);
			}
			if (mist > 0.78F && (ticks % 7 == 0 || RANDOM.nextInt(14) == 0)) {
				int alpha = (int) ((mist - 0.78F) * 120.0F);
				int edge = Math.max(18, height / 12);
				context.fillGradient(0, 0, width, edge, ColorHelper.Argb.getArgb(alpha, 90, 0, 0), 0);
				context.fillGradient(0, height - edge, width, height, 0, ColorHelper.Argb.getArgb(alpha, 90, 0, 0));
			}
		}

		if (huntTimerTicks > 0 && !client.options.hudHidden) {
			int seconds = Math.max(1, (huntTimerTicks + 19) / 20);
			int color = seconds <= 5 ? 0xFFFF4040 : 0xFFB02020;
			Text label = Text.literal("IT IS COMING  " + seconds + "s");
			int textWidth = client.textRenderer.getWidth(label);
			int y = height - 45;
			context.fill(width / 2 - textWidth / 2 - 4, y - 2,
				width / 2 + textWidth / 2 + 4, y + 10, 0x66000000);
			context.drawCenteredTextWithShadow(client.textRenderer, label, width / 2, y, color);
		}

		RenderSystem.disableBlend();
	}

	private static void drawPeripheralShadow(DrawContext context, int width, int height) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null) {
			return;
		}
		float fade = peripheralTicks / (float) Math.max(1, peripheralDuration);
		float rel = MathHelper.wrapDegrees(peripheralYaw - client.player.getYaw());
		float vertical = MathHelper.clamp(peripheralPitch - client.player.getPitch(), -30.0F, 30.0F);
		// Gone the instant the crosshair gets near it.
		if (Math.abs(rel) < 6.0F) {
			return;
		}
		float viewFade = MathHelper.clamp((Math.abs(rel) - 6.0F) / 18.0F, 0.0F, 1.0F);
		float t = MathHelper.clamp(rel / 70.0F, -1.0F, 1.0F);
		int cx = Math.round(width * (0.5F + t * 0.5F));
		int cy = height / 2 + Math.round(vertical * (height / 180.0F)) + height / 12;
		int alpha = (int) (96.0F * fade * viewFade);
		if (alpha < 4) {
			return;
		}
		int color = ColorHelper.Argb.getArgb(alpha, 5, 5, 7);
		int halo = ColorHelper.Argb.getArgb(Math.max(0, alpha / 3), 40, 42, 48);
		int w = Math.max(12, width / 24);
		int h = Math.max(52, height / 4);
		int top = cy - h / 2;
		int head = Math.max(10, (int) (w * 0.7F));
		context.fill(cx - w / 2 - 6, top + h / 4, cx + w / 2 + 6, top + h, halo);
		context.fill(cx - w / 2, top + h / 3, cx - w / 2 + 4, top + h, color);
		context.fill(cx + w / 2 - 4, top + h / 3, cx + w / 2, top + h, color);
		context.fill(cx - w / 2, top + h / 3, cx + w / 2, top + h, color);
		context.fill(cx - head / 2, top + h / 3 - head, cx + head / 2, top + h / 3, color);
	}

	private static void drawGlitch(DrawContext context, int width, int height) {
		float fade = glitchTicks / (float) Math.max(1, glitchDuration);
		int bands = 4 + RANDOM.nextInt(9);
		for (int i = 0; i < bands; i++) {
			int y = RANDOM.nextInt(Math.max(1, height));
			int bandHeight = 2 + RANDOM.nextInt(26);
			int x = RANDOM.nextInt(Math.max(1, width / 3)) - width / 6;
			int color = RANDOM.nextBoolean()
				? ColorHelper.Argb.getArgb((int) (90.0F * glitchPower * fade), 170, 0, 0)
				: ColorHelper.Argb.getArgb((int) (75.0F * glitchPower * fade), 0, 0, 0);
			context.fill(x, y, x + width, y + bandHeight, color);
		}
		if (RANDOM.nextBoolean()) {
			int a = (int) (70.0F * glitchPower * fade);
			int bx = RANDOM.nextInt(Math.max(1, width));
			int by = RANDOM.nextInt(Math.max(1, height));
			context.fill(bx, by, bx + width / 6, by + height / 12, ColorHelper.Argb.getArgb(MathHelper.clamp(a, 0, 120), 200, 200, 200));
		}
	}

	private static void drawJumpscare(DrawContext context, int width, int height) {
		int elapsed = jumpscareDuration - jumpscareTicks;
		float progress = elapsed / (float) Math.max(1, jumpscareDuration);
		switch (jumpscareVariant) {
			case FamiliarNetworking.JUMPSCARE_FOG_STRIKE -> {
				int a = (int) (180.0F * jumpscarePower * Math.max(0.0F, 1.0F - progress));
				context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(a, 0, 220), 255, 255, 255));
				context.fill(0, 0, width, height, ColorHelper.Argb.getArgb((int) (110 * Math.max(0.0F, 1.0F - progress)), 0, 0, 0));
			}
			case FamiliarNetworking.JUMPSCARE_LUNGE_SNAP -> {
				int a = (int) (120.0F * jumpscarePower * Math.max(0.0F, 1.0F - progress * 0.7F));
				context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(a, 0, 160), 20, 0, 0));
			}
			case FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER -> {
				// Phantom breath at the shoulders: faint edge darkening and hazy bands, never black.
				int a = (int) (46.0F * jumpscarePower * Math.max(0.0F, 1.0F - progress));
				int edge = Math.max(18, height / 10);
				int side = Math.max(14, width / 18);
				int color = ColorHelper.Argb.getArgb(a, 4, 4, 8);
				context.fillGradient(0, 0, width, edge, color, 0);
				context.fillGradient(0, height - edge, width, height, 0, color);
				context.fillGradient(0, 0, side, height, color, 0);
				context.fillGradient(width - side, 0, width, height, 0, color);
				int band = ColorHelper.Argb.getArgb(Math.max(0, a / 3), 190, 190, 205);
				int y = height / 2 + Math.round((progress - 0.5F) * height * 0.16F);
				context.fill(width / 8, y, width - width / 8, y + Math.max(1, height / 90), band);
			}
			case FamiliarNetworking.JUMPSCARE_GLITCH_STROBE -> {
				boolean on = ((elapsed / 2) % 2) == 0;
				context.fill(0, 0, width, height, on ? ColorHelper.Argb.getArgb(215, 245, 245, 245) : ColorHelper.Argb.getArgb(170, 10, 10, 10));
				if (!on) {
					context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(90, 120, 0, 0));
				}
			}
			default -> {
				// Unknown/legacy variant: fall back to the fog strike flash rather than a face overlay.
				int a = (int) (180.0F * jumpscarePower * Math.max(0.0F, 1.0F - progress));
				context.fill(0, 0, width, height, ColorHelper.Argb.getArgb(MathHelper.clamp(a, 0, 220), 255, 255, 255));
				context.fill(0, 0, width, height, ColorHelper.Argb.getArgb((int) (110 * Math.max(0.0F, 1.0F - progress)), 0, 0, 0));
			}
		}
	}
}
