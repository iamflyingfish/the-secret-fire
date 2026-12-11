package com.secretfire.journal;

import java.util.List;
import java.util.Locale;

/**
 * 100% offline memory engine for Mühendisin Günlüğü (secretfire:engineer_journal).
 * Uses terse, grounded field-technician prose (zero semicolons, zero long dashes, zero poetic clichés)
 * driven strictly by local progression, inventory relics, vitals, and repetition state.
 */
public final class EngineerJournalBrain {
    public record ReplyOutcome(
            String topicKey,
            String replyText,
            String sketchId,
            String relicQuote,
            String relicKey,
            boolean incrementRepetition,
            String nextLastTopic,
            int nextFollowUpCount
    ) {}

    public record PreRecordedPage(
            String dayHeader,
            String subtitle,
            String body,
            String sketchId
    ) {}

    private EngineerJournalBrain() {
    }

    public static List<PreRecordedPage> getPreRecordedPages() {
        return List.of(
                new PreRecordedPage(
                        "⟦secretfire.journal.t001⟧",
                        "⟦secretfire.journal.t002⟧",
                        "⟦secretfire.journal.t003⟧",
                        ""
                ),
                new PreRecordedPage(
                        "⟦secretfire.journal.t005⟧",
                        "⟦secretfire.journal.t006⟧",
                        "⟦secretfire.journal.t007⟧",
                        "SKETCH_ELDUR_SEAL"
                ),
                new PreRecordedPage(
                        "⟦secretfire.journal.t009⟧",
                        "⟦secretfire.journal.t010⟧",
                        "⟦secretfire.journal.t011⟧",
                        ""
                ),
                new PreRecordedPage(
                        "⟦secretfire.journal.t012⟧",
                        "⟦secretfire.journal.t013⟧",
                        "⟦secretfire.journal.t014⟧",
                        "SKETCH_SMITH_VIGIL"
                ),
                new PreRecordedPage(
                        "⟦secretfire.journal.t016⟧",
                        "⟦secretfire.journal.t017⟧",
                        "⟦secretfire.journal.t018⟧",
                        "SKETCH_PORTAL_GATE"
                )
        );
    }

    public static String pickFirstUntriggeredRelicKey(JournalTelemetry t, EngineerJournalData data) {
        if (t == null || !t.hasAnyRelic()) {
            return "";
        }
        if (t.hasRelic(JournalTelemetry.RELIC_COMMANDER_INSIGNIA)
                && (data == null || !data.hasTriggeredRelic("commander_insignia"))) {
            return "commander_insignia";
        }
        if (t.hasRelic(JournalTelemetry.RELIC_SEAL_EMBLEM)
                && (data == null || !data.hasTriggeredRelic("seal_emblem"))) {
            return "seal_emblem";
        }
        if (t.hasRelic(JournalTelemetry.RELIC_KOR_SEAL)
                && (data == null || !data.hasTriggeredRelic("cinder_crest"))) {
            return "cinder_crest";
        }
        if (t.hasRelic(JournalTelemetry.RELIC_ARC_CUTTER)
                && (data == null || !data.hasTriggeredRelic("thermic_cutter"))) {
            return "thermic_cutter";
        }
        if (t.hasRelic(JournalTelemetry.RELIC_BASALT_TABLET)
                && (data == null || !data.hasTriggeredRelic("inscribed_tablet"))) {
            return "inscribed_tablet";
        }
        return "";
    }

    public static String getRelicQuote(String relicKey, boolean tr) {
        if (relicKey == null || relicKey.isEmpty()) {
            return "";
        }
        return switch (relicKey) {
            case "commander_insignia" -> ( "⟦secretfire.journal.t020⟧"
                    );
            case "seal_emblem" -> ( "⟦secretfire.journal.t021⟧"
                    );
            case "cinder_crest" -> ( "⟦secretfire.journal.t022⟧"
                    );
            case "thermic_cutter" -> ( "⟦secretfire.journal.t023⟧"
                    );
            case "inscribed_tablet" -> ( "⟦secretfire.journal.t024⟧"
                    );
            default -> "";
        };
    }

    public static String pickRelicMemoryQuote(JournalTelemetry t, EngineerJournalData data, boolean tr) {
        String key = pickFirstUntriggeredRelicKey(t, data);
        return getRelicQuote(key, tr);
    }

    public static String getIdleGhostLine(int rotationIdx, JournalTelemetry t, boolean tr) {
        if (t != null && t.mainHearthRekindled()) {
            return ( (rotationIdx % 2 == 0 ? "⟦secretfire.journal.t025⟧" : "⟦secretfire.journal.t026⟧")
                    );
        }
        
            return (rotationIdx % 2 == 0) ? "⟦secretfire.journal.t027⟧" : "⟦secretfire.journal.t028⟧";
        
    }

    public static ReplyOutcome generateReply(
            String rawQuestion,
            EngineerJournalData data,
            JournalTelemetry telemetry,
            boolean tr
    ) {
        String q = rawQuestion == null ? "" : rawQuestion.trim();
        String norm = normalizeForMatch(q);
        int clarity = data != null
                ? Math.max(data.memoryClarity(), EngineerJournalData.computeClarity(data.totalConversations(), telemetry))
                : EngineerJournalData.computeClarity(0, telemetry);
        String relicKey = pickFirstUntriggeredRelicKey(telemetry, data);
        String relicQuote = getRelicQuote(relicKey, tr);

        String prevLastTopic = data != null ? data.lastTopic() : "";
        int prevFollowUps = data != null ? data.followUpCount() : 0;

        String topic = classifyTopic(norm, telemetry);
        if ("general".equals(topic) && !prevLastTopic.isEmpty() && isFollowUpCue(norm)) {
            topic = "follow_up";
        }

        int prevAsks = data != null ? data.getTopicAskCount(topic) : 0;
        int totalConversations = data != null ? data.totalConversations() : 0;
        boolean sameAsPrior = prevAsks > 0 && hasSimilarPreviousQuestion(data, norm, telemetry);

        CoreResponse core;
        if ("follow_up".equals(topic)) {
            core = buildFollowUpResponse(prevLastTopic, prevFollowUps, tr);
        } else {
            core = buildCoreResponse(topic, norm, clarity, prevAsks, sameAsPrior, totalConversations, telemetry, tr);
        }

        VitalsResult vr = prependVitalsPrefix(core.text(), telemetry, tr);
        String closing = buildEnvironmentalClosing(topic, vr.triggered(), telemetry, tr);
        String finalText = closing.isEmpty() ? vr.text() : (vr.text() + "\n" + closing);

        boolean shouldCount = !vr.triggered() && core.countsForRepetition();
        String nextLastTopic;
        int nextFollowUpCount;
        if ("follow_up".equals(topic)) {
            nextLastTopic = prevLastTopic;
            nextFollowUpCount = prevFollowUps + 1;
        } else if (topic.startsWith("reaction_") || "general".equals(topic)) {
            nextLastTopic = prevLastTopic;
            nextFollowUpCount = prevFollowUps;
        } else {
            nextLastTopic = topic;
            nextFollowUpCount = 0;
        }
        return new ReplyOutcome(topic, finalText, core.sketchId(), relicQuote, relicKey,
                shouldCount, nextLastTopic, nextFollowUpCount);
    }

