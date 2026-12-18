package com.grays.familiar;

import java.util.List;

import com.grays.familiar.entity.FamiliarEntity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

public class AshenWardItem extends Item {
	public AshenWardItem(Settings settings) {
		super(settings);
	}

	@Override
	public void inventoryTick(ItemStack stack, World world, Entity entity, int slot, boolean selected) {
		if (world.isClient() || !(entity instanceof ServerPlayerEntity player)) return;
		// soft hum/vibration cue when a real Familiar is within 24 blocks (held or offhand)
		boolean held = selected || player.getOffHandStack() == stack;
		if (!held) return;
		if (player.age % 30 != 0) return;
		FamiliarEntity nearest = findNearestFamiliar(player, 24.0);
		if (nearest == null) return;
		double dist = Math.sqrt(nearest.squaredDistanceTo(player));
		float closeness = (float) (1.0 - (dist / 24.0));
		float pitch = 0.8F + closeness * 0.8F;
		float vol = 0.08F + closeness * 0.18F;
		// diegetic hum/vibration: amethyst-like chime + low note (no radar/UI marker)
		player.playSound(SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, vol, pitch);
		if (player.age % 60 == 0) {
			player.playSound(SoundEvents.BLOCK_NOTE_BLOCK_BASS.value(), SoundCategory.PLAYERS, 0.05F + closeness * 0.08F, 0.5F + closeness * 0.3F);
		}
		ServerWorld sw = player.getServerWorld();
		sw.spawnParticles(ParticleTypes.ASH, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0.2, 0.2, 0.2, 0.0);
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (world.isClient() || !(user instanceof ServerPlayerEntity player)) {
			return TypedActionResult.pass(stack);
		}
		ServerWorld sw = player.getServerWorld();
		List<FamiliarEntity> nearby = sw.getEntitiesByClass(FamiliarEntity.class, player.getBoundingBox().expand(48.0),
			e -> e.isAlive() && (player.getUuid().equals(e.getTargetUuid()) || e.getTargetUuid() == null));
		FamiliarEntity hunt = null;
		for (FamiliarEntity e : nearby) {
			if (e.isHunting()) { hunt = e; break; }
			if (hunt == null) hunt = e;
		}

		if (hunt == null) {
			player.sendMessage(Text.literal("The ward is cold. Nothing answers.").formatted(Formatting.DARK_GRAY), true);
			return TypedActionResult.fail(stack);
		}

		// Burn/activate once: banish active hunt/nearby familiar presence and reduce Dread by 25.
		sw.spawnParticles(ParticleTypes.SMOKE, hunt.getX(), hunt.getY() + 1.0, hunt.getZ(), 35, 0.4, 0.8, 0.4, 0.02);
		sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, hunt.getX(), hunt.getY() + 1.0, hunt.getZ(), 12, 0.3, 0.5, 0.3, 0.01);
		sw.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 0.8F, 0.7F);
		sw.playSound(null, hunt.getX(), hunt.getY(), hunt.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.PLAYERS, 0.9F, 0.6F);

		boolean wasHunting = hunt.isHunting();
		hunt.beginVanish(sw, player, 0);
		// also clear other nearby familiars for this player
		for (FamiliarEntity e : nearby) {
			if (e != hunt && e.isAlive()) e.beginVanish(sw, player, 0);
		}

		FamiliarAttachments.addDread(player, -25.0F);
		FamiliarDirector.clearHuntPressure(player);
		player.sendMessage(Text.literal(wasHunting ? "The ward burns black. The hunt breaks." : "The ward burns black. The presence recoils.")
			.formatted(Formatting.GOLD), true);

		if (!player.getAbilities().creativeMode) {
			stack.decrement(1);
		}
		return TypedActionResult.success(stack, world.isClient());
	}

	private static FamiliarEntity findNearestFamiliar(ServerPlayerEntity player, double radius) {
		ServerWorld sw = player.getServerWorld();
		List<FamiliarEntity> list = sw.getEntitiesByClass(FamiliarEntity.class, player.getBoundingBox().expand(radius),
			e -> e.isAlive() && (player.getUuid().equals(e.getTargetUuid()) || e.getTargetUuid() == null));
		FamiliarEntity best = null;
		double bestDist = Double.MAX_VALUE;
		for (FamiliarEntity e : list) {
			double d = e.squaredDistanceTo(player);
			if (d < bestDist) { bestDist = d; best = e; }
		}
		return best;
	}
}
