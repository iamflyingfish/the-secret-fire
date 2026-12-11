use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, OnceLock};

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct FireKey {
    pub dim_hash: i64,
    pub x: i32,
    pub y: i32,
    pub z: i32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EmberPhase {
    Dormant,
    Stirring,
    Awakened,
    CommunionActive,
    WrathTrial,
    Resonant,
    ExtinguishedForNight,
}

#[derive(Debug, Clone)]
pub struct EmberState {
    pub phase: EmberPhase,
    pub resonance: f32,
    pub spiral_ticks_remaining: u32,
    pub sequence_elapsed_ticks: u32,
    pub whisper_target_uuid: String,
    pub communion_player_uuid: String,
    pub spiral_angle: f32,
    pub last_whisper_tick: i64,
    pub extinguished_until_day: i64,
    pub guidance_dir: Option<[f64; 3]>,
    pub guidance_ticks_remaining: u32,
    pub trial_ticks_remaining: u32,
    pub trial_elapsed_ticks: u32,
    pub trial_player_uuid: String,
    pub cosmic_active: bool,
    pub whisper_seed: u64,
    pub recent_dialogue_ids: VecDeque<String>,
    pub last_query_key: String,
    pub repeat_count: u32,
}

impl Default for EmberState {
    fn default() -> Self {
        Self {
            phase: EmberPhase::Dormant,
            resonance: 0.0,
            spiral_ticks_remaining: 0,
            sequence_elapsed_ticks: 0,
            whisper_target_uuid: String::new(),
            communion_player_uuid: String::new(),
            spiral_angle: 0.0,
            last_whisper_tick: -1000,
            extinguished_until_day: -1,
            guidance_dir: None,
            guidance_ticks_remaining: 0,
            trial_ticks_remaining: 0,
            trial_elapsed_ticks: 0,
            trial_player_uuid: String::new(),
            cosmic_active: false,
            whisper_seed: 0,
            recent_dialogue_ids: VecDeque::with_capacity(Self::MAX_RECENT_DIALOGUES),
            last_query_key: String::new(),
            repeat_count: 0,
        }
    }
}

impl EmberState {
    pub const MAX_RECENT_DIALOGUES: usize = 12;

    /// Records the spoken dialogue line ID, evicting the oldest entry once 12 IDs are tracked.
    pub fn record_dialogue_id(&mut self, id: &str) {
        if id.is_empty() {
            return;
        }
        if self.recent_dialogue_ids.len() >= Self::MAX_RECENT_DIALOGUES {
            self.recent_dialogue_ids.pop_front();
        }
        self.recent_dialogue_ids.push_back(id.to_string());
    }

    /// Returns how recently an ID was spoken (None if absent from the last 12, or 0..11 where higher is newer).
    pub fn recency_index(&self, id: &str) -> Option<usize> {
        self.recent_dialogue_ids.iter().rposition(|entry| entry == id)
    }

    /// Returns true if the given dialogue ID is among the most recent `window` (e.g. 6) spoken lines.
    pub fn is_in_last_n(&self, id: &str, window: usize) -> bool {
        let len = self.recent_dialogue_ids.len();
        let skip = len.saturating_sub(window);
        self.recent_dialogue_ids.iter().skip(skip).any(|entry| entry == id)
    }

    pub fn track_query_repetition(&mut self, query_key: &str) -> u32 {
        if self.last_query_key == query_key {
            self.repeat_count = self.repeat_count.saturating_add(1);
        } else {
            self.last_query_key = query_key.to_string();
            self.repeat_count = 0;
        }
        self.repeat_count
    }

    pub fn reset_repetition(&mut self) {
        self.last_query_key.clear();
        self.repeat_count = 0;
    }
}

static FIRE_REGISTRY: OnceLock<Mutex<HashMap<FireKey, EmberState>>> = OnceLock::new();
static GRACE_REGISTRY: OnceLock<Mutex<HashMap<String, i64>>> = OnceLock::new();
static BOND_REGISTRY: OnceLock<Mutex<HashMap<String, i32>>> = OnceLock::new();
static CODEX_REGISTRY: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();
static VOW_REGISTRY: OnceLock<Mutex<HashMap<String, String>>> = OnceLock::new();
static VISION_SEEN_REGISTRY: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();
static TYRANT_DEFEATED_REGISTRY: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();
static STAR_IRON_FORGED_REGISTRY: OnceLock<Mutex<HashMap<String, i32>>> = OnceLock::new();
static OPENING_METEOR_SEEN: OnceLock<Mutex<bool>> = OnceLock::new();
static REKINDLED_ALTARS_REGISTRY: OnceLock<Mutex<Vec<crate::altar::AltarLocation>>> = OnceLock::new();
static UNLOCKED_RECORDS_REGISTRY: OnceLock<Mutex<Vec<u8>>> = OnceLock::new();
static LANTERN_EXTINGUISHED_COUNT: OnceLock<Mutex<u32>> = OnceLock::new();
static COLD_SURRENDER_DEATHS: OnceLock<Mutex<u32>> = OnceLock::new();
static SILENCE_ECLIPSE_CLEARED: OnceLock<Mutex<bool>> = OnceLock::new();
static ASCENSION_UNLOCKED: AtomicBool = AtomicBool::new(false);
static VISITED_DEAD_EARTH: AtomicBool = AtomicBool::new(false);
static WATCHMAN_DEFEATED: AtomicBool = AtomicBool::new(false);
static MAIN_HEARTH_REKINDLED: AtomicBool = AtomicBool::new(false);
static DISCOVERED_TABLETS_REGISTRY: OnceLock<Mutex<Vec<u8>>> = OnceLock::new();
static LIT_OBSERVATORY_LOCS: OnceLock<Mutex<Vec<crate::altar::AltarLocation>>> = OnceLock::new();
static LIT_FOUNDRY_LOCS: OnceLock<Mutex<Vec<crate::altar::AltarLocation>>> = OnceLock::new();
static LIT_OBSERVATORIES_COUNT: OnceLock<Mutex<usize>> = OnceLock::new();
static LIT_FOUNDRIES_COUNT: OnceLock<Mutex<usize>> = OnceLock::new();
static WATCHMAN_KILLED_BEFORE_TRUTH: AtomicBool = AtomicBool::new(false);
static WATCHMAN_UNLOCKED_VIA_TETHERS: AtomicBool = AtomicBool::new(false);
static RELAY_POD_DROPPED: AtomicBool = AtomicBool::new(false);
static RELAY_TABLET_DISCOVERED: AtomicBool = AtomicBool::new(false);
static HEARD_DISTANT_PULSE: AtomicBool = AtomicBool::new(false);
static WITNESSED_WATCHMAN_HESITATION: AtomicBool = AtomicBool::new(false);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BondTier {
    Bitter,      // <= -15
    Stranger,    // -14 ..= 29
    Companion,   // 30 ..= 69
    EmberBearer, // >= 70 (Kor Taşıyıcı)
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
struct MemorySnapshot {
    bonds: HashMap<String, i32>,
    #[serde(default)]
    codex_granted: HashSet<String>,
    #[serde(default)]
    cosmic_vow: HashMap<String, String>,
    #[serde(default)]
    vision_seen: HashSet<String>,
    #[serde(default)]
    tyrant_defeated: HashSet<String>,
    #[serde(default)]
    star_iron_forged: HashMap<String, i32>,
    #[serde(default)]
    opening_meteor_seen: bool,
    #[serde(default)]
    rekindled_altars: Vec<crate::altar::AltarLocation>,
    #[serde(default)]
    unlocked_records: Vec<u8>,
    #[serde(default)]
    lantern_extinguished_count: u32,
    #[serde(default)]
    cold_surrender_deaths: u32,
    #[serde(default)]
    silence_eclipse_cleared: bool,
    #[serde(default)]
    ascension_unlocked: bool,
    #[serde(default)]
    visited_dead_earth: bool,
    #[serde(default)]
    watchman_defeated: bool,
    #[serde(default)]
    main_hearth_rekindled: bool,
    #[serde(default)]
    discovered_tablets: Vec<u8>,
    #[serde(default)]
    lit_observatories: usize,
    #[serde(default)]
    lit_foundries: usize,
    #[serde(default)]
    watchman_killed_before_truth: bool,
    #[serde(default)]
    watchman_unlocked_via_tethers: bool,
    #[serde(default)]
    lit_observatory_coords: Vec<crate::altar::AltarLocation>,
    #[serde(default)]
    lit_foundry_coords: Vec<crate::altar::AltarLocation>,
    #[serde(default)]
    relay_pod_dropped: bool,
    #[serde(default)]
    relay_tablet_discovered: bool,
    #[serde(default)]
    heard_distant_pulse: bool,
    #[serde(default)]
    witnessed_watchman_hesitation: bool,
}

pub fn registry() -> &'static Mutex<HashMap<FireKey, EmberState>> {
    FIRE_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn grace_registry() -> &'static Mutex<HashMap<String, i64>> {
    GRACE_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn bond_registry() -> &'static Mutex<HashMap<String, i32>> {
    BOND_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn codex_registry() -> &'static Mutex<HashSet<String>> {
    CODEX_REGISTRY.get_or_init(|| Mutex::new(HashSet::new()))
}

pub fn vow_registry() -> &'static Mutex<HashMap<String, String>> {
    VOW_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn vision_seen_registry() -> &'static Mutex<HashSet<String>> {
    VISION_SEEN_REGISTRY.get_or_init(|| Mutex::new(HashSet::new()))
}

