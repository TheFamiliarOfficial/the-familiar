package com.grays.familiar.client.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.grays.familiar.client.ClientEffects;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.DebugHud;

@Mixin(DebugHud.class)
public abstract class DebugHudMixin {
	@Inject(method = "getLeftText", at = @At("RETURN"))
	private void familiar$corruptDebugText(CallbackInfoReturnable<List<String>> cir) {
		familiar$corrupt(cir);
	}

	@Inject(method = "getRightText", at = @At("RETURN"), require = 0)
	private void familiar$corruptDebugTextRight(CallbackInfoReturnable<List<String>> cir) {
		familiar$corrupt(cir);
	}

	private void familiar$corrupt(CallbackInfoReturnable<List<String>> cir) {
		if (!ClientEffects.hasF3Glitch()) return;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || client.world == null) return;

		List<String> lines = cir.getReturnValue();
		if (lines == null || lines.isEmpty()) return;

		String staticLine = "XYZ: \u00A7k000.000\u00A7r / ???.??? / \u00A7k000.000\u00A7r";
		String familiarLine = "XYZ: " + String.format(java.util.Locale.ROOT, "%.3f / %.5f / %.3f",
			client.player.getX() + 2.5, client.player.getY(), client.player.getZ() - 2.5);
		String blockLine = "Block: \u00A7k??? ??? ???\u00A7r [\u00A7k??\u00A7r ?? \u00A7k??\u00A7r]";
		String facingLine = "Facing: \u00A7k????\u00A7r (Toward ??? / ???.???)";

		boolean replaced = false;
		for (int i = 0; i < lines.size(); i++) {
			String s = lines.get(i);
			if (s == null) continue;
			String plain = s.toLowerCase(java.util.Locale.ROOT);
			if (plain.startsWith("xyz:")) {
				lines.set(i, (ClientEffects.ticks() % 10 < 5) ? staticLine : familiarLine);
				replaced = true;
			} else if (plain.startsWith("block:")) {
				lines.set(i, blockLine);
				replaced = true;
			} else if (plain.startsWith("facing:")) {
				lines.set(i, facingLine);
				replaced = true;
			} else if (plain.startsWith("chunk:") || plain.contains("client chunk cache")) {
				lines.set(i, "Chunk: \u00A7k?? ?? ??\u00A7r [\u00A7k????????\u00A7r in r.?..?]");
				replaced = true;
			}
		}
		if (!replaced && lines.size() > 2) {
			lines.set(Math.min(2, lines.size() - 1), staticLine);
		}
	}
}
