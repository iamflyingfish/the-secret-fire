use crate::commands::ModCommand;
use crate::state::{bond_tier, get_bond_score, BondTier, FireKey};
use crate::{push_horror_whisper_cue, push_sound, push_whisper_cmd, RGB_COSMIC_AMBER, RGB_COSMIC_GOLD, RGB_STAR_IVORY};

pub const LANTERN_MAX_CHARGE: i32 = 100;
pub const LANTERN_REMOTE_COMMUNION_COST: i32 = 15;
pub const LANTERN_KILL_RESTORE: i32 = 3;
pub const LANTERN_TRUTH_GLOW_RADIUS: f64 = 9.0;
pub const LANTERN_TRUTH_PUSH_RADIUS: f64 = 4.0;
pub const SHIELD_MIN_CHARGE: i32 = 15;
pub const SHIELD_HOLD_COST_PER_SECOND: i32 = 3;
pub const SHIELD_MELEE_BLOCK_COST: i32 = 2;
pub const SHIELD_EXPLOSION_BLOCK_COST: i32 = 5;
pub const SHIELD_PARRY_WINDOW_TICKS: i64 = 7;
pub const SHIELD_PARRY_CHARGE_GAIN: i32 = 5;
pub const SHIELD_PARRY_RADIUS: f64 = 4.0;
pub const SHIELD_DISCHARGE_RADIUS: f64 = 3.5;
pub const SHIELD_DISCHARGE_MIN_HITS: i32 = 3;
pub const SHIELD_DOME_RADIUS: f64 = 1.65;
pub const SHIELD_REPULSION_RADIUS: f64 = 1.85;
pub const SHIELD_ACTIVATION_BLAST_RADIUS: f64 = 2.8;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ShieldTierConfig {
    pub radius: f64,
    pub hold_cost_per_sec: i32,
    pub reflect_projectiles: bool,
    pub regen_aura: bool,
}

/// Resolves tiered Ak Siper evolution parameters from player's persistent bond_score.
pub fn shield_tier_for_bond(bond_score: i32) -> ShieldTierConfig {
    if bond_score >= 70 {
        ShieldTierConfig {
            radius: 2.10,
            hold_cost_per_sec: 2,
            reflect_projectiles: true,
            regen_aura: true,
        }
    } else if bond_score >= 30 {
        ShieldTierConfig {
            radius: 1.85,
            hold_cost_per_sec: 2,
            reflect_projectiles: true,
            regen_aura: false,
        }
    } else {
        ShieldTierConfig {
            radius: 1.65,
            hold_cost_per_sec: 3,
            reflect_projectiles: false,
            regen_aura: false,
        }
    }
}

/// Returns the lantern ember charge drained when Ak Siper blocks an incoming attack.
pub fn shield_block_charge_cost(is_explosion: bool) -> i32 {
    if is_explosion {
        SHIELD_EXPLOSION_BLOCK_COST
    } else {
        SHIELD_MELEE_BLOCK_COST
    }
}

/// Emits the spark stream, charge fill, soundscape, advancement, and reply when filling Seyyar Fener at an awakened Secret Fire.
pub fn build_fill_lantern_commands(
    fire_key: FireKey,
    player_uuid: &str,
    player_x: f64,
    player_y: f64,
    player_z: f64,
    from_communion: bool,
    reply_text: String,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let fx = fire_key.x as f64 + 0.5;
    let fy = fire_key.y as f64 + 0.55;
    let fz = fire_key.z as f64 + 0.5;
    let hand_y = player_y + 1.05;

    let steps = 14usize;
    for i in 0..=steps {
        let t = i as f64 / steps as f64;
        let arc_y = (t * std::f64::consts::PI).sin() * 0.42;
        let px = fx + (player_x - fx) * t;
        let py = fy + (hand_y - fy) * t + arc_y;
        let pz = fz + (player_z - fz) * t;
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.34,
            x: px,
            y: py,
            z: pz,
            vx: 0.0,
            vy: 0.025,
            vz: 0.0,
        });
        if i % 2 == 0 {
            cmds.push(ModCommand::SpawnDustTransition {
                from_rgb: RGB_COSMIC_GOLD,
                to_rgb: RGB_COSMIC_AMBER,
                scale: 0.28,
                x: px,
                y: py + 0.06,
                z: pz,
                vx: 0.0,
                vy: 0.015,
                vz: 0.0,
            });
        }
    }

    cmds.push(ModCommand::FillLantern {
        player_uuid: player_uuid.to_string(),
        charge: LANTERN_MAX_CHARGE,
    });
    cmds.push(ModCommand::GrantAdvancement {
        player_uuid: player_uuid.to_string(),
        advancement: "awaken_lantern".to_string(),
    });
    push_sound(
        &mut cmds,
        "secretfire:cosmic_hum",
        fx,
        fy,
        fz,
        0.72,
        1.05,
    );
    push_sound(
        &mut cmds,
        "secretfire:ember_whisper",
        player_x,
        hand_y,
        player_z,
        0.65,
        1.12,
    );
    push_horror_whisper_cue(&mut cmds, fx, fire_key.y as f64, fz, 1);

    if from_communion {
        cmds.push(ModCommand::CommunionReply {
            player_uuid: player_uuid.to_string(),
            display_text: reply_text,
            close_screen: false,
        });
    } else if !reply_text.is_empty() {
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            reply_text,
            player_x,
            player_y,
            player_z,
            10,
            52,
            18,
        );
    }

    cmds
}

