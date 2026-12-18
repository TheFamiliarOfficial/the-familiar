package com.grays.familiar;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

/**
 * Per-player fear state. Persisted so the Familiar remembers you between sessions.
 */
public final class FamiliarAttachments {
	public record DreadState(
		float dread,
		int encounters,
		int stage,
		boolean voiceOptOut,
		boolean noticeSeen,
		long firstDay,
		long basePos,
		long lastCallingCardDay,
		long disabledMask
	) {
		public static final DreadState FRESH = new DreadState(0.0F, 0, 0, false, false, -1L, Long.MIN_VALUE, -1L, 0L);

		public DreadState withDread(float value) {
			return new DreadState(value, encounters, stage, voiceOptOut, noticeSeen, firstDay, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withEncounters(int value) {
			return new DreadState(dread, value, stage, voiceOptOut, noticeSeen, firstDay, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withStage(int value) {
			return new DreadState(dread, encounters, value, voiceOptOut, noticeSeen, firstDay, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withVoiceOptOut(boolean value) {
			return new DreadState(dread, encounters, stage, value, noticeSeen, firstDay, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withNoticeSeen(boolean value) {
			return new DreadState(dread, encounters, stage, voiceOptOut, value, firstDay, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withFirstDay(long value) {
			return new DreadState(dread, encounters, stage, voiceOptOut, noticeSeen, value, basePos, lastCallingCardDay, disabledMask);
		}
		public DreadState withBasePos(long value) {
			return new DreadState(dread, encounters, stage, voiceOptOut, noticeSeen, firstDay, value, lastCallingCardDay, disabledMask);
		}
		public DreadState withLastCallingCardDay(long value) {
			return new DreadState(dread, encounters, stage, voiceOptOut, noticeSeen, firstDay, basePos, value, disabledMask);
		}
		public DreadState withDisabledMask(long value) {
			return new DreadState(dread, encounters, stage, voiceOptOut, noticeSeen, firstDay, basePos, lastCallingCardDay, value);
		}

		NbtCompound writeNbt() {
			NbtCompound nbt = new NbtCompound();
			nbt.putFloat("dread", dread);
			nbt.putInt("encounters", encounters);
			nbt.putInt("stage", stage);
			nbt.putBoolean("voice_opt_out", voiceOptOut);
			nbt.putBoolean("notice_seen", noticeSeen);
			nbt.putLong("first_day", firstDay);
			nbt.putLong("base_pos", basePos);
			nbt.putLong("last_calling_card_day", lastCallingCardDay);
			nbt.putLong("disabled_mask", disabledMask);
			return nbt;
		}

		static DreadState readNbt(NbtCompound nbt) {
			return new DreadState(
				nbt.getFloat("dread"),
				nbt.getInt("encounters"),
				nbt.getInt("stage"),
				nbt.getBoolean("voice_opt_out"),
				nbt.getBoolean("notice_seen"),
				nbt.contains("first_day") ? nbt.getLong("first_day") : -1L,
				nbt.contains("base_pos") ? nbt.getLong("base_pos") : Long.MIN_VALUE,
				nbt.contains("last_calling_card_day") ? nbt.getLong("last_calling_card_day") : -1L,
				nbt.contains("disabled_mask") ? nbt.getLong("disabled_mask") : 0L
			);
		}
	}

	public static final class State extends PersistentState {
		private final Map<UUID, DreadState> players = new HashMap<>();

		public DreadState get(UUID uuid) {
			return players.getOrDefault(uuid, DreadState.FRESH);
		}

		public void set(UUID uuid, DreadState state) {
			players.put(uuid, state);
			markDirty();
		}

		@Override
		public NbtCompound writeNbt(NbtCompound nbt) {
			NbtCompound root = new NbtCompound();
			for (Map.Entry<UUID, DreadState> entry : players.entrySet()) {
				root.put(entry.getKey().toString(), entry.getValue().writeNbt());
			}
			nbt.put("players", root);
			return nbt;
		}

		public static State fromNbt(NbtCompound nbt) {
			State state = new State();
			NbtCompound root = nbt.getCompound("players");
			for (String key : root.getKeys()) {
				try {
					UUID uuid = UUID.fromString(key);
					state.players.put(uuid, DreadState.readNbt(root.getCompound(key)));
				} catch (IllegalArgumentException ignored) {
				}
			}
			return state;
		}
	}

	private FamiliarAttachments() {
	}

	public static void init() {
		// No-op; persistence is managed through PersistentState.
	}

	private static State state(MinecraftServer server) {
		ServerWorld overworld = server.getWorld(World.OVERWORLD);
		ServerWorld world = overworld != null ? overworld : server.getOverworld();
		return world.getPersistentStateManager().getOrCreate(State::fromNbt, State::new, FamiliarMod.MOD_ID + "_dread");
	}

	public static DreadState get(ServerPlayerEntity player) {
		return state(player.getServer()).get(player.getUuid());
	}

	public static void set(ServerPlayerEntity player, DreadState dreadState) {
		state(player.getServer()).set(player.getUuid(), dreadState);
	}

	public static DreadState addDread(ServerPlayerEntity player, float amount) {
		DreadState current = get(player);
		float value = Math.max(0.0F, Math.min(100.0F, current.dread() + amount));
		DreadState next = current.withDread(value);
		set(player, next);
		return next;
	}

	public static float dread(ServerPlayerEntity player) {
		return get(player).dread();
	}

	public static int stage(float dread) {
		if (dread < 20.0F) return 0;
		if (dread < 40.0F) return 1;
		if (dread < 60.0F) return 2;
		if (dread < 80.0F) return 3;
		return 4;
	}

	public static boolean voiceAllowed(ServerPlayerEntity player) {
		return !get(player).voiceOptOut();
	}

	public static long currentDay(ServerPlayerEntity player) {
		return player.getServerWorld().getTime() / 24000L;
	}

	/** Whole in-game days since this player first started being watched. */
	public static int daysPlayed(ServerPlayerEntity player) {
		DreadState state = get(player);
		if (state.firstDay() < 0L) return 0;
		long days = currentDay(player) - state.firstDay();
		return (int) Math.max(0L, Math.min(1_000_000L, days));
	}

	/** Paranoia starts early (configurable). Default: day 1 night / day 2 tension. */
	public static boolean sightingsUnlocked(ServerPlayerEntity player) {
		return daysPlayed(player) >= Math.max(0, FamiliarConfig.watchUnlockDay());
	}

	/** Active stalking phase (configurable). */
	public static boolean activeStalkUnlocked(ServerPlayerEntity player) {
		return daysPlayed(player) >= Math.max(0, FamiliarConfig.activeStalkDay());
	}

	/** Full escalation / aggression (configurable). Day 6+ by default. */
	public static boolean canProvoke(ServerPlayerEntity player) {
		return daysPlayed(player) >= Math.max(0, FamiliarConfig.aggroDay());
	}

	public static void rememberBase(ServerPlayerEntity player, BlockPos pos) {
		if (!FamiliarConfig.enableBaseMemory() || pos == null) return;
		DreadState s = get(player);
		set(player, s.withBasePos(pos.asLong()));
	}

	public static BlockPos getBase(ServerPlayerEntity player) {
		DreadState s = get(player);
		if (s.basePos() == Long.MIN_VALUE) return null;
		return BlockPos.fromLong(s.basePos());
	}
}