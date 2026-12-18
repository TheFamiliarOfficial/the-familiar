package com.grays.familiar;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

/**
 * Local, per-player adaptation memory. Nothing here leaves the machine; it is a
 * small persisted profile of how the player behaves so the Familiar can lean on
 * their habits across sessions.
 */
public final class FamiliarMemory {
	/** Mutable per-player habits/profile. Persisted as NBT. */
	public static final class Profile {
		// Time spent in each coarse activity (sampled once per second).
		public int idleTicks;
		public int travelTicks;
		public int undergroundTicks;
		public int cautiousTicks;
		public int lowLightTicks;

		// Enclosure/pillar pressure, carried over between sessions.
		public int holeTicks;
		public int pillarTicks;
		public int afkTicks;

		// Reaction history: did the player look at the sightings or ignore them?
		public int ignoredCues;
		public int acknowledgedCues;

		public long lastDeathPos = Long.MIN_VALUE;
		public long lastDeathDay = -1L;

		// Cross-mod horror mimicry learning (local only): entityTypeId -> fear score.
		public final Map<String, Integer> mimicFear = new HashMap<>();

		NbtCompound writeNbt() {
			NbtCompound nbt = new NbtCompound();
			nbt.putInt("idle", idleTicks);
			nbt.putInt("travel", travelTicks);
			nbt.putInt("underground", undergroundTicks);
			nbt.putInt("cautious", cautiousTicks);
			nbt.putInt("low_light", lowLightTicks);
			nbt.putInt("hole", holeTicks);
			nbt.putInt("pillar", pillarTicks);
			nbt.putInt("afk", afkTicks);
			nbt.putInt("ignored", ignoredCues);
			nbt.putInt("acknowledged", acknowledgedCues);
			nbt.putLong("last_death_pos", lastDeathPos);
			nbt.putLong("last_death_day", lastDeathDay);
			if (!mimicFear.isEmpty()) {
				NbtCompound fear = new NbtCompound();
				for (Map.Entry<String, Integer> e : mimicFear.entrySet()) {
					if (e.getKey() != null && e.getValue() != null) {
						fear.putInt(e.getKey(), Math.max(0, e.getValue()));
					}
				}
				nbt.put("mimic_fear", fear);
			}
			return nbt;
		}

		static Profile readNbt(NbtCompound nbt) {
			Profile p = new Profile();
			p.idleTicks = nbt.getInt("idle");
			p.travelTicks = nbt.getInt("travel");
			p.undergroundTicks = nbt.getInt("underground");
			p.cautiousTicks = nbt.getInt("cautious");
			p.lowLightTicks = nbt.getInt("low_light");
			p.holeTicks = nbt.getInt("hole");
			p.pillarTicks = nbt.getInt("pillar");
			p.afkTicks = nbt.getInt("afk");
			p.ignoredCues = nbt.getInt("ignored");
			p.acknowledgedCues = nbt.getInt("acknowledged");
			p.lastDeathPos = nbt.contains("last_death_pos") ? nbt.getLong("last_death_pos") : Long.MIN_VALUE;
			p.lastDeathDay = nbt.contains("last_death_day") ? nbt.getLong("last_death_day") : -1L;
			if (nbt.contains("mimic_fear")) {
				NbtCompound fear = nbt.getCompound("mimic_fear");
				for (String key : fear.getKeys()) {
					try {
						p.mimicFear.put(key, Math.max(0, fear.getInt(key)));
					} catch (Throwable ignored) {
					}
				}
			}
			return p;
		}

		/** True when the player has repeatedly ignored the Familiar's presence. */
		public boolean isBold() {
			return ignoredCues >= acknowledgedCues + 3;
		}

			public void recordMimicReaction(String entityTypeId, int delta) {
			if (entityTypeId == null || entityTypeId.isBlank()) return;
			int value = mimicFear.getOrDefault(entityTypeId, 5);
			value = Math.max(0, Math.min(100, value + delta));
			mimicFear.put(entityTypeId, value);
		}