/// Evaluates passive & held Seyyar Fener mechanics:
/// 1) Every 40 ticks (when held): consumes 1 charge and emits Truth Aura (9-block reveal + Slowness I, 4-block weak dark push).
/// 2) Below Y=40 (when carried & charged): emits a short golden spark trail toward concealed ore veins within 12 blocks.
pub fn handle_lantern_held_tick(
    player_uuid: &str,
    charge: i32,
    px: f64,
    py: f64,
    pz: f64,
    world_time: i64,
    held_in_hand: bool,
    consume_charge_now: bool,
    has_ore_vein: bool,
    ore_x: f64,
    ore_y: f64,
    ore_z: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    if charge <= 0 {
        return cmds;
    }

    if held_in_hand && consume_charge_now {
        cmds.push(ModCommand::AdjustLanternCharge {
            player_uuid: player_uuid.to_string(),
            delta: -1,
        });
        cmds.push(ModCommand::TruthAuraPulse {
            player_uuid: player_uuid.to_string(),
            x: px,
            y: py,
            z: pz,
            glow_radius: LANTERN_TRUTH_GLOW_RADIUS,
            push_radius: LANTERN_TRUTH_PUSH_RADIUS,
        });
    }

    if has_ore_vein {
        let origin_y = py + 1.1;
        let dx = ore_x - px;
        let dy = ore_y - origin_y;
        let dz = ore_z - pz;
        let dist = (dx * dx + dy * dy + dz * dz).sqrt().max(0.001);
        let nx = dx / dist;
        let ny = dy / dist;
        let nz = dz / dist;
        let trail_len = dist.min(3.6);
        let count = 6;

        for i in 1..=count {
            let frac = (i as f64 / count as f64) * trail_len;
            cmds.push(ModCommand::SpawnDustTransition {
                from_rgb: if i <= 2 { RGB_STAR_IVORY } else { RGB_COSMIC_GOLD },
                to_rgb: RGB_COSMIC_AMBER,
                scale: 0.24,
                x: px + nx * frac,
                y: origin_y + ny * frac,
                z: pz + nz * frac,
                vx: nx * 0.04,
                vy: ny * 0.04,
                vz: nz * 0.04,
            });
        }
        if world_time % 70 == 0 {
            push_sound(
                &mut cmds,
                "secretfire:ember_whisper",
                px,
                origin_y,
                pz,
                0.28,
                1.18,
            );
        }
    }

    cmds
}

/// Restores +3 charge (up to 100) when killing a hostile creature while carrying Seyyar Fener.
pub fn handle_lantern_kill(
    player_uuid: &str,
    current_charge: i32,
    px: f64,
    py: f64,
    pz: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let clamped = current_charge.clamp(0, LANTERN_MAX_CHARGE);
    if clamped >= LANTERN_MAX_CHARGE {
        return cmds;
    }
    let next = (clamped + LANTERN_KILL_RESTORE).min(LANTERN_MAX_CHARGE);
    let delta = next - clamped;
    if delta <= 0 {
        return cmds;
    }

    cmds.push(ModCommand::AdjustLanternCharge {
        player_uuid: player_uuid.to_string(),
        delta,
    });
    for i in 0..4 {
        let angle = (i as f64) * std::f64::consts::FRAC_PI_2;
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.28,
            x: px + angle.cos() * 0.45,
            y: py + 1.05,
            z: pz + angle.sin() * 0.45,
            vx: 0.0,
            vy: 0.04,
            vz: 0.0,
        });
    }
    push_sound(
        &mut cmds,
        "secretfire:ember_whisper",
        px,
        py + 1.0,
        pz,
        0.38,
        1.16,
    );
    cmds
}

