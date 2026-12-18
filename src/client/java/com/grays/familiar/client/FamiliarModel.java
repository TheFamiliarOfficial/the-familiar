package com.grays.familiar.client;

import java.util.ArrayList;
import java.util.List;

import com.grays.familiar.entity.FamiliarEntity;

import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Hollowhorn Deer Familiar entity model and animations, generated from
 * hollowhorn-deer.bbmodel. Geometry, texture and the idle/walk/attack/scream/
 * death clips come from the Blockbench file; the wall/ceiling scramble is the
 * preserved spider-climb animation from the old model.
 */
public class FamiliarModel extends EntityModel<FamiliarEntity> {
	private static final float TEX = FamiliarModelData.TEXTURE_SIZE;

	private static final class Node {
		final int parent;
		final float baseX, baseY, baseZ;
		final float basePitch, baseYaw, baseRoll;
		float x, y, z;
		float pitch, yaw, roll;
		float sx = 1.0F, sy = 1.0F, sz = 1.0F;

		Node(int parent, float x, float y, float z, float pitch, float yaw, float roll) {
			this.parent = parent;
			this.baseX = x;
			this.baseY = y;
			this.baseZ = z;
			this.basePitch = pitch;
			this.baseYaw = yaw;
			this.baseRoll = roll;
			reset();
		}

		void reset() {
			this.x = baseX;
			this.y = baseY;
			this.z = baseZ;
			this.pitch = basePitch;
			this.yaw = baseYaw;
			this.roll = baseRoll;
			this.sx = this.sy = this.sz = 1.0F;
		}
	}

	private final Node[] nodes;
	private final List<List<Integer>> nodeCuboids = new ArrayList<>();
	private final List<List<Integer>> nodeChildren = new ArrayList<>();

	public FamiliarModel(ModelPart root) {
		int count = FamiliarModelData.PART_COUNT;
		this.nodes = new Node[count];
		for (int i = 0; i < count; i++) {
			int p = i * 3;
			int r = i * 3;
			this.nodes[i] = new Node(FamiliarModelData.PART_PARENT[i],
				FamiliarModelData.PART_PIVOT[p], FamiliarModelData.PART_PIVOT[p + 1], FamiliarModelData.PART_PIVOT[p + 2],
				FamiliarModelData.PART_ROT[r], FamiliarModelData.PART_ROT[r + 1], FamiliarModelData.PART_ROT[r + 2]);
			this.nodeCuboids.add(new ArrayList<>());
			this.nodeChildren.add(new ArrayList<>());
		}
		for (int i = 1; i < count; i++) {
			int parent = FamiliarModelData.PART_PARENT[i];
			if (parent >= 0 && parent < count) this.nodeChildren.get(parent).add(i);
		}
		int[] cuboidParts = FamiliarModelData.CUBOID_PART;
		for (int c = 0; c < cuboidParts.length; c++) {
			int part = cuboidParts[c];
			if (part >= 0 && part < count) this.nodeCuboids.get(part).add(c);
		}
	}

	public static TexturedModelData getTexturedModelData() {
		return TexturedModelData.of(new ModelData(), 128, 128);
	}

	@Override
	public void setAngles(FamiliarEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
			float netHeadYaw, float headPitch) {
		for (Node node : this.nodes) node.reset();

		String clip = pickClip(entity, limbSwingAmount);
		// ageInTicks is render-tick interpolated, so clips advance at a stable
		// 20 ticks/second regardless of frame rate.
		applyClip(clip, ageInTicks / 20.0F);

		// Preserved climb animation: rapid, staggered multi-joint scrabble.
		if (entity.isWallClimbing()) {
			applyClimb(entity, ageInTicks, netHeadYaw);
		}
	}

