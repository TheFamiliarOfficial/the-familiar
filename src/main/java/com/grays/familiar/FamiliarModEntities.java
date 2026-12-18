package com.grays.familiar;

import com.grays.familiar.entity.FamiliarEntity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class FamiliarModEntities {
	public static final EntityType<FamiliarEntity> FAMILIAR = Registry.register(
		Registries.ENTITY_TYPE,
		FamiliarMod.id("familiar"),
		EntityType.Builder.<FamiliarEntity>create(FamiliarEntity::new, SpawnGroup.MONSTER)
			.setDimensions(0.6F, 1.95F)
			.maxTrackingRange(10)
			.trackingTickInterval(2)
			.makeFireImmune()
			.build("familiar")
	);

	private FamiliarModEntities() {
	}

	public static void init() {
		FabricDefaultAttributeRegistry.register(FAMILIAR, FamiliarEntity.createAttributes());
	}
}
