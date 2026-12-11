package com.secretfire.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.secretfire.SecretFireMod;
import net.minecraft.util.Mth;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java Blockbench (.bbmodel) loader for entity rigs with per-face UVs, cube rotations,
 * hierarchical bone origins, and keyframe animations (bekleme, yuruyus, kilic_saldirisi).
 */
public final class BbModelAsset {
    public record FaceUv(float u1, float v1, float u2, float v2, boolean present) {
        public static final FaceUv MISSING = new FaceUv(0.0f, 0.0f, 0.0f, 0.0f, false);
    }

    /**
     * Face indices in fixed order: 0=NORTH(-Z), 1=SOUTH(+Z), 2=EAST(+X), 3=WEST(-X), 4=UP(+Y), 5=DOWN(-Y).
     */
    public record CubeDef(
            String name,
            float fx, float fy, float fz,
            float tx, float ty, float tz,
            float ox, float oy, float oz,
            float rx, float ry, float rz,
            float inflate,
            FaceUv[] faces,
            boolean emissive
    ) {
        public boolean hasRotation() {
            return Math.abs(rx) > 1e-4f || Math.abs(ry) > 1e-4f || Math.abs(rz) > 1e-4f;
        }
    }

    public record BoneNode(
            String uuid,
            String name,
            float ox, float oy, float oz,
            float rx, float ry, float rz,
            List<CubeDef> cubes,
            List<BoneNode> children
    ) {
    }

    public record Keyframe(float timeSec, float x, float y, float z, boolean smooth) {
    }

    public record BoneTrack(
            List<Keyframe> rotation,
            List<Keyframe> position,
            List<Keyframe> scale
    ) {
    }

    public record AnimClip(
            String name,
            float lengthSec,
            boolean loop,
            Map<String, BoneTrack> tracksByUuid,
            Map<String, BoneTrack> tracksByName
    ) {
        public BoneTrack trackFor(BoneNode bone) {
            BoneTrack t = tracksByUuid.get(bone.uuid());
            return t != null ? t : tracksByName.get(bone.name());
        }
    }

    private final List<BoneNode> rootBones;
    private final Map<String, AnimClip> animations;

    private BbModelAsset(List<BoneNode> rootBones, Map<String, AnimClip> animations) {
        this.rootBones = rootBones;
        this.animations = animations;
    }

    public List<BoneNode> rootBones() {
        return rootBones;
    }

    public AnimClip animation(String name) {
        return animations.get(name);
    }

    public static BbModelAsset loadFromClasspath(String resourcePath) {
        try (InputStream is = BbModelAsset.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalStateException("Missing Blockbench asset: " + resourcePath);
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();

            float texW = 256.0f;
            float texH = 256.0f;
            if (root.has("resolution") && root.get("resolution").isJsonObject()) {
                JsonObject res = root.getAsJsonObject("resolution");
                texW = Math.max(1.0f, getFloat(res, "width", 256.0f));
                texH = Math.max(1.0f, getFloat(res, "height", 256.0f));
            }

            Map<String, CubeDef> elementsByUuid = new HashMap<>();
            if (root.has("elements") && root.get("elements").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("elements")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("visibility") && !obj.get("visibility").getAsBoolean()) {
                        continue;
                    }
                    String uuid = getString(obj, "uuid", "");
                    if (uuid.isEmpty()) continue;

                    String name = getString(obj, "name", "cube");
                    float[] from = getVec3(obj, "from", 0.0f);
                    float[] to = getVec3(obj, "to", 0.0f);
                    float[] origin = getVec3(obj, "origin", 0.0f);
                    float[] rotation = getVec3(obj, "rotation", 0.0f);
                    float inflate = getFloat(obj, "inflate", 0.0f);

                    FaceUv[] faces = new FaceUv[6];
                    for (int i = 0; i < 6; i++) faces[i] = FaceUv.MISSING;
                    if (obj.has("faces") && obj.get("faces").isJsonObject()) {
                        JsonObject facesObj = obj.getAsJsonObject("faces");
                        faces[0] = parseFace(facesObj, "north", texW, texH);
                        faces[1] = parseFace(facesObj, "south", texW, texH);
                        faces[2] = parseFace(facesObj, "east", texW, texH);
                        faces[3] = parseFace(facesObj, "west", texW, texH);
                        faces[4] = parseFace(facesObj, "up", texW, texH);
                        faces[5] = parseFace(facesObj, "down", texW, texH);
                    }

                    boolean emissive = isEmissiveName(name);
                    elementsByUuid.put(uuid, new CubeDef(
                            name,
                            from[0], from[1], from[2],
                            to[0], to[1], to[2],
                            origin[0], origin[1], origin[2],
                            rotation[0], rotation[1], rotation[2],
                            inflate,
                            faces,
                            emissive
                    ));
                }
            }