/// Opens a remote Communion session via Seyyar Fener when holding at least 15% charge.
pub fn handle_lantern_remote_communion(
    dim_hash: i64,
    player_uuid: &str,
    player_name: &str,
    charge: i32,
    px: f64,
    py: f64,
    pz: f64,
    _world_time: i64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let nick = if player_name.trim().is_empty() {
        "Yolcu"
    } else {
        player_name.trim()
    };
    let bond_score = get_bond_score(player_uuid);

    if bond_score <= -15 {
        push_sound(
            &mut cmds,
            "minecraft:entity.warden.heartbeat",
            px,
            py + 1.0,
            pz,
            0.78,
            0.70,
        );
        push_sound(
            &mut cmds,
            "secretfire:dead_earth_seismic",
            px,
            py + 1.0,
            pz,
            0.45,
            0.74,
        );
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            format!("⟦secretfire.lantern.t001¦{nick}⟧"),
            px,
            py + 1.0,
            pz,
            10,
            58,
            20,
        );
        return cmds;
    }

    if charge < LANTERN_REMOTE_COMMUNION_COST {
        push_sound(
            &mut cmds,
            "secretfire:ember_whisper",
            px,
            py + 1.0,
            pz,
            0.44,
            0.68,
        );
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            format!("⟦secretfire.lantern.t002¦{LANTERN_REMOTE_COMMUNION_COST}⟧"),
            px,
            py + 1.0,
            pz,
            10,
            52,
            18,
        );
        return cmds;
    }

    let remote_key = FireKey {
        dim_hash,
        x: px.floor() as i32,
        y: py.floor() as i32,
        z: pz.floor() as i32,
    };

    cmds.push(ModCommand::AdjustLanternCharge {
        player_uuid: player_uuid.to_string(),
        delta: -LANTERN_REMOTE_COMMUNION_COST,
    });
    cmds.push(ModCommand::BeginTrance {
        player_uuid: player_uuid.to_string(),
        duration_ticks: -1,
    });
    push_sound(
        &mut cmds,
        "minecraft:entity.warden.heartbeat",
        px,
        py + 1.1,
        pz,
        0.72,
        0.76,
    );
    push_sound(
        &mut cmds,
        "secretfire:cosmic_hum",
        px,
        py + 1.1,
        pz,
        0.62,
        0.92,
    );

    let greeting = match bond_tier(bond_score) {
        BondTier::EmberBearer => format!("⟦secretfire.lantern.t003¦{nick}⟧"),
        BondTier::Companion => "⟦secretfire.lantern.t004⟧".to_string(),
        _ => format!("⟦secretfire.lantern.t005¦{nick}⟧"),
    };

    cmds.push(ModCommand::OpenCommunion {
        player_uuid: player_uuid.to_string(),
        x: remote_key.x,
        y: remote_key.y,
        z: remote_key.z,
        display_text: greeting,
        bond_score,
        remote: true,
    });
    cmds
}

/// Sanctuary anchor tick for a placed Seyyar Fener block: grants Regeneration I to positive-bond players within 6 blocks.
pub fn handle_sanctuary_anchor_tick(
    player_uuid: &str,
    bond_score: i32,
    _lx: f64,
    _ly: f64,
    _lz: f64,
    _world_time: i64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    if bond_score > 0 && !player_uuid.is_empty() {
        cmds.push(ModCommand::ApplySanctuaryGrace {
            player_uuid: player_uuid.to_string(),
            duration_ticks: 60,
        });
    }
    cmds
}

