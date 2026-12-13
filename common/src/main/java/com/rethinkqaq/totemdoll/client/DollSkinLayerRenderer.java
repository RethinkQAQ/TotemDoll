/*
 * Totem Doll
 * Copyright (C) 2026 Rethink_QAQ
 *
 * This file is part of Totem Doll.
 *
 * Totem Doll is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 */

package com.rethinkqaq.totemdoll.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.rethinkqaq.totemdoll.config.TotemDollConfigRuntime;
import com.rethinkqaq.totemdoll.doll.DollStyle;
import com.rethinkqaq.totemdoll.doll.bone.DollBone;
import com.rethinkqaq.totemdoll.doll.bone.DollBoneModel;
import com.rethinkqaq.totemdoll.doll.bone.DollCube;
import com.rethinkqaq.totemdoll.doll.bone.DollFace;
import com.rethinkqaq.totemdoll.utils.DollFaceUtil;
import com.rethinkqaq.totemdoll.utils.DollMinecraftResourceUtil;
import com.rethinkqaq.totemdoll.utils.DollResourceId;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.core.Direction;
import net.minecraft.server.packs.resources.Resource;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Independently implemented, cached renderer for standard Minecraft outer skin pixels. */
public final class DollSkinLayerRenderer {
    /** Semi-transparent skin pixels stay on the original continuous outer layer. */
    private static final int VOXEL_ALPHA_THRESHOLD = 250;
    /** Keeps side-wall samples away from neighboring transparent texels. */
    private static final float UV_PIXEL_INSET = 0.08F;
    private static final Map<CacheKey, SkinLayerPlan> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> SUPPORTED_BONES = Set.of(
            "head", "body", "left_arm", "right_arm", "left_leg", "right_leg"
    );

    public static boolean allows3dLayer(ItemDisplayContext context, Entity owner) {
        return allows3dLayer(context, owner == null ? null : owner.position());
    }

