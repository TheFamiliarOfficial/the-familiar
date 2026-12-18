package com.grays.familiar;

import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class FamiliarMod implements ModInitializer {
	public static final String MOD_ID = "familiar";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(String path) {
		return new Identifier(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		FamiliarConfig.load();
		FamiliarSounds.init();
		FamiliarAttachments.init();
		FamiliarModEntities.init();
		FamiliarModItems.init();
		FamiliarNetworking.init();
		FamiliarCommands.init();
		FamiliarDirector.init();

		// Bed / Sleep Paranoia (local-only): occasional night bed click becomes a fake sleep scare.
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (world.isClient() || !(player instanceof net.minecraft.server.network.ServerPlayerEntity serverPlayer)) {
				return net.minecraft.util.ActionResult.PASS;
			}
			try {
				if (FamiliarDirector.shouldTriggerBedScare(serverPlayer, hitResult.getBlockPos())) {
					FamiliarDirector.triggerBedScare(serverPlayer);
					return net.minecraft.util.ActionResult.SUCCESS;
				}
			} catch (Throwable ignored) {
			}
			return net.minecraft.util.ActionResult.PASS;
		});
		FamiliarLore.init();
		LOGGER.info("FAMILIAR is awake. It knows your voice. It knows your face.");
	}
}