	private static String pickClip(FamiliarEntity entity, float limbSwingAmount) {
		if (!entity.isAlive() || entity.deathTime > 0) return "DEATH";
		if (entity.isAttacking() && entity.getTarget() != null
			&& entity.squaredDistanceTo(entity.getTarget()) < 25.0) return "SCREAM";
		if (entity.isHunting() || entity.isAttacking()) return "ATTACK";
		if (limbSwingAmount > 0.04F) return "WALK";
		return "IDLE";
	}

	private void applyClip(String name, float time) {
		float[][] tracks;
		float length;
		switch (name) {
			case "WALK" -> { tracks = FamiliarModelData.WALK; length = FamiliarModelData.WALK_LENGTH; }
			case "ATTACK" -> { tracks = FamiliarModelData.ATTACK; length = FamiliarModelData.ATTACK_LENGTH; }
			case "SCREAM" -> { tracks = FamiliarModelData.SCREAM; length = FamiliarModelData.SCREAM_LENGTH; }
			case "DEATH" -> { tracks = FamiliarModelData.DEATH; length = FamiliarModelData.DEATH_LENGTH; }
			default -> { tracks = FamiliarModelData.IDLE; length = FamiliarModelData.IDLE_LENGTH; }
		}
		float t = length > 0.0F ? time % length : 0.0F;
		for (int i = 0; i < tracks.length; i++) {
			float[] track = tracks[i];
			if (track == null || track.length < 8) continue;
			float[] v = sampleTrack(track, t);
			Node n = this.nodes[i];
			n.x = n.baseX + v[4];
			n.y = n.baseY + v[5];
			n.z = n.baseZ + v[6];
			n.pitch = n.basePitch + v[1];
			n.yaw = n.baseYaw + v[2];
			n.roll = n.baseRoll + v[3];
			// blockbench writes scale 0 when a bone has no scale track. Treat any
			// non-positive/zero scale as "unanimated" -> full size, never collapse.
			float s = v[7];
			if (!(s > 0.0001F)) s = 1.0F;
			n.sx = n.sy = n.sz = s;
		}
	}

	/** Interpolate a row of {time, rx, ry, rz, px, py, pz, scale}. */
	private static float[] sampleTrack(float[] track, float t) {
		float[] out = new float[8];
		int rows = track.length / 8;
		if (rows == 0) return out;
		int last = rows - 1;
		if (t <= track[0]) {
			System.arraycopy(track, 0, out, 0, 8);
			return out;
		}
		if (t >= track[last * 8]) {
			System.arraycopy(track, last * 8, out, 0, 8);
			return out;
		}
		int lo = 0;
		while (lo < last && track[(lo + 1) * 8] <= t) lo++;
		int a = lo * 8;
		int b = (lo + 1) * 8;
		float t0 = track[a];
		float t1 = track[b];
		float f = t1 > t0 ? (t - t0) / (t1 - t0) : 0.0F;
		for (int k = 0; k < 8; k++) out[k] = track[a + k] + (track[b + k] - track[a + k]) * f;
		return out;
	}

