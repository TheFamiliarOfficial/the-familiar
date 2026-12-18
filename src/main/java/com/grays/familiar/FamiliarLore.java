package com.grays.familiar;

import java.util.List;

import net.fabricmc.fabric.api.loot.v2.LootTableEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.LootPool;
import net.minecraft.loot.entry.ItemEntry;
import net.minecraft.loot.function.SetNbtLootFunction;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;

public final class FamiliarLore {
	private static final Identifier RUINED_PORTAL = new Identifier("minecraft", "chests/ruined_portal");
	private static final Identifier ANCIENT_CITY = new Identifier("minecraft", "chests/ancient_city");

	private FamiliarLore() {}

	public static void init() {
		LootTableEvents.MODIFY.register((resourceManager, lootManager, id, tableBuilder, source) -> {
			if (!source.isBuiltin()) return;
			if (!RUINED_PORTAL.equals(id) && !ANCIENT_CITY.equals(id)) return;
			LootPool.Builder pool = LootPool.builder()
				.with(ItemEntry.builder(Items.WRITABLE_BOOK).weight(6)
					.apply(SetNbtLootFunction.builder(makeLoreBookNbt())))
				.with(ItemEntry.builder(Items.AIR).weight(94));
			tableBuilder.pool(pool);
		});
	}

	private static NbtCompound makeLoreBookNbt() {
		NbtCompound tag = new NbtCompound();
		tag.putString("title", " ");
		tag.putString("author", "unknown");
		NbtList pages = new NbtList();
		pages.add(NbtString.of(Text.Serializer.toJson(Text.literal("it saw me at 03:17\n\ncoords corrupted\n\nDO NOT LOOK BACK"))));
		pages.add(NbtString.of(Text.Serializer.toJson(Text.literal("if you hear your name\nfrom under the floor\nleave the chest closed"))));
		tag.put("pages", pages);
		NbtCompound root = new NbtCompound();
		root.put("tag", tag);
		return root;
	}

	public static void placeLore(ServerPlayerEntity player) {
		if (!FamiliarConfig.canPlaceCosmetic()) return;
		ServerWorld world = player.getServerWorld();
		Random r = player.getRandom();
		if (r.nextBoolean()) placeSignLore(world, player); else placeChestBookLore(world, player);
	}

	private static void placeSignLore(ServerWorld world, ServerPlayerEntity player) {
		BlockPos pos = player.getBlockPos().add(player.getRandom().nextBetween(-8,8), 0, player.getRandom().nextBetween(-8,8));
		BlockPos base = world.getTopPosition(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos);
		if (!world.getBlockState(base).isAir() || !world.getBlockState(base.down()).isSolidBlock(world, base.down())) return;
		world.setBlockState(base, Blocks.OAK_SIGN.getDefaultState(), 3);
		BlockEntity be = world.getBlockEntity(base);
		if (be instanceof SignBlockEntity sign) {
			final int bx = base.getX();
			final int bz = base.getZ();
			sign.changeText(front -> front.withMessage(0, Text.literal("03:17:??")).withMessage(1, Text.literal("it was here")).withMessage(2, Text.literal(bx + ",?," + bz)).withMessage(3, Text.literal("dont turn")), true);
			sign.markDirty();
		}
	}

	private static void placeChestBookLore(ServerWorld world, ServerPlayerEntity player) {
		for (BlockPos pos : BlockPos.iterate(player.getBlockPos().add(-6,-2,-6), player.getBlockPos().add(6,2,6))) {
			BlockEntity be = world.getBlockEntity(pos);
			if (be instanceof ChestBlockEntity chest) {
				ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
				NbtCompound tag = book.getOrCreateNbt();
				tag.putString("title", "log");
				tag.putString("author", "unknown");
				NbtList pages = new NbtList();
				pages.add(NbtString.of(Text.Serializer.toJson(Text.literal("I heard myself through the wall.\n\n" + player.getBlockPos().getX() + " " + player.getBlockPos().getZ()))));
				tag.put("pages", pages);
				for (int i = 0; i < chest.size(); i++) {
					if (chest.getStack(i).isEmpty()) { chest.setStack(i, book); chest.markDirty(); return; }
				}
			}
		}
	}

	public static void logArg(String msg) {
		if (!FamiliarConfig.enableLogArgEntries()) return;
		FamiliarMod.LOGGER.warn("[TheFamiliar] {}", msg);
	}
}
