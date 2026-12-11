package com.secretfire.client;

/**
 * Codex logic checks: Turkish-aware search normalization, honest progress summaries, and the
 * book-local layout invariants that keep the search plate, grid and utility buttons out of each other.
 *
 * <p>Only pure static helpers are touched here, so this test never boots the Minecraft client.</p>
 */
public final class EmberCodexLogicTest {
    private EmberCodexLogicTest() {
    }

    public static void verify() {
        verifyTurkishSearchNormalization();
        verifyTurkishSearchMatching();
        verifyTolerantSearch();
        verifySearchRejectsBlanks();
        verifyProgressSummaries();
        verifySearchPlatePlacement();
        verifyConfigEdgeCases();
        verifyUtilityButtonsClearCornerBracket();
        verifyOpeningAnimationMath();
    }

    private static void verifyOpeningAnimationMath() {
        // Perspective flare: flat at both ends of the swing, deepest mid-turn, always pinned at the spine.
        check(Math.abs(EmberCodexScreen.computePerspectiveFlare(0.0f, 1.0f)) < 0.001f, "Cover starts flat");
        check(Math.abs(EmberCodexScreen.computePerspectiveFlare((float) Math.PI, 1.0f)) < 0.001f, "Cover lands flat");
        check(EmberCodexScreen.computePerspectiveFlare((float) (Math.PI * 0.5), 1.0f) > 15.5f, "Outer cover flares hardest mid-swing");
        check(EmberCodexScreen.computePerspectiveFlare((float) (Math.PI * 0.5), 0.0f) == 0.0f, "Spine hinge never lifts");
        float fEarly = EmberCodexScreen.computePerspectiveFlare(0.35f, 1.0f);
        float fMid = EmberCodexScreen.computePerspectiveFlare(1.20f, 1.0f);
        float fPeak = EmberCodexScreen.computePerspectiveFlare((float) (Math.PI * 0.5), 1.0f);
        check(fEarly > 0.0f && fEarly < fMid && fMid < fPeak, "Cover flare rises smoothly to mid-swing");

        // Trauma shake: silent at rest, bounded by its amplitude while shaking.
        check(EmberCodexScreen.computeTraumaShakeOffset(0.0f, 1.5f, 38.0f, 3.2f) == 0.0f, "No shake without trauma");
        float maxSample = 0.0f;
        for (int i = 0; i < 200; i++) {
            maxSample = Math.max(maxSample, Math.abs(EmberCodexScreen.computeTraumaShakeOffset(1.0f, i * 0.01f, 38.0f, 3.2f)));
        }
        check(maxSample <= 3.2001f && maxSample > 3.0f, "Shake stays inside its amplitude");

        // Slot ripple: diagonal stagger, settled long before the player can click.
        check(EmberCodexScreen.computeSlotEntranceProgress(2000.0f, 15) == 1.0f, "Slots settle after the opening");
        float firstAt = -1.0f;
        float lastAt = -1.0f;
        for (float t = 700.0f; t <= 1100.0f; t += 1.0f) {
            if (firstAt < 0.0f && EmberCodexScreen.computeSlotEntranceProgress(t, 0) > 0.05f) {
                firstAt = t;
            }
            if (lastAt < 0.0f && EmberCodexScreen.computeSlotEntranceProgress(t, 15) > 0.05f) {
                lastAt = t;
            }
        }
        check(firstAt > 0.0f && lastAt > firstAt + 30.0f, "Grid ripples from slot 0 to slot 15");

        // Ink sweep runs from the spine outward and finishes with the content.
        check(EmberCodexScreen.computeInkSweepProgress(600.0f) == 0.0f, "Sweep waits for stage 3");
        check(EmberCodexScreen.computeInkSweepProgress(5000.0f) == 1.0f, "Sweep completes");

        // Chapter-riffle stagger: later sheets trail the leader but all land on the same frame.
        check(EmberCodexScreen.computeRiffleLeafProgress(0.0f, 0, 3) == 0.0f, "Riffle starts at zero");
        check(EmberCodexScreen.computeRiffleLeafProgress(1.0f, 2, 3) == 1.0f, "Last sheet lands by the final frame");
        check(EmberCodexScreen.computeRiffleLeafProgress(0.5f, 0, 1) == 0.5f, "Single-sheet turn stays linear");
        float lead = EmberCodexScreen.computeRiffleLeafProgress(0.5f, 0, 3);
        float mid = EmberCodexScreen.computeRiffleLeafProgress(0.5f, 1, 3);
        float tail = EmberCodexScreen.computeRiffleLeafProgress(0.5f, 2, 3);
        check(lead > mid && mid > tail, "Riffle sheets trail in order: leader > middle > tail");
        check(lead <= 1.0f && tail >= 0.0f, "Riffle progress is clamped to its unit range");
    }

