use std::sync::{Mutex, OnceLock};

use crate::state::lock_or_recover;

pub const MAX_BOSS_SLOTS: usize = 16;
pub const TELEMETRY_WINDOW: usize = 60;
pub const OUTCOME_WINDOW: usize = 12;

// Movement & stance tactics
pub const ACTION_HOLD_GUARD: u8 = 0;
pub const ACTION_STRAFE_PRESSURE: u8 = 1;
pub const ACTION_PURSUE: u8 = 3;

// Left Hand (Sol El) — Heavy Obsidian Cleaver (0.0 ..= 4.8 blocks)
pub const ACTION_OVERHEAD_SLAM: u8 = 4;
pub const ACTION_WIDE_CLEAVE: u8 = 5;
pub const ACTION_POMMEL_SHOVE: u8 = 6;

// Right Hand (Sağ El) — Magma Whip (4.5 ..= 12.5 blocks)
pub const ACTION_MOLTEN_SNAG: u8 = 7;
pub const ACTION_LOW_ARC_LASH: u8 = 8;

// Phase 5 — Anti-Cheese & Tactical Counter-Measures
pub const ACTION_ANTI_PILLAR: u8 = 9;
pub const ACTION_TUNNEL_RESPONSE: u8 = 10;
pub const ACTION_CORE_NOVA: u8 = 11;
pub const ACTION_SNIFF_TRACK: u8 = 13;
pub const ACTION_FIRESTORM_VORTEX: u8 = 14;
pub const ACTION_SECRET_FIRE_AWAKENING: u8 = 15;

// Cooldown / readiness bitmask flags passed from Java
pub const CD_READY_CLEAVER: i32 = 1 << 0;
pub const CD_READY_SHOVE: i32 = 1 << 1;
pub const CD_READY_WHIP: i32 = 1 << 2;
pub const CD_READY_NOVA: i32 = 1 << 3;
pub const CD_FLAG_POST_PAUSE: i32 = 1 << 4;
pub const CD_FLAG_CAN_SEE: i32 = 1 << 5;
pub const CD_FLAG_ANCHOR_EDGE: i32 = 1 << 6;
pub const CD_FLAG_EXHAUSTED: i32 = 1 << 7;
pub const CD_READY_SNIFF: i32 = 1 << 9;
pub const CD_FLAG_LOCKDOWN_TETHER: i32 = 1 << 10;
pub const CD_FLAG_SNIFF_REVEALED: i32 = 1 << 11;
pub const CD_FLAG_PLAYER_AIRBORNE: i32 = 1 << 12;
pub const CD_FLAG_HABITUAL_JUMPER: i32 = 1 << 13;
pub const CD_FLAG_PLAYER_FLANKING: i32 = 1 << 14;
pub const CD_FLAG_LAST_BLOCKED: i32 = 1 << 15;
pub const CD_FLAG_LAST_MISSED: i32 = 1 << 16;
pub const CD_FLAG_HEARTH_FLANKED: i32 = 1 << 17;
pub const CD_FLAG_WHIP_SWEEP_CLEAR: i32 = 1 << 18;
pub const CD_READY_FIRESTORM: i32 = 1 << 19;
pub const CD_FLAG_PHASE2_LOCKED: i32 = 1 << 20;
pub const CD_FLAG_AWAKENING_READY: i32 = 1 << 21;

/// Exact 65% score reduction when repeating the same attack consecutively.
pub const STALE_MOVE_MULTIPLIER: f32 = 0.35;

/// Swing outcome markers stored in fixed-size ring buffer.
pub const OUTCOME_MISS: u8 = 0;
pub const OUTCOME_HIT: u8 = 1;
pub const OUTCOME_DODGED: u8 = 2;

#[derive(Clone, Copy)]
pub struct TelemetrySample {
    pub dist: f32,
    pub dy: f32,
    pub strafe_vel: f32,
    pub radial_vel: f32,
    pub shield_up_ticks: u16,
    pub flags: u8,
}

impl TelemetrySample {
    pub const FLAG_USING_ITEM: u8 = 1 << 0;
    pub const FLAG_LANTERN_ACTIVE: u8 = 1 << 1;
    pub const FLAG_SHIELD_DOME_ACTIVE: u8 = 1 << 2;
    pub const FLAG_AIRBORNE: u8 = 1 << 3;
    pub const FLAG_FLANKING: u8 = 1 << 4;
    pub const FLAG_SHIELD_HELD: u8 = 1 << 5;

    pub const fn empty() -> Self {
        Self {
            dist: 0.0,
            dy: 0.0,
            strafe_vel: 0.0,
            radial_vel: 0.0,
            shield_up_ticks: 0,
            flags: 0,
        }
    }
}

/// Aggregated 60-tick player combat profile computed purely on the stack (zero heap allocation).
#[derive(Clone, Copy, Debug)]
pub struct PlayerCombatTelemetry {
    pub dist: f32,
    pub dy: f32,
    pub strafe_velocity: f32,
    pub mean_abs_strafe: f32,
    pub radial_velocity: f32,
    pub mean_radial_velocity: f32,
    pub shield_up_ticks: u16,
    pub shield_hold_ratio: f32,
    pub using_item_ratio: f32,
    pub airborne_ratio: f32,
    pub flanking_ratio: f32,
    pub is_using_item: bool,
    pub ember_lantern_active: bool,
    pub ember_shield_active: bool,
    pub dodge_rate: f32,
}

#[derive(Clone, Copy)]
struct BossSlot {
    active: bool,
    boss_id: i32,
    last_world_tick: i64,
    samples: [TelemetrySample; TELEMETRY_WINDOW],
    sample_head: usize,
    sample_len: usize,
    outcomes: [u8; OUTCOME_WINDOW],
    outcome_head: usize,
    outcome_len: usize,
    last_attack_action: u8,
    repeat_streak: u8,
    is_phase2: bool,
}

impl BossSlot {
    const fn empty() -> Self {
        Self {
            active: false,
            boss_id: 0,
            last_world_tick: 0,
            samples: [TelemetrySample::empty(); TELEMETRY_WINDOW],
            sample_head: 0,
            sample_len: 0,
            outcomes: [OUTCOME_MISS; OUTCOME_WINDOW],
            outcome_head: 0,
            outcome_len: 0,
            last_attack_action: 0,
            repeat_streak: 0,
            is_phase2: false,
        }
    }

    fn reset(&mut self, boss_id: i32, world_tick: i64) {
        *self = Self::empty();
        self.active = true;
        self.boss_id = boss_id;
        self.last_world_tick = world_tick;
    }

