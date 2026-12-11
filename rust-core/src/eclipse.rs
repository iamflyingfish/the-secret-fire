use std::sync::{Mutex, OnceLock};

use serde::Serialize;

use crate::commands::ModCommand;
use crate::state::{
    adjust_bond_score, get_bond_score, get_rekindled_count, is_silence_eclipse_cleared,
    lock_or_recover, set_silence_eclipse_cleared,
};
use crate::{push_sound, push_whisper_cmd};

pub const ECLIPSE_REQUIRED_ALTARS: usize = 3;
pub const ECLIPSE_REQUIRED_BOND: i32 = 30;
pub const ECLIPSE_APPROACH_TICKS: u32 = 300; // 15s smooth cooling dusk transition
pub const ECLIPSE_FEED_TARGET: u8 = 3;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SilenceEclipsePhase {
    Dormant,
    ApproachingCold,
    ActiveSilence,
    Rekindled,
}

impl SilenceEclipsePhase {
    pub fn as_str(self) -> &'static str {
        match self {
            SilenceEclipsePhase::Dormant => "Dormant",
            SilenceEclipsePhase::ApproachingCold => "ApproachingCold",
            SilenceEclipsePhase::ActiveSilence => "ActiveSilence",
            SilenceEclipsePhase::Rekindled => "Rekindled",
        }
    }
}

#[derive(Debug, Clone)]
pub struct EclipseRuntime {
    pub phase: SilenceEclipsePhase,
    pub silence_intensity: f32,
    pub phase_ticks: u32,
    pub last_tick_world_time: i64,
    pub intro_whisper_sent: bool,
    pub zenith_whisper_sent: bool,
    pub fuel_feeds: u8,
}