    public static boolean allows3dLayer(ItemDisplayContext context, Vec3 ownerPosition) {
        if (keeps3dLayer(context) || ownerPosition == null) return true;
        float distance = TotemDollConfigRuntime.skinLayer3dDistance();
        //? >= 26.2 {
        /*return ownerPosition.distanceToSqr(Minecraft.getInstance().gameRenderer.mainCamera().position())
                <= distance * distance;
        *///?} else if >= 1.21.11 {
        /*return ownerPosition.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().position())
                <= distance * distance;
        *///?} else {
        return ownerPosition.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())
                <= distance * distance;
        //?}
    }

    /**
     * Legacy item renderers do not pass their non-living owner to ItemRenderer.
     * Their pose is already camera-relative, so its translation is the only
     * available world-distance source for dropped items and item frames.
     */
    public static boolean allows3dLayer(ItemDisplayContext context, PoseStack poseStack) {
        if (keeps3dLayer(context)) return true;
        float distance = TotemDollConfigRuntime.skinLayer3dDistance();
        var pose = poseStack.last().pose();
        float x = pose.m30();
        float y = pose.m31();
        float z = pose.m32();
        return x * x + y * y + z * z <= distance * distance;
    }

    private static boolean keeps3dLayer(ItemDisplayContext context) {
        return context == ItemDisplayContext.GUI
                || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
    }

    public static SkinLayerPlan resolve(DollStyle style, DollBoneModel model, DollResourceId texture) {
        return resolve(style, model, texture, true);
    }

    public static SkinLayerPlan resolve(DollStyle style, DollBoneModel model, DollResourceId texture,
                                        boolean allow3dLayer) {
        return resolve(style, model, texture, "base", allow3dLayer);
    }

    public static SkinLayerPlan resolve(DollStyle style, DollBoneModel model, DollResourceId texture,
                                        String skinSlot, boolean allow3dLayer) {
        if (!allow3dLayer || !TotemDollConfigRuntime.skinLayer3dEnabled() || model == null || texture == null) {
            return null;
        }
        CacheKey key = new CacheKey(style.id(), texture, TotemDollConfigRuntime.skinLayer3dThickness());
        return CACHE.computeIfAbsent(key, ignored -> build(model, texture, skinSlot));
    }

    public static void clear() { CACHE.clear(); }

    public static void render(SkinLayerPlan plan, String boneName, PoseStack stack,
                              VertexConsumer consumer, int light, int overlay, boolean previewLighting) {
        if (plan == null) return;
        List<PixelQuad> quads = plan.quads.get(boneName);
        if (quads == null) return;
        for (PixelQuad quad : quads) renderQuad(quad, stack.last(), consumer, light, overlay, previewLighting);
    }

    public static boolean isOverlayCube(SkinLayerPlan plan, String boneName, DollCube cube) {
        return plan != null && plan.overlayCubes.getOrDefault(boneName, Set.of()).contains(cube);
    }

    private static SkinLayerPlan build(DollBoneModel model, DollResourceId texture, String skinSlot) {
        NativeImage image = load(texture);
        if (image == null || image.getWidth() != 64 || image.getHeight() != 64) {
            if (image != null) image.close();
            return SkinLayerPlan.EMPTY;
        }
        Map<String, List<PixelQuad>> quads = new HashMap<>();
        Map<String, Set<DollCube>> overlayCubes = new HashMap<>();
        List<DollBone> bones = new ArrayList<>();
        for (DollBone root : model.roots()) collect(root, bones);
        Map<String, List<BoneCube>> partCubes = new HashMap<>();

        for (DollBone bone : bones) {
            String part = canonicalPart(bone.name());
            if (part == null) continue;
            for (DollCube cube : bone.cubes()) {
                if (cube.faces().values().stream().anyMatch(face -> face.textureSlot().equals(skinSlot))) {
                    partCubes.computeIfAbsent(part, ignored -> new ArrayList<>()).add(new BoneCube(bone, cube));
                }
            }
        }

        int matchedParts = 0;
        for (Map.Entry<String, List<BoneCube>> entry : partCubes.entrySet()) {
            BoneCube base = entry.getValue().stream()
                    .min(java.util.Comparator.comparingDouble(BoneCube::volume)).orElse(null);
            BoneCube outer = entry.getValue().stream()
                    .max(java.util.Comparator.comparingDouble(BoneCube::volume)).orElse(null);
            if (base == null || outer == null || base == outer) continue;
            matchedParts++;
            List<PixelQuad> partQuads = buildPart(image, base.bone(), outer.bone(), outer.cube(), skinSlot);
            if (!partQuads.isEmpty()) {
                quads.put(base.bone().name(), List.copyOf(partQuads));
            }
        }
        image.close();
        if (matchedParts < SUPPORTED_BONES.size()) return SkinLayerPlan.EMPTY;
        return new SkinLayerPlan(quads, overlayCubes);
    }

    /** Builds exposed shell edges from one shared six-face surface grid. */
    private static List<PixelQuad> buildPart(NativeImage image, DollBone renderBone, DollBone outerBone,
                                             DollCube outer, String skinSlot) {
        float thickness = TotemDollConfigRuntime.skinLayer3dThickness();
        List<SurfaceCell> cells = new ArrayList<>();
        for (Map.Entry<String, DollFace> entry : outer.faces().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            Direction direction = Direction.byName(entry.getKey());
            if (direction == null) continue;
            DollFace face = entry.getValue();
            if (!face.textureSlot().equals(skinSlot)) continue;
            float[][] outerCorners = faceCorners(direction, outerBone, outer, renderBone);
            int minU = (int) Math.floor(Math.min(face.u1(), face.u2()) * 4F);
            int maxU = (int) Math.ceil(Math.max(face.u1(), face.u2()) * 4F);
            int minV = (int) Math.floor(Math.min(face.v1(), face.v2()) * 4F);
            int maxV = (int) Math.ceil(Math.max(face.v1(), face.v2()) * 4F);
            for (int textureV = minV; textureV < maxV; textureV++) {
                for (int textureU = minU; textureU < maxU; textureU++) {
                    int alpha = alphaAt(image, textureU, textureV);
                    if (alpha <= 0) continue;
                    GridCell cell = GridCell.fromTexturePixel(face, textureU, textureV);
                    float[][] front = cell.points(outerCorners);
                    float[][] inner = offset(front, direction, -thickness);
                    cells.add(new SurfaceCell(direction, front, inner, cell.uvs(face), alpha >= VOXEL_ALPHA_THRESHOLD));
                }
            }
        }
        // A translucent pixel is present in the texture, but it must not fully
        // occlude a neighboring solid pixel. Only solid-solid edges are internal.
        Map<EdgeKey, Integer> solidEdgeCounts = new HashMap<>();
        for (SurfaceCell cell : cells) {
            if (!cell.solid) continue;
            for (int edge = 0; edge < 4; edge++) {
                EdgeSegment segment = cell.edge(edge);
                solidEdgeCounts.merge(EdgeKey.of(segment.frontA, segment.frontB), 1, Integer::sum);
            }
        }

        List<PixelQuad> walls = new ArrayList<>();
        for (SurfaceCell cell : cells) {
            if (!cell.solid) continue;
            for (int edge = 0; edge < 4; edge++) {
                EdgeSegment segment = cell.edge(edge);
                if (solidEdgeCounts.getOrDefault(EdgeKey.of(segment.frontA, segment.frontB), 0) == 1) {
                    walls.add(segment.toQuad(cell.front));
                }
            }
        }
        return removeWallOverlaps(mergeWalls(walls));
    }

    /** Remove only the covered portions of coplanar walls within this part. */
    private static List<PixelQuad> removeWallOverlaps(List<PixelQuad> walls) {
        List<PixelQuad> accepted = new ArrayList<>();
        for (PixelQuad wall : walls) {
            List<PixelQuad> fragments = new ArrayList<>();
            fragments.add(wall);
            for (PixelQuad existing : accepted) {
                if (fragments.isEmpty()) break;
                List<PixelQuad> next = new ArrayList<>();
                for (PixelQuad fragment : fragments) subtractOverlap(fragment, existing, next);
                fragments = next;
            }
            accepted.addAll(fragments);
        }
        return accepted;
    }

    private static void subtractOverlap(PixelQuad wall, PixelQuad other, List<PixelQuad> result) {
        float[] origin = wall.points[0];
        float[] along = subtract(wall.points[1], origin);
        float[] inward = subtract(wall.points[3], origin);
        float alongSquared = dot(along, along), inwardSquared = dot(inward, inward);
        float normalDot = wall.normalX * other.normalX + wall.normalY * other.normalY + wall.normalZ * other.normalZ;
        float[] delta = subtract(other.points[0], origin);
        if (alongSquared < 1.0e-12F || inwardSquared < 1.0e-12F
                || Math.abs(normalDot) < 0.99999F
                || Math.abs(delta[0] * wall.normalX + delta[1] * wall.normalY + delta[2] * wall.normalZ) > 0.00001F) {
            result.add(wall);
            return;
        }
        float minS = Float.POSITIVE_INFINITY, maxS = Float.NEGATIVE_INFINITY;
        float minT = Float.POSITIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
        for (float[] point : other.points) {
            float[] relative = subtract(point, origin);
            float s = dot(relative, along) / alongSquared;
            float t = dot(relative, inward) / inwardSquared;
            minS = Math.min(minS, s); maxS = Math.max(maxS, s);
            minT = Math.min(minT, t); maxT = Math.max(maxT, t);
        }
        minS = Math.max(0F, minS); maxS = Math.min(1F, maxS);
        minT = Math.max(0F, minT); maxT = Math.min(1F, maxT);
        if (maxS - minS <= 0.00001F || maxT - minT <= 0.00001F) {
            result.add(wall);
            return;
        }
        addWallFragment(result, wall, 0F, 0F, minS, 1F);
        addWallFragment(result, wall, maxS, 0F, 1F, 1F);
        addWallFragment(result, wall, minS, 0F, maxS, minT);
        addWallFragment(result, wall, minS, maxT, maxS, 1F);
    }

    private static void addWallFragment(List<PixelQuad> result, PixelQuad wall,
                                        float s0, float t0, float s1, float t1) {
        if (s1 - s0 <= 0.00001F || t1 - t0 <= 0.00001F) return;
        float[][] coordinates = {{s0, t0}, {s1, t0}, {s1, t1}, {s0, t1}};
        float[][] points = new float[4][3];
        float[] uvs = new float[8];
        for (int i = 0; i < 4; i++) {
            float s = coordinates[i][0], t = coordinates[i][1];
            for (int axis = 0; axis < 3; axis++) {
                points[i][axis] = wall.points[0][axis]
                        + s * (wall.points[1][axis] - wall.points[0][axis])
                        + t * (wall.points[3][axis] - wall.points[0][axis]);
            }
            for (int axis = 0; axis < 2; axis++) {
                uvs[i * 2 + axis] = wall.uvs[axis]
                        + s * (wall.uvs[2 + axis] - wall.uvs[axis])
                        + t * (wall.uvs[6 + axis] - wall.uvs[axis]);
            }
        }
        result.add(new PixelQuad(points, uvs, wall.normalX, wall.normalY, wall.normalZ, wall.alpha));
    }

    private static void renderQuad(PixelQuad quad, Pose pose, VertexConsumer consumer, int light, int overlay,
                                   boolean previewLighting) {
        float normalX = quad.normalX;
        float normalY = quad.normalY;
        float normalZ = quad.normalZ;
        // Keep the generated skin shell in the same preview-lighting space as
        // the base model. Otherwise its exposed side walls retain world-facing
        // normals and become dark seams in the PIP preview.
        //? >= 1.21.5 {
        /*if (previewLighting) {
            normalX = 0.0F;
            normalY = 1.0F;
            normalZ = 0.0F;
        }
        *///?}
        for (int vertex = 0; vertex < 4; vertex++) {
            float[] point = quad.points[vertex];
            consumer.addVertex(pose, point[0] / 16F, point[1] / 16F, point[2] / 16F)
                    // The texture already supplies per-pixel transparency. Applying the same
                    // alpha as a vertex colour would square it and create a visible pixel grid.
                    .setColor(255, 255, 255, 255)
                    .setUv(quad.uvs[vertex * 2] / 16F, quad.uvs[vertex * 2 + 1] / 16F)
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, normalX, normalY, normalZ);
        }
    }

    private static float[][] faceCorners(Direction direction, DollBone outerBone, DollCube outer, DollBone renderBone) {
        float minX = outer.x() - outerBone.pivotX() + outerBone.pivotX() - renderBone.pivotX();
        float minY = outer.y() - outerBone.pivotY() + outerBone.pivotY() - renderBone.pivotY();
        float minZ = outer.z() - outerBone.pivotZ() + outerBone.pivotZ() - renderBone.pivotZ();
        float maxX = minX + outer.width(), maxY = minY + outer.height(), maxZ = minZ + outer.depth();
        float[] shape = new float[6];
        shape[Direction.WEST.get3DDataValue()] = minX; shape[Direction.DOWN.get3DDataValue()] = minY; shape[Direction.NORTH.get3DDataValue()] = minZ;
        shape[Direction.EAST.get3DDataValue()] = maxX; shape[Direction.UP.get3DDataValue()] = maxY; shape[Direction.SOUTH.get3DDataValue()] = maxZ;
        FaceInfo info = FaceInfo.fromFacing(direction);
        float[][] points = new float[4][];
        for (int vertex = 0; vertex < 4; vertex++) {
            FaceInfo.VertexInfo value = info.getVertexInfo(vertex);
            points[vertex] = new float[]{DollFaceUtil.x(value, shape, minX, minY, minZ, maxX, maxY, maxZ),
                    DollFaceUtil.y(value, shape, minX, minY, minZ, maxX, maxY, maxZ),
                    DollFaceUtil.z(value, shape, minX, minY, minZ, maxX, maxY, maxZ)};
        }
        return points;
    }

    private static float[][] offset(float[][] points, Direction direction, float distance) {
        float[][] result = new float[4][];
        for (int index = 0; index < 4; index++) result[index] = new float[]{points[index][0] + direction.getStepX() * distance,
                points[index][1] + direction.getStepY() * distance, points[index][2] + direction.getStepZ() * distance};
        return result;
    }

    private static float[] normal(float[][] points) {
        float[] first = subtract(points[1], points[0]), second = subtract(points[2], points[0]);
        float x = first[1] * second[2] - first[2] * second[1], y = first[2] * second[0] - first[0] * second[2], z = first[0] * second[1] - first[1] * second[0];
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return length == 0 ? new float[]{0, 1, 0} : new float[]{x / length, y / length, z / length};
    }

    private static float[] subtract(float[] left, float[] right) { return new float[]{left[0] - right[0], left[1] - right[1], left[2] - right[2]}; }
    private static float[] midpoint(float[] left, float[] right) { return new float[]{(left[0] + right[0]) / 2F, (left[1] + right[1]) / 2F, (left[2] + right[2]) / 2F}; }
    private static float[] center(float[][] points) { return new float[]{(points[0][0] + points[1][0] + points[2][0] + points[3][0]) / 4F, (points[0][1] + points[1][1] + points[2][1] + points[3][1]) / 4F, (points[0][2] + points[1][2] + points[2][2] + points[3][2]) / 4F}; }
    private static float dot(float[] left, float[] right) { return left[0] * right[0] + left[1] * right[1] + left[2] * right[2]; }

    private static List<PixelQuad> mergeWalls(List<PixelQuad> input) {
        List<PixelQuad> result = new ArrayList<>(input);
        boolean changed;
        do {
            changed = false;
            outer:
            for (int first = 0; first < result.size(); first++) {
                for (int second = first + 1; second < result.size(); second++) {
                    PixelQuad merged = mergeWalls(result.get(first), result.get(second));
                    if (merged == null) continue;
                    result.set(first, merged);
                    result.remove(second);
                    changed = true;
                    break outer;
                }
            }
        } while (changed);
        return result;
    }

    /** Merges two collinear wall segments while retaining the UVs at their endpoints. */
    private static PixelQuad mergeWalls(PixelQuad first, PixelQuad second) {
        if (!sameNormal(first, second)) return null;
        float[][] a = first.points;
        float[][] b = second.points;
        if (samePoint(a[1], b[0]) && samePoint(a[2], b[3])) {
            return mergedWall(a[0], b[1], b[2], a[3], uvAt(first.uvs, 0), uvAt(second.uvs, 1), first.normalX, first.normalY, first.normalZ);
        }
        if (samePoint(b[1], a[0]) && samePoint(b[2], a[3])) {
            return mergedWall(b[0], a[1], a[2], b[3], uvAt(second.uvs, 0), uvAt(first.uvs, 1), first.normalX, first.normalY, first.normalZ);
        }
        return null;
    }

    private static PixelQuad mergedWall(float[] frontA, float[] frontB, float[] innerB, float[] innerA,
                                        float[] uvA, float[] uvB, float normalX, float normalY, float normalZ) {
        float[][] points = new float[][]{frontA, frontB, innerB, innerA};
        float[] uvs = new float[]{uvA[0], uvA[1], uvB[0], uvB[1], uvB[0], uvB[1], uvA[0], uvA[1]};
        return new PixelQuad(points, uvs, normalX, normalY, normalZ, 255);
    }

    private static boolean sameNormal(PixelQuad first, PixelQuad second) {
        return Math.abs(first.normalX - second.normalX) < 0.0001F
                && Math.abs(first.normalY - second.normalY) < 0.0001F
                && Math.abs(first.normalZ - second.normalZ) < 0.0001F;
    }

    private static boolean samePoint(float[] first, float[] second) {
        return Math.abs(first[0] - second[0]) < 0.0001F
                && Math.abs(first[1] - second[1]) < 0.0001F
                && Math.abs(first[2] - second[2]) < 0.0001F;
    }

    private static float[] uvAt(float[] uvs, int vertex) {
        int index = vertex * 2;
        return new float[]{uvs[index], uvs[index + 1]};
    }

    private static NativeImage load(DollResourceId texture) {
        var id = DollMinecraftResourceUtil.nativeId(texture);
        try {
            Resource resource = Minecraft.getInstance().getResourceManager().getResource(id).orElse(null);
            if (resource == null) return null;
            try (InputStream input = resource.open()) {
                return NativeImage.read(input);
            }
        } catch (Exception exception) {
            return null;
        }
    }

    private static int alphaAt(NativeImage image, int x, int y) {
        //? >= 1.21.3 {
        /*return image.getPixel(x, y) >>> 24;
        *///?} else {
        return image.getPixelRGBA(x, y) >>> 24;
        //?}
    }

    private static void collect(DollBone bone, List<DollBone> result) {
        result.add(bone);
        for (DollBone child : bone.children()) collect(child, result);
    }

    private static String canonicalPart(String name) {
        String normalized = name.toLowerCase(java.util.Locale.ROOT);
        for (String part : SUPPORTED_BONES) {
            if (normalized.equals(part) || normalized.startsWith(part + "__")) return part;
        }
        return null;
    }

    private record CacheKey(DollResourceId style, DollResourceId texture, float thickness) {}
    private record BoneCube(DollBone bone, DollCube cube) {
        private double volume() { return cube.width() * cube.height() * cube.depth(); }
    }
    private record SurfaceCell(Direction direction, float[][] front, float[][] inner, float[] uvs, boolean solid) {
        private EdgeSegment edge(int index) {
            int first = switch (index) {
                case 0 -> 0;
                case 1 -> 3;
                case 2 -> 0;
                default -> 1;
            };
            int second = switch (index) {
                case 0 -> 1;
                case 1 -> 2;
                case 2 -> 3;
                default -> 2;
            };
            float[] cellCenter = new float[]{
                    (uvs[0] + uvs[2] + uvs[4] + uvs[6]) / 4F,
                    (uvs[1] + uvs[3] + uvs[5] + uvs[7]) / 4F
            };
            return new EdgeSegment(front[first], front[second], inner[first], inner[second],
                    insetUv(uvAt(uvs, first), cellCenter), insetUv(uvAt(uvs, second), cellCenter));
        }

        private static float[] insetUv(float[] uv, float[] center) {
            float deltaU = center[0] - uv[0];
            float deltaV = center[1] - uv[1];
            float length = (float) Math.sqrt(deltaU * deltaU + deltaV * deltaV);
            if (length == 0F) return uv;
            float scale = Math.min(1F, UV_PIXEL_INSET / length);
            return new float[]{uv[0] + deltaU * scale, uv[1] + deltaV * scale};
        }

        private static float[] uvAt(float[] uvs, int vertex) {
            return new float[]{uvs[vertex * 2], uvs[vertex * 2 + 1]};
        }
    }
    private record EdgeSegment(float[] frontA, float[] frontB, float[] innerA, float[] innerB,
                               float[] uvA, float[] uvB) {
        private PixelQuad toQuad(float[][] cellFront) {
            float[][] points = new float[][]{frontA, frontB, innerB, innerA};
            float[] normal = normal(points);
            float[] center = center(cellFront);
            if (dot(normal, subtract(midpoint(frontA, frontB), center)) < 0) {
                points = new float[][]{frontB, frontA, innerA, innerB};
                normal = normal(points);
                return new PixelQuad(points,
                        new float[]{uvB[0], uvB[1], uvA[0], uvA[1], uvA[0], uvA[1], uvB[0], uvB[1]},
                        normal[0], normal[1], normal[2], 255);
            }
            return new PixelQuad(points,
                    new float[]{uvA[0], uvA[1], uvB[0], uvB[1], uvB[0], uvB[1], uvA[0], uvA[1]},
                    normal[0], normal[1], normal[2], 255);
        }
    }
    private record PointKey(int x, int y, int z) implements Comparable<PointKey> {
        private static PointKey of(float[] point) {
            return new PointKey(Math.round(point[0] * 10000F), Math.round(point[1] * 10000F), Math.round(point[2] * 10000F));
        }

        @Override
        public int compareTo(PointKey other) {
            int xResult = Integer.compare(x, other.x);
            if (xResult != 0) return xResult;
            int yResult = Integer.compare(y, other.y);
            return yResult != 0 ? yResult : Integer.compare(z, other.z);
        }
    }
    private record EdgeKey(PointKey first, PointKey second) {
        private static EdgeKey of(float[] first, float[] second) {
            PointKey firstKey = PointKey.of(first);
            PointKey secondKey = PointKey.of(second);
            return firstKey.compareTo(secondKey) <= 0
                    ? new EdgeKey(firstKey, secondKey) : new EdgeKey(secondKey, firstKey);
        }
    }
    public record SkinLayerPlan(Map<String, List<PixelQuad>> quads,
                                Map<String, Set<DollCube>> overlayCubes) {
        private static final SkinLayerPlan EMPTY = new SkinLayerPlan(Map.of(), Map.of());
    }
    private record PixelQuad(float[][] points, float[] uvs, float normalX, float normalY, float normalZ, int alpha) {}

    /** Face-local rectangle in FaceInfo vertex order (0, 1, 2, 3). */
    private record GridCell(float s0, float t0, float s1, float t1) {
        private static GridCell fromTexturePixel(DollFace face, int textureU, int textureV) {
            float u0 = (textureU / 4F - face.u1()) / (face.u2() - face.u1());
            float u1 = ((textureU + 1) / 4F - face.u1()) / (face.u2() - face.u1());
            float v0 = (textureV / 4F - face.v1()) / (face.v2() - face.v1());
            float v1 = ((textureV + 1) / 4F - face.v1()) / (face.v2() - face.v1());
            return switch (Math.floorMod(face.rotation(), 360)) {
                case 90 -> new GridCell(1F - v1, u0, 1F - v0, u1);
                case 180 -> new GridCell(1F - u1, 1F - v1, 1F - u0, 1F - v0);
                case 270 -> new GridCell(v0, 1F - u1, v1, 1F - u0);
                default -> new GridCell(u0, v0, u1, v1);
            };
        }

        private float[] uvs(DollFace face) {
            return new float[]{uv(face, s0, t0, 0), uv(face, s0, t0, 1), uv(face, s0, t1, 0), uv(face, s0, t1, 1),
                    uv(face, s1, t1, 0), uv(face, s1, t1, 1), uv(face, s1, t0, 0), uv(face, s1, t0, 1)};
        }

        private float[][] points(float[][] corners) {
            return new float[][]{point(corners, s0, t0), point(corners, s0, t1), point(corners, s1, t1), point(corners, s1, t0)};
        }

        private static float[] point(float[][] corners, float s, float t) {
            return new float[]{component(corners, s, t, 0), component(corners, s, t, 1), component(corners, s, t, 2)};
        }

        private static float component(float[][] corners, float s, float t, int axis) {
            return corners[0][axis] * (1F - s) * (1F - t) + corners[1][axis] * (1F - s) * t
                    + corners[2][axis] * s * t + corners[3][axis] * s * (1F - t);
        }

        private static float uv(DollFace face, float s, float t, int component) {
            float[] a = vertexUv(face, 0), b = vertexUv(face, 1), c = vertexUv(face, 2), d = vertexUv(face, 3);
            return a[component] * (1F - s) * (1F - t) + b[component] * (1F - s) * t
                    + c[component] * s * t + d[component] * s * (1F - t);
        }

        private static float[] vertexUv(DollFace face, int vertex) {
            return switch (Math.floorMod(vertex + Math.floorMod(face.rotation(), 360) / 90, 4)) {
                case 0 -> new float[]{face.u1(), face.v1()};
                case 1 -> new float[]{face.u1(), face.v2()};
                case 2 -> new float[]{face.u2(), face.v2()};
                default -> new float[]{face.u2(), face.v1()};
            };
        }
    }

    private record FaceSpec(Direction direction, int u, int v, int width, int height) {}
    private static final class LayerSpec {
        private final int width;
        private final int height;
        private final int depth;
        private final List<FaceSpec> faces;

        private LayerSpec(int width, int height, int depth, int u, int v) {
            this.width = width;
            this.height = height;
            this.depth = depth;
            this.faces = List.of(
                    new FaceSpec(Direction.DOWN, u + width, v, depth, width),
                    new FaceSpec(Direction.UP, u + width + depth, v, depth, width),
                    new FaceSpec(Direction.NORTH, u + depth, v + depth, width, height),
                    new FaceSpec(Direction.SOUTH, u + width + depth + depth, v + depth, width, height),
                    new FaceSpec(Direction.WEST, u, v + depth, depth, height),
                    new FaceSpec(Direction.EAST, u + width + depth, v + depth, depth, height)
            );
        }

        private static LayerSpec forPart(String part, DollCube base) {
            return switch (part) {
                case "head" -> new LayerSpec(8, 8, 8, 32, 0);
                case "body" -> new LayerSpec(8, 12, 4, 16, 32);
                case "right_arm" -> new LayerSpec(base.width() / base.height() < 0.28F ? 3 : 4, 12, 4, 40, 32);
                case "left_arm" -> new LayerSpec(base.width() / base.height() < 0.28F ? 3 : 4, 12, 4, 48, 48);
                case "right_leg" -> new LayerSpec(4, 12, 4, 0, 32);
                case "left_leg" -> new LayerSpec(4, 12, 4, 0, 48);
                default -> null;
            };
        }
    }

    private DollSkinLayerRenderer() {}
}