    fn push_sample(&mut self, world_tick: i64, sample: TelemetrySample) {
        if world_tick != self.last_world_tick || self.sample_len == 0 {
            self.samples[self.sample_head] = sample;
            self.sample_head = (self.sample_head + 1) % TELEMETRY_WINDOW;
            if self.sample_len < TELEMETRY_WINDOW {
                self.sample_len += 1;
            }
            self.last_world_tick = world_tick;
        } else {
            let prev_idx = if self.sample_head == 0 {
                TELEMETRY_WINDOW - 1
            } else {
                self.sample_head - 1
            };
            self.samples[prev_idx] = sample;
        }
    }

    fn push_outcome(&mut self, outcome: u8) {
        self.outcomes[self.outcome_head] = outcome;
        self.outcome_head = (self.outcome_head + 1) % OUTCOME_WINDOW;
        if self.outcome_len < OUTCOME_WINDOW {
            self.outcome_len += 1;
        }
    }

    fn record_chosen_attack(&mut self, action: u8) {
        if !is_offensive_commit(action) {
            return;
        }
        if self.last_attack_action == action {
            self.repeat_streak = self.repeat_streak.saturating_add(1);
        } else {
            self.last_attack_action = action;
            self.repeat_streak = 1;
        }
    }

    fn summarize(&self, latest: TelemetrySample) -> PlayerCombatTelemetry {
        if self.sample_len == 0 {
            return PlayerCombatTelemetry {
                dist: latest.dist,
                dy: latest.dy,
                strafe_velocity: latest.strafe_vel,
                mean_abs_strafe: latest.strafe_vel.abs(),
                radial_velocity: latest.radial_vel,
                mean_radial_velocity: latest.radial_vel,
                shield_up_ticks: latest.shield_up_ticks,
                shield_hold_ratio: if (latest.flags & TelemetrySample::FLAG_SHIELD_HELD) != 0 {
                    1.0
                } else {
                    0.0
                },
                using_item_ratio: if (latest.flags & TelemetrySample::FLAG_USING_ITEM) != 0 {
                    1.0
                } else {
                    0.0
                },
                airborne_ratio: if (latest.flags & TelemetrySample::FLAG_AIRBORNE) != 0 {
                    1.0
                } else {
                    0.0
                },
                flanking_ratio: if (latest.flags & TelemetrySample::FLAG_FLANKING) != 0 {
                    1.0
                } else {
                    0.0
                },
                is_using_item: (latest.flags & TelemetrySample::FLAG_USING_ITEM) != 0,
                ember_lantern_active: (latest.flags & TelemetrySample::FLAG_LANTERN_ACTIVE) != 0,
                ember_shield_active: (latest.flags & TelemetrySample::FLAG_SHIELD_DOME_ACTIVE) != 0,
                dodge_rate: 0.0,
            };
        }

        let mut sum_abs_strafe = 0.0_f32;
        let mut sum_radial = 0.0_f32;
        let mut item_count = 0_u32;
        let mut shield_count = 0_u32;
        let mut airborne_count = 0_u32;
        let mut flank_count = 0_u32;
        let mut evasive_frames = 0_u32;

        for i in 0..self.sample_len {
            let s = self.samples[i];
            let abs_st = s.strafe_vel.abs();
            sum_abs_strafe += abs_st;
            sum_radial += s.radial_vel;
            if (s.flags & TelemetrySample::FLAG_USING_ITEM) != 0 {
                item_count += 1;
            }
            if (s.flags & TelemetrySample::FLAG_SHIELD_HELD) != 0 || s.shield_up_ticks > 0 {
                shield_count += 1;
            }
            if (s.flags & TelemetrySample::FLAG_AIRBORNE) != 0 {
                airborne_count += 1;
            }
            if (s.flags & TelemetrySample::FLAG_FLANKING) != 0 || abs_st >= 0.14 {
                flank_count += 1;
            }
            if abs_st > 0.19 || s.radial_vel > 0.17 {
                evasive_frames += 1;
            }
        }

        let inv_n = 1.0 / (self.sample_len as f32);
        let outcome_dodge_rate = if self.outcome_len > 0 {
            let mut dodges = 0_u32;
            for i in 0..self.outcome_len {
                if self.outcomes[i] == OUTCOME_DODGED {
                    dodges += 1;
                }
            }
            (dodges as f32) / (self.outcome_len as f32)
        } else {
            0.0
        };

        let kinematic_evasion = clamp01((evasive_frames as f32) * inv_n * 0.65);
        let combined_dodge_rate = if self.outcome_len >= 2 {
            clamp01(outcome_dodge_rate * 0.80 + kinematic_evasion * 0.20)
        } else {
            outcome_dodge_rate.max(kinematic_evasion * 0.55)
        };

        PlayerCombatTelemetry {
            dist: latest.dist,
            dy: latest.dy,
            strafe_velocity: latest.strafe_vel,
            mean_abs_strafe: sum_abs_strafe * inv_n,
            radial_velocity: latest.radial_vel,
            mean_radial_velocity: sum_radial * inv_n,
            shield_up_ticks: latest.shield_up_ticks,
            shield_hold_ratio: (shield_count as f32) * inv_n,
            using_item_ratio: (item_count as f32) * inv_n,
            airborne_ratio: (airborne_count as f32) * inv_n,
            flanking_ratio: (flank_count as f32) * inv_n,
            is_using_item: (latest.flags & TelemetrySample::FLAG_USING_ITEM) != 0,
            ember_lantern_active: (latest.flags & TelemetrySample::FLAG_LANTERN_ACTIVE) != 0,
            ember_shield_active: (latest.flags & TelemetrySample::FLAG_SHIELD_DOME_ACTIVE) != 0,
            dodge_rate: combined_dodge_rate,
        }
    }
}

struct BossAiTable {
    slots: [BossSlot; MAX_BOSS_SLOTS],
}

impl BossAiTable {
    const fn new() -> Self {
        Self {
            slots: [BossSlot::empty(); MAX_BOSS_SLOTS],
        }
    }

    fn clear_all(&mut self) {
        self.slots = [BossSlot::empty(); MAX_BOSS_SLOTS];
    }

    fn remove(&mut self, boss_id: i32) {
        for slot in &mut self.slots {
            if slot.active && slot.boss_id == boss_id {
                *slot = BossSlot::empty();
            }
        }
    }

