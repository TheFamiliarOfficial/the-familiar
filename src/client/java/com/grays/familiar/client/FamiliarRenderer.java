package com.grays.familiar.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.grays.familiar.FamiliarMod;
import com.grays.familiar.entity.FamiliarEntity;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

public class FamiliarRenderer extends MobEntityRenderer<FamiliarEntity, EntityModel<FamiliarEntity>> {
	public static final EntityModelLayer LAYER = new EntityModelLayer(FamiliarMod.id("familiar"), "main");
	private static final Identifier TEXTURE = FamiliarMod.id("textures/entity/hollowhorn_deer.png");
	private static final Map<String, Identifier> SKIN_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, Entity> MIMIC_CACHE = new ConcurrentHashMap<>();

	private final EntityModel<FamiliarEntity> familiarModel;
	private final PlayerEntityModel<FamiliarEntity> playerModel;
	private static boolean diagnosticsLogged;

	public FamiliarRenderer(EntityRendererFactory.Context context) {
		super(context, new FamiliarModel(context.getPart(LAYER)), 0.5F);
		this.familiarModel = this.model;
		this.playerModel = new PlayerEntityModel<>(context.getPart(EntityModelLayers.PLAYER), false);
		// One-time invariant check: an empty/zero-scale model must never be the
		// reason only the ground shadow is visible.
		if (FamiliarModelData.CUBOID_COUNT <= 0) {
			System.out.println("FAMILIAR: WARNING - FamiliarModelData has 0 cuboids; rendering fallback box only.");
		}
	}

	@Override
	public RenderLayer getRenderLayer(FamiliarEntity entity, boolean showBody, boolean translucent, boolean showOutline) {
		// Explicitly opaque cutout (no cull): a translucent/invisible layer would
		// hide the skin while still casting the ground shadow.
		return RenderLayer.getEntityCutoutNoCull(getTexture(entity));
	}

	@Override
	public void render(FamiliarEntity entity, float yaw, float tickDelta, MatrixStack matrices,
			VertexConsumerProvider vertexConsumers, int light) {
		// Cross-mod horror mimic: render another entity type's client appearance.
		if (entity.hasCrossMimic() && !entity.isDoppelganger()) {
			Entity mimic = getOrCreateMimic(entity);
			if (mimic != null) {
				try {
					syncMimic(entity, mimic, yaw, tickDelta);
					EntityRenderDispatcher dispatcher = MinecraftClient.getInstance().getEntityRenderDispatcher();
					@SuppressWarnings({"unchecked", "rawtypes"})
					EntityRenderer renderer = dispatcher.getRenderer(mimic);
					renderer.render(mimic, yaw, tickDelta, matrices, vertexConsumers, light);
					return;
				} catch (Throwable ignored) {
					// Fall back to native familiar rendering.
				}
			}
		}

		if (!diagnosticsLogged) {
			diagnosticsLogged = true;
			System.out.println("FAMILIAR: model diagnostics - parts=" + FamiliarModelData.PART_COUNT
				+ ", cuboids=" + FamiliarModelData.CUBOID_COUNT + ", texture=" + TEXTURE);
		}

		EntityModel<FamiliarEntity> previous = this.model;
		if (entity.isDoppelganger() && skinFor(entity.getDoppelgangerName()) != null) {
			// Render the borrowed shape with standard player-skin UVs so the
			// teammate is actually recognizable, not just tinted.
			this.model = this.playerModel;
		} else {
			this.model = this.familiarModel;
		}
		super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
		this.model = previous;
	}

