package com.grays.familiar.client;

import com.grays.familiar.FamiliarModEntities;
import com.grays.familiar.FamiliarNetworking;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

public final class FamiliarClient implements ClientModInitializer {
	private static boolean tabWasPressed;

	@Override
	public void onInitializeClient() {
		EntityModelLayerRegistry.registerModelLayer(FamiliarRenderer.LAYER, FamiliarModel::getTexturedModelData);
		EntityRendererRegistry.register(FamiliarModEntities.FAMILIAR, FamiliarRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(FamiliarNetworking.EFFECT, (client, handler, buf, responseSender) -> {
			byte effect = buf.readByte();
			float intensity = buf.readFloat();
			int duration = buf.readVarInt();
			String sound = buf.readString(32767);
			client.execute(() -> ClientEffects.handle(effect, intensity, duration, sound));
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ClientEffects.tick(client);
			// TAB is still observed for cross-mod mimic fear learning; radar decoys are gone.
			if (client.player != null && client.options != null && ClientPlayNetworking.canSend(FamiliarNetworking.CLIENT_EVENT)) {
				boolean tab = client.options.playerListKey.isPressed();
				if (tab && !tabWasPressed) {
					net.minecraft.network.PacketByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
					buf.writeByte(FamiliarNetworking.EVENT_TAB_OPENED);
					ClientPlayNetworking.send(FamiliarNetworking.CLIENT_EVENT, buf);
				}
				tabWasPressed = tab;
			}
		});
		HudRenderCallback.EVENT.register(ClientEffects::renderHud);

		// Prevent lingering sounds/overlays when leaving or rejoining worlds.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(ClientEffects::reset));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(ClientEffects::reset));
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			// Single-player ESC pause: silence lingering FAMILIAR loops immediately.
			if (screen instanceof net.minecraft.client.gui.screen.GameMenuScreen && client.world != null && client.isPaused()) {
				ClientEffects.pauseAudio();
			}
			if (client.player != null && ClientPlayNetworking.canSend(FamiliarNetworking.CLIENT_EVENT)) {
				boolean interesting = screen instanceof net.minecraft.client.gui.screen.ingame.InventoryScreen
					|| screen instanceof net.minecraft.client.gui.screen.ingame.CraftingScreen
					|| screen instanceof net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
				if (interesting) {
					net.minecraft.network.PacketByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
					buf.writeByte(FamiliarNetworking.EVENT_SCREEN_OPENED);
					ClientPlayNetworking.send(FamiliarNetworking.CLIENT_EVENT, buf);
				}
			}
			net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.remove(screen).register(s -> {
				if (client.player != null && ClientPlayNetworking.canSend(FamiliarNetworking.CLIENT_EVENT)) {
					net.minecraft.network.PacketByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
					buf.writeByte(FamiliarNetworking.EVENT_SCREEN_CLOSED);
					ClientPlayNetworking.send(FamiliarNetworking.CLIENT_EVENT, buf);
				}
			});
		});
	}
}
