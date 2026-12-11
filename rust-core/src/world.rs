use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

use crate::commands::ModCommand;

pub const SPARK_SHOWER_NIGHT_START_TICK: i64 = 13000;
pub const SPARK_SHOWER_NIGHT_TRIGGER_WINDOW: i64 = 20;
pub const SPARK_SHOWER_DAWN_END_TICK: i64 = 23000;
pub const METEORITE_INTERVAL_TICKS: i64 = 1000;

#[derive(Debug, Clone, Default)]
pub struct SparkShowerState {
    pub active: bool,
    pub manual: bool,
    pub started_world_time: i64,
    pub last_checked_day: i64,
    pub next_meteor_tick: i64,
}

static SPARK_SHOWER_REGISTRY: OnceLock<Mutex<HashMap<i64, SparkShowerState>>> = OnceLock::new();

pub fn spark_shower_registry() -> &'static Mutex<HashMap<i64, SparkShowerState>> {
    SPARK_SHOWER_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn reset_all() {
    crate::state::lock_or_recover(spark_shower_registry()).clear();
}

#[inline]
fn mix64(mut z: u64) -> u64 {
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58476D1CE4E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D049BB133111EB);
    z ^ (z >> 31)
}

/// Returns true if the Spark Shower triggers for the given entropy seed and highest online bond score
/// (18% base chance, boosted to 25% when max bond >= 50).
pub fn roll_spark_shower_probability(seed: u64, max_bond_online: i32) -> bool {
    let threshold = if max_bond_online >= 50 { 25 } else { 18 };
    (mix64(seed) % 100) < threshold
}

pub fn is_spark_shower_active(dim_hash: i64) -> bool {
    crate::state::lock_or_recover(spark_shower_registry())
        .get(&dim_hash)
        .is_some_and(|s| s.active)
}

/// Advances the Overworld Spark Shower night cycle:
/// - Rolls 18% (or 25% if bond >= 50) at timeOfDay == 13000 under clear weather.
/// - Emits SpawnMeteorite every 1000 ticks while active.
/// - Ends cleanly at dawn (timeOfDay == 23000 / daytime transition).
pub fn tick_world_night(
    dim_hash: i64,
    world_time: i64,
    time_of_day: i64,
    is_clear_weather: bool,
    max_bond_online: i32,
    has_players: bool,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let normalized_tod = time_of_day.rem_euclid(24000);
    let day_index = world_time.div_euclid(24000);

    let mut map = crate::state::lock_or_recover(spark_shower_registry());
    let state = map.entry(dim_hash).or_insert_with(|| SparkShowerState {
        last_checked_day: -1,
        ..Default::default()
    });

    if state.active {
        let natural_ended = !state.manual
            && (normalized_tod >= SPARK_SHOWER_DAWN_END_TICK
                || normalized_tod < SPARK_SHOWER_NIGHT_START_TICK);
        let manual_dawn_ended = state.manual
            && normalized_tod >= SPARK_SHOWER_DAWN_END_TICK
            && (world_time - state.started_world_time) >= 100;
        if natural_ended || manual_dawn_ended {
            state.active = false;
            state.manual = false;
            cmds.push(ModCommand::SparkShowerState { active: false });
            return cmds;
        }
    } else if has_players
        && is_clear_weather
        && (SPARK_SHOWER_NIGHT_START_TICK
            ..=SPARK_SHOWER_NIGHT_START_TICK + SPARK_SHOWER_NIGHT_TRIGGER_WINDOW)
            .contains(&normalized_tod)
        && state.last_checked_day != day_index
    {
        state.last_checked_day = day_index;
        let seed = (world_time as u64)
            ^ (dim_hash as u64).wrapping_mul(0x9E3779B97F4A7C15)
            ^ ((day_index as u64).wrapping_mul(0xD1B54A32D192ED03));
        let guaranteed_bond_pulse = max_bond_online >= 55 && !crate::state::has_heard_distant_pulse();
        if guaranteed_bond_pulse || roll_spark_shower_probability(seed, max_bond_online) {
            state.active = true;
            state.manual = false;
            state.started_world_time = world_time;
            state.next_meteor_tick = world_time + METEORITE_INTERVAL_TICKS;
            cmds.push(ModCommand::SparkShowerState { active: true });
        }
    }

    if state.active && has_players && world_time >= state.next_meteor_tick {
        state.next_meteor_tick = world_time + METEORITE_INTERVAL_TICKS;
        cmds.push(ModCommand::SpawnMeteorite);
    }

    cmds
}

/// Immediately starts Spark Shower via `/secretfire event spark_shower`.
pub fn force_start_spark_shower(dim_hash: i64, world_time: i64) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let mut map = crate::state::lock_or_recover(spark_shower_registry());
    let state = map.entry(dim_hash).or_insert_with(|| SparkShowerState {
        last_checked_day: -1,
        ..Default::default()
    });
    state.active = true;
    state.manual = true;
    state.started_world_time = world_time;
    state.next_meteor_tick = world_time + 80; // Quick first meteor for testing, then 1000-tick cadence
    cmds.push(ModCommand::SparkShowerState { active: true });
    cmds
}