    fn get_or_alloc(&mut self, boss_id: i32, world_tick: i64) -> &mut BossSlot {
        let mut free_idx: Option<usize> = None;
        let mut oldest_idx: usize = 0;
        let mut oldest_tick: i64 = i64::MAX;

        for i in 0..MAX_BOSS_SLOTS {
            if self.slots[i].active && self.slots[i].boss_id == boss_id {
                return &mut self.slots[i];
            }
            if !self.slots[i].active && free_idx.is_none() {
                free_idx = Some(i);
            }
            if self.slots[i].last_world_tick < oldest_tick {
                oldest_tick = self.slots[i].last_world_tick;
                oldest_idx = i;
            }
        }

        let chosen = free_idx.unwrap_or(oldest_idx);
        self.slots[chosen].reset(boss_id, world_tick);
        &mut self.slots[chosen]
    }
}

fn boss_table() -> &'static Mutex<BossAiTable> {
    static TABLE: OnceLock<Mutex<BossAiTable>> = OnceLock::new();
    TABLE.get_or_init(|| Mutex::new(BossAiTable::new()))
}

pub fn reset_all_boss_ai() {
    lock_or_recover(boss_table()).clear_all();
}

pub fn remove_boss_ai(boss_id: i32) {
    lock_or_recover(boss_table()).remove(boss_id);
}