impl Default for EclipseRuntime {
    fn default() -> Self {
        Self {
            phase: SilenceEclipsePhase::Dormant,
            silence_intensity: 0.0,
            phase_ticks: 0,
            last_tick_world_time: -1,
            intro_whisper_sent: false,
            zenith_whisper_sent: false,
            fuel_feeds: 0,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct EclipseStateSnapshot {
    pub phase: &'static str,
    pub silence_intensity: f32,
    pub active: bool,
    pub cleared: bool,
    pub awakened_altars: usize,
    pub required_altars: usize,
    pub phase_ticks: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct EclipseTickOutcome {
    pub state: EclipseStateSnapshot,
    pub commands: Vec<ModCommand>,
}

static ECLIPSE_RUNTIME: OnceLock<Mutex<EclipseRuntime>> = OnceLock::new();

pub fn eclipse_runtime() -> &'static Mutex<EclipseRuntime> {
    ECLIPSE_RUNTIME.get_or_init(|| Mutex::new(EclipseRuntime::default()))
}

pub fn reset_runtime() {
    *lock_or_recover(eclipse_runtime()) = EclipseRuntime::default();
}

pub fn current_phase() -> SilenceEclipsePhase {
    if is_silence_eclipse_cleared() {
        return SilenceEclipsePhase::Rekindled;
    }
    lock_or_recover(eclipse_runtime()).phase
}

pub fn is_eclipse_confrontation_ready() -> bool {
    matches!(
        current_phase(),
        SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
    )
}

pub fn get_eclipse_snapshot() -> EclipseStateSnapshot {
    let awakened = get_rekindled_count();
    let cleared = is_silence_eclipse_cleared();
    let rt = lock_or_recover(eclipse_runtime());
    let phase = if cleared {
        SilenceEclipsePhase::Rekindled
    } else {
        rt.phase
    };
    let intensity = if cleared { 0.0 } else { rt.silence_intensity };
    EclipseStateSnapshot {
        phase: phase.as_str(),
        silence_intensity: intensity,
        active: matches!(
            phase,
            SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
        ),
        cleared,
        awakened_altars: awakened,
        required_altars: ECLIPSE_REQUIRED_ALTARS,
        phase_ticks: rt.phase_ticks,
    }
}

/// Advances the calm, atmospheric Great Eclipse state machine (Option B: no combat siege).
/// Once >= 3 ancient Fracture Altars are rekindled and max online bond >= 30, the sky chills smoothly
/// into ApproachingCold and then ActiveSilence until the player communes with the Secret Fire.
pub fn tick_silence_eclipse(
    world_time: i64,
    player_uuid: &str,
    max_bond_online: i32,
    px: f64,
    py: f64,
    pz: f64,
) -> EclipseTickOutcome {
    let awakened = get_rekindled_count();
    let effective_bond = max_bond_online.max(get_bond_score(player_uuid));
    let mut cmds = Vec::new();

    if is_silence_eclipse_cleared() {
        let mut rt = lock_or_recover(eclipse_runtime());
        rt.phase = SilenceEclipsePhase::Rekindled;
        rt.silence_intensity = (rt.silence_intensity - 0.025).max(0.0);
        let snap = EclipseStateSnapshot {
            phase: rt.phase.as_str(),
            silence_intensity: rt.silence_intensity,
            active: false,
            cleared: true,
            awakened_altars: awakened,
            required_altars: ECLIPSE_REQUIRED_ALTARS,
            phase_ticks: rt.phase_ticks,
        };
        return EclipseTickOutcome {
            state: snap,
            commands: cmds,
        };
    }

    let mut rt = lock_or_recover(eclipse_runtime());
    // Same-tick calls are skipped. A clock that went backwards (`/time set`) is a fresh tick:
    // a `<=` check here froze the eclipse until the world clock caught up again.
    if rt.last_tick_world_time >= 0 && world_time == rt.last_tick_world_time {
        let snap = EclipseStateSnapshot {
            phase: rt.phase.as_str(),
            silence_intensity: rt.silence_intensity,
            active: matches!(
                rt.phase,
                SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
            ),
            cleared: false,
            awakened_altars: awakened,
            required_altars: ECLIPSE_REQUIRED_ALTARS,
            phase_ticks: rt.phase_ticks,
        };
        return EclipseTickOutcome {
            state: snap,
            commands: cmds,
        };
    }
    rt.last_tick_world_time = world_time;

    match rt.phase {
        SilenceEclipsePhase::Dormant => {
            if awakened >= ECLIPSE_REQUIRED_ALTARS && effective_bond >= ECLIPSE_REQUIRED_BOND {
                rt.phase = SilenceEclipsePhase::ApproachingCold;
                rt.phase_ticks = 0;
                rt.silence_intensity = 0.04;
                if !rt.intro_whisper_sent && !player_uuid.trim().is_empty() {
                    rt.intro_whisper_sent = true;
                    push_sound(&mut cmds, "secretfire:cosmic_hum", px, py + 1.0, pz, 0.72, 0.82);
                    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, py + 1.0, pz, 0.78, 0.74);
                    push_whisper_cmd(
                        &mut cmds,
                        player_uuid,
                        "⟦secretfire.eclipse.t001⟧".to_string(),
                        px,
                        py,
                        pz,
                        14,
                        96,
                        24,
                    );
                }
            }
        }
        SilenceEclipsePhase::ApproachingCold => {
            rt.phase_ticks = rt.phase_ticks.saturating_add(1);
            let frac = (rt.phase_ticks as f32 / ECLIPSE_APPROACH_TICKS as f32).clamp(0.0, 1.0);
            rt.silence_intensity = 0.04 + frac * 0.44;
            if rt.phase_ticks >= ECLIPSE_APPROACH_TICKS {
                rt.phase = SilenceEclipsePhase::ActiveSilence;
                rt.phase_ticks = 0;
                if !rt.zenith_whisper_sent && !player_uuid.trim().is_empty() {
                    rt.zenith_whisper_sent = true;
                    push_sound(&mut cmds, "secretfire:dead_earth_seismic", px, py + 2.0, pz, 0.62, 0.86);
                    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, py + 1.0, pz, 0.86, 0.70);
                    push_whisper_cmd(
                        &mut cmds,
                        player_uuid,
                        "⟦secretfire.eclipse.t002⟧".to_string(),
                        px,
                        py,
                        pz,
                        14,
                        104,
                        26,
                    );
                }
            }
        }
        SilenceEclipsePhase::ActiveSilence => {
            rt.phase_ticks = rt.phase_ticks.saturating_add(1);
            let target = 0.90;
            rt.silence_intensity = (rt.silence_intensity + 0.012).min(target);
        }
        SilenceEclipsePhase::Rekindled => {
            rt.silence_intensity = (rt.silence_intensity - 0.025).max(0.0);
        }
    }

    let snap = EclipseStateSnapshot {
        phase: rt.phase.as_str(),
        silence_intensity: rt.silence_intensity,
        active: matches!(
            rt.phase,
            SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
        ),
        cleared: false,
        awakened_altars: awakened,
        required_altars: ECLIPSE_REQUIRED_ALTARS,
        phase_ticks: rt.phase_ticks,
    };
    EclipseTickOutcome {
        state: snap,
        commands: cmds,
    }
}

/// Resolves the Great Eclipse calmly when the player confronts Darkness / Silence at a lit hearth
/// during Communion (Option B narrative resolution). Returns extra world audio/grace commands.
pub fn resolve_silence_eclipse(
    player_uuid: &str,
    fx: f64,
    fy: f64,
    fz: f64,
) -> Option<Vec<ModCommand>> {
    if is_silence_eclipse_cleared() {
        return None;
    }
    let mut rt = lock_or_recover(eclipse_runtime());
    if !matches!(
        rt.phase,
        SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
    ) {
        return None;
    }

    rt.phase = SilenceEclipsePhase::Rekindled;
    rt.silence_intensity = 0.0;
    rt.phase_ticks = 0;
    rt.fuel_feeds = ECLIPSE_FEED_TARGET;
    set_silence_eclipse_cleared(true);

    if !player_uuid.trim().is_empty() {
        adjust_bond_score(player_uuid, 20);
    }

    let mut cmds = Vec::new();
    push_sound(&mut cmds, "secretfire:dead_earth_seismic", fx, fy + 2.0, fz, 0.72, 0.92);
    push_sound(&mut cmds, "secretfire:boss_whip", fx, fy + 1.0, fz, 0.78, 0.96);
    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.94, 0.80);
    Some(cmds)
}