pub fn tyrant_defeated_registry() -> &'static Mutex<HashSet<String>> {
    TYRANT_DEFEATED_REGISTRY.get_or_init(|| Mutex::new(HashSet::new()))
}

pub fn star_iron_forged_registry() -> &'static Mutex<HashMap<String, i32>> {
    STAR_IRON_FORGED_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn opening_meteor_flag() -> &'static Mutex<bool> {
    OPENING_METEOR_SEEN.get_or_init(|| Mutex::new(false))
}

pub fn rekindled_altars_registry() -> &'static Mutex<Vec<crate::altar::AltarLocation>> {
    REKINDLED_ALTARS_REGISTRY.get_or_init(|| Mutex::new(Vec::new()))
}

pub fn unlocked_records_registry() -> &'static Mutex<Vec<u8>> {
    UNLOCKED_RECORDS_REGISTRY.get_or_init(|| Mutex::new(Vec::new()))
}

pub fn lantern_extinguished_counter() -> &'static Mutex<u32> {
    LANTERN_EXTINGUISHED_COUNT.get_or_init(|| Mutex::new(0))
}

pub fn cold_surrender_counter() -> &'static Mutex<u32> {
    COLD_SURRENDER_DEATHS.get_or_init(|| Mutex::new(0))
}

pub fn silence_eclipse_cleared_flag() -> &'static Mutex<bool> {
    SILENCE_ECLIPSE_CLEARED.get_or_init(|| Mutex::new(false))
}

