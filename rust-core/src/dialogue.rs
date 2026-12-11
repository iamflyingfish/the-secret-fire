use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

use crate::commands::ModCommand;
use crate::eclipse::{is_eclipse_confrontation_ready, resolve_silence_eclipse};
use crate::state::{
    bond_tier, get_cosmic_vow, get_discovered_tablet_count, get_rekindled_count, grace_registry,
    has_heard_distant_pulse, has_visited_dead_earth, holds_rift_seal, increment_cold_surrender_deaths,
    increment_lantern_extinguished, is_main_hearth_rekindled,
    is_relay_tablet_discovered, is_silence_eclipse_cleared, is_tyrant_defeated,
    is_watchman_defeated, is_watchman_killed_before_truth, is_watchman_unlocked_via_tethers,
    knows_ninth_planet_truth, lock_or_recover, BondTier, EmberPhase, EmberState, FireKey,
};
use crate::{
    begin_cosmic_effects, direction_horizon_turkish, emit_fire_burst, emit_guidance_beam,
    emit_wrath_flames, push_horror_whisper_cue, push_roaring_fire_sounds, push_sound,
    push_whisper_cmd, GRACE_DURATION_TICKS, TRIAL_DURATION_TICKS,
};

pub struct OpeningContext<'a> {
    pub player_uuid: &'a str,
    pub player_name: &'a str,
    pub health_ratio: f32,
    pub lantern_charge: i32, // -1: fener yok, 0..=100: şarj yüzdesi
    pub is_night: bool,
    pub is_raining: bool,
    pub cosmic_vow: String,
    pub tyrant_defeated: bool,
    pub bond_score: i32,
    pub world_time: i64,
}

#[derive(Debug, Clone, Copy)]
pub struct TargetHint {
    pub found: bool,
    pub dx: f64,
    pub dy: f64,
    pub dz: f64,
}

impl TargetHint {
    pub fn none() -> Self {
        Self {
            found: false,
            dx: 0.0,
            dy: 0.0,
            dz: 0.0,
        }
    }
}

pub struct CommunionContext<'a> {
    pub key: FireKey,
    pub player_uuid: &'a str,
    pub player_name: &'a str,
    pub player_health: f32,
    pub player_max_health: f32,
    pub health_ratio: f32,
    pub is_raining: bool,
    pub is_night: bool,
    pub lantern_state: i32, // -1: fener yok, 0: boş (0), 1: kısmi (1-99), 2: dolu (100)
    pub is_remote: bool,
    pub bond_score: i32,
    pub world_time: i64,
    pub question: &'a str,
    pub ancient_city: TargetHint,
    pub stronghold: TargetHint,
    pub valuable_ore: TargetHint,
    pub player_x: f64,
    pub player_z: f64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum QueryIntent {
    Origin,
    RelaySilence,
    OrbitalTransit,
    DeadEarthAscension,
    DivinationAncientCity,
    DivinationStronghold,
    DivinationOre,
    DivinationAny,
    LanternAction,
    EquipWhiteFlameGrace,
    Trial,
    PowerOrGrace,
    Darkness,
    Leave,
    Greeting,
    Freeform,
}

/// Normalizes Turkish characters cleanly (including 'İ' -> 'i' without combining dot, 'I' -> 'ı').
pub fn normalize_turkish_query(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    for ch in raw.chars() {
        match ch {
            'İ' => out.push('i'),
            'I' => out.push('ı'),
            '\u{0307}' => {}
            _ => {
                for lc in ch.to_lowercase() {
                    out.push(lc);
                }
            }
        }
    }
    out
}

fn contains_any(haystack_tr: &str, haystack_en: &str, needles: &[&str]) -> bool {
    needles
        .iter()
        .any(|needle| haystack_tr.contains(needle) || haystack_en.contains(needle))
}

fn score_keywords(haystack_tr: &str, haystack_en: &str, weighted_terms: &[(&str, i32)]) -> i32 {
    weighted_terms
        .iter()
        .filter(|(term, _)| haystack_tr.contains(*term) || haystack_en.contains(*term))
        .map(|(_, weight)| *weight)
        .sum()
}

