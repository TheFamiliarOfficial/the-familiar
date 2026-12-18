package com.grays.familiar;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.grays.familiar.voice.VoiceBridgeHolder;
import com.grays.familiar.voice.VoiceBridge;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;

/**
 * Player-facing control for the thing that follows.
 */
public final class FamiliarCommands {
	private static final String[] TEST_EVENTS = new String[]{
		"fog","peripheral","shadow","fake_weather","tooltip_glitch","delayed_echo","fake_base","inventory_ambience","bleed_through","torch_sabotage","gaslight","chest_peek","mimic_architecture","evidence","fake_calm","uncanny_mimicry","tab_glitch","silent_stalk","adaptive_hole","safe_room","animal_panic","whisper_echo","dread_contagion","lore","log_arg","jumpscare","blackout","mimic_voice","voice_shout","doppelganger","breach","spider_climb","cross_mimic","lure","calling_card",
		"phantom_block","reflection","bed_scare","f3_glitch"
	};
	private static final String[] SOUND_KEYS = new String[]{
		"ambient.dread_low","ambient.dread_high","ambient.chase","ambient.radio","ambient.bell",
		"body.heartbeat","body.heartbeat_fast","body.breath","body.breath_close","body.wake",
		"foley.knock","foley.bone_crack","foley.wet_step","foley.door_creak","foley.static_burst","foley.glitch",
		"sting.scream","sting.hit","sting.jumpscare",
		"entity.idle","entity.hurt","entity.death",
		"whisper.behind_you","whisper.dont_look","whisper.i_see_you","whisper.your_name","whisper.let_me_in","whisper.hello","whisper.im_sorry","whisper.look_at_me","whisper.why_did_you_leave","whisper.shouldnt_come","whisper.so_dark","whisper.already_inside","whisper.dont_turn_around","whisper.i_can_hear_you","whisper.stay","whisper.wake_up","whisper.not_alone","whisper.closer","whisper.behind_you_rev","whisper.your_name_rev","whisper.chorus"
	};
	private FamiliarCommands() {
	}

	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("familiar")
				.then(CommandManager.literal("status").executes(context -> status(context.getSource())))
				.then(CommandManager.literal("voice")
					.then(CommandManager.literal("on").executes(context -> voice(context.getSource(), true)))
					.then(CommandManager.literal("off").executes(context -> voice(context.getSource(), false))))
				.then(CommandManager.literal("features").executes(context -> listFeatures(context.getSource())))
				.then(CommandManager.literal("ignore")
					.then(CommandManager.argument("feature", StringArgumentType.word())
						.suggests((ctx, builder) -> {
							builder.suggest("all");
							for (FamiliarFeatures.Feature f : FamiliarFeatures.VALUES) builder.suggest(f.id());
							return builder.buildFuture();
						})
						.executes(context -> setFeatureIgnored(context.getSource(), StringArgumentType.getString(context, "feature"), true))))
				.then(CommandManager.literal("unignore")
					.then(CommandManager.argument("feature", StringArgumentType.word())
						.suggests((ctx, builder) -> {
							builder.suggest("all");
							for (FamiliarFeatures.Feature f : FamiliarFeatures.VALUES) builder.suggest(f.id());
							return builder.buildFuture();
						})
						.executes(context -> setFeatureIgnored(context.getSource(), StringArgumentType.getString(context, "feature"), false))))
				.then(CommandManager.literal("toggle")
					.then(CommandManager.argument("feature", StringArgumentType.word())
						.suggests((ctx, builder) -> {
							builder.suggest("all");
							for (FamiliarFeatures.Feature f : FamiliarFeatures.VALUES) builder.suggest(f.id());
							return builder.buildFuture();
						})
						.executes(context -> toggleFeature(context.getSource(), StringArgumentType.getString(context, "feature")))))
				.then(CommandManager.literal("dread")
					.requires(FamiliarCommands::isAdmin)
					.then(CommandManager.literal("add")
						.then(CommandManager.argument("amount", FloatArgumentType.floatArg(0.0F, 100.0F))
							.executes(context -> addDread(context.getSource(),
								FloatArgumentType.getFloat(context, "amount")))))
					.then(CommandManager.literal("set")
						.then(CommandManager.argument("amount", FloatArgumentType.floatArg(0.0F, 100.0F))
							.executes(context -> setDread(context.getSource(),
								FloatArgumentType.getFloat(context, "amount"))))))
				.then(CommandManager.literal("summon")
					.requires(FamiliarCommands::isAdmin)
					.executes(context -> summon(context.getSource(), "hunt"))
					.then(CommandManager.argument("mode", StringArgumentType.word())
						.suggests((ctx, builder) -> { builder.suggest("watch"); builder.suggest("stalk"); builder.suggest("hunt"); return builder.buildFuture(); })
						.executes(context -> summon(context.getSource(), StringArgumentType.getString(context, "mode")))))
				.then(CommandManager.literal("banish")
					.requires(FamiliarCommands::isAdmin)
					.executes(context -> banish(context.getSource())))
				.then(CommandManager.literal("reset")
					.requires(FamiliarCommands::isAdmin)
					.executes(context -> reset(context.getSource())))
				.then(CommandManager.literal("test")
					.requires(FamiliarCommands::isAdmin)
					.then(CommandManager.literal("all").executes(context -> listTests(context.getSource())))
					.then(CommandManager.literal("jumpscare")
						.executes(context -> testJumpscare(context.getSource(), -1))
						.then(CommandManager.argument("variant", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3))
							.executes(context -> testJumpscare(context.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "variant")))))
					.then(CommandManager.argument("event", StringArgumentType.word())
						.suggests((ctx, builder) -> {
							for (String s : TEST_EVENTS) builder.suggest(s);
							builder.suggest("jumpscare");
							return builder.buildFuture();
						})
						.executes(context -> testEvent(context.getSource(), StringArgumentType.getString(context, "event")))))
				.then(CommandManager.literal("test_all")
					.requires(FamiliarCommands::isAdmin)
					.executes(context -> testAllFeatures(context.getSource())))
				.then(CommandManager.literal("test_sound")
					.requires(FamiliarCommands::isAdmin)
					.then(CommandManager.literal("all").executes(context -> testAllSounds(context.getSource())))
					.then(CommandManager.argument("key", StringArgumentType.greedyString())
						.suggests((ctx, builder) -> {
							for (String s : SOUND_KEYS) builder.suggest(s);
							return builder.buildFuture();
						})
						.executes(context -> testSound(context.getSource(), StringArgumentType.getString(context, "key")))))
				.then(CommandManager.literal("debug")
					.requires(FamiliarCommands::isAdmin)
					.then(CommandManager.literal("test_sound")
						.then(CommandManager.literal("all").executes(context -> testAllSounds(context.getSource())))
						.then(CommandManager.argument("key", StringArgumentType.greedyString())
							.suggests((ctx, builder) -> { for (String s : SOUND_KEYS) builder.suggest(s); return builder.buildFuture(); })
							.executes(context -> testSound(context.getSource(), StringArgumentType.getString(context, "key")))))
					.then(CommandManager.literal("test_mimic").executes(context -> testMimic(context.getSource())))
					.then(CommandManager.literal("test_radar").executes(context -> testRadar(context.getSource())))
					.then(CommandManager.literal("test_all").executes(context -> testAllFeatures(context.getSource())))
					.then(CommandManager.literal("set_phase")
						.then(CommandManager.argument("phase", StringArgumentType.word())
							.suggests((ctx, builder) -> { builder.suggest("watch"); builder.suggest("stalk"); builder.suggest("aggro"); return builder.buildFuture(); })
							.executes(context -> setPhase(context.getSource(), StringArgumentType.getString(context, "phase"))))));
			dispatcher.register(root);
		});
	}

	private static boolean isAdmin(ServerCommandSource source) {
		return source.hasPermissionLevel(2);
	}

	private static int status(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) {
			source.sendError(Text.literal("This command can only be used by a player."));
			return 0;
		}
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		int stage = FamiliarAttachments.stage(state.dread());
		source.sendFeedback(() -> Text.literal("FAMILIAR")
			.formatted(Formatting.DARK_RED, Formatting.BOLD)
			.append(Text.literal(" // stage " + stage
				+ " // dread " + String.format("%.1f", state.dread())
				+ " // encounters " + state.encounters()
				+ " // day " + FamiliarAttachments.daysPlayed(player)
				+ " // voice " + (state.voiceOptOut() ? "off" : "on")
				+ " // nearby " + FamiliarDirector.count(player)
				+ " // ignored " + FamiliarFeatures.summary(state.disabledMask()))
				.formatted(Formatting.GRAY)), false);
		return 1;
	}

	private static int listFeatures(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		long mask = FamiliarAttachments.get(player).disabledMask();
		source.sendFeedback(() -> Text.literal("FAMILIAR features (use /familiar ignore <feature> or /familiar toggle <feature>):")
			.formatted(Formatting.DARK_RED, Formatting.BOLD), false);
		for (FamiliarFeatures.Feature f : FamiliarFeatures.VALUES) {
			boolean disabled = FamiliarFeatures.isDisabled(mask, f.bit());
			source.sendFeedback(() -> Text.literal(" - " + f.id() + ": " + (disabled ? "IGNORED" : "enabled") + " - " + f.description())
				.formatted(disabled ? Formatting.DARK_GRAY : Formatting.GRAY), false);
		}
		source.sendFeedback(() -> Text.literal("Also: /familiar ignore all, /familiar unignore all").formatted(Formatting.DARK_GRAY), false);
		return 1;
	}

	private static int toggleFeature(ServerCommandSource source, String id) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarFeatures.Feature f = FamiliarFeatures.byId(id);
		if (f == null) { source.sendError(Text.literal("Unknown feature: " + id + " (try /familiar features)")); return 0; }
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		long bit = f.bit();
		boolean nowDisabled = !FamiliarFeatures.isDisabled(state.disabledMask(), bit);
		long newMask = FamiliarFeatures.set(state.disabledMask(), bit, nowDisabled);
		// toggling "all" off means clear; on means set all
		if ("all".equalsIgnoreCase(id.trim())) newMask = state.disabledMask() == FamiliarFeatures.ALL ? 0L : FamiliarFeatures.ALL;
		FamiliarAttachments.set(player, state.withDisabledMask(newMask));
		FamiliarNetworking.syncSettings(player, newMask);
		final String label = "all".equalsIgnoreCase(id.trim()) ? "All features" : f.label();
		final boolean disabledFinal = "all".equalsIgnoreCase(id.trim()) ? (newMask == FamiliarFeatures.ALL) : nowDisabled;
		source.sendFeedback(() -> Text.literal(label + (disabledFinal ? " ignored." : " enabled."))
			.formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int setFeatureIgnored(ServerCommandSource source, String id, boolean ignored) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarFeatures.Feature f = FamiliarFeatures.byId(id);
		if (f == null) { source.sendError(Text.literal("Unknown feature: " + id + " (try /familiar features)")); return 0; }
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		long bit = f.bit();
		long newMask = FamiliarFeatures.set(state.disabledMask(), bit, ignored);
		FamiliarAttachments.set(player, state.withDisabledMask(newMask));
		FamiliarNetworking.syncSettings(player, newMask);
		final String label = f.label();
		source.sendFeedback(() -> Text.literal(label + (ignored ? " ignored." : " enabled."))
			.formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int voice(ServerCommandSource source, boolean on) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) {
			source.sendError(Text.literal("This command can only be used by a player."));
			return 0;
		}
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player);
		FamiliarAttachments.set(player, state.withVoiceOptOut(!on));
		if (!on) {
			VoiceBridgeHolder.get().clear(player.getUuid());
			source.sendFeedback(() -> Text.literal("Voice mimicry disabled.")
				.formatted(Formatting.GRAY), false);
		} else {
			source.sendFeedback(() -> Text.literal("Voice mimicry enabled.")
				.formatted(Formatting.GRAY), false);
		}
		return 1;
	}

	private static int addDread(ServerCommandSource source, float amount) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarAttachments.DreadState state = FamiliarAttachments.addDread(player, amount);
		FamiliarNetworking.sync(player, state.dread());
		source.sendFeedback(() -> Text.literal("Dread is now " + String.format("%.1f", state.dread()) + ".")
			.formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int setDread(ServerCommandSource source, float amount) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarAttachments.DreadState state = FamiliarAttachments.get(player)
			.withDread(MathHelper.clamp(amount, 0.0F, 100.0F));
		FamiliarAttachments.set(player, state);
		FamiliarNetworking.sync(player, state.dread());
		source.sendFeedback(() -> Text.literal("Dread is now " + String.format("%.1f", state.dread()) + ".")
			.formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int summon(ServerCommandSource source, String mode) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarDirector.summon(player, mode);
		source.sendFeedback(() -> Text.literal("Spawned Familiar (" + mode + ").").formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int testJumpscare(ServerCommandSource source, int variant) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarDirector.testJumpscare(player, variant);
		source.sendFeedback(() -> Text.literal(variant < 0 ? "Triggered jumpscare (random variant)." : "Triggered jumpscare variant " + variant + ".").formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int banish(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarDirector.banish(player);
		source.sendFeedback(() -> Text.literal("Removed nearby Familiar entities.").formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int reset(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarDirector.reset(player);
		source.sendFeedback(() -> Text.literal("Reset Familiar state and memory.").formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int listTests(ServerCommandSource source) {
		source.sendFeedback(() -> Text.literal("FAMILIAR test events:").formatted(Formatting.DARK_RED, Formatting.BOLD), false);
		for (String e : TEST_EVENTS) {
			source.sendFeedback(() -> Text.literal(" - " + e).formatted(Formatting.GRAY), false);
		}
		source.sendFeedback(() -> Text.literal("Use /familiar test <event>").formatted(Formatting.DARK_GRAY), false);
		source.sendFeedback(() -> Text.literal("Use /familiar test_sound <key|all>").formatted(Formatting.DARK_GRAY), false);
		return 1;
	}

	private static int testEvent(ServerCommandSource source, String event) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		FamiliarDirector.testEvent(player, event);
		source.sendFeedback(() -> Text.literal("Triggered: " + event).formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int testSound(ServerCommandSource source, String key) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		key = key.trim();
		SoundEvent sound = FamiliarSounds.get(key);
		if (sound == null) {
			source.sendError(Text.literal("Unknown sound key: " + key + " (try /familiar test_sound all)"));
			return 0;
		}
		// Server-side audible play (reliable path; null = do not exclude target player)
		player.getServerWorld().playSound(null, player.getBlockPos(), sound, SoundCategory.HOSTILE, 1.0F, 1.0F);
		// Direct packet path (bypasses any client LOCAL_SOUND mapping issue)
		player.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket(
			net.minecraft.registry.Registries.SOUND_EVENT.getEntry(sound), SoundCategory.HOSTILE,
			player.getX(), player.getY(), player.getZ(), 1.0F, 1.0F, player.getRandom().nextLong()));
		// Client-side local packet path (the one used by events)
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 1.0F, 0, key);
		final String k = key;
		source.sendFeedback(() -> Text.literal("Played sound: " + k).formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int testAllSounds(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		// Play a few representative ones immediately and list all keys.
		String[] sample = {"foley.wet_step","body.breath_close","whisper.behind_you","sting.jumpscare","ambient.dread_low"};
		for (String key : sample) {
			SoundEvent sound = FamiliarSounds.get(key);
			if (sound != null) {
				FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.9F, 0, key);
			}
		}
		source.sendFeedback(() -> Text.literal("Sound keys (" + SOUND_KEYS.length + "):").formatted(Formatting.DARK_RED), false);
		for (String k : SOUND_KEYS) {
			source.sendFeedback(() -> Text.literal(" - " + k).formatted(Formatting.GRAY), false);
		}
		source.sendFeedback(() -> Text.literal("Played samples: step, breath, whisper, jumpscare, dread.").formatted(Formatting.DARK_GRAY), false);
		return 1;
	}

	private static int testMimic(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		boolean played = false;
		try {
			VoiceBridge bridge = VoiceBridgeHolder.get();
			if (bridge.hasVoice(player.getUuid())) {
				double angle = Math.toRadians(player.getYaw() + 160.0F);
				double x = player.getX() - Math.sin(angle) * 4.0;
				double z = player.getZ() + Math.cos(angle) * 4.0;
				played = bridge.playWhisper(player, player, x, player.getY(), z) || bridge.playMimic(player, x, player.getY(), z);
			}
		} catch (Throwable t) {
			source.sendError(Text.literal("SVC mimic test failed safely: " + t.getClass().getSimpleName()));
			return 0;
		}
		// Always give an audible fallback so the command is useful without SVC/captured audio.
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0, "whisper.behind_you_rev");
		FamiliarNetworking.sendEffect(player, FamiliarNetworking.LOCAL_SOUND, 0.5F, 0, "foley.static_burst");
		final boolean p = played;
		source.sendFeedback(() -> Text.literal(p ? "Played distorted SVC voice echo behind you." : "No SVC/captured voice available; played simulated echo fallback.").formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int testRadar(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		String icon = FamiliarDirector.debugRadarBlip(player);
		source.sendFeedback(() -> Text.literal("Xaero radar identity: " + icon).formatted(Formatting.GRAY), false);
		source.sendFeedback(() -> Text.literal("No decoy entities are spawned; verify no minimap/world-map marker appears.").formatted(Formatting.DARK_GRAY), false);
		return 1;
	}

	private static int setPhase(ServerCommandSource source, String phase) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		String result = FamiliarDirector.debugSetPhase(player, phase);
		source.sendFeedback(() -> Text.literal(result).formatted(Formatting.GRAY), false);
		return 1;
	}

	private static int testAllFeatures(ServerCommandSource source) {
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) { source.sendError(Text.literal("This command can only be used by a player.")); return 0; }
		String report = FamiliarDirector.debugRunAllFeatureTests(player);
		for (String line : report.split("\\n")) {
			if (line.isBlank()) continue;
			final String l = line;
			source.sendFeedback(() -> Text.literal(l).formatted(Formatting.GRAY), false);
		}
		return 1;
	}
}