pub fn discovered_tablets_registry() -> &'static Mutex<Vec<u8>> {
    DISCOVERED_TABLETS_REGISTRY.get_or_init(|| Mutex::new(Vec::new()))
}

pub fn lit_observatory_locs_registry() -> &'static Mutex<Vec<crate::altar::AltarLocation>> {
    LIT_OBSERVATORY_LOCS.get_or_init(|| Mutex::new(Vec::new()))
}

pub fn lit_foundry_locs_registry() -> &'static Mutex<Vec<crate::altar::AltarLocation>> {
    LIT_FOUNDRY_LOCS.get_or_init(|| Mutex::new(Vec::new()))
}

pub fn lit_observatories_counter() -> &'static Mutex<usize> {
    LIT_OBSERVATORIES_COUNT.get_or_init(|| Mutex::new(0))
}

pub fn lit_foundries_counter() -> &'static Mutex<usize> {
    LIT_FOUNDRIES_COUNT.get_or_init(|| Mutex::new(0))
}

pub fn is_ascension_unlocked() -> bool {
    if ASCENSION_UNLOCKED.load(Ordering::Acquire) {
        return true;
    }
    let any_bearer = {
        let map = lock_or_recover(bond_registry());
        map.values().any(|&s| s >= 70)
    };
    if any_bearer {
        ASCENSION_UNLOCKED.store(true, Ordering::Release);
    }
    any_bearer
}

pub fn set_ascension_unlocked(unlocked: bool) {
    ASCENSION_UNLOCKED.store(unlocked, Ordering::Release);
}

pub fn has_visited_dead_earth() -> bool {
    VISITED_DEAD_EARTH.load(Ordering::Acquire)
}

pub fn set_visited_dead_earth(visited: bool) {
    VISITED_DEAD_EARTH.store(visited, Ordering::Release);
}

pub fn is_watchman_defeated() -> bool {
    WATCHMAN_DEFEATED.load(Ordering::Acquire)
}

pub fn set_watchman_defeated(defeated: bool) {
    let was_defeated = WATCHMAN_DEFEATED.swap(defeated, Ordering::AcqRel);
    if defeated && !was_defeated {
        let knew_truth = knows_ninth_planet_truth();
        let unlocked_tethers = is_watchman_unlocked_via_tethers();
        if !knew_truth && !unlocked_tethers {
            WATCHMAN_KILLED_BEFORE_TRUTH.store(true, Ordering::Release);
        }
    } else if !defeated {
        WATCHMAN_KILLED_BEFORE_TRUTH.store(false, Ordering::Release);
        WATCHMAN_UNLOCKED_VIA_TETHERS.store(false, Ordering::Release);
    }
}

pub fn is_watchman_unlocked_via_tethers() -> bool {
    WATCHMAN_UNLOCKED_VIA_TETHERS.load(Ordering::Acquire)
}

pub fn set_watchman_unlocked_via_tethers(unlocked: bool) {
    WATCHMAN_UNLOCKED_VIA_TETHERS.store(unlocked, Ordering::Release);
    if unlocked {
        WATCHMAN_KILLED_BEFORE_TRUTH.store(false, Ordering::Release);
    }
}

pub fn is_main_hearth_rekindled() -> bool {
    MAIN_HEARTH_REKINDLED.load(Ordering::Acquire)
}

pub fn set_main_hearth_rekindled(rekindled: bool) {
    MAIN_HEARTH_REKINDLED.store(rekindled, Ordering::Release);
}