	private void applyClimb(FamiliarEntity entity, float ageInTicks, float netHeadYaw) {
		boolean ceiling = entity.getClimbNormal() == net.minecraft.util.math.Direction.DOWN;
		int root = FamiliarModelData.partIndex("root");
		int spine = FamiliarModelData.partIndex("spine");
		int head = FamiliarModelData.partIndex("head");
		int jaw = FamiliarModelData.partIndex("jaw");
		if (root >= 0) this.nodes[root].pitch = ceiling ? 3.05F : 1.15F;
		if (spine >= 0) this.nodes[spine].pitch += ceiling ? 0.45F : 0.30F;

		float s1 = MathHelper.sin(ageInTicks * 0.95F);
		float s2 = MathHelper.cos(ageInTicks * 0.78F);
		float s3 = MathHelper.sin(ageInTicks * 1.25F + 0.7F);
		applyPair("armR0", "armL0", -1.35F + s1 * 0.45F, -1.10F - s3 * 0.42F,
			0.25F + s2 * 0.20F, -0.25F + s2 * 0.18F);
		applyPair("armR1", "armL1", 0.75F + s2 * 0.35F, 0.65F - s1 * 0.32F, 0.0F, 0.0F);
		applyPair("legR0", "legL0", -0.85F + s2 * 0.40F, -0.65F - s3 * 0.38F,
			-0.15F + s1 * 0.12F, 0.15F - s1 * 0.12F);
		applyPair("legR1", "legL1", 0.95F + s1 * 0.30F, 0.85F - s2 * 0.28F, 0.0F, 0.0F);
		if (head >= 0) {
			Node n = this.nodes[head];
			n.pitch = (ceiling ? -0.35F : 0.55F) + MathHelper.sin(ageInTicks * 0.65F) * 0.16F;
			n.yaw = netHeadYaw * ((float) Math.PI / 180F) + MathHelper.sin(ageInTicks * 0.45F) * 0.55F;
			n.roll = 0.15F + MathHelper.cos(ageInTicks * 0.35F) * 0.25F;
		}
		if (jaw >= 0) this.nodes[jaw].pitch = 0.30F + MathHelper.sin(ageInTicks * 0.9F) * 0.18F;
	}

	private void applyPair(String rightName, String leftName, float rightPitch, float leftPitch,
			float rightYaw, float leftYaw) {
		int r = FamiliarModelData.partIndex(rightName);
		int l = FamiliarModelData.partIndex(leftName);
		if (r >= 0) {
			this.nodes[r].pitch = rightPitch;
			this.nodes[r].yaw += rightYaw;
		}
		if (l >= 0) {
			this.nodes[l].pitch = leftPitch;
			this.nodes[l].yaw += leftYaw;
		}
	}

	@Override
	public void render(MatrixStack matrices, VertexConsumer vertices, int light, int overlay,
			float red, float green, float blue, float alpha) {
		matrices.push();
		// Force opaque: an alpha of 0 from any caller must never make the whole
		// entity disappear while its ground shadow still renders.
		float opaque = 1.0F;
		if (FamiliarModelData.CUBOID_COUNT <= 0) {
			// Debug fallback: if the generated data somehow has no geometry, draw a
			// small opaque box so the entity can never be mathematically invisible.
			drawFallbackBox(matrices, vertices, light, overlay, red, green, blue, opaque);
		} else {
			drawNode(0, matrices, vertices, light, overlay, red, green, blue, opaque);
		}
		matrices.pop();
	}

	/** Opaque 1x2x1 fallback box used only when generated geometry is empty. */
	private void drawFallbackBox(MatrixStack matrices, VertexConsumer vc, int light, int overlay,
			float red, float green, float blue, float alpha) {
		MatrixStack.Entry entry = matrices.peek();
		// Coordinates are in model units (quad() divides by 16 like every cuboid).
		float x0 = -8.0F, y0 = 0.0F, z0 = -8.0F;
		float x1 = 8.0F, y1 = 32.0F, z1 = 8.0F;
		quad(entry, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 0, 1, 0, 0, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, 4, -1, 0, 0, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 8, 0, 0, -1, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 12, 0, 0, 1, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 16, 0, 1, 0, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 20, 0, -1, 0, light, overlay, red, green, blue, alpha);
	}

	private void drawNode(int index, MatrixStack matrices, VertexConsumer vertices, int light, int overlay,
			float red, float green, float blue, float alpha) {
		Node n = this.nodes[index];
		matrices.push();
		// Vanilla ModelPart stores pivots/coords in model units and divides by 16 at render.
		matrices.translate(n.x / 16.0F, n.y / 16.0F, n.z / 16.0F);
		if (n.pitch != 0.0F || n.yaw != 0.0F || n.roll != 0.0F) {
			matrices.multiply(new Quaternionf().rotationZYX(n.roll, n.yaw, n.pitch));
		}
		matrices.scale(n.sx, n.sy, n.sz);
		matrices.translate(-n.x / 16.0F, -n.y / 16.0F, -n.z / 16.0F);
		MatrixStack.Entry entry = matrices.peek();
		for (int c : this.nodeCuboids.get(index)) {
			drawCuboid(entry, vertices, c, light, overlay, red, green, blue, alpha);
		}
		for (int child : this.nodeChildren.get(index)) {
			drawNode(child, matrices, vertices, light, overlay, red, green, blue, alpha);
		}
		matrices.pop();
	}