/// Emits soundscape and luminous ring burst when Seyyar Fener activates the Ak Siper dome.
pub fn handle_shield_activate(
    player_uuid: &str,
    current_charge: i32,
    px: f64,
    py: f64,
    pz: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let cy = py + 1.05;
    if current_charge < SHIELD_MIN_CHARGE {
        push_sound(
            &mut cmds,
            "secretfire:ember_whisper",
            px,
            cy,
            pz,
            0.45,
            0.68,
        );
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            format!("⟦secretfire.lantern.t006¦{SHIELD_MIN_CHARGE}⟧"),
            px,
            cy,
            pz,
            8,
            46,
            16,
        );
        return cmds;
    }

    push_sound(&mut cmds, "minecraft:entity.generic.explode", px, cy, pz, 0.72, 0.55);
    push_sound(&mut cmds, "secretfire:cosmic_hum", px, cy, pz, 0.80, 1.02);

    let ring_count = 16usize;
    for i in 0..ring_count {
        let theta = (i as f64 / ring_count as f64) * std::f64::consts::TAU;
        let cos_t = theta.cos();
        let sin_t = theta.sin();
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.34,
            x: px + cos_t * 0.65,
            y: py + 1.0,
            z: pz + sin_t * 0.65,
            vx: cos_t * 0.28,
            vy: 0.03,
            vz: sin_t * 0.28,
        });
    }
    cmds
}

/// Emits subtle crystal resonance (shifting pitch upward below 15% charge) and dome sparks while Ak Siper stays active.
pub fn handle_shield_tick(
    px: f64,
    py: f64,
    pz: f64,
    world_time: i64,
    current_charge: i32,
    dome_radius: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let cy = py + 1.05;
    let r = if dome_radius > 0.5 { dome_radius } else { SHIELD_DOME_RADIUS };

    if current_charge < 15 {
        if world_time % 14 == 0 {
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, cy, pz, 0.62, 0.88);
            push_sound(&mut cmds, "secretfire:ember_whisper", px, cy, pz, 0.45, 1.24);
        }
    } else if world_time % 24 == 0 {
        push_sound(&mut cmds, "secretfire:cosmic_hum", px, cy, pz, 0.36, 0.78);
    }

    if world_time % 3 == 0 {
        let phase = (world_time as f64) * 0.26;
        let cos_p = phase.cos();
        let sin_p = phase.sin();
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.22,
            x: px + cos_p * (r * 0.88),
            y: cy + (phase * 0.5).sin() * 0.75,
            z: pz + sin_p * (r * 0.88),
            vx: -sin_p * 0.025,
            vy: 0.028,
            vz: cos_p * 0.025,
        });
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: 0xFFD54F,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.18,
            x: px + sin_p * 0.24,
            y: py + 0.35,
            z: pz + cos_p * 0.24,
            vx: 0.0,
            vy: 0.11,
            vz: 0.0,
        });
    }
    cmds
}

/// Emits brilliant white shockwave and crystal burst feedback on a timed Parry ("Şafak Parlaması").
pub fn handle_shield_parry(
    ix: f64,
    iy: f64,
    iz: f64,
    px: f64,
    py: f64,
    pz: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let cy = py + 1.05;
    push_sound(&mut cmds, "secretfire:boss_whip", ix, iy, iz, 0.85, 1.18);
    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, cy, pz, 0.90, 0.84);
    push_sound(&mut cmds, "minecraft:entity.generic.explode", px, cy, pz, 0.72, 1.35);

    let ring_count = 20usize;
    for i in 0..ring_count {
        let theta = (i as f64 / ring_count as f64) * std::f64::consts::TAU;
        let cos_t = theta.cos();
        let sin_t = theta.sin();
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_STAR_IVORY,
            scale: 0.42,
            x: px + cos_t * 0.55,
            y: cy,
            z: pz + sin_t * 0.55,
            vx: cos_t * 0.48,
            vy: 0.04,
            vz: sin_t * 0.48,
        });
    }
    cmds
}

/// Emits a horizontal golden fire wave when releasing Ak Siper with 3+ absorbed hits.
pub fn handle_shield_discharge(px: f64, py: f64, pz: f64) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let cy = py + 0.95;
    push_sound(&mut cmds, "secretfire:boss_whip", px, cy, pz, 0.95, 0.92);
    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", px, cy, pz, 0.85, 0.78);
    push_sound(&mut cmds, "secretfire:cosmic_hum", px, cy, pz, 0.75, 1.08);

    let wave_count = 24usize;
    for i in 0..wave_count {
        let theta = (i as f64 / wave_count as f64) * std::f64::consts::TAU;
        let cos_t = theta.cos();
        let sin_t = theta.sin();
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.40,
            x: px + cos_t * 0.70,
            y: cy,
            z: pz + sin_t * 0.70,
            vx: cos_t * 0.42,
            vy: 0.02,
            vz: sin_t * 0.42,
        });
    }
    cmds
}