pub fn try_discover_tablet(id: u8) -> bool {
    if !(1..=(crate::tablets::TABLET_COUNT as u8)).contains(&id) {
        return false;
    }
    let mut tablets = lock_or_recover(discovered_tablets_registry());
    if tablets.contains(&id) {
        return false;
    }
    tablets.push(id);
    tablets.sort_unstable();
    true
}

pub fn get_discovered_tablets() -> Vec<u8> {
    lock_or_recover(discovered_tablets_registry()).clone()
}

pub fn get_discovered_tablet_count() -> usize {
    lock_or_recover(discovered_tablets_registry()).len()
}

pub fn knows_ninth_planet_truth() -> bool {
    get_discovered_tablet_count() >= 3
}

pub fn is_watchman_killed_before_truth() -> bool {
    WATCHMAN_KILLED_BEFORE_TRUTH.load(Ordering::Acquire)
}

pub fn set_watchman_killed_before_truth(killed: bool) {
    WATCHMAN_KILLED_BEFORE_TRUTH.store(killed, Ordering::Release);
}

pub fn is_relay_pod_dropped() -> bool {
    RELAY_POD_DROPPED.load(Ordering::Acquire)
}

pub fn set_relay_pod_dropped(dropped: bool) {
    RELAY_POD_DROPPED.store(dropped, Ordering::Release);
}

pub fn try_claim_relay_pod_drop() -> bool {
    RELAY_POD_DROPPED
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
        .is_ok()
}

pub fn is_relay_tablet_discovered() -> bool {
    RELAY_TABLET_DISCOVERED.load(Ordering::Acquire)
}

pub fn set_relay_tablet_discovered(discovered: bool) {
    RELAY_TABLET_DISCOVERED.store(discovered, Ordering::Release);
}

pub fn try_discover_relay_tablet() -> bool {
    RELAY_TABLET_DISCOVERED
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
        .is_ok()
}

pub fn has_heard_distant_pulse() -> bool {
    HEARD_DISTANT_PULSE.load(Ordering::Acquire)
}

pub fn set_heard_distant_pulse(heard: bool) {
    HEARD_DISTANT_PULSE.store(heard, Ordering::Release);
}

pub fn try_claim_distant_pulse() -> bool {
    HEARD_DISTANT_PULSE
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
        .is_ok()
}

pub fn has_witnessed_watchman_hesitation() -> bool {
    WITNESSED_WATCHMAN_HESITATION.load(Ordering::Acquire)
}

pub fn set_witnessed_watchman_hesitation(witnessed: bool) {
    WITNESSED_WATCHMAN_HESITATION.store(witnessed, Ordering::Release);
}

pub fn clear_discovered_tablets() {
    lock_or_recover(discovered_tablets_registry()).clear();
}

pub fn try_register_lit_observatory(loc: crate::altar::AltarLocation) -> Option<usize> {
    let inserted = {
        let mut locs = lock_or_recover(lit_observatory_locs_registry());
        if locs.contains(&loc) {
            false
        } else {
            locs.push(loc);
            true
        }
    };
    if !inserted {
        return None;
    }
    let mut count = lock_or_recover(lit_observatories_counter());
    *count = count.saturating_add(1);
    Some(*count)
}

pub fn try_register_lit_foundry(loc: crate::altar::AltarLocation) -> Option<usize> {
    let inserted = {
        let mut locs = lock_or_recover(lit_foundry_locs_registry());
        if locs.contains(&loc) {
            false
        } else {
            locs.push(loc);
            true
        }
    };
    if !inserted {
        return None;
    }
    let mut count = lock_or_recover(lit_foundries_counter());
    *count = count.saturating_add(1);
    Some(*count)
}

pub fn get_lit_observatories() -> usize {
    *lock_or_recover(lit_observatories_counter())
}

pub fn get_lit_foundries() -> usize {
    *lock_or_recover(lit_foundries_counter())
}

/// Attempts to register a newly rekindled altar.
/// Returns `Some(record_id)` on first awakening, or `None` if already recorded.
pub fn try_register_rekindled_altar(loc: crate::altar::AltarLocation) -> Option<u8> {
    let mut altars = lock_or_recover(rekindled_altars_registry());
    if altars.contains(&loc) {
        return None;
    }
    altars.push(loc);

    let mut records = lock_or_recover(unlocked_records_registry());
    for candidate in 1..=(crate::altar::RECORD_COUNT as u8) {
        if !records.contains(&candidate) {
            records.push(candidate);
            return Some(candidate);
        }
    }
    Some(crate::altar::RECORD_COUNT as u8)
}

pub fn get_rekindled_altars() -> Vec<crate::altar::AltarLocation> {
    lock_or_recover(rekindled_altars_registry()).clone()
}

pub fn get_rekindled_count() -> usize {
    lock_or_recover(rekindled_altars_registry()).len()
}