            List<BoneNode> roots = new ArrayList<>();
            if (root.has("outliner") && root.get("outliner").isJsonArray()) {
                parseOutlinerNodes(root.getAsJsonArray("outliner"), elementsByUuid, roots);
            }

            Map<String, AnimClip> anims = new HashMap<>();
            if (root.has("animations") && root.get("animations").isJsonArray()) {
                for (JsonElement animEl : root.getAsJsonArray("animations")) {
                    if (!animEl.isJsonObject()) continue;
                    AnimClip clip = parseAnimation(animEl.getAsJsonObject());
                    anims.put(clip.name(), clip);
                }
            }

            return new BbModelAsset(List.copyOf(roots), Map.copyOf(anims));
        } catch (Exception e) {
            SecretFireMod.LOGGER.error("Failed to load Blockbench model {}", resourcePath, e);
            return new BbModelAsset(List.of(), Map.of());
        }
    }

    private static void parseOutlinerNodes(
            JsonArray arr,
            Map<String, CubeDef> elementsByUuid,
            List<BoneNode> outBones
    ) {
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("visibility") && !obj.get("visibility").getAsBoolean()) {
                continue;
            }
            String uuid = getString(obj, "uuid", "");
            String name = getString(obj, "name", "bone");
            float[] origin = getVec3(obj, "origin", 0.0f);
            float[] rot = getVec3(obj, "rotation", 0.0f);

            List<CubeDef> cubes = new ArrayList<>();
            List<BoneNode> children = new ArrayList<>();
            if (obj.has("children") && obj.get("children").isJsonArray()) {
                JsonArray ch = obj.getAsJsonArray("children");
                for (JsonElement childEl : ch) {
                    if (childEl.isJsonPrimitive() && childEl.getAsJsonPrimitive().isString()) {
                        CubeDef cube = elementsByUuid.get(childEl.getAsString());
                        if (cube != null) {
                            cubes.add(cube);
                        }
                    } else if (childEl.isJsonObject()) {
                        JsonArray single = new JsonArray();
                        single.add(childEl);
                        parseOutlinerNodes(single, elementsByUuid, children);
                    }
                }
            }
            outBones.add(new BoneNode(
                    uuid,
                    name,
                    origin[0], origin[1], origin[2],
                    rot[0], rot[1], rot[2],
                    List.copyOf(cubes),
                    List.copyOf(children)
            ));
        }
    }

    private static AnimClip parseAnimation(JsonObject obj) {
        String name = getString(obj, "name", "idle");
        float length = Math.max(0.05f, getFloat(obj, "length", 1.0f));
        boolean loop = "loop".equalsIgnoreCase(getString(obj, "loop", "once"));

        Map<String, BoneTrack> byUuid = new HashMap<>();
        Map<String, BoneTrack> byName = new HashMap<>();

        if (obj.has("animators") && obj.get("animators").isJsonObject()) {
            JsonObject animators = obj.getAsJsonObject("animators");
            for (var entry : animators.entrySet()) {
                if (!entry.getValue().isJsonObject()) continue;
                JsonObject animObj = entry.getValue().getAsJsonObject();
                String boneUuid = entry.getKey();
                String boneName = getString(animObj, "name", boneUuid);

                List<Keyframe> rotKeys = new ArrayList<>();
                List<Keyframe> posKeys = new ArrayList<>();
                List<Keyframe> scaleKeys = new ArrayList<>();

                if (animObj.has("keyframes") && animObj.get("keyframes").isJsonArray()) {
                    for (JsonElement kfEl : animObj.getAsJsonArray("keyframes")) {
                        if (!kfEl.isJsonObject()) continue;
                        JsonObject kfObj = kfEl.getAsJsonObject();
                        String channel = getString(kfObj, "channel", "rotation");
                        float time = getFloat(kfObj, "time", 0.0f);
                        boolean smooth = "catmullrom".equalsIgnoreCase(getString(kfObj, "interpolation", "linear"));
                        float def = "scale".equals(channel) ? 1.0f : 0.0f;
                        float[] val = parseKeyframeDataPoint(kfObj, def);
                        Keyframe kf = new Keyframe(time, val[0], val[1], val[2], smooth);
                        switch (channel) {
                            case "rotation" -> rotKeys.add(kf);
                            case "position" -> posKeys.add(kf);
                            case "scale" -> scaleKeys.add(kf);
                            default -> {
                            }
                        }
                    }
                }
                Comparator<Keyframe> byTime = Comparator.comparingDouble(Keyframe::timeSec);
                rotKeys.sort(byTime);
                posKeys.sort(byTime);
                scaleKeys.sort(byTime);

                BoneTrack track = new BoneTrack(List.copyOf(rotKeys), List.copyOf(posKeys), List.copyOf(scaleKeys));
                byUuid.put(boneUuid, track);
                byName.put(boneName, track);
            }
        }
        return new AnimClip(name, length, loop, Map.copyOf(byUuid), Map.copyOf(byName));
    }

    public static void sampleTrack(List<Keyframe> keys, float timeSec, float defaultVal, float[] out) {
        if (keys == null || keys.isEmpty()) {
            out[0] = defaultVal;
            out[1] = defaultVal;
            out[2] = defaultVal;
            return;
        }
        if (keys.size() == 1 || timeSec <= keys.getFirst().timeSec()) {
            Keyframe first = keys.getFirst();
            out[0] = first.x();
            out[1] = first.y();
            out[2] = first.z();
            return;
        }
        Keyframe last = keys.getLast();
        if (timeSec >= last.timeSec()) {
            out[0] = last.x();
            out[1] = last.y();
            out[2] = last.z();
            return;
        }
        for (int i = 0; i < keys.size() - 1; i++) {
            Keyframe a = keys.get(i);
            Keyframe b = keys.get(i + 1);
            if (timeSec >= a.timeSec() && timeSec <= b.timeSec()) {
                float span = Math.max(1e-4f, b.timeSec() - a.timeSec());
                float t = Mth.clamp((timeSec - a.timeSec()) / span, 0.0f, 1.0f);
                if (a.smooth() || b.smooth()) {
                    t = t * t * (3.0f - 2.0f * t);
                }
                out[0] = Mth.lerp(t, a.x(), b.x());
                out[1] = Mth.lerp(t, a.y(), b.y());
                out[2] = Mth.lerp(t, a.z(), b.z());
                return;
            }
        }
    }

    private static float[] parseKeyframeDataPoint(JsonObject kfObj, float def) {
        if (!kfObj.has("data_points") || !kfObj.get("data_points").isJsonArray()) {
            return new float[]{def, def, def};
        }
        JsonArray arr = kfObj.getAsJsonArray("data_points");
        if (arr.isEmpty() || !arr.get(0).isJsonObject()) {
            return new float[]{def, def, def};
        }
        JsonObject dp = arr.get(0).getAsJsonObject();
        return new float[]{
                parseMaybeStringFloat(dp, "x", def),
                parseMaybeStringFloat(dp, "y", def),
                parseMaybeStringFloat(dp, "z", def)
        };
    }

    private static FaceUv parseFace(JsonObject facesObj, String faceKey, float texW, float texH) {
        if (!facesObj.has(faceKey) || !facesObj.get(faceKey).isJsonObject()) {
            return FaceUv.MISSING;
        }
        JsonObject face = facesObj.getAsJsonObject(faceKey);
        if (!face.has("texture") || face.get("texture").isJsonNull()) {
            return FaceUv.MISSING;
        }
        if (!face.has("uv") || !face.get("uv").isJsonArray()) {
            return FaceUv.MISSING;
        }
        JsonArray uv = face.getAsJsonArray("uv");
        if (uv.size() < 4) {
            return FaceUv.MISSING;
        }
        return new FaceUv(
                uv.get(0).getAsFloat() / texW,
                uv.get(1).getAsFloat() / texH,
                uv.get(2).getAsFloat() / texW,
                uv.get(3).getAsFloat() / texH,
                true
        );
    }

    private static boolean isEmissiveName(String rawName) {
        String n = rawName.toLowerCase(Locale.ROOT);
        return n.contains("visor")
                || n.contains("heart")
                || n.contains("core")
                || n.contains("belt_lit")
                || n.contains("sword_gold_edge")
                || n.contains("sword_hot_edge")
                || n.contains("sword_tip")
                || n.contains("whip_fire")
                || n.contains("whip_hot");
    }

    private static float[] getVec3(JsonObject obj, String key, float def) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return new float[]{def, def, def};
        }
        JsonArray a = obj.getAsJsonArray(key);
        return new float[]{
                a.size() > 0 ? a.get(0).getAsFloat() : def,
                a.size() > 1 ? a.get(1).getAsFloat() : def,
                a.size() > 2 ? a.get(2).getAsFloat() : def
        };
    }

    private static float getFloat(JsonObject obj, String key, float def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        return obj.get(key).getAsFloat();
    }

    private static float parseMaybeStringFloat(JsonObject obj, String key, float def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        JsonElement el = obj.get(key);
        if (el.getAsJsonPrimitive().isNumber()) {
            return el.getAsFloat();
        }
        try {
            return Float.parseFloat(el.getAsString().trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        return obj.get(key).getAsString();
    }
}