/// Evaluates Turkish and English communion queries with weighted utility considerations rather than
/// brittle first-match order, preventing compound phrases from being shadowed.
fn classify_intent(raw_question: &str) -> QueryIntent {
    let trimmed = raw_question.trim();
    match trimmed {
        "__PRESET_ORIGIN__" => return QueryIntent::Origin,
        "__PRESET_STRUCTURES__" => return QueryIntent::DivinationAny,
        "__PRESET_LANTERN_ACTION__" => return QueryIntent::LanternAction,
        "__PRESET_EQUIP_GRACE__" => return QueryIntent::EquipWhiteFlameGrace,
        "__PRESET_TRIAL__" => return QueryIntent::Trial,
        "__PRESET_ORBITAL_TRANSIT__" => return QueryIntent::OrbitalTransit,
        "__PRESET_LEAVE__" => return QueryIntent::Leave,
        _ => {}
    }

    let q_tr = normalize_turkish_query(trimmed);
    let q_en = trimmed.to_lowercase();

    let candidates: [(QueryIntent, i32); 15] = [
        (
            QueryIntent::RelaySilence,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("işaret rölesi", 12),
                    ("isaret rolesi", 12),
                    ("röle", 10),
                    ("role", 8),
                    ("kurtarma kapsülü", 12),
                    ("kurtarma kapsulu", 12),
                    ("kapsül", 9),
                    ("kapsul", 9),
                    ("yontulmuş enkaz", 12),
                    ("yontulmus enkaz", 12),
                    ("mühür amblemi", 12),
                    ("muhur amblemi", 12),
                    ("amblem", 10),
                    ("signal relay", 12),
                    ("relay", 10),
                    ("escape pod", 12),
                    ("capsule", 9),
                    ("pod", 9),
                    ("carved wreckage", 12),
                    ("wreckage", 10),
                    ("seal emblem", 12),
                    ("emblem", 10),
                ],
            ),
        ),
        (
            QueryIntent::OrbitalTransit,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("gezegene geçmek", 15),
                    ("gezegene gecmek", 15),
                    ("dünyaya dönmek", 15),
                    ("dunyaya donmek", 15),
                    ("9. gezegene git", 14),
                    ("ana dünyaya dön", 14),
                    ("ana dunyaya don", 14),
                    ("yörünge yarığı aç", 14),
                    ("yorunge yarigi ac", 14),
                    ("yolculuk başlat", 12),
                    ("yolculuk baslat", 12),
                    ("go to the planet", 15),
                    ("travel to the planet", 15),
                    ("return to the world", 15),
                    ("return home", 14),
                    ("go to the 9th planet", 14),
                    ("go to the ninth planet", 14),
                    ("return to the overworld", 14),
                    ("open orbital rift", 14),
                    ("orbital rift", 12),
                    ("orbital transit", 14),
                    ("begin journey", 12),
                    ("start journey", 12),
                ],
            ),
        ),
        (
            QueryIntent::DeadEarthAscension,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("ölü toprak", 8),
                    ("olu toprak", 8),
                    ("dokuzuncu gezegen", 8),
                    ("9. gezegen", 8),
                    ("dış yörünge", 8),
                    ("dis yorunge", 8),
                    ("dokuzuncu yörünge", 8),
                    ("dokuzuncu yorunge", 8),
                    ("ana ocak", 8),
                    ("eski nöbetçi", 8),
                    ("eski nobetci", 8),
                    ("uyanmış ocak", 7),
                    ("uyanmis ocak", 7),
                    ("göğe yüksel", 7),
                    ("goge yuksel", 7),
                    ("yükseliş", 6),
                    ("yukselis", 6),
                    ("geldiğin yer", 6),
                    ("geldigin yer", 6),
                    ("uyu", 6),
                    ("uyku", 6),
                    ("göğe", 4),
                    ("goge", 4),
                    ("tablet", 7),
                    ("bazalt tablet", 8),
                    ("yardım çağrısı", 8),
                    ("yardim cagrisi", 8),
                    ("çekirdek kapsülü", 8),
                    ("cekirdek kapsulu", 8),
                    ("gözlemevi", 6),
                    ("gozlemevi", 6),
                    ("kapsül", 7),
                    ("kapsul", 7),
                    ("indüksiyon", 8),
                    ("induksiyon", 8),
                    ("ısı kalkanı", 7),
                    ("isi kalkani", 7),
                    ("fırlatma rayı", 7),
                    ("firlatma rayi", 7),
                    ("demirhane", 6),
                    ("neden saldırdı", 7),
                    ("neden saldirdi", 7),
                    ("elçi", 6),
                    ("elci", 6),
                    ("sinyal sessizliği", 8),
                    ("sinyal sessizligi", 8),
                    ("sinyal", 6),
                    ("gök kalkanı", 8),
                    ("gok kalkani", 8),
                    ("gök mührü", 7),
                    ("gok muhru", 7),
                    ("nabız", 5),
                    ("nabiz", 5),
                    ("dead earth", 8),
                    ("ninth planet", 8),
                    ("9th planet", 8),
                    ("outer orbit", 8),
                    ("ninth orbit", 8),
                    ("main hearth", 8),
                    ("old watchman", 8),
                    ("watchman", 7),
                    ("awakened hearth", 7),
                    ("ascend", 7),
                    ("ascension", 6),
                    ("where you came from", 6),
                    ("sleep", 6),
                    ("basalt tablet", 8),
                    ("distress call", 8),
                    ("core pod", 8),
                    ("observatory", 6),
                    ("induction", 8),
                    ("heat shield", 7),
                    ("launch rail", 7),
                    ("forge", 6),
                    ("why did it attack", 7),
                    ("envoy", 6),
                    ("emissary", 6),
                    ("signal silence", 8),
                    ("signal", 6),
                    ("sky shield", 8),
                    ("sky seal", 7),
                    ("pulse", 5),
                ],
            ),
        ),
        (
            QueryIntent::LanternAction,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("seyyar fener", 6),
                    ("ateşinden besle", 5),
                    ("atesinden besle", 5),
                    ("fener", 4),
                    ("doldur", 3),
                    ("şarj", 3),
                    ("sarj", 3),
                    ("lamba", 3),
                    ("portable lantern", 6),
                    ("feed from your fire", 5),
                    ("lantern", 4),
                    ("refill", 3),
                    ("recharge", 3),
                    ("charge", 3),
                    ("lamp", 3),
                ],
            ),
        ),
        (
            QueryIntent::Leave,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("sessizliğe çekil", 6),
                    ("sessizlige cekil", 6),
                    ("hoşçakal", 5),
                    ("hoscakal", 5),
                    ("ayrıl", 4),
                    ("ayril", 4),
                    ("vedala", 4),
                    ("kapat", 4),
                    ("çık", 3),
                    ("cik", 3),
                    ("exit", 4),
                    ("quit", 4),
                    ("withdraw into silence", 6),
                    ("farewell", 5),
                    ("goodbye", 5),
                    ("bye", 4),
                    ("leave", 4),
                    ("part ways", 4),
                    ("close", 4),
                ],
            ),
        ),
        (
            QueryIntent::Trial,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("imtihan", 5),
                    ("sınanmak", 5),
                    ("sinanmak", 5),
                    ("düello", 4),
                    ("duello", 4),
                    ("sına", 4),
                    ("sina", 4),
                    ("gazap", 4),
                    ("test", 3),
                    ("kılıç", 3),
                    ("kilic", 3),
                    ("savaş", 3),
                    ("savas", 3),
                    ("trial", 5),
                    ("be tested", 5),
                    ("duel", 4),
                    ("wrath", 4),
                    ("sword", 3),
                    ("battle", 3),
                    ("fight", 3),
                    ("challenge", 4),
                ],
            ),
        ),
        (
            QueryIntent::DivinationOre,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("elmas", 4),
                    ("netherite", 5),
                    ("maden", 4),
                    ("cevher", 4),
                    ("damar", 3),
                    ("kalıntı", 4),
                    ("kalinti", 4),
                    ("değerli", 3),
                    ("degerli", 3),
                    ("zümrüt", 4),
                    ("zumrut", 4),
                    ("altın", 3),
                    ("altin", 3),
                    ("diamond", 4),
                    ("ore", 4),
                    ("vein", 3),
                    ("debris", 4),
                    ("valuable", 3),
                    ("emerald", 4),
                    ("gold", 3),
                    ("mineral", 4),
                ],
            ),
        ),
        (
            QueryIntent::DivinationStronghold,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("stronghold", 6),
                    ("kale", 4),
                    ("geçit", 4),
                    ("gecit", 4),
                    ("portal", 4),
                    ("end ", 4),
                    ("fortress", 4),
                    ("gate", 4),
                    ("end portal", 6),
                ],
            ),
        ),
        (
            QueryIntent::DivinationAncientCity,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("antik kent", 7),
                    ("antik şehir", 7),
                    ("antik sehir", 7),
                    ("antik", 4),
                    ("kent", 4),
                    ("şehir", 4),
                    ("sehir", 4),
                    ("harabe", 4),
                    ("sculk", 4),
                    ("ancient city", 7),
                    ("ancient", 4),
                    ("city", 4),
                    ("ruin", 4),
                ],
            ),
        ),
        (
            QueryIntent::DivinationAny,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("yapı", 3),
                    ("yapi", 3),
                    ("göster", 2),
                    ("goster", 2),
                    ("nerede", 2),
                    ("yol", 2),
                    ("hazine", 3),
                    ("bul", 2),
                    ("rehber", 3),
                    ("structure", 3),
                    ("show", 2),
                    ("where", 2),
                    ("path", 2),
                    ("way", 2),
                    ("treasure", 3),
                    ("find", 2),
                    ("guide", 3),
                ],
            ),
        ),
        (
            QueryIntent::Origin,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("evrenin sırrı", 6),
                    ("evrenin sirri", 6),
                    ("gizli ateş", 5),
                    ("gizli ates", 5),
                    ("ilk kıvılcım", 5),
                    ("ilk kivilcim", 5),
                    ("sönmeyen alev", 5),
                    ("sonmeyen alev", 5),
                    ("yaratılış", 5),
                    ("yaratilis", 5),
                    ("kimsin", 5),
                    ("nesin", 5),
                    ("köken", 5),
                    ("koken", 5),
                    ("nereden", 4),
                    ("adın", 4),
                    ("adin", 4),
                    ("hikaye", 4),
                    ("neden", 2),
                    ("secret of the universe", 6),
                    ("secret fire", 5),
                    ("first spark", 5),
                    ("undying flame", 5),
                    ("imperishable flame", 5),
                    ("creation", 5),
                    ("who are you", 5),
                    ("what are you", 5),
                    ("origin", 5),
                    ("where are you from", 4),
                    ("your name", 4),
                    ("story", 4),
                    ("lore", 4),
                    ("why", 2),
                ],
            ),
        ),
        (
            QueryIntent::PowerOrGrace,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("ilk bağ", 5),
                    ("ilk bag", 5),
                    ("ak siper", 5),
                    ("lütuf", 4),
                    ("lutuf", 4),
                    ("kutsama", 4),
                    ("güç", 4),
                    ("guc", 4),
                    ("şifa", 4),
                    ("sifa", 4),
                    ("iyileş", 4),
                    ("iyiles", 4),
                    ("can", 3),
                    ("koru", 3),
                    ("siper", 3),
                    ("kalkan", 3),
                    ("first bond", 5),
                    ("white ward", 5),
                    ("white aegis", 5),
                    ("grace", 4),
                    ("blessing", 4),
                    ("power", 4),
                    ("strength", 4),
                    ("heal", 4),
                    ("health", 3),
                    ("protect", 3),
                    ("ward", 3),
                    ("shield", 3),
                ],
            ),
        ),
        (
            QueryIntent::Darkness,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("gölge izi", 6),
                    ("golge izi", 6),
                    ("karartı tortusu", 6),
                    ("kararti tortusu", 6),
                    ("karartı", 5),
                    ("kararti", 5),
                    ("büyük soğuk", 6),
                    ("buyuk soguk", 6),
                    ("sessizlik", 5),
                    ("tutulma", 5),
                    ("karanlık", 4),
                    ("karanlik", 4),
                    ("korku", 4),
                    ("kabus", 4),
                    ("ölüm", 4),
                    ("olum", 4),
                    ("ruh", 3),
                    ("fısıltı", 3),
                    ("fisilti", 3),
                    ("shadow trace", 6),
                    ("darkness residue", 6),
                    ("gloom", 5),
                    ("great cold", 6),
                    ("silence", 5),
                    ("eclipse", 5),
                    ("darkness", 4),
                    ("dark", 4),
                    ("fear", 4),
                    ("nightmare", 4),
                    ("death", 4),
                    ("spirit", 3),
                    ("soul", 3),
                    ("whisper", 3),
                ],
            ),
        ),
        (
            QueryIntent::Greeting,
            score_keywords(
                &q_tr,
                &q_en,
                &[
                    ("merhaba", 4),
                    ("selam", 4),
                    ("nasılsın", 4),
                    ("nasilsin", 4),
                    ("hello", 4),
                    ("hi ", 4),
                    ("greetings", 4),
                    ("how are you", 4),
                ],
            ),
        ),
        (QueryIntent::Freeform, 1),
    ];

    let mut best_intent = QueryIntent::Freeform;
    let mut best_score = 0;
    for (intent, score) in candidates {
        if score > best_score {
            best_score = score;
            best_intent = intent;
        }
    }
    best_intent
}

