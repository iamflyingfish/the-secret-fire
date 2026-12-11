package com.secretfire.worldgen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Cosmic rendering and Codex contract.
 *
 * Cosmic side: the rings had no planet shadow, the airless worlds were lit with soft Lambert wrap instead
 * of regolith backscatter, Planet 9 had no haze shell, the transit Sun popped in at full opacity, and every
 * hero sphere was tessellated low enough to show facets. Guide book side: multiple recipes were missing
 * from the bundled fallback, the armour numbers still described the older balance curve, the pressure crystal and
 * the brittle ice never appeared, and the whole story was hard-locked behind discovery with no reader escape.
 */
public final class CosmicAndCodexTest {
    private static final Path SHADER = Path.of("src/main/resources/assets/secretfire/shaders/core/cosmic_planet.fsh");
    private static final Path TEXTURES = Path.of("src/main/java/com/secretfire/client/CosmicTextures.java");
    private static final Path TRANSIT = Path.of("src/main/java/com/secretfire/client/OrbitalTransitRenderer.java");
    private static final Path VISION = Path.of("src/main/java/com/secretfire/client/CosmicVisionRenderer.java");
    private static final Path RESOLVER = Path.of("src/main/java/com/secretfire/client/CodexRecipeResolver.java");
    private static final Path IRIS_COMPAT = Path.of("src/main/java/com/secretfire/client/compat/IrisCompat.java");
    private static final Path SPACE_DOME = Path.of("src/main/java/com/secretfire/client/SecretFireSpaceDomeRenderer.java");
    private static final Path TRANSIT_STATE = Path.of("src/main/java/com/secretfire/client/ClientOrbitalTransitState.java");
    private static final Path HUD_MIXIN = Path.of("src/main/java/com/secretfire/mixin/client/HudMixin.java");
    private static final Path CODEX = Path.of("src/main/java/com/secretfire/client/EmberCodexScreen.java");
    private static final Path CONFIG = Path.of("src/main/java/com/secretfire/config/SecretFireConfig.java");
    private static final Path CONFIG_SCREEN = Path.of("src/main/java/com/secretfire/client/SecretFireConfigScreen.java");
    private static final Path LANG_TR = Path.of("src/main/resources/assets/secretfire/lang/tr_tr.json");
    private static final Path LANG_EN = Path.of("src/main/resources/assets/secretfire/lang/en_us.json");

    private CosmicAndCodexTest() {
    }

    public static void verify() {
        verifyPlanetShaderRealism();
        verifyTextureUpgrade();
        verifyRendererPolish();
        verifyIrisRenderPassSafety();
        verifyCodexRecipeCoverage();
        verifyCodexUnlockSwitch();
        verifyCodexContentCoverage();
    }

    /**
     * Iron-route fix: the sky dome's Iris batch resolved particle textures lazily inside the level
     * RenderPass, so the first Planet 9 frame crashed on a texture upload. Textures must be prepared
     * outside the pass, and the transit must no longer blink a white veil over the screen.
     */
    private static void verifyIrisRenderPassSafety() {
        String iris = read(IRIS_COMPAT);
        int uploadAll = iris.indexOf("public void uploadAll()");
        assertTrue(uploadAll > 0, "IrisBatch must keep an uploadAll entry point");
        String afterUpload = iris.substring(uploadAll);
        int prepareCall = afterUpload.indexOf("prepareStagedRenderTypes();");
        int uploadCall = afterUpload.indexOf("buffer.upload();");
        assertTrue(prepareCall > 0, "uploadAll must prepare staged RenderTypes first");
        assertTrue(uploadCall > prepareCall,
                "RenderType.prepare() must run before the buffer upload, still outside the RenderPass");

        String dome = read(SPACE_DOME);
        assertTrue(dome.contains("texMc.getTextureManager().getTexture(STAR_PINPOINT_TEX);"),
                "Sky dome must pre-resolve the star pinpoint texture outside the RenderPass");
        assertTrue(dome.contains("texMc.getTextureManager().getTexture(GLOW_ORB_TEX);"),
                "Sky dome must pre-resolve the glow orb texture outside the RenderPass");
        assertTrue(dome.contains("texMc.getTextureManager().getTexture(COSMIC_NEBULA_TEX);"),
                "Sky dome must pre-resolve the nebula texture outside the RenderPass");

        String transit = read(TRANSIT_STATE);
        assertTrue(transit.contains("public static float getShutterFlashAlpha() {\n        return 0.0f;"),
                "Transit must not flash the screen at zoom tiers");
        String hud = read(HUD_MIXIN);
        assertTrue(!hud.contains("getShutterFlashAlpha();"),
                "HUD must not draw a shutter flash veil during transit");
    }

