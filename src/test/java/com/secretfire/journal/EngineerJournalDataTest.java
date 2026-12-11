package com.secretfire.journal;

import java.util.List;

/** Sönük -> Uyanık (9 sayfa) mühür dönüşümü ve tekrar etkileşim koruması doğrulaması. */
public final class EngineerJournalDataTest {
    private EngineerJournalDataTest() {
    }

    public static void verify() {
        List<EngineerJournalData.ArchiveEntry> seeds = List.of(
                new EngineerJournalData.ArchiveEntry("K1", "N1", "", 1L, ""),
                new EngineerJournalData.ArchiveEntry("K2", "N2", "", 1L, ""),
                new EngineerJournalData.ArchiveEntry("K3", "N3", "", 1L, ""),
                new EngineerJournalData.ArchiveEntry("K4", "N4", "", 1L, ""),
                new EngineerJournalData.ArchiveEntry("K5", "N5", "", 1L, ""),
                new EngineerJournalData.ArchiveEntry("K6", "N6", "", 1L, "")
        );

        EngineerJournalData awakened = EngineerJournalData.EMPTY.withAwakenedSeal(seeds, null, "story_engineer_journal");
        check(!awakened.isSealDormant(), "Awakened journal must no longer be dormant");
        check(awakened.visualStage() == EngineerJournalData.STAGE_AWAKENED, "Stage must be STAGE_AWAKENED");
        check(awakened.entries().size() == 6, "Archive size must be 6");
        check(3 + awakened.entries().size() == 9, "Total displayed pages must be 9");
        check(awakened.memoryClarity() >= 35, "Memory clarity must rise on awakening");
        check(awakened.getTopicAskCount("story_engineer_journal") == 1, "Milestone topic key recorded");

        // Zaten uyanik olan gunluk tekrar etkilesimde sifirlanmamali ve 9 sayfayi korumali.
        EngineerJournalData again = awakened.withAwakenedSeal(seeds, null, "story_engineer_journal");
        check(again == awakened, "Already awakened journal must return exact same instance");
        check(again.entries().size() == 6, "Page count must stay 9");

        // Pre-recorded pages must carry raw sketch IDs (or empty), never translation markers.
        for (EngineerJournalBrain.PreRecordedPage page : EngineerJournalBrain.getPreRecordedPages()) {
            check(!page.sketchId().contains("\u27E6"), "PreRecordedPage sketchId must not contain translation marker: " + page.sketchId());
            check(page.sketchId().isEmpty() || page.sketchId().startsWith("SKETCH_"),
                    "Unexpected sketchId: " + page.sketchId());
        }

        // Legacy save normalization for old marker-corrupted sketchId and relicQuote fields.
        EngineerJournalData.ArchiveEntry legacyEmpty = new EngineerJournalData.ArchiveEntry(
                "Q", "R", "\u27E6secretfire.journal.t004\u27E7", 1L, "\u27E6secretfire.journal.t004\u27E7");
        check(legacyEmpty.sketchId().isEmpty(), "Legacy t004 sketchId must normalize to empty");
        check(legacyEmpty.relicQuote().isEmpty(), "Legacy t004 relicQuote must normalize to empty");
        check("SKETCH_ELDUR_SEAL".equals(EngineerJournalData.ArchiveEntry.normalizeLegacySketchId("\u27E6secretfire.journal.t008\u27E7")),
                "Legacy t008 must normalize to SKETCH_ELDUR_SEAL");
        check("SKETCH_SMITH_VIGIL".equals(EngineerJournalData.ArchiveEntry.normalizeLegacySketchId("\u27E6secretfire.journal.t015\u27E7")),
                "Legacy t015 must normalize to SKETCH_SMITH_VIGIL");
        check("SKETCH_PORTAL_GATE".equals(EngineerJournalData.ArchiveEntry.normalizeLegacySketchId("\u27E6secretfire.journal.t019\u27E7")),
                "Legacy t019 must normalize to SKETCH_PORTAL_GATE");
        check("SKETCH_THERMAL_SURVIVAL".equals(EngineerJournalData.ArchiveEntry.normalizeLegacySketchId("\u27E6secretfire.journal.t163\u27E7")),
                "Legacy t163 must normalize to SKETCH_THERMAL_SURVIVAL");
        check("SKETCH_CALDERA_SHAFT".equals(EngineerJournalData.ArchiveEntry.normalizeLegacySketchId("\u27E6secretfire.journal.t170\u27E7")),
                "Legacy t170 must normalize to SKETCH_CALDERA_SHAFT");

        System.out.println("ENGINEER_JOURNAL_SEAL_CHECKS_PASSED");
    }

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