	private static Entity getOrCreateMimic(FamiliarEntity entity) {
		String id = entity.getMimicEntityId();
		if (id == null || id.isEmpty()) return null;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null) return null;
		String key = id;
		Entity cached = MIMIC_CACHE.get(key);
		if (cached != null && cached.getWorld() == client.world) {
			return cached;
		}
		try {
			Identifier identifier = Identifier.tryParse(id);
			if (identifier == null) return null;
			EntityType<?> type = Registries.ENTITY_TYPE.get(identifier);
			if (type == null) return null;
			Entity created = type.create(client.world);
			if (created == null) return null;
			MIMIC_CACHE.put(key, created);
			return created;
		} catch (Throwable t) {
			return null;
		}
	}

	private static void syncMimic(FamiliarEntity source, Entity mimic, float yaw, float tickDelta) {
		mimic.setPos(source.getX(), source.getY(), source.getZ());
		mimic.prevX = source.prevX;
		mimic.prevY = source.prevY;
		mimic.prevZ = source.prevZ;
		mimic.lastRenderX = source.lastRenderX;
		mimic.lastRenderY = source.lastRenderY;
		mimic.lastRenderZ = source.lastRenderZ;
		mimic.setYaw(source.getYaw());
		mimic.setPitch(source.getPitch());
		mimic.prevYaw = source.prevYaw;
		mimic.prevPitch = source.prevPitch;
		mimic.setBodyYaw(source.bodyYaw);
		mimic.setHeadYaw(source.headYaw);
		mimic.age = source.age;
		// Never hide the mimic by invisibility; render the borrowed model.
		mimic.setInvisible(false);
		mimic.setCustomNameVisible(false);
		if (mimic instanceof net.minecraft.entity.LivingEntity && source instanceof net.minecraft.entity.LivingEntity) {
			net.minecraft.entity.LivingEntity living = (net.minecraft.entity.LivingEntity) mimic;
			net.minecraft.entity.LivingEntity srcLiving = (net.minecraft.entity.LivingEntity) source;
			living.handSwingProgress = srcLiving.handSwingProgress;
			living.limbAnimator.setSpeed(srcLiving.limbAnimator.getSpeed());
			living.limbAnimator.updateLimbs(srcLiving.limbAnimator.getSpeed(), 1.0F);
			living.deathTime = srcLiving.deathTime;
			living.hurtTime = srcLiving.hurtTime;
			living.bodyYaw = srcLiving.bodyYaw;
			living.prevBodyYaw = srcLiving.prevBodyYaw;
			living.headYaw = srcLiving.headYaw;
			living.prevHeadYaw = srcLiving.prevHeadYaw;
		}
	}

	@Override
	public Identifier getTexture(FamiliarEntity entity) {
		if (entity.isDoppelganger()) {
			Identifier skin = skinFor(entity.getDoppelgangerName());
			if (skin != null) {
				return skin;
			}
		}
		return TEXTURE;
	}

	/** Resolve the worn player skin by name from the client player list. */
	private static Identifier skinFor(String name) {
		if (name == null || name.isEmpty()) {
			return null;
		}
		Identifier cached = SKIN_CACHE.get(name);
		if (cached != null) {
			return cached;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.getNetworkHandler() == null) {
			return null;
		}
		PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(name);
		if (entry == null) {
			return null;
		}
		Identifier skin = entry.getSkinTexture();
		if (skin != null) {
			SKIN_CACHE.put(name, skin);
		}
		return skin;
	}

	@Override
	protected void setupTransforms(FamiliarEntity entity, MatrixStack matrices, float animationProgress, float bodyYaw, float tickDelta) {
		super.setupTransforms(entity, matrices, animationProgress, bodyYaw, tickDelta);
		if (!entity.isDoppelganger()) {
			matrices.multiply(RotationAxis.POSITIVE_Y.rotation((float) Math.PI));
		}
		// Nyf's-spiders-style body alignment: orient the rig to the climbed surface.
		if (entity.isWallClimbing()) {
			Direction normal = entity.getClimbNormal();
			if (normal == null || normal.getAxis().isHorizontal()) {
				// Wall climb: pitch body forward onto the wall and roll slightly for unease.
				matrices.translate(0.0F, 0.35F, -0.20F);
				matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-85.0F));
				float roll = MathHelper.sin((entity.age + tickDelta) * 0.35F) * 6.0F;
				matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
			} else if (normal == Direction.DOWN) {
				// Ceiling crawl.
				matrices.translate(0.0F, 1.35F, 0.0F);
				matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180.0F));
				float roll = MathHelper.cos((entity.age + tickDelta) * 0.3F) * 4.0F;
				matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(roll));
			}
		}
	}

	@Override
	protected boolean hasLabel(FamiliarEntity entity) {
		if (entity.isDoppelganger()) {
			return true;
		}
		return !entity.isHunting() && entity.hasCustomName() && super.hasLabel(entity);
	}
}
