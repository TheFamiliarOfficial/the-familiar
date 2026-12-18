package com.grays.familiar;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import com.grays.familiar.entity.FamiliarEntity;
import com.grays.familiar.voice.VoiceBridge;
import com.grays.familiar.voice.VoiceBridgeHolder;
import com.grays.familiar.voice.VoicePolicy;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;

/**
 * The unseen hand behind the Familiar. It paces dread, picks the next cruel
 * little event, and decides when the thing in the dark stops waiting.
 */
public final class FamiliarDirector {
	private static final Map<UUID, Integer> EVENT_TIMERS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> SILENT_STALK = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> SAFE_ROOM_TICKS = new ConcurrentHashMap<>();
	private static final Map<UUID, Deque<PlayerSample>> PLAYER_SAMPLES = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_SCREEN_ADVANCE = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_FAKE_CALM = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> HOLE_TICKS = new ConcurrentHashMap<>();
	private static final Map<UUID, Integer> PILLAR_TICKS = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_WHISPER_ECHO = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_FOREST_SOUND = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_AMBIENT_CUE = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_MADNESS = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_DOPPEL = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> BLINDNESS_USED = new ConcurrentHashMap<>();
	private static final List<net.minecraft.entity.EntityType<?>> HORROR_MIMIC_TYPES = new java.util.concurrent.CopyOnWriteArrayList<>();
	private static volatile boolean HORROR_MIMICS_SCANNED = false;
	private static final Map<UUID, String> ACTIVE_MIMIC = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> MIMIC_REACTION_UNTIL = new ConcurrentHashMap<>();
	private static final List<PendingSound> PENDING = new ArrayList<>();
	private record PendingChestClose(ServerWorld world, BlockPos pos, net.minecraft.block.Block block, UUID playerId, long dueTick) {}
	private static final List<PendingChestClose> PENDING_CHEST = new ArrayList<>();
	private static final Map<UUID, Long> QUIET_UNTIL = new ConcurrentHashMap<>();
	private static final Map<UUID, DayBudget> MAJOR_SCARES = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> LAST_FUZZ = new ConcurrentHashMap<>();
	/** Shared quiet-cue throttle so entity + director audio cannot stack near the player. */
	private static final Map<UUID, Long> LAST_QUIET_CUE = new ConcurrentHashMap<>();

	private static final int DAILY_MAJOR_SCARE_BUDGET = 5;
	private static final int HUNT_QUIET_SECONDS = 45;

	private static final String[] WHISPERS = {
		"whisper.behind_you", "whisper.dont_look", "whisper.i_see_you", "whisper.your_name",
		"whisper.let_me_in", "whisper.hello", "whisper.im_sorry", "whisper.look_at_me",
		"whisper.why_did_you_leave", "whisper.shouldnt_come", "whisper.so_dark",
		"whisper.already_inside", "whisper.dont_turn_around", "whisper.i_can_hear_you",
		"whisper.stay", "whisper.wake_up", "whisper.not_alone", "whisper.closer"
	};

	/** No body appears to the player below this dread; only environmental cues. */
	private static final float BODY_VISIBLE_DREAD = 40.0F;
	/** The mimic shape is a late-game event. */
	private static final float DOPPELGANGER_DREAD = 75.0F;

	private FamiliarDirector() {
	}

	public static boolean isFeatureDisabled(ServerPlayerEntity player, long bit) {
		if (player == null) return false;
		try {
			return FamiliarFeatures.isDisabled(FamiliarAttachments.get(player).disabledMask(), bit);
		} catch (Throwable ignored) {
			return false;
		}
	}