		public int mimicScore(String entityTypeId) {
			if (entityTypeId == null || entityTypeId.isBlank()) return 0;
			return mimicFear.getOrDefault(entityTypeId, 5);
		}

		/** Coarse preference, useful for pacing flavour. */
		public String dominantActivity() {
			int max = Math.max(Math.max(idleTicks, travelTicks), Math.max(undergroundTicks, cautiousTicks));
			if (max == idleTicks) return "idle";
			if (max == undergroundTicks) return "underground";
			if (max == cautiousTicks) return "cautious";
			return "travel";
		}
	}

	public static final class State extends PersistentState {
		private final Map<UUID, Profile> players = new HashMap<>();

		Profile get(UUID uuid) {
			return players.get(uuid);
		}

		void set(UUID uuid, Profile profile) {
			players.put(uuid, profile);
		}

		void remove(UUID uuid) {
			players.remove(uuid);
		}

		@Override
		public NbtCompound writeNbt(NbtCompound nbt) {
			NbtCompound root = new NbtCompound();
			for (Map.Entry<UUID, Profile> entry : players.entrySet()) {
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
					state.players.put(uuid, Profile.readNbt(root.getCompound(key)));
				} catch (IllegalArgumentException ignored) {
				}
			}
			return state;
		}
	}

	private FamiliarMemory() {
	}

	private static State state(MinecraftServer server) {
		ServerWorld overworld = server.getWorld(World.OVERWORLD);
		ServerWorld world = overworld != null ? overworld : server.getOverworld();
		return world.getPersistentStateManager().getOrCreate(State::fromNbt, State::new, FamiliarMod.MOD_ID + "_memory");
	}

	public static Profile get(ServerPlayerEntity player) {
		State state = state(player.getServer());
		Profile profile = state.get(player.getUuid());
		if (profile == null) {
			profile = new Profile();
			state.set(player.getUuid(), profile);
			state.markDirty();
		}
		return profile;
	}

	public static void touch(ServerPlayerEntity player) {
		state(player.getServer()).markDirty();
	}

	public static void clear(ServerPlayerEntity player) {
		State state = state(player.getServer());
		state.remove(player.getUuid());
		state.markDirty();
	}

	public static void addActivity(ServerPlayerEntity player, String activity, boolean lowLight) {
		Profile profile = get(player);
		switch (activity) {
			case "idle" -> {
				profile.idleTicks++;
				profile.afkTicks = Math.min(profile.afkTicks + 1, 20 * 60 * 10);
			}
			case "underground" -> {
				profile.undergroundTicks++;
				profile.afkTicks = Math.max(0, profile.afkTicks - 1);
			}
			case "cautious" -> {
				profile.cautiousTicks++;
				profile.afkTicks = Math.max(0, profile.afkTicks - 1);
			}
			default -> {
				profile.travelTicks++;
				profile.afkTicks = Math.max(0, profile.afkTicks - 1);
			}
		}
		if (lowLight) profile.lowLightTicks++;
		touch(player);
	}

	public static void recordVanished(ServerPlayerEntity player, boolean seen) {
		Profile profile = get(player);
		if (seen) {
			profile.acknowledgedCues = Math.min(profile.acknowledgedCues + 1, 100_000);
		} else {
			profile.ignoredCues = Math.min(profile.ignoredCues + 1, 100_000);
		}
		touch(player);
	}

	public static void recordDeath(ServerPlayerEntity player, long deathPos, long deathDay) {
		Profile profile = get(player);
		profile.lastDeathPos = deathPos;
		profile.lastDeathDay = deathDay;
		touch(player);
	}

	public static void recordMimicReaction(ServerPlayerEntity player, String entityTypeId, int delta) {
		Profile profile = get(player);
		profile.recordMimicReaction(entityTypeId, delta);
		touch(player);
	}
}