pub fn get_unlocked_records() -> Vec<u8> {
    lock_or_recover(unlocked_records_registry()).clone()
}

pub fn increment_lantern_extinguished() -> u32 {
    let mut guard = lock_or_recover(lantern_extinguished_counter());
    *guard = guard.saturating_add(1);
    *guard
}

pub fn get_lantern_extinguished_count() -> u32 {
    *lock_or_recover(lantern_extinguished_counter())
}

pub fn increment_cold_surrender_deaths() -> u32 {
    let mut guard = lock_or_recover(cold_surrender_counter());
    *guard = guard.saturating_add(1);
    *guard
}

pub fn get_cold_surrender_deaths() -> u32 {
    *lock_or_recover(cold_surrender_counter())
}

pub fn is_silence_eclipse_cleared() -> bool {
    *lock_or_recover(silence_eclipse_cleared_flag())
}

pub fn set_silence_eclipse_cleared(cleared: bool) {
    *lock_or_recover(silence_eclipse_cleared_flag()) = cleared;
}

pub fn lock_or_recover<T>(mutex: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

pub fn has_seen_opening_meteor() -> bool {
    *lock_or_recover(opening_meteor_flag())
}

/// Atomically marks the one-time world opening meteor strike.
/// Returns `true` only the very first time for this world memory.
pub fn try_claim_opening_meteor() -> bool {
    let mut flag = lock_or_recover(opening_meteor_flag());
    if *flag {
        return false;
    }
    *flag = true;
    true
}

pub fn record_star_iron_forged(player_uuid: &str, delta: i32) -> i32 {
    if player_uuid.trim().is_empty() || delta <= 0 {
        return get_star_iron_forged(player_uuid);
    }
    let mut map = lock_or_recover(star_iron_forged_registry());
    let next = map.get(player_uuid).copied().unwrap_or(0).saturating_add(delta);
    map.insert(player_uuid.to_string(), next);
    next
}

pub fn get_star_iron_forged(player_uuid: &str) -> i32 {
    if player_uuid.trim().is_empty() {
        return 0;
    }
    lock_or_recover(star_iron_forged_registry())
        .get(player_uuid)
        .copied()
        .unwrap_or(0)
}

pub fn is_tyrant_defeated(player_uuid: &str) -> bool {
    if player_uuid.trim().is_empty() {
        return false;
    }
    lock_or_recover(tyrant_defeated_registry()).contains(player_uuid)
}

/// Serializes tests that reset or change process-wide story state (Main Hearth, Eldur, tablets),
/// since cargo runs tests in parallel and these registries are global.
#[cfg(test)]
static TEST_STATE_LOCK: Mutex<()> = Mutex::new(());

#[cfg(test)]
pub(crate) fn test_state_lock() -> std::sync::MutexGuard<'static, ()> {
    TEST_STATE_LOCK.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

/// Players currently carrying a Yarık Mührü (the finale trial key). Runtime-only: Java refreshes it
/// right before every Communion query, so it is never persisted.
static RIFT_SEAL_HOLDERS: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();

fn rift_seal_holders() -> &'static Mutex<HashSet<String>> {
    RIFT_SEAL_HOLDERS.get_or_init(|| Mutex::new(HashSet::new()))
}

pub fn holds_rift_seal(player_uuid: &str) -> bool {
    if player_uuid.trim().is_empty() {
        return false;
    }
    lock_or_recover(rift_seal_holders()).contains(player_uuid)
}

pub fn clear_rift_seal_holders() {
    lock_or_recover(rift_seal_holders()).clear();
}

pub fn set_rift_seal_held(player_uuid: &str, held: bool) {
    if player_uuid.trim().is_empty() {
        return;
    }
    let mut set = lock_or_recover(rift_seal_holders());
    if held {
        set.insert(player_uuid.to_string());
    } else {
        set.remove(player_uuid);
    }
}

pub fn set_tyrant_defeated(player_uuid: &str, defeated: bool) {
    if player_uuid.trim().is_empty() {
        return;
    }
    let mut set = lock_or_recover(tyrant_defeated_registry());
    if defeated {
        set.insert(player_uuid.to_string());
    } else {
        set.remove(player_uuid);
    }
}

/// Records the one-time Küllerin Yazıtı grant for a player UUID.
/// Returns `true` only the first time for that player.
pub fn try_claim_first_codex(player_uuid: &str) -> bool {
    if player_uuid.trim().is_empty() {
        return false;
    }
    lock_or_recover(codex_registry()).insert(player_uuid.to_string())
}

/// Records the one-time first-awakening Cosmic Vision playback for a player UUID.
/// Returns `true` only on the player's very first awakening.
pub fn try_claim_first_vision(player_uuid: &str) -> bool {
    if player_uuid.trim().is_empty() {
        return false;
    }
    lock_or_recover(vision_seen_registry()).insert(player_uuid.to_string())
}