    private record CoreResponse(String text, String sketchId, boolean countsForRepetition) {}

    private record VitalsResult(String text, boolean triggered) {}

    private static String buildEnvironmentalClosing(
            String topic,
            boolean vitalsTriggered,
            JournalTelemetry t,
            boolean tr
    ) {
        if (t == null || vitalsTriggered || topic.startsWith("reaction_")) {
            return "";
        }
        boolean victory = t.mainHearthRekindled();
        if (t.lanternFuelPercent() >= 0 && t.lanternFuelPercent() <= 15) {
            return ( "⟦secretfire.journal.t029⟧"
                    );
        }
        if (t.isNightOnSurface() && !t.isWarm() && !victory) {
            return ( "⟦secretfire.journal.t030⟧"
                    );
        }
        return "";
    }

    private static VitalsResult prependVitalsPrefix(String reply, JournalTelemetry t, boolean tr) {
        if (t == null) {
            return new VitalsResult(reply, false);
        }
        if (t.health() <= 6.0f) {
            String warn = ( "⟦secretfire.journal.t031⟧"
                    );
            return new VitalsResult(warn + reply, true);
        }
        if (t.inDeadEarth() && !t.isWarm() && t.chillExposure() >= 40) {
            String cold = ( "⟦secretfire.journal.t032⟧"
                    );
            return new VitalsResult(cold + reply, true);
        }
        return new VitalsResult(reply, false);
    }