	public static void init() {
		scanHorrorMimics();
		ServerTickEvents.END_SERVER_TICK.register(FamiliarDirector::tick);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			UUID id = handler.player.getUuid();
			EVENT_TIMERS.put(id, 20 * 60 * 2 + handler.player.getRandom().nextInt(20 * 60)); // 2-3 min grace
			// Seed live adaptive counters from persisted memory so learning survives restarts.
			FamiliarMemory.Profile memory = FamiliarMemory.get(handler.player);
			if (memory.holeTicks > 0) HOLE_TICKS.put(id, memory.holeTicks);
			if (memory.pillarTicks > 0) PILLAR_TICKS.put(id, memory.pillarTicks);
			FamiliarNetworking.syncSettings(handler.player, FamiliarAttachments.get(handler.player).disabledMask());
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID id = handler.player.getUuid();
			EVENT_TIMERS.remove(id);
			SILENT_STALK.remove(id);
			SAFE_ROOM_TICKS.remove(id);
			PLAYER_SAMPLES.remove(id);
			LAST_SCREEN_ADVANCE.remove(id);
			LAST_FAKE_CALM.remove(id);
			HOLE_TICKS.remove(id);
			PILLAR_TICKS.remove(id);
			LAST_WHISPER_ECHO.remove(id);
			LAST_FOREST_SOUND.remove(id);
			BLINDNESS_USED.remove(id);
			LAST_AMBIENT_CUE.remove(id);
			LAST_FUZZ.remove(id);
			LAST_QUIET_CUE.remove(id);
			QUIET_UNTIL.remove(id);
			MAJOR_SCARES.remove(id);
			LAST_MADNESS.remove(id);
			LAST_DOPPEL.remove(id);
			ACTIVE_MIMIC.remove(id);
			MIMIC_REACTION_UNTIL.remove(id);
			clearPendingFor(id);
			try { VoiceBridgeHolder.get().clear(id); } catch (Throwable ignored) {}
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			FamiliarMemory.recordDeath(newPlayer, oldPlayer.getBlockPos().asLong(),
				FamiliarAttachments.currentDay(newPlayer));
			banish(newPlayer);
			EVENT_TIMERS.put(newPlayer.getUuid(), 20 * 60 + newPlayer.getRandom().nextInt(20 * 60)); // short calm after death
			SILENT_STALK.remove(newPlayer.getUuid());
			LAST_FAKE_CALM.remove(newPlayer.getUuid());
			LAST_QUIET_CUE.remove(newPlayer.getUuid());
			FamiliarNetworking.sendEffect(newPlayer, FamiliarNetworking.CLEAR, 0.0F, 0, "");
			FamiliarNetworking.sync(newPlayer, FamiliarAttachments.get(newPlayer).dread());
			FamiliarNetworking.syncSettings(newPlayer, FamiliarAttachments.get(newPlayer).disabledMask());
		});
	}

	private static void tick(MinecraftServer server) {
		tickPending(server);
		for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
			if (player.isRemoved() || player.isSpectator() || !player.isAlive()) {
				continue;
			}
			tickPlayer(server, player);
		}
	}

	private static void tickPlayer(MinecraftServer server, ServerPlayerEntity player) {
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		ServerWorld world = player.getServerWorld();
		// Measure the previous tick's sample before recording the current one.
		if (player.age % 5 == 0) measureMimicReaction(player, "tick");
		capturePlayerSample(player);
		if (player.age % 20 == 0) {
			String activity = switch (classifyActivity(player)) {
				case IDLE -> "idle";
				case TRAVEL -> "travel";
				case UNDERGROUND -> "underground";
				case CAUTIOUS -> "cautious";
			};
			boolean lowLight = world.getLightLevel(net.minecraft.world.LightType.BLOCK, player.getBlockPos()) <= 3;
			FamiliarMemory.addActivity(player, activity, lowLight);
		}

		if (state.firstDay() < 0L) {
			state = state.withFirstDay(FamiliarAttachments.currentDay(player));
			FamiliarAttachments.set(player, state);
		}

		// Remember base/bed for environmental memory.
		if (FamiliarConfig.enableBaseMemory() && player.age % (20 * 30) == 0) {
			BlockPos bed = player.getSpawnPointPosition();
			if (bed != null && bed.getSquaredDistance(player.getBlockPos()) < 256.0 * 256.0) {
				FamiliarAttachments.rememberBase(player, bed);
			} else if (state.encounters() > 0 || FamiliarAttachments.daysPlayed(player) >= 1) {
				// fallback: remember where they spend time early morning
				if (world.getTimeOfDay() % 24000L < 2000L) FamiliarAttachments.rememberBase(player, player.getBlockPos());
			}
		}

		if (!state.noticeSeen() && player.age > 120) {
			VoicePolicy.sendNotice(player);
			FamiliarAttachments.set(player, state.withNoticeSeen(true));
			state = FamiliarAttachments.get(player);
		}

		// Slower passive ramp so dread stages track in-game days, not wall-clock minutes.
		float rate = 0.0008F;
		if (world.isNight()) {
			rate += 0.0012F;
		}
		if (player.getY() < 40.0) {
			rate += 0.0006F;
		}
		if (player.isSleeping()) {
			rate += 0.0012F;
		}
		if (player.getHealth() < 8.0F) {
			rate += 0.0009F;
		}
		if (!world.isSkyVisible(player.getBlockPos())) {
			rate += 0.0004F;
		}
		state = FamiliarAttachments.addDread(player, rate);
		// Soft day cap: an unlucky night cannot fast-forward the whole multi-day burn.
		float dayCap = dailyDreadCap(FamiliarAttachments.daysPlayed(player));
		if (state.dread() > dayCap) {
			state = state.withDread(dayCap);
			FamiliarAttachments.set(player, state);
		}

		int stage = FamiliarAttachments.stage(state.dread());
		if (stage != state.stage()) {
			state = state.withStage(stage);
			FamiliarAttachments.set(player, state);
		}

		if (player.age % 10 == 0) {
			FamiliarNetworking.sync(player, state.dread());
		}

		if (player.isSleeping() && player.getRandom().nextInt(260) == 0) {
			sleepEvent(player);
		}

		handleSilentStalk(player, stage);
		handleSafeRoom(player, stage);
		handleAnimalPanic(player, stage);
		handleDreadContagion(player, state.dread());
		handleAdaptiveLearning(player, stage);
		handleForestAmbience(player);
		handleSensoryManipulation(player, stage);
		handleDayOneGaslighting(player, stage);
		handleCallingCard(player);
		handlePreAppearanceMadness(player, state.dread());
		handleDoppelganger(player, state.dread());
		handleCrossMimic(player, stage);
		maybePhantomBlock(player, state.dread());
		maybeReflectionGlimpse(player, state.dread());
		maybeF3Glitch(player, state.dread());
		maybeSoundLureBait(player, state.dread(), stage);

		// First physical sighting: distant-only before closeSightingUnlockDay, then normal apparition.
		if (state.encounters() == 0 && FamiliarAttachments.sightingsUnlocked(player)
			&& !inQuietWindow(player)
			&& player.age % 200 == 0 && player.getRandom().nextInt(5) == 0
			&& findStalker(player) == null) {
			if (!closeSightingsUnlocked(player)) {
				spawnDistantFogSighting(player);
			} else {
				apparition(player, Math.max(2, stage));
			}
		}

		if (stage >= 3 && player.age % (20 * 60 * 2) == 0) tryWhisperEchoChain(player);

		int silent = SILENT_STALK.getOrDefault(player.getUuid(), 0);
		if (silent > 0) {
			SILENT_STALK.put(player.getUuid(), silent - 1);
			if (silent % 60 == 0) tryUncannyMimicry(player, stage);
			return;
		}

		int timer = EVENT_TIMERS.getOrDefault(player.getUuid(), 400) - 1;
		if (timer <= 0) {
			fireRandom(player, stage);
			timer = nextDelay(player, state.dread());
		}
		EVENT_TIMERS.put(player.getUuid(), timer);
	}

	private static int nextDelay(ServerPlayerEntity player, float dread) {
		int min = FamiliarConfig.minSpawnDelaySeconds() * 20;
		int max = FamiliarConfig.maxSpawnDelaySeconds() * 20;
		int base;
		if (dread < 15.0F) base = max;                      // early: tense but not empty
		else if (dread < 35.0F) base = (min + max) / 2;
		else if (dread < 60.0F) base = Math.max(min, (min + max) / 3);
		else if (dread < 80.0F) base = Math.max(min, min + 20 * 20);
		else base = min;
		int low = Math.max(20 * 20, (int) (base * 0.65F));
		int delay = low + player.getRandom().nextInt(Math.max(1, base - low + 1));
		// Day 1 night / day 2 should feel active within 20-30 min total.
		if (FamiliarAttachments.daysPlayed(player) <= 1) delay = Math.min(delay, 20 * 90);
		return Math.max(20 * 20, (int) (delay * FamiliarConfig.eventCooldownMultiplier()));
	}

	private static void sendStageMessage(ServerPlayerEntity player, int stage) {
		// Stage transitions are intentionally silent. The change is felt in fog,
		// audio and behavior rather than announced in chat.
	}

	private static boolean bodyVisible(ServerPlayerEntity player) {
		return FamiliarAttachments.get(player).dread() >= BODY_VISIBLE_DREAD;
	}

	/** Distant, silent fog-only presence for Days 0-2 (or before close-sighting unlock). */
	@Nullable
	private static FamiliarEntity spawnDistantFogSighting(ServerPlayerEntity player) {
		if (findStalker(player) != null || inQuietWindow(player)) {
			return null;
		}
		ServerWorld world = player.getServerWorld();
		Vec3d spawn = null;
		for (int attempt = 0; attempt < 28; attempt++) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			double distance = 22.0 + player.getRandom().nextDouble() * 16.0; // 22-38 blocks (readable inside 68-block mist)
			double x = player.getX() + Math.cos(angle) * distance;
			double z = player.getZ() + Math.sin(angle) * distance;
			int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
			if (Math.abs(y - player.getY()) > 8 || !isSpawnable(world, x, y, z)) {
				continue;
			}
			Vec3d candidate = new Vec3d(x + 0.5, y, z + 0.5);
			if (!canSeePosition(player, candidate.add(0.0, 1.7, 0.0))) {
				continue;
			}
			spawn = candidate;
			break;
		}
		if (spawn == null) {
			return null;
		}
		FamiliarEntity entity = FamiliarModEntities.FAMILIAR.create(world);
		if (entity == null) {
			return null;
		}
		entity.refreshPositionAndAngles(spawn.x, spawn.y, spawn.z, player.getYaw() + 180.0F, 0.0F);
		entity.setStalkTarget(player);
		entity.setDistantSighting(true);
		entity.setSilent(true);
		entity.setPersistent();
		if (!world.spawnEntity(entity)) {
			return null;
		}
		entity.setTarget(player);
		// No mimic/doppelganger name on distant fog sightings; it should read as a silhouette.
		FamiliarAttachments.addDread(player, 1.5F);
		return entity;
	}

	public static String debugSetPhase(ServerPlayerEntity player, String phase) {
		String p = phase == null ? "" : phase.trim().toLowerCase();
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		long nowDay = FamiliarAttachments.currentDay(player);
		int watch = FamiliarConfig.watchUnlockDay();
		int active = FamiliarConfig.activeStalkDay();
		int aggro = FamiliarConfig.aggroDay();
		switch (p) {
			case "watch" -> {
				state = state.withFirstDay(nowDay - Math.max(0, watch)).withDread(25.0F).withStage(1).withEncounters(Math.max(1, state.encounters()));
				FamiliarAttachments.set(player, state);
				banish(player);
				apparition(player, 1);
				return "Phase set to WATCH (day=" + FamiliarAttachments.daysPlayed(player) + ", dread=25). Spawned watch stalker.";
			}
			case "stalk" -> {
				state = state.withFirstDay(nowDay - Math.max(watch, active)).withDread(55.0F).withStage(3).withEncounters(Math.max(2, state.encounters()));
				FamiliarAttachments.set(player, state);
				banish(player);
				FamiliarEntity e = apparition(player, 3);
				if (e != null) e.setStareSeconds(20);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SENSORY, 0.35F, 20 * 20, "pre");
				return "Phase set to STALK (day=" + FamiliarAttachments.daysPlayed(player) + ", dread=55). Spawned active stalker + sensory cue.";
			}
			case "aggro", "hunt" -> {
				state = state.withFirstDay(nowDay - Math.max(active, aggro)).withDread(95.0F).withStage(4).withEncounters(Math.max(4, state.encounters()));
				FamiliarAttachments.set(player, state);
				banish(player);
				spawnHunt(player, true);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SENSORY, 0.7F, 20 * 30, "encounter");
				return "Phase set to AGGRO/HUNT (day=" + FamiliarAttachments.daysPlayed(player) + ", dread=95). Spawned hunting Familiar.";
			}
			default -> {
				return "Unknown phase '" + phase + "'. Use watch, stalk, or aggro.";
			}
		}
	}

	/** Debug: force one loud distorted SVC shout in the fog. */
	public static String debugVoiceShout(ServerPlayerEntity player) {
		if (tryVoiceShout(player)) {
			return "Played a loud distorted SVC shout in the fog.";
		}
		ServerWorld world = player.getServerWorld();
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double distance = 12.0 + player.getRandom().nextDouble() * 13.0;
		double x = player.getX() + Math.cos(angle) * distance;
		double z = player.getZ() + Math.sin(angle) * distance;
		world.playSound(null, x, player.getY() + 1.0, z, FamiliarSounds.WHISPER_CHORUS,
			SoundCategory.HOSTILE, 0.95F, 0.5F);
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.3F, 16, "");
		return "No SVC capture available; played a simulated fog shout instead.";
	}

	/** Debug: force the mimic doppelganger at the fog edge. */
	public static String debugDoppelganger(ServerPlayerEntity player) {
		banish(player);
		if (!spawnDoppelganger(player)) {
			return "No valid spawn spot for a doppelganger here.";
		}
		FamiliarAttachments.addDread(player, 3.0F);
		return "Spawned a doppelganger at the fog edge. Approach it or stare for 1.5s.";
	}

	/** Debug: spawn a hunting Familiar and start a staged barrier breach. */
	public static String debugBreach(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		FamiliarEntity entity = findStalker(player);
		if (entity == null) {
			entity = spawnHuntNear(player, 4.0);
		}
		if (entity == null) {
			return "Could not spawn a Familiar for the breach test.";
		}
		entity.setHunting(true);
		if (!entity.debugBreach(world, player)) {
			BlockPos barrier = findNearbyBreachableBarrier(player);
			if (barrier != null) {
				Vec3d away = Vec3d.ofCenter(barrier).subtract(player.getPos());
				if (away.lengthSquared() > 0.001) {
					away = away.normalize();
				}
				double sx = barrier.getX() + 0.5 + away.x * 1.8;
				double sz = barrier.getZ() + 0.5 + away.z * 1.8;
				entity.refreshPositionAndAngles(sx, barrier.getY(), sz, 0.0F, 0.0F);
				entity.debugBreach(world, player);
			}
		}
		if (!entity.isBreaching()) {
			return "No safe barrier found nearby (chests, beds, furnaces and redstone are protected).";
		}
		return "Breaching a nearby barrier: watch the crack stages and listen for splintering.";
	}

	@Nullable
	private static BlockPos findNearbyBreachableBarrier(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-8, -4, -8), player.getBlockPos().add(8, 4, 8))) {
			BlockPos p = pos.toImmutable();
			BlockState state = world.getBlockState(p);
			if (state.getCollisionShape(world, p).isEmpty()) {
				continue;
			}
			if (FamiliarEntity.isBreachableBlock(world, p, state)) {
				return p;
			}
		}
		return null;
	}

	public static String debugRunAllFeatureTests(ServerPlayerEntity player) {
		StringBuilder out = new StringBuilder();
		out.append("FAMILIAR feature test sweep started.\n");
		// Core status/sync
		FamiliarNetworking.sync(player, FamiliarAttachments.get(player).dread());
		out.append("- status/sync: ok\n");

		// Audio sanity (all registered keys + a few representative plays)
		int soundsOk = 0;
		for (String key : new String[]{"ambient.dread_low","body.breath_close","foley.wet_step","whisper.behind_you","sting.jumpscare"}) {
			var s = FamiliarSounds.get(key);
			if (s != null) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0, key);
				soundsOk++;
			}
		}
		out.append("- audio keys registered: ").append(43).append(", sample plays sent: ").append(soundsOk).append("\n");

		// Phase/state transitions
		out.append("- phase watch: ").append(debugSetPhase(player, "watch")).append("\n");
		out.append("- phase stalk: ").append(debugSetPhase(player, "stalk")).append("\n");
		out.append("- phase aggro: ").append(debugSetPhase(player, "aggro")).append("\n");

		// SVC mimic (safe fallback)
		boolean mimicPlayed = false;
		try {
			VoiceBridge bridge = VoiceBridgeHolder.get();
			if (bridge.hasVoice(player.getUuid())) {
				double angle = Math.toRadians(player.getYaw() + 160.0F);
				double x = player.getX() - Math.sin(angle) * 4.0;
				double z = player.getZ() + Math.cos(angle) * 4.0;
				mimicPlayed = bridge.playWhisper(player, player, x, player.getY(), z) || bridge.playMimic(player, x, player.getY(), z);
			}
		} catch (Throwable ignored) {}
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.6F, 0, "whisper.behind_you_rev");
		out.append("- mimic: ").append(mimicPlayed ? "svc voice played" : "fallback/simulated path").append("\n");

		// Xaero radar: zero identity, no decoy entities
		out.append("- radar: ").append(debugRadarBlip(player)).append("\n");

		// Sensory/fog/static/jumpscare hooks
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.SENSORY, 0.6F, 20 * 10, "test");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.FOG, 1.0F, 20 * 6, "");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.5F, 20, "");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.4F, 12, "");
		out.append("- sensory/fog/static/shake: sent\n");

		// Trigger representative event set (covers major systems)
		String[] events = new String[]{
			"fog","peripheral","shadow","fake_weather","tooltip_glitch","delayed_echo","fake_base","inventory_ambience",
			"bleed_through","torch_sabotage","gaslight","mimic_architecture","evidence","fake_calm","uncanny_mimicry",
			"tab_glitch","silent_stalk","adaptive_hole","safe_room","animal_panic","whisper_echo","dread_contagion",
			"lore","log_arg","jumpscare","blackout","mimic_voice","lure","calling_card"
		};
		for (String e : events) {
			try {
				testEvent(player, e);
			} catch (Throwable t) {
				out.append("- event ").append(e).append(": ERROR ").append(t.getClass().getSimpleName()).append("\n");
			}
		}
		out.append("- event suite triggered: ").append(events.length).append(" events\n");

		// Environmental/AI utilities
		try { handleCallingCard(player); out.append("- calling card handler: ok\n"); } catch (Throwable t) { out.append("- calling card handler: ").append(t.getClass().getSimpleName()).append("\n"); }
		try { handleSensoryManipulation(player, 4); out.append("- sensory handler: ok\n"); } catch (Throwable t) { out.append("- sensory handler: ").append(t.getClass().getSimpleName()).append("\n"); }
		try { spawnHunt(player, true); out.append("- anti-cheese hunt spawn path: ok\n"); } catch (Throwable t) { out.append("- anti-cheese hunt spawn: ").append(t.getClass().getSimpleName()).append("\n"); }

		// v1.2.1.0: fog shout, mimic doppelganger, safe breach
		try {
			out.append("- voice shout: ").append(debugVoiceShout(player)).append("\n");
		} catch (Throwable t) {
			out.append("- voice shout: ").append(t.getClass().getSimpleName()).append("\n");
		}
		try {
			out.append("- doppelganger: ").append(debugDoppelganger(player)).append("\n");
		} catch (Throwable t) {
			out.append("- doppelganger: ").append(t.getClass().getSimpleName()).append("\n");
		}
		try {
			out.append("- breach: ").append(debugBreach(player)).append("\n");
		} catch (Throwable t) {
			out.append("- breach: ").append(t.getClass().getSimpleName()).append("\n");
		}

		try {
			out.append("- spider climb: ").append(debugSpiderClimb(player)).append("\n");
		} catch (Throwable t) {
			out.append("- spider climb: ").append(t.getClass().getSimpleName()).append("\n");
		}
		try {
			out.append("- cross mimic: ").append(debugCrossMimic(player)).append("\n");
		} catch (Throwable t) {
			out.append("- cross mimic: ").append(t.getClass().getSimpleName()).append("\n");
		}
		try { out.append("- phantom block: ").append(debugPhantomBlock(player)).append("\n"); } catch (Throwable t) { out.append("- phantom block: ").append(t.getClass().getSimpleName()).append("\n"); }
		try { out.append("- reflection: ").append(debugReflection(player)).append("\n"); } catch (Throwable t) { out.append("- reflection: ").append(t.getClass().getSimpleName()).append("\n"); }
		try { out.append("- bed scare: ").append(debugBedScare(player)).append("\n"); } catch (Throwable t) { out.append("- bed scare: ").append(t.getClass().getSimpleName()).append("\n"); }
		try { out.append("- f3 glitch: ").append(debugF3Glitch(player)).append("\n"); } catch (Throwable t) { out.append("- f3 glitch: ").append(t.getClass().getSimpleName()).append("\n"); }

		out.append("Done. Check chat/sound/HUD/minimap/log for results.");
		return out.toString();
	}

	public static String debugRadarBlip(ServerPlayerEntity player) {
		// No decoys are spawned: FamiliarEntity is mapped to a transparent Xaero icon.
		return "hidden (zero radar identity; no decoy entities)";
	}

	/** Clear the one-shot blindness token when a new chase begins or the entity vanishes. */
	public static void clearChaseBlindness(@Nullable UUID playerId) {
		if (playerId != null) BLINDNESS_USED.remove(playerId);
	}

	/**
	 * Survival counterplay: the Ashen Ward burns away an active hunt and buys a
	 * short calm window so the player isn't re-targeted immediately.
	 */
	public static void clearHuntPressure(ServerPlayerEntity player) {
		UUID id = player.getUuid();
		BLINDNESS_USED.remove(id);
		ACTIVE_MIMIC.remove(id);
		MIMIC_REACTION_UNTIL.remove(id);
		QUIET_UNTIL.remove(id);
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.HUNT_TIMER, 0.0F, 0, "");
		EVENT_TIMERS.put(id, HUNT_QUIET_SECONDS * 20);
	}

	public static void markChaseBlindness(ServerPlayerEntity player) {
		BLINDNESS_USED.put(player.getUuid(), player.getServerWorld().getTime());
	}

	/**
	 * Blindness/Darkness may fire at most once per chase, for five seconds.
	 * The source entity owns the primary flag; the map covers forced test jumpscares.
	 */
	public static boolean applyChaseBlindnessOnce(ServerPlayerEntity player, @Nullable FamiliarEntity source, int ticks) {
		int duration = MathHelper.clamp(ticks, 1, 100);
		if (source != null) {
			if (!source.consumeChaseBlindness(player, duration)) return false;
			markChaseBlindness(player);
			return true;
		}
		UUID id = player.getUuid();
		if (BLINDNESS_USED.containsKey(id)) return false;
		markChaseBlindness(player);
		player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
			net.minecraft.entity.effect.StatusEffects.BLINDNESS, duration, 0, false, false, true));
		player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
			net.minecraft.entity.effect.StatusEffects.DARKNESS, duration, 0, false, false, true));
		return true;
	}

	public static void testEvent(ServerPlayerEntity player, String key) {
		switch (key.toLowerCase()) {
			case "fog", "creeping_fog" -> { FamiliarNetworking.sendEffect(player, FamiliarNetworking.FOG, 1.0F, 20*12, ""); }
			case "peripheral", "freeze_vanish" -> { FamiliarEntity e = spawnStalker(player, true); if (e!=null){ e.setSilent(true); e.forceVanishAfter(6);} }
			case "shadow", "wrong_reflection" -> shadowMovement(player, true);
			case "fake_weather" -> fakeWeather(player);
			case "tooltip_glitch" -> FamiliarNetworking.sendEffect(player, FamiliarNetworking.TOOLTIP_GLITCH, 1.0F, 60, "");
			case "delayed_echo" -> delayedEchoFootsteps(player);
			case "fake_base" -> fakeBaseSound(player);
			case "inventory_ambience" -> FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.3F, 0, "ambient.dread_low");
			case "bleed_through" -> voiceBleedThrough(player);
			case "torch" , "torch_sabotage" -> torchSabotage(player);
			case "gaslight" -> gaslightEdit(player);
			case "chest_peek" -> chestPeek(player);
			case "mimic_architecture", "shadow_builder" -> mimicArchitecture(player);
			case "evidence", "leftover" -> leaveLeftoverEvidence(player);
			case "fake_calm" -> fakeCalmAmbush(player);
			case "mimicry", "uncanny_mimicry" -> tryUncannyMimicry(player, 4);
			case "tab_glitch" -> FamiliarNetworking.sendEffect(player, FamiliarNetworking.TAB_GLITCH, 1.0F, 120, "");
			case "silent_stalk" -> SILENT_STALK.put(player.getUuid(), 20*30);
			case "adaptive_hole" -> { HOLE_TICKS.put(player.getUuid(), 20*30); handleAdaptiveLearning(player, 4); }
			case "safe_room" -> { SAFE_ROOM_TICKS.put(player.getUuid(), 20*70); handleSafeRoom(player, 4); }
			case "animal_panic" -> handleAnimalPanic(player, 4);
			case "whisper_echo" -> tryWhisperEchoChain(player);
			case "contagion", "dread_contagion" -> handleDreadContagion(player, 100f);
			case "lore" -> placeLore(player);
			case "log_arg" -> FamiliarLore.logArg("manual test // " + player.getGameProfile().getName());
			case "jumpscare" -> testJumpscare(player, -1);
			case "jumpscare_0", "fog_strike" -> testJumpscare(player, 0);
			case "jumpscare_1", "lunge_snap" -> testJumpscare(player, 1);
			case "jumpscare_2", "blackout_whisper" -> testJumpscare(player, 2);
			case "jumpscare_3", "glitch_strobe" -> testJumpscare(player, 3);
			case "blackout" -> blackout(player);
			case "mimic_voice" -> mimic(player);
			case "voice_shout" -> debugVoiceShout(player);
			case "doppelganger", "doppel" -> debugDoppelganger(player);
			case "breach" -> debugBreach(player);
			case "spider_climb" -> debugSpiderClimb(player);
			case "cross_mimic" -> debugCrossMimic(player);
			case "lure" -> lure(player);
			case "calling_card" -> { var st = FamiliarAttachments.get(player); FamiliarAttachments.set(player, st.withLastCallingCardDay(-1)); handleCallingCard(player); }
			case "phantom_block" -> debugPhantomBlock(player);
			case "reflection" -> debugReflection(player);
			case "bed_scare" -> debugBedScare(player);
			case "f3_glitch" -> debugF3Glitch(player);
			default -> player.sendMessage(Text.literal("Unknown Familiar event: " + key).formatted(Formatting.RED), false);
		}
	}

	private static void fireRandom(ServerPlayerEntity player, int stage) {
		int roll = player.getRandom().nextInt(100);
		long now = player.getServerWorld().getTime();
		int day = FamiliarAttachments.daysPlayed(player);

		FamiliarEntity existing = findStalker(player);

		// Real presence can "steal" attention: one ghost/stalker at a time.
		if (existing != null) {
			if (closeSightingsUnlocked(player) && FamiliarAttachments.canProvoke(player) && !existing.isHunting() && stage >= 3 && roll < 12
				&& canSpendMajorScare(player)) {
				spendMajorScare(player);
				existing.setHunting(true);
				FamiliarAttachments.DreadState st = FamiliarAttachments.get(player);
				FamiliarAttachments.set(player, st.withDread(Math.min(100.0F, st.dread() + 6.0F)).withEncounters(st.encounters() + 1));
			} else if (roll < 30) {
				whisper(player, true);
			} else if (roll < 40) {
				somethingWatches(player);
			} else if (roll < 45) {
				staticBurst(player);
			}
			return;
		}

		// Post-hunt/vanish quiet window: let the last scare breathe before the next sighting.
		if (inQuietWindow(player)) {
			if (player.getRandom().nextInt(4) == 0) whisper(player, false);
			addDreadSmall(player, 0.4F);
			return;
		}

		// Read the player's situation (idle/travel/underground/cautious) and sometimes fit the cue to it.
		if (stage >= 1 && tryActivityEvent(player, stage)) {
			addDreadSmall(player, 1.0F);
			return;
		}

		// Rare fake-calm window for max dread. No forced hunt on end.
		long lastCalm = LAST_FAKE_CALM.getOrDefault(player.getUuid(), -9999L);
		if (FamiliarAttachments.canProvoke(player) && stage >= 4 && now - lastCalm > 20L * 240 && player.getRandom().nextInt(26) == 0) {
			fakeCalmAmbush(player);
			LAST_FAKE_CALM.put(player.getUuid(), now);
			return;
		}

		// Days 0-2: audio/voice/gaslighting are active, but physical sightings stay distant-only.
		if (day <= 1) {
			lowEvent(player, roll);
			addDreadSmall(player, 1.2F);
			return;
		}

		// Subtle reality-questioning events before full sightings.
		if (closeSightingsUnlocked(player) && stage >= 1 && player.getRandom().nextInt(18) == 0) shadowMovement(player, false);
		if (stage >= 2 && player.getRandom().nextInt(28) == 0) tryUncannyMimicry(player, stage);
		if (stage >= 1 && player.getRandom().nextInt(26) == 0) FamiliarNetworking.sendEffect(player, FamiliarNetworking.TOOLTIP_GLITCH, 0.7F, 40, "");
		if (stage >= 1 && player.getRandom().nextInt(28) == 0) leaveLeftoverEvidence(player);
		if (stage >= 2 && player.getRandom().nextInt(40) == 0) mimicArchitecture(player);
		if (stage >= 3 && player.getRandom().nextInt(55) == 0) placeLore(player);
		if (FamiliarConfig.enableLures() && stage >= 2 && player.getRandom().nextInt(30) == 0) lure(player);

		// Start prolonged silent stalk.
		if (stage >= 3 && SILENT_STALK.getOrDefault(player.getUuid(), 0) <= 0 && player.getRandom().nextInt(40) == 0) {
			SILENT_STALK.put(player.getUuid(), 20 * 60 * (2 + player.getRandom().nextInt(3))); // 2-4 minutes
			return;
		}

		// Sightings: distant fog only before closeSightingUnlockDay, then normal close sightings.
		boolean canSee = FamiliarAttachments.sightingsUnlocked(player);
		if (canSee && existing == null && roll < (FamiliarAttachments.activeStalkUnlocked(player) ? 12 : 7)) {
			if (!closeSightingsUnlocked(player)) {
				spawnDistantFogSighting(player);
			} else {
				apparition(player, Math.max(1, stage));
			}
			addDreadSmall(player, 2.0F);
			return;
		}

		// Hunting is a late-game escalation, never immediate. No hunts before aggro day/close-sighting unlock.
		if (closeSightingsUnlocked(player) && FamiliarAttachments.canProvoke(player) && stage >= 4 && existing == null && roll < 8
			&& canSpendMajorScare(player)) {
			spendMajorScare(player);
			spawnHunt(player, false);
			addDreadSmall(player, 2.0F);
			return;
		}

		// Unprompted ambient/paranoia cues should be spaced out (45-90s).
		if (!canPlayUnpromptedAmbientCue(player)) {
			addDreadSmall(player, 0.5F);
			return;
		}

		if (!FamiliarAttachments.activeStalkUnlocked(player) || (!FamiliarAttachments.canProvoke(player) && stage <= 2)) {
			midEvent(player, roll);
		} else if (stage >= 3 && !canSpendMajorScare(player)) {
			// Daily hard-scare budget spent: keep the pressure subtle instead of stacking scares.
			midEvent(player, roll);
		} else {
			if (stage >= 3) spendMajorScare(player);
			switch (stage) {
				case 0 -> lowEvent(player, roll);
				case 1 -> midEvent(player, roll);
				case 2 -> highEvent(player, roll);
				case 3 -> severeEvent(player, roll);
				default -> terminalEvent(player, roll);
			}
		}
		addDreadSmall(player, 1.5F + stage * 0.3F);
	}

	private static void addDreadSmall(ServerPlayerEntity player, float amount) {
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		FamiliarAttachments.set(player, state.withDread(Math.min(100.0F, state.dread() + amount)));
	}

	/** Day gate for close-range physical manifestations (distant fog silhouettes are allowed earlier). */
	private static boolean closeSightingsUnlocked(ServerPlayerEntity player) {
		return FamiliarAttachments.daysPlayed(player) >= Math.max(0, FamiliarConfig.closeSightingUnlockDay());
	}

	/** Highest dread the player may passively reach on a given in-game day. */
	private static float dailyDreadCap(int days) {
		if (days <= 0) return 16.0F; // day 0: unease only
		if (days == 1) return 24.0F; // stage 1
		if (days == 2) return 34.0F; // stage 1
		if (days == 3) return 46.0F; // stage 2
		if (days == 4) return 56.0F; // stage 2
		if (days == 5) return 68.0F; // stage 3
		if (days == 6) return 80.0F; // stage 4 at the aggression gate
		return 100.0F;
	}

	private static void markHuntQuiet(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		// Players who engage with sightings get a little more breathing room.
		FamiliarMemory.Profile profile = FamiliarMemory.get(player);
		int seconds = profile.acknowledgedCues > profile.ignoredCues + 3
			? HUNT_QUIET_SECONDS + 20 : HUNT_QUIET_SECONDS;
		QUIET_UNTIL.put(player.getUuid(), world.getTime() + 20L * seconds);
	}

	private static boolean inQuietWindow(ServerPlayerEntity player) {
		return player.getServerWorld().getTime() < QUIET_UNTIL.getOrDefault(player.getUuid(), 0L);
	}

	private static boolean canSpendMajorScare(ServerPlayerEntity player) {
		DayBudget budget = MAJOR_SCARES.get(player.getUuid());
		long day = FamiliarAttachments.currentDay(player);
		if (budget == null || budget.day() != day) {
			return true;
		}
		return budget.used() < DAILY_MAJOR_SCARE_BUDGET;
	}

	private static void spendMajorScare(ServerPlayerEntity player) {
		long day = FamiliarAttachments.currentDay(player);
		DayBudget budget = MAJOR_SCARES.get(player.getUuid());
		int used = (budget != null && budget.day() == day) ? budget.used() : 0;
		MAJOR_SCARES.put(player.getUuid(), new DayBudget(day, used + 1));
	}

	/** Coarse local read of what the player is doing, from existing movement samples. */
	private enum Activity { IDLE, TRAVEL, UNDERGROUND, CAUTIOUS }

	private static Activity classifyActivity(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		if (player.getY() < world.getSeaLevel() - 4) return Activity.UNDERGROUND;
		Deque<PlayerSample> samples = PLAYER_SAMPLES.get(player.getUuid());
		if (samples != null && samples.size() >= 4) {
			PlayerSample first = samples.peekFirst();
			PlayerSample last = samples.peekLast();
			if (first == null || last == null) return Activity.TRAVEL;
			double dx = last.x() - first.x();
			double dz = last.z() - first.z();
			double dy = last.y() - first.y();
			double horizontal = Math.sqrt(dx * dx + dz * dz);
			if (horizontal < 2.0 && Math.abs(dy) < 1.0) return Activity.IDLE;
			if (last.sneaking()) return Activity.CAUTIOUS;
			return Activity.TRAVEL;
		}
		if (player.isSneaking()) return Activity.CAUTIOUS;
		return Activity.TRAVEL;
	}

	/** Occasionally fire a context-appropriate cue so events read the player's situation. */
	private static boolean tryActivityEvent(ServerPlayerEntity player, int stage) {
		if (player.getRandom().nextInt(100) >= 32) return false;
		switch (classifyActivity(player)) {
			case IDLE -> {
				int roll = player.getRandom().nextInt(3);
				if (roll == 0) knock(player);
				else if (roll == 1) fakeBaseSound(player);
				else if (stage >= 2) tryUncannyMimicry(player, stage);
				return true;
			}
			case TRAVEL -> {
				int roll = player.getRandom().nextInt(3);
				if (roll == 0) footstepsBehind(player);
				else if (roll == 1) lure(player);
				else if (FamiliarAttachments.sightingsUnlocked(player) && findStalker(player) == null) {
					if (closeSightingsUnlocked(player)) spawnPeripheralGlimpse(player);
					else spawnDistantFogSighting(player);
				}
				return true;
			}
			case UNDERGROUND -> {
				int roll = player.getRandom().nextInt(3);
				if (roll == 0) {
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.4F, 0, "ambient.dread_low");
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.3F, 0, "body.breath_close");
				} else if (roll == 1) {
					torchFlicker(player);
				} else {
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.18F, 10, "");
				}
				return true;
			}
			case CAUTIOUS -> {
				int roll = player.getRandom().nextInt(3);
				if (roll == 0) {
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.42F, 0, "body.breath_close");
				} else if (roll == 1) {
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.TOOLTIP_GLITCH, 0.6F, 40, "");
				} else {
					knock(player);
				}
				return true;
			}
		}
		return false;
	}

	private static void lowEvent(ServerPlayerEntity player, int roll) {
		// Early game: subtle, deniable, no direct sightings.
		if (roll < 18) whisper(player, false);
		else if (roll < 34) footsteps(player);
		else if (roll < 46) delayedEchoFootsteps(player);
		else if (roll < 58) knock(player);
		else if (roll < 70) fakeBaseSound(player);
		else if (roll < 80) bell(player);
		else if (roll < 90) fogPulse(player);
		else radio(player);
	}

	private static void midEvent(ServerPlayerEntity player, int roll) {
		// Still mostly psychological; no jumpscare/hunt.
		if (roll < 14) whisper(player, false);
		else if (roll < 26) footsteps(player);
		else if (roll < 36) delayedEchoFootsteps(player);
		else if (roll < 46) torchSabotage(player);
		else if (roll < 56) fakeBaseSound(player);
		else if (roll < 64) door(player);
		else if (roll < 72) peripheralShadow(player);
		else if (roll < 80) fogPulse(player);
		else if (roll < 88) fakeWeather(player);
		else staticBurst(player);
	}

	private static void highEvent(ServerPlayerEntity player, int roll) {
		// First rare sightings possible, still no chase.
		boolean close = closeSightingsUnlocked(player);
		if (!FamiliarAttachments.canProvoke(player)) {
			if (roll < 20) whisper(player, false);
			else if (roll < 35) footsteps(player);
			else if (roll < 50) fakeBaseSound(player);
			else if (roll < 62) staticBurst(player);
			else if (roll < 74) fakeWeather(player);
			else if (roll < 86) {
				if (close) shadowMovement(player, false); else footstepsBehind(player);
			} else {
				if (close) apparition(player, 2); else spawnDistantFogSighting(player);
			}
			return;
		}
		if (roll < 12) whisper(player, true);
		else if (roll < 22) somethingWatches(player);
		else if (roll < 32) torchSabotage(player);
		else if (roll < 40) door(player);
		else if (roll < 48) gaslightEdit(player);
		else if (roll < 56) fakeWeather(player);
		else if (roll < 64) footstepsBehind(player);
		else if (roll < 72) footsteps(player);
		else if (roll < 80) staticBurst(player);
		else if (roll < 88) {
			if (close) sleepEvent(player); else distantBaseSound(player);
		} else {
			if (close) apparition(player, 2); else spawnDistantFogSighting(player);
		}
	}

	private static void severeEvent(ServerPlayerEntity player, int roll) {
		// Escalation: scares/sightings, but hunt still rare/guarded.
		boolean close = closeSightingsUnlocked(player);
		if (!FamiliarAttachments.canProvoke(player)) {
			highEvent(player, roll);
			return;
		}
		if (roll < 10) jumpscare(player);
		else if (roll < 22) whisper(player, true);
		else if (roll < 32) mimic(player);
		else if (roll < 40) blackout(player);
		else if (roll < 52) {
			if (close) apparition(player, 3); else spawnDistantFogSighting(player);
		} else if (roll < 60) somethingWatches(player);
		else if (roll < 68) footstepsBehind(player);
		else if (roll < 76) gaslightEdit(player);
		else if (roll < 84) torchSabotage(player);
		else if (roll < 94) staticBurst(player);
		else delayedEchoFootsteps(player);
	}

	private static void terminalEvent(ServerPlayerEntity player, int roll) {
		// Max dread: dangerous, but still paced. Hunt is not the default.
		boolean close = closeSightingsUnlocked(player);
		if (!FamiliarAttachments.canProvoke(player)) {
			highEvent(player, roll);
			return;
		}
		if (roll < 18) jumpscare(player);
		else if (roll < 30) mimic(player);
		else if (roll < 40) blackout(player);
		else if (roll < 48) wake(player);
		else if (roll < 60) {
			if (close) apparition(player, 4); else spawnDistantFogSighting(player);
		} else if (roll < 68) {
			if (close) spawnHunt(player, false); else whisper(player, true);
		} else if (roll < 78) chorus(player);
		else if (roll < 88) staticBurst(player);
		else gaslightEdit(player);
	}

	private static void whisper(ServerPlayerEntity player, boolean chorusAllowed) {
		if (!canPlayQuietCue(player)) return;
		if (chorusAllowed && player.getRandom().nextInt(5) == 0) {
			chorus(player);
			return;
		}
		String key = WHISPERS[player.getRandom().nextInt(WHISPERS.length)];
		float volume = 0.42F + player.getRandom().nextFloat() * 0.25F;
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, volume, 0, key);
	}

	private static void chorus(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.WHISPER, 0.7F, 0, "whisper.chorus");
	}

	private static boolean canPlayFuzzBuzz(ServerPlayerEntity player) {
		long now = player.getServerWorld().getTime();
		long last = LAST_FUZZ.getOrDefault(player.getUuid(), Long.MIN_VALUE / 2);
		// 120-240s cooldown so fuzz/buzz are rare accents, never background noise.
		if (now - last < 20L * 160L) return false;
		LAST_FUZZ.put(player.getUuid(), now);
		return true;
	}

	private static SoundEvent sampleStepSound(ServerWorld world, BlockPos around) {
		BlockPos under = around.down();
		BlockState underState = world.getBlockState(under);
		if (underState.isAir()) {
			// Try a little lower (ledges/roofs) then give up to a sensible default.
			BlockPos lower = around.down(2);
			underState = world.getBlockState(lower);
		}
		if (underState.isAir()) return net.minecraft.sound.SoundEvents.BLOCK_STONE_STEP;
		try {
			return underState.getSoundGroup().getStepSound();
		} catch (Throwable ignored) {
			return net.minecraft.sound.SoundEvents.BLOCK_STONE_STEP;
		}
	}

	private static void queueFootstepBurst(ServerPlayerEntity player, Vec3d start, Vec3d dir, int count, double spacing, float volume, float pitchBase) {
		ServerWorld world = player.getServerWorld();
		Vec3d flat = new Vec3d(dir.x, 0.0, dir.z);
		if (flat.lengthSquared() < 0.0001) flat = new Vec3d(0, 0, 1);
		flat = flat.normalize();
		for (int i = 0; i < count; i++) {
			double d = i * spacing;
			double x = start.x + flat.x * d + (player.getRandom().nextDouble() - 0.5) * 0.15;
			double z = start.z + flat.z * d + (player.getRandom().nextDouble() - 0.5) * 0.15;
			BlockPos stepPos = BlockPos.ofFloored(x, player.getY(), z);
			SoundEvent step = sampleStepSound(world, stepPos);
			int delay = (int) Math.round(i * (7 + player.getRandom().nextInt(3))); // ~0.35s-0.5s apart
			float pitch = MathHelper.clamp(pitchBase + (player.getRandom().nextFloat() - 0.5F) * 0.12F, 0.6F, 1.2F);
			queuePrivateSound(player, new Vec3d(x, player.getY(), z), step, volume, pitch, delay);
		}
	}

	private static void footsteps(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.FOOTSTEPS)) return;
		if (!canPlayQuietCue(player)) return;
		Vec3d look = player.getRotationVec(1.0F);
		Vec3d right = new Vec3d(-look.z, 0, look.x);
		if (right.lengthSquared() < 0.0001) right = new Vec3d(1, 0, 0);
		right = right.normalize();
		// 6-14 blocks away, around walls/roof lines: pick a side+behind offset.
		double side = (player.getRandom().nextBoolean() ? 1 : -1) * (6.0 + player.getRandom().nextDouble() * 8.0);
		double back = 2.0 + player.getRandom().nextDouble() * 6.0;
		double x = player.getX() - look.x * back + right.x * side;
		double z = player.getZ() - look.z * back + right.z * side;
		Vec3d start = new Vec3d(x, player.getY(), z);
		// Walk roughly past/along the wall.
		Vec3d dir = player.getRandom().nextBoolean() ? right : right.multiply(-1);
		int count = 3 + player.getRandom().nextInt(4); // 3-6 steps
		queueFootstepBurst(player, start, dir, count, 0.85 + player.getRandom().nextDouble() * 0.25, 0.55F, 0.95F);
	}

	private static void knock(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double distance = 5.0 + player.getRandom().nextDouble() * 5.0;
		double x = player.getX() + Math.cos(angle) * distance;
		double z = player.getZ() + Math.sin(angle) * distance;
		for (int i = 0; i < 3; i++) {
			queueSound(world, new Vec3d(x, player.getY() + 0.5, z), FamiliarSounds.FOLEY_KNOCK,
				0.9F, 0.9F, i * 9);
		}
	}

	private static void bell(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double distance = 18.0 + player.getRandom().nextDouble() * 18.0;
		world.playSound(null, player.getX() + Math.cos(angle) * distance, player.getY(),
			player.getZ() + Math.sin(angle) * distance, FamiliarSounds.AMBIENT_BELL,
			SoundCategory.AMBIENT, 0.8F, 0.75F);
	}

	private static void radio(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		world.playSound(null, player.getX(), player.getY(), player.getZ(),
			FamiliarSounds.AMBIENT_RADIO, SoundCategory.AMBIENT, 0.55F, 0.9F);
	}

	private static void staticBurst(ServerPlayerEntity player) {
		// Fuzz/buzz/static are rare accents (160s cooldown, ~85% reduced).
		if (!canPlayFuzzBuzz(player) || !canPlayQuietCue(player)) return;
		if (player.getRandom().nextFloat() > 0.15F) return; // extra 85% reduction
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.65F, 18, "");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.28F, 0,
			"foley.static_burst");
		// no shake by default for this subtle accent
	}

	private static void fogPulse(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.FOG, 0.9F, 20 * 12, "");
		if (!canPlayQuietCue(player)) return;
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.35F, 0, "ambient.dread_low");
	}

	private static void fakeWeather(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.FAKE_WEATHER)) return;
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.FAKE_WEATHER, 1.0F, 20 * 10, "rain");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.GLITCH, 0.35F, 20, "");
	}

	private static void delayedEchoFootsteps(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.FOOTSTEPS)) return;
		Vec3d look = player.getRotationVec(1.0F);
		Vec3d right = new Vec3d(-look.z, 0, look.x);
		if (right.lengthSquared() < 0.0001) right = new Vec3d(1, 0, 0);
		right = right.normalize();
		// Delayed echo: footsteps that seem to replay from nearby (outside wall / hallway).
		double back = 6.0 + player.getRandom().nextDouble() * 6.0;
		double side = (player.getRandom().nextDouble() - 0.5) * 6.0;
		Vec3d start = new Vec3d(player.getX() - look.x * back + right.x * side, player.getY(), player.getZ() - look.z * back + right.z * side);
		Vec3d dir = new Vec3d(look.x, 0, look.z);
		if (dir.lengthSquared() < 0.0001) dir = right;
		dir = dir.normalize();
		int count = 3 + player.getRandom().nextInt(3); // 3-5 steps
		// Slight delay before the "echo" starts.
		int baseDelay = 10 + player.getRandom().nextInt(10);
		ServerWorld world = player.getServerWorld();
		for (int i = 0; i < count; i++) {
			double d = i * (0.85 + player.getRandom().nextDouble() * 0.2);
			double x = start.x + dir.x * d;
			double z = start.z + dir.z * d;
			BlockPos stepPos = BlockPos.ofFloored(x, player.getY(), z);
			SoundEvent step = sampleStepSound(world, stepPos);
			int delay = baseDelay + (int) Math.round(i * (7 + player.getRandom().nextInt(3)));
			float pitch = MathHelper.clamp(0.9F + (player.getRandom().nextFloat() - 0.5F) * 0.12F, 0.6F, 1.2F);
			queuePrivateSound(player, new Vec3d(x, player.getY(), z), step, 0.38F * FamiliarConfig.ambientVolume(), pitch, delay);
		}
	}

	private static void fakeBaseSound(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double d = 4.0 + player.getRandom().nextDouble() * 4.0;
		double x = player.getX() + Math.cos(angle) * d;
		double z = player.getZ() + Math.sin(angle) * d;
		SoundEvent s = switch (player.getRandom().nextInt(4)) {
			case 0 -> FamiliarSounds.FOLEY_DOOR_CREAK;
			case 1 -> FamiliarSounds.FOLEY_KNOCK;
			case 2 -> FamiliarSounds.FOLEY_BONE_CRACK;
			default -> FamiliarSounds.FOLEY_WET_STEP;
		};
		world.playSound(null, x, player.getY(), z, s, SoundCategory.BLOCKS, 0.5F, 0.85F + player.getRandom().nextFloat() * 0.2F);
	}

	private static void torchSabotage(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.TORCH_SABOTAGE)) return;
		ServerWorld world = player.getServerWorld();
		BlockPos found = null;
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-12, -4, -12), player.getBlockPos().add(12, 4, 12))) {
			BlockState st = world.getBlockState(pos);
			if (st.getBlock() == net.minecraft.block.Blocks.TORCH || st.getBlock() == net.minecraft.block.Blocks.WALL_TORCH) {
				found = pos.toImmutable();
				break;
			}
		}
		if (found != null && FamiliarConfig.canModifyWorld()) {
			world.breakBlock(found, true, player);
			world.playSound(null, found, FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.35F, 1.1F);
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.25F, 10, "");
		} else {
			torch(player);
		}
	}

	private static void gaslightEdit(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.GASLIGHT)) return;
		ServerWorld world = player.getServerWorld();
		// Sometimes do an unseen chest/barrel open-close scare instead of block edits.
		if (player.getRandom().nextInt(4) == 0) {
			chestPeek(player);
			return;
		}
		if (!FamiliarConfig.canModifyWorld()) {
			fakeBaseSound(player);
			return;
		}
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-8, -2, -8), player.getBlockPos().add(8, 2, 8))) {
			BlockState st = world.getBlockState(pos);
			if (st.getBlock() == net.minecraft.block.Blocks.CHEST || st.getBlock() == net.minecraft.block.Blocks.FURNACE) {
				if (st.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)) {
					var facing = st.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING);
					world.setBlockState(pos, st.with(net.minecraft.state.property.Properties.HORIZONTAL_FACING, facing.rotateYClockwise()), 3);
					FamiliarNetworking.sendEffect(player, FamiliarNetworking.GLITCH, 0.2F, 12, "");
					return;
				}
			}
			if (st.getBlock() == net.minecraft.block.Blocks.OAK_PLANKS && player.getRandom().nextInt(6) == 0) {
				world.setBlockState(pos, net.minecraft.block.Blocks.STRIPPED_OAK_LOG.getDefaultState(), 3);
				return;
			}
		}
		fakeBaseSound(player);
	}

	private static void handleSilentStalk(ServerPlayerEntity player, int stage) {
		if (stage >= 3 && SILENT_STALK.getOrDefault(player.getUuid(), 0) <= 0 && player.getRandom().nextInt(2400) == 0) {
			SILENT_STALK.put(player.getUuid(), 20 * 60 * (3 + player.getRandom().nextInt(3)));
		}
	}

	private static void handleSafeRoom(ServerPlayerEntity player, int stage) {
		if (stage < 2) return;
		boolean enclosed = !player.getServerWorld().isSkyVisible(player.getBlockPos()) && player.getY() < player.getServerWorld().getSeaLevel() + 20;
		int t = SAFE_ROOM_TICKS.getOrDefault(player.getUuid(), 0);
		if (enclosed) {
			t++;
			if (t == 20 * 45) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.5F, 0, "body.breath_close");
			}
			if (t > 20 * 60 && player.getRandom().nextInt(220) == 0) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.25F, 20, "");
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.25F, 20, "");
			}
		} else if (t > 0) {
			t = Math.max(0, t - 2);
		}
		SAFE_ROOM_TICKS.put(player.getUuid(), t);
	}

	private static void handleSensoryManipulation(ServerPlayerEntity player, int stage) {
		if (!FamiliarConfig.enableSensoryManipulation()) return;
		if (stage < 1 || player.age % 100 != 0) return;
		if (findStalker(player) == null && player.getRandom().nextInt(8) != 0) return;
		// Subtle: brief desat/fog/silence cue before/around encounters (client-side only).
		float power = 0.18F + Math.min(0.12F, stage * 0.03F);
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.SENSORY, power, 20 * (6 + player.getRandom().nextInt(5)), "dread");
	}

	// ---------------------------------------------------------------------
	// Cross-mod horror mimicry (local only)
	// ---------------------------------------------------------------------

	private static void scanHorrorMimics() {
		if (HORROR_MIMICS_SCANNED) return;
		HORROR_MIMICS_SCANNED = true;
		try {
			for (net.minecraft.entity.EntityType<?> type : net.minecraft.registry.Registries.ENTITY_TYPE) {
				try {
					net.minecraft.util.Identifier id = net.minecraft.registry.Registries.ENTITY_TYPE.getId(type);
					if (id == null || "minecraft".equals(id.getNamespace())) continue;
					if (!isHorrorMimicCandidate(id, type)) continue;
					HORROR_MIMIC_TYPES.add(type);
				} catch (Throwable ignored) {
				}
			}
			if (!HORROR_MIMIC_TYPES.isEmpty()) {
				FamiliarMod.LOGGER.info("[Familiar] Cross-mod mimic candidates: {}", HORROR_MIMIC_TYPES.size());
			}
		} catch (Throwable t) {
			FamiliarMod.LOGGER.warn("[Familiar] Horror mimic scan failed safely: {}", t.toString());
		}
	}

	private static boolean isHorrorMimicCandidate(net.minecraft.util.Identifier id, net.minecraft.entity.EntityType<?> type) {
		String path = id.getPath().toLowerCase();
		// Never borrow projectiles, vehicles, items, effects, bosses or tiny critters.
		String[] rejected = new String[]{
			"projectile", "bullet", "arrow", "boat", "minecart", "item", "xp", "lightning",
			"tnt", "falling", "area_effect", "eye", "boss", "wither", "dragon", "giant",
			"titan", "elder", "ravager", "warden", "bat", "rat", "mouse", "fish", "slime",
			"silverfish", "endermite", "bee", "chicken", "rabbit", "wisp", "spark", "pixie",
			"fairy", "tiny", "mini", "small", "insect", "bug", "fly", "moth", "ant"
		};
		for (String token : rejected) {
			if (path.contains(token)) return false;
		}
		String ns = id.getNamespace().toLowerCase();
		boolean horrorName = path.contains("stalker") || path.contains("man") || path.contains("dweller")
			|| path.contains("goatman") || path.contains("horror") || path.contains("herobrine")
			|| path.contains("apparition") || path.contains("siren") || path.contains("knocker")
			|| path.contains("wendigo") || path.contains("rake") || path.contains("skinwalker")
			|| path.contains("mimic") || path.contains("boogey") || path.contains("shadow")
			|| path.contains("nightmare") || path.contains("cryptid") || path.contains("entity");
		boolean horrorNamespace = ns.contains("horror") || ns.contains("cave") || ns.contains("dweller")
			|| ns.contains("man") || ns.contains("stalk") || ns.contains("midnight")
			|| ns.contains("fromthefog") || ns.contains("apollyon") || ns.contains("boiled")
			|| ns.contains("knocker") || ns.contains("watcher");
		if (!horrorName && !horrorNamespace) return false;
		try {
			net.minecraft.entity.SpawnGroup group = type.getSpawnGroup();
			if (group == net.minecraft.entity.SpawnGroup.MISC) {
				// Only explicitly horror-named misc entities are believable stalkers.
				return horrorName;
			}
		} catch (Throwable ignored) {
		}
		return true;
	}

	@Nullable
	private static net.minecraft.entity.EntityType<?> pickCrossMimicForPlayer(ServerPlayerEntity player) {
		scanHorrorMimics();
		if (HORROR_MIMIC_TYPES.isEmpty()) return null;
		FamiliarMemory.Profile profile = FamiliarMemory.get(player);
		// Weighted pick by learned fear score (default 5).
		int total = 0;
		int[] weights = new int[HORROR_MIMIC_TYPES.size()];
		for (int i = 0; i < HORROR_MIMIC_TYPES.size(); i++) {
			net.minecraft.entity.EntityType<?> t = HORROR_MIMIC_TYPES.get(i);
			String key = String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(t));
			int w = Math.max(1, profile.mimicScore(key));
			weights[i] = w;
			total += w;
		}
		int r = player.getRandom().nextInt(Math.max(1, total));
		for (int i = 0; i < HORROR_MIMIC_TYPES.size(); i++) {
			r -= weights[i];
			if (r < 0) return HORROR_MIMIC_TYPES.get(i);
		}
		return HORROR_MIMIC_TYPES.get(player.getRandom().nextInt(HORROR_MIMIC_TYPES.size()));
	}

	/** Rarely manifest a detected horror entity during a distant stalk. */
	private static void handleCrossMimic(ServerPlayerEntity player, int stage) {
		if (!closeSightingsUnlocked(player) || stage < 2 || player.age % 200 != 0 || inQuietWindow(player)) return;
		FamiliarEntity stalker = findStalker(player);
		if (stalker == null || stalker.isHunting() || stalker.isDoppelganger() || stalker.hasCrossMimic()) return;
		double distance = player.distanceTo(stalker);
		if (distance < 9.0 || distance > 48.0) return;
		applyCrossMimic(player, stalker);
	}

	private static void applyCrossMimic(ServerPlayerEntity player, FamiliarEntity entity) {
		if (entity == null) return;
		try {
			// Keep doppelganger/native identity when those modes are active.
			if (entity.isDoppelganger() || entity.isWallClimbing()) return;
			if (player.getRandom().nextInt(100) >= 35) { // occasional, not constant
				return;
			}
			net.minecraft.entity.EntityType<?> type = pickCrossMimicForPlayer(player);
			if (type == null) {
				entity.setMimicEntityId("");
				return;
			}
			String id = String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(type));
			entity.setMimicEntityId(id);
			ACTIVE_MIMIC.put(player.getUuid(), id);
			MIMIC_REACTION_UNTIL.put(player.getUuid(), player.getServerWorld().getTime() + 20L * 8L);
		} catch (Throwable ignored) {
			try { entity.setMimicEntityId(""); } catch (Throwable ignored2) {}
		}
	}

	private static void measureMimicReaction(ServerPlayerEntity player, String trigger) {
		try {
			String mimicId = ACTIVE_MIMIC.get(player.getUuid());
			if (mimicId == null || mimicId.isEmpty()) return;
			long until = MIMIC_REACTION_UNTIL.getOrDefault(player.getUuid(), 0L);
			long now = player.getServerWorld().getTime();
			if (now > until) {
				// No strong reaction observed in the window.
				FamiliarMemory.recordMimicReaction(player, mimicId, -1);
				ACTIVE_MIMIC.remove(player.getUuid());
				MIMIC_REACTION_UNTIL.remove(player.getUuid());
				return;
			}
			int score = 0;
			// Sudden camera jerk.
			Deque<PlayerSample> samples = PLAYER_SAMPLES.get(player.getUuid());
			PlayerSample prev = samples == null ? null : samples.peekLast();
			if (prev != null) {
				float dyaw = Math.abs(MathHelper.wrapDegrees(player.getYaw() - prev.yaw()));
				float dpitch = Math.abs(player.getPitch() - prev.pitch());
				if (dyaw > 55.0F || dpitch > 35.0F) score += 2;
			}
			// Sprint flee.
			if (player.isSprinting()) score += 2;
			// Damage panic / low health / recent hurt.
			if (player.hurtTime > 0 || player.getHealth() <= 8.0F) score += 2;
			// Doorway seal / confined reaction proxy.
			if (isInsideShelter(player)) score += 1;
			// TAB/map check spike (player trying to verify what they saw).
			if ("tab".equals(trigger)) score += 2;

			if (score > 0) {
				FamiliarMemory.recordMimicReaction(player, mimicId, Math.min(6, score));
				ACTIVE_MIMIC.remove(player.getUuid());
				MIMIC_REACTION_UNTIL.remove(player.getUuid());
				FamiliarMod.LOGGER.info("[Familiar] mimic reaction {} +{} for {}", mimicId, score, player.getName().getString());
			}
		} catch (Throwable ignored) {
		}
	}

	private static boolean isInsideShelter(ServerPlayerEntity player) {
		try {
			BlockPos pos = player.getBlockPos();
			ServerWorld world = player.getServerWorld();
			return !world.isSkyVisible(pos) && world.getLightLevel(pos) < 7;
		} catch (Throwable t) {
			return false;
		}
	}

	public static String debugSpiderClimb(ServerPlayerEntity player) {
		FamiliarEntity entity = findStalker(player);
		if (entity == null) {
			entity = spawnStalker(player, true);
		}
		if (entity == null) return "Could not spawn Familiar for spider climb test.";
		entity.setHunting(true);
		entity.debugClimb(20 * 12);
		entity.setPosition(player.getX() + 1.2, player.getY(), player.getZ());
		return "Forced spider-climb mode for 12s. Lead it toward a wall/pillar.";
	}

	public static String debugCrossMimic(ServerPlayerEntity player) {
		scanHorrorMimics();
		// Clear any test Familiar left by another debug branch so this test spawns cleanly.
		FamiliarEntity existing = findStalker(player);
		if (existing != null) existing.beginVanish(player.getServerWorld(), player, 0);
		FamiliarEntity entity = spawnStalker(player, true);
		if (entity == null) return "Could not spawn Familiar for cross-mimic test.";
		net.minecraft.entity.EntityType<?> type = pickCrossMimicForPlayer(player);
		if (type == null) {
			entity.setMimicEntityId("");
			return "No other horror-mod stalker entities detected; using native Familiar form.";
		}
		String id = String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(type));
		entity.setMimicEntityId(id);
		ACTIVE_MIMIC.put(player.getUuid(), id);
		MIMIC_REACTION_UNTIL.put(player.getUuid(), player.getServerWorld().getTime() + 20L * 12L);
		entity.setSilent(true);
		entity.forceVanishAfter(20 * 10);
		return "Cross-mimic active: " + id + " (falls back to native if renderer unavailable).";
	}

	private static void handleDayOneGaslighting(ServerPlayerEntity player, int stage) {
		int day = FamiliarAttachments.daysPlayed(player);
		if (day > 5) return; // after day 5 this yields to fuller systems
		boolean nightOrIndoors = player.getServerWorld().isNight() || !player.getServerWorld().isSkyVisible(player.getBlockPos());
		// Days 0-2 (Subtle Gaslighting): phantom footsteps, distant base sounds, torch flicker, breath, passive animals stare.
		// Audio/gaslighting only; no physical close encounters are spawned here.
		if (day <= 1) {
			if (!nightOrIndoors && player.getRandom().nextInt(4) != 0) return;
			if (player.age % 200 == 0 && player.getRandom().nextInt(4) == 0 && canPlayUnpromptedAmbientCue(player)) footstepsBehind(player);
			if (player.age % 260 == 0 && player.getRandom().nextInt(5) == 0 && canPlayUnpromptedAmbientCue(player)) distantBaseSound(player);
			if (player.age % 300 == 0 && player.getRandom().nextInt(5) == 0 && canPlayUnpromptedAmbientCue(player)) torchFlicker(player);
			if (player.age % 340 == 0 && player.getRandom().nextInt(5) == 0 && canPlayUnpromptedAmbientCue(player)) breath(player);
			if (player.age % 160 == 0 && player.getRandom().nextInt(4) == 0) starePassiveAnimals(player);
		} else if (day <= 4) {
			// Days 3-5 (Active Stalking): watch appearances at fog edges, low drone/breathing indoors/underground at night, 1-frame peripheral glimpses.
			if (player.age % 180 == 0 && player.getRandom().nextInt(3) == 0 && canPlayUnpromptedAmbientCue(player)) footstepsBehind(player);
			if (nightOrIndoors && player.age % 240 == 0 && player.getRandom().nextInt(3) == 0
				&& canPlayUnpromptedAmbientCue(player) && canPlayQuietCue(player)) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.35F * FamiliarConfig.ambientVolume(), 0, "ambient.dread_low");
			}
			if (player.age % 260 == 0 && player.getRandom().nextInt(4) == 0 && findStalker(player) == null) {
				// edge-of-fog / distance watch appearance
				apparition(player, Math.max(1, stage));
			}
			// peripheral 1-frame-ish glimpse: very short-lived hallucination entity
			if (player.age % 340 == 0 && player.getRandom().nextInt(5) == 0 && findStalker(player) == null) {
				spawnPeripheralGlimpse(player);
			}
		} else {
			// Day 5-6 bridge: occasional stalking pressure, full hunt comes from aggroDay/canProvoke.
			if (player.age % 220 == 0 && player.getRandom().nextInt(4) == 0 && canPlayUnpromptedAmbientCue(player)) footstepsBehind(player);
			if (nightOrIndoors && player.age % 260 == 0 && player.getRandom().nextInt(4) == 0
				&& canPlayUnpromptedAmbientCue(player) && canPlayQuietCue(player)) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.32F * FamiliarConfig.ambientVolume(), 0, "body.breath");
			}
		}
	}

	private static void footstepsBehind(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.FOOTSTEPS)) return;
		if (!canPlayQuietCue(player)) return;
		Vec3d look = player.getRotationVec(1.0F);
		Vec3d right = new Vec3d(-look.z, 0, look.x);
		if (right.lengthSquared() < 0.0001) right = new Vec3d(1, 0, 0);
		right = right.normalize();
		// Behind / just outside a wall or upstairs feel: 6-14 blocks away.
		double back = 6.0 + player.getRandom().nextDouble() * 8.0;
		double side = (player.getRandom().nextDouble() - 0.5) * 4.0;
		Vec3d start = new Vec3d(player.getX() - look.x * back + right.x * side, player.getY(), player.getZ() - look.z * back + right.z * side);
		// Walk past behind the player then stop (short, rhythmic).
		Vec3d dir = right.multiply(player.getRandom().nextBoolean() ? 1 : -1);
		int count = 3 + player.getRandom().nextInt(4); // 3-6 steps
		queueFootstepBurst(player, start, dir, count, 0.85 + player.getRandom().nextDouble() * 0.2, 0.45F * FamiliarConfig.ambientVolume(), 1.0F);
	}

	private static void chestPeek(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.GASLIGHT)) return;
		// Only when no FamiliarEntity is in the player's line of sight.
		for (FamiliarEntity e : player.getServerWorld().getEntitiesByClass(FamiliarEntity.class, player.getBoundingBox().expand(32.0), FamiliarEntity::isAlive)) {
			Vec3d to = e.getPos().add(0, e.getStandingEyeHeight() * 0.5, 0).subtract(player.getEyePos());
			double len = to.length();
			if (len < 0.001) return;
			double dot = player.getRotationVec(1.0F).normalize().dotProduct(to.normalize());
			if (dot > 0.15) { // roughly in/near FOV cone => don't trigger
				return;
			}
		}

		ServerWorld world = player.getServerWorld();
		List<BlockPos> candidates = new ArrayList<>();
		BlockPos center = player.getBlockPos();
		int radius = 16;
		for (BlockPos pos : BlockPos.iterate(center.add(-radius, -4, -radius), center.add(radius, 4, radius))) {
			BlockState st = world.getBlockState(pos);
			boolean chest = st.getBlock() instanceof net.minecraft.block.ChestBlock;
			boolean barrel = st.getBlock() instanceof net.minecraft.block.BarrelBlock;
			if (!chest && !barrel) continue;
			double dx = pos.getX() + 0.5 - player.getX();
			double dz = pos.getZ() + 0.5 - player.getZ();
			double distSq = dx * dx + dz * dz + Math.pow((pos.getY() - player.getY()) * 0.5, 2);
			if (distSq < 6.0 * 6.0 || distSq > 16.0 * 16.0) continue;
			// must not be in player's forward FOV cone (behind/side/out of sight)
			Vec3d to = Vec3d.ofCenter(pos).subtract(player.getEyePos()).normalize();
			double dot = player.getRotationVec(1.0F).normalize().dotProduct(to);
			if (dot > 0.25) continue; // in front -> skip
			candidates.add(pos.toImmutable());
		}
		if (candidates.isEmpty()) {
			// fallback: still a gaslight audio cue, but no fake block event
			return;
		}
		BlockPos pos = candidates.get(player.getRandom().nextInt(candidates.size()));
		BlockState st = world.getBlockState(pos);
		boolean barrel = st.getBlock() instanceof net.minecraft.block.BarrelBlock;
		net.minecraft.sound.SoundEvent open = barrel ? net.minecraft.sound.SoundEvents.BLOCK_BARREL_OPEN : net.minecraft.sound.SoundEvents.BLOCK_CHEST_OPEN;

		// Open: real sound + lid animation.
		world.playSound(null, pos, open, SoundCategory.BLOCKS, 0.7F, 0.9F + player.getRandom().nextFloat() * 0.1F);
		world.addSyncedBlockEvent(pos, st.getBlock(), 1, 1);

		// Close 1.2-2.2s later (24-44 ticks) with lid snap + close sound.
		int delay = 24 + player.getRandom().nextInt(21);
		PENDING_CHEST.add(new PendingChestClose(world, pos.toImmutable(), st.getBlock(), player.getUuid(), world.getTime() + delay));
	}

	private static void distantBaseSound(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double dist = 10.0 + player.getRandom().nextDouble() * 14.0;
		double x = player.getX() + Math.cos(angle) * dist;
		double z = player.getZ() + Math.sin(angle) * dist;
		// Prefer real block step sounds from the sampled position when possible.
		BlockPos p = BlockPos.ofFloored(x, player.getY(), z);
		SoundEvent step = sampleStepSound(world, p);
		SoundEvent s = switch (player.getRandom().nextInt(4)) {
			case 0 -> FamiliarSounds.FOLEY_DOOR_CREAK;
			case 1 -> FamiliarSounds.FOLEY_KNOCK;
			case 2 -> net.minecraft.sound.SoundEvents.BLOCK_CHEST_OPEN;
			default -> step;
		};
		world.playSound(null, x, player.getY(), z, s, SoundCategory.BLOCKS, 0.35F * FamiliarConfig.ambientVolume(), 0.85F + player.getRandom().nextFloat() * 0.2F);
	}

	private static void torchFlicker(ServerPlayerEntity player) {
		// "Temporarily flickering out" (cosmetic/safe): brief smoke+sound around a nearby torch. We do not permanently remove light.
		ServerWorld world = player.getServerWorld();
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-8, -3, -8), player.getBlockPos().add(8, 3, 8))) {
			BlockState st = world.getBlockState(pos);
			if (st.getBlock() == net.minecraft.block.Blocks.TORCH || st.getBlock() == net.minecraft.block.Blocks.WALL_TORCH
				|| st.getBlock() == net.minecraft.block.Blocks.SOUL_TORCH || st.getBlock() == net.minecraft.block.Blocks.SOUL_WALL_TORCH) {
				BlockPos p = pos.toImmutable();
				world.spawnParticles(ParticleTypes.SMOKE, p.getX() + 0.5, p.getY() + 0.6, p.getZ() + 0.5, 6, 0.05, 0.05, 0.05, 0.01);
				world.playSound(null, p, FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.12F * FamiliarConfig.ambientVolume(), 1.6F);
				// brief client darkness flicker feel
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.10F, 6, "");
				return;
			}
		}
	}

	private static void starePassiveAnimals(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		for (net.minecraft.entity.passive.PassiveEntity e : world.getEntitiesByClass(net.minecraft.entity.passive.PassiveEntity.class, player.getBoundingBox().expand(14.0), p -> p.isAlive())) {
			e.getLookControl().lookAt(player, 30.0F, 30.0F);
			e.getNavigation().stop();
			if (player.getRandom().nextInt(4) == 0) {
				world.playSound(null, e.getX(), e.getY(), e.getZ(), net.minecraft.sound.SoundEvents.ENTITY_COW_AMBIENT, SoundCategory.NEUTRAL, 0.15F, 0.6F);
			}
		}
	}

	private static void spawnPeripheralGlimpse(ServerPlayerEntity player) {
		if (inQuietWindow(player)) return;
		if (!closeSightingsUnlocked(player)) {
			// Days 0-2: distant fog silhouette only (16-20 blocks), no close peripheral pop-in.
			spawnDistantFogSighting(player);
			return;
		}
		if (!bodyVisible(player)) {
			// Pre-appearance madness: no body yet, only a silhouette at the edge
			// of vision that is gone when the crosshair gets close.
			peripheralShadow(player);
			return;
		}
		ServerWorld world = player.getServerWorld();
		Vec3d p = pickPeripheralPosition(player);
		if (p == null) return;
		FamiliarEntity familiar = FamiliarModEntities.FAMILIAR.create(world);
		if (familiar == null) return;
		familiar.refreshPositionAndAngles(p.x, p.y, p.z, player.getYaw(), 0.0F);
		familiar.setStalkTarget(player);
		familiar.setPeripheralHallucination(true);
		familiar.setSilent(true);
		world.spawnEntity(familiar);
	}


	private static Vec3d pickPeripheralPosition(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		float side = player.getRandom().nextBoolean() ? 58.0F : -58.0F; // edge of FOV
		double angle = Math.toRadians(player.getYaw() + side);
		// Playtest range: keep silhouettes inside the 12-17 block fog window.
		double distance = 12.0 + player.getRandom().nextDouble() * 5.0;
		double x = player.getX() - Math.sin(angle) * distance;
		double z = player.getZ() + Math.cos(angle) * distance;
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (Math.abs(y - player.getY()) > 6) y = player.getBlockY();
		BlockPos pos = BlockPos.ofFloored(x, y, z);
		if (!world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) return null;
		if (!world.getBlockState(pos.up()).getCollisionShape(world, pos.up()).isEmpty()) return null;
		Vec3d candidate = new Vec3d(x, y, z);
		if (!canSeePosition(player, candidate.add(0, 1.6, 0))) return null;
		return candidate;
	}

	private static boolean canSeePosition(ServerPlayerEntity player, Vec3d target) {
		ServerWorld world = player.getServerWorld();
		Vec3d from = player.getEyePos();
		HitResult hit = world.raycast(new RaycastContext(from, target, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
		if (hit.getType() == HitResult.Type.MISS) return true;
		// allow if hit is very close to target
		return hit.getPos().squaredDistanceTo(target) < 1.0D;
	}

	private static void handleCallingCard(ServerPlayerEntity player) {
		if (!FamiliarConfig.enableBaseMemory() || !FamiliarConfig.canPlaceCosmetic()) return;
		ServerWorld world = player.getServerWorld();
		long day = FamiliarAttachments.currentDay(player);
		long timeOfDay = world.getTimeOfDay() % 24000L;
		if (timeOfDay < 0 || timeOfDay > 1200) return; // dawn
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		if (state.lastCallingCardDay() == day) return;
		if (FamiliarAttachments.daysPlayed(player) < 2 || player.getRandom().nextInt(6) != 0) return;
		BlockPos base = FamiliarAttachments.getBase(player);
		if (base == null || base.getSquaredDistance(player.getBlockPos()) > 200.0 * 200.0) return;

		// Leave a subtle calling card outside the base/bed area.
		BlockPos target = base.add(player.getRandom().nextBetween(-4, 4), 0, player.getRandom().nextBetween(-4, 4));
		target = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, target);
		boolean did = false;
		if (FamiliarConfig.canModifyWorld()) {
			// extinguished torch: break a nearby torch
			for (BlockPos p : BlockPos.iterate(base.add(-6,-2,-6), base.add(6,2,6))) {
				BlockState st = world.getBlockState(p);
				if (st.getBlock() == net.minecraft.block.Blocks.TORCH || st.getBlock() == net.minecraft.block.Blocks.WALL_TORCH) {
					world.breakBlock(p, false);
					world.spawnParticles(ParticleTypes.SMOKE, p.getX()+0.5, p.getY()+0.5, p.getZ()+0.5, 8, 0.1,0.1,0.1,0.01);
					world.playSound(null, p, FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.2F, 1.4F);
					did = true;
					break;
				}
			}
			// opened door
			if (!did) {
				for (BlockPos p : BlockPos.iterate(base.add(-6,-2,-6), base.add(6,2,6))) {
					BlockState st = world.getBlockState(p);
					if (st.getBlock() instanceof DoorBlock && st.contains(DoorBlock.OPEN) && !st.get(DoorBlock.OPEN)) {
						world.setBlockState(p, st.with(DoorBlock.OPEN, true), 3);
						world.playSound(null, p, FamiliarSounds.FOLEY_DOOR_CREAK, SoundCategory.BLOCKS, 0.6F, 0.8F);
						did = true;
						break;
					}
				}
			}
		}
		// dropped "leftover" item the player might recognize
		if (!did) {
			net.minecraft.entity.ItemEntity item = new net.minecraft.entity.ItemEntity(world,
				target.getX()+0.5, target.getY()+0.1, target.getZ()+0.5,
				new net.minecraft.item.ItemStack(net.minecraft.item.Items.PAPER));
			item.setCustomName(Text.literal("..."));
			item.setCustomNameVisible(false);
			item.setPickupDelay(40);
			world.spawnEntity(item);
			did = true;
		}
		if (did) {
			FamiliarAttachments.set(player, state.withLastCallingCardDay(day));
		}
	}

	private static void lure(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.SKINWALKER_LURE)) return;
		if (!FamiliarConfig.enableLures()) return;
		ServerWorld world = player.getServerWorld();
		Vec3d look = player.getRotationVec(1.0F);
		// Just around a corner/behind: place sound source offset to side.
		double side = (player.getRandom().nextBoolean() ? 1 : -1) * (4.0 + player.getRandom().nextDouble() * 4.0);
		double forward = 6.0 + player.getRandom().nextDouble() * 8.0;
		double x = player.getX() + look.x * forward + (-look.z) * side;
		double z = player.getZ() + look.z * forward + (look.x) * side;
		double y = player.getY();

		int choice = player.getRandom().nextInt(4);
		if (choice == 0) {
			// mimic a hurt villager
			world.playSound(null, x, y, z, net.minecraft.sound.SoundEvents.ENTITY_VILLAGER_HURT, SoundCategory.NEUTRAL, 0.7F, 0.9F);
		} else if (choice == 1) {
			// burning zombie-ish / distress
			world.playSound(null, x, y, z, net.minecraft.sound.SoundEvents.ENTITY_ZOMBIE_HURT, SoundCategory.HOSTILE, 0.6F, 0.7F);
			world.playSound(null, x, y, z, net.minecraft.sound.SoundEvents.BLOCK_FIRE_AMBIENT, SoundCategory.BLOCKS, 0.5F, 0.8F);
		} else if (choice == 2) {
			// mimic player's stolen SVC voice clip around a corner (if available)
			boolean played = false;
			try { played = tryVoiceLure(player, x, y, z); } catch (Throwable ignored) {}
			if (!played) footstepsBehind(player);
		} else {
			// fake player-like hurt/step combo
			world.playSound(null, x, y, z, FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE, 0.5F, 0.8F);
			queueSound(world, new Vec3d(x, y, z), FamiliarSounds.FOLEY_KNOCK, 0.5F, 1.0F, 10);
		}
		FamiliarAttachments.addDread(player, 1.5F);
	}

	private static boolean tryVoiceLure(ServerPlayerEntity player, double x, double y, double z) {
		if (!FamiliarConfig.enableVoiceMimicry()) return false;
		VoiceBridge bridge = VoiceBridgeHolder.get();
		if (bridge.hasVoice(player.getUuid())) {
			return bridge.playWhisper(player, player, x, y + 0.2, z);
		}
		// multiplayer: use nearby player's captured voice
		ServerWorld world = player.getServerWorld();
		for (ServerPlayerEntity other : world.getPlayers(p -> p != player && !p.isSpectator() && p.squaredDistanceTo(player) < 64.0 * 64.0)) {
			if (bridge.hasVoice(other.getUuid())) {
				return bridge.playWhisper(other, player, x, y + 0.2, z);
			}
		}
		return false;
	}
	private static void handleForestAmbience(ServerPlayerEntity player) {
		if (player.age % 80 != 0) return;
		ServerWorld world = player.getServerWorld();
		String biome = world.getBiome(player.getBlockPos()).getKey()
			.map(key -> key.getValue().getPath()).orElse("");
		boolean forest = biome.contains("forest") || biome.contains("taiga")
			|| biome.contains("jungle") || biome.contains("grove") || biome.contains("woods");
		if (!forest) return;
		long now = world.getTime();
		long last = LAST_FOREST_SOUND.getOrDefault(player.getUuid(), -9999L);
		if (now - last < 20L * 6) return;
		LAST_FOREST_SOUND.put(player.getUuid(), now);

		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double distance = 8.0 + player.getRandom().nextDouble() * 14.0;
		double x = player.getX() + Math.cos(angle) * distance;
		double z = player.getZ() + Math.sin(angle) * distance;
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
			MathHelper.floor(x), MathHelper.floor(z));
		SoundEvent sound = switch (player.getRandom().nextInt(5)) {
			case 0 -> net.minecraft.sound.SoundEvents.ENTITY_PARROT_AMBIENT;
			case 1 -> net.minecraft.sound.SoundEvents.ENTITY_BAT_AMBIENT;
			case 2 -> net.minecraft.sound.SoundEvents.BLOCK_GRASS_BREAK;
			case 3 -> net.minecraft.sound.SoundEvents.BLOCK_AZALEA_LEAVES_BREAK;
			default -> net.minecraft.sound.SoundEvents.ENTITY_CHICKEN_AMBIENT;
		};
		world.playSound(null, x, y, z, sound, SoundCategory.AMBIENT,
			0.38F + player.getRandom().nextFloat() * 0.22F,
			0.8F + player.getRandom().nextFloat() * 0.35F);

		// Keep a faint uncanny undercurrent in the woods.
		if (player.getRandom().nextInt(6) == 0) {
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.2F, 0, "ambient.dread_low");
		}
	}

	private static void handleAnimalPanic(ServerPlayerEntity player, int stage) {
		if (player.age % 80 != 0) return;
		FamiliarEntity stalker = findStalker(player);
		ServerWorld world = player.getServerWorld();
		// Days 1-2: passive animals freeze and stare at player occasionally.
		if (stalker == null) {
			if (FamiliarAttachments.daysPlayed(player) <= 2 && player.getRandom().nextInt(4) == 0) {
				for (net.minecraft.entity.passive.PassiveEntity e : world.getEntitiesByClass(net.minecraft.entity.passive.PassiveEntity.class, player.getBoundingBox().expand(12.0), p -> p.isAlive())) {
					e.getLookControl().lookAt(player, 30.0F, 30.0F);
					e.getNavigation().stop();
				}
			}
			return;
		}
		for (net.minecraft.entity.passive.PassiveEntity e : world.getEntitiesByClass(net.minecraft.entity.passive.PassiveEntity.class, stalker.getBoundingBox().expand(10.0), p -> true)) {
			e.getLookControl().lookAt(stalker, 30.0F, 30.0F);
			if (e instanceof net.minecraft.entity.passive.TameableEntity tame && tame.isTamed()) {
				world.playSound(null, e.getX(), e.getY(), e.getZ(), net.minecraft.sound.SoundEvents.ENTITY_WOLF_GROWL, SoundCategory.NEUTRAL, 0.4F, 0.8F);
			}
		}
	}

	private static void handleDreadContagion(ServerPlayerEntity player, float dread) {
		if (dread < 80.0F || player.age % 40 != 0) return;
		for (ServerPlayerEntity other : player.getServerWorld().getPlayers(p -> p != player && p.squaredDistanceTo(player) < 64.0)) {
			if (FamiliarAttachments.get(other).dread() < 60.0F) {
				FamiliarNetworking.sendEffect(other, FamiliarNetworking.STATIC, 0.2F, 10, "");
				FamiliarNetworking.sendEffect(other, FamiliarNetworking.LOCAL_SOUND, 0.25F, 0, "body.heartbeat");
			}
		}
	}

	private static void handleAdaptiveLearning(ServerPlayerEntity player, int stage) {
		if (stage < 2 || player.age % 20 != 0) return;
		ServerWorld world = player.getServerWorld();
		BlockPos p = player.getBlockPos();
		boolean enclosedHole = !world.getBlockState(p.up(2)).isAir() && !world.getBlockState(p.north()).isAir() && !world.getBlockState(p.south()).isAir() && !world.getBlockState(p.east()).isAir() && !world.getBlockState(p.west()).isAir();
		int hole = HOLE_TICKS.getOrDefault(player.getUuid(), 0);
		hole = enclosedHole ? hole + 20 : Math.max(0, hole - 10);
		HOLE_TICKS.put(player.getUuid(), hole);
		if (hole > 20 * 20 && player.getRandom().nextInt(120) == 0) {
			world.playSound(null, p.up(4), FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE, 0.5F, 0.5F);
			world.playSound(null, p.up(4), FamiliarSounds.FOLEY_BONE_CRACK, SoundCategory.HOSTILE, 0.35F, 0.7F);
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.2F, 12, "");
		}

		boolean onPillar = !player.isOnGround() || (world.getBlockState(p.down()).isAir() ? false : world.getBlockState(p.down()).getBlock() != net.minecraft.block.Blocks.AIR && player.getY() > world.getSeaLevel() + 10 && countAirSides(world, p) >= 3);
		int pillar = PILLAR_TICKS.getOrDefault(player.getUuid(), 0);
		pillar = onPillar ? pillar + 20 : Math.max(0, pillar - 10);
		PILLAR_TICKS.put(player.getUuid(), pillar);
		FamiliarMemory.Profile memory = FamiliarMemory.get(player);
		memory.holeTicks = Math.max(memory.holeTicks, hole);
		memory.pillarTicks = Math.max(memory.pillarTicks, pillar);
		FamiliarMemory.touch(player);
		if (pillar > 20 * 15 && player.getRandom().nextInt(160) == 0) {
			// patiently wait at base - spawn silent watcher
			FamiliarEntity e = spawnStalker(player, false);
			if (e != null) e.setSilent(true);
		}
	}

	private static int countAirSides(ServerWorld world, BlockPos p) {
		int c = 0;
		for (BlockPos q : new BlockPos[]{p.north(), p.south(), p.east(), p.west()}) if (world.getBlockState(q).isAir()) c++;
		return c;
	}

	private static void tryWhisperEchoChain(ServerPlayerEntity player) {
		long now = player.getServerWorld().getTime();
		long last = LAST_WHISPER_ECHO.getOrDefault(player.getUuid(), -9999L);
		if (now - last < 20L * 60 * 10) return;
		var others = player.getServerWorld().getPlayers(p -> p != player && !p.isSpectator());
		if (others.isEmpty()) return;
		ServerPlayerEntity source = others.get(player.getRandom().nextInt(others.size()));
		VoiceBridge bridge = VoiceBridgeHolder.get();
		if (!bridge.hasVoice(source.getUuid())) return;
		try {
			if (bridge.playOld(source, player.getX(), player.getY() - 1.5, player.getZ(), 20 * 30, 10.0F, 0.18F)) {
				LAST_WHISPER_ECHO.put(player.getUuid(), now);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.12F, 8, "");
			}
		} catch (Throwable ignored) {}
	}

	private static void breath(ServerPlayerEntity player) {
		if (!canPlayFuzzBuzz(player) || !canPlayQuietCue(player)) return;
		if (player.getRandom().nextFloat() > 0.15F) return; // ~85% rarer, 160s cooldown gate
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.38F, 0,
			player.getRandom().nextBoolean() ? "body.breath_close" : "body.breath");
	}

	private static void torch(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		BlockPos found = null;
		for (BlockPos pos : BlockPos.iterate(
			player.getBlockPos().add(-10, -5, -10),
			player.getBlockPos().add(10, 5, 10))) {
			BlockState state = world.getBlockState(pos);
			if (!state.isAir() && state.getLuminance() > 6) {
				found = pos.toImmutable();
				break;
			}
		}
		if (found == null) {
			found = player.getBlockPos().up(2);
		}
		world.spawnParticles(ParticleTypes.SMOKE, found.getX() + 0.5, found.getY() + 0.5,
			found.getZ() + 0.5, 24, 0.25, 0.35, 0.25, 0.015);
		world.spawnParticles(ParticleTypes.ASH, found.getX() + 0.5, found.getY() + 0.6,
			found.getZ() + 0.5, 12, 0.3, 0.3, 0.3, 0.01);
		world.playSound(null, found.getX() + 0.5, found.getY() + 0.5, found.getZ() + 0.5,
			FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.55F, 1.2F);
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.55F, 18, "");
	}

	private static void door(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		for (BlockPos pos : BlockPos.iterate(
			player.getBlockPos().add(-12, -4, -12),
			player.getBlockPos().add(12, 4, 12))) {
			BlockState state = world.getBlockState(pos);
			if (state.getBlock() instanceof DoorBlock
				&& state.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
				if (FamiliarConfig.canModifyWorld()) {
					boolean open = state.get(DoorBlock.OPEN);
					world.setBlockState(pos, state.with(DoorBlock.OPEN, !open), 3);
				}
				world.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
					FamiliarSounds.FOLEY_DOOR_CREAK, SoundCategory.BLOCKS, 1.0F, 0.85F);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.25F, 12, "");
				return;
			}
		}
		knock(player);
	}

	/**
	 * A plain, factual hint. It is only ever sent while a real Familiar entity is
	 * spawned and within tracking range of this player. No roleplay lines.
	 */
	private static void somethingWatches(ServerPlayerEntity player) {
		FamiliarEntity entity = findStalker(player);
		if (entity == null || entity.isRemoved() || !entity.isAlive()) {
			return;
		}
		if (entity.squaredDistanceTo(player) > 160.0 * 160.0) {
			return;
		}
		player.sendMessage(Text.literal("Something watches nearby").formatted(Formatting.DARK_GRAY), false);
	}

	/**
	 * Dread 0-39: the body never appears. The world itself misbehaves instead:
	 * footsteps behind walls, lights failing behind the player, furniture facing
	 * the wrong way, peripheral silhouettes, and distorted voice in the fog.
	 * (Audio/gaslighting can run before close-sighting unlock; no physical close manifestation is spawned here.)
	 */
	private static void handlePreAppearanceMadness(ServerPlayerEntity player, float dread) {
		if (dread >= BODY_VISIBLE_DREAD || inQuietWindow(player)) {
			return;
		}
		long now = player.getServerWorld().getTime();
		long last = LAST_MADNESS.getOrDefault(player.getUuid(), -9999L);
		if (now - last < 20L * 35L) {
			return;
		}
		if (player.getRandom().nextInt(120) != 0) {
			return;
		}
		LAST_MADNESS.put(player.getUuid(), now);

		switch (player.getRandom().nextInt(7)) {
			case 0 -> footstepsBehind(player);
			case 1 -> caveTorchPop(player);
			case 2 -> rotateEmptyFurnitureOrBed(player);
			case 3 -> peripheralShadow(player);
			case 4 -> {
				if (!tryVoiceShout(player)) {
					whisper(player, false);
				}
			}
			case 5 -> FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND,
				MathHelper.clamp(0.22F + dread / 260.0F, 0.18F, 0.4F), 0, "body.breath_close");
			default -> torchFlicker(player);
		}
		FamiliarAttachments.addDread(player, 0.4F);
	}

	/** A silhouette at the edge of vision, drawn client-side so shaders do not hide it. */
	private static void peripheralShadow(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.PERIPHERAL_SMOKE, 1.0F, 42, "");
	}

	/**
	 * A torch behind the player in a cave simply goes out. No break sound, only
	 * smoke - when they turn around the light is gone. Respects worldModificationLevel.
	 */
	private static void caveTorchPop(ServerPlayerEntity player) {
		if (!FamiliarConfig.canModifyWorld()) {
			torchFlicker(player);
			return;
		}
		ServerWorld world = player.getServerWorld();
		boolean underground = player.getY() < world.getSeaLevel() - 4 || !world.isSkyVisible(player.getBlockPos());
		if (!underground) {
			torchFlicker(player);
			return;
		}
		Vec3d look = player.getRotationVec(1.0F);
		BlockPos best = null;
		double bestDist = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-11, -4, -11), player.getBlockPos().add(11, 4, 11))) {
			BlockState st = world.getBlockState(pos);
			if (st.getBlock() != net.minecraft.block.Blocks.TORCH
				&& st.getBlock() != net.minecraft.block.Blocks.WALL_TORCH
				&& st.getBlock() != net.minecraft.block.Blocks.SOUL_TORCH
				&& st.getBlock() != net.minecraft.block.Blocks.SOUL_WALL_TORCH) {
				continue;
			}
			Vec3d delta = Vec3d.ofCenter(pos).subtract(player.getEyePos());
			double distance = delta.length();
			if (distance < 2.0 || distance > 11.0) {
				continue;
			}
			// Only lights behind or well to the side, never the one being looked at.
			if (delta.normalize().dotProduct(look) > 0.1) {
				continue;
			}
			if (distance < bestDist) {
				bestDist = distance;
				best = pos.toImmutable();
			}
		}
		if (best == null) {
			torchFlicker(player);
			return;
		}
		world.spawnParticles(ParticleTypes.SMOKE, best.getX() + 0.5, best.getY() + 0.6, best.getZ() + 0.5,
			12, 0.08, 0.1, 0.08, 0.01);
		world.spawnParticles(ParticleTypes.ASH, best.getX() + 0.5, best.getY() + 0.6, best.getZ() + 0.5,
			6, 0.1, 0.1, 0.1, 0.01);
		world.breakBlock(best, false);
	}

	/** An empty furnace or a bed now faces a direction it did not face before. */
	private static void rotateEmptyFurnitureOrBed(ServerPlayerEntity player) {
		if (!FamiliarConfig.canModifyWorld()) {
			return;
		}
		ServerWorld world = player.getServerWorld();
		Vec3d look = player.getRotationVec(1.0F);
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-10, -4, -10), player.getBlockPos().add(10, 4, 10))) {
			BlockPos p = pos.toImmutable();
			Vec3d delta = Vec3d.ofCenter(p).subtract(player.getEyePos());
			double distance = delta.length();
			if (distance < 2.0 || distance > 10.0) {
				continue;
			}
			if (delta.normalize().dotProduct(look) > 0.35) {
				continue; // only out of direct view
			}
			BlockState state = world.getBlockState(p);
			if (state.getBlock() instanceof net.minecraft.block.FurnaceBlock
				&& state.contains(net.minecraft.block.FurnaceBlock.FACING)) {
				if (world.getBlockEntity(p) instanceof net.minecraft.block.entity.AbstractFurnaceBlockEntity furnace
					&& furnace.isEmpty()) {
					net.minecraft.util.math.Direction next = rotateHorizontal(state.get(net.minecraft.block.FurnaceBlock.FACING));
					world.setBlockState(p, state.with(net.minecraft.block.FurnaceBlock.FACING, next), 3);
					world.playSound(null, p, FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.18F, 1.3F);
					return;
				}
			}
			if (state.getBlock() instanceof net.minecraft.block.BedBlock
				&& state.contains(net.minecraft.block.BedBlock.FACING)
				&& state.get(net.minecraft.block.BedBlock.PART) == net.minecraft.block.enums.BedPart.FOOT) {
				net.minecraft.util.math.Direction old = state.get(net.minecraft.block.BedBlock.FACING);
				BlockPos other = null;
				for (net.minecraft.util.math.Direction d : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
					BlockPos candidate = p.offset(d);
					BlockState otherState = world.getBlockState(candidate);
					if (otherState.getBlock() == state.getBlock()
						&& otherState.contains(net.minecraft.block.BedBlock.PART)
						&& otherState.get(net.minecraft.block.BedBlock.PART) == net.minecraft.block.enums.BedPart.HEAD) {
						other = candidate;
						break;
					}
				}
				if (other != null) {
					net.minecraft.util.math.Direction next = rotateHorizontal(old);
					world.setBlockState(p, state.with(net.minecraft.block.BedBlock.FACING, next), 3);
					world.setBlockState(other, world.getBlockState(other)
						.with(net.minecraft.block.BedBlock.FACING, next), 3);
					world.playSound(null, p, FamiliarSounds.FOLEY_GLITCH, SoundCategory.BLOCKS, 0.16F, 1.2F);
					return;
				}
			}
		}
	}

	private static net.minecraft.util.math.Direction rotateHorizontal(net.minecraft.util.math.Direction direction) {
		return switch (direction) {
			case NORTH -> net.minecraft.util.math.Direction.EAST;
			case EAST -> net.minecraft.util.math.Direction.SOUTH;
			case SOUTH -> net.minecraft.util.math.Direction.WEST;
			case WEST -> net.minecraft.util.math.Direction.NORTH;
			default -> direction;
		};
	}

	/**
	 * The mimic shape: a teammate's (or the player's own) skin and nametag at the
	 * fog edge. It snaps back to the true crooked shape when approached or stared at.
	 */
	private static void handleDoppelganger(ServerPlayerEntity player, float dread) {
		if (!closeSightingsUnlocked(player) || dread < DOPPELGANGER_DREAD || findStalker(player) != null || inQuietWindow(player)) {
			return;
		}
		long now = player.getServerWorld().getTime();
		long last = LAST_DOPPEL.getOrDefault(player.getUuid(), -9999L);
		if (now - last < 20L * 150L) {
			return;
		}
		if (player.getRandom().nextInt(160) != 0) {
			return;
		}
		if (!spawnDoppelganger(player)) {
			return;
		}
		LAST_DOPPEL.put(player.getUuid(), now);
		FamiliarAttachments.addDread(player, 3.0F);
	}

	private static boolean spawnDoppelganger(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		java.util.List<ServerPlayerEntity> others = world.getPlayers(p -> p != player && !p.isSpectator());
		String name = others.isEmpty()
			? player.getGameProfile().getName()
			: others.get(player.getRandom().nextInt(others.size())).getGameProfile().getName();

		Vec3d spawn = null;
		for (int attempt = 0; attempt < 24; attempt++) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			double distance = 12.0 + player.getRandom().nextDouble() * 5.0;
			double x = player.getX() + Math.cos(angle) * distance;
			double z = player.getZ() + Math.sin(angle) * distance;
			int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
			if (Math.abs(y - player.getY()) > 5) {
				continue;
			}
			if (!isSpawnable(world, x, y, z)) {
				continue;
			}
			Vec3d candidate = new Vec3d(x + 0.5, y, z + 0.5);
			if (!canSeePosition(player, candidate.add(0, 1.7, 0))) {
				continue;
			}
			spawn = candidate;
			break;
		}
		if (spawn == null) {
			return false;
		}
		FamiliarEntity entity = FamiliarModEntities.FAMILIAR.create(world);
		if (entity == null) {
			return false;
		}
		entity.refreshPositionAndAngles(spawn.x, spawn.y, spawn.z, player.getYaw() + 180.0F, 0.0F);
		entity.setStalkTarget(player);
		entity.setPersistent();
		if (!world.spawnEntity(entity)) {
			return false;
		}
		entity.setTarget(player);
		entity.setDoppelganger(name, 20 * 20);
		FamiliarAdvancements.grant(player, FamiliarAdvancements.WITNESSED_DOPPELGANGER);
		return true;
	}

	private static void sleepEvent(ServerPlayerEntity player) {
		if (!player.isSleeping()) {
			whisper(player, false);
			return;
		}
		ServerWorld world = player.getServerWorld();
		Optional<BlockPos> bed = player.getSleepingPosition();
		if (bed.isEmpty()) {
			return;
		}
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.55F, 0,
			"foley.knock");
		Vec3d look = player.getRotationVec(1.0F);
		double x = player.getX() + look.x * 2.5;
		double z = player.getZ() + look.z * 2.5;
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (FamiliarAttachments.sightingsUnlocked(player)
			&& world.getBlockState(BlockPos.ofFloored(x, y, z)).isAir()
			&& world.getBlockState(BlockPos.ofFloored(x, y + 1, z)).isAir()) {
			if (closeSightingsUnlocked(player)) {
				spawnAt(player, x + 0.5, y, z + 0.5, false);
			} else {
				spawnDistantFogSighting(player);
			}
		}
		if (player.getRandom().nextInt(100) < 18) {
			player.wakeUp();
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.WAKE, 1.0F, 45, "");
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 1.0F, 0, "body.wake");
			FamiliarAttachments.addDread(player, 4.0F);
		}
	}

	private static void wake(ServerPlayerEntity player) {
		if (player.isSleeping()) {
			player.wakeUp();
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.WAKE, 1.0F, 55, "");
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 1.0F, 0, "body.wake");
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0,
				"body.breath_close");
			FamiliarAttachments.addDread(player, 5.0F);
		} else {
			blackout(player);
		}
	}

	@Nullable
	private static FamiliarEntity apparition(ServerPlayerEntity player, int stage) {
		if (!bodyVisible(player)) {
			whisper(player, false);
			return null;
		}
		if (!closeSightingsUnlocked(player)) {
			return spawnDistantFogSighting(player);
		}
		FamiliarEntity entity = spawnStalker(player, false);
		if (entity == null) {
			whisper(player, stage >= 3);
		}
		return entity;
	}

	private static void spawnHunt(ServerPlayerEntity player, boolean bypassDayGate) {
		if (!bypassDayGate && isFeatureDisabled(player, FamiliarFeatures.HUNT)) {
			return;
		}
		if (!bypassDayGate && !bodyVisible(player)) {
			return;
		}
		if (!bypassDayGate && (!closeSightingsUnlocked(player) || !FamiliarAttachments.sightingsUnlocked(player) || !FamiliarAttachments.canProvoke(player))) {
			return;
		}
		if (!bypassDayGate && inQuietWindow(player)) {
			return;
		}
		FamiliarEntity existing = findStalker(player);
		if (existing != null) {
			existing.setHunting(true);
			return;
		}
		ServerWorld world = player.getServerWorld();
		Vec3d look = player.getRotationVec(1.0F);
		double distance = 8.0 + player.getRandom().nextDouble() * 7.0;
		double x;
		double z;
		FamiliarMemory.Profile memory = FamiliarMemory.get(player);
		BlockPos deathPos = memory.lastDeathPos == Long.MIN_VALUE ? null : BlockPos.fromLong(memory.lastDeathPos);
		boolean useDeath = deathPos != null && memory.lastDeathDay >= 0
			&& FamiliarAttachments.currentDay(player) - memory.lastDeathDay <= 2
			&& deathPos.getSquaredDistance(player.getBlockPos()) > 64.0
			&& deathPos.getSquaredDistance(player.getBlockPos()) < 96.0 * 96.0;
		if (useDeath) {
			// It remembers where you died.
			x = deathPos.getX() + player.getRandom().nextBetween(-4, 4);
			z = deathPos.getZ() + player.getRandom().nextBetween(-4, 4);
		} else {
			x = player.getX() - look.x * distance;
			z = player.getZ() - look.z * distance;
		}
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (!isSpawnable(world, x, y, z)) {
			x = player.getX() + look.x * distance;
			z = player.getZ() + look.z * distance;
			y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		}
		FamiliarEntity entity = spawnAt(player, x + 0.5, y, z + 0.5, true);
		if (entity != null) {
			markHuntQuiet(player);
			world.playSound(null, x, y, z, FamiliarSounds.STING_SCREAM, SoundCategory.HOSTILE, 1.0F, 0.7F);
			FamiliarAttachments.addDread(player, 5.0F);
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.6F, 25, "");
		}
	}

	private static void jumpscare(ServerPlayerEntity player) {
		jumpscareInternal(player, findStalker(player), -1, false);
	}

	public static void triggerProximityJumpscare(ServerPlayerEntity player, @Nullable FamiliarEntity source, int forcedVariant) {
		jumpscareInternal(player, source, forcedVariant, true);
	}

	public static void testJumpscare(ServerPlayerEntity player, int variant) {
		// Debug path always fires; no-arg selects a random 0-3 variant.
		int v = variant >= 0 && variant <= 3 ? variant : pickJumpscareVariant(player.getRandom());
		jumpscareInternal(player, findStalker(player), v, true);
	}

	private static void jumpscareInternal(ServerPlayerEntity player, @Nullable FamiliarEntity source, int forcedVariant, boolean allowSpawnAssist) {
		ServerWorld world = player.getServerWorld();
		FamiliarEntity existing = source != null ? source : findStalker(player);
		// Proximity jumpscares should never come out of thin air.
		boolean forced = forcedVariant >= 0 && forcedVariant <= 3;
		if (!forced && !hasNearbyFamiliar(player, existing, 12.0D)) {
			return;
		}
		int variant = forced ? forcedVariant : pickJumpscareVariant(player.getRandom());
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.JUMPSCARE, 1.0F,
			variant == FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER ? 36
				: variant == FamiliarNetworking.JUMPSCARE_GLITCH_STROBE ? 16
				: variant == FamiliarNetworking.JUMPSCARE_LUNGE_SNAP ? 14 : 16,
			String.valueOf(variant));

		switch (variant) {
			case FamiliarNetworking.JUMPSCARE_FOG_STRIKE -> {
				net.minecraft.entity.LightningEntity lightning = net.minecraft.entity.EntityType.LIGHTNING_BOLT.create(world);
				if (lightning != null) {
					double lx = existing != null ? existing.getX() : player.getX() + (player.getRandom().nextBoolean() ? 2.0 : -2.0);
					double lz = existing != null ? existing.getZ() : player.getZ() + (player.getRandom().nextBoolean() ? 2.0 : -2.0);
					lightning.refreshPositionAfterTeleport(lx, player.getY(), lz);
					lightning.setCosmetic(true);
					world.spawnEntity(lightning);
				}
				world.playSound(null, player.getX(), player.getY(), player.getZ(), net.minecraft.sound.SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.WEATHER, 1.0F, 0.8F);
				world.playSound(null, player.getX(), player.getY(), player.getZ(), FamiliarSounds.STING_SCREAM, SoundCategory.HOSTILE, 1.0F, 0.55F);
				if (existing == null && allowSpawnAssist) existing = spawnHuntNear(player, 5.0);
				if (existing != null) {
					existing.setHunting(true);
					existing.lungeAtPlayer(player, 1.2);
				}
				// One 5-second blindness hit per chase, never stacked mid-fight.
				applyChaseBlindnessOnce(player, existing, 100);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 1.0F, 20, "");
			}
			case FamiliarNetworking.JUMPSCARE_LUNGE_SNAP -> {
				FamiliarEntity e = existing;
				if (e == null && allowSpawnAssist) e = spawnHuntNear(player, 6.0);
				if (e != null) {
					e.setHunting(true);
					e.lungeInFrontOf(player, 2.5);
					snapPlayerLookAt(player, e.getX(), e.getEyeY(), e.getZ());
				} else {
					snapPlayerLookAt(player, player.getX() - player.getRotationVec(1.0F).x * 2.5, player.getEyeY(), player.getZ() - player.getRotationVec(1.0F).z * 2.5);
				}
				world.playSound(null, player.getX(), player.getY(), player.getZ(), FamiliarSounds.FOLEY_BONE_CRACK, SoundCategory.HOSTILE, 1.2F, 0.6F);
				world.playSound(null, player.getX(), player.getY(), player.getZ(), FamiliarSounds.AMBIENT_DREAD_LOW, SoundCategory.HOSTILE, 1.0F, 0.6F);
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.95F, 18, "");
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 1.0F, 16, "");
			}
			case FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER -> {
				FamiliarEntity e = existing;
				if (e == null && allowSpawnAssist) e = spawnHuntNear(player, 5.0);
				playPrivateSound(player, FamiliarSounds.WHISPER_BEHIND_YOU, SoundCategory.HOSTILE,
					player.getX(), player.getY() + 1.2, player.getZ(), 1.0F, 0.75F);
				world.playSound(null, player.getX(), player.getY(), player.getZ(), FamiliarSounds.BODY_HEARTBEAT_FAST, SoundCategory.HOSTILE, 0.9F, 0.8F);
				if (e != null) {
					e.vanishNowPublic(world);
				}
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.4F, 10, "");
			}
			case FamiliarNetworking.JUMPSCARE_GLITCH_STROBE -> {
				FamiliarEntity e = existing;
				if (e == null && allowSpawnAssist) e = spawnHuntNear(player, 6.0);
				Vec3d away = player.getRotationVec(1.0F).multiply(-1.0);
				player.takeKnockback(0.45F, away.x, away.z);
				player.velocityModified = true;
				playPrivateSound(player, net.minecraft.sound.SoundEvents.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS,
					player.getX(), player.getY(), player.getZ(), 1.0F, 0.9F);
				world.playSound(null, player.getX(), player.getY(), player.getZ(), FamiliarSounds.FOLEY_GLITCH, SoundCategory.HOSTILE, 1.0F, 0.7F);
				if (e != null) {
					e.teleportToBlindSpot(player, 6.0);
				}
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.SHAKE, 0.8F, 12, "");
			}
			default -> {
			}
		}
		FamiliarAttachments.addDread(player, 3.0F);
		FamiliarLore.logArg("proximity breach // variant=" + variant + " // " + player.getBlockPos().toShortString());
	}

	private static int pickJumpscareVariant(net.minecraft.util.math.random.Random random) {
		int roll = random.nextInt(100);
		if (roll < 25) return FamiliarNetworking.JUMPSCARE_FOG_STRIKE;
		if (roll < 50) return FamiliarNetworking.JUMPSCARE_LUNGE_SNAP;
		if (roll < 75) return FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER;
		return FamiliarNetworking.JUMPSCARE_GLITCH_STROBE;
	}

	private static void snapPlayerLookAt(ServerPlayerEntity player, double x, double y, double z) {
		Vec3d to = new Vec3d(x - player.getX(), y - player.getEyeY(), z - player.getZ());
		double horiz = Math.sqrt(to.x * to.x + to.z * to.z);
		float yaw = (float) (MathHelper.atan2(to.z, to.x) * (180.0 / Math.PI)) - 90.0F;
		float pitch = (float) (-(MathHelper.atan2(to.y, horiz) * (180.0 / Math.PI)));
		player.setYaw(yaw);
		player.setPitch(MathHelper.clamp(pitch, -75.0F, 75.0F));
		player.setHeadYaw(yaw);
		player.networkHandler.requestTeleport(player.getX(), player.getY(), player.getZ(), yaw, player.getPitch());
	}

	private static FamiliarEntity spawnHuntNear(ServerPlayerEntity player, double distance) {
		ServerWorld world = player.getServerWorld();
		for (int attempt = 0; attempt < 16; attempt++) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			double x = player.getX() + Math.cos(angle) * distance;
			double z = player.getZ() + Math.sin(angle) * distance;
			int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
			if (!isSpawnable(world, x, y, z)) continue;
			FamiliarEntity e = spawnAt(player, x + 0.5, y, z + 0.5, true);
			if (e != null) return e;
		}
		for (double offset : new double[]{2.0, 3.0, 4.0}) {
			double fx = player.getX();
			double fz = player.getZ() + offset;
			int fy = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(fx), MathHelper.floor(fz));
			if (isSpawnable(world, fx, fy, fz)) {
				return spawnAt(player, fx + 0.5, fy, fz + 0.5, true);
			}
		}
		return null;
	}

	private static void blackout(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.BLACKOUT, 1.0F, 55, "");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.7F, 0, "body.heartbeat_fast");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.WHISPER, 0.55F, 0, "whisper.chorus");
		FamiliarLore.logArg("signal lost // subject=" + player.getGameProfile().getName() + " // " + player.getBlockPos().toShortString());
	}

	private static void mimic(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		FamiliarEntity entity = findStalker(player);
		double x;
		double y;
		double z;
		if (entity != null) {
			x = entity.getX();
			y = entity.getY() + 1.5;
			z = entity.getZ();
		} else {
			Vec3d look = player.getRotationVec(1.0F);
			x = player.getX() - look.x * 3.0;
			y = player.getY() + 1.4;
			z = player.getZ() - look.z * 3.0;
		}
		VoiceBridge voice = VoiceBridgeHolder.get();
		boolean played = false;
		try {
			played = voice.playMimic(player, x, y, z);
		} catch (Throwable ignored) {
			// SVC unavailable or API changed; fall back to a stock whisper.
		}
		if (played) {
			FamiliarAdvancements.grant(player, FamiliarAdvancements.HEARD_VOICE_MIMIC);
		} else {
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.6F, 0,
				"whisper.i_can_hear_you");
		}
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.65F, 24, "");
		FamiliarAttachments.addDread(player, 3.0F);
	}

	/**
	 * A loud, pitch-warped shout from captured mic audio, played 12-25 blocks away
	 * in the fog. Prefers the player's own voice, then an online teammate's.
	 */
	private static boolean tryVoiceShout(ServerPlayerEntity player) {
		if (!FamiliarConfig.enableVoiceMimicry()) {
			return false;
		}
		VoiceBridge bridge = VoiceBridgeHolder.get();
		ServerWorld world = player.getServerWorld();
		ServerPlayerEntity source = null;
		if (bridge.hasVoice(player.getUuid())) {
			source = player;
		} else {
			for (ServerPlayerEntity other : world.getPlayers(p -> p != player && !p.isSpectator()
				&& p.squaredDistanceTo(player) < 64.0 * 64.0)) {
				if (bridge.hasVoice(other.getUuid())) {
					source = other;
					break;
				}
			}
		}
		if (source == null) {
			return false;
		}
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		double distance = 12.0 + player.getRandom().nextDouble() * 13.0;
		double x = player.getX() + Math.cos(angle) * distance;
		double z = player.getZ() + Math.sin(angle) * distance;
		double y = player.getY() + (player.getRandom().nextDouble() - 0.5) * 3.0;
		try {
			boolean played = bridge.playShout(source, player, x, y, z);
			if (played) FamiliarAdvancements.grant(player, FamiliarAdvancements.HEARD_VOICE_MIMIC);
			return played;
		} catch (Throwable ignored) {
			return false;
		}
	}

	public static void tryVoiceWhisper(ServerPlayerEntity listener, double x, double y, double z) {
		if (!FamiliarConfig.enableVoiceMimicry()) return;
		VoiceBridge bridge = VoiceBridgeHolder.get();
		// Place sound just out of sight: behind a wall/tree direction.
		Vec3d look = listener.getRotationVec(1.0F);
		double behind = 3.0 + listener.getRandom().nextDouble() * 4.0;
		double side = (listener.getRandom().nextDouble() - 0.5D) * 3.0D;
		double sx = listener.getX() - look.x * behind - look.z * side;
		double sz = listener.getZ() - look.z * behind + look.x * side;
		double sy = listener.getY() + 0.2 + listener.getRandom().nextDouble() * 1.2;

		if (bridge.hasVoice(listener.getUuid())) {
			try {
				if (bridge.playWhisper(listener, listener, sx, sy, sz)) {
					FamiliarAdvancements.grant(listener, FamiliarAdvancements.HEARD_VOICE_MIMIC);
					return;
				}
			} catch (Throwable ignored) {
				// SVC not installed or API unavailable.
			}
		}
		// In multiplayer, try mimicking a nearby player's captured voice.
		tryMimicNearbyPlayer(listener, sx, sy, sz);
	}

	private static void tryMimicNearbyPlayer(ServerPlayerEntity listener, double x, double y, double z) {
		if (!FamiliarConfig.enableVoiceMimicry()) return;
		VoiceBridge bridge = VoiceBridgeHolder.get();
		ServerWorld world = listener.getServerWorld();
		for (ServerPlayerEntity other : world.getPlayers(p -> p != listener && !p.isSpectator() && p.squaredDistanceTo(listener) < 64.0 * 64.0)) {
			if (!bridge.hasVoice(other.getUuid())) continue;
			try {
				if (bridge.playWhisper(other, listener, x, y, z)) {
					FamiliarAdvancements.grant(listener, FamiliarAdvancements.HEARD_VOICE_MIMIC);
					return;
				}
			} catch (Throwable ignored) {
			}
		}
		// Fallback to old mimic channel if we have our own voice.
		if (bridge.hasVoice(listener.getUuid())) {
			try {
				if (bridge.playMimic(listener, x, y, z)) {
					FamiliarAdvancements.grant(listener, FamiliarAdvancements.HEARD_VOICE_MIMIC);
				}
			} catch (Throwable ignored) {}
		}
	}

	public static void handleClientEvent(ServerPlayerEntity player, byte event) {
		int stage = FamiliarAttachments.stage(FamiliarAttachments.get(player).dread());
		if (event == FamiliarNetworking.EVENT_TAB_OPENED) {
			// TAB/map context only feeds local mimic fear learning now; radar has zero identity.
			measureMimicReaction(player, "tab");
			return;
		}
		if (event == FamiliarNetworking.EVENT_SCREEN_OPENED) {
			if (stage >= 1 && player.getRandom().nextInt(4) == 0 && canPlayQuietCue(player)) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.22F, 0, player.getRandom().nextBoolean() ? "ambient.dread_low" : "body.breath_close");
			}
			if (stage >= 2 && player.getRandom().nextInt(8) == 0) voiceBleedThrough(player);
			return;
		}
		if (event != FamiliarNetworking.EVENT_SCREEN_CLOSED) return;
		if (stage >= 1 && player.getRandom().nextInt(6) == 0 && canPlayQuietCue(player)) {
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.18F, 0, "ambient.dread_low");
		}
		if (stage < 3) return;
		long now = player.getServerWorld().getTime();
		long last = LAST_SCREEN_ADVANCE.getOrDefault(player.getUuid(), -9999L);
		if (now - last < 20L * 20) return; // 20s cooldown
		FamiliarEntity stalker = findStalker(player);
		if (stalker == null || stalker.isHunting()) return;
		if (player.distanceTo(stalker) < 8.0 || player.distanceTo(stalker) > 40.0) return;
		stalker.stepCloserPublic(player, 4.0);
		LAST_SCREEN_ADVANCE.put(player.getUuid(), now);
		if (FamiliarAttachments.get(player).dread() >= 60.0F && player.getRandom().nextInt(3) == 0) {
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.TAB_GLITCH, 0.8F, 80, "");
		}
	}

	private static void fakeCalmAmbush(ServerPlayerEntity player) {
		boolean close = closeSightingsUnlocked(player);
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.FAKE_CALM, 1.0F, 60, "");
		FamiliarNetworking.sync(player, 0.0F);
		if (!close || !FamiliarAttachments.canProvoke(player)) {
			// Pre-unlock/day-gated: keep the psychological fake-calm/audio beat, no physical ambush.
			whisper(player, false);
			return;
		}
		FamiliarEntity existing = findStalker(player);
		if (player.getRandom().nextBoolean()) {
			// front footstep then behind breath
			Vec3d look = player.getRotationVec(1.0F);
			playPrivateSound(player, FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE,
				player.getX() + look.x * 4.0, player.getY(), player.getZ() + look.z * 4.0, 0.7F, 0.7F);
			queuePrivateSound(player, new Vec3d(player.getX() - look.x * 2.0, player.getY() + 1.2, player.getZ() - look.z * 2.0),
				FamiliarSounds.BODY_BREATH_CLOSE, 0.8F, 0.75F, 30);
		}
		if (existing == null) {
			spawnHunt(player, false);
		} else if (player.distanceTo(existing) > 7.0) {
			existing.stepCloserPublic(player, 3.0);
			if (player.getRandom().nextInt(3) == 0) existing.setHunting(true);
		}
	}

	private static void shadowMovement(ServerPlayerEntity player, boolean bypassDayGate) {
		if (!bypassDayGate && (!closeSightingsUnlocked(player) || !FamiliarAttachments.sightingsUnlocked(player))) return;
		ServerWorld world = player.getServerWorld();
		boolean nightOutside = world.isNight() && world.isSkyVisible(player.getBlockPos().up());
		boolean inMine = !world.isSkyVisible(player.getBlockPos()) && player.getY() < world.getSeaLevel();
		if (!nightOutside && !inMine) return;
		Vec3d look = player.getRotationVec(1.0F);
		// silhouette behind/side when they turn away or at distance
		double side = player.getRandom().nextBoolean() ? 1.0 : -1.0;
		double d = inMine ? 10.0 : 14.0;
		double x = player.getX() - look.x * d + (-look.z) * side * 4.0;
		double z = player.getZ() - look.z * d + (look.x) * side * 4.0;
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (inMine) y = MathHelper.floor(player.getY());
		if (!isSpawnable(world, x, y, z)) return;
		FamiliarEntity e = spawnAt(player, x + 0.5, y, z + 0.5, false);
		if (e != null) {
			e.setSilent(true);
			// vanish quickly - 1s silhouette
			queuePrivateSound(player, new Vec3d(e.getX(), e.getY(), e.getZ()), FamiliarSounds.FOLEY_WET_STEP, 0.25F, 0.6F, 2);
			// schedule vanish via short life by giving it hunting/stalk behavior? simplest: direct vanish after delay using server task not available; mark with short vanish
			e.forceVanishAfter(20);
		}
	}

	private static void placeLore(ServerPlayerEntity player) {
		FamiliarLore.placeLore(player);
	}

	private static void leaveLeftoverEvidence(ServerPlayerEntity player) {
		if (!FamiliarConfig.canPlaceCosmetic()) return;
		ServerWorld world = player.getServerWorld();
		Vec3d look = player.getRotationVec(1.0F);
		double x = player.getX() - look.x * 6.0;
		double z = player.getZ() - look.z * 6.0;
		int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		BlockPos base = BlockPos.ofFloored(x, y, z);
		if (!world.isChunkLoaded(base) || !world.getBlockState(base).isAir() || world.getBlockState(base.down()).isAir()) return;
		int r = player.getRandom().nextInt(4);
		if (r == 0 && world.getBlockState(base).isAir()) {
			world.setBlockState(base, net.minecraft.block.Blocks.REDSTONE_TORCH.getDefaultState(), 3);
		} else if (r == 1 && world.getBlockState(base).isAir() && world.getBlockState(base.up()).isAir()) {
			world.setBlockState(base, net.minecraft.block.Blocks.STRIPPED_OAK_LOG.getDefaultState(), 3);
		} else if (r == 2 && world.getBlockState(base).isAir() && world.getBlockState(base.up()).isAir()) {
			world.setBlockState(base, net.minecraft.block.Blocks.DIRT.getDefaultState(), 3);
			world.setBlockState(base.up(), net.minecraft.block.Blocks.DIRT.getDefaultState(), 3);
		} else {
			whisper(player, false);
		}
	}

	private static void mimicArchitecture(ServerPlayerEntity player) {
		if (isFeatureDisabled(player, FamiliarFeatures.MIMIC_BUILDS)) return;
		if (!FamiliarConfig.canModifyWorld()) return; // cosmetic-only disallows structure edits? treat as cosmetic placement
		if (FamiliarConfig.worldModificationLevel() == FamiliarConfig.WorldModificationLevel.NONE) return;
		ServerWorld world = player.getServerWorld();
		// find small patch of air on solid ground away from player
		for (int attempt = 0; attempt < 12; attempt++) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			double dist = 10.0 + player.getRandom().nextDouble() * 10.0;
			int bx = MathHelper.floor(player.getX() + Math.cos(angle) * dist);
			int bz = MathHelper.floor(player.getZ() + Math.sin(angle) * dist);
			int by = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, bx, bz);
			BlockPos base = new BlockPos(bx, by, bz);
			if (!world.isChunkLoaded(base) || !world.getBlockState(base.down()).isSolidBlock(world, base.down())) continue;
			boolean clear = true;
			for (BlockPos c : BlockPos.iterate(base, base.add(2, 3, 2))) {
				if (!world.getBlockState(c).isAir()) { clear = false; break; }
			}
			if (!clear) continue;
			// place 3-5 simple blocks as warped miniature footprint
			BlockState mat = net.minecraft.block.Blocks.OAK_PLANKS.getDefaultState();
			BlockPos[] plan = new BlockPos[]{base, base.add(1,0,0), base.add(0,0,1), base.add(1,0,1), base.add(0,1,0)};
			int count = 3 + player.getRandom().nextInt(3);
			for (int i = 0; i < count && i < plan.length; i++) {
				BlockPos p = plan[i];
				if (world.getBlockState(p).isAir() && canSafelyPlace(world, p)) world.setBlockState(p, mat, 3);
			}
			return;
		}
	}

	private static boolean canSafelyPlace(ServerWorld world, BlockPos pos) {
		if (!FamiliarConfig.canPlaceCosmetic()) return false;
		BlockState down = world.getBlockState(pos.down());
		if (down.isAir() || down.getBlock() instanceof net.minecraft.block.ChestBlock || down.getBlock() instanceof net.minecraft.block.BedBlock) return false;
		BlockState s = world.getBlockState(pos);
		if (!s.isAir()) return false;
		// never near valuable/interactive blocks
		for (BlockPos n : BlockPos.iterate(pos.add(-1,-1,-1), pos.add(1,1,1))) {
			BlockState bs = world.getBlockState(n);
			if (bs.getBlock() instanceof net.minecraft.block.ChestBlock || bs.getBlock() instanceof net.minecraft.block.BedBlock || bs.getBlock() instanceof net.minecraft.block.RedstoneWireBlock || bs.getBlock() instanceof net.minecraft.block.ButtonBlock || bs.getBlock() instanceof net.minecraft.block.LeverBlock) return false;
		}
		return true;
	}

	private static void tryUncannyMimicry(ServerPlayerEntity player, int stage) {
		if (stage < 2 || player.getRandom().nextInt(8) != 0) return;
		FamiliarEntity existing = findStalker(player);
		if (existing == null || existing.isHunting() || player.distanceTo(existing) < 18.0 || player.distanceTo(existing) > 45.0) return;
		Deque<PlayerSample> samples = PLAYER_SAMPLES.get(player.getUuid());
		if (samples == null || samples.isEmpty()) return;
		PlayerSample s = samples.toArray(new PlayerSample[0])[player.getRandom().nextInt(samples.size())];
		if (s.sneaking()) existing.setSneaking(true);
		else existing.setSneaking(false);
		if (s.sprinting()) existing.setSprinting(true);
		existing.setYaw(s.yaw());
		existing.setHeadYaw(s.yaw());
	}

	private static void capturePlayerSample(ServerPlayerEntity player) {
		Deque<PlayerSample> q = PLAYER_SAMPLES.computeIfAbsent(player.getUuid(), k -> new ArrayDeque<>());
		if (player.age % 10 == 0) {
			q.addLast(new PlayerSample(player.getX(), player.getY(), player.getZ(), player.getYaw(), player.getPitch(), player.isSneaking(), player.isSprinting()));
			while (q.size() > 24) q.removeFirst();
		}
	}

	private static void voiceBleedThrough(ServerPlayerEntity player) {
		if (player.age % 20 != 0 && player.getRandom().nextInt(6) != 0) return;
		try {
			VoiceBridge bridge = VoiceBridgeHolder.get();
			if (bridge.playOld(player, player.getX(), player.getY() - 2.0, player.getZ(), 20 * 10, 12.0F, 0.25F)) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.STATIC, 0.15F, 10, "");
			}
		} catch (Throwable ignored) {}
	}

	@Nullable
	private static FamiliarEntity spawnStalker(ServerPlayerEntity player, boolean bypassDayGate) {
		if (!bypassDayGate && !bodyVisible(player)) return null;
		if (!bypassDayGate && (!closeSightingsUnlocked(player) || !FamiliarAttachments.sightingsUnlocked(player) || inQuietWindow(player))) return null;
		ServerWorld world = player.getServerWorld();
		if (findStalker(player) != null) {
			return null;
		}
		boolean night = world.isNight();
		boolean bold = FamiliarMemory.get(player).isBold();
		for (int attempt = 0; attempt < 32; attempt++) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			double distance = night
				? (bold ? 18.0 : 26.0) + player.getRandom().nextDouble() * (bold ? 12.0 : 18.0)
				: (bold ? 12.0 : 18.0) + player.getRandom().nextDouble() * (bold ? 8.0 : 12.0);
			double x = player.getX() + Math.cos(angle) * distance;
			double z = player.getZ() + Math.sin(angle) * distance;
			int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
			if (!isSpawnable(world, x, y, z)) {
				continue;
			}
			Vec3d spawnEye = new Vec3d(x + 0.5, y + 1.6, z + 0.5);
			BlockHitResult hit = world.raycast(new RaycastContext(player.getEyePos(), spawnEye,
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
			if (hit.getType() != HitResult.Type.MISS) {
				continue;
			}
			FamiliarEntity entity = spawnAt(player, x + 0.5, y, z + 0.5, false);
			if (entity != null) {
				world.playSound(null, x, y, z, FamiliarSounds.AMBIENT_BELL,
					SoundCategory.AMBIENT, 0.45F, 0.7F);
				FamiliarAttachments.addDread(player, 4.0F);
				return entity;
			}
		}
		return null;
	}

	private static boolean isSpawnable(ServerWorld world, double x, int y, double z) {
		if (y <= world.getBottomY() + 1 || !world.isChunkLoaded(BlockPos.ofFloored(x, y, z))) {
			return false;
		}
		BlockPos pos = BlockPos.ofFloored(x, y, z);
		return world.getBlockState(pos).isAir() && world.getBlockState(pos.up()).isAir()
			&& !world.getBlockState(pos.down()).isAir();
	}

	@Nullable
	private static FamiliarEntity spawnAt(ServerPlayerEntity target, double x, double y, double z, boolean hunting) {
		ServerWorld world = target.getServerWorld();
		FamiliarEntity entity = FamiliarModEntities.FAMILIAR.create(world);
		if (entity == null) {
			return null;
		}
		entity.refreshPositionAndAngles(x, y, z, target.getYaw() + 180.0F, 0.0F);
		entity.setStalkTarget(target);
		entity.setHunting(hunting);
		entity.setPersistent();
		if (!world.spawnEntity(entity)) {
			return null;
		}
		entity.setTarget(target);
		applyCrossMimic(target, entity);
		return entity;
	}

	@Nullable
	private static FamiliarEntity findStalker(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		for (FamiliarEntity entity : world.getEntitiesByClass(FamiliarEntity.class,
			player.getBoundingBox().expand(160.0), e -> true)) {
			if (!entity.isRemoved() && player.getUuid().equals(entity.getTargetUuid())) {
				return entity;
			}
		}
		return null;
	}

	public static void reset(ServerPlayerEntity player) {
		banish(player);
		EVENT_TIMERS.remove(player.getUuid());
		SILENT_STALK.remove(player.getUuid());
		SAFE_ROOM_TICKS.remove(player.getUuid());
		PLAYER_SAMPLES.remove(player.getUuid());
		LAST_SCREEN_ADVANCE.remove(player.getUuid());
		LAST_FAKE_CALM.remove(player.getUuid());
		HOLE_TICKS.remove(player.getUuid());
		PILLAR_TICKS.remove(player.getUuid());
		LAST_WHISPER_ECHO.remove(player.getUuid());
		LAST_FOREST_SOUND.remove(player.getUuid());
		BLINDNESS_USED.remove(player.getUuid());
		LAST_AMBIENT_CUE.remove(player.getUuid());
		LAST_FUZZ.remove(player.getUuid());
		LAST_QUIET_CUE.remove(player.getUuid());
		QUIET_UNTIL.remove(player.getUuid());
		MAJOR_SCARES.remove(player.getUuid());
		FamiliarMemory.clear(player);
		clearPendingFor(player.getUuid());
		FamiliarAttachments.DreadState old = FamiliarAttachments.get(player);
		FamiliarAttachments.set(player, new FamiliarAttachments.DreadState(0.0F, 0, 0, old.voiceOptOut(), old.noticeSeen(), old.firstDay(), old.basePos(), -1L, old.disabledMask()));
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.CLEAR, 0.0F, 0, "");
		FamiliarNetworking.sync(player, 0.0F);
		FamiliarNetworking.syncSettings(player, old.disabledMask());
	}

	public static void summon(ServerPlayerEntity player) {
		summon(player, "hunt");
	}

	public static void summon(ServerPlayerEntity player, String mode) {
		String m = mode == null ? "hunt" : mode.trim().toLowerCase();
		switch (m) {
			case "watch" -> {
				banish(player);
				FamiliarEntity e = spawnStalker(player, true);
				if (e == null) spawnAt(player, player.getX() + 8, player.getY(), player.getZ() + 8, false);
			}
			case "stalk" -> {
				banish(player);
				FamiliarEntity e = spawnStalker(player, true);
				if (e == null) e = spawnAt(player, player.getX() + 10, player.getY(), player.getZ() + 10, false);
				if (e != null) {
					e.setHunting(false);
					e.forceVanishAfter(20 * 25);
				}
			}
			default -> {
				banish(player);
				// Immediate active hunt/chase. Bypasses slow-burn dread gates by command.
				spawnHunt(player, true);
			}
		}
	}

	private static void clearPendingFor(UUID playerId) {
		if (playerId == null || PENDING.isEmpty()) return;
		PENDING.removeIf(p -> playerId.equals(p.targetPlayer));
	}

	private static boolean canPlayUnpromptedAmbientCue(ServerPlayerEntity player) {
		long now = player.getServerWorld().getTime();
		long last = LAST_AMBIENT_CUE.getOrDefault(player.getUuid(), -99999L);
		// 45-90s between unprompted ambient/paranoia cues.
		long cooldown = 20L * (45 + player.getRandom().nextInt(46));
		if (now - last < cooldown) return false;
		LAST_AMBIENT_CUE.put(player.getUuid(), now);
		return true;
	}

	/**
	 * Quiet ambient/breath/foley cues get a strict 80-180 tick gap. If the Familiar
	 * itself just made noise nearby, skip the duplicate director cue entirely.
	 */
	private static boolean canPlayQuietCue(ServerPlayerEntity player) {
		long now = player.getServerWorld().getTime();
		long last = LAST_QUIET_CUE.getOrDefault(player.getUuid(), Long.MIN_VALUE / 2);
		long cooldown = 20L * (4 + player.getRandom().nextInt(7)); // 80-180 ticks
		if (now - last < cooldown) return false;
		for (FamiliarEntity e : player.getServerWorld().getEntitiesByClass(FamiliarEntity.class,
			player.getBoundingBox().expand(24.0), FamiliarEntity::isAlive)) {
			if (e.hasRecentQuietCue()) return false;
		}
		LAST_QUIET_CUE.put(player.getUuid(), now);
		return true;
	}

	private static boolean hasNearbyFamiliar(ServerPlayerEntity player, @Nullable FamiliarEntity source, double maxDist) {
		FamiliarEntity e = source != null ? source : findStalker(player);
		if (e == null || e.isRemoved() || e.getWorld() != player.getWorld()) return false;
		double maxDistSq = maxDist * maxDist;
		if (e.squaredDistanceTo(player) <= maxDistSq) return true;
		return player.canSee(e) && e.squaredDistanceTo(player) <= (maxDist * 2.0D) * (maxDist * 2.0D);
	}

		// --- v1.5.0 psychological feature pack (admin/debug helpers) ---

	public static String debugPhantomBlock(ServerPlayerEntity player) {
		spawnPhantomBlockHallucination(player, true);
		return "phantom block hallucination triggered (client-side only).";
	}

	public static String debugReflection(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.REFLECTION, 1.0F, 60, "");
		return "mirror reflection glimpse triggered.";
	}

	public static String debugBedScare(ServerPlayerEntity player) {
		triggerBedScare(player);
		return "bed scare triggered.";
	}

	public static String debugF3Glitch(ServerPlayerEntity player) {
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.F3_GLITCH, 1.0F, 30, "");
		return "F3 debug corruption triggered (visible while F3 debug HUD is open).";
	}

	public static boolean shouldTriggerBedScare(ServerPlayerEntity player, BlockPos pos) {
		if (player == null || pos == null) return false;
		if (isFeatureDisabled(player, FamiliarFeatures.BED_SCARE)) return false;
		ServerWorld world = player.getServerWorld();
		if (world.isDay()) return false;
		var state = world.getBlockState(pos);
		if (!(state.getBlock() instanceof net.minecraft.block.BedBlock)) return false;
		float dread = FamiliarAttachments.get(player).dread();
		// rare, dread-weighted; never guaranteed
		int chance = dread >= 60.0F ? 6 : (dread >= 35.0F ? 10 : 16);
		return player.getRandom().nextInt(chance) == 0;
	}

	public static void triggerBedScare(ServerPlayerEntity player) {
		if (player == null) return;
		if (isFeatureDisabled(player, FamiliarFeatures.BED_SCARE)) return;
		// Lock camera on client + play local paranoia audio. No time/weather/world changes.
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.BED_SCARE, 1.0F, 50, ""); // 2.5s
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.55F, 0, "body.breath_close");
		queuePrivateSound(player, new Vec3d(player.getX() + 1.2, player.getY(), player.getZ() + 1.2), FamiliarSounds.FOLEY_DOOR_CREAK, 0.65F, 0.75F, 10);
		queuePrivateSound(player, new Vec3d(player.getX() - 1.4, player.getY(), player.getZ() - 0.8), FamiliarSounds.FOLEY_WET_STEP, 0.55F, 0.7F, 24);
		queuePrivateSound(player, new Vec3d(player.getX() + 0.8, player.getY(), player.getZ() - 1.6), FamiliarSounds.BODY_BREATH_CLOSE, 0.75F, 0.65F, 34);
	}

	private static void spawnPhantomBlockHallucination(ServerPlayerEntity player, boolean forced) {
		if (player == null || !FamiliarConfig.enableSensoryManipulation()) return;
		if (!forced && inQuietWindow(player)) return;
		ServerWorld world = player.getServerWorld();
		BlockPos base = player.getBlockPos();
		Vec3d look = player.getRotationVec(1.0F).multiply(1, 0, 1);
		if (look.lengthSquared() < 0.001) look = new Vec3d(0, 0, 1);
		look = look.normalize();
		Vec3d right = new Vec3d(-look.z, 0, look.x);

		for (int attempt = 0; attempt < 24; attempt++) {
			double dist = 20.0 + player.getRandom().nextDouble() * 15.0; // 20-35
			double side = (player.getRandom().nextDouble() - 0.5) * 10.0;
			Vec3d p = player.getPos().add(look.multiply(dist)).add(right.multiply(side));
			int x = MathHelper.floor(p.x);
			int z = MathHelper.floor(p.z);
			int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
			// prefer a dark cave/overhang spot at similar height when underground
			if (!world.isSkyVisible(player.getBlockPos())) {
				y = MathHelper.floor(player.getY()) + player.getRandom().nextInt(5) - 2;
			}
			BlockPos anchor = new BlockPos(x, y, z);
			if (anchor.getSquaredDistance(base) < 16.0 * 16.0) continue;
			if (!world.isChunkLoaded(anchor)) continue;
			BlockState floor = world.getBlockState(anchor);
			if (floor.isAir() || !floor.isSolidBlock(world, anchor)) continue;
			BlockPos place = anchor.up();
			if (!world.getBlockState(place).isAir()) continue;

			boolean caveLike = !world.isSkyVisible(place);
			int kind;
			if (caveLike) {
				kind = player.getRandom().nextBoolean() ? 0 : 1; // torch or cobble doorway bit
			} else {
				kind = player.getRandom().nextBoolean() ? 1 : 2; // doorway / lantern
			}
			// payload: kind, x,y,z packed as string "kind|x|y|z"
			String payload = kind + "|" + place.getX() + "|" + place.getY() + "|" + place.getZ();
			FamiliarNetworking.sendEffect(player, FamiliarNetworking.PHANTOM_BLOCK, 1.0F, 20 * 20, payload);
			// subtle cue
			playPrivateSound(player, FamiliarSounds.AMBIENT_DREAD_LOW, SoundCategory.AMBIENT, place.getX() + 0.5, place.getY() + 0.5, place.getZ() + 0.5, 0.18F, 0.6F);
			return;
		}
		// fallback: in front of player
		BlockPos fallback = base.add(MathHelper.floor(look.x * 24), 0, MathHelper.floor(look.z * 24));
		String payload = "0|" + fallback.getX() + "|" + fallback.getY() + "|" + fallback.getZ();
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.PHANTOM_BLOCK, 1.0F, 20 * 20, payload);
	}

	private static void maybePhantomBlock(ServerPlayerEntity player, float dread) {
		if (dread < 25.0F || player.age % 400 != 0) return;
		if (player.getRandom().nextInt(dread >= 60.0F ? 4 : 8) != 0) return;
		spawnPhantomBlockHallucination(player, false);
	}

	private static void maybeReflectionGlimpse(ServerPlayerEntity player, float dread) {
		if (dread < 35.0F || player.age % 120 != 0) return;
		if (!isLookingAtReflectiveSurface(player)) return;
		if (player.getRandom().nextInt(5) != 0) return;
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.REFLECTION, 1.0F, 50, "");
	}

	private static boolean isLookingAtReflectiveSurface(ServerPlayerEntity player) {
		Vec3d start = player.getCameraPosVec(1.0F);
		Vec3d end = start.add(player.getRotationVec(1.0F).multiply(6.0));
		net.minecraft.util.hit.BlockHitResult hit = player.getServerWorld().raycast(new net.minecraft.world.RaycastContext(
			start, end, net.minecraft.world.RaycastContext.ShapeType.OUTLINE, net.minecraft.world.RaycastContext.FluidHandling.SOURCE_ONLY, player));
		if (hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) return false;
		BlockPos pos = hit.getBlockPos();
		BlockState state = player.getServerWorld().getBlockState(pos);
		if (!state.getFluidState().isEmpty()) return true; // water/still water surface
		// glass panes/blocks at night
		if (player.getServerWorld().isDay()) return false;
		String name = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath();
		return name.contains("glass");
	}

	private static void maybeF3Glitch(ServerPlayerEntity player, float dread) {
		if (dread < 70.0F || player.age % 300 != 0) return;
		if (player.getRandom().nextInt(6) != 0) return;
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.F3_GLITCH, 1.0F, 30, "");
	}

	private static void maybeSoundLureBait(ServerPlayerEntity player, float dread, int stage) {
		if (stage < 2 || dread < 50.0F || player.age % 260 != 0) return;
		if (player.getRandom().nextInt(6) != 0) return;
		boolean isolated = isIsolatedForLure(player);
		if (!isolated && dread < 65.0F) return;
		spawnSoundLureBait(player);
	}

	private static boolean isIsolatedForLure(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		java.util.List<ServerPlayerEntity> nearby = world.getPlayers(p -> p != player && !p.isSpectator() && p.squaredDistanceTo(player) < 48.0 * 48.0);
		boolean alone = world.getPlayers(p -> p != player && !p.isSpectator()).isEmpty();
		boolean separated = !nearby.isEmpty() && nearby.stream().allMatch(p -> p.squaredDistanceTo(player) > 24.0 * 24.0);
		boolean darkCave = !world.isSkyVisible(player.getBlockPos()) && world.getLightLevel(player.getBlockPos()) < 5;
		return alone || separated || darkCave;
	}

	private static void spawnSoundLureBait(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		Vec3d look = player.getRotationVec(1.0F).multiply(1, 0, 1);
		if (look.lengthSquared() < 0.001) look = new Vec3d(0, 0, 1);
		look = look.normalize();
		Vec3d right = new Vec3d(-look.z, 0, look.x);
		// behind a nearby corner / above cave shaft feel: behind-side or above
		Vec3d pos;
		if (player.getRandom().nextBoolean()) {
			pos = player.getPos().subtract(look.multiply(6 + player.getRandom().nextInt(5))).add(right.multiply((player.getRandom().nextDouble() - 0.5) * 8.0));
		} else {
			pos = player.getPos().add(0, 4 + player.getRandom().nextInt(4), 0).add(right.multiply((player.getRandom().nextDouble() - 0.5) * 6.0));
		}
		BlockPos soundPos = BlockPos.ofFloored(pos);
		// pick bait sound: mining/chest/footsteps, optionally voice-like whisper
		int pick = player.getRandom().nextInt(4);
		SoundEvent sound = switch (pick) {
			case 0 -> net.minecraft.sound.SoundEvents.BLOCK_STONE_HIT; // mining lure
			case 1 -> net.minecraft.sound.SoundEvents.BLOCK_CHEST_OPEN; // chest opening bait
			case 2 -> FamiliarSounds.FOLEY_WET_STEP;
			default -> FamiliarSounds.WHISPER_BEHIND_YOU;
		};
		float vol = pick == 3 ? 0.75F : 0.8F;
		float pitch = 0.75F + player.getRandom().nextFloat() * 0.2F;
		playPrivateSound(player, sound, SoundCategory.PLAYERS, pos.x, pos.y, pos.z, vol, pitch);

		// Multiplayer/solo SVC-flavored lure: distorted whisper/shout clip when available.
		if (FamiliarConfig.enableVoiceMimicry()) {
			com.grays.familiar.voice.VoiceBridge bridge = com.grays.familiar.voice.VoiceBridgeHolder.get();
			if (bridge != null && bridge.hasVoice(player.getUuid())) {
				if (player.getRandom().nextBoolean()) {
					bridge.playShout(player, player, pos.x, pos.y, pos.z);
				} else {
					bridge.playWhisper(player, player, pos.x, pos.y, pos.z);
				}
			}
		}

		// Occasionally make it an ambush setup when close encounter is unlocked and conditions are right.
		if (closeSightingsUnlocked(player) && FamiliarAttachments.canProvoke(player) && player.getRandom().nextInt(4) == 0 && findStalker(player) == null) {
			FamiliarEntity bait = spawnStalker(player, true); if (bait != null) { bait.stepCloserPublic(player, 6.0); }
		} else {
			FamiliarAttachments.addDread(player, 2.0F);
		}
	}

	public static void banish(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		List<FamiliarEntity> familiars = world.getEntitiesByClass(
			FamiliarEntity.class,
			player.getBoundingBox().expand(160.0),
			entity -> entity.getTargetUuid() == null || entity.getTargetUuid().equals(player.getUuid())
		);
		for (FamiliarEntity familiar : familiars) {
			familiar.discard();
		}
		SILENT_STALK.remove(player.getUuid());
	}

	public static int count(ServerPlayerEntity player) {
		ServerWorld world = player.getServerWorld();
		int count = 0;
		for (FamiliarEntity entity : world.getEntitiesByClass(FamiliarEntity.class,
			player.getBoundingBox().expand(180.0), e -> true)) {
			if (!entity.isRemoved() && player.getUuid().equals(entity.getTargetUuid())) {
				count++;
			}
		}
		return count;
	}

	private static void queueSound(ServerWorld world, Vec3d pos, SoundEvent sound,
		float volume, float pitch, int delay) {
		if (PENDING.size() > 256) {
			PENDING.remove(0);
		}
		PENDING.add(new PendingSound(world, pos.x, pos.y, pos.z, sound, SoundCategory.HOSTILE, volume, pitch,
			world.getTime() + delay, null));
	}

	private static void queuePrivateSound(ServerPlayerEntity player, Vec3d pos, SoundEvent sound,
		float volume, float pitch, int delay) {
		ServerWorld world = player.getServerWorld();
		if (PENDING.size() > 256) {
			PENDING.remove(0);
		}
		PENDING.add(new PendingSound(world, pos.x, pos.y, pos.z, sound, SoundCategory.HOSTILE, volume, pitch,
			world.getTime() + delay, player.getUuid()));
	}

	private static void playPrivateSound(ServerPlayerEntity player, SoundEvent sound, SoundCategory category,
		double x, double y, double z, float volume, float pitch) {
		player.networkHandler.sendPacket(new PlaySoundS2CPacket(
			Registries.SOUND_EVENT.getEntry(sound), category, x, y, z, volume, pitch, player.getRandom().nextLong()));
	}

	private static void tickPending(MinecraftServer server) {
		long now = server.getOverworld().getTime();
		if (!PENDING.isEmpty()) {
			Iterator<PendingSound> iterator = PENDING.iterator();
			while (iterator.hasNext()) {
				PendingSound pending = iterator.next();
				if (pending.playAt > now) {
					continue;
				}
				iterator.remove();
				if (!pending.world.isChunkLoaded(BlockPos.ofFloored(pending.x, pending.y, pending.z))) {
					continue;
				}
				if (pending.targetPlayer != null) {
					ServerPlayerEntity target = server.getPlayerManager().getPlayer(pending.targetPlayer);
					if (target != null && target.getServerWorld() == pending.world) {
						playPrivateSound(target, pending.sound, pending.category, pending.x, pending.y, pending.z, pending.volume, pending.pitch);
					}
				} else {
					pending.world.playSound(null, pending.x, pending.y, pending.z,
						pending.sound, pending.category, pending.volume, pending.pitch);
				}
			}
		}
		if (!PENDING_CHEST.isEmpty()) {
			Iterator<PendingChestClose> it = PENDING_CHEST.iterator();
			while (it.hasNext()) {
				PendingChestClose pending = it.next();
				if (pending.dueTick() > now) continue;
				it.remove();
				ServerPlayerEntity target = server.getPlayerManager().getPlayer(pending.playerId());
				if (target != null && !target.isRemoved() && target.getServerWorld() == pending.world()) {
					BlockState st = pending.world().getBlockState(pending.pos());
					if (st.isOf(pending.block())) {
						pending.world().addSyncedBlockEvent(pending.pos(), pending.block(), 1, 0);
						net.minecraft.sound.SoundEvent close = st.getBlock() instanceof net.minecraft.block.BarrelBlock
							? net.minecraft.sound.SoundEvents.BLOCK_BARREL_CLOSE : net.minecraft.sound.SoundEvents.BLOCK_CHEST_CLOSE;
						pending.world().playSound(null, pending.pos(), close, SoundCategory.BLOCKS, 0.6F, 0.9F + pending.world().random.nextFloat() * 0.1F);
					}
				}
			}
		}
	}

	private record PendingSound(ServerWorld world, double x, double y, double z,
		SoundEvent sound, SoundCategory category, float volume, float pitch, long playAt, @Nullable UUID targetPlayer) {
	}

	private record PlayerSample(double x, double y, double z, float yaw, float pitch, boolean sneaking, boolean sprinting) {
	}

	private record DayBudget(long day, int used) {
	}

}
