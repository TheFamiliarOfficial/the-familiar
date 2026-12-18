package com.grays.familiar.client.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.grays.familiar.client.ClientEffects;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.registry.Registries;

@Mixin(ItemStack.class)
public abstract class ItemStackTooltipMixin {
	@Inject(method = "getTooltip", at = @At("RETURN"))
	private void familiar$corruptTooltip(PlayerEntity player, TooltipContext context, CallbackInfoReturnable<List<Text>> cir) {
		if (!ClientEffects.hasTooltipGlitch()) return;
		ItemStack self = (ItemStack) (Object) this;
		if (self.isEmpty()) return;
		String id = Registries.ITEM.getId(self.getItem()).toString();
		// Only non-valuable/common hotbar clutter
		if (self.isOf(Items.DIAMOND) || self.isOf(Items.NETHERITE_INGOT) || self.isOf(Items.ENCHANTED_GOLDEN_APPLE) || self.isOf(Items.NETHER_STAR)) return;
		if (self.getRarity().ordinal() > 1) return;
		List<Text> tip = cir.getReturnValue();
		if (tip == null || tip.isEmpty()) return;
		if (Math.random() < 0.35) {
			tip.set(0, Text.literal(obfuscate(tip.get(0).getString())).formatted(Formatting.DARK_RED));
		}
		if (tip.size() > 1 && Math.random() < 0.35) {
			tip.add(Text.literal("it sees you").formatted(Formatting.DARK_RED, Formatting.OBFUSCATED));
		}
	}

	private static String obfuscate(String s) {
		if (s == null || s.length() < 2) return "???";
		char[] c = s.toCharArray();
		for (int i = 1; i < c.length - 1; i += 2) if (Character.isLetterOrDigit(c[i])) c[i] = '\u2588';
		return new String(c);
	}
}