    private static String classifyTopic(String norm, JournalTelemetry t) {
        boolean victory = t != null && t.mainHearthRekindled();
        if (norm.contains("bu defter ne") || norm.contains("nasil konusuyorsun") || norm.contains("oldun mu")
                || norm.contains("hayalet misin") || norm.contains("yasiyor musun")
                || norm.contains("alive") || norm.contains("ghost")) {
            return "diary_mechanic";
        }
        if (isHesitateReaction(norm)) {
            return "reaction_hesitate";
        }
        if (isAckReaction(norm)) {
            return "reaction_ack";
        }
        if (norm.contains("korkuyorum") || norm.contains("cok zor") || norm.contains("yapamiyorum")
                || containsWord(norm, "zor") || norm.contains("imkansiz")
                || containsWord(norm, "scared") || containsWord(norm, "afraid")
                || norm.contains("too hard") || norm.contains("cant do this")
                || norm.contains("can't do this") || norm.contains("impossible")) {
            return "reaction_fear";
        }
        if (norm.contains("adin ne") || containsWord(norm, "ismin") || norm.contains("ismin ne")
                || norm.contains("gercek adin") || norm.contains("your name")
                || norm.contains("whats your name") || norm.contains("what is your name")) {
            return "engineer_name";
        }
        if (norm.contains("3. siginak") || norm.contains("ucuncu siginak") || norm.contains("telsiz")
                || norm.contains("siginaklar") || norm.contains("shelter 3") || norm.contains("shelter three")
                || containsWord(norm, "radio") || norm.contains("shelters")) {
            return "shelter3";
        }
        if (norm.contains("ne kadar zaman") || norm.contains("ne kadar oldu") || norm.contains("kac yil gecti")
                || norm.contains("kac yil oldu") || norm.contains("hangi yildayiz") || norm.contains("bugun gunlerden")
                || norm.contains("how long has it been") || norm.contains("how many years")
                || norm.contains("what year") || norm.contains("how much time")) {
            return "time_elapsed";
        }
        if (norm.contains("nasil geldiniz") || containsWord(norm, "gemi") || containsWord(norm, "sefer")
                || norm.contains("ne zaman") || norm.contains("kac yil")
                || norm.contains("how did you get here") || containsWord(norm, "ship")
                || norm.contains("expedition") || norm.contains("how long")) {
            return "expedition";
        }
        if (norm.contains("bu ne") || norm.contains("elimdeki") || norm.contains("sol elimdeki")
                || norm.contains("ne ise yarar") || norm.contains("ne yapilir") || norm.contains("ne bu")
                || norm.contains("what is this") || norm.contains("offhand")
                || norm.contains("in my hand") || norm.contains("what does this do")) {
            return "offhand_inspect";
        }
        if (norm.contains("nasilsin") || norm.contains("ne haber") || norm.contains("naber")
                || norm.contains("iyi misin") || norm.contains("hayatta misin")
                || norm.contains("nasil gidiyor") || norm.contains("durum ne") || norm.contains("keyfin")
                || norm.contains("how are you") || norm.contains("whats up") || norm.contains("what's up")
                || norm.contains("are you okay")) {
            return "wellbeing";
        }
        if (norm.contains("nerede oldum") || norm.contains("nerde oldum") || norm.contains("esyalarim nerede")
                || norm.contains("esyam nerede") || norm.contains("cesedim nerede")
                || norm.contains("dusme izi") || norm.contains("olum izi")
                || norm.contains("where did i die") || norm.contains("my items")
                || norm.contains("my body") || norm.contains("last death")) {
            return "last_death";
        }
        if (norm.contains("neredeyim") || norm.contains("nerdeyim") || norm.contains("burasi neresi")
                || norm.contains("hangi biyom") || norm.contains("hangi dunya") || norm.contains("konumum")
                || norm.contains("koordinat") || norm.contains("kayboldum")
                || norm.contains("where am i") || norm.contains("what is this place")
                || norm.contains("which biome") || norm.contains("which world")
                || norm.contains("my location") || norm.contains("coordinates") || norm.contains("i am lost")) {
            return "location";
        }
        if (norm.contains("aptal") || norm.contains("sacma") || norm.contains("ise yaramaz")
                || norm.equals("sus") || norm.contains("sus ") || norm.contains("stupid")
                || norm.contains("useless") || norm.contains("shut up")) {
            return "frustration";
        }
        if (norm.contains("tesekkur") || norm.contains("sag ol") || norm.contains("eyvallah")
                || norm.contains("gorusuruz") || norm.contains("hosca kal")
                || norm.contains("thanks") || norm.contains("thank you") || norm.contains("bye")) {
            return "gratitude";
        }
        if (norm.contains("elmas") || norm.contains("diamond") || norm.contains("creeper")
                || norm.contains("nether") || norm.contains("ender")
                || norm.contains("herobrine") || norm.contains("steve")) {
            return "meta_minecraft";
        }
        if (norm.contains("ak siper") || norm.contains("baris") || norm.contains("oldurmeden")
                || norm.contains("anit") || norm.contains("savasmadan")
                || norm.contains("white ward") || norm.contains("white shield")
                || norm.contains("peace") || norm.contains("monument")) {
            return "peace_ward";
        }
        if (norm.contains("jeotermal cekirdek") || norm.contains("cekirdek alasim") || norm.contains("gelismis fener")
                || norm.contains("core alloy") || norm.contains("upgraded lantern")) {
            return "endgame_forge";
        }
        if (norm.contains("isi unitesi") || norm.contains("isi paketi")
                || norm.contains("field heater") || norm.contains("heat pack")) {
            return "heat_items";
        }
        if (norm.contains("cizme") || norm.contains("itici") || norm.contains("zipla")
                || norm.contains("dusme") || norm.contains("boots") || norm.contains("kinetic")) {
            return "gear_boots";
        }
        if (norm.contains("pusula") || norm.contains("kutup ibresi") || norm.contains("ibresi")
                || norm.contains("needle") || norm.contains("compass")) {
            return "gear_compass";
        }
        if (norm.contains("termonit") || norm.contains("thermonite")) {
            return "ore_thermonite";
        }
        if (norm.contains("yildiz demiri") || norm.contains("iridyum") || norm.contains("star iron")
                || norm.contains("iridium") || norm.contains("maden") || norm.contains("cevher") || norm.contains("ore")) {
            return "ore_metals";
        }
        if (norm.contains("pirit") || norm.contains("sulfur") || norm.contains("metan")
                || norm.contains("kozmik buz") || norm.contains("pyrite") || norm.contains("methane")) {
            return "ore_surface";
        }
        if (norm.contains("kabuklu") || norm.contains("bocek") || norm.contains("yengec") || norm.contains("crustacean")) {
            return "mob_crustacean";
        }
        if (norm.contains("kene") || norm.contains("mite")) {
            return "mob_mite";
        }
        if (norm.contains("kaya sirtli") || norm.contains("golem") || norm.contains("rockback")) {
            return "mob_rockback";
        }
        if (norm.contains("biyom") || norm.contains("kanyon") || norm.contains("buzul")
                || norm.contains("havza") || norm.contains("bolit") || norm.contains("biome") || norm.contains("bolide")) {
            return "biomes_hazards";
        }
        if (norm.contains("gizli ates") || norm.contains("ilk kivilcim") || norm.contains("kapsul nereden")
                || norm.contains("ates nereden") || norm.contains("secret fire") || norm.contains("first spark")) {
            return "secret_fire";
        }
        if (norm.contains("kilit") || norm.contains("mandal") || norm.contains("prototip")
                || norm.contains("latch") || norm.contains("prototype") || norm.contains("bolted")) {
            return "suit_lock";
        }
        if (norm.contains("yaratiklar neden") || norm.contains("nereden geldi") || norm.contains("canavar")
                || norm.contains("creatures come from") || norm.contains("wildlife") || norm.contains("adapted")) {
            return "creatures_origin";
        }
        if (norm.contains("birinci siginak") || norm.contains("ikinci siginak") || norm.contains("siginak 1")
                || norm.contains("siginak 2") || norm.contains("shelter 1") || norm.contains("shelter 2")) {
            return "shelters_fate";
        }
        if (norm.contains("iki dunya") || norm.contains("bundan sonra") || norm.contains("two worlds")
                || norm.contains("after this") || norm.contains("what happens now")) {
            return "ending_meaning";
        }
        if (norm.contains("ekip") || norm.contains("kimse kaldi mi") || norm.contains("digerleri")
                || norm.contains("ne oldu") || norm.contains("kac kisi")
                || norm.contains("crew") || norm.contains("survivors")) {
            return "crew_history";
        }
        if (norm.contains("neden dondu") || norm.contains("gunes") || norm.contains("yorunge")
                || norm.contains("mavi dunya") || norm.contains("why did it freeze") || norm.contains("orbit")) {
            return "planet9_lore";
        }
        if (norm.contains("yardim") || norm.contains("ne sorabilirim") || norm.contains("konular")
                || norm.contains("help") || norm.contains("topics")) {
            return "help_topics";
        }
        if ((norm.contains("kesici") || norm.contains("cutter") || norm.contains("arc"))) {
            return "arc_cutter";
        }
        if ((norm.contains("basinc") || norm.contains("fisek") || norm.contains("kristal")
                || norm.contains("maul") || norm.contains("pressure"))) {
            return "pressure_charge";
        }
        if (norm.contains("zirh") || norm.contains("plaka") || norm.contains("kabuk")
                || norm.contains("armor") || norm.contains("shatter")) {
            return "armor_combat";
        }
        if (norm.contains("tunel") || norm.contains("yildirim") || norm.contains("kaldera") || norm.contains("saft")
                || norm.contains("induksiyon") || norm.contains("caldera") || norm.contains("tunnel") || norm.contains("shaft")) {
            return (victory && norm.contains("vaha")) ? "post_victory_oasis" : "caldera";
        }
        if (norm.contains("demirci") || norm.contains("nobetci") || norm.contains("smith") || norm.contains("watchman")
                || norm.contains("muhur amblemi") || norm.contains("seal emblem")) {
            return "watchman";
        }
        if (norm.contains("eldur") || norm.contains("yarik muhru")
                || norm.contains("rift crest") || norm.contains("komutan") || norm.contains("nisan")
                || norm.contains("commander") || norm.contains("insignia")) {
            return "eldur";
        }
        if (norm.contains("avci") || norm.contains("sismik") || norm.contains("gizlen") || norm.contains("saklan")
                || norm.contains("shift") || norm.contains("egil") || norm.contains("seismic") || norm.contains("hunter")
                || norm.contains("hide") || norm.contains("sarkit") || norm.contains("icicle")) {
            return "stealth";
        }
        if (victory && (norm.contains("vaha") || norm.contains("oasis"))) {
            return "post_victory_oasis";
        }
        if (norm.contains("soguk") || norm.contains("ayaz") || norm.contains("donma") || norm.contains("donmak")
                || norm.contains("donuyor") || norm.contains("donmamak") || norm.contains("yercekimi")
                || norm.contains("kapsul") || norm.contains("hayatta kal") || norm.contains("nasil hayatta")
                || norm.contains("nasil yasarim") || norm.contains("olmemek") || norm.contains("ne yapmaliyim")
                || norm.contains("tavsiye") || norm.contains("ipucu")
                || norm.contains("frost") || norm.contains("cold") || norm.contains("gravity")
                || norm.contains("warm") || norm.contains("vaha") || norm.contains("guvenli")
                || norm.contains("how to survive") || norm.contains("stay alive")
                || norm.contains("survive") || norm.contains("not freeze") || norm.contains("tips")) {
            return "survival";
        }
        if (norm.contains("tablet") || norm.contains("yazit") || norm.contains("harabe") || norm.contains("sondaj")
                || norm.contains("demirhane") || norm.contains("gozlemevi") || norm.contains("ruin")) {
            return "tablets";
        }
        if (norm.contains("9. gezegen") || norm.contains("dokuzuncu") || norm.contains("gecit")
                || norm.contains("nasil gid") || norm.contains("donus") || norm.contains("return") || norm.contains("planet 9")
                || norm.contains("portal") || norm.contains("ascend") || norm.contains("home") || norm.contains("eve")) {
            return (victory || (t != null && t.inDeadEarth())) ? "return_or_gate" : "portal_gate";
        }
        if (norm.contains("fener") || norm.contains("lantern") || norm.contains("ana ocak") || norm.contains("sunak")
                || norm.contains("altar") || norm.contains("hearth") || norm.contains("meteor")) {
            return "hearth_lantern";
        }
        if (containsWord(norm, "merhaba") || containsWord(norm, "selam") || containsWord(norm, "selamlar")
                || containsWord(norm, "hey") || containsWord(norm, "hello") || containsWord(norm, "hi")) {
            return "greeting";
        }
        if (norm.contains("kimsin") || norm.contains("sen kimsin") || containsWord(norm, "nesin")
                || norm.contains("who are you")) {
            return "identity";
        }
        if (norm.contains("simdi") || norm.contains("sonraki") || norm.contains("hedef") || norm.contains("ne yap")
                || norm.contains("next") || norm.contains("goal") || norm.contains("should i") || norm.contains("nereye")) {
            return "next_goal";
        }
        return "general";
    }

