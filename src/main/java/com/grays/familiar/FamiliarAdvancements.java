package com.grays.familiar;

import net.minecraft.advancement.Advancement;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

public final class FamiliarAdvancements {
	public static final Identifier SURVIVED_HUNT = FamiliarMod.id("survive_first_hunt");
	public static final Identifier WITNESSED_DOPPELGANGER = FamiliarMod.id("witness_doppelganger");
	public static final Identifier HEARD_VOICE_MIMIC = FamiliarMod.id("heard_voice_mimic");

	private FamiliarAdvancements() {}

	public static void grant(ServerPlayerEntity player, Identifier id) {
		if (player == null || id == null || player.getServer() == null) return;
		try {
			Advancement adv = player.getServer().getAdvancementLoader().get(id);
			if (adv == null) return;
			var progress = player.getAdvancementTracker().getProgress(adv);
			if (progress.isDone()) return;
			for (String criterion : progress.getUnobtainedCriteria()) {
				player.getAdvancementTracker().grantCriterion(adv, criterion);
			}
		} catch (Throwable ignored) {
			// Never crash gameplay for a cosmetic advancement.
		}
	}
}
