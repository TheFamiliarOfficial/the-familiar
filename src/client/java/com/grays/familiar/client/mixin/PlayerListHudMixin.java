package com.grays.familiar.client.mixin;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.grays.familiar.client.ClientEffects;
import com.mojang.authlib.GameProfile;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;

@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
	@Inject(method = "collectPlayerEntries", at = @At("RETURN"), cancellable = true)
	private void familiar$injectGhost(CallbackInfoReturnable<List<PlayerListEntry>> cir) {
		if (!ClientEffects.hasTabGlitch()) return;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || client.getNetworkHandler() == null) return;
		if (com.grays.familiar.client.ClientEffects.dread() < 60.0F) return;
		List<PlayerListEntry> base = cir.getReturnValue();
		if (base == null || base.isEmpty()) return;
		List<PlayerListEntry> out = new ArrayList<>(base);
		// Duplicate self with glitched name appearance - client-only visual by adding existing entry copy marker? 
		// Safe approach: add an extra existing entry (duplicate) which renders oddly; we can't create fake PlayerListEntry easily.
		// Instead duplicate the last entry to create uncanny duplicate line.
		PlayerListEntry dup = base.get(Math.min(base.size() - 1, (int)(System.currentTimeMillis() / 700 % base.size())));
		out.add(dup);
		cir.setReturnValue(out);
	}
}
