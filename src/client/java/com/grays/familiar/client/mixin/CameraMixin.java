package com.grays.familiar.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.grays.familiar.client.ClientEffects;

import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.BlockView;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	private float pitch;
	@Shadow
	private float yaw;

	@Inject(method = "update", at = @At("TAIL"))
	private void familiar$cameraShake(BlockView area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
		// Bed scare: lock camera into a rigid "lying in bed" feel for 2.5s.
		if (ClientEffects.isBedScareActive()) {
			this.pitch = 18.0F;
			// keep yaw stable; small tremor
			float tick = ClientEffects.ticks() + tickDelta;
			this.yaw += MathHelper.sin(tick * 0.7F) * 0.25F;
			return;
		}
		float shake = ClientEffects.shakeStrength();
		float fear = ClientEffects.dread();
		float lowFreq = fear > 72.0F ? (fear - 72.0F) / 28.0F * 0.42F : 0.0F;
		if (shake <= 0.0001F && lowFreq <= 0.0001F) {
			return;
		}
		float tick = ClientEffects.ticks() + tickDelta;
		this.yaw += MathHelper.sin(tick * 2.41F) * shake * 7.5F + MathHelper.sin(tick * 0.73F + 1.3F) * lowFreq;
		this.pitch += MathHelper.cos(tick * 3.17F) * shake * 4.5F + MathHelper.cos(tick * 0.57F) * lowFreq * 0.65F;
	}
}