    private static void verifyTurkishSearchNormalization() {
        check("i".equals(EmberCodexScreen.normalizeTurkishSearch("İ")), "Dotted capital I must normalize to plain i");
        check("itici".equals(EmberCodexScreen.normalizeTurkishSearch("İtici")), "İtici must normalize to itici");
        check("itici".equals(EmberCodexScreen.normalizeTurkishSearch("ITICI")), "ASCII ITICI must normalize to itici");
        // Written with escapes so the assertion survives any compiler/source encoding on Windows.
        check("i\u015F\u0131k".equals(EmberCodexScreen.normalizeTurkishSearch("I\u015F\u0131k")),
                "Işık must normalize to lowercase i + ş + ı");
        check("isik".equals(EmberCodexScreen.foldTurkishAscii("i\u015F\u0131k")), "Folding işık must yield ASCII isik");
        check("isik".equals(EmberCodexScreen.foldTurkishAscii("\u0131\u015F\u0131k")), "Folding ışık must yield ASCII isik");
        check("isaret".equals(EmberCodexScreen.foldTurkishAscii("işaret")), "ş must fold to s");
        check("cigdem".equals(EmberCodexScreen.foldTurkishAscii("çığdem")), "ç/ı/ğ must fold to c/i/g");
        check("".equals(EmberCodexScreen.normalizeTurkishSearch(null)), "Null query must normalize to empty");
    }

    private static void verifyTurkishSearchMatching() {
        String itici = "İtici Çizme";
        check(EmberCodexScreen.matchesSearchQuery(itici, "itici"), "Lowercase query finds İtici");
        check(EmberCodexScreen.matchesSearchQuery(itici, "İtici"), "Exact Turkish query finds İtici");
        check(EmberCodexScreen.matchesSearchQuery(itici, "ITICI"), "Shouty ASCII query finds İtici");

        String ibresi = "Kutup İbresi";
        check(EmberCodexScreen.matchesSearchQuery(ibresi, "ibresi"), "Lowercase query finds İbresi");
        check(EmberCodexScreen.matchesSearchQuery(ibresi, "İbresi"), "Exact query finds İbresi");

        check(EmberCodexScreen.matchesSearchQuery("Mühür İşareti", "isaret"), "Folded query finds İşaret");
        check(EmberCodexScreen.matchesSearchQuery("Sönmeyen Işık", "ışık"), "Turkish lowercase query finds Işık");
        check(EmberCodexScreen.matchesSearchQuery("Sönmeyen Işık", "isik"), "ASCII query finds Işık");
        check(EmberCodexScreen.matchesSearchQuery("Sönmeyen Işık", "ISIK"), "Uppercase ASCII query finds Işık");
        check(!EmberCodexScreen.matchesSearchQuery("İtici Çizme", "kalkan"), "Unrelated query must not match");
    }

    private static void verifyTolerantSearch() {
        check("9 gezegen y 25 on kayit".equals(EmberCodexScreen.normalizeSearchText("9. Gezegen: Y_25/Ön-Kayıt")),
                "normalizeSearchText must fold Turkish chars and collapse punctuation");

        // Compact + punctuation-insensitive matching ("9.gezegen" vs "9. Gezegen", "anaocak" vs "Ana Ocak")
        check(EmberCodexScreen.matchesSearchQuery("9. Gezegen Hik\u00E2yesi", "9.gezegen"),
                "9.gezegen without space must match 9. Gezegen");
        check(EmberCodexScreen.matchesSearchQuery("9. Gezegen Hik\u00E2yesi", "9. gezegen"),
                "9. gezegen with space must match 9. Gezegen");
        check(EmberCodexScreen.matchesSearchQuery("9. Gezegen Hik\u00E2yesi", "gezegen 9"),
                "Reversed multi-word query must match");
        check(EmberCodexScreen.matchesSearchQuery("S\u00FClf\u00FCr Kabuklusu", "sulfur"),
                "ASCII sulfur must match Sülfür");
        check(EmberCodexScreen.matchesSearchQuery("Y: 25 alt\u0131na in ve Termonit Kristali \u00E7\u0131kar", "y25"),
                "Compact y25 must match Y: 25");
        check(EmberCodexScreen.matchesSearchQuery("Y25 katman\u0131", "y:25"),
                "Punctuated y:25 must match Y25");
        check(EmberCodexScreen.matchesSearchQuery("Ana Ocak Muhaf\u0131z\u0131", "anaocak"),
                "Compact anaocak must match Ana Ocak");
        check(EmberCodexScreen.matchesSearchQuery("Y: 25 alt\u0131na in ve Termonit Kristali \u00E7\u0131kar", "termonit y25"),
                "Multi-word query mixing regular and compact tokens must match");

        // Priority ranking: title (3) > subtitle/category (2) > description/combined (1)
        int titleScore = EmberCodexScreen.scoreSearchFields("Termonit Kristali", "Madenler", "Y: 25", "termonit");
        int subScore = EmberCodexScreen.scoreSearchFields("Derin Taban", "Termonit Damar\u0131", "Y: 25", "termonit");
        int bodyScore = EmberCodexScreen.scoreSearchFields("Derin Taban", "B\u00F6l\u00FCm III", "Y: 25 alt\u0131nda Termonit bulunur", "termonit");
        int crossScore = EmberCodexScreen.scoreSearchFields("Termonit Kristali", "Madenler", "Y: 25 alt\u0131nda bulunur", "termonit y25");
        check(titleScore == 3 && subScore == 2 && bodyScore == 1 && crossScore == 1,
                "Search scores must rank title > subtitle > body/cross-field");

        check(!EmberCodexScreen.matchesSearchQuery("9. Gezegen", "..."),
                "Punctuation-only query must match nothing");
    }

