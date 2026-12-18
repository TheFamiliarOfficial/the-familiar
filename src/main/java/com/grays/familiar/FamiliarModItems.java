package com.grays.familiar;

import net.fabricmc.fabric.api.item.v1.FabricItemSettings;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Rarity;

public final class FamiliarModItems {
	public static final Item ASHEN_WARD = register("ashen_ward",
		new AshenWardItem(new FabricItemSettings().maxCount(1).rarity(Rarity.UNCOMMON)));

	private FamiliarModItems() {}

	public static void init() {
		ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> entries.add(ASHEN_WARD));
	}

	private static Item register(String name, Item item) {
		return Registry.register(Registries.ITEM, FamiliarMod.id(name), item);
	}
}