/// Feeds the weakening hearth flame with fuel/resources during Büyük Soğuk eclipse;
/// after ECLIPSE_FEED_TARGET offerings, the eclipse breaks cleanly while the fire remains lit.
pub fn feed_eclipse_flame(
    player_uuid: &str,
    fx: f64,
    fy: f64,
    fz: f64,
) -> Option<Vec<ModCommand>> {
    if is_silence_eclipse_cleared() {
        return None;
    }
    let next_feeds = {
        let mut rt = lock_or_recover(eclipse_runtime());
        if !matches!(
            rt.phase,
            SilenceEclipsePhase::ApproachingCold | SilenceEclipsePhase::ActiveSilence
        ) {
            return None;
        }
        rt.fuel_feeds = rt.fuel_feeds.saturating_add(1);
        rt.fuel_feeds
    };

    if next_feeds >= ECLIPSE_FEED_TARGET {
        let mut cmds = resolve_silence_eclipse(player_uuid, fx, fy, fz)?;
        if !player_uuid.trim().is_empty() {
            push_whisper_cmd(
                &mut cmds,
                player_uuid,
                "⟦secretfire.eclipse.t003⟧".to_string(),
                fx,
                fy,
                fz,
                12,
                84,
                22,
            );
        }
        return Some(cmds);
    }

    let mut cmds = Vec::new();
    push_sound(&mut cmds, "secretfire:boss_whip", fx, fy + 0.6, fz, 0.72, 1.02);
    if !player_uuid.trim().is_empty() {
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            format!("⟦secretfire.eclipse.t004¦{next_feeds}¦{ECLIPSE_FEED_TARGET}⟧"),
            fx,
            fy,
            fz,
            8,
            56,
            18,
        );
    }
    Some(cmds)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn feeding_fuel_during_eclipse_disperses_cold_without_combat() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = crate::state::test_memory_lock();
        crate::state::clear_memory_registries();
        reset_runtime();
        // Load the language table now: parsing it mid-test widens the window for unlocked tests to touch the eclipse.
        let _ = crate::test_l10n::tr("⟦secretfire.eclipse.t001⟧");
        {
            let mut rt = lock_or_recover(eclipse_runtime());
            rt.phase = SilenceEclipsePhase::ActiveSilence;
            rt.silence_intensity = 0.8;
        }
        let uuid = "eclipse-feeder-uuid";
        let c1 = feed_eclipse_flame(uuid, 0.0, 64.0, 0.0).expect("feed 1 active");
        assert!(!is_silence_eclipse_cleared());
        assert!(c1.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { display_text, .. } if crate::test_l10n::tr(&display_text).contains("1/3"))));

        let _ = feed_eclipse_flame(uuid, 0.0, 64.0, 0.0).expect("feed 2 active");
        assert!(!is_silence_eclipse_cleared());

        let c3 = feed_eclipse_flame(uuid, 0.0, 64.0, 0.0).expect("feed 3 disperses");
        assert!(is_silence_eclipse_cleared());
        assert!(c3.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { display_text, .. } if crate::test_l10n::tr(&display_text).contains("geri çekildi"))));

        reset_runtime();
        crate::state::clear_memory_registries();
    }
}