    private static void verifySearchRejectsBlanks() {
        check(!EmberCodexScreen.matchesSearchQuery("İtici Çizme", ""), "Empty query matches nothing");
        check(!EmberCodexScreen.matchesSearchQuery("İtici Çizme", "   "), "Whitespace query matches nothing");
        check(!EmberCodexScreen.matchesSearchQuery(null, "itici"), "Null haystack matches nothing");
    }

    private static void verifyProgressSummaries() {
        for (String measured : new String[]{"transition", "tablets", "bosses"}) {
            check(EmberCodexScreen.computeProgressSummary(measured, 6, 35, 1, 2, false, false).hasProgress(),
                    measured + " must expose a real progress track");
        }
        for (String reference : new String[]{"mines", "gear", "armors", "creatures", "chronicle"}) {
            EmberCodexScreen.ProgressSummary summary =
                    EmberCodexScreen.computeProgressSummary(reference, 12, 35, 1, 2, false, false);
            check(!summary.hasProgress(), reference + " must not paint a fake progress bar");
            check(summary.ratio() == 0.0f, reference + " must report zero ratio without a track");
            check(summary.label().contains("Total"), reference + " label must remain a shelf count");
        }
        check(EmberCodexScreen.computeProgressSummary("tablets", 6, 0, 0, 3, false, false).ratio() == 0.5f,
                "Tablet track must be 3/6 == 0.5");
        check(EmberCodexScreen.computeProgressSummary("tablets", 6, 0, 0, 9, false, false).ratio() > 1.0f,
                "Ratio keeps the raw count; the renderer clamps it to 1");
        check(EmberCodexScreen.computeProgressSummary("bosses", 6, 0, 0, 0, false, true).ratio() == 1.0f,
                "Rekindled vaha must saturate the boss track");
    }

    private static void verifySearchPlatePlacement() {
        int[] quest = EmberCodexScreen.getSearchBoxLocalBounds(0);
        check(quest[0] == 22 && quest[2] == 190, "Quest search plate must span the left page");
        check(quest[1] >= 246, "Quest search plate must sit below the quest footer (y = 232..246)");
        check(quest[1] + quest[3] <= 286, "Quest search plate must stay inside the book");

        int[] catalog = EmberCodexScreen.getSearchBoxLocalBounds(1);
        check(catalog[1] >= 50, "Catalog search plate must sit below the category header");
        check(catalog[1] + catalog[3] <= 76, "Catalog search plate must stay above the 4x4 grid (y = 76)");

        for (int cat = 2; cat < 9; cat++) {
            int[] bounds = EmberCodexScreen.getSearchBoxLocalBounds(cat);
            check(bounds[1] == catalog[1] && bounds[3] == catalog[3], "Every catalog tab shares the same plate");
        }

        // EditBox text region leaves room for left magnifier (15px) and right 'x' clear button (16px)
        int editBoxRight = catalog[0] + 15 + (catalog[2] - 15 - 16);
        int clearHitboxLeft = catalog[0] + catalog[2] - 14;
        check(editBoxRight < clearHitboxLeft, "Search text area must clear the 'x' button hitbox");
    }

    private static void verifyConfigEdgeCases() {
        com.secretfire.config.SecretFireConfig cfg = new com.secretfire.config.SecretFireConfig();
        cfg.coldSeverityPercent = 0;
        cfg.planet9GravityPercent = 0;
        cfg.sanitize();
        check(cfg.getColdSeverityScale() == 0.0f, "0% cold severity must clamp cleanly to 0.0f");
        check(cfg.getPlanet9GravityScale() == 0.0f, "0% gravity must clamp cleanly to 0.0f");

        cfg.coldSeverityPercent = 999;
        cfg.planet9GravityPercent = -50;
        cfg.sanitize();
        check(cfg.coldSeverityPercent == 200 && cfg.planet9GravityPercent == 0,
                "Config sanitize must clamp out-of-range cold/gravity values");
    }

    private static void verifyUtilityButtonsClearCornerBracket() {
        int closeBottom = EmberCodexScreen.CLOSE_BTN_Y + EmberCodexScreen.CLOSE_BTN_SIZE;
        check(EmberCodexScreen.CORNER_BRACKET_BOTTOM > 0, "Corner bracket must be declared");
        check(closeBottom <= 0, "Close button must end above the top rim, clear of the corner bracket");
        check(EmberCodexScreen.CLOSE_BTN_X + EmberCodexScreen.CLOSE_BTN_SIZE <= 456,
                "Close button must fit within the book's right leather edge");
        check(EmberCodexScreen.CLOSE_BTN_X - 20 > 0, "Settings button must stay on the book");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("EmberCodexLogicTest failed: " + message);
        }
    }
}