/// Emits basalt/ember impact feedback and outward light sparks where a projectile hits Ak Siper.
pub fn handle_shield_deflect(
    ix: f64,
    iy: f64,
    iz: f64,
    nx: f64,
    ny: f64,
    nz: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    push_sound(&mut cmds, "secretfire:boss_whip", ix, iy, iz, 0.70, 1.24);
    push_sound(&mut cmds, "minecraft:block.basalt.break", ix, iy, iz, 0.48, 0.58);

    for i in 0..8usize {
        let angle = (i as f64 / 8.0) * std::f64::consts::TAU;
        let ox = angle.cos() * 0.22;
        let oz = angle.sin() * 0.22;
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: if i % 2 == 0 { 0.42 } else { 0.28 },
            x: ix + ox * 0.4,
            y: iy,
            z: iz + oz * 0.4,
            vx: nx * 0.22 + ox * 0.45,
            vy: ny * 0.16 + 0.08,
            vz: nz * 0.22 + oz * 0.45,
        });
    }
    cmds
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::set_bond_score;

    #[test]
    fn fill_lantern_emits_spark_stream_fill_advancement_and_reply() {
        let _state_guard = crate::state::test_state_lock();
        let cmds = build_fill_lantern_commands(
            FireKey { dim_hash: 1, x: 10, y: 64, z: -4 },
            "player-lantern-1",
            12.0,
            64.0,
            -4.0,
            true,
            "Seyyar Fener doldu.".to_string(),
        );
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::FillLantern { charge: 100, .. })));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::GrantAdvancement { advancement, .. } if advancement == "awaken_lantern")));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::SpawnDustTransition { .. })));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::CommunionReply { close_screen: false, .. })));
    }

    #[test]
    fn held_tick_consumes_charge_and_emits_truth_aura_and_ore_trail() {
        let _state_guard = crate::state::test_state_lock();
        let cmds = handle_lantern_held_tick(
            "player-lantern-2",
            55,
            5.0,
            20.0,
            5.0,
            80,
            true,
            true,
            true,
            11.0,
            18.0,
            5.0,
        );
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::AdjustLanternCharge { delta: -1, .. })));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::TruthAuraPulse { glow_radius, push_radius, .. } if (*glow_radius - 9.0).abs() < 0.01 && (*push_radius - 4.0).abs() < 0.01)));
        let dust_count = cmds.iter().filter(|c| matches!(c, ModCommand::SpawnDustTransition { .. })).count();
        assert_eq!(dust_count, 6);
    }

    #[test]
    fn kill_restores_up_to_three_charge_capped_at_hundred() {
        let _state_guard = crate::state::test_state_lock();
        let partial = handle_lantern_kill("player-kill-1", 40, 0.0, 64.0, 0.0);
        assert!(partial.iter().any(|c| matches!(c, ModCommand::AdjustLanternCharge { delta: 3, .. })));

        let near_cap = handle_lantern_kill("player-kill-1", 99, 0.0, 64.0, 0.0);
        assert!(near_cap.iter().any(|c| matches!(c, ModCommand::AdjustLanternCharge { delta: 1, .. })));

        let full = handle_lantern_kill("player-kill-1", 100, 0.0, 64.0, 0.0);
        assert!(full.is_empty());
    }

    #[test]
    fn remote_communion_requires_fifteen_charge_and_spends_it() {
        let _state_guard = crate::state::test_state_lock();
        let uuid = "player-remote-comm";
        set_bond_score(uuid, 10);

        let low = handle_lantern_remote_communion(1, uuid, "Ayla", 14, 0.0, 64.0, 0.0, 1000);
        assert!(!low.iter().any(|c| matches!(c, ModCommand::OpenCommunion { .. })));
        assert!(low.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { .. })));

        let ok = handle_lantern_remote_communion(1, uuid, "Ayla", 50, 10.0, 64.0, -5.0, 1000);
        assert!(ok.iter().any(|c| matches!(c, ModCommand::AdjustLanternCharge { delta: -15, .. })));
        assert!(ok.iter().any(|c| matches!(c, ModCommand::OpenCommunion { remote: true, .. })));
        assert!(ok.iter().any(|c| matches!(c, ModCommand::BeginTrance { duration_ticks: -1, .. })));
    }

    #[test]
    fn sanctuary_anchor_only_grants_regen_for_positive_bond() {
        let _state_guard = crate::state::test_state_lock();
        let pos_cmds = handle_sanctuary_anchor_tick("player-sanc-pos", 12, 1.0, 64.0, 1.0, 40);
        assert!(pos_cmds.iter().any(|c| matches!(c, ModCommand::ApplySanctuaryGrace { duration_ticks: 60, .. })));

        let neg_cmds = handle_sanctuary_anchor_tick("player-sanc-neg", 0, 1.0, 64.0, 1.0, 40);
        assert!(!neg_cmds.iter().any(|c| matches!(c, ModCommand::ApplySanctuaryGrace { .. })));
    }

    #[test]
    fn shield_activate_requires_min_charge_and_emits_bass_and_cosmic_hum() {
        let _state_guard = crate::state::test_state_lock();
        let low = handle_shield_activate("player-shield-1", 10, 0.0, 64.0, 0.0);
        assert!(low.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { .. })));
        assert!(!low.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "secretfire:cosmic_hum")));

        let ok = handle_shield_activate("player-shield-1", 15, 0.0, 64.0, 0.0);
        assert!(ok.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "minecraft:entity.generic.explode")));
        assert!(ok.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "secretfire:cosmic_hum")));
        assert!(ok.iter().filter(|c| matches!(c, ModCommand::SpawnDustTransition { .. })).count() >= 12);
    }

    #[test]
    fn shield_deflect_emits_boss_whip_and_basalt_impact_feedback() {
        let _state_guard = crate::state::test_state_lock();
        let cmds = handle_shield_deflect(3.8, 65.0, 0.0, 1.0, 0.1, 0.0);
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "secretfire:boss_whip")));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, pitch, .. } if sound == "minecraft:block.basalt.break" && (*pitch - 0.58).abs() < 1e-4)));
        assert_eq!(cmds.iter().filter(|c| matches!(c, ModCommand::SpawnDustTransition { .. })).count(), 8);
    }

    #[test]
    fn shield_repulsion_radius_and_block_costs_match_spec() {
        let _state_guard = crate::state::test_state_lock();
        assert!((SHIELD_REPULSION_RADIUS - 1.85).abs() < 1e-6);
        assert_eq!(shield_block_charge_cost(false), 2);
        assert_eq!(shield_block_charge_cost(true), 5);
    }

    #[test]
    fn shield_bond_tiers_scale_radius_cost_reflection_and_regen() {
        let _state_guard = crate::state::test_state_lock();
        let stranger = shield_tier_for_bond(15);
        assert!((stranger.radius - 1.65).abs() < 1e-6);
        assert_eq!(stranger.hold_cost_per_sec, 3);
        assert!(!stranger.reflect_projectiles);
        assert!(!stranger.regen_aura);

        let companion = shield_tier_for_bond(45);
        assert!((companion.radius - 1.85).abs() < 1e-6);
        assert_eq!(companion.hold_cost_per_sec, 2);
        assert!(companion.reflect_projectiles);
        assert!(!companion.regen_aura);

        let bearer = shield_tier_for_bond(85);
        assert!((bearer.radius - 2.10).abs() < 1e-6);
        assert_eq!(bearer.hold_cost_per_sec, 2);
        assert!(bearer.reflect_projectiles);
        assert!(bearer.regen_aura);
    }

    #[test]
    fn shield_parry_discharge_and_low_charge_tension_sounds_emit_expected_commands() {
        let _state_guard = crate::state::test_state_lock();
        let low_tick = handle_shield_tick(0.0, 64.0, 0.0, 14, 10, 1.85);
        assert!(low_tick.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "minecraft:entity.warden.heartbeat")));
        assert!(low_tick.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, pitch, .. } if sound == "secretfire:ember_whisper" && *pitch > 1.1)));

        let high_tick = handle_shield_tick(0.0, 64.0, 0.0, 24, 80, 1.85);
        assert!(high_tick.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, pitch, .. } if sound == "secretfire:cosmic_hum" && *pitch < 0.9)));

        let parry = handle_shield_parry(1.5, 65.0, 0.0, 0.0, 64.0, 0.0);
        assert_eq!(parry.iter().filter(|c| matches!(c, ModCommand::SpawnDustTransition { .. })).count(), 20);
        assert!(parry.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "minecraft:entity.generic.explode")));

        let discharge = handle_shield_discharge(0.0, 64.0, 0.0);
        assert_eq!(discharge.iter().filter(|c| matches!(c, ModCommand::SpawnDustTransition { .. })).count(), 24);
        assert!(discharge.iter().any(|c| matches!(c, ModCommand::PlaySound { sound, .. } if sound == "secretfire:boss_whip")));
    }
}