pub fn record_boss_swing_outcome(boss_id: i32, world_tick: i64, hit_landed: bool, player_dodged: bool) {
    let mut table = lock_or_recover(boss_table());
    let slot = table.get_or_alloc(boss_id, world_tick);
    let marker = if hit_landed {
        OUTCOME_HIT
    } else if player_dodged {
        OUTCOME_DODGED
    } else {
        OUTCOME_MISS
    };
    slot.push_outcome(marker);
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct TacticalDecision {
    pub action_id: u8,
    pub anticipation_scale_pct: u8,
    pub strafe_dir: i8,
    pub subvariant: u8,
    pub score_milli: u16,
    pub is_phase2: bool,
}

impl TacticalDecision {
    pub fn pack(self) -> i64 {
        let strafe_enc: u8 = match self.strafe_dir {
            d if d < 0 => 0,
            0 => 1,
            _ => 2,
        };
        let phase_bit: i64 = if self.is_phase2 { 1 } else { 0 };
        (self.action_id as i64)
            | ((self.anticipation_scale_pct as i64) << 8)
            | ((strafe_enc as i64) << 16)
            | ((self.subvariant as i64) << 24)
            | ((self.score_milli as i64) << 32)
            | (phase_bit << 48)
    }

    pub fn unpack(packed: i64) -> Self {
        let action_id = (packed & 0xFF) as u8;
        let anticipation_scale_pct = ((packed >> 8) & 0xFF) as u8;
        let strafe_enc = ((packed >> 16) & 0xFF) as u8;
        let subvariant = ((packed >> 24) & 0xFF) as u8;
        let score_milli = ((packed >> 32) & 0xFFFF) as u16;
        let is_phase2 = ((packed >> 48) & 1) != 0;
        let strafe_dir = match strafe_enc {
            0 => -1,
            2 => 1,
            _ => 0,
        };
        Self {
            action_id,
            anticipation_scale_pct,
            strafe_dir,
            subvariant,
            score_milli,
            is_phase2,
        }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct BossEvalInput {
    pub boss_id: i32,
    pub world_tick: i64,
    pub dist: f32,
    pub dy: f32,
    pub strafe_vel: f32,
    pub radial_vel: f32,
    pub shield_up_ticks: u16,
    pub is_using_item: bool,
    pub ember_lantern_active: bool,
    pub ember_shield_active: bool,
    pub boss_hp_ratio: f32,
    pub posture_ratio: f32,
    pub tunnel_blocked: bool,
    pub cooldown_mask: i32,
}

#[inline]
pub fn clamp01(v: f32) -> f32 {
    if v.is_nan() || v <= 0.0 {
        0.0
    } else if v >= 1.0 {
        1.0
    } else {
        v
    }
}

#[inline]
pub fn inverse_lerp01(x: f32, a: f32, b: f32) -> f32 {
    if (b - a).abs() < 1.0e-5 {
        return if x >= b { 1.0 } else { 0.0 };
    }
    clamp01((x - a) / (b - a))
}

#[inline]
pub fn smoothstep01(t: f32) -> f32 {
    let c = clamp01(t);
    c * c * (3.0 - 2.0 * c)
}

#[inline]
pub fn quadratic01(t: f32) -> f32 {
    let c = clamp01(t);
    c * c
}

#[inline]
pub fn logistic01(t: f32, k: f32, mid: f32) -> f32 {
    let c = clamp01(t);
    clamp01(1.0 / (1.0 + (-k * (c - mid)).exp()))
}

#[inline]
pub fn bell_curve01(x: f32, center: f32, half_width: f32) -> f32 {
    if half_width <= 1.0e-5 {
        return 0.0;
    }
    let norm = ((x - center) / half_width).abs();
    if norm >= 1.0 {
        0.0
    } else {
        smoothstep01(1.0 - norm)
    }
}

/// Dave Mark's utility compensation factor keeping 0.0 as a strict veto.
#[inline]
pub fn compensate(product: f32, factor_count: usize) -> f32 {
    if product <= 0.0 {
        return 0.0;
    }
    if factor_count <= 1 {
        return clamp01(product);
    }
    let clamped = clamp01(product);
    let mod_factor = 1.0 - (1.0 / (factor_count as f32));
    let make_up = (1.0 - clamped) * mod_factor;
    clamp01(clamped + make_up * clamped)
}

#[inline]
fn is_offensive_commit(action: u8) -> bool {
    matches!(
        action,
        ACTION_OVERHEAD_SLAM
            | ACTION_WIDE_CLEAVE
            | ACTION_POMMEL_SHOVE
            | ACTION_MOLTEN_SNAG
            | ACTION_LOW_ARC_LASH
            | ACTION_ANTI_PILLAR
            | ACTION_CORE_NOVA
            | ACTION_TUNNEL_RESPONSE
            | ACTION_SNIFF_TRACK
            | ACTION_FIRESTORM_VORTEX
    )
}

#[inline]
fn stale_move_factor(candidate: u8, last_action: u8, repeat_streak: u8) -> f32 {
    if candidate != last_action {
        1.0
    } else if repeat_streak >= 2 {
        0.14
    } else {
        STALE_MOVE_MULTIPLIER
    }
}

pub fn evaluate_boss_tactic(input: BossEvalInput) -> TacticalDecision {
    let player_airborne = (input.cooldown_mask & CD_FLAG_PLAYER_AIRBORNE) != 0;
    let habitual_jumper = (input.cooldown_mask & CD_FLAG_HABITUAL_JUMPER) != 0;
    let player_flanking = (input.cooldown_mask & CD_FLAG_PLAYER_FLANKING) != 0;
    let last_blocked = (input.cooldown_mask & CD_FLAG_LAST_BLOCKED) != 0;
    let last_missed = (input.cooldown_mask & CD_FLAG_LAST_MISSED) != 0;
    let hearth_flanked = (input.cooldown_mask & CD_FLAG_HEARTH_FLANKED) != 0;

    let mut flags = 0_u8;
    if input.is_using_item {
        flags |= TelemetrySample::FLAG_USING_ITEM;
    }
    if input.ember_lantern_active {
        flags |= TelemetrySample::FLAG_LANTERN_ACTIVE;
    }
    if input.ember_shield_active {
        flags |= TelemetrySample::FLAG_SHIELD_DOME_ACTIVE;
    }
    if player_airborne {
        flags |= TelemetrySample::FLAG_AIRBORNE;
    }
    if player_flanking {
        flags |= TelemetrySample::FLAG_FLANKING;
    }
    if input.shield_up_ticks > 0 {
        flags |= TelemetrySample::FLAG_SHIELD_HELD;
    }

    // One NaN sample would poison the 60-tick averages that drive every tactic choice.
    let finite_or_zero = |v: f32| if v.is_finite() { v } else { 0.0 };
    let sample = TelemetrySample {
        dist: finite_or_zero(input.dist).max(0.0),
        dy: finite_or_zero(input.dy),
        strafe_vel: finite_or_zero(input.strafe_vel),
        radial_vel: finite_or_zero(input.radial_vel),
        shield_up_ticks: input.shield_up_ticks,
        flags,
    };

    let mut table = lock_or_recover(boss_table());
    let slot = table.get_or_alloc(input.boss_id, input.world_tick);
    slot.push_sample(input.world_tick, sample);
    if (input.cooldown_mask & CD_FLAG_PHASE2_LOCKED) != 0 {
        slot.is_phase2 = true;
    }
    let profile = slot.summarize(sample);

    let strafe_counter_dir: i8 = if profile.strafe_velocity > 0.04 {
        1
    } else if profile.strafe_velocity < -0.04 {
        -1
    } else if (input.world_tick / 50) % 2 == 0 {
        1
    } else {
        -1
    };

    if (input.cooldown_mask & CD_FLAG_AWAKENING_READY) != 0
        && input.boss_hp_ratio <= 0.50
        && !slot.is_phase2
    {
        slot.is_phase2 = true;
        return TacticalDecision {
            action_id: ACTION_SECRET_FIRE_AWAKENING,
            anticipation_scale_pct: 100,
            strafe_dir: strafe_counter_dir,
            subvariant: 0,
            score_milli: 1000,
            is_phase2: true,
        };
    }
    let locked_phase2 = slot.is_phase2;

    let cleaver_ready = (input.cooldown_mask & CD_READY_CLEAVER) != 0;
    let shove_ready = (input.cooldown_mask & CD_READY_SHOVE) != 0;
    let whip_ready = (input.cooldown_mask & CD_READY_WHIP) != 0;
    let nova_ready = (input.cooldown_mask & CD_READY_NOVA) != 0;
    let _lockdown_tether = (input.cooldown_mask & CD_FLAG_LOCKDOWN_TETHER) != 0;
    let sniff_ready = (input.cooldown_mask & CD_READY_SNIFF) != 0;
    let sniff_revealed = (input.cooldown_mask & CD_FLAG_SNIFF_REVEALED) != 0;
    let post_pause = (input.cooldown_mask & CD_FLAG_POST_PAUSE) != 0;
    let can_see = (input.cooldown_mask & CD_FLAG_CAN_SEE) != 0 || sniff_revealed;
    let anchor_edge = (input.cooldown_mask & CD_FLAG_ANCHOR_EDGE) != 0;
    let exhausted = (input.cooldown_mask & CD_FLAG_EXHAUSTED) != 0;
    let whip_sweep_clear = (input.cooldown_mask & CD_FLAG_WHIP_SWEEP_CLEAR) != 0;
    let firestorm_ready = (input.cooldown_mask & CD_READY_FIRESTORM) != 0;
    let whip_range_allowed = profile.dist >= 3.0;

    let rage = if exhausted {
        0.0
    } else {
        clamp01(1.0 - clamp01(input.boss_hp_ratio))
    };

    // Phase 5.2: Narrow 1x2 tunnel / doorway obstruction counter-measure
    if input.tunnel_blocked {
        if whip_ready && whip_range_allowed && can_see && profile.dist <= 11.0 {
            let decision = TacticalDecision {
                action_id: ACTION_TUNNEL_RESPONSE,
                anticipation_scale_pct: 100,
                strafe_dir: strafe_counter_dir,
                subvariant: 0, // Linear whip thrust straight into the 1x2 opening
                score_milli: 940,
                is_phase2: locked_phase2,
            };
            slot.record_chosen_attack(ACTION_TUNNEL_RESPONSE);
            return decision;
        }
        return TacticalDecision {
            action_id: ACTION_TUNNEL_RESPONSE,
            anticipation_scale_pct: 100,
            strafe_dir: strafe_counter_dir,
            subvariant: 1, // Step laterally out of tunnel line-of-sight
            score_milli: 880,
            is_phase2: locked_phase2,
        };
    }

    // Immediate personal-space reflex even during brief post-attack observation pause
    if shove_ready && profile.dist <= 2.0 && profile.dy.abs() <= 2.2 && (can_see || profile.dist <= 1.6) {
        let closeness = smoothstep01(inverse_lerp01(profile.dist, 2.05, 0.8));
        let score = clamp01(closeness * stale_move_factor(ACTION_POMMEL_SHOVE, slot.last_attack_action, slot.repeat_streak));
        if score >= 0.42 || !post_pause {
            let decision = TacticalDecision {
                action_id: ACTION_POMMEL_SHOVE,
                anticipation_scale_pct: 100,
                strafe_dir: strafe_counter_dir,
                subvariant: 0,
                score_milli: (score * 1000.0).round() as u16,
                is_phase2: locked_phase2,
            };
            slot.record_chosen_attack(ACTION_POMMEL_SHOVE);
            return decision;
        }
    }

    if post_pause {
        return select_movement_stance(
            &profile,
            strafe_counter_dir,
            anchor_edge,
            last_blocked || last_missed,
            hearth_flanked,
            locked_phase2,
        );
    }

    let mut best_action = ACTION_HOLD_GUARD;
    let mut best_subvariant = 0_u8;
    let mut best_score = 0.0_f32;

    // 1. Phase 5.1: Anti-Pillar Response (dy >= 2.8 blocks; never whip below 3.0 blocks)
    if profile.dy >= 2.8 && profile.dist <= 13.0 && ((whip_ready && whip_range_allowed) || cleaver_ready) {
        let height_urgency = logistic01(inverse_lerp01(profile.dy, 2.6, 5.5), 8.0, 0.25);
        let range_fit = smoothstep01(inverse_lerp01(profile.dist, 13.5, 2.0));
        let stale = stale_move_factor(ACTION_ANTI_PILLAR, slot.last_attack_action, slot.repeat_streak);
        let score = compensate(height_urgency * range_fit * stale, 3) * 0.99;
        let sub = if whip_ready && whip_range_allowed && can_see { 0 } else { 1 }; // 0 = upward magma whip yank, 1 = vertical ground shock
        if score > best_score {
            best_score = score;
            best_action = ACTION_ANTI_PILLAR;
            best_subvariant = sub;
        }
    }

    // 2. Left Hand — Overhead Tectonic Slam (0.0..=4.8m, shield breaker + conical ground fissure)
    let heavy_shield_habit = profile.shield_up_ticks >= 4 || profile.shield_hold_ratio >= 0.42 || profile.ember_shield_active;
    if cleaver_ready && (can_see || profile.dist <= 3.6) && profile.dist <= 4.8 && profile.dy.abs() < 2.8 {
        let range_fit = bell_curve01(profile.dist, 3.1, 2.3).max(smoothstep01(inverse_lerp01(profile.dist, 4.85, 2.2)) * 0.86);
        let shield_factor = if heavy_shield_habit {
            logistic01((profile.shield_up_ticks as f32) / 24.0 + profile.shield_hold_ratio * 0.55 + if profile.ember_shield_active { 0.7 } else { 0.35 }, 7.0, 0.35)
                .max(0.95)
        } else {
            // Penalize slow vertical slam if target is sprinting sideways rapidly without shielding
            (0.68 - clamp01(profile.mean_abs_strafe * 1.4) * 0.26).max(0.36)
        };
        let lantern_focus = if profile.ember_lantern_active { 1.04 } else { 1.0 };
        let snag_combo = if matches!(slot.last_attack_action, ACTION_MOLTEN_SNAG | ACTION_ANTI_PILLAR) {
            1.14
        } else {
            1.0
        };
        let item_punish = if profile.is_using_item { 1.12 } else { 1.0 };
        let stale = stale_move_factor(ACTION_OVERHEAD_SLAM, slot.last_attack_action, slot.repeat_streak);
        let raw = compensate(range_fit * shield_factor * stale, 3)
            * lantern_focus
            * snag_combo
            * item_punish
            * if heavy_shield_habit {
                1.05
            } else {
                0.86
            };
        let score = clamp01(raw);
        if score > best_score {
            best_score = score;
            best_action = ACTION_OVERHEAD_SLAM;
            best_subvariant = 0;
        }
    }

    // 3. Left Hand — Wide 250° Cleave (0.0..=5.1m, catches lateral/rear flankers & punishes item usage)
    if cleaver_ready && (can_see || profile.dist <= 3.8) && profile.dist <= 5.1 && profile.dy.abs() < 2.8 {
        let range_fit = smoothstep01(inverse_lerp01(profile.dist, 5.15, 2.0));
        let strafe_catch = clamp01(
            0.64 + clamp01(profile.strafe_velocity.abs() * 2.5 + profile.mean_abs_strafe * 1.7 + profile.flanking_ratio * 0.85) * 0.36
        );
        let shield_deterrent = if profile.shield_up_ticks >= 6 || profile.shield_hold_ratio >= 0.55 { 0.38 } else { 1.0 };
        let flank_boost = if player_flanking || profile.flanking_ratio >= 0.35 || profile.strafe_velocity.abs() >= 0.16 { 1.12 } else { 1.0 };
        let snag_combo = if matches!(slot.last_attack_action, ACTION_MOLTEN_SNAG | ACTION_ANTI_PILLAR) {
            1.16
        } else {
            1.0
        };
        let item_punish = if profile.is_using_item || profile.using_item_ratio >= 0.22 { 1.14 } else { 1.0 };
        let stale = stale_move_factor(ACTION_WIDE_CLEAVE, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(
            compensate(range_fit * strafe_catch * shield_deterrent * stale, 4)
                * (0.91 + rage * 0.06)
                * flank_boost
                * snag_combo
                * item_punish,
        );
        if score > best_score {
            best_score = score;
            best_action = ACTION_WIDE_CLEAVE;
            best_subvariant = 0;
        }
    }

    // 4. Left Hand — Pommel Shove (<= 2.0m crowding punisher)
    if shove_ready && profile.dist <= 2.0 && profile.dy.abs() <= 2.2 {
        let crowd_curve = quadratic01(inverse_lerp01(profile.dist, 2.05, 0.75)).max(0.76);
        let stale = stale_move_factor(ACTION_POMMEL_SHOVE, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(compensate(crowd_curve * stale, 2) * 0.94);
        if score > best_score {
            best_score = score;
            best_action = ACTION_POMMEL_SHOVE;
            best_subvariant = 0;
        }
    }

    // 5. Right Hand — Molten Snag (`whip_snag_pull`: strictly 4.5..=11.0 blocks AND target retreating/healing or airborne!)
    let anti_air_active = player_airborne || habitual_jumper || profile.airborne_ratio >= 0.25 || profile.dy >= 0.85;
    let target_retreating = profile.radial_velocity > 0.04 || profile.mean_radial_velocity > 0.03;
    let target_healing_or_item = profile.is_using_item || profile.using_item_ratio >= 0.15;
    if whip_ready
        && whip_range_allowed
        && can_see
        && (4.5..=11.0).contains(&profile.dist)
        && profile.dy < 2.8
        && (target_retreating || target_healing_or_item || anti_air_active || sniff_revealed)
    {
        let range_bell = bell_curve01(profile.dist, 7.6, 3.6).max(0.62);
        let mut punish_trigger = 0.45_f32;
        if target_healing_or_item {
            punish_trigger += 0.50;
        }
        if target_retreating {
            punish_trigger += 0.38;
        }
        if anti_air_active {
            punish_trigger += 0.46;
        }
        if sniff_revealed {
            punish_trigger += 0.40;
        }
        punish_trigger = clamp01(punish_trigger);
        let stale = stale_move_factor(ACTION_MOLTEN_SNAG, slot.last_attack_action, slot.repeat_streak);
        let boost = if anti_air_active {
            1.14
        } else if target_healing_or_item || target_retreating {
            1.06
        } else {
            0.88
        };
        let score = clamp01(compensate(range_bell * punish_trigger * stale, 3) * boost);
        if score > best_score {
            best_score = score;
            best_action = ACTION_MOLTEN_SNAG;
            best_subvariant = if anti_air_active { 2 } else { 0 };
        }
    }

    // 6. Right Hand — Low Arc Lash (`low_whip_sweep`: strictly 3.0..=6.5 blocks AND solid-wall clear sweep arc!)
    if whip_ready
        && whip_range_allowed
        && whip_sweep_clear
        && can_see
        && (3.0..=6.5).contains(&profile.dist)
        && profile.dy.abs() <= 2.2
    {
        let range_bell = bell_curve01(profile.dist, 4.75, 1.85).max(0.64);
        let lateral_control = clamp01(0.62 + profile.mean_abs_strafe * 1.65 + profile.flanking_ratio * 0.50);
        let item_defer = if profile.is_using_item { 0.78 } else { 1.0 };
        let shield_bypass = if profile.shield_hold_ratio >= 0.45 || profile.shield_up_ticks >= 8 { 1.14 } else { 1.0 };
        let shove_combo = if slot.last_attack_action == ACTION_POMMEL_SHOVE { 1.16 } else { 1.0 };
        let stale = stale_move_factor(ACTION_LOW_ARC_LASH, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(compensate(range_bell * lateral_control * item_defer * stale, 4) * 0.91 * shove_combo * shield_bypass);
        if score > best_score {
            best_score = score;
            best_action = ACTION_LOW_ARC_LASH;
            best_subvariant = 0;
        }
    }

    // 7. Phase 2 Core Nova (close-mid pressure release when boss HP <= 50%, suppressed when Watchman is exhausted)
    if !exhausted && nova_ready && input.boss_hp_ratio <= 0.50 && profile.dist <= 6.2 && profile.dy.abs() <= 2.6 {
        let prox = smoothstep01(inverse_lerp01(profile.dist, 6.4, 2.2));
        let desperation = clamp01(0.55 + rage * 0.40 + (1.0 - clamp01(input.posture_ratio)) * 0.15);
        let stale = stale_move_factor(ACTION_CORE_NOVA, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(compensate(prox * desperation * stale, 3) * 0.92);
        if score > best_score {
            best_score = score;
            best_action = ACTION_CORE_NOVA;
            best_subvariant = 0;
        }
    }

    // 7b. Dumbledore-Inspired Firestorm Vortex (Mid-Range Signature 4.0..=10.0m, 8s Flame Wall)
    if !exhausted
        && firestorm_ready
        && can_see
        && (4.0..=10.0).contains(&profile.dist)
        && profile.dy.abs() <= 3.0
    {
        let range_bell = bell_curve01(profile.dist, 6.8, 3.3).max(0.74);
        let phase_boost = if input.boss_hp_ratio <= 0.50 { 1.12 } else { 1.02 };
        let tactic_urgency = clamp01(
            0.76 + profile.mean_abs_strafe * 0.85
                + if profile.shield_hold_ratio >= 0.30 || profile.is_using_item { 0.16 } else { 0.0 }
                + if profile.radial_velocity > 0.03 { 0.10 } else { 0.0 }
        );
        let stale = stale_move_factor(ACTION_FIRESTORM_VORTEX, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(compensate(range_bell * tactic_urgency * stale, 3) * 0.96 * phase_boost);
        if score > best_score {
            best_score = score;
            best_action = ACTION_FIRESTORM_VORTEX;
            best_subvariant = 0;
        }
    }

    // 8. Heavy Colossus Step-Up: boss steps steadily up 1.6m ledges in heavy_walk without teleport/leap

    // 9. Warden-Style Sniff Tracking (when target hides behind monoliths/cover out of LOS)
    let raw_los = (input.cooldown_mask & CD_FLAG_CAN_SEE) != 0;
    if sniff_ready
        && !sniff_revealed
        && profile.dist >= 2.6
        && profile.dist <= 22.0
        && !raw_los
    {
        let cover_urgency = 0.94;
        let range_fit = smoothstep01(inverse_lerp01(profile.dist, 22.0, 3.2)).max(0.65);
        let stale = stale_move_factor(ACTION_SNIFF_TRACK, slot.last_attack_action, slot.repeat_streak);
        let score = clamp01(compensate(cover_urgency * range_fit * stale, 3) * 0.97);
        if score > best_score {
            best_score = score;
            best_action = ACTION_SNIFF_TRACK;
            best_subvariant = 0;
        }
    }

    if best_action != ACTION_HOLD_GUARD && best_score >= 0.22 {
        // Feint / Delayed Timing: extend heavy sword anticipation by +25% when player exhibits high early-dodge rate
        let anticipation_scale_pct = if matches!(best_action, ACTION_OVERHEAD_SLAM | ACTION_WIDE_CLEAVE)
            && profile.dodge_rate >= 0.45
        {
            125
        } else {
            100
        };

        slot.record_chosen_attack(best_action);
        return TacticalDecision {
            action_id: best_action,
            anticipation_scale_pct,
            strafe_dir: strafe_counter_dir,
            subvariant: best_subvariant,
            score_milli: (best_score * 1000.0).round() as u16,
            is_phase2: locked_phase2,
        };
    }

    select_movement_stance(
        &profile,
        strafe_counter_dir,
        anchor_edge,
        last_blocked || last_missed,
        hearth_flanked,
        locked_phase2,
    )
}

fn select_movement_stance(
    profile: &PlayerCombatTelemetry,
    strafe_dir: i8,
    anchor_edge: bool,
    _force_strafe_reposition: bool,
    _hearth_flanked: bool,
    is_phase2: bool,
) -> TacticalDecision {
    if anchor_edge {
        TacticalDecision {
            action_id: ACTION_HOLD_GUARD,
            anticipation_scale_pct: 100,
            strafe_dir,
            subvariant: 0,
            score_milli: 640,
            is_phase2,
        }
    } else if profile.dist > 2.4 {
        TacticalDecision {
            action_id: ACTION_PURSUE,
            anticipation_scale_pct: 100,
            strafe_dir,
            subvariant: 0,
            score_milli: 720,
            is_phase2,
        }
    } else {
        TacticalDecision {
            action_id: ACTION_HOLD_GUARD,
            anticipation_scale_pct: 100,
            strafe_dir,
            subvariant: 0,
            score_milli: 660,
            is_phase2,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn base_input(boss_id: i32, world_tick: i64) -> BossEvalInput {
        BossEvalInput {
            boss_id,
            world_tick,
            dist: 3.4,
            dy: 0.0,
            strafe_vel: 0.0,
            radial_vel: 0.0,
            shield_up_ticks: 0,
            is_using_item: false,
            ember_lantern_active: false,
            ember_shield_active: false,
            boss_hp_ratio: 0.85,
            posture_ratio: 1.0,
            tunnel_blocked: false,
            cooldown_mask: CD_READY_CLEAVER | CD_READY_SHOVE | CD_READY_WHIP | CD_FLAG_CAN_SEE | CD_FLAG_WHIP_SWEEP_CLEAR,
        }
    }

    #[test]
    fn selects_shield_breaker_slam_against_close_shielding_player() {
        let boss_id = 9101;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 100);
        inp.dist = 3.1;
        inp.shield_up_ticks = 18;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_OVERHEAD_SLAM,
            "Expected shield-breaking Overhead Tectonic Slam against close shielding player, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn selects_molten_snag_whip_against_distant_healing_player() {
        let boss_id = 9102;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 200);
        inp.dist = 8.6;
        inp.is_using_item = true; // Eating golden apple / drinking potion / drawing bow
        inp.radial_vel = 0.09;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_MOLTEN_SNAG,
            "Expected Molten Snag linear whip against distant item-using player, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn selects_anti_pillar_response_against_elevated_player() {
        let boss_id = 9103;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 300);
        inp.dist = 4.2;
        inp.dy = 3.4; // Player pillared >= 2.8 blocks upward

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_ANTI_PILLAR,
            "Expected Anti-Pillar counter-measure when dy >= 2.8, got {:?}",
            dec
        );
        assert_eq!(dec.subvariant, 0, "With whip ready and LOS, should yank player off pillar");
        remove_boss_ai(boss_id);
    }

    #[test]
    fn stale_move_negation_prevents_back_to_back_attack_spam() {
        let boss_id = 9104;
        remove_boss_ai(boss_id);

        // Neutral mid-close duel where Overhead Slam and Wide Cleave are both viable
        let mut inp = base_input(boss_id, 400);
        inp.dist = 3.3;
        inp.strafe_vel = 0.08;

        let first = evaluate_boss_tactic(inp);
        assert!(
            matches!(first.action_id, ACTION_OVERHEAD_SLAM | ACTION_WIDE_CLEAVE),
            "First melee decision should be a cleaver attack, got {:?}",
            first
        );

        inp.world_tick = 430;
        let second = evaluate_boss_tactic(inp);
        assert_ne!(
            first.action_id, second.action_id,
            "65% stale-move negation must prevent spamming {:?} twice in a row",
            first.action_id
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn high_dodge_rate_extends_heavy_sword_anticipation_by_25_percent() {
        let boss_id = 9105;
        remove_boss_ai(boss_id);

        for t in 0..4 {
            record_boss_swing_outcome(boss_id, 500 + t * 10, false, true);
        }

        let mut inp = base_input(boss_id, 560);
        inp.dist = 3.2;
        inp.strafe_vel = 0.16;

        let dec = evaluate_boss_tactic(inp);
        assert!(
            matches!(dec.action_id, ACTION_OVERHEAD_SLAM | ACTION_WIDE_CLEAVE),
            "Expected heavy sword action, got {:?}",
            dec
        );
        assert_eq!(
            dec.anticipation_scale_pct, 125,
            "High dodge rate must trigger +25% feint/delayed anticipation (125%)"
        );

        let unpacked = TacticalDecision::unpack(dec.pack());
        assert_eq!(unpacked, dec);
        remove_boss_ai(boss_id);
    }

    #[test]
    fn tunnel_obstruction_triggers_whip_thrust_or_los_reposition() {
        let boss_id = 9106;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 600);
        inp.dist = 6.5;
        inp.tunnel_blocked = true;

        let with_whip = evaluate_boss_tactic(inp);
        assert_eq!(with_whip.action_id, ACTION_TUNNEL_RESPONSE);
        assert_eq!(with_whip.subvariant, 0);

        inp.world_tick = 610;
        inp.cooldown_mask = CD_READY_CLEAVER; // Whip on cooldown & obstructed
        let without_whip = evaluate_boss_tactic(inp);
        assert_eq!(without_whip.action_id, ACTION_TUNNEL_RESPONSE);
        assert_eq!(without_whip.subvariant, 1);
        remove_boss_ai(boss_id);
    }

    #[test]
    fn anchor_edge_flag_vetoes_pursuit_and_holds_guard() {
        let boss_id = 9107;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 700);
        inp.dist = 14.5;
        inp.cooldown_mask = CD_FLAG_CAN_SEE | CD_FLAG_ANCHOR_EDGE;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_HOLD_GUARD,
            "Anchor-tethered Watchman at arena edge must hold guard instead of pursuing infinitely, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn exhausted_flag_suppresses_core_nova() {
        let boss_id = 9108;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 800);
        inp.dist = 5.2;
        inp.boss_hp_ratio = 0.18;
        inp.cooldown_mask = CD_READY_NOVA | CD_FLAG_CAN_SEE | CD_FLAG_EXHAUSTED;

        let dec = evaluate_boss_tactic(inp);
        assert_ne!(
            dec.action_id, ACTION_CORE_NOVA,
            "Exhausted Watchman at <= 22% HP must not fire rage Core Nova, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn no_jump_leap_triggered_on_moderate_ledge_elevation() {
        let boss_id = 9109;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 900);
        inp.dist = 6.8;
        inp.dy = 2.1; // Colossus walks up 1.6m blocks with STEP_HEIGHT instead of leaping
        inp.cooldown_mask = CD_READY_CLEAVER | CD_FLAG_CAN_SEE;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_PURSUE,
            "Colossus must walk steadily toward elevated target, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn below_three_blocks_locks_all_whip_attacks() {
        let boss_id = 9114;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 920);
        inp.dist = 2.6;
        inp.radial_vel = 0.12;
        inp.is_using_item = true;
        inp.cooldown_mask = CD_READY_WHIP | CD_READY_CLEAVER | CD_READY_SHOVE | CD_FLAG_CAN_SEE | CD_FLAG_WHIP_SWEEP_CLEAR;

        let dec = evaluate_boss_tactic(inp);
        assert!(
            !matches!(dec.action_id, ACTION_MOLTEN_SNAG | ACTION_LOW_ARC_LASH),
            "Below 3.0m range all whip attacks must be locked, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn low_whip_sweep_requires_clear_arc_raycast_and_3_to_6_5_range() {
        let boss_id = 9115;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 930);
        inp.dist = 5.4; // Outside cleaver 5.1m reach, inside 3.0..=6.5m low_whip_sweep
        inp.strafe_vel = 0.22;
        inp.cooldown_mask = CD_READY_WHIP | CD_FLAG_CAN_SEE; // Sweep wall obstructed!
        let blocked = evaluate_boss_tactic(inp);
        assert_ne!(blocked.action_id, ACTION_LOW_ARC_LASH, "Wall-obstructed arc must veto low_whip_sweep");

        inp.world_tick = 940;
        inp.cooldown_mask = CD_READY_WHIP | CD_FLAG_CAN_SEE | CD_FLAG_WHIP_SWEEP_CLEAR;
        let clear = evaluate_boss_tactic(inp);
        assert_eq!(clear.action_id, ACTION_LOW_ARC_LASH, "Clear 3.0..=6.5m arc must trigger low_whip_sweep");
        remove_boss_ai(boss_id);
    }

    #[test]
    fn airborne_low_gravity_jump_does_not_trigger_leap_launch() {
        let boss_id = 9113;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 950);
        inp.dist = 6.2;
        inp.dy = 1.6;
        inp.cooldown_mask = CD_READY_WHIP | CD_FLAG_CAN_SEE | CD_FLAG_PLAYER_AIRBORNE;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_MOLTEN_SNAG,
            "Mid-air player jump in 0.18g must trigger whip snag rather than leap/teleport, got {:?}",
            dec
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn selects_sniff_track_when_player_hides_behind_monolith_out_of_los() {
        let boss_id = 9110;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 1000);
        inp.dist = 7.2;
        // Player ducked behind an arena pillar (CD_FLAG_CAN_SEE omitted, CD_READY_SNIFF set)
        inp.cooldown_mask = CD_READY_SNIFF | CD_READY_WHIP;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_SNIFF_TRACK,
            "Expected Warden-style Sniff Track when player breaks line of sight behind cover, got {:?}",
            dec
        );
        assert_eq!(dec.subvariant, 0);

        // Once Sniff completes and sets CD_FLAG_SNIFF_REVEALED, boss immediately launches Whip at hidden spot!
        inp.world_tick = 1040;
        inp.cooldown_mask = CD_READY_WHIP | CD_FLAG_SNIFF_REVEALED;
        let followup = evaluate_boss_tactic(inp);
        assert_eq!(
            followup.action_id, ACTION_MOLTEN_SNAG,
            "After Sniff reveals hidden player, boss must whip-snag, got {:?}",
            followup
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn airborne_018g_target_triggers_anti_air_whip_snag() {
        let boss_id = 9111;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 1100);
        inp.dist = 5.2;
        inp.dy = 1.1;
        inp.cooldown_mask = CD_READY_WHIP | CD_READY_CLEAVER | CD_FLAG_CAN_SEE | CD_FLAG_PLAYER_AIRBORNE | CD_FLAG_HABITUAL_JUMPER;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(dec.action_id, ACTION_MOLTEN_SNAG, "Airborne 0.18g target in 4.5..11.0m must trigger anti-air whip snag, got {:?}", dec);
        assert_eq!(dec.subvariant, 2, "Anti-air snag should tag subvariant 2");
        remove_boss_ai(boss_id);
    }

    #[test]
    fn hit_confirm_blocked_or_hearth_flanked_continues_forward_pursuit() {
        let boss_id = 9112;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 1200);
        inp.dist = 3.0;
        inp.cooldown_mask = CD_FLAG_POST_PAUSE | CD_FLAG_CAN_SEE | CD_FLAG_LAST_BLOCKED | CD_FLAG_HEARTH_FLANKED;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(dec.action_id, ACTION_PURSUE, "Blocked/flanked state must never retreat or strafe away; must pursue forward, got {:?}", dec);
        remove_boss_ai(boss_id);
    }

    #[test]
    fn firestorm_vortex_triggers_in_4_to_10_range_when_ready() {
        let boss_id = 9116;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 1300);
        inp.dist = 6.8;
        inp.boss_hp_ratio = 0.48;
        inp.cooldown_mask = CD_READY_WHIP | CD_READY_FIRESTORM | CD_FLAG_CAN_SEE | CD_FLAG_WHIP_SWEEP_CLEAR;

        let dec = evaluate_boss_tactic(inp);
        assert_eq!(
            dec.action_id, ACTION_FIRESTORM_VORTEX,
            "Mid-range 4.0..=10.0m with Firestorm Vortex ready must select ACTION_FIRESTORM_VORTEX, got {:?}",
            dec
        );

        // Outside 4.0..=10.0m (too close) must never trigger Firestorm Vortex
        inp.world_tick = 1310;
        inp.dist = 2.8;
        let close = evaluate_boss_tactic(inp);
        assert_ne!(
            close.action_id, ACTION_FIRESTORM_VORTEX,
            "Below 4.0m Firestorm Vortex must NOT trigger"
        );
        remove_boss_ai(boss_id);
    }

    #[test]
    fn awakening_locks_is_phase2_permanently() {
        let boss_id = 9117;
        remove_boss_ai(boss_id);

        let mut inp = base_input(boss_id, 1400);
        inp.boss_hp_ratio = 0.49;
        inp.cooldown_mask = CD_FLAG_CAN_SEE | CD_FLAG_AWAKENING_READY;
        let dec = evaluate_boss_tactic(inp);
        assert_eq!(dec.action_id, ACTION_SECRET_FIRE_AWAKENING);
        assert!(dec.is_phase2, "Awakening must set is_phase2 = true");

        // Even after awakening ready flag clears or HP query changes, is_phase2 stays locked true
        inp.world_tick = 1410;
        inp.cooldown_mask = CD_FLAG_CAN_SEE | CD_READY_CLEAVER;
        let next = evaluate_boss_tactic(inp);
        assert!(next.is_phase2, "is_phase2 must stay permanently locked after Awakening");
        remove_boss_ai(boss_id);
    }
}
