package com.grays.familiar.entity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.grays.familiar.FamiliarAttachments;
import com.grays.familiar.FamiliarConfig;
import com.grays.familiar.FamiliarDirector;
import com.grays.familiar.FamiliarMemory;
import com.grays.familiar.FamiliarMod;
import com.grays.familiar.FamiliarModEntities;
import com.grays.familiar.FamiliarNetworking;
import com.grays.familiar.FamiliarSounds;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/**
 * The thing that wears a familiar face.
 */
public class FamiliarEntity extends HostileEntity {
	private static final TrackedData<String> DATA_TARGET = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.STRING);
	private static final TrackedData<Boolean> DATA_HUNTING = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	private static final TrackedData<Integer> DATA_MOOD = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.INTEGER);
	private static final TrackedData<Boolean> DATA_DOPPEL = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	private static final TrackedData<String> DATA_DOPPEL_NAME = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.STRING);
	private static final TrackedData<Boolean> DATA_CLIMBING = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
	/** Packed climb surface normal: 0=none,1=E,2=W,3=U,4=D,5=N,6=S. */
	private static final TrackedData<Integer> DATA_CLIMB_NORMAL = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.INTEGER);
	/** Cross-mod horror mimic: entity type id string, or "" for native form. */
	private static final TrackedData<String> DATA_MIMIC_ID = DataTracker.registerData(
		FamiliarEntity.class, TrackedDataHandlerRegistry.STRING);

	@Nullable
	private UUID targetUuid;
	private int stareTicks;
	private int unseenTicks;
	private int teleportCooldown;
	private int attackCooldown;
	private int proximityScareCooldown;
	private int vanishDelay;
	private int forceVanishTicks;
	private int lifeTicks;
	private int stuckTicks;
	private double lastX;
	private double lastZ;
	private boolean vanishing;
	private int doppelTicks;
	private int doppelStareTicks;
	@Nullable
	private BlockPos breachPos;
	private int breachProgress;
	private int breachStageCooldown;

	private int aimScareCooldown;
	private int seenTicks;
	private double lastAimAngle = Double.NaN;
	private boolean wasNear;
	private int huntTicks;
	private int lastSentHuntSeconds = -1;
	private boolean peripheralHallucination;
	/** Day 0-2 presence: distant fog silhouette that watches silently and vanishes if approached/looked at. */
	private boolean distantSighting;
	/** One blindness/darkness hit per player per chase, capped at 100 ticks. */
	private final Set<UUID> blindnessUsedThisChase = new HashSet<>();
	private int unreachableTicks;
	/** 80-180 ticks between low-priority cues from this entity (per-entity, not per-player). */
	private int quietCueCooldown;
	/** Short spacing for actual footsteps; steps also require real horizontal travel. */
	private int stepSoundCooldown;
	private double lastStepX = Double.NaN;
	private double lastStepZ = Double.NaN;

	private static final int HUNT_DURATION_TICKS = 20 * 30;
	private static final int FIRST_SIGHT_VANISH_TICKS = 10;
	private static final int FIRST_SIGHT_MAX_TICKS = 20 * 10;
	private static final int LATER_SIGHT_MAX_TICKS = 20;
	private static final double CROSSHAIR_NEAR_RADIANS = 0.10;

	public FamiliarEntity(EntityType<? extends FamiliarEntity> type, World world) {
		super(type, world);
		this.setPersistent();
		this.setCustomNameVisible(false);
		this.experiencePoints = 0;
	}

	public static DefaultAttributeContainer.Builder createAttributes() {
		return HostileEntity.createHostileAttributes()
			.add(EntityAttributes.GENERIC_MAX_HEALTH, 220.0)
			.add(EntityAttributes.GENERIC_ARMOR, 14.0)
			.add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 4.0)
			.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.095)
			.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0)
			.add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0);
	}

	@Override
	protected void initDataTracker() {
		super.initDataTracker();
		this.dataTracker.startTracking(DATA_TARGET, "");
		this.dataTracker.startTracking(DATA_HUNTING, false);
		this.dataTracker.startTracking(DATA_MOOD, 0);
		this.dataTracker.startTracking(DATA_DOPPEL, false);
		this.dataTracker.startTracking(DATA_DOPPEL_NAME, "");
		this.dataTracker.startTracking(DATA_CLIMBING, false);
		this.dataTracker.startTracking(DATA_CLIMB_NORMAL, 0);
		this.dataTracker.startTracking(DATA_MIMIC_ID, "");
	}

	@Override
	protected void initGoals() {
		// Intentionally empty. Every movement is scripted in tick().
	}

	@Override
	public boolean isInvisible() {
		// Never make the 3D model invisible; minimap hiding is handled via Xaero's
		// icon definition (returns "nothing"), and invisible entities lose their model.
		return false;
	}

	@Override
	public boolean isInvisibleTo(net.minecraft.entity.player.PlayerEntity player) {
		return false;
	}

	@Override
	public void refreshPositionAndAngles(double x, double y, double z, float yaw, float pitch) {
		// Teleports/spawns must not count as walking distance for step sounds.
		this.lastStepX = x;
		this.lastStepZ = z;
		super.refreshPositionAndAngles(x, y, z, yaw, pitch);
	}

	public void setStalkTarget(ServerPlayerEntity player) {
		this.targetUuid = player.getUuid();
		this.dataTracker.set(DATA_TARGET, player.getUuid().toString());
		this.setTarget(player);
		// Keep the entity unnamed for normal sightings (minimap/icon packs can leak names).
		// Doppelganger disguises set their own visible name explicitly.
		if (!this.isDoppelganger()) {
			this.setCustomName(null);
			this.setCustomNameVisible(false);
		}
	}

	@Nullable
	public UUID getTargetUuid() {
		if (this.targetUuid != null) {
			return this.targetUuid;
		}
		String raw = this.dataTracker.get(DATA_TARGET);
		if (raw.isEmpty()) {
			return null;
		}
		try {
			return UUID.fromString(raw);
		} catch (IllegalArgumentException ignored) {
			return null;
		}
	}

	public boolean isHunting() {
		return this.dataTracker.get(DATA_HUNTING);
	}

	public void setHunting(boolean hunting) {
		boolean wasHunting = this.dataTracker.get(DATA_HUNTING);
		this.dataTracker.set(DATA_HUNTING, hunting);
		this.dataTracker.set(DATA_MOOD, hunting ? 1 : 0);
		this.setAttacking(hunting);
		// No radar identity/name spoofing: Xaero maps this entity to no icon at all.
		if (hunting != wasHunting) {
			this.clearChaseBlindness();
		}
		if (hunting) {
			this.getNavigation().stop();
			if (!wasHunting && !this.getWorld().isClient()) {
				this.huntTicks = HUNT_DURATION_TICKS;
				this.lastSentHuntSeconds = -1;
				this.stuckTicks = 0;
				this.lastX = this.getX();
				this.lastZ = this.getZ();
			}
		}
	}

	public void setPeripheralHallucination(boolean value) {
		this.peripheralHallucination = value;
	}

	public void setDistantSighting(boolean value) {
		this.distantSighting = value;
	}

	public boolean isDistantSighting() {
		return this.distantSighting;
	}

	/** Clear both the entity token and the director fallback token for this chase. */
	private void clearChaseBlindness() {
		this.blindnessUsedThisChase.clear();
		FamiliarDirector.clearChaseBlindness(this.getTargetUuid());
	}

	/**
	 * Apply blindness/darkness at most once for this player while this chase lasts.
	 * The duration is hard-capped at five seconds (100 ticks).
	 */
	public boolean consumeChaseBlindness(ServerPlayerEntity player, int ticks) {
		UUID id = player.getUuid();
		if (this.blindnessUsedThisChase.contains(id)) {
			return false;
		}
		this.blindnessUsedThisChase.add(id);
		int duration = MathHelper.clamp(ticks, 1, 100);
		boolean showParts = false;
		player.addStatusEffect(new StatusEffectInstance(
			StatusEffects.BLINDNESS, duration, 0, false, showParts, true));
		player.addStatusEffect(new StatusEffectInstance(
			StatusEffects.DARKNESS, duration, 0, false, showParts, true));
		return true;
	}

	public boolean isWallClimbing() {
		return this.dataTracker.get(DATA_CLIMBING);
	}

	private void setWallClimbing(boolean value) {
		if (!value) {
			setClimbNormal(null);
		}
		if (this.dataTracker.get(DATA_CLIMBING) != value) {
			this.dataTracker.set(DATA_CLIMBING, value);
		}
	}

	@Nullable
	public net.minecraft.util.math.Direction getClimbNormal() {
		return switch (this.dataTracker.get(DATA_CLIMB_NORMAL)) {
			case 1 -> net.minecraft.util.math.Direction.EAST;
			case 2 -> net.minecraft.util.math.Direction.WEST;
			case 3 -> net.minecraft.util.math.Direction.UP;
			case 4 -> net.minecraft.util.math.Direction.DOWN;
			case 5 -> net.minecraft.util.math.Direction.NORTH;
			case 6 -> net.minecraft.util.math.Direction.SOUTH;
			default -> null;
		};
	}

	private void setClimbNormal(@Nullable net.minecraft.util.math.Direction direction) {
		int code = 0;
		if (direction != null) {
			code = switch (direction) {
				case EAST -> 1;
				case WEST -> 2;
				case UP -> 3;
				case DOWN -> 4;
				case NORTH -> 5;
				case SOUTH -> 6;
			};
		}
		if (this.dataTracker.get(DATA_CLIMB_NORMAL) != code) {
			this.dataTracker.set(DATA_CLIMB_NORMAL, code);
		}
	}

	public String getMimicEntityId() {
		return this.dataTracker.get(DATA_MIMIC_ID);
	}

	public void setMimicEntityId(@Nullable String id) {
		String value = id == null ? "" : id;
		if (!value.equals(this.dataTracker.get(DATA_MIMIC_ID))) {
			this.dataTracker.set(DATA_MIMIC_ID, value);
		}
	}

	public boolean hasCrossMimic() {
		String id = this.getMimicEntityId();
		return id != null && !id.isEmpty();
	}

	public boolean isDoppelganger() {
		return this.dataTracker.get(DATA_DOPPEL);
	}

	public String getDoppelgangerName() {
		return this.dataTracker.get(DATA_DOPPEL_NAME);
	}

	/** Wear another player's skin and nametag for a while, then snap back. */
	public void setDoppelganger(@Nullable String name, int ticks) {
		String display = name == null || name.isBlank() ? "" : name;
		this.dataTracker.set(DATA_DOPPEL_NAME, display);
		this.dataTracker.set(DATA_DOPPEL, true);
		this.doppelTicks = Math.max(20, ticks);
		this.doppelStareTicks = 0;
		this.setWallClimbing(false);
		this.setMimicEntityId("");
		if (!display.isEmpty()) {
			this.setCustomName(Text.literal(display));
			this.setCustomNameVisible(false);
		}
	}

	private void revertDoppelganger(ServerWorld world, ServerPlayerEntity target) {
		if (!this.isDoppelganger()) {
			return;
		}
		this.dataTracker.set(DATA_DOPPEL, false);
		this.doppelTicks = 0;
		this.doppelStareTicks = 0;
		// Bone-snap: the borrowed shape folds back into the crooked one.
		world.playSound(null, this.getX(), this.getY() + 1.0, this.getZ(),
			FamiliarSounds.FOLEY_BONE_CRACK, SoundCategory.HOSTILE, 1.4F, 0.55F + this.random.nextFloat() * 0.1F);
		world.playSound(null, this.getX(), this.getY() + 1.0, this.getZ(),
			FamiliarSounds.FOLEY_GLITCH, SoundCategory.HOSTILE, 0.8F, 0.7F);
		world.spawnParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 1.0, this.getZ(),
			40, 0.4, 0.9, 0.4, 0.02);
		world.spawnParticles(ParticleTypes.SOUL, this.getX(), this.getY() + 1.2, this.getZ(),
			14, 0.3, 0.6, 0.3, 0.01);
		FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, 0.9F, 18, "");
		FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, 0.8F, 14, "");
		FamiliarAttachments.addDread(target, 4.0F);
		// Leave the true shape visible for a beat before it is gone (no name leak).
		this.setCustomName(null);
		this.setCustomNameVisible(false);
		this.setHunting(false);
		this.forceVanishAfter(30);
	}

	private void tickDoppelganger(ServerWorld world, ServerPlayerEntity target) {
		this.getNavigation().stop();
		this.setVelocity(Vec3d.ZERO);
		this.setWallClimbing(false);
		this.setClimbNormal(null);
		this.faceTarget(target);

		if (target.distanceTo(this) <= 6.0) {
			this.revertDoppelganger(world, target);
			return;
		}
		if (this.isBeingWatched(target)) {
			this.doppelStareTicks++;
			if (this.doppelStareTicks >= 30) { // 1.5 seconds of eye contact
				this.revertDoppelganger(world, target);
				return;
			}
		} else {
			this.doppelStareTicks = Math.max(0, this.doppelStareTicks - 1);
		}
		if (--this.doppelTicks <= 0) {
			this.revertDoppelganger(world, target);
		}
	}

	public boolean isGlitching() {
		int tick = this.age % 191;
		return tick == 0 || tick == 1 || (this.isHunting() && this.age % 47 < 2);
	}

	/** True briefly after this entity played an ambient/breath/foley cue. */
	public boolean hasRecentQuietCue() {
		return this.quietCueCooldown > 0;
	}

	private boolean canPlayQuietCue() {
		return this.quietCueCooldown <= 0;
	}

	private void markQuietCue() {
		this.quietCueCooldown = 80 + this.random.nextInt(101);
	}

	@Override
	public void tick() {
		// Cooldowns advance before vanilla ambient/step logic so near-entity audio
		// cannot stack several cues in the same moment.
		if (this.quietCueCooldown > 0) this.quietCueCooldown--;
		if (this.stepSoundCooldown > 0) this.stepSoundCooldown--;
		super.tick();
		if (this.getWorld().isClient()) {
			return;
		}

		ServerWorld world = (ServerWorld) this.getWorld();
		this.lifeTicks++;

		if (this.vanishing) {
			if (this.vanishDelay > 0) {
				this.vanishDelay--;
				ServerPlayerEntity watched = this.resolveTarget(world);
				if (watched != null) {
					this.getLookControl().lookAt(watched, 60.0F, 60.0F);
				}
				return;
			}
			this.vanishNow(world);
			return;
		}

		if (this.teleportCooldown > 0) {
			this.teleportCooldown--;
		}
		if (this.attackCooldown > 0) {
			this.attackCooldown--;
		}
		if (this.proximityScareCooldown > 0) {
			this.proximityScareCooldown--;
		}
		if (this.aimScareCooldown > 0) {
			this.aimScareCooldown--;
		}
		if (this.forceVanishTicks > 0) {
			this.forceVanishTicks--;
			if (this.forceVanishTicks == 0) {
				this.beginVanish(world, this.resolveTarget(world), 0);
				return;
			}
		}

		ServerPlayerEntity target = this.resolveTarget(world);
		if (target == null) {
			if (this.lifeTicks > 240) {
				this.discard();
			}
			return;
		}
		if (target.getWorld() != this.getWorld() || !target.isAlive()) {
			FamiliarNetworking.sendEffect(target, FamiliarNetworking.HUNT_TIMER, 0.0F, 0, "");
			this.discard();
			return;
		}

		this.setTarget(target);
		this.getLookControl().lookAt(target, 40.0F, 40.0F);
		this.getNavigation().stop();

		if (this.isDoppelganger()) {
			this.tickDoppelganger(world, target);
			return;
		}

		this.faceTarget(target);

		// Safety: day-gated distant sightings never escalate into hunts.
		if (this.distantSighting && this.isHunting()) {
			this.setHunting(false);
		}

		if (this.isHunting()) {
			this.tickHunt(world, target);
		} else {
			this.setWallClimbing(false);
			this.tickStalk(world, target);
		}
	}

	private void tickHunt(ServerWorld world, ServerPlayerEntity target) {
		this.huntTicks--;
		this.syncHuntTimer(target);
		if (this.huntTicks <= 0) {
			this.endHunt(world, target);
			return;
		}
		this.tickBreach(world);

		double distance = this.distanceTo(target);
		Vec3d toTarget = target.getPos().subtract(this.getPos());
		double horiz = Math.sqrt(toTarget.x * toTarget.x + toTarget.z * toTarget.z);
		if (horiz > 0.001) {
			double speed = 0.34;
			double nx = toTarget.x / horiz * speed;
			double nz = toTarget.z / horiz * speed;
			this.setVelocity(nx, this.getVelocity().y, nz);
			this.velocityModified = true;
			float yaw = (float) (MathHelper.atan2(toTarget.z, toTarget.x) * (180.0 / Math.PI)) - 90.0F;
			this.setYaw(yaw);
			this.setBodyYaw(yaw);
			this.setHeadYaw(yaw);
		}

		net.minecraft.util.math.Direction wall = this.detectClimbNormal(world);
		boolean targetAbove = target.getY() - this.getY() > 0.8;
		if (wall != null && (targetAbove || this.stuckTicks > 12 || this.isWallClimbing())) {
			// Spider-like scramble: cling to the wall, crawl up, then crest the lip.
			this.setWallClimbing(true);
			this.setClimbNormal(wall);
			double pushX = -wall.getOffsetX() * 0.12;
			double pushZ = -wall.getOffsetZ() * 0.12;
			double crawlY = targetAbove ? 0.18 : 0.10;
			if (this.isAtLedge(world, wall) && targetAbove) {
				// Smooth top-out: no stuck lip at the top of a 3-block pillar.
				crawlY = 0.26;
				pushX += (toTarget.x / Math.max(0.001, horiz)) * 0.14;
				pushZ += (toTarget.z / Math.max(0.001, horiz)) * 0.14;
			}
			this.setVelocity(pushX, crawlY, pushZ);
			this.velocityModified = true;
			this.fallDistance = 0.0F;
		} else if (this.horizontalCollision) {
			if (this.age % 8 == 0) this.getJumpControl().setActive();
			// Sidestep around corners/walls instead of grinding into them.
			Vec3d right = new Vec3d(-toTarget.z, 0, toTarget.x);
			if (right.lengthSquared() > 0.0001) {
				right = right.normalize();
				double direction = ((this.age / 20) % 2 == 0) ? 1.0 : -1.0;
				this.setVelocity(this.getVelocity().x + right.x * 0.12 * direction, this.getVelocity().y,
					this.getVelocity().z + right.z * 0.12 * direction);
				this.velocityModified = true;
			}
			this.setWallClimbing(false);
			this.setClimbNormal(null);
		} else if (this.isWallClimbing()) {
			// Topped out: push cleanly onto the ledge so 3-block pillaring is not safe.
			Vec3d toward = target.getPos().subtract(this.getPos());
			double flat = Math.sqrt(toward.x * toward.x + toward.z * toward.z);
			if (flat > 0.001) {
				this.setVelocity(toward.x / flat * 0.26, this.getVelocity().y + 0.06, toward.z / flat * 0.26);
				this.velocityModified = true;
			}
			this.setWallClimbing(false);
			this.setClimbNormal(null);
		}

		// Ceiling crawl when boxed in above and the target is below/away.
		if (!this.isWallClimbing() && this.isNearCeiling(world) && target.getY() < this.getY() - 0.5) {
			this.setWallClimbing(true);
			this.setClimbNormal(net.minecraft.util.math.Direction.DOWN);
			if (horiz > 0.001) {
				this.setVelocity(toTarget.x / horiz * 0.20, 0.02, toTarget.z / horiz * 0.20);
				this.velocityModified = true;
			}
			this.fallDistance = 0.0F;
		}

		// Ghosts refuse to drown or burn; they keep coming through water/lava.
		if (this.isTouchingWater()) {
			this.setVelocity(this.getVelocity().x, 0.10, this.getVelocity().z);
			this.velocityModified = true;
		} else if (this.isInLava()) {
			this.stepCloser(target, 3.0);
		}

		if (this.proximityScareCooldown <= 0 && distance < 7.0 && this.random.nextInt(140) == 0) {
			this.triggerHuntScare(world, target, 0.8F);
			this.proximityScareCooldown = 140 + this.random.nextInt(120);
		}

		if (FamiliarConfig.enableVoiceMimicry() && distance < 16.0 && this.age % 200 == 0 && this.random.nextInt(8) == 0) {
			com.grays.familiar.FamiliarDirector.tryVoiceWhisper(target, this.getX(), this.getY() + 1.2, this.getZ());
		}

		if (this.isCrosshairOnHitbox(target) && this.random.nextInt(6) == 0) {
			this.maybeCrosshairScare(world, target);
		}

		double moved = Math.abs(this.getX() - this.lastX) + Math.abs(this.getZ() - this.lastZ);
		this.lastX = this.getX();
		this.lastZ = this.getZ();
		if (moved < 0.005) this.stuckTicks++; else this.stuckTicks = Math.max(0, this.stuckTicks - 1);

		this.tryAntiCheese(world, target, distance);

		if (this.stuckTicks > 60 && this.teleportCooldown <= 0 && distance > 18.0
			&& (this.stuckTicks > 100 || FamiliarMemory.get(target).isBold())) {
			this.teleportBehind(target);
			this.teleportCooldown = 200;
			this.stuckTicks = 0;
		}

		if (distance < 2.7 && this.attackCooldown <= 0) {
			this.attackTarget(world, target);
		}

		if (this.age % 110 == 0 && this.canPlayQuietCue()) {
			world.playSound(null, this.getX(), this.getY(), this.getZ(),
				FamiliarSounds.AMBIENT_CHASE, SoundCategory.HOSTILE, 0.9F, 0.8F);
			this.markQuietCue();
		}
	}

	private void tickStalk(ServerWorld world, ServerPlayerEntity target) {
		double distance = this.distanceTo(target);

		// Rare peripheral hallucination: still at edge of FOV, gone into smoke the instant you almost look at it.
		if (this.peripheralHallucination) {
			this.getNavigation().stop();
			this.setVelocity(Vec3d.ZERO);
			double angle = this.aimAngle(target);
			if (angle < Math.toRadians(15.0)) {
				world.spawnParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 1.0, this.getZ(), 18, 0.25, 0.5, 0.25, 0.01);
				world.spawnParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 0.8, this.getZ(), 10, 0.2, 0.4, 0.2, 0.01);
				if (this.canPlayQuietCue()) {
					world.playSound(null, this.getX(), this.getY(), this.getZ(), FamiliarSounds.FOLEY_GLITCH, SoundCategory.HOSTILE, 0.35F, 0.6F);
					this.markQuietCue();
				}
				this.discard();
				return;
			}
			if (this.lifeTicks > 20 * 12 || distance > 28.0) {
				this.beginVanish(world, target, 0);
			}
			return;
		}

		// Days 0-2 distant fog sighting: watches silently at 24-42 blocks and vanishes into smoke
		// if the player comes within 16 blocks or locks their crosshair directly onto it.
		if (this.distantSighting) {
			this.getNavigation().stop();
			this.setVelocity(Vec3d.ZERO);
			boolean lookedAt = this.isCrosshairOnHitbox(target);
			if (distance < 16.0 || lookedAt) {
				world.spawnParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 1.0, this.getZ(), 24, 0.35, 0.6, 0.35, 0.01);
				world.spawnParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 0.8, this.getZ(), 14, 0.25, 0.45, 0.25, 0.01);
				if (this.canPlayQuietCue()) {
					world.playSound(null, this.getX(), this.getY(), this.getZ(), FamiliarSounds.FOLEY_GLITCH, SoundCategory.HOSTILE, 0.28F, 0.55F);
					this.markQuietCue();
				}
				this.discard();
				return;
			}
			if (this.lifeTicks > 20 * 50) {
				this.beginVanish(world, target, 0);
			}
			return;
		}

		// Proximity pressure: more jumpscare *variety*, not constant spam.
		boolean provoke = FamiliarAttachments.canProvoke(target);
		boolean near = distance < 6.0;
		if (provoke && near && !this.wasNear && this.proximityScareCooldown <= 0 && this.random.nextInt(8) == 0) {
			this.triggerProximityScare(world, target, 0.9F);
			this.proximityScareCooldown = 160 + this.random.nextInt(120);
		}
		this.wasNear = near;

		if (provoke && this.proximityScareCooldown <= 0) {
			if (distance < 5.0 && this.random.nextInt(140) == 0) {
				this.triggerProximityScare(world, target, 0.8F);
				this.proximityScareCooldown = 160 + this.random.nextInt(140);
			} else if (distance < 8.0 && this.random.nextInt(180) == 0 && this.canPlayQuietCue()) {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.55F, 0, "body.breath_close");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, 0.15F, 8, "");
				this.proximityScareCooldown = 140 + this.random.nextInt(100);
				this.markQuietCue();
			}
		}

		boolean watched = this.isBeingWatched(target);
		if (watched) {
			this.unseenTicks = 0;
			this.seenTicks++;

			double angle = this.aimAngle(target);
			double halfAngle = this.aimHalfAngle(target);
			double approach = Double.isNaN(this.lastAimAngle) ? 0.0 : this.lastAimAngle - angle;
			this.lastAimAngle = angle;

			boolean firstPhase = FamiliarAttachments.daysPlayed(target) <= 2
				|| FamiliarAttachments.get(target).encounters() == 0;
			int eta = this.ticksUntilAim(angle, halfAngle, approach);

			if (this.isCrosshairOnHitbox(target)) {
				if (provoke) {
					// Random during stalker mode, not guaranteed.
					if (this.random.nextInt(3) == 0) {
						this.maybeCrosshairScare(world, target);
					}
				}
				this.beginVanish(world, target, 0);
				return;
			}

			if (firstPhase) {
				// Day 3: watch only. Leave before the crosshair can reach the hitbox.
				if (angle <= halfAngle + CROSSHAIR_NEAR_RADIANS
					|| eta <= FIRST_SIGHT_VANISH_TICKS
					|| this.seenTicks >= FIRST_SIGHT_MAX_TICKS) {
					this.beginVanish(world, target, 0);
					return;
				}
			} else {
				// Later sightings last at most about a second.
				if (this.seenTicks >= LATER_SIGHT_MAX_TICKS
					|| (angle <= Math.toRadians(25.0) && this.seenTicks > 3)) {
					FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, 0.3F, 8, "");
					this.beginVanish(world, target, 0);
					return;
				}
			}
		} else {
			this.seenTicks = 0;
			this.lastAimAngle = Double.NaN;
			this.stareTicks = Math.max(0, this.stareTicks - 1);
			this.unseenTicks++;

			if (this.unseenTicks > 45 && distance > 14.0 && this.teleportCooldown <= 0) {
				this.stepCloser(target, 4.0);
				this.teleportCooldown = 90;
				if (this.canPlayQuietCue()) {
					world.playSound(null, this.getX(), this.getY(), this.getZ(),
						FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE, 0.5F, 0.65F);
					this.markQuietCue();
				}
			}

			// Occasional close whisper of the player's own captured voice (SVC, optional).
			if (FamiliarConfig.enableVoiceMimicry() && distance < 18.0 && this.age % 220 == 0 && this.random.nextInt(7) == 0) {
				com.grays.familiar.FamiliarDirector.tryVoiceWhisper(target, this.getX(), this.getY() + 1.2, this.getZ());
			}

			// Slow burn: no aggression before days 7-10.
			int dreadStage = FamiliarAttachments.stage(FamiliarAttachments.get(target).dread());
			if (provoke && dreadStage >= 3 && distance < 11.0 && this.unseenTicks > 120 && this.random.nextInt(140) == 0) {
				this.setHunting(true);
				world.playSound(null, this.getX(), this.getY(), this.getZ(),
					FamiliarSounds.STING_SCREAM, SoundCategory.HOSTILE, 0.9F, 0.75F);
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.JUMPSCARE, 0.8F, 14, "");
				return;
			}
		}

		if (this.random.nextInt(900) == 0 && this.canPlayQuietCue()) {
			world.playSound(null, this.getX(), this.getY(), this.getZ(),
				FamiliarSounds.ENTITY_IDLE, SoundCategory.HOSTILE, 0.5F, 0.6F);
			this.markQuietCue();
		}

		if (this.lifeTicks > 20 * 60 * 3) {
			this.beginVanish(world, target, 0);
		}
	}

	/** Project the player's current turn rate to see when the crosshair enters the hitbox. */
	private int ticksUntilAim(double angle, double halfAngle, double approachRadiansPerTick) {
		if (angle <= halfAngle) {
			return 0;
		}
		if (approachRadiansPerTick <= 0.0005) {
			return Integer.MAX_VALUE;
		}
		double ticks = (angle - halfAngle) / approachRadiansPerTick;
		if (ticks >= 400.0) {
			return Integer.MAX_VALUE;
		}
		return (int) Math.ceil(ticks);
	}

	private double aimAngle(ServerPlayerEntity target) {
		Vec3d toEntity = this.getBoundingBox().getCenter().subtract(target.getEyePos());
		double length = toEntity.length();
		if (length < 0.01) {
			return 0.0;
		}
		double dot = MathHelper.clamp(
			target.getRotationVec(1.0F).dotProduct(toEntity.multiply(1.0 / length)), -1.0, 1.0);
		return Math.acos(dot);
	}

	private double aimHalfAngle(ServerPlayerEntity target) {
		double distance = Math.max(0.1,
			target.getEyePos().distanceTo(this.getBoundingBox().getCenter()));
		double radius = Math.max(0.3, this.getWidth() * 0.5);
		return Math.atan2(radius, distance);
	}

	private boolean isCrosshairOnHitbox(ServerPlayerEntity target) {
		Vec3d start = target.getEyePos();
		Vec3d end = start.add(target.getRotationVec(1.0F).multiply(64.0));
		return this.getBoundingBox().expand(0.08).raycast(start, end).isPresent()
			&& target.canSee(this);
	}

	private void maybeCrosshairScare(ServerWorld world, ServerPlayerEntity target) {
		if (this.aimScareCooldown > 0) {
			return;
		}
		this.aimScareCooldown = 20 * 10;
		world.playSound(null, this.getX(), this.getY(), this.getZ(),
			FamiliarSounds.STING_HIT, SoundCategory.HOSTILE, 1.0F, 1.1F);
		com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(target, this, -1);
	}

	private void triggerProximityScare(ServerWorld world, ServerPlayerEntity target, float power) {
		com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(target, this, -1);
	}

	private void triggerHuntScare(ServerWorld world, ServerPlayerEntity target, float power) {
		int scareKind = this.random.nextInt(12);
		world.playSound(null, target.getX(), target.getY(), target.getZ(),
			FamiliarSounds.STING_JUMPSCARE, SoundCategory.HOSTILE, 0.9F, 0.75F + this.random.nextFloat() * 0.4F);
		switch (scareKind) {
			case 0 -> com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(target, this, -1);
			case 1 -> FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, power, 16, "");
			case 2 -> FamiliarNetworking.sendEffect(target, FamiliarNetworking.GLITCH, power * 0.9F, 14, "");
			case 3 -> {
				// Phantom whisper: no pitch-black screen, just the close breath and twitch.
				com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(
					target, this, FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER);
			}
			case 4 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.FLASH, power * 0.6F, 8, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, power * 0.7F, 18, "");
			}
			case 5 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, power, 14, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.85F, 0, "sting.jumpscare");
			}
			case 6 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.FLASH, power * 0.7F, 8, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0, "foley.bone_crack");
			}
			case 7 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0, "whisper.behind_you");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, power * 0.5F, 10, "");
			}
			case 8 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.75F, 0, "ambient.dread_low");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, power * 0.5F, 20, "");
			}
			case 9 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.8F, 0, "sting.scream");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.FLASH, power * 0.5F, 6, "");
			}
			case 10 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.7F, 0, "foley.glitch");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.GLITCH, power * 0.7F, 20, "");
			}
			default -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, power * 0.8F, 12, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.85F, 0, "ambient.dread_high");
			}
		}
	}

	private void syncHuntTimer(ServerPlayerEntity target) {
		int seconds = Math.max(0, (this.huntTicks + 19) / 20);
		if (seconds != this.lastSentHuntSeconds) {
			this.lastSentHuntSeconds = seconds;
			FamiliarNetworking.sendEffect(target, FamiliarNetworking.HUNT_TIMER,
				this.huntTicks / (float) HUNT_DURATION_TICKS, this.huntTicks, "");
		}
	}

	private void endHunt(ServerWorld world, ServerPlayerEntity target) {
		FamiliarNetworking.sendEffect(target, FamiliarNetworking.HUNT_TIMER, 0.0F, 0, "");
		this.lastSentHuntSeconds = -1;
		this.setHunting(false);
		// Secret survival counterplay milestone: survived a close hunt.
		com.grays.familiar.FamiliarAdvancements.grant(target, com.grays.familiar.FamiliarAdvancements.SURVIVED_HUNT);
		this.beginVanish(world, target, 0);
	}

	private void attackTarget(ServerWorld world, ServerPlayerEntity target) {
		this.attackCooldown = 35;
		target.damage(world.getDamageSources().mobAttack(this), 4.0F);
		world.playSound(null, target.getX(), target.getY(), target.getZ(),
			FamiliarSounds.STING_HIT, SoundCategory.HOSTILE, 1.0F, 1.0F);
		// One 5-second blindness/darkness hit per chase, never stacked mid-fight.
		com.grays.familiar.FamiliarDirector.applyChaseBlindnessOnce(target, this, 100);
		// Varied hit scare, including proximity jumpscare variants.
		switch (this.random.nextInt(5)) {
			case 0 -> com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(target, this, -1);
			case 1 -> FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, 0.9F, 18, "");
			case 2 -> FamiliarNetworking.sendEffect(target, FamiliarNetworking.GLITCH, 0.9F, 16, "");
			case 3 -> {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.FLASH, 0.7F, 8, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, 0.9F, 18, "");
			}
			default -> {
				com.grays.familiar.FamiliarDirector.triggerProximityJumpscare(
					target, this, FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER);
			}
		}
		FamiliarNetworking.sendEffect(target, FamiliarNetworking.SHAKE, 0.7F, 14, "");
		FamiliarAttachments.addDread(target, 4.0F);
	}

	private boolean isBeingWatched(ServerPlayerEntity target) {
		Vec3d toEntity = this.getEyePos().subtract(target.getEyePos());
		double distance = toEntity.length();
		if (distance < 0.01 || distance > 80.0) {
			return false;
		}
		Vec3d look = target.getRotationVec(1.0F);
		if (look.dotProduct(toEntity.multiply(1.0 / distance)) < 0.78) {
			return false;
		}
		return target.canSee(this);
	}

	private void stepCloser(ServerPlayerEntity target, double blocks) {
		Vec3d direction = target.getPos().subtract(this.getPos());
		double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
		if (horizontal < 0.01) {
			return;
		}
		double x = this.getX() + direction.x / horizontal * blocks;
		double z = this.getZ() + direction.z / horizontal * blocks;
		int y = this.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (Math.abs(y - this.getY()) <= 6.0) {
			BlockPos pos = BlockPos.ofFloored(x, y, z);
			if (this.getWorld().getBlockState(pos).isAir() && this.getWorld().getBlockState(pos.up()).isAir()) {
				this.refreshPositionAndAngles(x + 0.5, y, z + 0.5, this.getYaw(), this.getPitch());
			}
		}
	}

	private void teleportBehind(ServerPlayerEntity target) {
		Vec3d look = target.getRotationVec(1.0F);
		double distance = 3.5;
		double x = target.getX() - look.x * distance;
		double z = target.getZ() - look.z * distance;
		int y = this.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (Math.abs(y - target.getY()) > 8.0) {
			return;
		}
		BlockPos pos = BlockPos.ofFloored(x, y, z);
		if (!this.getWorld().getBlockState(pos).isAir() || !this.getWorld().getBlockState(pos.up()).isAir()) {
			return;
		}
		this.refreshPositionAndAngles(x + 0.5, y, z + 0.5, this.getYaw(), this.getPitch());
		this.getLookControl().lookAt(target);
		if (this.canPlayQuietCue()) {
			this.getWorld().playSound(null, x, y, z, FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE, 1.0F, 0.55F);
			this.markQuietCue();
		}
	}

	/** Sightings lock eyes with the player instead of staring blankly ahead. */
	private void faceTarget(ServerPlayerEntity target) {
		Vec3d toTarget = target.getPos().subtract(this.getPos());
		double horizontal = Math.sqrt(toTarget.x * toTarget.x + toTarget.z * toTarget.z);
		if (horizontal < 1.0E-4) {
			return;
		}
		float yaw = (float) (MathHelper.atan2(toTarget.z, toTarget.x) * (180.0 / Math.PI)) - 90.0F;
		this.setYaw(yaw);
		this.setBodyYaw(yaw);
		this.setHeadYaw(yaw);
		double vertical = target.getEyeY() - this.getEyeY();
		float pitch = (float) -(MathHelper.atan2(vertical, horizontal) * (180.0 / Math.PI));
		this.setPitch(MathHelper.clamp(pitch, -50.0F, 50.0F));
	}

	public void beginVanish(ServerWorld world, @Nullable ServerPlayerEntity target, int delay) {
		if (this.vanishing) {
			return;
		}
		this.vanishing = true;
		if (delay <= 0) {
			this.vanishNow(world);
			return;
		}
		this.vanishDelay = delay;
	}

	public void forceVanishAfter(int ticks) {
		this.forceVanishTicks = Math.max(1, ticks);
	}

	public void setStareSeconds(int seconds) {
		// Reuse stare timing window for debug/phase forcing; keeps behavior simple.
		this.stareTicks = Math.max(0, seconds * 20);
	}

	public void stepCloserPublic(ServerPlayerEntity target, double blocks) {
		this.stepCloser(target, blocks);
	}

	private void vanishNow(ServerWorld world) {
		this.clearBreach(world);
		this.clearChaseBlindness();
		this.setWallClimbing(false);
		this.setMimicEntityId("");
		UUID uuid = this.getTargetUuid();
		world.spawnParticles(ParticleTypes.LARGE_SMOKE, this.getX(), this.getY() + 1.0, this.getZ(),
			55, 0.6, 1.0, 0.6, 0.03);
		world.spawnParticles(ParticleTypes.SOUL, this.getX(), this.getY() + 1.2, this.getZ(),
			18, 0.35, 0.7, 0.35, 0.01);
		if (this.canPlayQuietCue()) {
			world.playSound(null, this.getX(), this.getY(), this.getZ(),
				FamiliarSounds.FOLEY_GLITCH, SoundCategory.HOSTILE, 1.3F, 0.7F);
			this.markQuietCue();
		}
		if (uuid != null) {
			ServerPlayerEntity target = world.getServer().getPlayerManager().getPlayer(uuid);
			if (target != null) {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.HUNT_TIMER, 0.0F, 0, "");
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.STATIC, 0.9F, 22, "");
				FamiliarAttachments.addDread(target, 3.0F);
				FamiliarAttachments.DreadState st = FamiliarAttachments.get(target);
				FamiliarAttachments.set(target, st.withEncounters(st.encounters() + 1));
				FamiliarMemory.recordVanished(target, this.seenTicks > 0);
			}
		}
		this.huntTicks = 0;
		this.lastSentHuntSeconds = -1;
		this.seenTicks = 0;
		this.lastAimAngle = Double.NaN;
		this.wasNear = false;
		this.discard();
	}


	@Nullable
	private net.minecraft.util.math.Direction detectClimbNormal(ServerWorld world) {
		BlockPos base = this.getBlockPos();
		net.minecraft.util.math.Direction best = null;
		double bestDist = Double.MAX_VALUE;
		Vec3d targetDir = null;
		ServerPlayerEntity target = this.resolveTarget(world);
		if (target != null) {
			targetDir = target.getPos().subtract(this.getPos());
		}
		for (net.minecraft.util.math.Direction dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
			BlockPos face = base.offset(dir);
			boolean solid = !world.getBlockState(face).getCollisionShape(world, face).isEmpty()
				|| !world.getBlockState(face.up()).getCollisionShape(world, face.up()).isEmpty();
			if (!solid) {
				continue;
			}
			double dist = targetDir == null ? 0.0 : -(dir.getOffsetX() * targetDir.x + dir.getOffsetZ() * targetDir.z);
			if (best == null || dist < bestDist) {
				best = dir;
				bestDist = dist;
			}
		}
		return best;
	}

	private boolean isAtLedge(ServerWorld world, net.minecraft.util.math.Direction wall) {
		BlockPos head = this.getBlockPos().up(2).offset(wall);
		return world.getBlockState(head).getCollisionShape(world, head).isEmpty();
	}

	private boolean isNearCeiling(ServerWorld world) {
		BlockPos up = this.getBlockPos().up(3);
		return !world.getBlockState(up).getCollisionShape(world, up).isEmpty();
	}

	private void tryAntiCheese(ServerWorld world, ServerPlayerEntity target, double distance) {
		if (!FamiliarConfig.enableAntiCheese()) return;
		// Already working through a barrier: keep the hunt alive until it gives.
		if (this.breachPos != null) {
			return;
		}

		// Breach when horizontal motion is actually blocked, or the path has
		// stalled for >15 ticks. Do not wait 4 seconds for a simple door.
		boolean blocked = this.horizontalCollision || this.stuckTicks > 15;
		boolean targetAbove = target.getY() - this.getY() > 2.2;
		boolean targetBelow = this.getY() - target.getY() > 2.2;
		boolean unreachable = distance > 2.8 && (targetAbove || targetBelow || blocked);
		if (unreachable) unreachableTicks++; else unreachableTicks = Math.max(0, unreachableTicks - 1);
		if (!blocked) {
			return;
		}

		// Only safe, replaceable materials are ever broken. Chests, beds,
		// furnaces, barrels, shulkers, redstone and anything with a block entity
		// survive. All destructive edits are gated by worldModificationLevel.
		if (FamiliarConfig.canModifyWorld() && this.tryStartBreach(world, target)) {
			this.unreachableTicks = 0;
			return;
		}

		// No breachable block: pillar/hole evasion is handled by wall climbing in
		// tickHunt. If that cannot work either, retreat into watch mode and ambush.
		if (unreachableTicks < 80) {
			return;
		}
		unreachableTicks = 0;
		this.setHunting(false);
		this.setWallClimbing(false);
		if (this.canPlayQuietCue()) {
			FamiliarNetworking.sendEffect(target, FamiliarNetworking.LOCAL_SOUND, 0.35F * FamiliarConfig.ambientVolume(), 0, "ambient.dread_low");
			this.markQuietCue();
		}
		this.beginVanish(world, target, 20);
	}

	/**
	 * Scan directly in front of the Familiar's bounding box at foot and eye level.
	 * The first collision block is the barrier; if it is protected we do not dig
	 * through it or reach around it.
	 */
	private boolean tryStartBreach(ServerWorld world, ServerPlayerEntity target) {
		if (this.breachPos != null) {
			return true;
		}
		if (!FamiliarConfig.canModifyWorld()) {
			return false;
		}

		Vec3d look = this.getRotationVec(1.0F);
		double flat = Math.sqrt(look.x * look.x + look.z * look.z);
		if (flat < 0.001) {
			Vec3d toTarget = target.getPos().subtract(this.getPos());
			flat = Math.sqrt(toTarget.x * toTarget.x + toTarget.z * toTarget.z);
			if (flat < 0.001) {
				return false;
			}
			look = toTarget;
		}
		double dirX = look.x / flat;
		double dirZ = look.z / flat;

		net.minecraft.util.math.Box box = this.getBoundingBox();
		double frontX = dirX >= 0.0 ? box.maxX : box.minX;
		double frontZ = dirZ >= 0.0 ? box.maxZ : box.minZ;
		int footY = MathHelper.floor(box.minY + 0.5);
		int eyeY = MathHelper.floor(this.getEyeY());
		int[] levels = {footY, footY + 1, eyeY};

		for (double step = 0.05; step <= 2.1; step += 0.35) {
			int x = MathHelper.floor(frontX + dirX * step);
			int z = MathHelper.floor(frontZ + dirZ * step);
			for (int y : levels) {
				BlockPos pos = new BlockPos(x, y, z);
				BlockState state = world.getBlockState(pos);
				if (state.isAir() || !state.getFluidState().isEmpty()) {
					continue;
				}
				if (state.getCollisionShape(world, pos).isEmpty()) {
					continue;
				}
				if (!this.canBreach(world, pos, state)) {
					// First solid block is protected: no safe route through here.
					return false;
				}
				this.breachPos = pos.toImmutable();
				this.breachProgress = 0;
				this.breachStageCooldown = 0;
				boolean glassy = state.getBlock().getTranslationKey().contains("glass");
				world.playSound(null, pos,
					glassy ? net.minecraft.sound.SoundEvents.BLOCK_GLASS_HIT
						: net.minecraft.sound.SoundEvents.BLOCK_WOOD_HIT,
					SoundCategory.HOSTILE, 0.5F, 0.65F);
				return true;
			}
		}
		return false;
	}

	/** Whitelist of replaceable barriers. Anything valuable or stateful is denied. */
	private boolean canBreach(ServerWorld world, BlockPos pos, BlockState state) {
		return isBreachableBlock(world, pos, state);
	}

	public static boolean isBreachableBlock(ServerWorld world, BlockPos pos, BlockState state) {
		if (state.isAir()) {
			return false;
		}
		if (world.getBlockEntity(pos) != null) {
			return false; // chests, barrels, shulkers, furnaces, signs, etc.
		}
		net.minecraft.block.Block block = state.getBlock();
		if (block == net.minecraft.block.Blocks.IRON_DOOR || block == net.minecraft.block.Blocks.IRON_TRAPDOOR) {
			return false;
		}
		if (state.getHardness(world, pos) < 0.0F) {
			return false; // unbreakable
		}
		if (block instanceof net.minecraft.block.BedBlock) {
			return false;
		}
		String name = block.getTranslationKey();
		if (name.contains("redstone") || name.contains("repeater") || name.contains("comparator")
			|| name.contains("observer") || name.contains("piston") || name.contains("lever")
			|| name.contains("button") || name.contains("pressure_plate") || name.contains("rail")
			|| name.contains("dispenser") || name.contains("dropper") || name.contains("hopper")
			|| name.contains("beacon") || name.contains("spawner")) {
			return false;
		}
		return block instanceof net.minecraft.block.DoorBlock
			|| block instanceof net.minecraft.block.TrapdoorBlock
			|| block instanceof net.minecraft.block.FenceGateBlock
			|| block instanceof net.minecraft.block.LeavesBlock
			|| name.contains("glass")
			|| name.contains("dirt")
			|| name.contains("plank")
			|| name.contains("cobblestone");
	}

	/** Progressive block-crack animation plus wood splintering/scraping audio. */
	private void tickBreach(ServerWorld world) {
		if (this.breachPos == null) {
			return;
		}
		if (!FamiliarConfig.canModifyWorld()) {
			this.clearBreach(world);
			return;
		}
		if (this.breachStageCooldown > 0) {
			this.breachStageCooldown--;
			return;
		}
		BlockState state = world.getBlockState(this.breachPos);
		if (state.isAir() || !this.canBreach(world, this.breachPos, state)) {
			this.clearBreach(world);
			return;
		}

		boolean glassy = state.getBlock().getTranslationKey().contains("glass");
		this.breachProgress++;
		world.setBlockBreakingInfo(this.getId(), this.breachPos, this.breachProgress);
		if (this.breachProgress % 2 == 0) {
			world.playSound(null, this.breachPos,
				glassy ? net.minecraft.sound.SoundEvents.BLOCK_GLASS_HIT
					: net.minecraft.sound.SoundEvents.BLOCK_WOOD_HIT,
				SoundCategory.HOSTILE, 0.55F, 0.55F + this.random.nextFloat() * 0.2F);
			world.playSound(null, this.breachPos, FamiliarSounds.FOLEY_GLITCH,
				SoundCategory.HOSTILE, 0.20F, 1.1F);
		}
		if (this.breachProgress >= 8) {
			BlockPos broken = this.breachPos;
			this.clearBreach(world);
			world.breakBlock(broken, true);
			world.playSound(null, broken,
				glassy ? net.minecraft.sound.SoundEvents.BLOCK_GLASS_BREAK
					: net.minecraft.sound.SoundEvents.BLOCK_WOOD_BREAK,
				SoundCategory.HOSTILE, 0.9F, 0.7F + this.random.nextFloat() * 0.2F);
			world.playSound(null, broken, FamiliarSounds.FOLEY_WET_STEP,
				SoundCategory.HOSTILE, 0.4F, 0.6F);
			return;
		}
		this.breachStageCooldown = 2;
	}

	private void clearBreach(ServerWorld world) {
		if (this.breachPos != null) {
			world.setBlockBreakingInfo(this.getId(), this.breachPos, -1);
		}
		this.breachPos = null;
		this.breachProgress = 0;
		this.breachStageCooldown = 0;
	}

	/** Debug hook: start breaking the safe barrier directly in front of the entity. */
	public boolean debugBreach(ServerWorld world, ServerPlayerEntity target) {
		if (!FamiliarConfig.canModifyWorld()) {
			return false;
		}
		if (this.breachPos != null) {
			this.clearBreach(world);
		}
		this.faceTarget(target);
		this.horizontalCollision = true;
		return this.tryStartBreach(world, target);
	}

	public boolean isBreaching() {
		return this.breachPos != null;
	}

	/** Debug hook: force the wall-scramble pose for a few seconds. */
	public void debugClimb(int ticks) {
		this.setWallClimbing(true);
		this.forceVanishAfter(ticks);
	}
	public void lungeAtPlayer(ServerPlayerEntity target, double strength) {
		Vec3d dir = target.getPos().subtract(this.getPos());
		Vec3d n = dir.lengthSquared() < 0.0001 ? target.getRotationVec(1.0F).multiply(-1.0) : dir.normalize();
		this.refreshPositionAndAngles(target.getX() - n.x * 1.6, target.getY(), target.getZ() - n.z * 1.6, this.getYaw(), this.getPitch());
		this.setVelocity(n.x * strength, 0.15, n.z * strength);
		this.velocityModified = true;
	}

	public void lungeInFrontOf(ServerPlayerEntity target, double blocks) {
		Vec3d look = target.getRotationVec(1.0F);
		double x = target.getX() + look.x * blocks;
		double z = target.getZ() + look.z * blocks;
		int y = this.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (Math.abs(y - target.getY()) > 6) y = MathHelper.floor(target.getY());
		this.refreshPositionAndAngles(x, y, z, target.getYaw() + 180.0F, 0.0F);
		faceTarget(target);
		if (this.canPlayQuietCue()) {
			this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(), FamiliarSounds.FOLEY_WET_STEP, SoundCategory.HOSTILE, 1.0F, 0.55F);
			this.markQuietCue();
		}
	}

	public void teleportToBlindSpot(ServerPlayerEntity target, double distance) {
		Vec3d look = target.getRotationVec(1.0F);
		Vec3d right = new Vec3d(-look.z, 0, look.x).normalize();
		boolean side = this.random.nextBoolean();
		Vec3d dir = look.multiply(-1.0).add(right.multiply(side ? 1.2 : -1.2)).normalize();
		double x = target.getX() + dir.x * distance;
		double z = target.getZ() + dir.z * distance;
		int y = this.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
		if (Math.abs(y - target.getY()) > 8) y = MathHelper.floor(target.getY());
		this.refreshPositionAndAngles(x, y, z, this.getYaw(), this.getPitch());
		faceTarget(target);
	}

	public void vanishNowPublic(ServerWorld world) {
		this.vanishNow(world);
	}

	@Nullable
	private ServerPlayerEntity resolveTarget(ServerWorld world) {
		UUID uuid = this.getTargetUuid();
		return uuid == null ? null : world.getServer().getPlayerManager().getPlayer(uuid);
	}

	@Override
	public boolean damage(DamageSource source, float amount) {
		if (this.vanishing || this.isRemoved()) {
			return false;
		}
		amount = Math.min(amount, 14.0F);
		if (source.getAttacker() instanceof ServerPlayerEntity attacker && this.getWorld() instanceof ServerWorld world) {
			boolean provoke = FamiliarAttachments.canProvoke(attacker);
			if (this.distantSighting) {
				// Day 0-2 distant fog sighting: never escalates, just disappears into smoke.
				this.beginVanish(world, attacker, 0);
				return true;
			}
			if (!this.isHunting() && provoke) {
				this.setHunting(true);
				world.playSound(null, this.getX(), this.getY(), this.getZ(),
					FamiliarSounds.STING_SCREAM, SoundCategory.HOSTILE, 1.0F, 0.7F);
			} else if (!provoke) {
				// Watch/early phase: it just leaves.
				this.beginVanish(world, attacker, 0);
				return true;
			}
			if (this.random.nextFloat() < 0.3F) {
				this.teleportBehind(attacker);
			}
		}
		return super.damage(source, amount);
	}

	@Override
	public void onDeath(DamageSource source) {
		if (!this.getWorld().isClient()) {
			ServerWorld world = (ServerWorld) this.getWorld();
			ServerPlayerEntity target = this.resolveTarget(world);
			if (target != null) {
				FamiliarNetworking.sendEffect(target, FamiliarNetworking.HUNT_TIMER, 0.0F, 0, "");
				FamiliarAttachments.addDread(target, 10.0F);
			}
			world.spawnParticles(ParticleTypes.SQUID_INK, this.getX(), this.getY() + 1.0, this.getZ(),
				90, 0.7, 1.2, 0.7, 0.08);
		}
		super.onDeath(source);
	}

	@Override
	public void writeCustomDataToNbt(NbtCompound nbt) {
		super.writeCustomDataToNbt(nbt);
		nbt.putString("FamiliarTarget", this.getTargetUuid() == null ? "" : this.getTargetUuid().toString());
		nbt.putBoolean("FamiliarHunting", this.isHunting());
		nbt.putInt("FamiliarLife", this.lifeTicks);
		nbt.putInt("FamiliarHuntTicks", this.huntTicks);
		nbt.putBoolean("FamiliarDistantSighting", this.distantSighting);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound nbt) {
		super.readCustomDataFromNbt(nbt);
		String raw = nbt.getString("FamiliarTarget");
		if (!raw.isEmpty()) {
			try {
				this.targetUuid = UUID.fromString(raw);
			} catch (IllegalArgumentException ignored) {
				this.targetUuid = null;
			}
		}
		this.setHunting(nbt.getBoolean("FamiliarHunting"));
		this.lifeTicks = nbt.getInt("FamiliarLife");
		if (nbt.contains("FamiliarHuntTicks")) {
			this.huntTicks = nbt.getInt("FamiliarHuntTicks");
		}
		this.distantSighting = nbt.getBoolean("FamiliarDistantSighting");
		this.setPersistent();
	}

	@Override
	public boolean canImmediatelyDespawn(double distanceSquared) {
		return false;
	}

	@Override
	public void checkDespawn() {
		// It decides when it leaves.
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public boolean isFireImmune() {
		return true;
	}

	@Override
	public boolean isCollidable() {
		return false;
	}

	@Override
	protected @Nullable SoundEvent getAmbientSound() {
		return this.canPlayQuietCue() ? FamiliarSounds.ENTITY_IDLE : null;
	}

	@Override
	public void playAmbientSound() {
		if (!this.canPlayQuietCue()) return;
		super.playAmbientSound();
		this.markQuietCue();
	}

	@Override
	protected @Nullable SoundEvent getHurtSound(DamageSource source) {
		return FamiliarSounds.ENTITY_HURT;
	}

	@Override
	protected @Nullable SoundEvent getDeathSound() {
		return FamiliarSounds.ENTITY_DEATH;
	}

	@Override
	protected float getSoundVolume() {
		return 0.9F;
	}

	@Override
	protected void playStepSound(BlockPos pos, BlockState state) {
		double moved = Double.MAX_VALUE;
		if (!Double.isNaN(this.lastStepX) && !Double.isNaN(this.lastStepZ)) {
			double dx = this.getX() - this.lastStepX;
			double dz = this.getZ() - this.lastStepZ;
			moved = Math.sqrt(dx * dx + dz * dz);
		}
		// Vanilla already calls this on travel, but scripted/teleporting entities
		// can still retrigger it. Require real horizontal movement per step.
		if (moved < 0.65D) return;
		this.lastStepX = this.getX();
		this.lastStepZ = this.getZ();
		if (this.stepSoundCooldown > 0) return;
		this.stepSoundCooldown = 10 + this.random.nextInt(9);
		if (this.random.nextInt(3) == 0) {
			this.playSound(FamiliarSounds.FOLEY_WET_STEP, 0.22F, 0.6F + this.random.nextFloat() * 0.15F);
		}
	}

	@Override
	public int getMinAmbientSoundDelay() {
		return 240;
	}

	public static FamiliarEntity create(ServerWorld world, ServerPlayerEntity target, boolean hunting) {
		FamiliarEntity entity = FamiliarModEntities.FAMILIAR.create(world);
		if (entity == null) {
			return null;
		}
		entity.setStalkTarget(target);
		entity.setHunting(hunting);
		entity.lifeTicks = 0;
		entity.lastX = entity.getX();
		entity.lastZ = entity.getZ();
		return entity;
	}

	public int getLifeTicks() {
		return this.lifeTicks;
	}

	public Random randomSource() {
		return this.getRandom();
	}
}