fn intent_memory_key(intent: QueryIntent, lantern_state: i32) -> String {
    match intent {
        QueryIntent::Origin => "origin".to_string(),
        QueryIntent::RelaySilence => "relay_silence".to_string(),
        QueryIntent::OrbitalTransit => "orbital_transit".to_string(),
        QueryIntent::DeadEarthAscension => "dead_earth_ascension".to_string(),
        QueryIntent::DivinationAncientCity => "div_city".to_string(),
        QueryIntent::DivinationStronghold => "div_stronghold".to_string(),
        QueryIntent::DivinationOre => "div_ore".to_string(),
        QueryIntent::DivinationAny => "div_any".to_string(),
        QueryIntent::LanternAction => format!("lantern:{lantern_state}"),
        QueryIntent::EquipWhiteFlameGrace => "equip_grace".to_string(),
        QueryIntent::Trial => "trial".to_string(),
        QueryIntent::PowerOrGrace => "power_grace".to_string(),
        QueryIntent::Darkness => "darkness".to_string(),
        QueryIntent::Leave => "leave".to_string(),
        QueryIntent::Greeting => "greeting".to_string(),
        QueryIntent::Freeform => "freeform".to_string(),
    }
}

fn pick_unique_line(
    ember: &mut EmberState,
    candidates: &[(&'static str, String)],
    entropy: u64,
) -> String {
    debug_assert!(!candidates.is_empty());
    let len = candidates.len();
    let offset = (entropy as usize) % len;

    // 1. Prefer candidates not spoken in the last 12 lines
    for i in 0..len {
        let idx = (offset + i) % len;
        let (id, ref text) = candidates[idx];
        if ember.recency_index(id).is_none() {
            ember.record_dialogue_id(id);
            return text.clone();
        }
    }

    // 2. Strictly avoid any candidate in the last 6 spoken dialogue IDs if possible
    for i in 0..len {
        let idx = (offset + i) % len;
        let (id, ref text) = candidates[idx];
        if !ember.is_in_last_n(id, 6) {
            ember.record_dialogue_id(id);
            return text.clone();
        }
    }

    // 3. Fallback: pick the one spoken longest ago (never the immediately preceding line if len > 1)
    let mut best_idx = 0usize;
    let mut oldest_pos = usize::MAX;
    for i in 0..len {
        let idx = (offset + i) % len;
        let pos = ember.recency_index(candidates[idx].0).unwrap_or(0);
        if pos < oldest_pos {
            oldest_pos = pos;
            best_idx = idx;
        }
    }
    let (chosen_id, ref chosen_text) = candidates[best_idx];
    ember.record_dialogue_id(chosen_id);
    chosen_text.clone()
}

/// Context-prioritized intelligent opening greeting for Communion:
/// Checks health_ratio (< 35%), lantern_charge (< 15%), storm/rain, cosmic_vow, and tyrant_defeated
/// before falling back to night/tier greetings, using anti-repeat memory of the last 6+ IDs.
pub fn select_contextual_opening_greeting(
    ember: &mut EmberState,
    ctx: &OpeningContext<'_>,
) -> String {
    let nick = if ctx.player_name.trim().is_empty() {
        "Yolcu"
    } else {
        ctx.player_name.trim()
    };
    let entropy = (ctx.world_time.unsigned_abs())
        .wrapping_add(ember.whisper_seed.wrapping_mul(37))
        .wrapping_add(ember.recent_dialogue_ids.len() as u64 * 13);

    let mut priority_pool: Vec<(&'static str, String)> = Vec::new();

    // Compound Priority: Wounded + near-empty lantern
    if ctx.health_ratio > 0.0 && ctx.health_ratio < 0.35 && ctx.lantern_charge >= 0 && ctx.lantern_charge < 15 {
        priority_pool.push((
            "open_injured_lantern_1",
            format!("⟦secretfire.fire.t001¦{nick}⟧"),
        ));
    }

    // Priority 1: Wounded player (health_ratio < 0.35)
    if ctx.health_ratio > 0.0 && ctx.health_ratio < 0.35 {
        priority_pool.push((
            "open_injured_1",
            format!("⟦secretfire.fire.t002¦{nick}⟧"),
        ));
        priority_pool.push((
            "open_injured_2",
            format!("⟦secretfire.fire.t003¦{nick}⟧"),
        ));
        priority_pool.push((
            "open_injured_3",
            "⟦secretfire.fire.t004⟧".to_string(),
        ));
    }

    // Priority 2: Low lantern charge (0 <= lantern_charge < 15)
    if ctx.lantern_charge >= 0 && ctx.lantern_charge < 15 {
        priority_pool.push((
            "open_lantern_low_1",
            format!("⟦secretfire.fire.t005¦{nick}⟧"),
        ));
        priority_pool.push((
            "open_lantern_low_2",
            "⟦secretfire.fire.t006⟧".to_string(),
        ));
        priority_pool.push((
            "open_lantern_low_3",
            "⟦secretfire.fire.t007⟧".to_string(),
        ));
    }

    // Priority 3: Storm / rain outside
    if ctx.is_raining {
        priority_pool.push((
            "open_storm_1",
            format!("⟦secretfire.fire.t008¦{nick}⟧"),
        ));
        priority_pool.push((
            "open_storm_2",
            "⟦secretfire.fire.t009⟧".to_string(),
        ));
        priority_pool.push((
            "open_storm_3",
            "⟦secretfire.fire.t010⟧".to_string(),
        ));
    }

    // Priority 4: Tyrant / Prototype #1 defeated or active Cosmic Vow wisdom
    let tyrant_won = ctx.tyrant_defeated || is_tyrant_defeated(ctx.player_uuid);
    let title_prefix = format!("{nick}, ");
    if tyrant_won {
        priority_pool.push((
            "open_tyrant_1",
            format!("⟦secretfire.fire.t011¦{title_prefix}⟧"),
        ));
        priority_pool.push((
            "open_tyrant_2",
            format!("⟦secretfire.fire.t012¦{title_prefix}⟧"),
        ));
    }

    let rekindled_altars = get_rekindled_count();
    let tablet_count = get_discovered_tablet_count();
    let knows_truth = knows_ninth_planet_truth();
    let killed_before_truth = is_watchman_killed_before_truth();
    if bond_tier(ctx.bond_score) == BondTier::EmberBearer {
        if is_main_hearth_rekindled() {
            if !tyrant_won {
                priority_pool.push((
                    "open_finale_call",
                    format!("⟦secretfire.fire.t013¦{title_prefix}⟧"),
                ));
            }
            if killed_before_truth && !is_watchman_unlocked_via_tethers() {
                priority_pool.push((
                    "open_main_hearth_remorse",
                    format!("⟦secretfire.fire.t014¦{nick}⟧"),
                ));
            } else {
                priority_pool.push((
                    "open_main_hearth_1",
                    format!("⟦secretfire.fire.t015¦{title_prefix}⟧"),
                ));
                priority_pool.push((
                    "open_main_hearth_2",
                    format!("⟦secretfire.fire.t016¦{title_prefix}⟧"),
                ));
            }
        } else if is_watchman_defeated() {
            if killed_before_truth && tablet_count > 0 {
                priority_pool.push((
                    "open_watchman_remorse",
                    format!("⟦secretfire.fire.t017¦{title_prefix}⟧"),
                ));
            } else if knows_truth {
                priority_pool.push((
                    "open_watchman_truth_done",
                    format!("⟦secretfire.fire.t018¦{title_prefix}⟧"),
                ));
            } else {
                priority_pool.push((
                    "open_watchman_done",
                    format!("⟦secretfire.fire.t019¦{title_prefix}⟧"),
                ));
            }
        } else if knows_truth {
            // Post-Tablet #3: stop calling Watchman an enemy/usurper; voice becomes sparser & quieter.
            priority_pool.push((
                "open_truth_awakened_1",
                format!("⟦secretfire.fire.t020¦{title_prefix}⟧"),
            ));
        } else if tablet_count > 0 {
            priority_pool.push((
                "open_tablets_stirring",
                format!("⟦secretfire.fire.t021¦{title_prefix}⟧"),
            ));
        } else if has_visited_dead_earth() {
            priority_pool.push((
                "open_visited_dead_earth",
                format!("⟦secretfire.fire.t022¦{title_prefix}⟧"),
            ));
        } else {
            priority_pool.push((
                "open_ascension_call_1",
                format!("⟦secretfire.fire.t023¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_ascension_call_2",
                format!("⟦secretfire.fire.t024¦{nick}⟧"),
            ));
        }
    } else if has_heard_distant_pulse() {
        priority_pool.push((
            "open_mid_distant_pulse",
            format!("⟦secretfire.fire.t025¦{title_prefix}⟧"),
        ));
    } else if is_relay_tablet_discovered() {
        priority_pool.push((
            "open_mid_relay_read",
            format!("⟦secretfire.fire.t026¦{title_prefix}⟧"),
        ));
    }

        if is_eclipse_confrontation_ready() {
            priority_pool.push((
                "open_eclipse_confront",
                format!("⟦secretfire.fire.t027¦{title_prefix}⟧"),
            ));
        } else if is_silence_eclipse_cleared() {
        priority_pool.push((
            "open_eclipse_cleared",
            format!("⟦secretfire.fire.t028¦{title_prefix}⟧"),
        ));
    }

    let vow = if !ctx.cosmic_vow.is_empty() {
        ctx.cosmic_vow.clone()
    } else {
        get_cosmic_vow(ctx.player_uuid)
    };
    match vow.as_str() {
        "protector" => {
            priority_pool.push((
                "open_vow_protector_1",
                format!("⟦secretfire.fire.t029¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_vow_protector_2",
                "⟦secretfire.fire.t030⟧".to_string(),
            ));
        }
        "seeker" => {
            priority_pool.push((
                "open_vow_seeker_1",
                format!("⟦secretfire.fire.t031¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_vow_seeker_2",
                "⟦secretfire.fire.t032⟧".to_string(),
            ));
        }
        "wanderer" => {
            priority_pool.push((
                "open_vow_wanderer_1",
                format!("⟦secretfire.fire.t033¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_vow_wanderer_2",
                "⟦secretfire.fire.t034⟧".to_string(),
            ));
        }
        _ => {}
    }

    // If any contextual priority lines exist and at least one wasn't in the last 6 spoken lines, pick from priority_pool!
    if !priority_pool.is_empty()
        && priority_pool.iter().any(|(id, _)| !ember.is_in_last_n(id, 6))
    {
        return pick_unique_line(ember, &priority_pool, entropy);
    }

    // General atmospheric & bond-tier pool (combine with priority_pool so anti-repeat has a deep 8+ line pool)
    if rekindled_altars >= 2 && !is_silence_eclipse_cleared() {
        priority_pool.push((
            "open_altars_progress",
            format!("⟦secretfire.fire.t035¦{title_prefix}¦{rekindled_altars}⟧"),
        ));
    }
    if ctx.is_night {
        priority_pool.push((
            "open_night_1",
            format!("⟦secretfire.fire.t036¦{nick}⟧"),
        ));
        priority_pool.push((
            "open_night_2",
            "⟦secretfire.fire.t037⟧".to_string(),
        ));
    }

    match bond_tier(ctx.bond_score) {
        BondTier::EmberBearer => {
            priority_pool.push((
                "open_bearer_1",
                format!("⟦secretfire.fire.t038¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_bearer_2",
                format!("⟦secretfire.fire.t039¦{nick}⟧"),
            ));
        }
        BondTier::Companion => {
            priority_pool.push((
                "open_comp_1",
                format!("⟦secretfire.fire.t040¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_comp_2",
                "⟦secretfire.fire.t041⟧".to_string(),
            ));
        }
        _ => {
            priority_pool.push((
                "open_stranger_1",
                format!("⟦secretfire.fire.t042¦{nick}⟧"),
            ));
            priority_pool.push((
                "open_stranger_2",
                "⟦secretfire.fire.t043⟧".to_string(),
            ));
            priority_pool.push((
                "open_stranger_3",
                "⟦secretfire.fire.t044⟧".to_string(),
            ));
            priority_pool.push((
                "open_stranger_4",
                format!("⟦secretfire.fire.t045¦{nick}⟧"),
            ));
        }
    }

    pick_unique_line(ember, &priority_pool, entropy)
}

fn select_divination_target(intent: QueryIntent, ctx: &CommunionContext<'_>) -> Option<(TargetHint, &'static str)> {
    match intent {
        QueryIntent::DivinationOre => {
            ctx.valuable_ore.found.then_some((ctx.valuable_ore, "⟦secretfire.fire.t046⟧"))
        }
        QueryIntent::DivinationStronghold => {
            ctx.stronghold.found.then_some((ctx.stronghold, "⟦secretfire.fire.t047⟧"))
        }
        QueryIntent::DivinationAncientCity => {
            ctx.ancient_city.found.then_some((ctx.ancient_city, "⟦secretfire.fire.t048⟧"))
        }
        QueryIntent::DivinationAny => {
            if ctx.valuable_ore.found {
                Some((ctx.valuable_ore, "⟦secretfire.fire.t046⟧"))
            } else if ctx.ancient_city.found {
                Some((ctx.ancient_city, "⟦secretfire.fire.t048⟧"))
            } else if ctx.stronghold.found {
                Some((ctx.stronghold, "⟦secretfire.fire.t047⟧"))
            } else {
                None
            }
        }
        _ => None,
    }
}

fn effective_health_ratio(ctx: &CommunionContext<'_>) -> f32 {
    if ctx.health_ratio > 0.0 {
        ctx.health_ratio.clamp(0.0, 1.0)
    } else if ctx.player_max_health > 0.0 {
        (ctx.player_health / ctx.player_max_health).clamp(0.0, 1.0)
    } else {
        1.0
    }
}

fn pick_repeat_once_remark(ember: &mut EmberState, entropy: u64) -> String {
    let candidates = [
        (
            "repeat1_1",
            "⟦secretfire.fire.t049⟧".to_string(),
        ),
        (
            "repeat1_2",
            "⟦secretfire.fire.t050⟧".to_string(),
        ),
        (
            "repeat1_3",
            "⟦secretfire.fire.t051⟧".to_string(),
        ),
    ];
    pick_unique_line(ember, &candidates, entropy)
}

fn pick_repeat_warn_line(ember: &mut EmberState, entropy: u64) -> String {
    let candidates = [
        (
            "repeat2_1",
            "⟦secretfire.fire.t052⟧".to_string(),
        ),
        (
            "repeat2_2",
            "⟦secretfire.fire.t053⟧".to_string(),
        ),
        (
            "repeat2_3",
            "⟦secretfire.fire.t054⟧".to_string(),
        ),
    ];
    pick_unique_line(ember, &candidates, entropy)
}

fn build_origin_reply(ember: &mut EmberState, ctx: &CommunionContext<'_>, tier: BondTier, nick: &str, injured: bool, entropy: u64) -> String {
    let mut pool: Vec<(&'static str, String)> = Vec::new();

    if tier == BondTier::EmberBearer && is_main_hearth_rekindled() {
        if is_watchman_killed_before_truth() && get_discovered_tablet_count() > 0 {
            pool.push((
                "origin_finale_remorse",
                format!("⟦secretfire.fire.t055¦{nick}⟧"),
            ));
        } else {
            pool.push((
                "origin_finale_1",
                format!("⟦secretfire.fire.t056¦{nick}⟧"),
            ));
        }
    } else if tier == BondTier::EmberBearer {
        if knows_ninth_planet_truth() {
            pool.push((
                "origin_truth_beacon",
                format!("⟦secretfire.fire.t057¦{nick}⟧"),
            ));
        } else {
            pool.push((
                "origin_bearer_dead_earth",
                format!("⟦secretfire.fire.t058¦{nick}⟧"),
            ));
        }
        pool.push((
            "origin_bearer_1",
            format!("⟦secretfire.fire.t059¦{nick}⟧"),
        ));
        pool.push((
            "origin_bearer_2",
            "⟦secretfire.fire.t060⟧".to_string(),
        ));
    } else if is_relay_tablet_discovered() {
        pool.push((
            "origin_relay_evasive",
            "⟦secretfire.fire.t061⟧".to_string(),
        ));
        pool.push((
            "origin_base_2",
            "⟦secretfire.fire.t062⟧".to_string(),
        ));
    } else {
        pool.push((
            "origin_base_1",
            "⟦secretfire.fire.t063⟧".to_string(),
        ));
        pool.push((
            "origin_base_2",
            "⟦secretfire.fire.t064⟧".to_string(),
        ));
        pool.push((
            "origin_base_3",
            "⟦secretfire.fire.t065⟧".to_string(),
        ));
        pool.push((
            "origin_base_4",
            "⟦secretfire.fire.t066⟧".to_string(),
        ));
    }

    if ctx.is_night {
        pool.push((
            "origin_night_1",
            "⟦secretfire.fire.t067⟧".to_string(),
        ));
    }
    if ctx.is_raining {
        pool.push((
            "origin_rain_1",
            "⟦secretfire.fire.t068⟧".to_string(),
        ));
    }
    if injured {
        pool.push((
            "origin_injured_1",
            "⟦secretfire.fire.t069⟧".to_string(),
        ));
    }
    if ctx.lantern_state == 0 && !ctx.is_remote {
        pool.push((
            "origin_lantern_empty",
            "⟦secretfire.fire.t070⟧".to_string(),
        ));
    }

    push_vow_memory_lines(&mut pool, ctx.player_uuid, "origin");

    pick_unique_line(ember, &pool, entropy)
}

fn push_vow_memory_lines(
    pool: &mut Vec<(&'static str, String)>,
    player_uuid: &str,
    scope: &str,
) {
    match get_cosmic_vow(player_uuid).as_str() {
        "protector" => {
            if scope == "origin" {
                pool.push((
                    "vow_origin_protector",
                    "⟦secretfire.fire.t071⟧".to_string(),
                ));
            } else {
                pool.push((
                    "vow_mem_protector",
                    "⟦secretfire.fire.t072⟧".to_string(),
                ));
            }
        }
        "seeker" => {
            if scope == "origin" {
                pool.push((
                    "vow_origin_seeker",
                    "⟦secretfire.fire.t073⟧".to_string(),
                ));
            } else {
                pool.push((
                    "vow_mem_seeker",
                    "⟦secretfire.fire.t074⟧".to_string(),
                ));
            }
        }
        "wanderer" => {
            if scope == "origin" {
                pool.push((
                    "vow_origin_wanderer",
                    "⟦secretfire.fire.t075⟧".to_string(),
                ));
            } else {
                pool.push((
                    "vow_mem_wanderer",
                    "⟦secretfire.fire.t076⟧".to_string(),
                ));
            }
        }
        _ => {}
    }
}

fn build_darkness_reply(ember: &mut EmberState, ctx: &CommunionContext<'_>, injured: bool, entropy: u64) -> String {
    let mut pool: Vec<(&'static str, String)> = Vec::new();
    if ctx.is_night {
        pool.push((
            "dark_night_1",
            "⟦secretfire.fire.t077⟧".to_string(),
        ));
        pool.push((
            "dark_night_2",
            "⟦secretfire.fire.t078⟧".to_string(),
        ));
    } else {
        pool.push((
            "dark_day_1",
            "⟦secretfire.fire.t079⟧".to_string(),
        ));
        pool.push((
            "dark_day_2",
            "⟦secretfire.fire.t080⟧".to_string(),
        ));
    }
    if ctx.is_raining {
        pool.push((
            "dark_rain_1",
            "⟦secretfire.fire.t081⟧".to_string(),
        ));
    }
    if injured {
        pool.push((
            "dark_injured_1",
            "⟦secretfire.fire.t082⟧".to_string(),
        ));
    }
    pick_unique_line(ember, &pool, entropy)
}

fn build_power_grace_reply(ember: &mut EmberState, ctx: &CommunionContext<'_>, has_grace: bool, injured: bool, entropy: u64) -> String {
    let mut pool: Vec<(&'static str, String)> = Vec::new();
    if has_grace {
        pool.push((
            "grace_active_1",
            "⟦secretfire.fire.t083⟧".to_string(),
        ));
        pool.push((
            "grace_active_2",
            "⟦secretfire.fire.t084⟧".to_string(),
        ));
    } else if injured {
        pool.push((
            "grace_injured_1",
            "⟦secretfire.fire.t085⟧".to_string(),
        ));
        pool.push((
            "grace_injured_2",
            "⟦secretfire.fire.t086⟧".to_string(),
        ));
    } else {
        pool.push((
            "grace_ready_1",
            "⟦secretfire.fire.t087⟧".to_string(),
        ));
        pool.push((
            "grace_ready_2",
            "⟦secretfire.fire.t088⟧".to_string(),
        ));
    }
    if ctx.is_raining {
        pool.push((
            "grace_rain_1",
            "⟦secretfire.fire.t089⟧".to_string(),
        ));
    }
    pick_unique_line(ember, &pool, entropy)
}

fn build_greeting_reply(ember: &mut EmberState, ctx: &CommunionContext<'_>, tier: BondTier, nick: &str, injured: bool, entropy: u64) -> String {
    let mut pool: Vec<(&'static str, String)> = Vec::new();
    if injured {
        pool.push((
            "greet_injured_1",
            "⟦secretfire.fire.t090⟧".to_string(),
        ));
    }
    if ctx.is_raining {
        pool.push((
            "greet_rain_1",
            "⟦secretfire.fire.t091⟧".to_string(),
        ));
    }
    if ctx.lantern_state == 0 && !ctx.is_remote {
        pool.push((
            "greet_lantern_empty_1",
            "⟦secretfire.fire.t092⟧".to_string(),
        ));
    }
    match tier {
        BondTier::EmberBearer => {
            pool.push((
                "greet_bearer_1",
                format!("⟦secretfire.fire.t093¦{nick}⟧"),
            ));
        }
        BondTier::Companion => {
            pool.push((
                "greet_companion_1",
                "⟦secretfire.fire.t094⟧".to_string(),
            ));
        }
        _ => {
            pool.push((
                "greet_base_1",
                "⟦secretfire.fire.t095⟧".to_string(),
            ));
            pool.push((
                "greet_base_2",
                "⟦secretfire.fire.t096⟧".to_string(),
            ));
        }
    }
    push_vow_memory_lines(&mut pool, ctx.player_uuid, "greet");
    pick_unique_line(ember, &pool, entropy)
}

fn build_freeform_reply(ember: &mut EmberState, ctx: &CommunionContext<'_>, tier: BondTier, nick: &str, injured: bool, entropy: u64) -> String {
    let mut pool: Vec<(&'static str, String)> = Vec::new();
    let q_tr = normalize_turkish_query(ctx.question);
    let q_en = ctx.question.to_lowercase();

    // Context-aware topic matches inside freeform conversation
    if contains_any(&q_tr, &q_en, &["eldur", "prototip", "tektonik", "mühürlü zırh", "muhurlu zirh", "prototype", "tectonic", "sealed armor"]) {
        pool.push((
            "free_topic_eldur",
            "⟦secretfire.fire.t097⟧".to_string(),
        ));
    }
    if contains_any(&q_tr, &q_en, &["yıldız", "yildiz", "uzay", "gök", "gok", "dünya", "dunya", "gezegen", "güneş", "gunes", "evren", "star", "space", "sky", "world", "planet", "sun", "universe", "cosmos"]) {
        if tier == BondTier::EmberBearer {
            pool.push((
                "free_topic_cosmos_ninth",
                "⟦secretfire.fire.t098⟧".to_string(),
            ));
        } else {
            pool.push((
                "free_topic_cosmos",
                "⟦secretfire.fire.t099⟧".to_string(),
            ));
        }
    }
    if contains_any(&q_tr, &q_en, &["sunak", "altar", "taş", "tas", "ocak", "stone", "hearth"]) {
        pool.push((
            "free_topic_altar",
            "⟦secretfire.fire.t100⟧".to_string(),
        ));
    }
    if contains_any(&q_tr, &q_en, &["soğuk", "soguk", "sessizlik", "canavar", "yaratık", "yaratik", "düşman", "dusman", "mob", "cold", "silence", "monster", "creature", "enemy", "foe"]) {
        pool.push((
            "free_topic_foes",
            "⟦secretfire.fire.t101⟧".to_string(),
        ));
    }
    if contains_any(&q_tr, &q_en, &["soğuk", "soguk", "rüzgar", "ruzgar", "fırtına", "firtina", "yağmur", "yagmur", "hava", "cold", "wind", "storm", "rain", "weather"]) {
        pool.push((
            "free_topic_weather",
            "⟦secretfire.fire.t102⟧".to_string(),
        ));
    }

    if injured {
        pool.push((
            "free_injured_1",
            "⟦secretfire.fire.t103⟧".to_string(),
        ));
        pool.push((
            "free_injured_2",
            "⟦secretfire.fire.t104⟧".to_string(),
        ));
    }
    if ctx.is_raining {
        pool.push((
            "free_rain_1",
            "⟦secretfire.fire.t105⟧".to_string(),
        ));
    }
    if ctx.lantern_state == 0 && !ctx.is_remote {
        pool.push((
            "free_lantern_empty",
            "⟦secretfire.fire.t106⟧".to_string(),
        ));
    }
    if tier == BondTier::EmberBearer {
        pool.push((
            "free_bearer_1",
            format!("⟦secretfire.fire.t107¦{nick}⟧"),
        ));
    }
    pool.push((
        "free_base_1",
        "⟦secretfire.fire.t108⟧".to_string(),
    ));
    pool.push((
        "free_base_2",
        "⟦secretfire.fire.t109⟧".to_string(),
    ));
    pool.push((
        "free_base_3",
        "⟦secretfire.fire.t110⟧".to_string(),
    ));
    pool.push((
        "free_base_4",
        "⟦secretfire.fire.t111⟧".to_string(),
    ));
    push_vow_memory_lines(&mut pool, ctx.player_uuid, "freeform");

    pick_unique_line(ember, &pool, entropy)
}

fn build_divination_reply(
    ember: &mut EmberState,
    tier: BondTier,
    nick: &str,
    kind_phrase: &str,
    dir_word: &str,
    steps: i64,
    repeat_count: u32,
    entropy: u64,
) -> String {
    let dist_pool: Vec<(&'static str, String)> = if steps < 40 {
        vec![
            (
                "div_near_1",
                format!("⟦secretfire.fire.t112¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
            (
                "div_near_2",
                format!("⟦secretfire.fire.t113¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
            (
                "div_near_3",
                format!("⟦secretfire.fire.t114¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
        ]
    } else if steps <= 150 {
        vec![
            (
                "div_mid_1",
                format!("⟦secretfire.fire.t115¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
            (
                "div_mid_2",
                format!("⟦secretfire.fire.t116¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
            (
                "div_mid_3",
                format!("⟦secretfire.fire.t117¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
        ]
    } else {
        let mut far = vec![
            (
                "div_far_1",
                format!("⟦secretfire.fire.t118¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
            (
                "div_far_2",
                format!("⟦secretfire.fire.t119¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ),
        ];
        if tier == BondTier::EmberBearer {
            far.push((
                "div_far_bearer",
                format!("⟦secretfire.fire.t120¦{nick}¦{dir_word}¦{steps}¦{kind_phrase}⟧"),
            ));
        }
        far
    };

    let core = pick_unique_line(ember, &dist_pool, entropy);
    if repeat_count == 1 {
        let remark = pick_repeat_once_remark(ember, entropy.wrapping_add(3));
        format!("{remark} {core}")
    } else {
        core
    }
}

pub fn evaluate_communion_query(ember: &mut EmberState, ctx: &CommunionContext<'_>) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let fx = ctx.key.x as f64 + 0.5;
    let fy = ctx.key.y as f64;
    let fz = ctx.key.z as f64 + 0.5;
    let nick = if ctx.player_name.trim().is_empty() {
        "⟦secretfire.fire.t121⟧"
    } else {
        ctx.player_name.trim()
    };

    let health_ratio = effective_health_ratio(ctx);
    let injured = health_ratio < 0.35;
    let has_grace = lock_or_recover(grace_registry())
        .get(ctx.player_uuid)
        .copied()
        .is_some_and(|until| ctx.world_time < until);
    let bond_score = ctx.bond_score;
    let tier = bond_tier(bond_score);

    let intent = classify_intent(ctx.question);
    let mut entropy = ctx.world_time.unsigned_abs() ^ (ember.sequence_elapsed_ticks as u64);
    for b in ctx.question.bytes() {
        entropy = entropy.wrapping_mul(31).wrapping_add(b as u64);
    }

    if intent == QueryIntent::Leave {
        ember.reset_repetition();
        ember.phase = EmberPhase::Awakened;
        ember.communion_player_uuid.clear();
        ember.cosmic_active = false;
        let leave_pool = [
            ("leave_1", "⟦secretfire.fire.t122⟧".to_string()),
            ("leave_2", "⟦secretfire.fire.t123⟧".to_string()),
            ("leave_3", "⟦secretfire.fire.t124⟧".to_string()),
        ];
        let leave_text = pick_unique_line(ember, &leave_pool, entropy);
        cmds.push(ModCommand::CommunionReply {
            player_uuid: ctx.player_uuid.to_string(),
            display_text: leave_text,
            close_screen: true,
        });
        cmds.push(ModCommand::BeginTrance {
            player_uuid: ctx.player_uuid.to_string(),
            duration_ticks: 0,
        });
        cmds.push(ModCommand::CosmicGravityField {
            x: ctx.key.x,
            y: ctx.key.y,
            z: ctx.key.z,
            active: false,
        });
        cmds.push(ModCommand::ClearCosmicEffects {
            x: ctx.key.x,
            y: ctx.key.y,
            z: ctx.key.z,
        });
        push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.5, fz, 0.45, 0.72);
        return cmds;
    }

    let query_key = intent_memory_key(intent, ctx.lantern_state);
    let repeat_count = if intent == QueryIntent::Trial {
        ember.reset_repetition();
        0
    } else {
        ember.track_query_repetition(&query_key)
    };

    // 3rd+ consecutive identical question triggers stern non-repeating warning (except active Trial or Leave)
    if repeat_count >= 2 {
        let warn_text = pick_repeat_warn_line(ember, entropy);
        cmds.push(ModCommand::CommunionReply {
            player_uuid: ctx.player_uuid.to_string(),
            display_text: warn_text,
            close_screen: false,
        });
        if intent == QueryIntent::Origin && ctx.question.trim() == "__PRESET_ORIGIN__" {
            cmds.push(ModCommand::StartCosmicVision {
                player_uuid: ctx.player_uuid.to_string(),
                x: ctx.key.x,
                y: ctx.key.y,
                z: ctx.key.z,
                existing_vow: get_cosmic_vow(ctx.player_uuid),
                bond_score: ctx.bond_score,
                open_communion_after: true,
                remote: ctx.is_remote,
            });
        }
        push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.6, fz, 0.78, 0.72);
        push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.65, 0.78);
        return cmds;
    }

    match intent {
        QueryIntent::LanternAction => {
            if ctx.is_remote {
                let remote_reply = match ctx.lantern_state {
                    2 => "⟦secretfire.fire.t125⟧".to_string(),
                    0 | 1 => "⟦secretfire.fire.t126⟧".to_string(),
                    _ => "⟦secretfire.fire.t127⟧".to_string(),
                };
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: remote_reply,
                    close_screen: false,
                });
                push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.62, 0.88);
            } else {
                match ctx.lantern_state {
                    0 | 1 => {
                        let fill_pool = [
                            ("lantern_fill_1", "⟦secretfire.fire.t128⟧".to_string()),
                            ("lantern_fill_2", "⟦secretfire.fire.t129⟧".to_string()),
                            ("lantern_fill_3", "⟦secretfire.fire.t130⟧".to_string()),
                        ];
                        let reply_core = pick_unique_line(ember, &fill_pool, entropy);
                        let final_reply = if repeat_count == 1 {
                            format!("{} {}", pick_repeat_once_remark(ember, entropy.wrapping_add(1)), reply_core)
                        } else {
                            reply_core
                        };
                        cmds.extend(crate::lantern::build_fill_lantern_commands(
                            ctx.key,
                            ctx.player_uuid,
                            ctx.player_x,
                            ctx.key.y as f64,
                            ctx.player_z,
                            true,
                            final_reply,
                        ));
                    }
                    2 => {
                        let full_pool = [
                            ("lantern_full_1", "⟦secretfire.fire.t131⟧".to_string()),
                            ("lantern_full_2", "⟦secretfire.fire.t132⟧".to_string()),
                        ];
                        let full_core = pick_unique_line(ember, &full_pool, entropy);
                        let final_reply = if repeat_count == 1 {
                            format!("{} {}", pick_repeat_once_remark(ember, entropy.wrapping_add(1)), full_core)
                        } else {
                            full_core
                        };
                        cmds.push(ModCommand::CommunionReply {
                            player_uuid: ctx.player_uuid.to_string(),
                            display_text: final_reply,
                            close_screen: false,
                        });
                        push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.7, fz, 0.65, 1.08);
                    }
                    _ => {
                        let recipe_pool = [
                            (
                                "lantern_recipe_1",
                                "⟦secretfire.fire.t133⟧".to_string(),
                            ),
                            (
                                "lantern_recipe_2",
                                "⟦secretfire.fire.t134⟧".to_string(),
                            ),
                            (
                                "lantern_recipe_3",
                                "⟦secretfire.fire.t135⟧".to_string(),
                            ),
                        ];
                        let recipe_core = pick_unique_line(ember, &recipe_pool, entropy);
                        let final_reply = if repeat_count == 1 {
                            format!("{} {}", pick_repeat_once_remark(ember, entropy.wrapping_add(2)), recipe_core)
                        } else {
                            recipe_core
                        };
                        cmds.push(ModCommand::CommunionReply {
                            player_uuid: ctx.player_uuid.to_string(),
                            display_text: final_reply,
                            close_screen: false,
                        });
                        push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.68, 0.88);
                    }
                }
            }
        }
        QueryIntent::EquipWhiteFlameGrace => {
            if bond_score >= 70 {
                lock_or_recover(grace_registry()).insert(
                    ctx.player_uuid.to_string(),
                    ctx.world_time + GRACE_DURATION_TICKS as i64,
                );
                cmds.push(ModCommand::GrantWhiteFlameGrace {
                    player_uuid: ctx.player_uuid.to_string(),
                    duration_ticks: GRACE_DURATION_TICKS,
                });
                let equip_pool = [
                    ("equip_grace_1", format!("⟦secretfire.fire.t136¦{nick}⟧")),
                    ("equip_grace_2", "⟦secretfire.fire.t137⟧".to_string()),
                ];
                let core = pick_unique_line(ember, &equip_pool, entropy);
                let reply = if repeat_count == 1 {
                    format!("{} {}", pick_repeat_once_remark(ember, entropy.wrapping_add(5)), core)
                } else {
                    core
                };
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: reply,
                    close_screen: false,
                });
                push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.85, 0.96);
                push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.7, fz, 0.85, 0.82);
                emit_fire_burst(&mut cmds, fx, fy, fz, 1.35, 6);
            } else {
                let locked_pool = [
                    ("equip_locked_1", format!("⟦secretfire.fire.t138¦{bond_score}⟧")),
                ];
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: pick_unique_line(ember, &locked_pool, entropy),
                    close_screen: false,
                });
                push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.66, 0.76);
            }
        }
        QueryIntent::RelaySilence => {
            let reply = if is_relay_tablet_discovered() {
                "...".to_string()
            } else {
                "⟦secretfire.fire.t139⟧".to_string()
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.55, 0.68);
        }
        // Ateşin İmtihanı is the finale: only after Main Hearth burns again, and only with the
        // Yarık Mührü in hand. The trial summons Commander Eldur (spawned by the Java side).
        QueryIntent::Trial if !is_main_hearth_rekindled() || is_tyrant_defeated(ctx.player_uuid) || !holds_rift_seal(ctx.player_uuid) => {
            let reply = if is_tyrant_defeated(ctx.player_uuid) {
                format!("⟦secretfire.fire.t140¦{nick}⟧")
            } else if !is_main_hearth_rekindled() {
                "⟦secretfire.fire.t141⟧".to_string()
            } else {
                "⟦secretfire.fire.t142⟧".to_string()
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.62, 0.84);
        }
        QueryIntent::Trial => {
            ember.phase = EmberPhase::WrathTrial;
            ember.communion_player_uuid.clear();
            ember.resonance = 0.0;
            ember.spiral_ticks_remaining = 0;
            ember.guidance_ticks_remaining = 0;
            ember.trial_ticks_remaining = TRIAL_DURATION_TICKS;
            ember.trial_elapsed_ticks = 0;
            ember.trial_player_uuid = ctx.player_uuid.to_string();

            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: String::new(),
                close_screen: true,
            });

            let kdx = ctx.player_x - fx;
            let kdz = ctx.player_z - fz;
            let kdist = (kdx * kdx + kdz * kdz).sqrt().max(0.01);
            cmds.push(ModCommand::KnockbackPlayer {
                player_uuid: ctx.player_uuid.to_string(),
                vx: (kdx / kdist) * 1.10,
                vy: 0.46,
                vz: (kdz / kdist) * 1.10,
            });
            cmds.push(ModCommand::BeginTrance {
                player_uuid: ctx.player_uuid.to_string(),
                duration_ticks: 55,
            });
            push_whisper_cmd(
                &mut cmds,
                ctx.player_uuid,
                format!("⟦secretfire.fire.t143¦{nick}⟧"),
                fx,
                fy,
                fz,
                10,
                50,
                20,
            );
            push_sound(&mut cmds, "minecraft:entity.lightning_bolt.thunder", fx, fy + 0.5, fz, 1.0, 0.72);
            push_roaring_fire_sounds(&mut cmds, fx, fy, fz, true);
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.30, 6);
            begin_cosmic_effects(&mut cmds, ember, ctx.key);
            cmds.push(ModCommand::SpawnTrialEnemies {
                x: ctx.key.x,
                y: ctx.key.y,
                z: ctx.key.z,
                count: 1,
                player_uuid: ctx.player_uuid.to_string(),
            });
            emit_wrath_flames(&mut cmds, fx, fy, fz, 0.0, 0);
        }
        QueryIntent::DivinationOre
        | QueryIntent::DivinationStronghold
        | QueryIntent::DivinationAncientCity
        | QueryIntent::DivinationAny => {
            if let Some((target, kind_phrase)) = select_divination_target(intent, ctx) {
                let dist = (target.dx * target.dx + target.dy * target.dy + target.dz * target.dz)
                    .sqrt()
                    .max(1.0);
                let dir = [target.dx / dist, target.dy / dist, target.dz / dist];
                let steps = (target.dx * target.dx + target.dz * target.dz).sqrt().round() as i64;
                let dir_word = direction_horizon_turkish(target.dx, target.dz);

                ember.guidance_dir = Some(dir);
                ember.guidance_ticks_remaining = 100;

                let reply = build_divination_reply(
                    ember,
                    tier,
                    nick,
                    kind_phrase,
                    dir_word,
                    steps,
                    repeat_count,
                    entropy,
                );

                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: reply,
                    close_screen: false,
                });
                emit_guidance_beam(&mut cmds, fx, fy, fz, dir, 0.25);
                push_horror_whisper_cue(&mut cmds, fx, fy, fz, 4);
            } else {
                let empty_pool = [
                    ("div_none_1", "⟦secretfire.fire.t144⟧".to_string()),
                    ("div_none_2", "⟦secretfire.fire.t145⟧".to_string()),
                ];
                let core = pick_unique_line(ember, &empty_pool, entropy);
                let reply = if repeat_count == 1 {
                    format!("{} {}", pick_repeat_once_remark(ember, entropy.wrapping_add(4)), core)
                } else {
                    core
                };
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: reply,
                    close_screen: false,
                });
                push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.70, 0.80);
            }
        }
        QueryIntent::OrbitalTransit => {
            cmds.push(ModCommand::OpenFocusTribute {
                player_uuid: ctx.player_uuid.to_string(),
                x: ctx.key.x,
                y: ctx.key.y,
                z: ctx.key.z,
                display_text: "⟦secretfire.fire.t146⟧".to_string(),
            });
            push_sound(&mut cmds, "secretfire:sanctuary_pulse", fx, fy + 0.6, fz, 0.66, 0.94);
            push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.56, 0.90);
        }
        QueryIntent::DeadEarthAscension => {
            let tablet_count = get_discovered_tablet_count();
            let knows_truth = knows_ninth_planet_truth();
            let killed_before_truth = is_watchman_killed_before_truth();
            let reply = if is_main_hearth_rekindled() {
                if killed_before_truth && tablet_count > 0 {
                    format!(
                        "⟦secretfire.fire.t147¦{nick}⟧"
                    )
                } else {
                    format!(
                        "⟦secretfire.fire.t148¦{nick}⟧"
                    )
                }
            } else if is_watchman_defeated() {
                if killed_before_truth && tablet_count > 0 {
                    format!(
                        "⟦secretfire.fire.t149¦{nick}⟧"
                    )
                } else {
                    format!(
                        "⟦secretfire.fire.t150¦{nick}⟧"
                    )
                }
            } else if knows_truth {
                // Shift subtly to quiet unease after Tablet #3 without spoiling the twist explicitly.
                format!(
                    "⟦secretfire.fire.t151¦{nick}⟧"
                )
            } else if tablet_count > 0 {
                format!(
                    "⟦secretfire.fire.t152¦{tablet_count}¦{nick}⟧"
                )
            } else if has_visited_dead_earth() {
                format!(
                    "⟦secretfire.fire.t153¦{nick}⟧"
                )
            } else {
                format!(
                    "⟦secretfire.fire.t154¦{nick}⟧"
                )
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.65, 0.88);
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.4, fz, 0.72, 0.74);
        }
        QueryIntent::Origin => {
            let reply = if repeat_count == 1 {
                pick_repeat_once_remark(ember, entropy)
            } else {
                build_origin_reply(ember, ctx, tier, nick, injured, entropy)
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            if ctx.question.trim() == "__PRESET_ORIGIN__" {
                cmds.push(ModCommand::StartCosmicVision {
                    player_uuid: ctx.player_uuid.to_string(),
                    x: ctx.key.x,
                    y: ctx.key.y,
                    z: ctx.key.z,
                    existing_vow: get_cosmic_vow(ctx.player_uuid),
                    bond_score: ctx.bond_score,
                    open_communion_after: true,
                    remote: ctx.is_remote,
                });
            }
            push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.62, 0.90);
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.70, 0.88);
        }
        QueryIntent::PowerOrGrace => {
            let reply = if repeat_count == 1 {
                pick_repeat_once_remark(ember, entropy)
            } else {
                build_power_grace_reply(ember, ctx, has_grace, injured, entropy)
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.4, fz, 0.90, 0.74);
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.5, fz, 0.55, 0.82);
        }
        QueryIntent::Darkness => {
            if let Some(mut eclipse_cmds) = resolve_silence_eclipse(ctx.player_uuid, fx, fy, fz) {
                let final_reply = format!(
                    "⟦secretfire.fire.t155¦{nick}⟧"
                );
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: final_reply,
                    close_screen: false,
                });
                cmds.append(&mut eclipse_cmds);
            } else {
                let reply = if repeat_count == 1 {
                    pick_repeat_once_remark(ember, entropy)
                } else {
                    build_darkness_reply(ember, ctx, injured, entropy)
                };
                cmds.push(ModCommand::CommunionReply {
                    player_uuid: ctx.player_uuid.to_string(),
                    display_text: reply,
                    close_screen: false,
                });
                push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.4, fz, 0.96, 0.72);
                push_sound(&mut cmds, "minecraft:ambient.cave", fx, fy + 0.5, fz, 0.58, 0.58);
            }
        }
        QueryIntent::Greeting => {
            let reply = if repeat_count == 1 {
                pick_repeat_once_remark(ember, entropy)
            } else {
                build_greeting_reply(ember, ctx, tier, nick, injured, entropy)
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.68, 0.92);
        }
        QueryIntent::Freeform => {
            let reply = if repeat_count == 1 {
                pick_repeat_once_remark(ember, entropy)
            } else {
                build_freeform_reply(ember, ctx, tier, nick, injured, entropy)
            };
            cmds.push(ModCommand::CommunionReply {
                player_uuid: ctx.player_uuid.to_string(),
                display_text: reply,
                close_screen: false,
            });
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.70, 0.90);
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.55, 0.76);
        }
        QueryIntent::Leave => unreachable!(),
    }

    cmds
}