    private static boolean containsWord(String text, String word) {
        int idx = 0;
        int wLen = word.length();
        while ((idx = text.indexOf(word, idx)) >= 0) {
            boolean startOk = (idx == 0) || !Character.isLetterOrDigit(text.charAt(idx - 1));
            int endIdx = idx + wLen;
            boolean endOk = (endIdx >= text.length()) || !Character.isLetterOrDigit(text.charAt(endIdx));
            if (startOk && endOk) {
                return true;
            }
            idx += 1;
        }
        return false;
    }

    private static boolean hasSimilarPreviousQuestion(EngineerJournalData data, String norm, JournalTelemetry t) {
        if (data == null || data.entries().isEmpty() || norm.isEmpty()) {
            return false;
        }
        String topic = classifyTopic(norm, t);
        String[] curTokens = norm.split("\\s+");
        for (EngineerJournalData.ArchiveEntry e : data.entries()) {
            if (e.question() == null
                    || e.question().startsWith("Saha Notu:")
                    || e.question().startsWith("Field Note:")) {
                continue;
            }
            String prevNorm = normalizeForMatch(JournalChips.canonical(e.question()));
            if (!topic.equals(classifyTopic(prevNorm, t))) {
                continue;
            }
            if (prevNorm.equals(norm)) {
                return true;
            }
            int shared = 0;
            int meaningful = 0;
            for (String tok : curTokens) {
                if (tok.length() >= 3) {
                    meaningful++;
                    if (prevNorm.contains(tok)) {
                        shared++;
                    }
                }
            }
            if (meaningful > 0 && (shared * 2 >= meaningful)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStatusOrAmbientTopic(String topic) {
        return "wellbeing".equals(topic)
                || "follow_up".equals(topic)
                || "reaction_ack".equals(topic)
                || "reaction_hesitate".equals(topic)
                || "reaction_fear".equals(topic)
                || "offhand_inspect".equals(topic)
                || "last_death".equals(topic)
                || "location".equals(topic)
                || "greeting".equals(topic)
                || "identity".equals(topic)
                || "gratitude".equals(topic)
                || "frustration".equals(topic)
                || "help_topics".equals(topic)
                || "next_goal".equals(topic)
                || "general".equals(topic)
                || "post_victory_oasis".equals(topic)
                || "return_or_gate".equals(topic);
    }

    private static CoreResponse buildCoreResponse(
            String topic,
            String norm,
            int clarity,
            int prevAsks,
            boolean sameAsPrior,
            int totalConversations,
            JournalTelemetry t,
            boolean tr
    ) {
        if (!isStatusOrAmbientTopic(topic) && sameAsPrior) {
            if (prevAsks >= 2) {
                return new CoreResponse(
                        ( "⟦secretfire.journal.t033⟧"
                                ),
                        "",
                        true
                );
            }
            if (prevAsks == 1) {
                return new CoreResponse(
                        ( "⟦secretfire.journal.t034⟧" ),
                        "",
                        true
                );
            }
        }

        boolean lowClarity = clarity <= 25;
        boolean watchmanStopped = t != null && t.watchmanDefeated();
        boolean calderaOpened = t != null && t.calderaOpened();
        boolean victory = t != null && t.mainHearthRekindled();

        return switch (topic) {
            case "offhand_inspect" -> buildOffhandInspectResponse(t, tr);
            case "last_death" -> buildLastDeathResponse(t, tr);
            case "location" -> buildLocationResponse(t, tr);
            case "reaction_ack" -> new CoreResponse(
                    ( "⟦secretfire.journal.t035⟧" ),
                    "",
                    false
            );
            case "reaction_hesitate" -> new CoreResponse(
                    ( "⟦secretfire.journal.t036⟧"
                            ),
                    "",
                    false
            );
            case "reaction_fear" -> new CoreResponse(
                    ( "⟦secretfire.journal.t037⟧"
                            ),
                    "",
                    false
            );
            case "engineer_name" -> new CoreResponse(
                    ( "⟦secretfire.journal.t038⟧"
                            ),
                    "",
                    true
            );
            case "shelter3" -> new CoreResponse(
                    ( "⟦secretfire.journal.t039⟧"
                            ),
                    "",
                    true
            );
            case "expedition" -> new CoreResponse(
                    ( "⟦secretfire.journal.t040⟧"
                            ),
                    "",
                    true
            );
            case "time_elapsed" -> new CoreResponse(
                    ( "⟦secretfire.journal.t041⟧"
                            ),
                    "",
                    true
            );
            case "wellbeing" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t042⟧"
                                    ),
                            "",
                            false
                    );
                }
                if (lowClarity) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t043⟧"
                                    ),
                            "",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t044⟧"
                                ),
                        "",
                        false
                );
            }
            case "gratitude" -> new CoreResponse(
                    ( (victory
                            ? "⟦secretfire.journal.t045⟧"
                            : "⟦secretfire.journal.t046⟧")
                            ),
                    "",
                    false
            );
            case "frustration" -> new CoreResponse(
                    ( "⟦secretfire.journal.t047⟧"
                            ),
                    "",
                    false
            );
            case "diary_mechanic" -> new CoreResponse(
                    ( "⟦secretfire.journal.t048⟧"
                            ),
                    "",
                    true
            );
            case "meta_minecraft" -> new CoreResponse(
                    ( "⟦secretfire.journal.t049⟧"
                            ),
                    "SKETCH_THERMAL_SURVIVAL",
                    true
            );
            case "secret_fire" -> (t == null || t.tabletsReadCount() < 3)
                    ? new CoreResponse(
                            ( "⟦secretfire.journal.t050⟧"
                                    ),
                            "SKETCH_PORTAL_GATE",
                            true
                    )
                    : new CoreResponse(
                            ( "⟦secretfire.journal.t051⟧"
                                    ),
                            "SKETCH_PORTAL_GATE",
                            true
                    );
            case "suit_lock" -> new CoreResponse(
                    ( "⟦secretfire.journal.t052⟧"
                            ),
                    "SKETCH_SMITH_VIGIL",
                    true
            );
            case "creatures_origin" -> new CoreResponse(
                    ( "⟦secretfire.journal.t053⟧"
                            ),
                    "",
                    true
            );
            case "shelters_fate" -> new CoreResponse(
                    ( "⟦secretfire.journal.t054⟧"
                            ),
                    "",
                    true
            );
            case "ending_meaning" -> new CoreResponse(
                    ( "⟦secretfire.journal.t055⟧"
                            ),
                    "SKETCH_RETURN_HEARTH",
                    true
            );
            case "crew_history" -> new CoreResponse(
                    ( "⟦secretfire.journal.t056⟧"
                            ),
                    "",
                    true
            );
            case "planet9_lore" -> new CoreResponse(
                    ( "⟦secretfire.journal.t057⟧"
                            ),
                    "",
                    true
            );
            case "help_topics" -> new CoreResponse(
                    ( "⟦secretfire.journal.t058⟧"
                            ),
                    "",
                    false
            );
            case "ore_thermonite" -> new CoreResponse(
                    ( "⟦secretfire.journal.t059⟧"
                            ),
                    "SKETCH_THERMAL_SURVIVAL",
                    true
            );
            case "ore_metals" -> new CoreResponse(
                    ( "⟦secretfire.journal.t060⟧"
                            ),
                    "",
                    true
            );
            case "ore_surface" -> new CoreResponse(
                    ( "⟦secretfire.journal.t061⟧"
                            ),
                    "",
                    true
            );
            case "biomes_hazards" -> new CoreResponse(
                    ( "⟦secretfire.journal.t062⟧"
                            ),
                    "",
                    true
            );
            case "gear_boots" -> new CoreResponse(
                    ( "⟦secretfire.journal.t063⟧"
                            ),
                    "",
                    true
            );
            case "gear_compass" -> {
                String compassSketch = (t != null && t.inDeadEarth())
                        ? "SKETCH_ORIGIN_COMPASS_" + t.originDirectionSector()
                        : "SKETCH_PORTAL_GATE";
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t064⟧"
                                ),
                        compassSketch,
                        true
                );
            }
            case "peace_ward" -> (t == null || t.tabletsReadCount() < 3)
                    ? new CoreResponse(
                            ( "⟦secretfire.journal.t065⟧"
                                    ),
                            "SKETCH_SMITH_VIGIL",
                            true
                    )
                    : new CoreResponse(
                            ( "⟦secretfire.journal.t066⟧"
                                    ),
                            "SKETCH_SMITH_VIGIL",
                            true
                    );
            case "endgame_forge" -> new CoreResponse(
                    ( "⟦secretfire.journal.t067⟧"
                            ),
                    "SKETCH_RETURN_HEARTH",
                    true
            );
            case "heat_items" -> new CoreResponse(
                    ( "⟦secretfire.journal.t068⟧"
                            ),
                    "SKETCH_THERMAL_SURVIVAL",
                    true
            );
            case "mob_crustacean" -> new CoreResponse(
                    ( "⟦secretfire.journal.t069⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    true
            );
            case "mob_mite" -> new CoreResponse(
                    ( "⟦secretfire.journal.t070⟧"
                            ),
                    "",
                    true
            );
            case "mob_rockback" -> new CoreResponse(
                    ( "⟦secretfire.journal.t071⟧"
                            ),
                    "",
                    true
            );
            case "greeting" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t072⟧"
                                    ),
                            "",
                            false
                    );
                }
                if (totalConversations == 0) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t073⟧"
                                    ),
                            "",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t074⟧"
                                ),
                        "",
                        false
                );
            }
            case "identity" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t075⟧"
                                    ),
                            "",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t076⟧"
                                ),
                        "",
                        false
                );
            }
            case "portal_gate", "return_or_gate" -> {
                if (victory || (t != null && t.inDeadEarth() && topic.equals("return_or_gate"))) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t077⟧"
                                    ),
                            "SKETCH_RETURN_HEARTH",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t078⟧"
                                ),
                        "SKETCH_PORTAL_GATE",
                        true
                );
            }
            case "hearth_lantern" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t079⟧"
                                    ),
                            "SKETCH_PORTAL_GATE",
                            true
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t080⟧"
                                ),
                        "SKETCH_PORTAL_GATE",
                        true
                );
            }
            case "survival" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t081⟧"
                                    ),
                            "SKETCH_RETURN_HEARTH",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t082⟧"
                                ),
                        "SKETCH_THERMAL_SURVIVAL",
                        true
                );
            }
            case "post_victory_oasis" -> new CoreResponse(
                    ( "⟦secretfire.journal.t083⟧"
                            ),
                    "SKETCH_RETURN_HEARTH",
                    false
            );
            case "stealth" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t084⟧"
                                    ),
                            "SKETCH_SEISMIC_STEALTH",
                            true
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t085⟧"
                                ),
                        "SKETCH_SEISMIC_STEALTH",
                        true
                );
            }
            case "tablets" -> {
                int read = t != null ? t.tabletsReadCount() : 0;
                yield new CoreResponse(
                        com.secretfire.text.Tx.m(
                                read >= 3 ? "secretfire.journal.tablets_ready" : "secretfire.journal.tablets_need_more",
                                read
                        ),
                        "SKETCH_SMITH_VIGIL",
                        true
                );
            }
            case "watchman" -> {
                if (t != null && t.watchmanDefeated()) {
                    yield new CoreResponse(
                            ( (victory
                                    ? "⟦secretfire.journal.t090⟧"
                                    : "⟦secretfire.journal.t091⟧")
                                    ),
                            "SKETCH_SMITH_VIGIL",
                            true
                    );
                }
                // The Engineer died on day 419; the Smith only became the Old Watchman around day 610.
                // He cannot know the Watchman's identity until the player brings the tablets' truth to him.
                if (t == null || t.tabletsReadCount() < 3) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t092⟧"
                                    ),
                            "SKETCH_SMITH_VIGIL",
                            true
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t093⟧"
                                ),
                        "SKETCH_SMITH_VIGIL",
                        true
                );
            }
            case "eldur" -> {
                // Carrying the Commander's Insignia (Eldur's guaranteed drop) means the finale is won.
                if (t != null && t.hasRelic(JournalTelemetry.RELIC_COMMANDER_INSIGNIA)) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t094⟧"
                                    ),
                            "SKETCH_ELDUR_SEAL",
                            true
                    );
                }
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t095⟧"
                                    ),
                            "SKETCH_ELDUR_SEAL",
                            true
                    );
                }
                if (lowClarity) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t096⟧"
                                    ),
                            "SKETCH_ELDUR_SEAL",
                            true
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t097⟧"
                                ),
                        "SKETCH_ELDUR_SEAL",
                        true
                );
            }
            case "caldera" -> {
                if (victory) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t098⟧"
                                    ),
                            "SKETCH_RETURN_HEARTH",
                            false
                    );
                }
                if (lowClarity && !watchmanStopped && !calderaOpened) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t099⟧"
                                    ),
                            "SKETCH_CALDERA_SHAFT",
                            true
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t100⟧"
                                ),
                        "SKETCH_CALDERA_SHAFT",
                        true
                );
            }
            case "arc_cutter" -> new CoreResponse(
                    ( "⟦secretfire.journal.t101⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    true
            );
            case "pressure_charge" -> new CoreResponse(
                    ( "⟦secretfire.journal.t102⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    true
            );
            case "armor_combat" -> new CoreResponse(
                    ( "⟦secretfire.journal.t103⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    true
            );
            case "next_goal" -> {
                CoreResponse r = buildDynamicNextGoal(t, tr);
                yield new CoreResponse(r.text(), r.sketchId(), false);
            }
            default -> {
                if (totalConversations == 0) {
                    yield new CoreResponse(
                            ( "⟦secretfire.journal.t076⟧"
                                    ),
                            "",
                            false
                    );
                }
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t104⟧"
                                ),
                        "",
                        false
                );
            }
        };
    }

    private static CoreResponse buildDynamicNextGoal(JournalTelemetry t, boolean tr) {
        if (t == null || (!t.visitedDeadEarth() && !t.inDeadEarth())) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t105⟧"
                            ),
                    "SKETCH_PORTAL_GATE",
                    false
            );
        }
        if (t.mainHearthRekindled()) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t106⟧"
                            ),
                    "SKETCH_RETURN_HEARTH",
                    false
            );
        }
        if (t.calderaOpened()) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t107⟧"
                            ),
                    "SKETCH_CALDERA_SHAFT",
                    false
            );
        }
        if (t.watchmanDefeated()) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t108⟧"
                            ),
                    "SKETCH_CALDERA_SHAFT",
                    false
            );
        }
        if (t.tabletsReadCount() >= 3) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t109⟧"
                            ),
                    "SKETCH_SMITH_VIGIL",
                    false
            );
        }
        return new CoreResponse(
                ( "⟦secretfire.journal.t110⟧"
                        ),
                "SKETCH_THERMAL_SURVIVAL",
                false
        );
    }

    private static CoreResponse buildLocationResponse(JournalTelemetry t, boolean tr) {
        if (t == null) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t111⟧" ),
                    "",
                    false
            );
        }
        int x = t.blockX();
        int y = t.blockY();
        int z = t.blockZ();
        int dist = t.distanceToOrigin();
        int sector = t.originDirectionSector();
        String dir = formatDirectionName(sector, tr);
        String dim = t.dimensionId();

        if ("minecraft:overworld".equals(dim)) {
            return new CoreResponse(
                    com.secretfire.text.Tx.m("secretfire.journal.t112", x, y, z),
                    "",
                    false
            );
        }

        if (t.inDeadEarth() || "secretfire:dead_earth".equals(dim)) {
            String sketch = "SKETCH_ORIGIN_COMPASS_" + sector;
            if (t.calderaOpened() && y <= 18 && dist <= 48) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.t115", x, y, z),
                        sketch,
                        false
                );
            }
            if (t.mainHearthRekindled() && dist <= 128) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.t117", dist),
                        sketch,
                        false
                );
            }
            if (y <= 25) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.where_deep", x, y, z, dir, dist),
                        sketch,
                        false
                );
            }

            String biome = t.biomeId() != null ? t.biomeId() : "";
            if (biome.contains("frozen_methane_glaciers")) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.where_glacier", dir, dist),
                        sketch,
                        false
                );
            }
            if (biome.contains("magnetic_canyons")) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.where_canyon", dir, dist),
                        sketch,
                        false
                );
            }
            if (biome.contains("sulfur_ash_basins")) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.where_sulfur", dir, dist),
                        sketch,
                        false
                );
            }
            if (biome.contains("the_caldera")) {
                return new CoreResponse(
                        com.secretfire.text.Tx.m("secretfire.journal.where_caldera", dir, dist),
                        sketch,
                        false
                );
            }
            return new CoreResponse(
                    com.secretfire.text.Tx.m("secretfire.journal.where_surface", x, y, z, dir, dist),
                    sketch,
                    false
            );
        }

        return new CoreResponse(
                com.secretfire.text.Tx.m("secretfire.journal.t119", x, y, z),
                "",
                false
        );
    }

    private static CoreResponse buildOffhandInspectResponse(JournalTelemetry t, boolean tr) {
        String id = (t != null && t.offhandItemId() != null)
                ? t.offhandItemId().toLowerCase(Locale.ROOT)
                : "";
        if (id.isEmpty() || "minecraft:air".equals(id)) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t120⟧"
                            ),
                    "",
                    false
            );
        }
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        if (!id.startsWith("secretfire:")) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t121⟧"
                            ),
                    "",
                    false
            );
        }

        return switch (path) {
            case "thermonite_crystal", "thermonite_ore" -> new CoreResponse(
                    ( "⟦secretfire.journal.t122⟧"
                            ),
                    "SKETCH_THERMAL_SURVIVAL",
                    false
            );
            case "star_iron_ingot", "raw_star_iron", "iridium_ingot", "iridium_fragment" -> new CoreResponse(
                    ( "⟦secretfire.journal.t123⟧"
                            ),
                    "",
                    false
            );
            case "pyrite_ingot", "raw_pyrite", "volcanic_pyrite", "cosmic_ice", "cosmic_ice_shard",
                    "sulfur_dust", "sulfur_chunk", "sulfur_deposit" -> new CoreResponse(
                    ( "⟦secretfire.journal.t124⟧"
                            ),
                    "",
                    false
            );
            case "ember_lantern", "portable_lantern" -> new CoreResponse(
                    ( "⟦secretfire.journal.t125⟧"
                            ),
                    "SKETCH_PORTAL_GATE",
                    false
            );
            case "ember_compass", "polar_needle" -> {
                String compassSketch = t.inDeadEarth()
                        ? "SKETCH_ORIGIN_COMPASS_" + t.originDirectionSector()
                        : "";
                yield new CoreResponse(
                        ( "⟦secretfire.journal.t126⟧"
                                ),
                        compassSketch,
                        false
                );
            }
            case "kinetic_boots" -> new CoreResponse(
                    ( "⟦secretfire.journal.t127⟧"
                            ),
                    "",
                    false
            );
            case "thermic_cutter" -> new CoreResponse(
                    ( "⟦secretfire.journal.t128⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    false
            );
            case "tectonic_maul", "pressure_charge", "pressure_crystal" -> new CoreResponse(
                    ( "⟦secretfire.journal.t129⟧"
                            ),
                    "SKETCH_CRUSTACEAN_CHAIN",
                    false
            );
            case "inscribed_tablet" -> new CoreResponse(
                    ( "⟦secretfire.journal.t130⟧"
                            ),
                    "SKETCH_SMITH_VIGIL",
                    false
            );
            case "white_ward" -> new CoreResponse(
                    ( "⟦secretfire.journal.t131⟧"
                            ),
                    "SKETCH_SMITH_VIGIL",
                    false
            );
            case "cinder_crest" -> new CoreResponse(
                    ( "⟦secretfire.journal.t132⟧"
                            ),
                    "SKETCH_ELDUR_SEAL",
                    false
            );
            case "seal_emblem" -> new CoreResponse(
                    ( "⟦secretfire.journal.t133⟧"
                            ),
                    "SKETCH_SMITH_VIGIL",
                    false
            );
            case "commander_insignia" -> new CoreResponse(
                    ( "⟦secretfire.journal.t134⟧"
                            ),
                    "SKETCH_ELDUR_SEAL",
                    false
            );
            case "geothermal_core" -> new CoreResponse(
                    ( "⟦secretfire.journal.t135⟧"
                            ),
                    "SKETCH_RETURN_HEARTH",
                    false
            );
            case "field_heater", "chemical_heat_pack" -> new CoreResponse(
                    ( "⟦secretfire.journal.t136⟧"
                            ),
                    "SKETCH_THERMAL_SURVIVAL",
                    false
            );
            default -> new CoreResponse(
                    ( "⟦secretfire.journal.t137⟧"
                            ),
                    "",
                    false
            );
        };
    }

    private static CoreResponse buildLastDeathResponse(JournalTelemetry t, boolean tr) {
        if (t == null || !t.hasLastDeath()) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t138⟧"
                            ),
                    "",
                    false
            );
        }
        int dx = t.lastDeathX();
        int dy = t.lastDeathY();
        int dz = t.lastDeathZ();
        int dist = Math.round((float) Math.hypot(dx, dz));
        int sectorFromOrigin = JournalTelemetry.computeDirectionSectorFromOrigin(dx, dz);
        String dir = formatDirectionName(sectorFromOrigin, tr);
        return new CoreResponse(
                com.secretfire.text.Tx.m("secretfire.journal.last_fall", dx, dy, dz, dir, dist),
                "SKETCH_LAST_FALL",
                false
        );
    }

    private static boolean isFollowUpCue(String norm) {
        return containsWord(norm, "neden")
                || containsWord(norm, "niye")
                || norm.contains("nasil yani")
                || norm.contains("nasil oldu")
                || norm.contains("devam et")
                || containsWord(norm, "devam")
                || containsWord(norm, "detay")
                || containsWord(norm, "anlat")
                || norm.contains("sonra ne oldu")
                || containsWord(norm, "acikla")
                || containsWord(norm, "why")
                || norm.contains("how so")
                || norm.contains("what do you mean")
                || norm.contains("go on")
                || containsWord(norm, "continue")
                || norm.contains("more details")
                || containsWord(norm, "explain")
                || norm.contains("what happened next");
    }

    private static boolean isAckReaction(String norm) {
        return containsWord(norm, "tamam")
                || containsWord(norm, "anladim")
                || containsWord(norm, "peki")
                || containsWord(norm, "olur")
                || containsWord(norm, "ok")
                || containsWord(norm, "okay")
                || norm.contains("got it")
                || containsWord(norm, "understood")
                || containsWord(norm, "alright")
                || containsWord(norm, "fine");
    }

    private static boolean isHesitateReaction(String norm) {
        String trimmed = norm.trim();
        if ("?".equals(trimmed) || "??".equals(trimmed) || "???".equals(trimmed)
                || "..".equals(trimmed) || "...".equals(trimmed)) {
            return true;
        }
        return containsWord(trimmed, "hmm")
                || containsWord(trimmed, "hm")
                || containsWord(trimmed, "ee")
                || containsWord(trimmed, "yani")
                || "what".equals(trimmed)
                || "what?".equals(trimmed)
                || containsWord(trimmed, "huh");
    }

    private static CoreResponse buildFollowUpResponse(String lastTopic, int followUpCount, boolean tr) {
        if (followUpCount >= 1) {
            return new CoreResponse(
                    ( "⟦secretfire.journal.t139⟧" ),
                    "",
                    false
            );
        }
        return switch (lastTopic) {
            case "watchman", "tablets", "peace_ward" -> new CoreResponse(
                    ( "⟦secretfire.journal.t140⟧"
                            ),
                    "",
                    false
            );
            case "eldur" -> new CoreResponse(
                    ( "⟦secretfire.journal.t141⟧"
                            ),
                    "",
                    false
            );
            case "armor_combat", "endgame_forge" -> new CoreResponse(
                    ( "⟦secretfire.journal.t142⟧"
                            ),
                    "",
                    false
            );
            case "caldera" -> new CoreResponse(
                    ( "⟦secretfire.journal.t143⟧"
                            ),
                    "",
                    false
            );
            case "crew_history", "shelter3" -> new CoreResponse(
                    ( "⟦secretfire.journal.t144⟧"
                            ),
                    "",
                    false
            );
            case "planet9_lore", "expedition" -> new CoreResponse(
                    ( "⟦secretfire.journal.t145⟧"
                            ),
                    "",
                    false
            );
            case "diary_mechanic" -> new CoreResponse(
                    ( "⟦secretfire.journal.t146⟧"
                            ),
                    "",
                    false
            );
            case "stealth", "mob_crustacean", "mob_rockback", "mob_mite" -> new CoreResponse(
                    ( "⟦secretfire.journal.t147⟧"
                            ),
                    "",
                    false
            );
            default -> new CoreResponse(
                    ( "⟦secretfire.journal.t148⟧"
                            ),
                    "",
                    false
            );
        };
    }

    private static String formatDirectionName(int sector, boolean tr) {
        
            return switch (sector & 7) {
                case 0 -> "⟦secretfire.journal.t149⟧";
                case 1 -> "⟦secretfire.journal.t150⟧";
                case 2 -> "⟦secretfire.journal.t151⟧";
                case 3 -> "⟦secretfire.journal.t152⟧";
                case 4 -> "⟦secretfire.journal.t153⟧";
                case 5 -> "⟦secretfire.journal.t154⟧";
                case 6 -> "⟦secretfire.journal.t155⟧";
                default -> "⟦secretfire.journal.t156⟧";
            };
        
    }

    private static String normalizeForMatch(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String pre = input
                .replace('İ', 'i')
                .replace('I', 'ı')
                .replace("\u0307", "");
        String lower = pre.toLowerCase(Locale.ROOT);
        return lower
                .replace('ç', 'c')
                .replace('ğ', 'g')
                .replace('ı', 'i')
                .replace('ö', 'o')
                .replace('ş', 's')
                .replace('ü', 'u')
                .replace('â', 'a')
                .replace('î', 'i')
                .replace('û', 'u');
    }
}