	private void drawCuboid(MatrixStack.Entry entry, VertexConsumer vc, int index, int light, int overlay,
			float red, float green, float blue, float alpha) {
		int b = index * 6;
		float x0 = FamiliarModelData.CUBOID_BOX[b];
		float y0 = FamiliarModelData.CUBOID_BOX[b + 1];
		float z0 = FamiliarModelData.CUBOID_BOX[b + 2];
		float x1 = FamiliarModelData.CUBOID_BOX[b + 3];
		float y1 = FamiliarModelData.CUBOID_BOX[b + 4];
		float z1 = FamiliarModelData.CUBOID_BOX[b + 5];
		int u = index * 24;

		quad(entry, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1,
			u, 1.0F, 0.0F, 0.0F, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0,
			u + 4, -1.0F, 0.0F, 0.0F, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0,
			u + 8, 0.0F, 0.0F, -1.0F, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1,
			u + 12, 0.0F, 0.0F, 1.0F, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0,
			u + 16, 0.0F, 1.0F, 0.0F, light, overlay, red, green, blue, alpha);
		quad(entry, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1,
			u + 20, 0.0F, -1.0F, 0.0F, light, overlay, red, green, blue, alpha);
	}

	private void quad(MatrixStack.Entry entry, VertexConsumer vc,
			float x0, float y0, float z0, float x1, float y1, float z1,
			float x2, float y2, float z2, float x3, float y3, float z3,
			int uvOffset, float nx, float ny, float nz, int light, int overlay,
			float red, float green, float blue, float alpha) {
		Matrix4f pos = entry.getPositionMatrix();
		Matrix3f nrm = entry.getNormalMatrix();
		float u0 = FamiliarModelData.CUBOID_UV[uvOffset] / TEX;
		float v0 = FamiliarModelData.CUBOID_UV[uvOffset + 1] / TEX;
		float u1 = FamiliarModelData.CUBOID_UV[uvOffset + 2] / TEX;
		float v1 = FamiliarModelData.CUBOID_UV[uvOffset + 3] / TEX;
		vertex(vc, pos, nrm, x0 / 16.0F, y0 / 16.0F, z0 / 16.0F, u0, v0, nx, ny, nz, light, overlay, red, green, blue, alpha);
		vertex(vc, pos, nrm, x1 / 16.0F, y1 / 16.0F, z1 / 16.0F, u1, v0, nx, ny, nz, light, overlay, red, green, blue, alpha);
		vertex(vc, pos, nrm, x2 / 16.0F, y2 / 16.0F, z2 / 16.0F, u1, v1, nx, ny, nz, light, overlay, red, green, blue, alpha);
		vertex(vc, pos, nrm, x3 / 16.0F, y3 / 16.0F, z3 / 16.0F, u0, v1, nx, ny, nz, light, overlay, red, green, blue, alpha);
	}

	private static void vertex(VertexConsumer vc, Matrix4f pos, Matrix3f nrm,
			float x, float y, float z, float u, float v, float nx, float ny, float nz,
			int light, int overlay, float red, float green, float blue, float alpha) {
		vc.vertex(pos, x, y, z)
			.color(red, green, blue, alpha)
			.texture(u, v)
			.overlay(overlay)
			.light(light)
			.normal(nrm, nx, ny, nz)
			.next();
	}
}
