"""Convert a Blockbench .bbmodel into FAMILIAR's Java entity model.

Usage:
  python tools/gen_model_from_bbmodel.py [path/to/model.bbmodel]

Reads the Blockbench "free" format (Y up, -Z forward), converts it to the
Minecraft entity-model space (Y down, +Z forward), and emits:
  - src/main/resources/assets/familiar/textures/entity/hollowhorn_deer.png
  - src/main/resources/assets/familiar/models/entity/hollowhorn_deer.anim
  - src/client/java/com/grays/familiar/client/FamiliarModelData.java
  - src/client/java/com/grays/familiar/client/FamiliarModel.java

The generated model plays the five animations embedded in the .bbmodel
(idle/walk/attack/scream/death). The old spider climb pose is preserved in
FamiliarModel as a procedural override when FamiliarEntity.isWallClimbing().
"""

import base64
import json
import math
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_MODEL = os.path.join(os.path.expanduser("~"), "Downloads", "hollowhorn-deer.bbmodel")

TEXTURE_OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "familiar", "textures", "entity", "hollowhorn_deer.png")
DATA_OUT = os.path.join(ROOT, "src", "client", "java", "com", "grays", "familiar", "client", "FamiliarModelData.java")
MODEL_OUT = os.path.join(ROOT, "src", "client", "java", "com", "grays", "familiar", "client", "FamiliarModel.java")
ANIM_OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "familiar", "models", "entity", "hollowhorn_deer.anim")

Y_OFFSET = 24.0
FACE_ORDER = ("east", "west", "north", "south", "up", "down")


def f(v):
    x = float(v)
    if x == int(x):
        return str(int(x)) + "F"
    s = ("%.4f" % x).rstrip("0").rstrip(".")
    return s + "F"


def conv_point(p):
    return (float(p[0]), Y_OFFSET - float(p[1]), -float(p[2]))


def conv_rot(r):
    # (x, -y, -z) because the coordinate change is a 180 degree rotation about X.
    return tuple(math.radians(float(v)) * s for v, s in zip(r, (1.0, -1.0, -1.0)))