pub fn get_cosmic_vow(player_uuid: &str) -> String {
    if player_uuid.trim().is_empty() {
        return String::new();
    }
    lock_or_recover(vow_registry())
        .get(player_uuid)
        .cloned()
        .unwrap_or_default()
}

pub fn set_cosmic_vow(player_uuid: &str, vow: &str) {
    let trimmed = vow.trim();
    if player_uuid.trim().is_empty() {
        return;
    }
    let mut map = lock_or_recover(vow_registry());
    if trimmed.is_empty() {
        map.remove(player_uuid);
    } else {
        map.insert(player_uuid.to_string(), trimmed.to_string());
    }
}

pub fn has_codex_claimed(player_uuid: &str) -> bool {
    if player_uuid.trim().is_empty() {
        return false;
    }
    lock_or_recover(codex_registry()).contains(player_uuid)
}

pub fn bond_tier(score: i32) -> BondTier {
    if score <= -15 {
        BondTier::Bitter
    } else if score < 30 {
        BondTier::Stranger
    } else if score < 70 {
        BondTier::Companion
    } else {
        BondTier::EmberBearer
    }
}

pub fn get_bond_score(player_uuid: &str) -> i32 {
    if player_uuid.is_empty() {
        return 0;
    }
    lock_or_recover(bond_registry())
        .get(player_uuid)
        .copied()
        .unwrap_or(0)
        .clamp(-100, 100)
}

pub fn set_bond_score(player_uuid: &str, score: i32) -> i32 {
    if player_uuid.is_empty() {
        return 0;
    }
    let clamped = score.clamp(-100, 100);
    {
        let mut map = lock_or_recover(bond_registry());
        map.insert(player_uuid.to_string(), clamped);
    }
    if clamped >= 70 {
        ASCENSION_UNLOCKED.store(true, Ordering::Release);
    }
    clamped
}

pub fn adjust_bond_score(player_uuid: &str, delta: i32) -> i32 {
    if player_uuid.is_empty() {
        return 0;
    }
    let updated = {
        let mut map = lock_or_recover(bond_registry());
        let current = map.get(player_uuid).copied().unwrap_or(0);
        let next = current.saturating_add(delta).clamp(-100, 100);
        map.insert(player_uuid.to_string(), next);
        next
    };
    if updated >= 70 {
        ASCENSION_UNLOCKED.store(true, Ordering::Release);
    }
    updated
}

pub fn clear_memory_registries() {
    lock_or_recover(bond_registry()).clear();
    lock_or_recover(codex_registry()).clear();
    lock_or_recover(vow_registry()).clear();
    lock_or_recover(vision_seen_registry()).clear();
    lock_or_recover(tyrant_defeated_registry()).clear();
    lock_or_recover(star_iron_forged_registry()).clear();
    *lock_or_recover(opening_meteor_flag()) = false;
    lock_or_recover(rekindled_altars_registry()).clear();
    lock_or_recover(unlocked_records_registry()).clear();
    *lock_or_recover(lantern_extinguished_counter()) = 0;
    *lock_or_recover(cold_surrender_counter()) = 0;
    *lock_or_recover(silence_eclipse_cleared_flag()) = false;
    lock_or_recover(discovered_tablets_registry()).clear();
    lock_or_recover(lit_observatory_locs_registry()).clear();
    lock_or_recover(lit_foundry_locs_registry()).clear();
    *lock_or_recover(lit_observatories_counter()) = 0;
    *lock_or_recover(lit_foundries_counter()) = 0;
    WATCHMAN_KILLED_BEFORE_TRUTH.store(false, Ordering::Release);
    WATCHMAN_UNLOCKED_VIA_TETHERS.store(false, Ordering::Release);
    RELAY_POD_DROPPED.store(false, Ordering::Release);
    RELAY_TABLET_DISCOVERED.store(false, Ordering::Release);
    HEARD_DISTANT_PULSE.store(false, Ordering::Release);
    WITNESSED_WATCHMAN_HESITATION.store(false, Ordering::Release);
    ASCENSION_UNLOCKED.store(false, Ordering::Release);
    VISITED_DEAD_EARTH.store(false, Ordering::Release);
    WATCHMAN_DEFEATED.store(false, Ordering::Release);
    MAIN_HEARTH_REKINDLED.store(false, Ordering::Release);
}

pub fn reset_runtime_registries() {
    lock_or_recover(registry()).clear();
    lock_or_recover(grace_registry()).clear();
}