#[derive(Debug, Clone, Default)]
struct WhisperTracker {
    last_emit_world_time: i64,
    next_line_cursor: usize,
    was_lantern_empty: bool,
    low_lantern_whispered: bool,
}

static ENVIRONMENTAL_WHISPER_TRACKER: OnceLock<Mutex<HashMap<String, WhisperTracker>>> = OnceLock::new();

fn whisper_tracker() -> &'static Mutex<HashMap<String, WhisperTracker>> {
    ENVIRONMENTAL_WHISPER_TRACKER.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn reset_whisper_tracker() {
    lock_or_recover(whisper_tracker()).clear();
}

const SILENCE_DEATH_LINES: [&str; 3] = [
    "⟦secretfire.fire.t156⟧",
    "⟦secretfire.fire.t157⟧",
    "⟦secretfire.fire.t158⟧",
];

const SILENCE_LOW_LANTERN_LINES: [&str; 4] = [
    "⟦secretfire.fire.t159⟧",
    "⟦secretfire.fire.t160⟧",
    "⟦secretfire.fire.t161⟧",
    "⟦secretfire.fire.t162⟧",
];

const SILENCE_NIGHT_STORM_LINES: [&str; 3] = [
    "⟦secretfire.fire.t156⟧",
    "⟦secretfire.fire.t163⟧",
    "⟦secretfire.fire.t164⟧",
];

