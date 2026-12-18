package com.grays.familiar.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.grays.familiar.FamiliarFeatures;
import com.grays.familiar.client.ClientEffects;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.MathHelper;

@Mixin(BackgroundRenderer.class)
public abstract class BackgroundRendererMixin {
	@Inject(method = "applyFog", at = @At("TAIL"))
	private static void familiar$applyFog(Camera camera, BackgroundRenderer.FogType fogType, float viewDistance, boolean thickFog, float tickDelta, CallbackInfo ci) {
		// The Familiar owns a hard, close-range visibility limit. Clamp terrain fog
		// so large render distances can't see past the mist. Always active unless
		// the player explicitly ignores fog via /familiar ignore fog.
		if (fogType != BackgroundRenderer.FogType.FOG_TERRAIN) {
			return;
		}
		if (ClientEffects.isFeatureIgnored(FamiliarFeatures.FOG)) {
			return;
		}
		// Dense atmospheric fog: starts close (6-8) and ends at ~68 by default,
		// tightening toward 36-48 during active stalk/hunt/high dread.
		float wantedStart = MathHelper.clamp(ClientEffects.fogStartBlocks(), 6.0F, 8.0F);
		float wantedEnd = MathHelper.clamp(ClientEffects.fogDistanceBlocks(), 36.0F, 160.0F);
		float start = RenderSystem.getShaderFogStart();
		float end = RenderSystem.getShaderFogEnd();
		// Never pull fog out (underwater/Nether/End/special cases); only tighten.
		RenderSystem.setShaderFogStart(Math.min(start, wantedStart));
		RenderSystem.setShaderFogEnd(Math.min(end, wantedEnd));
	}
}