pub fn load_memory_file(path: &str) -> bool {
    if path.trim().is_empty() {
        return false;
    }
    if !Path::new(path).exists() {
        clear_memory_registries();
        return true;
    }
    let Ok(raw) = fs::read_to_string(path) else {
        return false;
    };
    let Ok(snapshot) = serde_json::from_str::<MemorySnapshot>(&raw) else {
        clear_memory_registries();
        return false;
    };
    {
        let mut map = lock_or_recover(bond_registry());
        map.clear();
        for (uuid, score) in snapshot.bonds {
            if !uuid.trim().is_empty() {
                map.insert(uuid, score.clamp(-100, 100));
            }
        }
    }
    {
        let mut set = lock_or_recover(codex_registry());
        set.clear();
        for uuid in snapshot.codex_granted {
            if !uuid.trim().is_empty() {
                set.insert(uuid);
            }
        }
    }
    {
        let mut vows = lock_or_recover(vow_registry());
        vows.clear();
        for (uuid, vow) in snapshot.cosmic_vow {
            if !uuid.trim().is_empty() && !vow.trim().is_empty() {
                vows.insert(uuid, vow.trim().to_string());
            }
        }
    }
    {
        let mut seen = lock_or_recover(vision_seen_registry());
        seen.clear();
        for uuid in snapshot.vision_seen {
            if !uuid.trim().is_empty() {
                seen.insert(uuid);
            }
        }
    }
    {
        let mut tyrant = lock_or_recover(tyrant_defeated_registry());
        tyrant.clear();
        for uuid in snapshot.tyrant_defeated {
            if !uuid.trim().is_empty() {
                tyrant.insert(uuid);
            }
        }
    }
    {
        let mut forged = lock_or_recover(star_iron_forged_registry());
        forged.clear();
        for (uuid, count) in snapshot.star_iron_forged {
            if !uuid.trim().is_empty() && count > 0 {
                forged.insert(uuid, count);
            }
        }
    }
    *lock_or_recover(opening_meteor_flag()) = snapshot.opening_meteor_seen;
    {
        let mut altars = lock_or_recover(rekindled_altars_registry());
        altars.clear();
        for loc in snapshot.rekindled_altars {
            if !loc.dimension.trim().is_empty() && !altars.contains(&loc) {
                altars.push(loc);
            }
        }
    }
    {
        let mut records = lock_or_recover(unlocked_records_registry());
        records.clear();
        for id in snapshot.unlocked_records {
            if (1..=(crate::altar::RECORD_COUNT as u8)).contains(&id) && !records.contains(&id) {
                records.push(id);
            }
        }
    }
    *lock_or_recover(lantern_extinguished_counter()) = snapshot.lantern_extinguished_count;
    *lock_or_recover(cold_surrender_counter()) = snapshot.cold_surrender_deaths;
    *lock_or_recover(silence_eclipse_cleared_flag()) = snapshot.silence_eclipse_cleared;
    let bearer_exists = {
        let map = lock_or_recover(bond_registry());
        map.values().any(|&s| s >= 70)
    };
    ASCENSION_UNLOCKED.store(snapshot.ascension_unlocked || bearer_exists, Ordering::Release);
    VISITED_DEAD_EARTH.store(snapshot.visited_dead_earth, Ordering::Release);
    WATCHMAN_DEFEATED.store(snapshot.watchman_defeated, Ordering::Release);
    MAIN_HEARTH_REKINDLED.store(snapshot.main_hearth_rekindled, Ordering::Release);
    {
        let mut tablets = lock_or_recover(discovered_tablets_registry());
        tablets.clear();
        for id in snapshot.discovered_tablets {
            if (1..=(crate::tablets::TABLET_COUNT as u8)).contains(&id) && !tablets.contains(&id) {
                tablets.push(id);
            }
        }
        tablets.sort_unstable();
    }
    {
        let mut obs = lock_or_recover(lit_observatory_locs_registry());
        obs.clear();
        for loc in snapshot.lit_observatory_coords {
            if !loc.dimension.trim().is_empty() && !obs.contains(&loc) {
                obs.push(loc);
            }
        }
        let obs_len = obs.len();
        drop(obs);
        *lock_or_recover(lit_observatories_counter()) = snapshot.lit_observatories.max(obs_len);
    }
    {
        let mut fnd = lock_or_recover(lit_foundry_locs_registry());
        fnd.clear();
        for loc in snapshot.lit_foundry_coords {
            if !loc.dimension.trim().is_empty() && !fnd.contains(&loc) {
                fnd.push(loc);
            }
        }
        let fnd_len = fnd.len();
        drop(fnd);
        *lock_or_recover(lit_foundries_counter()) = snapshot.lit_foundries.max(fnd_len);
    }
    WATCHMAN_KILLED_BEFORE_TRUTH.store(snapshot.watchman_killed_before_truth, Ordering::Release);
    WATCHMAN_UNLOCKED_VIA_TETHERS.store(snapshot.watchman_unlocked_via_tethers, Ordering::Release);
    RELAY_POD_DROPPED.store(snapshot.relay_pod_dropped, Ordering::Release);
    RELAY_TABLET_DISCOVERED.store(snapshot.relay_tablet_discovered, Ordering::Release);
    HEARD_DISTANT_PULSE.store(snapshot.heard_distant_pulse, Ordering::Release);
    WITNESSED_WATCHMAN_HESITATION.store(snapshot.witnessed_watchman_hesitation, Ordering::Release);
    true
}