/// Emits the calm, weariness-praising voice of Sessizlik (the Great Cold) when a player's lantern runs low (<20%),
/// extinguishes, during night storms, or after death — strictly using allowed heartbeat / cosmic_hum audio.
pub fn poll_environmental_whisper(
    player_uuid: &str,
    lantern_charge: i32,
    is_night: bool,
    is_stormy: bool,
    world_time: i64,
    player_died_cold: bool,
    px: f64,
    py: f64,
    pz: f64,
) -> Vec<ModCommand> {
    if player_uuid.trim().is_empty() {
        return Vec::new();
    }

    let mut tracker_map = lock_or_recover(whisper_tracker());
    let tracker = tracker_map.entry(player_uuid.to_string()).or_default();

    let is_empty_now = lantern_charge == 0;
    if is_empty_now && !tracker.was_lantern_empty {
        increment_lantern_extinguished();
    }
    tracker.was_lantern_empty = is_empty_now;

    if player_died_cold {
        increment_cold_surrender_deaths();
    }

    let in_low_range = (0..20).contains(&lantern_charge);
    if !in_low_range {
        tracker.low_lantern_whispered = false;
    }
    // Warn about a low lantern once per low-fuel spell, not on every cooldown tick.
    let low_lantern = in_low_range && !tracker.low_lantern_whispered;
    let storm_night = is_night && is_stormy;
    let eclipse_active = is_eclipse_confrontation_ready();

    if !player_died_cold && !low_lantern && !storm_night && !eclipse_active {
        return Vec::new();
    }

    // Calm pacing: at least 2400 ticks (2 min) between ambient Silence whispers, so a long
    // storm night does not repeat the same few lines (death keeps a short cooldown).
    let cooldown = if player_died_cold { 80 } else { 2400 };
    // A clock that went backwards restarts the cooldown instead of muting whispers until it catches up.
    if tracker.last_emit_world_time > 0
        && world_time >= tracker.last_emit_world_time
        && world_time - tracker.last_emit_world_time < cooldown
    {
        return Vec::new();
    }
    tracker.last_emit_world_time = world_time;

    let idx = tracker.next_line_cursor;
    tracker.next_line_cursor = tracker.next_line_cursor.wrapping_add(1);

    let line = if player_died_cold {
        SILENCE_DEATH_LINES[idx % SILENCE_DEATH_LINES.len()]
    } else if low_lantern {
        tracker.low_lantern_whispered = true;
        SILENCE_LOW_LANTERN_LINES[idx % SILENCE_LOW_LANTERN_LINES.len()]
    } else {
        SILENCE_NIGHT_STORM_LINES[idx % SILENCE_NIGHT_STORM_LINES.len()]
    };

    let mut cmds = Vec::new();
    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, py + 1.0, pz, 0.42, 0.72);
    push_sound(&mut cmds, "secretfire:cosmic_hum", px, py + 1.0, pz, 0.36, 0.84);
    push_whisper_cmd(&mut cmds, player_uuid, line.to_string(), px, py, pz, 16, 86, 26);
    cmds
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn utility_classifier_handles_compound_turkish_queries_without_shadowing() {
        let _state_guard = crate::state::test_state_lock();
        assert_eq!(classify_intent("antik kent nerede"), QueryIntent::DivinationAncientCity);
        assert_eq!(classify_intent("antik kentte elmas var mı"), QueryIntent::DivinationAncientCity);
        assert_eq!(classify_intent("seyyar fenerimi nasıl doldururum"), QueryIntent::LanternAction);
        assert_eq!(classify_intent("gölgede kaldım bana ak siper lütuf ver"), QueryIntent::PowerOrGrace);
        assert_eq!(classify_intent("gizli ateş kimsin nereden geldin"), QueryIntent::Origin);
        assert_eq!(classify_intent("işaret rölesi enkazı nedir"), QueryIntent::RelaySilence);
    }

    #[test]
    fn utility_classifier_handles_english_queries_including_uppercase_i() {
        let _state_guard = crate::state::test_state_lock();
        assert_eq!(classify_intent("Where is the ANCIENT CITY?"), QueryIntent::DivinationAncientCity);
        assert_eq!(classify_intent("Find DIAMOND ore for me"), QueryIntent::DivinationOre);
        assert_eq!(classify_intent("How do I recharge my portable lantern?"), QueryIntent::LanternAction);
        assert_eq!(classify_intent("Give me white ward and grace"), QueryIntent::PowerOrGrace);
        assert_eq!(classify_intent("WHO ARE YOU, Secret Fire?"), QueryIntent::Origin);
        assert_eq!(classify_intent("Tell me about the SIGNAL RELAY wreckage"), QueryIntent::RelaySilence);
        assert_eq!(classify_intent("Open orbital rift to the ninth planet"), QueryIntent::OrbitalTransit);
        assert_eq!(classify_intent("What is the Dead Earth watchman?"), QueryIntent::DeadEarthAscension);
        assert_eq!(classify_intent("I want a trial by sword"), QueryIntent::Trial);
        assert_eq!(classify_intent("Tell me about the eclipse and great cold"), QueryIntent::Darkness);
        assert_eq!(classify_intent("Farewell, withdraw into silence"), QueryIntent::Leave);
        assert_eq!(classify_intent("Hello, how are you?"), QueryIntent::Greeting);
    }
}