    private static void verifyPlanetShaderRealism() {
        String shader = read(SHADER);

        assertTrue(shader.contains("vec3 planetCenterView = ModelViewMat[3].xyz;"),
                "Rings need the planet centre in view space to cast a shadow");
        assertTrue(shader.contains("float ringWorldRadius = length(ModelViewMat[0].xyz);"),
                "Ring radius must come from the model scale, not a guessed constant");
        assertTrue(shader.contains("float ringLit = 1.0;"),
                "Ring shadow must default to fully lit outside the cone");
        assertTrue(shader.contains("smoothstep(planetR * 0.94, planetR * 1.05, ringPerpDist)"),
                "Ring shadow needs a soft penumbra edge");
        assertTrue(shader.contains("* ringLit;"),
                "Ring sunlight must be multiplied by the planet shadow term");

        assertTrue(shader.contains("float lunarLight = mix(ls, smoothstep(-0.03, 0.28, ndotl), 0.45);"),
                "Airless worlds must use Lommel-Seeliger regolith shading");
        assertTrue(shader.contains("float ls = max(ndotl, 0.0) / max(max(ndotl, 0.0) + max(ndotv, 0.08), 0.12);"),
                "Lommel-Seeliger denominator must stay strictly positive");
        assertTrue(shader.contains("float fresSpec = mix(0.35, 1.0, safePow(1.0 - ndotv, 3.0));"),
                "Earth ocean needs a Fresnel grazing boost");

        assertTrue(shader.contains("vec3 coldHaze = mix(vec3(0.03, 0.06, 0.14), vec3(0.24, 0.48, 0.86), dayWrap);"),
                "Planet 9 must have a dedicated cryogenic haze shell colour");
        assertTrue(shader.contains("if (isNinthPlanet) {") && shader.contains("if (uMode > 0.5) {"),
                "Mode 1 must branch on Planet 9 before the Earth cloud path");

        // Any smoothstep whose first edge is >= the second is undefined in the GLSL spec.
        assertTrue(!shader.contains("smoothstep(0.60f, 0.14f"),
                "Shader must not use an inverted smoothstep edge");
        for (String line : shader.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.contains("smoothstep(") || trimmed.startsWith("//")) {
                continue;
            }
            assertTrue(!isDescendingSmoothstep(trimmed), "Descending smoothstep found: " + trimmed);
        }
    }

    /** Flags literal float smoothstep calls whose first argument is larger than the second. */
    private static boolean isDescendingSmoothstep(String line) {
        int at = line.indexOf("smoothstep(");
        while (at >= 0) {
            int open = at + "smoothstep(".length();
            int depth = 1;
            int comma = -1;
            int i = open;
            for (; i < line.length() && depth > 0; i++) {
                char c = line.charAt(i);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                } else if (c == ',' && depth == 1 && comma < 0) {
                    comma = i;
                }
            }
            if (comma > open) {
                Float a = parseLeadingFloat(line.substring(open, comma));
                Float b = parseLeadingFloat(line.substring(comma + 1));
                if (a != null && b != null && a >= b) {
                    return true;
                }
            }
            at = line.indexOf("smoothstep(", at + 1);
        }
        return false;
    }

    private static Float parseLeadingFloat(String text) {
        String trimmed = text.trim();
        int end = 0;
        while (end < trimmed.length()
                && (Character.isDigit(trimmed.charAt(end)) || trimmed.charAt(end) == '.')) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        try {
            return Float.parseFloat(trimmed.substring(0, end));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void verifyTextureUpgrade() {
        String textures = read(TEXTURES);

        assertTrue(textures.contains("NINTH_PLANET_HAZE_HD"),
                "Planet 9 haze texture identifier must exist");
        assertTrue(textures.contains("generateNinthPlanetHazeHd(512, 256)"),
                "Planet 9 haze must be generated and registered");
        assertTrue(textures.contains("MOON_CRATERS"),
                "Moon must carry anchored analytical impact craters");
        assertTrue(textures.contains("EARTH_STORMS"),
                "Earth clouds must carry anchored cyclone spirals");
        assertTrue(textures.contains("generateEarthHd(1024, 512)"),
                "Earth hero texture must render at 1024x512");
        assertTrue(textures.contains("generateNinthPlanetHd(1024, 512)"),
                "Planet 9 hero texture must render at 1024x512");
        assertTrue(textures.contains("generateSaturnRingsHd(1024, 32)"),
                "Saturn ring strip must keep radial detail at 1024 wide");
        assertTrue(textures.contains("NINTH_PLANET_HAZE_HD, \"cosmic_ninth_planet_haze_hd\""),
                "Haze texture must be part of the async preload list");
    }

    private static void verifyRendererPolish() {
        String transit = read(TRANSIT);
        String vision = read(VISION);

        assertTrue(transit.contains("SPHERE_LON = 72"), "Transit spheres need 72 longitudes");
        assertTrue(transit.contains("SPHERE_LAT = 48"), "Transit spheres need 48 latitudes");
        assertTrue(vision.contains("SPHERE_LON = 72"), "Cosmic scene spheres need 72 longitudes");

        int sunPipeline = transit.indexOf("pipeline/orbital_transit_sun");
        assertTrue(sunPipeline > 0, "Transit Sun pipeline must exist");
        String afterSun = transit.substring(sunPipeline);
        int nextPipeline = afterSun.indexOf("private static final ", 10);
        String sunBlock = nextPipeline > 0 ? afterSun.substring(0, nextPipeline) : afterSun;
        assertTrue(sunBlock.contains("BlendMode.DEFAULT"),
                "Transit Sun must use opaque BlendMode.DEFAULT to prevent translucent double-sphere artifacts");

        assertTrue(transit.contains("CosmicTextures.NINTH_PLANET_HAZE_HD"),
                "Orbital transit must bind the Planet 9 haze shell");
        assertTrue(vision.contains("CosmicTextures.NINTH_PLANET_HAZE_HD"),
                "Cosmic scene must bind the Planet 9 haze shell");
        assertTrue(transit.contains("p9Tex, p9HazeTex, p9BeltTex"),
                "Transit must hand the haze texture to the Planet 9 planet draw");
    }

    private static void verifyCodexRecipeCoverage() {
        String resolver = read(RESOLVER);
        String[] required = {
                "pressure_crystal.json",
                "chemical_heat_pack_from_gland.json",
                "gray_wool_from_acoustic_chitin.json",
                "gunpowder_from_sulfur_and_carbon.json",
                "iron_trapdoor_from_sulfide_plate.json",
                "plated_iridium_panel_from_sulfide_plate.json",
                "sculk_sensor_from_acoustic_chitin.json",
                "soul_torch_from_sulfur_and_carbon.json"
        };
        for (String file : required) {
            assertTrue(resolver.contains(file), "Bundled codex recipes must include " + file);
        }
    }

    private static void verifyCodexUnlockSwitch() {
        assertTrue(read(CONFIG).contains("public boolean codexUnlockAllLore = false;"),
                "Lore unlock must default to false so spoilers stay behind discovery");
        assertTrue(read(CONFIG_SCREEN).contains("screen.secretfire.config.codex_unlock_lore"),
                "Settings screen must expose the lore unlock toggle");
        assertTrue(read(LANG_TR).contains("screen.secretfire.config.codex_unlock_lore.name"),
                "Turkish lang must define the lore unlock label");
        assertTrue(read(LANG_EN).contains("screen.secretfire.config.codex_unlock_lore.name"),
                "English lang must define the lore unlock label");
        // Every settings row needs a .name sibling of its .desc: a missing one renders the raw key over the badge.
        assertTrue(read(LANG_TR).contains("\"screen.secretfire.config.panorama.name\""),
                "Turkish lang must define the panorama row label");
        assertTrue(read(LANG_EN).contains("\"screen.secretfire.config.panorama.name\""),
                "English lang must define the panorama row label");

        String codex = read(CODEX);
        assertTrue(codex.contains("boolean unlockAllLore = com.secretfire.config.SecretFireConfig.get().codexUnlockAllLore;"),
                "Codex must read the unlock switch when building categories");
        assertTrue(codex.contains("boolean tablet1 = unlockAllLore || discoveredTablets.contains(1);"),
                "Tablet 1 must honour the unlock switch");
        assertTrue(codex.contains("boolean ch5Open = unlockAllLore || this.tyrantDefeated;"),
                "Final chapter must honour the unlock switch");
        assertTrue(codex.contains("if (currentUnlockAllLore != this.builtWithUnlockAllLore) {"),
                "Returning from settings must rebuild the catalog for the new switch value");
        assertTrue(codex.contains("private boolean builtWithUnlockAllLore"),
                "Codex must remember which switch value it was built with");
    }

    private static void verifyCodexContentCoverage() {
        String codex = read(CODEX);

        assertTrue(codex.contains("PRESSURE_CRYSTAL"), "Codex must document the pressure crystal");
        assertTrue(codex.contains("BRITTLE_METHANE_ICE_ITEM"), "Codex must document brittle methane ice");
        assertTrue(codex.contains("1.30x"), "Codex must state the glacier cold multiplier");
        assertTrue(codex.contains("0.55x"), "Codex must state the caldera cold multiplier");
        assertTrue(codex.contains("460 Can"), "Codex must record the overcharged Eldur rematch health");

        assertTrue(codex.contains("\"+9 Zırh • 4.0 Sertlik\""), "Void armour must show the balanced defence");
        assertTrue(codex.contains("\"+%15 Savurma Direnci\""), "Void armour must show the balanced knockback resistance");
        assertTrue(codex.contains("\"+8 Zırh • 2.5 Sertlik\""), "Thermal chestplate must show the balanced defence");
        assertTrue(codex.contains("\"+6 Zırh • 2.5 Sertlik\""), "Thermal leggings must show the balanced defence");
        assertTrue(codex.contains("7.5 Hasar • Hızlı Kesim"), "Arc cutter must show its balanced damage");
        assertTrue(codex.contains("11.5 Hasar • Ağır Vuruş"), "Pressure ram must show its balanced damage");
        assertTrue(codex.contains("10.0 Hasar • 15.0 DPS"), "Cinder greatsword must show its balanced damage");

        assertTrue(!codex.contains("+11 Zırh"), "Stale void armour defence must be gone");
        assertTrue(!codex.contains("+22% Savurma Direnci"), "Stale knockback resistance must be gone");
        assertTrue(!codex.contains("+4 Zırh • 3.0 Sertlik"), "Stale thermal armour values must be gone");
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot read " + path + ": " + ex.getMessage(), ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