pub fn save_memory_file(path: &str) -> bool {
    if path.trim().is_empty() {
        return false;
    }
    // Acquire and drop each MutexGuard in its own statement so zero guards overlap
    // (avoiding Rust struct-literal temporary lifetime extension deadlocks).
    let bonds = { lock_or_recover(bond_registry()).clone() };
    let codex_granted = { lock_or_recover(codex_registry()).clone() };
    let cosmic_vow = { lock_or_recover(vow_registry()).clone() };
    let vision_seen = { lock_or_recover(vision_seen_registry()).clone() };
    let tyrant_defeated = { lock_or_recover(tyrant_defeated_registry()).clone() };
    let star_iron_forged = { lock_or_recover(star_iron_forged_registry()).clone() };
    let opening_meteor_seen = { *lock_or_recover(opening_meteor_flag()) };
    let rekindled_altars = { lock_or_recover(rekindled_altars_registry()).clone() };
    let unlocked_records = { lock_or_recover(unlocked_records_registry()).clone() };
    let lantern_extinguished_count = { *lock_or_recover(lantern_extinguished_counter()) };
    let cold_surrender_deaths = { *lock_or_recover(cold_surrender_counter()) };
    let silence_eclipse_cleared = { *lock_or_recover(silence_eclipse_cleared_flag()) };
    let discovered_tablets = { lock_or_recover(discovered_tablets_registry()).clone() };
    let lit_observatory_coords = { lock_or_recover(lit_observatory_locs_registry()).clone() };
    let lit_foundry_coords = { lock_or_recover(lit_foundry_locs_registry()).clone() };
    let lit_observatories = { (*lock_or_recover(lit_observatories_counter())).max(lit_observatory_coords.len()) };
    let lit_foundries = { (*lock_or_recover(lit_foundries_counter())).max(lit_foundry_coords.len()) };
    let watchman_killed_before_truth = WATCHMAN_KILLED_BEFORE_TRUTH.load(Ordering::Acquire);
    let watchman_unlocked_via_tethers = WATCHMAN_UNLOCKED_VIA_TETHERS.load(Ordering::Acquire);
    let relay_pod_dropped = RELAY_POD_DROPPED.load(Ordering::Acquire);
    let relay_tablet_discovered = RELAY_TABLET_DISCOVERED.load(Ordering::Acquire);
    let heard_distant_pulse = HEARD_DISTANT_PULSE.load(Ordering::Acquire);
    let witnessed_watchman_hesitation = WITNESSED_WATCHMAN_HESITATION.load(Ordering::Acquire);
    let ascension_unlocked =
        ASCENSION_UNLOCKED.load(Ordering::Acquire) || bonds.values().any(|&s| s >= 70);
    if ascension_unlocked {
        ASCENSION_UNLOCKED.store(true, Ordering::Release);
    }
    let visited_dead_earth = VISITED_DEAD_EARTH.load(Ordering::Acquire);
    let watchman_defeated = WATCHMAN_DEFEATED.load(Ordering::Acquire);
    let main_hearth_rekindled = MAIN_HEARTH_REKINDLED.load(Ordering::Acquire);

    let snapshot = MemorySnapshot {
        bonds,
        codex_granted,
        cosmic_vow,
        vision_seen,
        tyrant_defeated,
        star_iron_forged,
        opening_meteor_seen,
        rekindled_altars,
        unlocked_records,
        lantern_extinguished_count,
        cold_surrender_deaths,
        silence_eclipse_cleared,
        ascension_unlocked,
        visited_dead_earth,
        watchman_defeated,
        main_hearth_rekindled,
        discovered_tablets,
        lit_observatories,
        lit_foundries,
        watchman_killed_before_truth,
        watchman_unlocked_via_tethers,
        lit_observatory_coords,
        lit_foundry_coords,
        relay_pod_dropped,
        relay_tablet_discovered,
        heard_distant_pulse,
        witnessed_watchman_hesitation,
    };
    let target = Path::new(path);
    if let Some(parent) = target.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let Ok(json) = serde_json::to_string_pretty(&snapshot) else {
        return false;
    };
    let tmp_path = target.with_extension("json.tmp");
    if fs::write(&tmp_path, &json).is_ok() {
        if fs::rename(&tmp_path, target).is_ok() {
            return true;
        }
        let _ = fs::remove_file(&tmp_path);
    }
    fs::write(target, json).is_ok()
}

#[cfg(test)]
pub fn test_memory_lock() -> std::sync::MutexGuard<'static, ()> {
    static TEST_LOCK: OnceLock<Mutex<()>> = OnceLock::new();
    lock_or_recover(TEST_LOCK.get_or_init(|| Mutex::new(())))
}