def load(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def build_nodes(model):
    groups = {g["uuid"]: g for g in model.get("groups", [])}
    elements = {e["uuid"]: e for e in model.get("elements", [])}

    nodes = []          # {name, parent, pivot, rot, cuboids}
    group_index = {}    # group uuid -> node index
    element_parent = {} # element uuid -> node index of owning group
    cuboids = []        # {node, box, uv[24]}

    def axis_box(element):
        x0, y0, z0 = (float(v) for v in element["from"])
        x1, y1, z1 = (float(v) for v in element["to"])
        # Y down / Z forward conversion swaps the min/max on Y and Z.
        return (x0, Y_OFFSET - y1, -z1, x1, Y_OFFSET - y0, -z0)

    def face_uv(element):
        faces = element.get("faces", {})
        uv = []
        for face in FACE_ORDER:
            # Blockbench face -> Minecraft face after the Y/Z flip.
            # X stays the same; Y and Z are flipped in position space.
            # - z min in converted box is original south face, z max original north.
            # - y min in converted box is original top (+Y) face, y max original bottom.
            # Our draw order is [east, west, north(z min), south(z max), up(y max), down(y min)].
            src = {"east": "east", "west": "west", "north": "south",
                   "south": "north", "up": "down", "down": "up"}[face]
            vals = faces.get(src, {}).get("uv")
            if vals and len(vals) >= 4:
                uv.extend(float(v) for v in vals[:4])
            else:
                uv.extend((0.0, 0.0, 1.0, 1.0))
        return uv

    def add_cuboid(element, node):
        cuboids.append({
            "node": node,
            "box": axis_box(element),
            "uv": face_uv(element),
        })

    def visit(entry, parent):
        if isinstance(entry, str):
            uid = entry
            children = []
        else:
            uid = entry.get("uuid")
            children = entry.get("children", [])
        if uid in groups:
            g = groups[uid]
            pivot = conv_point(g.get("origin", [0, 0, 0]))
            rot = conv_rot(g.get("rotation", [0, 0, 0]))
            idx = len(nodes)
            nodes.append({"name": g.get("name", "group"), "parent": parent,
                          "pivot": pivot, "rot": rot, "cuboids": []})
            group_index[uid] = idx
            own = idx
        elif uid in elements:
            element_parent[uid] = parent
            own = parent
        else:
            own = parent
        for child in children:
            visit(child, own)

    for entry in model.get("outliner", []):
        visit(entry, -1)

    # Cuboids: rotated elements get their own node so the static rotation is
    # preserved; unrotated cubes are merged into their group part.
    for uid, element in elements.items():
        if element.get("type") != "cube" or not element.get("export", True):
            continue
        parent = element_parent.get(uid, 0)
        rot = [float(v) for v in element.get("rotation", [0, 0, 0])]
        if any(abs(v) > 1.0e-5 for v in rot):
            pivot = conv_point(element.get("origin", [0, 0, 0]))
            idx = len(nodes)
            nodes.append({"name": element.get("name", "cube"), "parent": parent,
                          "pivot": pivot, "rot": conv_rot(rot), "cuboids": []})
            add_cuboid(element, idx)
        else:
            add_cuboid(element, parent)

    for c in cuboids:
        nodes[c["node"]]["cuboids"].append(c)

    return nodes, cuboids, group_index


def build_tracks(model, group_index, nodes):
    """Return {animation_name: {node_index: [[t,rx,ry,rz,px,py,pz,scale], ...]}}."""
    result = {}
    for anim in model.get("animations", []):
        name = anim.get("name", "anim")
        per_node = {}
        for uid, animator in anim.get("animators", {}).items():
            idx = group_index.get(uid)
            if idx is None:
                continue
            channels = {}
            for kf in animator.get("keyframes", []):
                ch = kf.get("channel")
                if ch not in ("rotation", "position", "scale"):
                    continue
                if not kf.get("data_points"):
                    continue
                dp = kf["data_points"][0]
                vals = (float(dp.get("x", 0)), float(dp.get("y", 0)), float(dp.get("z", 0)))
                channels.setdefault(ch, []).append((float(kf.get("time", 0)), vals))
            if not channels:
                continue
            for ch in channels:
                channels[ch].sort(key=lambda e: e[0])
            times = sorted({t for entries in channels.values() for t, _ in entries})

            def sample(ch, t):
                entries = channels.get(ch)
                if not entries:
                    return (0.0, 0.0, 0.0)
                if t <= entries[0][0]:
                    return entries[0][1]
                for i in range(1, len(entries)):
                    if t <= entries[i][0]:
                        t0, v0 = entries[i - 1]
                        t1, v1 = entries[i]
                        a = 0.0 if t1 == t0 else (t - t0) / (t1 - t0)
                        return tuple(v0[k] + (v1[k] - v0[k]) * a for k in range(3))
                return entries[-1][1]

            rows = []
            for t in times:
                rx, ry, rz = sample("rotation", t)
                px, py, pz = sample("position", t)
                # Blockbench omits a scale channel for unscaled bones; sample()
                # would return 0 for a missing channel, which collapses the mesh.
                # Default unanimated scale to 1.0 so bones keep their real size.
                sc = sample("scale", t)[0] if channels.get("scale") else 1.0
                # Degrees -> radians, with the same axis conversion as geometry.
                rx, ry, rz = (math.radians(rx), -math.radians(ry), -math.radians(rz))
                # Position offsets convert like points but relative (no Y offset).
                px, py, pz = (px, -py, -pz)
                rows.append((t, rx, ry, rz, px, py, pz, sc))
            per_node[idx] = rows
        result[name] = per_node
    return result


def emit_data(nodes, cuboids, tracks, lengths):
    lines = []
    w = lines.append
    w("package com.grays.familiar.client;")
    w("")
    w("import java.io.BufferedReader;")
    w("import java.io.InputStream;")
    w("import java.io.InputStreamReader;")
    w("import java.nio.charset.StandardCharsets;")
    w("")
    w("/** Generated from hollowhorn-deer.bbmodel by tools/gen_model_from_bbmodel.py. Do not hand-edit. */")
    w("public final class FamiliarModelData {")
    w("\tpublic static final float TEXTURE_SIZE = 128.0F;")
    w("\tprivate FamiliarModelData() {}")
    w("")
    for name, seconds in lengths.items():
        w("\tpublic static final float %s_LENGTH = %s;" % (name.upper(), f(seconds)))
    w("")
    w("\tpublic static final int PART_COUNT = %d;" % len(nodes))
    w("\tpublic static final String[] PART_NAMES = {")
    w("\t\t" + ", ".join('"%s"' % n["name"].replace('"', '') for n in nodes))
    w("\t};")
    w("\tpublic static final int[] PART_PARENT = {")
    w("\t\t" + ", ".join(str(n["parent"]) for n in nodes))
    w("\t};")
    w("\tpublic static final float[] PART_PIVOT = {")
    for n in nodes:
        w("\t\t" + ", ".join(f(v) for v in n["pivot"]) + ",")
    w("\t};")
    w("\tpublic static final float[] PART_ROT = {")
    for n in nodes:
        w("\t\t" + ", ".join(f(v) for v in n["rot"]) + ",")
    w("\t};")
    w("")
    w("\tpublic static final int CUBOID_COUNT = %d;" % len(cuboids))
    w("\tpublic static final int[] CUBOID_PART = {")
    w("\t\t" + ", ".join(str(c["node"]) for c in cuboids))
    w("\t};")
    w("\tpublic static final float[] CUBOID_BOX = {")
    for c in cuboids:
        w("\t\t" + ", ".join(f(v) for v in c["box"]) + ",")
    w("\t};")
    w("\tpublic static final float[] CUBOID_UV = {")
    for c in cuboids:
        w("\t\t" + ", ".join(f(v) for v in c["uv"]) + ",")
    w("\t};")
    w("")
    for name in tracks:
        const = name.upper().replace("-", "_")
        w("\t/** %s: node index -> rows of {time, rx, ry, rz, px, py, pz, scale}. */" % name)
        w("\tpublic static final float[][] %s = new float[%d][];" % (const, len(nodes)))
    w("")
    w("\tstatic {")
    w("\t\tloadAnimations();")
    w("\t}")
    w("")
    w("\tprivate static void loadAnimations() {")
    w("\t\tString path = \"/assets/familiar/models/entity/hollowhorn_deer.anim\";")
    w("\t\ttry (InputStream in = FamiliarModelData.class.getResourceAsStream(path);")
    w("\t\t\t\tBufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {")
    w("\t\t\tString line;")
    w("\t\t\twhile ((line = reader.readLine()) != null) {")
    w("\t\t\t\tif (line.isEmpty() || line.charAt(0) == '#') continue;")
    w("\t\t\t\tString[] parts = line.split(\",\");")
    w("\t\t\t\tfloat[][] clip = switch (parts[0]) {")
    w("\t\t\t\t\tcase \"WALK\" -> WALK;")
    w("\t\t\t\t\tcase \"ATTACK\" -> ATTACK;")
    w("\t\t\t\t\tcase \"SCREAM\" -> SCREAM;")
    w("\t\t\t\t\tcase \"DEATH\" -> DEATH;")
    w("\t\t\t\t\tdefault -> IDLE;")
    w("\t\t\t\t};")
    w("\t\t\t\tfloat[] values = new float[parts.length - 2];")
    w("\t\t\t\tfor (int i = 2; i < parts.length; i++) values[i - 2] = Float.parseFloat(parts[i]);")
    w("\t\t\t\tclip[Integer.parseInt(parts[1])] = values;")
    w("\t\t\t}")
    w("\t\t} catch (Exception e) {")
    w("\t\t\tthrow new RuntimeException(\"FAMILIAR: failed to load \" + path, e);")
    w("\t\t}")
    w("\t}")
    w("")
    w("\tpublic static int partIndex(String name) {")
    w("\t\tfor (int i = 0; i < PART_NAMES.length; i++) {")
    w("\t\t\tif (PART_NAMES[i].equals(name)) return i;")
    w("\t\t}")
    w("\t\treturn -1;")
    w("\t}")
    w("}")
    return "\n".join(lines) + "\n"


def emit_animations(tracks):
    """Compact CSV resource: CLIP,NODE_INDEX,time,rx,ry,rz,px,py,pz,scale,..."""
    lines = ["# Generated from hollowhorn-deer.bbmodel by tools/gen_model_from_bbmodel.py."]
    for name, per_node in tracks.items():
        const = name.upper().replace("-", "_")
        for idx, rows in sorted(per_node.items()):
            flat = [const, str(idx)]
            for row in rows:
                flat.extend("%.4f" % v for v in row)
            lines.append(",".join(flat))
    return "\n".join(lines) + "\n"


MODEL_JAVA = r'''package com.grays.familiar.client;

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
'''


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_MODEL
    model = load(path)

    os.makedirs(os.path.dirname(TEXTURE_OUT), exist_ok=True)
    source = model["textures"][0]["source"]
    raw = base64.b64decode(source.split(",", 1)[1])
    with open(TEXTURE_OUT, "wb") as fh:
        fh.write(raw)

    nodes, cuboids, group_index = build_nodes(model)
    tracks = build_tracks(model, group_index, nodes)
    lengths = {anim["name"]: float(anim.get("length", 1.0)) for anim in model.get("animations", [])}
    for name in ("idle", "walk", "attack", "scream", "death"):
        if name not in tracks:
            raise SystemExit("missing required animation: " + name)

    # Guard against the invisible-model bug: any non-positive scale collapses the
    # mesh to a sliver. Unanimated bones must be exactly 1.0.
    zero_scales = 0
    for per_node in tracks.values():
        for rows in per_node.values():
            for row in rows:
                if row[7] <= 0.0:
                    zero_scales += 1
    if zero_scales:
        raise SystemExit("generator produced %d non-positive bone scales; refusing to write" % zero_scales)

    os.makedirs(os.path.dirname(ANIM_OUT), exist_ok=True)
    with open(ANIM_OUT, "w", encoding="utf-8", newline="") as fh:
        fh.write(emit_animations(tracks))
    with open(DATA_OUT, "w", encoding="utf-8", newline="") as fh:
        fh.write(emit_data(nodes, cuboids, tracks, lengths))
    with open(MODEL_OUT, "w", encoding="utf-8", newline="") as fh:
        fh.write(MODEL_JAVA)

    print("parts=%d cuboids=%d animations=%s" % (len(nodes), len(cuboids), sorted(tracks)))
    print("wrote", TEXTURE_OUT)
    print("wrote", ANIM_OUT)
    print("wrote", DATA_OUT)
    print("wrote", MODEL_OUT)


if __name__ == "__main__":
    main()
