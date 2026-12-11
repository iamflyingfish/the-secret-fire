pub mod altar;
pub mod boss_ai;
pub mod catalyst;
pub mod commands;
pub mod dialogue;
pub mod eclipse;
pub mod lantern;
pub mod magnetic_field;
pub mod spatial_grid;
pub mod state;
pub mod tablets;
pub mod thermal_field;
pub mod voxel_swarm;
pub mod world;
pub mod worldgen;

use std::cell::RefCell;
use std::f64::consts::{PI, TAU};

use jni::objects::{JClass, JDoubleArray, JFloatArray, JIntArray, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring, JNI_TRUE};
use jni::JNIEnv;

use catalyst::Catalyst;
use commands::ModCommand;
use dialogue::{
    evaluate_communion_query, select_contextual_opening_greeting, CommunionContext, OpeningContext,
    TargetHint,
};
use state::{
    adjust_bond_score, bond_tier, get_bond_score, get_cosmic_vow, get_star_iron_forged,
    grace_registry, has_seen_opening_meteor, is_tyrant_defeated, load_memory_file,
    lock_or_recover, record_star_iron_forged, registry, save_memory_file, set_bond_score,
    set_cosmic_vow, set_tyrant_defeated, try_claim_first_codex, try_claim_first_vision,
    try_claim_opening_meteor, BondTier, EmberPhase, EmberState, FireKey,
};

pub(crate) const TICKS_PER_DAY: i64 = 24000;
// Ateşin İmtihanı is the Eldur finale boss fight: generous time limit and arena leash.
pub(crate) const TRIAL_DURATION_TICKS: u32 = 10 * 60 * 20; // 10 minutes
const TRIAL_MAX_DISTANCE: f64 = 40.0;
// Java refreshes the trial enemy count every 10 ticks; wait past that before judging victory
// so a stale "0" from before Eldur spawned can never end the trial early.
const TRIAL_MIN_TICKS_BEFORE_VICTORY: u32 = 40;
const COMMUNION_MAX_DISTANCE: f64 = 10.0;
pub(crate) const GRACE_DURATION_TICKS: i32 = 10 * 60 * 20; // 10 minutes (12,000 ticks)

// Crisp star-white & warm-gold palette (no pastel mid-air confetti blobs)
const RGB_STAR_IVORY: i32 = 0xFFFDF5;
const RGB_WHITE_STAR: i32 = 0xFFFFFF;
const RGB_WARM_GOLD: i32 = 0xFFF4D8;
const SPARK_SCALE: f32 = 0.28;

// Pure luminous white-gold & warm amber cosmic dust palette (no dark/black tones)
const RGB_COSMIC_GOLD: i32 = 0xFFE082;
const RGB_COSMIC_AMBER: i32 = 0xFFB300;

fn push_bond_advancement_if_ready(cmds: &mut Vec<ModCommand>, player_uuid: &str, bond_score: i32) {
    if !player_uuid.is_empty() && bond_score >= 70 {
        cmds.push(ModCommand::GrantAdvancement {
            player_uuid: player_uuid.to_string(),
            advancement: "ember_bearer".to_string(),
        });
    }
}

fn emit_awakening_progress(cmds: &mut Vec<ModCommand>, player_uuid: &str, bond_score: i32) {
    if player_uuid.is_empty() {
        return;
    }
    cmds.push(ModCommand::GrantAdvancement {
        player_uuid: player_uuid.to_string(),
        advancement: "root".to_string(),
    });
    if try_claim_first_codex(player_uuid) {
        cmds.push(ModCommand::GiveCodex {
            player_uuid: player_uuid.to_string(),
        });
    }
    push_bond_advancement_if_ready(cmds, player_uuid, bond_score);
}
const RGB_COSMIC_DEEP_AMBER: i32 = 0xFF8F00;

// Wrath trial palette (deep crimson glow orb & ember orange sparks)
const RGB_WRATH_BLOOD: i32 = 0x8B0000;
const RGB_WRATH_EMBER: i32 = 0xFF4500;

const AWAKENING_POOL_SIZE: usize = 4;

fn format_whisper_beat(beat: u8, player_name: &str, seed: u64) -> Option<String> {
    let nick = player_name.trim();
    if nick.is_empty() || !(1..=3).contains(&beat) {
        return None;
    }
    let idx = ((seed as usize) + (beat as usize - 1)) % AWAKENING_POOL_SIZE;
    let text = match idx {
        0 => format!("⟦secretfire.fire.t042¦{nick}⟧"),
        1 => "⟦secretfire.fire.t044⟧".to_string(),
        2 => "⟦secretfire.fire.t043⟧".to_string(),
        _ => format!("⟦secretfire.fire.t045¦{nick}⟧"),
    };
    Some(text)
}

/// Converts a Minecraft XZ delta (-Z = north, +X = east) into a Turkish 8-wind horizon word.
pub fn direction_horizon_turkish(dx: f64, dz: f64) -> &'static str {
    let angle = dx.atan2(-dz).to_degrees().rem_euclid(360.0);
    let sector = ((angle + 22.5) / 45.0).floor() as usize % 8;
    match sector {
        0 => "kuzey",
        1 => "⟦secretfire.fire.t165⟧",
        2 => "⟦secretfire.fire.t166⟧",
        3 => "⟦secretfire.fire.t167⟧",
        4 => "⟦secretfire.fire.t168⟧",
        5 => "⟦secretfire.fire.t169⟧",
        6 => "⟦secretfire.fire.t170⟧",
        _ => "⟦secretfire.fire.t171⟧",
    }
}

/// Converts a Minecraft XZ delta (-Z = north, +X = east) into a Turkish 8-wind compass phrase.
pub fn direction_turkish(dx: f64, dz: f64) -> &'static str {
    let angle = dx.atan2(-dz).to_degrees().rem_euclid(360.0);
    let sector = ((angle + 22.5) / 45.0).floor() as usize % 8;
    match sector {
        0 => "kuzeyde",
        1 => "⟦secretfire.fire.t172⟧",
        2 => "⟦secretfire.fire.t173⟧",
        3 => "⟦secretfire.fire.t174⟧",
        4 => "⟦secretfire.fire.t175⟧",
        5 => "⟦secretfire.fire.t176⟧",
        6 => "⟦secretfire.fire.t177⟧",
        _ => "⟦secretfire.fire.t178⟧",
    }
}

pub(crate) fn push_sound(cmds: &mut Vec<ModCommand>, sound: &str, fx: f64, fy: f64, fz: f64, volume: f32, pitch: f32) {
    cmds.push(ModCommand::PlaySound {
        sound: sound.to_string(),
        x: fx,
        y: fy,
        z: fz,
        volume,
        pitch,
    });
}

/// Non-positional chest-thumping Warden heartbeat during trance & divination.
fn push_heartbeat(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, volume: f32, pitch: f32) {
    push_sound(cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.35, fz, volume, pitch);
}

/// Deep cosmic abyssal drone layer.
fn push_deep_drone(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64) {
    push_sound(cmds, "secretfire:cosmic_hum", fx, fy + 0.45, fz, 0.62, 0.85);
}

/// Layered tension & whisper cues synced to each whisper beat and divination.
pub(crate) fn push_horror_whisper_cue(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, beat: u8) {
    match beat {
        1 => {
            push_deep_drone(cmds, fx, fy, fz);
            push_heartbeat(cmds, fx, fy, fz, 0.85, 0.72);
            push_sound(cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.72, 0.82);
        }
        2 => {
            push_heartbeat(cmds, fx, fy, fz, 0.98, 0.78);
            push_sound(cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.78, 0.90);
            push_sound(cmds, "minecraft:ambient.cave", fx, fy + 0.5, fz, 0.55, 0.62);
        }
        3 => {
            push_heartbeat(cmds, fx, fy, fz, 1.12, 0.84);
            push_sound(cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.85, 0.96);
            push_sound(cmds, "secretfire:boss_whip", fx, fy + 0.6, fz, 0.52, 0.72);
        }
        _ => {
            // Divination prophecy opening cue
            push_deep_drone(cmds, fx, fy, fz);
            push_heartbeat(cmds, fx, fy, fz, 0.90, 0.76);
            push_sound(cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.74, 0.86);
            push_sound(cmds, "minecraft:ambient.cave", fx, fy + 0.5, fz, 0.52, 0.60);
        }
    }
}

/// Subtle, restrained fire texture for combat trial or subtle background crackle (audio-policy compliant).
pub(crate) fn push_roaring_fire_sounds(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, intense: bool) {
    push_sound(
        cmds,
        "secretfire:boss_whip",
        fx,
        fy + 0.45,
        fz,
        if intense { 0.62 } else { 0.34 },
        if intense { 0.82 } else { 0.68 },
    );
    if intense {
        push_sound(cmds, "secretfire:dead_earth_seismic", fx, fy + 0.5, fz, 0.58, 0.82);
    }
}

/// Signals a transient fire burst cue without spawning mid-air confetti particles.
pub(crate) fn emit_fire_burst(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, intensity: f32, rays: usize) {
    let clamped_rays = rays.clamp(4, 6);
    cmds.push(ModCommand::FireBurst {
        x: fx,
        y: fy + 0.25,
        z: fz,
        intensity,
        count: clamped_rays as i32,
    });
}

pub(crate) fn begin_cosmic_effects(cmds: &mut Vec<ModCommand>, ember: &mut EmberState, key: FireKey) {
    ember.cosmic_active = true;
    cmds.push(ModCommand::CosmicGravityField {
        x: key.x,
        y: key.y,
        z: key.z,
        active: true,
    });
}

pub(crate) fn push_whisper_cmd(
    cmds: &mut Vec<ModCommand>,
    player_uuid: &str,
    text: String,
    fx: f64,
    fy: f64,
    fz: f64,
    fade_in: i32,
    stay: i32,
    fade_out: i32,
) {
    cmds.push(ModCommand::CinematicWhisper {
        player_uuid: player_uuid.to_string(),
        title: String::new(),
        subtitle: String::new(),
        display_text: text,
        x: fx,
        y: fy + 0.5,
        z: fz,
        fade_in,
        stay,
        fade_out,
    });
}

pub(crate) fn emit_guidance_beam(
    cmds: &mut Vec<ModCommand>,
    fx: f64,
    fy: f64,
    fz: f64,
    dir: [f64; 3],
    elapsed_frac: f64,
) {
    let beam_len = 15.0;
    let head = 0.25 + 0.75 * elapsed_frac.min(1.0);
    let points = 10;
    for i in 1..=points {
        let s = (i as f64 / points as f64) * head;
        let arc_y = (s * PI).sin() * 1.35;
        let px = fx + dir[0] * beam_len * s;
        let py = fy + 0.75 + dir[1] * beam_len * s + arc_y;
        let pz = fz + dir[2] * beam_len * s;

        let (from_rgb, to_rgb) = if i % 3 == 0 {
            (RGB_WARM_GOLD, RGB_STAR_IVORY)
        } else {
            (RGB_WHITE_STAR, RGB_WARM_GOLD)
        };

        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb,
            to_rgb,
            scale: SPARK_SCALE,
            x: px,
            y: py,
            z: pz,
            vx: dir[0] * 0.14,
            vy: dir[1] * 0.08 + 0.02,
            vz: dir[2] * 0.14,
        });
    }
}

pub(crate) fn emit_cosmic_golden_dust(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, angle: f64, elapsed: u32) {
    if elapsed > 0 && elapsed % 3 != 0 {
        return;
    }
    let palette = [RGB_COSMIC_GOLD, RGB_COSMIC_AMBER, RGB_COSMIC_DEEP_AMBER, RGB_STAR_IVORY];
    for arm in 0..2 {
        let theta = angle * 0.45 + (arm as f64) * PI + (elapsed as f64) * 0.04;
        let radius = 1.15 + 1.45 * ((elapsed as f64 * 0.09 + arm as f64 * 1.7).sin() * 0.5 + 0.5);
        let px = fx + theta.cos() * radius;
        let py = fy + 0.35 + ((elapsed as f64 * 0.07 + arm as f64 * 2.1).cos() * 0.5 + 0.5) * 1.65;
        let pz = fz + theta.sin() * radius;
        let color = palette[((elapsed as usize / 3) + arm) % palette.len()];

        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: color,
            to_rgb: RGB_COSMIC_GOLD,
            scale: SPARK_SCALE,
            x: px,
            y: py,
            z: pz,
            vx: -theta.sin() * 0.025,
            vy: 0.018 + (arm as f64) * 0.008,
            vz: theta.cos() * 0.025,
        });
    }
}

pub(crate) fn emit_wrath_flames(cmds: &mut Vec<ModCommand>, fx: f64, fy: f64, fz: f64, angle: f64, elapsed: u32) {
    let t = elapsed as f64;
    for arm in 0..2 {
        let arm_angle = angle * 1.35 + (arm as f64) * PI;
        for step in 0..2 {
            let h_frac = step as f64;
            let twist = arm_angle - h_frac * 1.4;
            let radius = 0.14 + 0.22 * (1.0 - h_frac * 0.35);
            let px = fx + twist.cos() * radius;
            let py = fy + 0.16 + h_frac * 0.95 + (t * 0.14).sin() * 0.05;
            let pz = fz + twist.sin() * radius;

            let (from_rgb, to_rgb) = if (arm + step) % 2 == 0 {
                (RGB_WRATH_BLOOD, RGB_WRATH_EMBER)
            } else {
                (RGB_WRATH_EMBER, RGB_WRATH_BLOOD)
            };

            cmds.push(ModCommand::SpawnDustTransition {
                from_rgb,
                to_rgb,
                scale: SPARK_SCALE,
                x: px,
                y: py,
                z: pz,
                vx: -twist.sin() * 0.07,
                vy: 0.07 + h_frac * 0.04,
                vz: twist.cos() * 0.07,
            });
        }
    }
}

/// Pure-Rust handler for an item thrown into Soul Fire.
pub fn handle_item_thrown(
    key: FireKey,
    entity_id: i32,
    item_id: &str,
    player_uuid: &str,
    player_name: &str,
    world_time: i64,
    _is_stormy: bool,
    redstone_noise: bool,
    nearby_mobs: i32,
    has_target: bool,
    target_dx: f64,
    target_dy: f64,
    target_dz: f64,
    player_x: f64,
    player_z: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let catalyst = Catalyst::from_item_id(item_id);
    if catalyst == Catalyst::Unknown {
        return cmds;
    }

    let current_day = world_time.div_euclid(TICKS_PER_DAY);
    let mut map = lock_or_recover(registry());
    let ember = map.entry(key).or_insert_with(EmberState::default);

    if ember.phase == EmberPhase::ExtinguishedForNight && current_day >= ember.extinguished_until_day {
        ember.phase = EmberPhase::Dormant;
        ember.resonance = 0.0;
    }

    if ember.phase == EmberPhase::ExtinguishedForNight || ember.phase == EmberPhase::WrathTrial {
        return cmds;
    }

    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;
    let nick = if player_name.trim().is_empty() {
        "Yolcu"
    } else {
        player_name.trim()
    };

    match catalyst {
        Catalyst::Coal => {
            if redstone_noise || nearby_mobs > 4 {
                ember.resonance = (ember.resonance + 0.15).min(1.0);
                cmds.push(ModCommand::ConsumeItem { entity_id });
                cmds.push(ModCommand::SpawnDustTransition {
                    from_rgb: RGB_STAR_IVORY,
                    to_rgb: RGB_WARM_GOLD,
                    scale: SPARK_SCALE,
                    x: fx,
                    y: fy + 0.25,
                    z: fz,
                    vx: 0.0,
                    vy: 0.20,
                    vz: 0.0,
                });
                return cmds;
            }

            ember.phase = EmberPhase::CommunionActive;
            ember.resonance = (ember.resonance + 0.35).min(1.0);
            ember.spiral_ticks_remaining = 0;
            ember.sequence_elapsed_ticks = 0;
            ember.whisper_target_uuid = player_uuid.to_string();
            ember.communion_player_uuid = player_uuid.to_string();
            ember.last_whisper_tick = world_time;
            ember.whisper_seed = if ember.whisper_seed == 0 && world_time != 0 {
                (key.x.unsigned_abs() as u64)
                    .wrapping_mul(31)
                    .wrapping_add(key.z.unsigned_abs() as u64)
                    .wrapping_add(world_time.unsigned_abs() / 20)
                    % (AWAKENING_POOL_SIZE as u64)
            } else {
                (ember.whisper_seed + 1) % (AWAKENING_POOL_SIZE as u64)
            };

            cmds.push(ModCommand::ConsumeItem { entity_id });
            push_horror_whisper_cue(&mut cmds, fx, fy, fz, 1);
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.15, 6);
            begin_cosmic_effects(&mut cmds, ember, key);

            let current_bond = get_bond_score(player_uuid);
            if current_bond <= -15 {
                ember.phase = EmberPhase::Awakened;
                ember.communion_player_uuid.clear();
                push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.85, 0.70);
                push_sound(&mut cmds, "secretfire:dead_earth_seismic", fx, fy + 0.5, fz, 0.48, 0.75);
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    format!(
                        "⟦secretfire.fire.t179¦{nick}⟧"
                    ),
                    fx,
                    fy,
                    fz,
                    12,
                    65,
                    22,
                );
            } else {
                ember.reset_repetition();
                let updated_bond = adjust_bond_score(player_uuid, 5);
                emit_awakening_progress(&mut cmds, player_uuid, updated_bond);
                if try_claim_first_vision(player_uuid) {
                    cmds.push(ModCommand::StartCosmicVision {
                        player_uuid: player_uuid.to_string(),
                        x: key.x,
                        y: key.y,
                        z: key.z,
                        existing_vow: get_cosmic_vow(player_uuid),
                        bond_score: updated_bond,
                        open_communion_after: true,
                        remote: false,
                    });
                }
                let greeting = match bond_tier(updated_bond) {
                    BondTier::EmberBearer => {
                        format!("⟦secretfire.fire.t180¦{nick}⟧")
                    }
                    BondTier::Companion => {
                        "⟦secretfire.fire.t181⟧".to_string()
                    }
                    _ => {
                        let idx = (ember.whisper_seed as usize) % AWAKENING_POOL_SIZE;
                        ember.record_dialogue_id(&format!("open_stranger_{}", idx + 1));
                        format_whisper_beat(1, player_name, ember.whisper_seed)
                            .unwrap_or_else(|| format!("⟦secretfire.fire.t042¦{nick}⟧"))
                    }
                };
                cmds.push(ModCommand::BeginTrance {
                    player_uuid: player_uuid.to_string(),
                    duration_ticks: -1,
                });
                cmds.push(ModCommand::OpenCommunion {
                    player_uuid: player_uuid.to_string(),
                    x: key.x,
                    y: key.y,
                    z: key.z,
                    display_text: greeting,
                    bond_score: updated_bond,
                    remote: false,
                });
            }
        }
        Catalyst::GoldIngot => {
            cmds.push(ModCommand::ConsumeItem { entity_id });
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.20, 6);
            push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.75, 1.05);
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.70, 1.08);

            if get_bond_score(player_uuid) <= -15 {
                set_bond_score(player_uuid, 0);
                if ember.phase == EmberPhase::Dormant {
                    ember.phase = EmberPhase::Awakened;
                }
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    format!(
                        "⟦secretfire.fire.t182¦{nick}⟧"
                    ),
                    fx,
                    fy,
                    fz,
                    14,
                    65,
                    22,
                );
            } else {
                let updated_bond = adjust_bond_score(player_uuid, 10);
                push_bond_advancement_if_ready(&mut cmds, player_uuid, updated_bond);
                if ember.phase == EmberPhase::Dormant {
                    ember.phase = EmberPhase::Awakened;
                }
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    "⟦secretfire.fire.t183⟧".to_string(),
                    fx,
                    fy,
                    fz,
                    12,
                    55,
                    20,
                );
            }
        }
        Catalyst::AmethystShard | Catalyst::EnderPearl | Catalyst::LapisLazuli => {
            cmds.push(ModCommand::ConsumeItem { entity_id });
            push_horror_whisper_cue(&mut cmds, fx, fy, fz, 4);
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.10, 5);

            if catalyst == Catalyst::AmethystShard && get_bond_score(player_uuid) <= -15 {
                set_bond_score(player_uuid, 0);
                if ember.phase == EmberPhase::Dormant {
                    ember.phase = EmberPhase::Awakened;
                }
                push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.78, 1.12);
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    format!(
                        "⟦secretfire.fire.t184¦{nick}⟧"
                    ),
                    fx,
                    fy,
                    fz,
                    14,
                    65,
                    22,
                );
                return cmds;
            }

            if matches!(catalyst, Catalyst::AmethystShard | Catalyst::EnderPearl) {
                let updated_bond = adjust_bond_score(player_uuid, 10);
                push_bond_advancement_if_ready(&mut cmds, player_uuid, updated_bond);
            }

            if has_target {
                let dist = (target_dx * target_dx + target_dy * target_dy + target_dz * target_dz)
                    .sqrt()
                    .max(1.0);
                let dir = [target_dx / dist, target_dy / dist, target_dz / dist];
                let steps = (target_dx * target_dx + target_dz * target_dz).sqrt().round() as i64;
                let dir_word = direction_horizon_turkish(target_dx, target_dz);
                let target_phrase = match catalyst {
                    Catalyst::EnderPearl => "⟦secretfire.fire.t047⟧",
                    Catalyst::LapisLazuli => "⟦secretfire.fire.t046⟧",
                    _ => "⟦secretfire.fire.t048⟧",
                };
                let depth_hint = if target_dy <= -18.0 {
                    "⟦secretfire.fire.t185⟧"
                } else if target_dy >= 18.0 {
                    "⟦secretfire.fire.t186⟧"
                } else {
                    ""
                };

                ember.phase = EmberPhase::Awakened;
                ember.guidance_dir = Some(dir);
                ember.guidance_ticks_remaining = 80;

                let prophecy = if steps < 40 {
                    format!("⟦secretfire.fire.t187¦{dir_word}¦{steps}¦{target_phrase}¦{depth_hint}⟧")
                } else if steps <= 150 {
                    format!("⟦secretfire.fire.t188¦{dir_word}¦{steps}¦{target_phrase}¦{depth_hint}⟧")
                } else {
                    format!("⟦secretfire.fire.t189¦{dir_word}¦{steps}¦{target_phrase}¦{depth_hint}⟧")
                };

                cmds.push(ModCommand::BeginTrance {
                    player_uuid: player_uuid.to_string(),
                    duration_ticks: 96,
                });
                begin_cosmic_effects(&mut cmds, ember, key);
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    prophecy,
                    fx,
                    fy,
                    fz,
                    14,
                    58,
                    22,
                );
                emit_guidance_beam(&mut cmds, fx, fy, fz, dir, 0.2);
            } else {
                ember.guidance_dir = None;
                ember.guidance_ticks_remaining = 0;
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    "⟦secretfire.fire.t190⟧".to_string(),
                    fx,
                    fy,
                    fz,
                    14,
                    44,
                    18,
                );
            }
        }
        Catalyst::WrathOffering => {
            // A tainted offering angers the fire but no longer starts Ateşin İmtihanı,
            // which is reserved for the Eldur finale.
            adjust_bond_score(player_uuid, -20);
            ember.resonance = 0.0;
            ember.spiral_ticks_remaining = 0;
            ember.guidance_ticks_remaining = 0;

            cmds.push(ModCommand::ConsumeItem { entity_id });

            let kdx = player_x - fx;
            let kdz = player_z - fz;
            let kdist = (kdx * kdx + kdz * kdz).sqrt().max(0.01);
            let kvx = (kdx / kdist) * 1.15;
            let kvz = (kdz / kdist) * 1.15;

            if !player_uuid.is_empty() {
                cmds.push(ModCommand::KnockbackPlayer {
                    player_uuid: player_uuid.to_string(),
                    vx: kvx,
                    vy: 0.48,
                    vz: kvz,
                });
                cmds.push(ModCommand::BeginTrance {
                    player_uuid: player_uuid.to_string(),
                    duration_ticks: 55,
                });
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    format!("⟦secretfire.fire.t191¦{nick}⟧"),
                    fx,
                    fy,
                    fz,
                    10,
                    42,
                    18,
                );
            }

            push_sound(&mut cmds, "minecraft:entity.lightning_bolt.thunder", fx, fy + 0.5, fz, 1.0, 0.72);
            push_roaring_fire_sounds(&mut cmds, fx, fy, fz, true);
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.30, 6);
        }
        Catalyst::RawStarIron => {
            cmds.push(ModCommand::ConsumeItem { entity_id });
            record_star_iron_forged(player_uuid, 1);
            let kdx = player_x - fx;
            let kdz = player_z - fz;
            let kdist = (kdx * kdx + kdz * kdz).sqrt().max(0.05);
            push_sound(&mut cmds, "minecraft:block.anvil.use", fx, fy + 0.5, fz, 0.72, 1.38);
            push_sound(&mut cmds, "secretfire:boss_whip", fx, fy + 0.65, fz, 0.65, 1.15);
            for i in 0..8 {
                let ang = (i as f64 / 8.0) * TAU;
                cmds.push(ModCommand::SpawnDustTransition {
                    from_rgb: RGB_STAR_IVORY,
                    to_rgb: RGB_COSMIC_AMBER,
                    scale: SPARK_SCALE,
                    x: fx,
                    y: fy + 0.6,
                    z: fz,
                    vx: ang.cos() * 0.14,
                    vy: 0.16,
                    vz: ang.sin() * 0.14,
                });
            }
            cmds.push(ModCommand::SpawnItemDrop {
                item_id: "secretfire:star_iron_ingot".to_string(),
                x: fx,
                y: fy + 0.65,
                z: fz,
                vx: (kdx / kdist) * 0.14,
                vy: 0.28,
                vz: (kdz / kdist) * 0.14,
                count: 1,
            });
        }
        Catalyst::EchoShard => {
            cmds.push(ModCommand::ConsumeItem { entity_id });
            ember.resonance = (ember.resonance + 0.30).min(1.0);
            if ember.phase == EmberPhase::Dormant {
                ember.phase = EmberPhase::Awakened;
            }
            let updated_bond = adjust_bond_score(player_uuid, 8);
            push_bond_advancement_if_ready(&mut cmds, player_uuid, updated_bond);
            push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.92, 0.70);
            push_sound(&mut cmds, "secretfire:cosmic_hum", fx, fy + 0.6, fz, 0.78, 0.84);
            for i in 0..10 {
                let ang = (i as f64 / 10.0) * TAU;
                cmds.push(ModCommand::SpawnDustTransition {
                    from_rgb: RGB_STAR_IVORY,
                    to_rgb: RGB_COSMIC_GOLD,
                    scale: SPARK_SCALE,
                    x: fx + ang.cos() * 0.25,
                    y: fy + 0.55,
                    z: fz + ang.sin() * 0.25,
                    vx: ang.cos() * 0.10,
                    vy: 0.12,
                    vz: ang.sin() * 0.10,
                });
            }
            push_whisper_cmd(
                &mut cmds,
                player_uuid,
                format!("⟦secretfire.fire.t192¦{nick}⟧"),
                fx,
                fy,
                fz,
                12,
                55,
                20,
            );
        }
        Catalyst::BlazePowder => {
            cmds.push(ModCommand::ConsumeItem { entity_id });
            ember.resonance = (ember.resonance + 0.25).min(1.0);
            if ember.phase == EmberPhase::Dormant {
                ember.phase = EmberPhase::Awakened;
            }
            let updated_bond = adjust_bond_score(player_uuid, 4);
            push_bond_advancement_if_ready(&mut cmds, player_uuid, updated_bond);
            push_sound(&mut cmds, "secretfire:boss_whip", fx, fy + 0.5, fz, 0.85, 1.02);
            for i in 0..8 {
                let ang = (i as f64 / 8.0) * TAU;
                cmds.push(ModCommand::SpawnDustTransition {
                    from_rgb: RGB_COSMIC_GOLD,
                    to_rgb: RGB_COSMIC_DEEP_AMBER,
                    scale: SPARK_SCALE,
                    x: fx,
                    y: fy + 0.45,
                    z: fz,
                    vx: ang.cos() * 0.16,
                    vy: 0.20,
                    vz: ang.sin() * 0.16,
                });
            }
            push_whisper_cmd(
                &mut cmds,
                player_uuid,
                "⟦secretfire.fire.t193⟧".to_string(),
                fx,
                fy,
                fz,
                10,
                46,
                16,
            );
        }
        _ => {}
    }

    if eclipse::is_eclipse_confrontation_ready()
        && matches!(
            catalyst,
            Catalyst::Coal
                | Catalyst::GoldIngot
                | Catalyst::AmethystShard
                | Catalyst::EchoShard
                | Catalyst::BlazePowder
                | Catalyst::RawStarIron
        )
        && cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { .. }))
    {
        if let Some(mut eclipse_cmds) = eclipse::feed_eclipse_flame(player_uuid, fx, fy, fz) {
            cmds.append(&mut eclipse_cmds);
        }
    }

    cmds
}

/// Opens a persistent Communion session when a player right-clicks an awakened Soul Fire.
pub fn handle_right_click_fire(
    key: FireKey,
    player_uuid: &str,
    player_name: &str,
    world_time: i64,
) -> Vec<ModCommand> {
    handle_right_click_fire_ctx(
        key,
        player_uuid,
        player_name,
        world_time,
        1.0,
        -1,
        false,
        false,
        is_tyrant_defeated(player_uuid),
    )
}

pub fn handle_right_click_fire_ctx(
    key: FireKey,
    player_uuid: &str,
    player_name: &str,
    world_time: i64,
    health_ratio: f32,
    lantern_charge: i32,
    is_night: bool,
    is_raining: bool,
    tyrant_defeated: bool,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let current_day = world_time.div_euclid(TICKS_PER_DAY);
    let nick = if player_name.trim().is_empty() {
        "Yolcu"
    } else {
        player_name.trim()
    };
    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;

    let mut map = lock_or_recover(registry());
    let ember = map.entry(key).or_insert_with(EmberState::default);

    if ember.phase == EmberPhase::ExtinguishedForNight && current_day >= ember.extinguished_until_day {
        ember.phase = EmberPhase::Dormant;
        ember.resonance = 0.0;
    }

    match ember.phase {
        EmberPhase::ExtinguishedForNight => {
            push_whisper_cmd(
                &mut cmds,
                player_uuid,
                "⟦secretfire.fire.t194⟧".to_string(),
                fx,
                fy,
                fz,
                10,
                40,
                16,
            );
        }
        EmberPhase::WrathTrial => {}
        EmberPhase::Dormant => {
            push_whisper_cmd(
                &mut cmds,
                player_uuid,
                "⟦secretfire.fire.t195⟧".to_string(),
                fx,
                fy,
                fz,
                10,
                40,
                16,
            );
        }
        EmberPhase::Stirring
        | EmberPhase::Awakened
        | EmberPhase::Resonant
        | EmberPhase::CommunionActive => {
            let bond_score = get_bond_score(player_uuid);
            if bond_score <= -15 {
                push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.85, 0.70);
                push_sound(&mut cmds, "secretfire:dead_earth_seismic", fx, fy + 0.5, fz, 0.48, 0.75);
                push_whisper_cmd(
                    &mut cmds,
                    player_uuid,
                    format!(
                        "⟦secretfire.fire.t179¦{nick}⟧"
                    ),
                    fx,
                    fy,
                    fz,
                    12,
                    65,
                    22,
                );
                return cmds;
            }

            if tyrant_defeated {
                set_tyrant_defeated(player_uuid, true);
            }

            ember.reset_repetition();
            ember.phase = EmberPhase::CommunionActive;
            ember.communion_player_uuid = player_uuid.to_string();
            ember.sequence_elapsed_ticks = 0;
            ember.whisper_seed = ember.whisper_seed.wrapping_add(1);

            push_bond_advancement_if_ready(&mut cmds, player_uuid, bond_score);
            push_horror_whisper_cue(&mut cmds, fx, fy, fz, 1);
            begin_cosmic_effects(&mut cmds, ember, key);

            let open_ctx = OpeningContext {
                player_uuid,
                player_name: nick,
                health_ratio,
                lantern_charge,
                is_night,
                is_raining,
                cosmic_vow: get_cosmic_vow(player_uuid),
                tyrant_defeated: tyrant_defeated || is_tyrant_defeated(player_uuid),
                bond_score,
                world_time,
            };
            let greeting = select_contextual_opening_greeting(ember, &open_ctx);

            cmds.push(ModCommand::BeginTrance {
                player_uuid: player_uuid.to_string(),
                duration_ticks: -1,
            });
            cmds.push(ModCommand::OpenCommunion {
                player_uuid: player_uuid.to_string(),
                x: key.x,
                y: key.y,
                z: key.z,
                display_text: greeting,
                bond_score,
                remote: false,
            });
        }
    }

    cmds
}

static REMOTE_COMMUNION_STATES: std::sync::OnceLock<std::sync::Mutex<std::collections::HashMap<String, EmberState>>> =
    std::sync::OnceLock::new();

fn remote_states() -> &'static std::sync::Mutex<std::collections::HashMap<String, EmberState>> {
    REMOTE_COMMUNION_STATES.get_or_init(|| std::sync::Mutex::new(std::collections::HashMap::new()))
}

/// Evaluates an interactive Communion question (preset or freeform Turkish text) and runs actions.
pub fn handle_communion_query(ctx: CommunionContext<'_>) -> Vec<ModCommand> {
    if ctx.is_remote {
        let mut rmap = lock_or_recover(remote_states());
        let ember = rmap.entry(ctx.player_uuid.to_string()).or_insert_with(|| EmberState {
            phase: EmberPhase::CommunionActive,
            communion_player_uuid: ctx.player_uuid.to_string(),
            ..EmberState::default()
        });
        ember.phase = EmberPhase::CommunionActive;
        ember.communion_player_uuid = ctx.player_uuid.to_string();
        return evaluate_communion_query(ember, &ctx);
    }

    let mut map = lock_or_recover(registry());
    let ember = map.entry(ctx.key).or_insert_with(|| EmberState {
        phase: EmberPhase::CommunionActive,
        communion_player_uuid: ctx.player_uuid.to_string(),
        ..EmberState::default()
    });
    if ember.phase == EmberPhase::ExtinguishedForNight || ember.phase == EmberPhase::WrathTrial {
        return Vec::new();
    }
    if ember.phase != EmberPhase::CommunionActive {
        ember.phase = EmberPhase::CommunionActive;
    }
    ember.communion_player_uuid = ctx.player_uuid.to_string();
    evaluate_communion_query(ember, &ctx)
}

pub fn handle_communion_close(key: FireKey, player_uuid: &str) -> Vec<ModCommand> {
    handle_communion_close_mode(key, player_uuid, false)
}

/// Closes an active Communion session (fire-bound or remote via Seyyar Fener).
pub fn handle_communion_close_mode(key: FireKey, player_uuid: &str, is_remote: bool) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;

    let mut target_uuid = player_uuid.to_string();
    if is_remote {
        lock_or_recover(remote_states()).remove(player_uuid);
    } else {
        let mut map = lock_or_recover(registry());
        if let Some(ember) = map.get_mut(&key) {
            if target_uuid.is_empty() && !ember.communion_player_uuid.is_empty() {
                target_uuid = ember.communion_player_uuid.clone();
            }
            if ember.phase == EmberPhase::CommunionActive {
                ember.phase = EmberPhase::Awakened;
            }
            ember.reset_repetition();
            ember.communion_player_uuid.clear();
            ember.spiral_ticks_remaining = 0;
            ember.cosmic_active = false;
        }
        cmds.push(ModCommand::CosmicGravityField {
            x: key.x,
            y: key.y,
            z: key.z,
            active: false,
        });
        cmds.push(ModCommand::ClearCosmicEffects {
            x: key.x,
            y: key.y,
            z: key.z,
        });
    }

    cmds.push(ModCommand::BeginTrance {
        player_uuid: target_uuid,
        duration_ticks: 0,
    });
    push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.5, fz, 0.44, 0.72);
    cmds
}

/// Pure-Rust per-tick update for an active Soul Fire.
pub fn handle_fire_tick(
    key: FireKey,
    world_time: i64,
    is_stormy: bool,
    redstone_noise: bool,
    nearby_mobs: i32,
    player_nearby: bool,
    nearest_player_uuid: &str,
    nearest_player_name: &str,
    _player_x: f64,
    _player_y: f64,
    _player_z: f64,
    trial_enemies_alive: i32,
    trial_player_dist: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let current_day = world_time.div_euclid(TICKS_PER_DAY);

    let mut map = lock_or_recover(registry());
    let Some(ember) = map.get_mut(&key) else {
        return cmds;
    };

    if ember.phase == EmberPhase::ExtinguishedForNight {
        if current_day >= ember.extinguished_until_day {
            ember.phase = EmberPhase::Dormant;
            ember.resonance = 0.0;
        } else {
            return cmds;
        }
    }

    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;

    if ember.phase == EmberPhase::WrathTrial {
        ember.trial_elapsed_ticks += 1;
        if ember.trial_ticks_remaining > 0 {
            ember.trial_ticks_remaining -= 1;
        }
        ember.spiral_angle = (ember.spiral_angle + 0.28) % (TAU as f32);

        let nick = if nearest_player_name.trim().is_empty() {
            "Yolcu"
        } else {
            nearest_player_name.trim()
        };
        let target_uuid = if !ember.trial_player_uuid.is_empty() {
            ember.trial_player_uuid.clone()
        } else {
            nearest_player_uuid.to_string()
        };

        if ember.trial_elapsed_ticks >= TRIAL_MIN_TICKS_BEFORE_VICTORY && trial_enemies_alive == 0 {
            ember.phase = EmberPhase::Awakened;
            ember.trial_ticks_remaining = 0;
            ember.spiral_ticks_remaining = 100;
            ember.sequence_elapsed_ticks = 0;

            if !target_uuid.is_empty() {
                set_tyrant_defeated(&target_uuid, true);
                let updated_bond = adjust_bond_score(&target_uuid, 25);
                push_bond_advancement_if_ready(&mut cmds, &target_uuid, updated_bond);
                lock_or_recover(grace_registry())
                    .insert(target_uuid.clone(), world_time + GRACE_DURATION_TICKS as i64);

                cmds.push(ModCommand::GrantGrace {
                    player_uuid: target_uuid.clone(),
                    duration_ticks: GRACE_DURATION_TICKS,
                });
                push_whisper_cmd(
                    &mut cmds,
                    &target_uuid,
                    format!("⟦secretfire.fire.t196¦{nick}⟧"),
                    fx,
                    fy,
                    fz,
                    16,
                    80,
                    24,
                );
                // Ateşin İmtihanı is the last step of the story: roll the closing credits.
                cmds.push(ModCommand::BeginFinale {
                    player_uuid: target_uuid.clone(),
                });
            }

            push_roaring_fire_sounds(&mut cmds, fx, fy, fz, true);
            emit_fire_burst(&mut cmds, fx, fy, fz, 1.20, 6);
            return cmds;
        }

        if trial_player_dist > TRIAL_MAX_DISTANCE || ember.trial_ticks_remaining == 0 {
            // Penalty-free by design: the fire stays lit so the player can ask for the trial again.
            ember.phase = EmberPhase::Awakened;
            ember.trial_ticks_remaining = 0;
            ember.trial_elapsed_ticks = 0;
            ember.trial_player_uuid.clear();
            ember.spiral_ticks_remaining = 0;
            ember.sequence_elapsed_ticks = 0;

            if ember.cosmic_active {
                ember.cosmic_active = false;
                cmds.push(ModCommand::CosmicGravityField {
                    x: key.x,
                    y: key.y,
                    z: key.z,
                    active: false,
                });
                cmds.push(ModCommand::ClearCosmicEffects {
                    x: key.x,
                    y: key.y,
                    z: key.z,
                });
            }
            cmds.push(ModCommand::WithdrawTrial {
                x: key.x,
                y: key.y,
                z: key.z,
            });
            if !target_uuid.is_empty() {
                // No bond penalty: leaving a boss fight is allowed. Java returns the Yarık Mührü.
                push_whisper_cmd(
                    &mut cmds,
                    &target_uuid,
                    format!("⟦secretfire.fire.t197¦{nick}⟧"),
                    fx,
                    fy,
                    fz,
                    12,
                    50,
                    22,
                );
            }
            return cmds;
        }

        emit_wrath_flames(&mut cmds, fx, fy, fz, ember.spiral_angle as f64, ember.trial_elapsed_ticks);
        cmds.push(ModCommand::CosmicGravityField {
            x: key.x,
            y: key.y,
            z: key.z,
            active: true,
        });
        if ember.trial_elapsed_ticks % 28 == 0 {
            push_heartbeat(&mut cmds, fx, fy, fz, 0.95, 0.72);
            push_roaring_fire_sounds(&mut cmds, fx, fy, fz, false);
        }
        return cmds;
    }

    if ember.phase == EmberPhase::CommunionActive {
        if nearest_player_uuid.is_empty() || trial_player_dist > COMMUNION_MAX_DISTANCE {
            let saved_uuid = if !ember.communion_player_uuid.is_empty() {
                ember.communion_player_uuid.clone()
            } else {
                nearest_player_uuid.to_string()
            };
            ember.phase = EmberPhase::Awakened;
            ember.communion_player_uuid.clear();
            ember.cosmic_active = false;
            cmds.push(ModCommand::BeginTrance {
                player_uuid: saved_uuid,
                duration_ticks: 0,
            });
            cmds.push(ModCommand::CosmicGravityField {
                x: key.x,
                y: key.y,
                z: key.z,
                active: false,
            });
            cmds.push(ModCommand::ClearCosmicEffects {
                x: key.x,
                y: key.y,
                z: key.z,
            });
            return cmds;
        }

        ember.cosmic_active = true;
        ember.sequence_elapsed_ticks = ember.sequence_elapsed_ticks.saturating_add(1);
        ember.spiral_angle = (ember.spiral_angle + 0.25) % (TAU as f32);

        if ember.guidance_ticks_remaining > 0 {
            ember.guidance_ticks_remaining -= 1;
            if let Some(dir) = ember.guidance_dir {
                let progress = 1.0 - (ember.guidance_ticks_remaining as f64 / 100.0);
                emit_guidance_beam(&mut cmds, fx, fy, fz, dir, progress);
            }
        }

        cmds.push(ModCommand::CosmicGravityField {
            x: key.x,
            y: key.y,
            z: key.z,
            active: true,
        });

        let elapsed = ember.sequence_elapsed_ticks;
        emit_cosmic_golden_dust(&mut cmds, fx, fy, fz, ember.spiral_angle as f64, elapsed);
        if elapsed % 28 == 0 {
            push_heartbeat(&mut cmds, fx, fy, fz, 0.90, 0.62);
        }
        if elapsed % 100 == 0 {
            push_deep_drone(&mut cmds, fx, fy, fz);
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.6, fz, 0.62, 0.80);
        }
        return cmds;
    }

    if ember.guidance_ticks_remaining > 0 {
        ember.guidance_ticks_remaining -= 1;
        if let Some(dir) = ember.guidance_dir {
            let progress = 1.0 - (ember.guidance_ticks_remaining as f64 / 80.0);
            emit_guidance_beam(&mut cmds, fx, fy, fz, dir, progress);
        }
    }

    let time_of_day = world_time.rem_euclid(TICKS_PER_DAY);
    let near_midnight = (16000..=20000).contains(&time_of_day);
    if !redstone_noise && nearby_mobs <= 2 && player_nearby && (near_midnight || is_stormy) {
        ember.resonance = (ember.resonance + 0.001).min(1.0);
    }

    if ember.spiral_ticks_remaining > 0 {
        ember.spiral_ticks_remaining -= 1;
        ember.sequence_elapsed_ticks += 1;
        ember.spiral_angle = (ember.spiral_angle + 0.25) % (TAU as f32);

        let elapsed = ember.sequence_elapsed_ticks;
        let _t = elapsed as f64;
        let _angle = ember.spiral_angle as f64;

        let target_uuid = if !ember.whisper_target_uuid.is_empty() {
            ember.whisper_target_uuid.as_str()
        } else {
            nearest_player_uuid
        };

        if elapsed == 65 {
            if let Some(whisper) = format_whisper_beat(2, nearest_player_name, ember.whisper_seed) {
                push_horror_whisper_cue(&mut cmds, fx, fy, fz, 2);
                emit_fire_burst(&mut cmds, fx, fy, fz, 1.10, 5);
                push_whisper_cmd(
                    &mut cmds,
                    target_uuid,
                    whisper,
                    fx,
                    fy,
                    fz,
                    14,
                    40,
                    14,
                );
            }
        } else if elapsed == 130 {
            if let Some(whisper) = format_whisper_beat(3, nearest_player_name, ember.whisper_seed) {
                push_horror_whisper_cue(&mut cmds, fx, fy, fz, 3);
                emit_fire_burst(&mut cmds, fx, fy, fz, 1.15, 6);
                push_whisper_cmd(
                    &mut cmds,
                    target_uuid,
                    whisper,
                    fx,
                    fy,
                    fz,
                    16,
                    48,
                    20,
                );
            }
        }

        // Accelerating, chest-thumping Warden heartbeat across the whisper sequence
        if elapsed < 65 && elapsed % 28 == 0 {
            push_heartbeat(&mut cmds, fx, fy, fz, 0.85, 0.58);
        } else if elapsed > 65 && elapsed < 130 && (elapsed - 65) % 20 == 0 {
            push_heartbeat(&mut cmds, fx, fy, fz, 0.98, 0.66);
        } else if elapsed > 130 && elapsed <= 184 && (elapsed - 130) % 14 == 0 {
            push_heartbeat(&mut cmds, fx, fy, fz, 1.15, 0.76);
        }

        if elapsed == 90 {
            push_deep_drone(&mut cmds, fx, fy, fz);
        }
        if elapsed == 178 {
            push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy + 0.5, fz, 0.48, 0.72);
        }
        if elapsed > 0 && elapsed % 45 == 0 && elapsed != 65 && elapsed != 130 {
            push_roaring_fire_sounds(&mut cmds, fx, fy, fz, false);
        }

        cmds.push(ModCommand::CosmicGravityField {
            x: key.x,
            y: key.y,
            z: key.z,
            active: true,
        });
    }

    if ember.cosmic_active && ember.spiral_ticks_remaining == 0 && ember.guidance_ticks_remaining == 0 {
        ember.cosmic_active = false;
        cmds.push(ModCommand::CosmicGravityField {
            x: key.x,
            y: key.y,
            z: key.z,
            active: false,
        });
        cmds.push(ModCommand::ClearCosmicEffects {
            x: key.x,
            y: key.y,
            z: key.z,
        });
    }

    cmds
}

/// Pure-Rust per-tick update for a player blessed with "İlk Bağ".
pub fn handle_player_grace_tick(
    player_uuid: &str,
    world_time: i64,
    px: f64,
    py: f64,
    pz: f64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let active = {
        let mut grace = lock_or_recover(grace_registry());
        match grace.get(player_uuid).copied() {
            Some(until) if world_time < until => true,
            Some(_) => {
                grace.remove(player_uuid);
                false
            }
            None => false,
        }
    };

    if !active {
        return cmds;
    }

    if world_time % 4 == 0 {
        let angle = (world_time as f64) * 0.18;
        for arm in 0..2 {
            let a = angle + (arm as f64) * PI;
            let ex = px + a.cos() * 0.85;
            let ey = py + 0.85 + ((world_time as f64 * 0.08 + arm as f64 * 1.5).sin() * 0.35);
            let ez = pz + a.sin() * 0.85;

            cmds.push(ModCommand::SpawnDustTransition {
                from_rgb: RGB_STAR_IVORY,
                to_rgb: RGB_WARM_GOLD,
                scale: SPARK_SCALE,
                x: ex,
                y: ey,
                z: ez,
                vx: -a.sin() * 0.05,
                vy: 0.05,
                vz: a.cos() * 0.05,
            });
        }
    }

    if world_time % 20 == 0 {
        cmds.push(ModCommand::RepelHostilesAura {
            player_uuid: player_uuid.to_string(),
            radius: 5.0,
        });
    }

    cmds
}

fn jni_guard<T>(fallback: T, f: impl FnOnce() -> T) -> T {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)).unwrap_or(fallback)
}

/// Clears any JVM exception left pending by a failed JNI call, so it never surfaces in the Java
/// caller (e.g. as an ArrayIndexOutOfBoundsException inside the server tick).
fn clear_pending_exception(env: &JNIEnv) {
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
}

/// Length of a Java primitive array: 0 when it is null or unreadable.
fn jarray_len<'a>(env: &JNIEnv, arr: &impl jni::objects::AsJArrayRaw<'a>) -> usize {
    if arr.as_ref().is_null() {
        return 0;
    }
    match env.get_array_length(arr) {
        Ok(len) => len.max(0) as usize,
        Err(_) => {
            clear_pending_exception(env);
            0
        }
    }
}

fn jstring_to_string(env: &mut JNIEnv, s: JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(&s)
        .map(|js| js.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn cmds_to_jstring(env: &mut JNIEnv, cmds: &[ModCommand]) -> jstring {
    let json = serde_json::to_string(cmds).unwrap_or_else(|_| "[]".to_string());
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onItemThrownInFire(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    entity_id: jint,
    item_id: JString,
    player_uuid: JString,
    player_name: JString,
    world_time: jlong,
    is_stormy: jboolean,
    redstone_noise: jboolean,
    nearby_mobs: jint,
    has_target: jboolean,
    target_dx: jdouble,
    target_dy: jdouble,
    target_dz: jdouble,
    player_x: jdouble,
    player_z: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let item = jstring_to_string(&mut env, item_id);
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let key = FireKey { dim_hash, x, y, z };

        let cmds = handle_item_thrown(
            key,
            entity_id,
            &item,
            &uuid,
            &name,
            world_time,
            is_stormy == JNI_TRUE,
            redstone_noise == JNI_TRUE,
            nearby_mobs,
            has_target == JNI_TRUE,
            target_dx,
            target_dy,
            target_dz,
            player_x,
            player_z,
        );

        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onFireTick(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    world_time: jlong,
    is_stormy: jboolean,
    redstone_noise: jboolean,
    nearby_mobs: jint,
    player_nearby: jboolean,
    nearest_player_uuid: JString,
    nearest_player_name: JString,
    player_x: jdouble,
    player_y: jdouble,
    player_z: jdouble,
    trial_enemies_alive: jint,
    trial_player_dist: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, nearest_player_uuid);
        let name = jstring_to_string(&mut env, nearest_player_name);
        let key = FireKey { dim_hash, x, y, z };

        let cmds = handle_fire_tick(
            key,
            world_time,
            is_stormy == JNI_TRUE,
            redstone_noise == JNI_TRUE,
            nearby_mobs,
            player_nearby == JNI_TRUE,
            &uuid,
            &name,
            player_x,
            player_y,
            player_z,
            trial_enemies_alive,
            trial_player_dist,
        );

        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onPlayerGraceTick(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    world_time: jlong,
    player_x: jdouble,
    player_y: jdouble,
    player_z: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let cmds = handle_player_grace_tick(&uuid, world_time, player_x, player_y, player_z);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onRightClickFire(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    player_name: JString,
    world_time: jlong,
    health_ratio: jfloat,
    lantern_charge: jint,
    is_night: jboolean,
    is_raining: jboolean,
    tyrant_defeated: jboolean,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let key = FireKey { dim_hash, x, y, z };
        let cmds = handle_right_click_fire_ctx(
            key,
            &uuid,
            &name,
            world_time,
            health_ratio,
            lantern_charge,
            is_night == JNI_TRUE,
            is_raining == JNI_TRUE,
            tyrant_defeated == JNI_TRUE,
        );
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onCommunionQuery(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    player_name: JString,
    player_health: jfloat,
    player_max_health: jfloat,
    health_ratio: jfloat,
    is_raining: jboolean,
    is_night: jboolean,
    lantern_state: jint,
    is_remote: jboolean,
    bond_score: jint,
    world_time: jlong,
    question: JString,
    has_ancient_city: jboolean,
    city_dx: jdouble,
    city_dy: jdouble,
    city_dz: jdouble,
    has_stronghold: jboolean,
    stronghold_dx: jdouble,
    stronghold_dy: jdouble,
    stronghold_dz: jdouble,
    has_ore: jboolean,
    ore_dx: jdouble,
    ore_dy: jdouble,
    ore_dz: jdouble,
    player_x: jdouble,
    player_z: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let q = jstring_to_string(&mut env, question);
        let key = FireKey { dim_hash, x, y, z };

        let ctx = CommunionContext {
            key,
            player_uuid: &uuid,
            player_name: &name,
            player_health,
            player_max_health,
            health_ratio,
            is_raining: is_raining == JNI_TRUE,
            is_night: is_night == JNI_TRUE,
            lantern_state,
            is_remote: is_remote == JNI_TRUE,
            bond_score,
            world_time,
            question: &q,
            ancient_city: TargetHint {
                found: has_ancient_city == JNI_TRUE,
                dx: city_dx,
                dy: city_dy,
                dz: city_dz,
            },
            stronghold: TargetHint {
                found: has_stronghold == JNI_TRUE,
                dx: stronghold_dx,
                dy: stronghold_dy,
                dz: stronghold_dz,
            },
            valuable_ore: TargetHint {
                found: has_ore == JNI_TRUE,
                dx: ore_dx,
                dy: ore_dy,
                dz: ore_dz,
            },
            player_x,
            player_z,
        };

        let cmds = handle_communion_query(ctx);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getBondScore(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jint {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        get_bond_score(&uuid) as jint
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onCommunionClose(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    is_remote: jboolean,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let key = FireKey { dim_hash, x, y, z };
        let cmds = handle_communion_close_mode(key, &uuid, is_remote == JNI_TRUE);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternFillAtFire(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    player_name: JString,
    player_x: jdouble,
    player_y: jdouble,
    player_z: jdouble,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let key = FireKey { dim_hash, x, y, z };
        let fire_active = lock_or_recover(registry())
            .get(&key)
            .is_some_and(|ember| {
                matches!(
                    ember.phase,
                    EmberPhase::Stirring
                        | EmberPhase::Awakened
                        | EmberPhase::CommunionActive
                        | EmberPhase::Resonant
                )
            });

        let cmds = if fire_active {
            lantern::build_fill_lantern_commands(
                key,
                &uuid,
                player_x,
                player_y,
                player_z,
                false,
                "⟦secretfire.fire.t198⟧".to_string(),
            )
        } else {
            handle_right_click_fire(key, &uuid, &name, world_time)
        };
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternHeldTick(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    charge: jint,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
    world_time: jlong,
    held_in_hand: jboolean,
    consume_charge_now: jboolean,
    has_ore_vein: jboolean,
    ore_x: jdouble,
    ore_y: jdouble,
    ore_z: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let cmds = lantern::handle_lantern_held_tick(
            &uuid,
            charge,
            px,
            py,
            pz,
            world_time,
            held_in_hand == JNI_TRUE,
            consume_charge_now == JNI_TRUE,
            has_ore_vein == JNI_TRUE,
            ore_x,
            ore_y,
            ore_z,
        );
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternKill(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    current_charge: jint,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let cmds = lantern::handle_lantern_kill(&uuid, current_charge, px, py, pz);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternRemoteCommunion(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    player_uuid: JString,
    player_name: JString,
    charge: jint,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let cmds = lantern::handle_lantern_remote_communion(
            dim_hash,
            &uuid,
            &name,
            charge,
            px,
            py,
            pz,
            world_time,
        );
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternSanctuaryTick(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    lx: jdouble,
    ly: jdouble,
    lz: jdouble,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let bond_score = get_bond_score(&uuid);
        let cmds = lantern::handle_sanctuary_anchor_tick(&uuid, bond_score, lx, ly, lz, world_time);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternShieldActivate(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    current_charge: jint,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let cmds = lantern::handle_shield_activate(&uuid, current_charge, px, py, pz);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternShieldTick(
    mut env: JNIEnv,
    _class: JClass,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
    world_time: jlong,
    current_charge: jint,
    dome_radius: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = lantern::handle_shield_tick(px, py, pz, world_time, current_charge, dome_radius);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternShieldParry(
    mut env: JNIEnv,
    _class: JClass,
    ix: jdouble,
    iy: jdouble,
    iz: jdouble,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = lantern::handle_shield_parry(ix, iy, iz, px, py, pz);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternShieldDischarge(
    mut env: JNIEnv,
    _class: JClass,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = lantern::handle_shield_discharge(px, py, pz);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getShieldRadius(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jdouble {
    jni_guard(lantern::SHIELD_DOME_RADIUS, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        lantern::shield_tier_for_bond(get_bond_score(&uuid)).radius
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getShieldHoldCostPerSec(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jint {
    jni_guard(lantern::SHIELD_HOLD_COST_PER_SECOND, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        lantern::shield_tier_for_bond(get_bond_score(&uuid)).hold_cost_per_sec
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_canShieldReflect(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jboolean {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        u8::from(lantern::shield_tier_for_bond(get_bond_score(&uuid)).reflect_projectiles)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasShieldRegenAura(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jboolean {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        u8::from(lantern::shield_tier_for_bond(get_bond_score(&uuid)).regen_aura)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLanternShieldDeflect(
    mut env: JNIEnv,
    _class: JClass,
    ix: jdouble,
    iy: jdouble,
    iz: jdouble,
    nx: jdouble,
    ny: jdouble,
    nz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = lantern::handle_shield_deflect(ix, iy, iz, nx, ny, nz);
        cmds_to_jstring(&mut env, &cmds)
    })
}

pub fn handle_altar_ignited(
    key: FireKey,
    player_uuid: &str,
    player_name: &str,
    used_coal: bool,
    world_time: i64,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;
    let nick = if player_name.trim().is_empty() {
        "Yolcu"
    } else {
        player_name.trim()
    };

    let current_bond = get_bond_score(player_uuid);
    let mut map = lock_or_recover(registry());
    let ember = map.entry(key).or_insert_with(EmberState::default);
    ember.last_whisper_tick = world_time;
    ember.whisper_target_uuid = player_uuid.to_string();
    ember.whisper_seed = if ember.whisper_seed == 0 && world_time != 0 {
        (key.x.unsigned_abs() as u64)
            .wrapping_mul(31)
            .wrapping_add(key.z.unsigned_abs() as u64)
            .wrapping_add(world_time.unsigned_abs() / 20)
            % (AWAKENING_POOL_SIZE as u64)
    } else {
        (ember.whisper_seed + 1) % (AWAKENING_POOL_SIZE as u64)
    };

    push_horror_whisper_cue(&mut cmds, fx, fy, fz, 1);
    emit_fire_burst(&mut cmds, fx, fy, fz, 1.25, 6);
    begin_cosmic_effects(&mut cmds, ember, key);
    push_sound(&mut cmds, "secretfire:boss_whip", fx, fy + 0.5, fz, 0.85, 0.90);

    if current_bond <= -15 {
        ember.phase = EmberPhase::Awakened;
        ember.communion_player_uuid.clear();
        push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy + 0.5, fz, 0.85, 0.70);
        push_sound(&mut cmds, "secretfire:dead_earth_seismic", fx, fy + 0.5, fz, 0.48, 0.75);
        push_whisper_cmd(
            &mut cmds,
            player_uuid,
            format!(
                "⟦secretfire.fire.t179¦{nick}⟧"
            ),
            fx,
            fy,
            fz,
            12,
            65,
            22,
        );
        return cmds;
    }

    ember.reset_repetition();
    ember.phase = EmberPhase::CommunionActive;
    ember.communion_player_uuid = player_uuid.to_string();
    ember.sequence_elapsed_ticks = 0;

    let updated_bond = if used_coal {
        adjust_bond_score(player_uuid, 5)
    } else {
        current_bond
    };
    emit_awakening_progress(&mut cmds, player_uuid, updated_bond);
    if try_claim_first_vision(player_uuid) {
        cmds.push(ModCommand::StartCosmicVision {
            player_uuid: player_uuid.to_string(),
            x: key.x,
            y: key.y,
            z: key.z,
            existing_vow: get_cosmic_vow(player_uuid),
            bond_score: updated_bond,
            open_communion_after: true,
            remote: false,
        });
    }

    let greeting = match bond_tier(updated_bond) {
        BondTier::EmberBearer => {
            format!("⟦secretfire.fire.t199¦{nick}⟧")
        }
        BondTier::Companion => {
            format!("⟦secretfire.fire.t200¦{nick}⟧")
        }
        _ => format_whisper_beat(1, player_name, ember.whisper_seed)
            .unwrap_or_else(|| format!("⟦secretfire.fire.t201¦{nick}⟧")),
    };
    cmds.push(ModCommand::BeginTrance {
        player_uuid: player_uuid.to_string(),
        duration_ticks: -1,
    });
    cmds.push(ModCommand::OpenCommunion {
        player_uuid: player_uuid.to_string(),
        x: key.x,
        y: key.y,
        z: key.z,
        display_text: greeting,
        bond_score: updated_bond,
        remote: false,
    });
    cmds
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onAltarIgnited(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    player_name: JString,
    used_coal: jboolean,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let name = jstring_to_string(&mut env, player_name);
        let key = FireKey { dim_hash, x, y, z };
        let cmds = handle_altar_ignited(key, &uuid, &name, used_coal == JNI_TRUE, world_time);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onLoadMemory(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    jni_guard(0, || {
        let p = jstring_to_string(&mut env, path);
        if load_memory_file(&p) { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onSaveMemory(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    jni_guard(0, || {
        let p = jstring_to_string(&mut env, path);
        if save_memory_file(&p) { JNI_TRUE } else { 0 }
    })
}

pub fn reset_runtime_state() {
    state::reset_runtime_registries();
    world::reset_all();
    eclipse::reset_runtime();
    dialogue::reset_whisper_tracker();
    boss_ai::reset_all_boss_ai();
    lock_or_recover(remote_states()).clear();
    // World/server change: drop per-world field caches and per-session voxel state too.
    thermal_field::reset_field();
    magnetic_field::reset_field();
    state::clear_rift_seal_holders();
    voxel_swarm::clear_all();
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onResetRuntimeState(
    _env: JNIEnv,
    _class: JClass,
) {
    jni_guard((), reset_runtime_state);
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_evaluateBossTactic(
    _env: JNIEnv,
    _class: JClass,
    boss_id: jint,
    world_tick: jlong,
    dist: jfloat,
    dy: jfloat,
    strafe_vel: jfloat,
    radial_vel: jfloat,
    shield_up_ticks: jint,
    is_using_item: jboolean,
    ember_lantern_active: jboolean,
    ember_shield_active: jboolean,
    boss_hp_ratio: jfloat,
    posture_ratio: jfloat,
    tunnel_blocked: jboolean,
    cooldown_mask: jint,
) -> jlong {
    jni_guard(0_i64, || {
        let clamped_shield = shield_up_ticks.clamp(0, u16::MAX as i32) as u16;
        let decision = boss_ai::evaluate_boss_tactic(boss_ai::BossEvalInput {
            boss_id,
            world_tick,
            dist,
            dy,
            strafe_vel,
            radial_vel,
            shield_up_ticks: clamped_shield,
            is_using_item: is_using_item == JNI_TRUE,
            ember_lantern_active: ember_lantern_active == JNI_TRUE,
            ember_shield_active: ember_shield_active == JNI_TRUE,
            boss_hp_ratio,
            posture_ratio,
            tunnel_blocked: tunnel_blocked == JNI_TRUE,
            cooldown_mask,
        });
        decision.pack()
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_recordBossSwingOutcome(
    _env: JNIEnv,
    _class: JClass,
    boss_id: jint,
    world_tick: jlong,
    hit_landed: jboolean,
    player_dodged: jboolean,
) {
    jni_guard((), || {
        boss_ai::record_boss_swing_outcome(
            boss_id,
            world_tick,
            hit_landed == JNI_TRUE,
            player_dodged == JNI_TRUE,
        );
    });
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_removeBossAiState(
    _env: JNIEnv,
    _class: JClass,
    boss_id: jint,
) {
    jni_guard((), || {
        boss_ai::remove_boss_ai(boss_id);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isAscensionUnlocked(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::is_ascension_unlocked() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setAscensionUnlocked(
    _env: JNIEnv,
    _class: JClass,
    unlocked: jboolean,
) {
    jni_guard((), || state::set_ascension_unlocked(unlocked == JNI_TRUE));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasVisitedDeadEarth(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::has_visited_dead_earth() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setVisitedDeadEarth(
    _env: JNIEnv,
    _class: JClass,
    visited: jboolean,
) {
    jni_guard((), || state::set_visited_dead_earth(visited == JNI_TRUE));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isWatchmanDefeated(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::is_watchman_defeated() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setWatchmanDefeated(
    _env: JNIEnv,
    _class: JClass,
    defeated: jboolean,
) {
    jni_guard((), || state::set_watchman_defeated(defeated == JNI_TRUE));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isMainHearthRekindled(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::is_main_hearth_rekindled() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setMainHearthRekindled(
    _env: JNIEnv,
    _class: JClass,
    rekindled: jboolean,
) {
    jni_guard((), || state::set_main_hearth_rekindled(rekindled == JNI_TRUE));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isRelayPodDropped(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::is_relay_pod_dropped() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_tryClaimRelayPodDrop(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::try_claim_relay_pod_drop() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isRelayTabletDiscovered(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::is_relay_tablet_discovered() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasHeardDistantPulse(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::has_heard_distant_pulse() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_tryClaimDistantPulse(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::try_claim_distant_pulse() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasWitnessedWatchmanHesitation(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || if state::has_witnessed_watchman_hesitation() { JNI_TRUE } else { 0 })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setWitnessedWatchmanHesitation(
    _env: JNIEnv,
    _class: JClass,
    witnessed: jboolean,
) {
    jni_guard((), || state::set_witnessed_watchman_hesitation(witnessed == JNI_TRUE));
}

/// Applies the player's vow choice from Cosmic Vision (1=protector, 2=seeker, 3=wanderer).
pub fn handle_cosmic_vision_choice(
    key: FireKey,
    player_uuid: &str,
    choice: i32,
    world_time: i64,
    remote: bool,
) -> Vec<ModCommand> {
    let mut cmds = Vec::new();
    let fx = key.x as f64 + 0.5;
    let fy = key.y as f64;
    let fz = key.z as f64 + 0.5;

    let (vow_id, bond_gain, reply) = match choice {
        1 => (
            "protector",
            3,
            "⟦secretfire.fire.t202⟧",
        ),
        2 => (
            "seeker",
            3,
            "⟦secretfire.fire.t203⟧",
        ),
        _ => (
            "wanderer",
            1,
            "⟦secretfire.fire.t204⟧",
        ),
    };

    let previous_vow = get_cosmic_vow(player_uuid);
    let updated_bond = if previous_vow.is_empty() {
        adjust_bond_score(player_uuid, bond_gain)
    } else {
        get_bond_score(player_uuid)
    };
    set_cosmic_vow(player_uuid, vow_id);
    push_bond_advancement_if_ready(&mut cmds, player_uuid, updated_bond);

    {
        let mut map = lock_or_recover(registry());
        if let Some(ember) = map.get_mut(&key) {
            if ember.phase == EmberPhase::Dormant || ember.phase == EmberPhase::Stirring {
                ember.phase = EmberPhase::Awakened;
            }
            ember.last_whisper_tick = world_time;
        }
    }

    push_sound(
        &mut cmds,
        "secretfire:cosmic_hum",
        fx,
        fy + 0.7,
        fz,
        0.78,
        if choice == 3 { 0.94 } else { 1.04 },
    );
    push_sound(
        &mut cmds,
        "minecraft:entity.warden.heartbeat",
        fx,
        fy + 0.6,
        fz,
        0.82,
        0.78,
    );
    cmds.push(ModCommand::OpenCommunion {
        player_uuid: player_uuid.to_string(),
        x: key.x,
        y: key.y,
        z: key.z,
        display_text: reply.to_string(),
        bond_score: updated_bond,
        remote,
    });
    cmds
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onCosmicVisionChoice(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    choice: jint,
    world_time: jlong,
    remote: jboolean,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let key = FireKey { dim_hash, x, y, z };
        let cmds = handle_cosmic_vision_choice(key, &uuid, choice, world_time, remote == JNI_TRUE);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onWorldNightTick(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    world_time: jlong,
    time_of_day: jlong,
    is_clear_weather: jboolean,
    max_bond_online: jint,
    has_players: jboolean,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = world::tick_world_night(
            dim_hash,
            world_time,
            time_of_day,
            is_clear_weather == JNI_TRUE,
            max_bond_online,
            has_players == JNI_TRUE,
        );
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onForceSparkShower(
    mut env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let cmds = world::force_start_spark_shower(dim_hash, world_time);
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isSparkShowerActive(
    _env: JNIEnv,
    _class: JClass,
    dim_hash: jlong,
) -> jboolean {
    jni_guard(0, || {
        if world::is_spark_shower_active(dim_hash) { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getCosmicVow(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let vow = get_cosmic_vow(&uuid);
        env.new_string(vow).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isTyrantDefeated(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jboolean {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        if is_tyrant_defeated(&uuid) { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setTyrantDefeated(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    defeated: jboolean,
) {
    jni_guard((), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        if !uuid.trim().is_empty() {
            set_tyrant_defeated(&uuid, defeated == JNI_TRUE);
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasWhiteFlameGrace(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    world_time: jlong,
) -> jboolean {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let active = lock_or_recover(grace_registry())
            .get(&uuid)
            .copied()
            .is_some_and(|until| world_time < until);
        if active { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getStarIronForged(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
) -> jint {
    jni_guard(0, || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        get_star_iron_forged(&uuid)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_tryClaimOpeningMeteor(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || {
        if try_claim_opening_meteor() { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_hasSeenOpeningMeteor(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || {
        if has_seen_opening_meteor() { JNI_TRUE } else { 0 }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onAltarRekindled(
    mut env: JNIEnv,
    _class: JClass,
    dimension: JString,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
    world_time: jlong,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let dim = jstring_to_string(&mut env, dimension);
        let uuid = jstring_to_string(&mut env, player_uuid);
        let outcome = altar::rekindle_altar(&dim, x, y, z, &uuid, world_time);
        let json = serde_json::to_string(&outcome).unwrap_or_else(|_| "{}".to_string());
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getUnlockedRecordsJson(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let json = altar::unlocked_records_json();
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onTabletRead(
    mut env: JNIEnv,
    _class: JClass,
    tablet_id: jint,
    player_uuid: JString,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let id = tablet_id.clamp(0, u8::MAX as i32) as u8;
        let outcome = tablets::read_tablet(id, &uuid);
        let json = serde_json::to_string(&outcome).unwrap_or_else(|_| "{}".to_string());
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getDiscoveredTabletsJson(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let json = tablets::discovered_tablets_json();
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getDiscoveredTabletCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    jni_guard(0, || state::get_discovered_tablet_count() as jint)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isWatchmanKilledBeforeTruth(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || {
        if state::is_watchman_killed_before_truth() {
            JNI_TRUE
        } else {
            0
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isWatchmanUnlockedViaTethers(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || {
        if state::is_watchman_unlocked_via_tethers() {
            JNI_TRUE
        } else {
            0
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setWatchmanUnlockedViaTethers(
    _env: JNIEnv,
    _class: JClass,
    unlocked: jboolean,
) {
    jni_guard((), || {
        state::set_watchman_unlocked_via_tethers(unlocked == JNI_TRUE);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_setPlayerHoldsRiftSeal(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    held: jboolean,
) {
    jni_guard((), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        state::set_rift_seal_held(&uuid, held == JNI_TRUE);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getWatchmanFinalWhisper(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let whisper = tablets::watchman_final_whisper();
        env.new_string(whisper)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getTabletSeekerNote(
    env: JNIEnv,
    _class: JClass,
    tablet_id: jint,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let id = tablet_id.clamp(0, u8::MAX as i32) as u8;
        let note = tablets::tablet_seeker_note(id);
        env.new_string(note)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_onStructureHearthLit(
    mut env: JNIEnv,
    _class: JClass,
    kind: JString,
    dimension: JString,
    x: jint,
    y: jint,
    z: jint,
    player_uuid: JString,
) -> jint {
    jni_guard(0, || {
        let k = jstring_to_string(&mut env, kind);
        let dim = jstring_to_string(&mut env, dimension);
        let uuid = jstring_to_string(&mut env, player_uuid);
        let dim_clean = if dim.trim().is_empty() {
            "secretfire:dead_earth".to_string()
        } else {
            dim.trim().to_string()
        };
        let loc = altar::AltarLocation::new(dim_clean, x, y, z);
        let registered = if k.trim().eq_ignore_ascii_case("foundry") {
            state::try_register_lit_foundry(loc)
        } else {
            state::try_register_lit_observatory(loc)
        };
        if let Some(count) = registered {
            if !uuid.trim().is_empty() {
                adjust_bond_score(&uuid, 6);
            }
            count as jint
        } else if k.trim().eq_ignore_ascii_case("foundry") {
            state::get_lit_foundries() as jint
        } else {
            state::get_lit_observatories() as jint
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getLitObservatoriesCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    jni_guard(0, || state::get_lit_observatories() as jint)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getLitFoundriesCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    jni_guard(0, || state::get_lit_foundries() as jint)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_pollEnvironmentalWhisper(
    mut env: JNIEnv,
    _class: JClass,
    player_uuid: JString,
    lantern_charge: jint,
    is_night: jboolean,
    is_stormy: jboolean,
    world_time: jlong,
    player_died_cold: jboolean,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let cmds = dialogue::poll_environmental_whisper(
            &uuid,
            lantern_charge,
            is_night != 0,
            is_stormy != 0,
            world_time,
            player_died_cold != 0,
            px,
            py,
            pz,
        );
        cmds_to_jstring(&mut env, &cmds)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_tickSilenceEclipse(
    mut env: JNIEnv,
    _class: JClass,
    world_time: jlong,
    player_uuid: JString,
    max_bond_online: jint,
    px: jdouble,
    py: jdouble,
    pz: jdouble,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let uuid = jstring_to_string(&mut env, player_uuid);
        let outcome = eclipse::tick_silence_eclipse(world_time, &uuid, max_bond_online, px, py, pz);
        let json = serde_json::to_string(&outcome).unwrap_or_else(|_| "{}".to_string());
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getSilenceEclipseState(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_guard(std::ptr::null_mut(), || {
        let snap = eclipse::get_eclipse_snapshot();
        let json = serde_json::to_string(&snap).unwrap_or_else(|_| "{}".to_string());
        env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_getRekindledAltarCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    jni_guard(0, || state::get_rekindled_count() as jint)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_isSilenceEclipseCleared(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    jni_guard(0, || {
        if state::is_silence_eclipse_cleared() { JNI_TRUE } else { 0 }
    })
}

thread_local! {
    static WG_BATCH_SCRATCH: RefCell<Vec<f32>> = RefCell::new(Vec::with_capacity(8192));
    static SG_F64_SCRATCH: RefCell<Vec<f64>> = RefCell::new(Vec::with_capacity(1024));
    static SG_F32_SCRATCH: RefCell<Vec<f32>> = RefCell::new(Vec::with_capacity(512));
    static SG_I32_SCRATCH: RefCell<Vec<i32>> = RefCell::new(Vec::with_capacity(256));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_sampleDeadEarthClimateBatch(
    env: JNIEnv,
    _class: JClass,
    seed: jlong,
    humidity_mode: jboolean,
    min_x: jint,
    step_x: jint,
    size_x: jint,
    min_z: jint,
    step_z: jint,
    size_z: jint,
    out_arr: JFloatArray,
) -> jint {
    jni_guard(0, || {
        if out_arr.is_null() || size_x <= 0 || size_z <= 0 {
            return 0;
        }
        let sx = size_x as usize;
        let sz = size_z as usize;
        let Some(needed) = sx.checked_mul(sz) else {
            return 0;
        };
        let Ok(arr_len) = env.get_array_length(&out_arr) else {
            return 0;
        };
        if (arr_len as usize) < needed {
            return 0;
        }
        WG_BATCH_SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            if buf.len() < needed {
                buf.resize(needed, 0.0);
            }
            let written = worldgen::sample_climate_batch(
                seed,
                humidity_mode == JNI_TRUE,
                min_x,
                step_x,
                sx,
                min_z,
                step_z,
                sz,
                &mut buf[..needed],
            );
            if written == 0 {
                return 0;
            }
            if env.set_float_array_region(&out_arr, 0, &buf[..written]).is_ok() {
                written as jint
            } else {
                0
            }
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_sampleDeadEarthGeologyVolumeBatch(
    env: JNIEnv,
    _class: JClass,
    seed: jlong,
    min_x: jint,
    step_x: jint,
    size_x: jint,
    min_y: jint,
    step_y: jint,
    size_y: jint,
    min_z: jint,
    step_z: jint,
    size_z: jint,
    out_arr: JFloatArray,
) -> jint {
    jni_guard(0, || {
        if out_arr.is_null() || size_x <= 0 || size_y <= 0 || size_z <= 0 {
            return 0;
        }
        let sx = size_x as usize;
        let sy = size_y as usize;
        let sz = size_z as usize;
        let Some(needed) = sx.checked_mul(sy).and_then(|v| v.checked_mul(sz)) else {
            return 0;
        };
        let Ok(arr_len) = env.get_array_length(&out_arr) else {
            return 0;
        };
        if (arr_len as usize) < needed {
            return 0;
        }
        WG_BATCH_SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            if buf.len() < needed {
                buf.resize(needed, 0.0);
            }
            let written = worldgen::sample_geology_volume_batch(
                seed,
                min_x,
                step_x,
                sx,
                min_y,
                step_y,
                sy,
                min_z,
                step_z,
                sz,
                &mut buf[..needed],
            );
            if written == 0 {
                return 0;
            }
            if env.set_float_array_region(&out_arr, 0, &buf[..written]).is_ok() {
                written as jint
            } else {
                0
            }
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_sampleDeadEarthChunkColumns(
    env: JNIEnv,
    _class: JClass,
    seed: jlong,
    base_x: jint,
    base_z: jint,
    out_packed_arr: JFloatArray,
) -> jint {
    jni_guard(0, || {
        const NEEDED: usize = 256 * 4;
        if out_packed_arr.is_null() {
            return 0;
        }
        let Ok(arr_len) = env.get_array_length(&out_packed_arr) else {
            return 0;
        };
        if (arr_len as usize) < NEEDED {
            return 0;
        }
        WG_BATCH_SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            if buf.len() < NEEDED {
                buf.resize(NEEDED, 0.0);
            }
            let written = worldgen::sample_chunk_columns_16x16(seed, base_x, base_z, &mut buf[..NEEDED]);
            if written == 0 {
                return 0;
            }
            if env.set_float_array_region(&out_packed_arr, 0, &buf[..written]).is_ok() {
                written as jint
            } else {
                0
            }
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_matchSeismicSpatialGrid(
    env: JNIEnv,
    _class: JClass,
    hunter_count: jint,
    hunter_x_arr: JDoubleArray,
    hunter_y_arr: JDoubleArray,
    hunter_z_arr: JDoubleArray,
    hunter_range_arr: JFloatArray,
    emitter_count: jint,
    emitter_x_arr: JDoubleArray,
    emitter_y_arr: JDoubleArray,
    emitter_z_arr: JDoubleArray,
    emitter_radius_arr: JFloatArray,
    out_matched_idx_arr: JIntArray,
) -> jint {
    jni_guard(0, || {
        if hunter_count <= 0
            || hunter_x_arr.is_null()
            || hunter_y_arr.is_null()
            || hunter_z_arr.is_null()
            || hunter_range_arr.is_null()
            || out_matched_idx_arr.is_null()
        {
            return 0;
        }
        // Never read past the end of any array: a short array would leave a pending
        // ArrayIndexOutOfBoundsException in the JVM.
        let hc = (hunter_count as usize)
            .min(jarray_len(&env, &hunter_x_arr))
            .min(jarray_len(&env, &hunter_y_arr))
            .min(jarray_len(&env, &hunter_z_arr))
            .min(jarray_len(&env, &hunter_range_arr))
            .min(jarray_len(&env, &out_matched_idx_arr));
        if hc == 0 {
            return 0;
        }
        let ec = (emitter_count.max(0) as usize)
            .min(jarray_len(&env, &emitter_x_arr))
            .min(jarray_len(&env, &emitter_y_arr))
            .min(jarray_len(&env, &emitter_z_arr))
            .min(jarray_len(&env, &emitter_radius_arr));

        SG_F64_SCRATCH.with(|f64_cell| {
            SG_F32_SCRATCH.with(|f32_cell| {
                SG_I32_SCRATCH.with(|i32_cell| {
                    let f64_total = hc.saturating_mul(3).saturating_add(ec.saturating_mul(3));
                    let f32_total = hc.saturating_add(ec);
                    let mut f64_buf = f64_cell.borrow_mut();
                    let mut f32_buf = f32_cell.borrow_mut();
                    let mut i32_buf = i32_cell.borrow_mut();

                    if f64_buf.len() < f64_total {
                        f64_buf.resize(f64_total, 0.0);
                    }
                    if f32_buf.len() < f32_total {
                        f32_buf.resize(f32_total, 0.0);
                    }
                    if i32_buf.len() < hc {
                        i32_buf.resize(hc, -1);
                    }

                    let (hx_slice, rest64) = f64_buf[..f64_total].split_at_mut(hc);
                    let (hy_slice, rest64) = rest64.split_at_mut(hc);
                    let (hz_slice, rest64) = rest64.split_at_mut(hc);
                    let (ex_slice, rest64) = rest64.split_at_mut(ec);
                    let (ey_slice, ez_slice) = rest64.split_at_mut(ec);

                    let (hr_slice, er_slice) = f32_buf[..f32_total].split_at_mut(hc);

                    if env.get_double_array_region(&hunter_x_arr, 0, hx_slice).is_err()
                        || env.get_double_array_region(&hunter_y_arr, 0, hy_slice).is_err()
                        || env.get_double_array_region(&hunter_z_arr, 0, hz_slice).is_err()
                        || env.get_float_array_region(&hunter_range_arr, 0, hr_slice).is_err()
                    {
                        clear_pending_exception(&env);
                        return 0;
                    }

                    if ec > 0
                        && (env.get_double_array_region(&emitter_x_arr, 0, ex_slice).is_err()
                            || env.get_double_array_region(&emitter_y_arr, 0, ey_slice).is_err()
                            || env.get_double_array_region(&emitter_z_arr, 0, ez_slice).is_err()
                            || env.get_float_array_region(&emitter_radius_arr, 0, er_slice).is_err())
                    {
                        clear_pending_exception(&env);
                        return 0;
                    }

                    let matched = spatial_grid::match_hunters_spatial_grid(
                        hc,
                        hx_slice,
                        hy_slice,
                        hz_slice,
                        hr_slice,
                        ec,
                        ex_slice,
                        ey_slice,
                        ez_slice,
                        er_slice,
                        &mut i32_buf[..hc],
                    );

                    if env.set_int_array_region(&out_matched_idx_arr, 0, &i32_buf[..hc]).is_err() {
                        clear_pending_exception(&env);
                        return 0;
                    }
                    matched
                })
            })
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_thermalReset(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        thermal_field::reset_field();
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_thermalTickDecay(
    _env: JNIEnv,
    _class: JClass,
    world_tick: jlong,
    decay_factor: jfloat,
) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        thermal_field::decay_and_prune(world_tick as i64, decay_factor as f32) as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_thermalDepositBatch(
    env: JNIEnv,
    _class: JClass,
    count: jint,
    xs_arr: JDoubleArray,
    ys_arr: JDoubleArray,
    zs_arr: JDoubleArray,
    heats_arr: JFloatArray,
    kinds_arr: JIntArray,
    world_tick: jlong,
) -> jint {
    let n = (count.max(0) as usize)
        .min(2048)
        .min(jarray_len(&env, &xs_arr))
        .min(jarray_len(&env, &ys_arr))
        .min(jarray_len(&env, &zs_arr))
        .min(jarray_len(&env, &heats_arr))
        .min(jarray_len(&env, &kinds_arr));
    if n == 0 {
        return 0;
    }
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut xs = vec![0.0_f64; n];
        let mut ys = vec![0.0_f64; n];
        let mut zs = vec![0.0_f64; n];
        let mut heats = vec![0.0_f32; n];
        let mut kinds = vec![0_i32; n];
        if env.get_double_array_region(&xs_arr, 0, &mut xs).is_err()
            || env.get_double_array_region(&ys_arr, 0, &mut ys).is_err()
            || env.get_double_array_region(&zs_arr, 0, &mut zs).is_err()
            || env.get_float_array_region(&heats_arr, 0, &mut heats).is_err()
            || env.get_int_array_region(&kinds_arr, 0, &mut kinds).is_err()
        {
            clear_pending_exception(&env);
            return 0;
        }
        thermal_field::deposit_batch(n, &xs, &ys, &zs, &heats, &kinds, world_tick as i64) as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_thermalQueryBatch(
    env: JNIEnv,
    _class: JClass,
    agent_count: jint,
    ax_arr: JDoubleArray,
    ay_arr: JDoubleArray,
    az_arr: JDoubleArray,
    arange_arr: JFloatArray,
    out_tx_arr: JDoubleArray,
    out_ty_arr: JDoubleArray,
    out_tz_arr: JDoubleArray,
    out_heat_arr: JFloatArray,
    out_kind_arr: JIntArray,
) -> jint {
    let n = (agent_count.max(0) as usize)
        .min(1024)
        .min(jarray_len(&env, &ax_arr))
        .min(jarray_len(&env, &ay_arr))
        .min(jarray_len(&env, &az_arr))
        .min(jarray_len(&env, &arange_arr))
        .min(jarray_len(&env, &out_tx_arr))
        .min(jarray_len(&env, &out_ty_arr))
        .min(jarray_len(&env, &out_tz_arr))
        .min(jarray_len(&env, &out_heat_arr))
        .min(jarray_len(&env, &out_kind_arr));
    if n == 0 {
        return 0;
    }
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut ax = vec![0.0_f64; n];
        let mut ay = vec![0.0_f64; n];
        let mut az = vec![0.0_f64; n];
        let mut ar = vec![0.0_f32; n];
        let mut tx = vec![0.0_f64; n];
        let mut ty = vec![0.0_f64; n];
        let mut tz = vec![0.0_f64; n];
        let mut heat = vec![0.0_f32; n];
        let mut kind = vec![-1_i32; n];
        if env.get_double_array_region(&ax_arr, 0, &mut ax).is_err()
            || env.get_double_array_region(&ay_arr, 0, &mut ay).is_err()
            || env.get_double_array_region(&az_arr, 0, &mut az).is_err()
            || env.get_float_array_region(&arange_arr, 0, &mut ar).is_err()
        {
            clear_pending_exception(&env);
            return 0;
        }
        let hits = thermal_field::query_batch(
            n, &ax, &ay, &az, &ar, &mut tx, &mut ty, &mut tz, &mut heat, &mut kind,
        );
        if env.set_double_array_region(&out_tx_arr, 0, &tx).is_err()
            || env.set_double_array_region(&out_ty_arr, 0, &ty).is_err()
            || env.set_double_array_region(&out_tz_arr, 0, &tz).is_err()
            || env.set_float_array_region(&out_heat_arr, 0, &heat).is_err()
            || env.set_int_array_region(&out_kind_arr, 0, &kind).is_err()
        {
            clear_pending_exception(&env);
            return 0;
        }
        hits as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_magneticReset(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        magnetic_field::reset_field();
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_magneticUpsertNode(
    _env: JNIEnv,
    _class: JClass,
    x: jdouble,
    y: jdouble,
    z: jdouble,
    strength: jfloat,
    polarity: jint,
    radius: jfloat,
    expiry_tick: jlong,
) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        magnetic_field::upsert_node(
            x as f64,
            y as f64,
            z as f64,
            strength as f32,
            polarity as i32,
            radius as f32,
            expiry_tick as i64,
        ) as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_magneticTickPrune(
    _env: JNIEnv,
    _class: JClass,
    world_tick: jlong,
) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        magnetic_field::prune_expired(world_tick as i64) as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_magneticQueryBatch(
    env: JNIEnv,
    _class: JClass,
    count: jint,
    ex_arr: JDoubleArray,
    ey_arr: JDoubleArray,
    ez_arr: JDoubleArray,
    mass_arr: JFloatArray,
    out_fx_arr: JFloatArray,
    out_fy_arr: JFloatArray,
    out_fz_arr: JFloatArray,
    out_flux_arr: JFloatArray,
    out_pol_arr: JIntArray,
) -> jint {
    let n = (count.max(0) as usize)
        .min(1024)
        .min(jarray_len(&env, &ex_arr))
        .min(jarray_len(&env, &ey_arr))
        .min(jarray_len(&env, &ez_arr))
        .min(jarray_len(&env, &mass_arr))
        .min(jarray_len(&env, &out_fx_arr))
        .min(jarray_len(&env, &out_fy_arr))
        .min(jarray_len(&env, &out_fz_arr))
        .min(jarray_len(&env, &out_flux_arr))
        .min(jarray_len(&env, &out_pol_arr));
    if n == 0 {
        return 0;
    }
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut ex = vec![0.0_f64; n];
        let mut ey = vec![0.0_f64; n];
        let mut ez = vec![0.0_f64; n];
        let mut mass = vec![0.0_f32; n];
        let mut fx = vec![0.0_f32; n];
        let mut fy = vec![0.0_f32; n];
        let mut fz = vec![0.0_f32; n];
        let mut flux = vec![0.0_f32; n];
        let mut pol = vec![0_i32; n];
        if env.get_double_array_region(&ex_arr, 0, &mut ex).is_err()
            || env.get_double_array_region(&ey_arr, 0, &mut ey).is_err()
            || env.get_double_array_region(&ez_arr, 0, &mut ez).is_err()
            || env.get_float_array_region(&mass_arr, 0, &mut mass).is_err()
        {
            clear_pending_exception(&env);
            return 0;
        }
        let hits = magnetic_field::query_forces_batch(
            n, &ex, &ey, &ez, &mass, &mut fx, &mut fy, &mut fz, &mut flux, &mut pol,
        );
        if env.set_float_array_region(&out_fx_arr, 0, &fx).is_err()
            || env.set_float_array_region(&out_fy_arr, 0, &fy).is_err()
            || env.set_float_array_region(&out_fz_arr, 0, &fz).is_err()
            || env.set_float_array_region(&out_flux_arr, 0, &flux).is_err()
            || env.set_int_array_region(&out_pol_arr, 0, &pol).is_err()
        {
            clear_pending_exception(&env);
            return 0;
        }
        hits as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmLayout(
    env: JNIEnv,
    _class: JClass,
    out_arr: JIntArray,
) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut out = vec![0_i32; voxel_swarm::VOXEL_COUNT * voxel_swarm::LAYOUT_INTS_PER_VOXEL];
        let n = voxel_swarm::body_layout_uvs(&mut out);
        if jarray_len(&env, &out_arr) < out.len() {
            return 0;
        }
        if env.set_int_array_region(&out_arr, 0, &out).is_err() {
            clear_pending_exception(&env);
            return 0;
        }
        n as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmInit(
    env: JNIEnv,
    _class: JClass,
    entity_id: jint,
    player_x: jfloat,
    player_y: jfloat,
    player_z: jfloat,
    skin_rgb_arr: JIntArray,
) {
    let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let len = jarray_len(&env, &skin_rgb_arr).min(voxel_swarm::VOXEL_COUNT);
        let mut skin = vec![0_i32; len];
        if len > 0 && env.get_int_array_region(&skin_rgb_arr, 0, &mut skin).is_err() {
            clear_pending_exception(&env);
            skin.clear();
        }
        voxel_swarm::init_swarm(entity_id, player_x, player_y, player_z, &skin);
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmSetBlockPalette(
    env: JNIEnv,
    _class: JClass,
    entity_id: jint,
    block_rgb_arr: JIntArray,
) {
    let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let len = jarray_len(&env, &block_rgb_arr).min(voxel_swarm::CUBE_SLOTS);
        let mut pal = vec![0_i32; len];
        if len > 0 {
            if env.get_int_array_region(&block_rgb_arr, 0, &mut pal).is_ok() {
                voxel_swarm::set_block_palette(entity_id, &pal);
            } else {
                clear_pending_exception(&env);
            }
        }
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmStep(
    env: JNIEnv,
    _class: JClass,
    entity_id: jint,
    input_arr: JFloatArray,
    out_packed_arr: JFloatArray,
) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let total = voxel_swarm::VOXEL_COUNT * voxel_swarm::FLOATS_PER_VOXEL;
        if jarray_len(&env, &input_arr) < voxel_swarm::STEP_INPUTS || jarray_len(&env, &out_packed_arr) < total {
            return 0;
        }
        let mut input = [0.0_f32; voxel_swarm::STEP_INPUTS];
        if env.get_float_array_region(&input_arr, 0, &mut input).is_err() {
            clear_pending_exception(&env);
            return 0;
        }
        let mut out = vec![0.0_f32; total];
        let count = voxel_swarm::step_swarm(entity_id, &input, &mut out);
        if count > 0 && env.set_float_array_region(&out_packed_arr, 0, &out).is_err() {
            clear_pending_exception(&env);
            return 0;
        }
        count as jint
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmImpact(
    _env: JNIEnv,
    _class: JClass,
    entity_id: jint,
    strength: jfloat,
) {
    let _ = std::panic::catch_unwind(|| voxel_swarm::impact(entity_id, strength));
}

#[no_mangle]
pub extern "system" fn Java_com_secretfire_nativebridge_SecretFireJni_voxelSwarmRemove(
    _env: JNIEnv,
    _class: JClass,
    entity_id: jint,
) {
    let _ = std::panic::catch_unwind(|| voxel_swarm::remove_swarm(entity_id));
}


/// Test-only view of the translation markers: resolves ⟦key¦args⟧ with the mod's Turkish lang file,
/// so story tests keep asserting the wording a Turkish player reads.
#[cfg(test)]
pub(crate) mod test_l10n {
    use std::collections::HashMap;
    use std::sync::OnceLock;

    fn table() -> &'static HashMap<String, String> {
        static TABLE: OnceLock<HashMap<String, String>> = OnceLock::new();
        TABLE.get_or_init(|| {
            serde_json::from_str(include_str!("../../src/main/resources/assets/secretfire/lang/tr_tr.json"))
                .expect("tr_tr.json")
        })
    }

    pub(crate) fn tr(text: impl AsRef<str>) -> String {
        let chars: Vec<char> = text.as_ref().chars().collect();
        let mut out = String::new();
        let mut i = 0;
        while i < chars.len() {
            if chars[i] != '⟦' {
                out.push(chars[i]);
                i += 1;
                continue;
            }
            let mut depth = 0;
            let mut fields = vec![String::new()];
            while i < chars.len() {
                let c = chars[i];
                i += 1;
                if c == '⟦' {
                    depth += 1;
                    if depth == 1 {
                        continue;
                    }
                } else if c == '⟧' {
                    depth -= 1;
                    if depth == 0 {
                        break;
                    }
                } else if c == '¦' && depth == 1 {
                    fields.push(String::new());
                    continue;
                }
                fields.last_mut().expect("field").push(c);
            }
            let mut value = table().get(&fields[0]).unwrap_or_else(|| panic!("missing key {}", fields[0])).clone();
            for (n, arg) in fields.iter().skip(1).enumerate() {
                value = value.replace(&format!("%{}$s", n + 1), &tr(arg));
            }
            out.push_str(&value.replace("%%", "%"));
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn test_key(x: i32) -> FireKey {
        FireKey {
            dim_hash: 42,
            x,
            y: 64,
            z: 0,
        }
    }

    #[test]
    fn coal_awakens_fire_with_cosmic_stardust_horror_cues_and_live_nick() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(100);
        let cmds = handle_item_thrown(
            key, 7, "minecraft:coal", "player-123", "Metehan", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 102.0, 1.0,
        );

        assert!(cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 7 })));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::BeginTrance { player_uuid, duration_ticks }
            if player_uuid == "player-123" && *duration_ticks == -1
        )));
        let open_text = cmds
            .iter()
            .find_map(|c| match c {
                ModCommand::OpenCommunion { display_text, x, y, z, .. }
                if *x == 100 && *y == 64 && *z == 0 => Some(display_text.clone()),
                _ => None,
            })
            .expect("OpenCommunion should fire on coal awakening");

        let is_pool_line = |s: &str, nick: &str| -> bool {
            let resolved = crate::test_l10n::tr(&s);
            resolved == format!("Sesine uyandım, {nick}.")
                || resolved == "Uzun süre külün altında bekledim. Rüzgâr beni söndüremez."
                || resolved == "Ocağın başındasın. Söyleyeceğini söyle."
                || resolved == format!("Adın ateşe düştü, {nick}. Konuş.")
        };
        assert!(is_pool_line(&open_text, "Metehan"), "unexpected greeting: {open_text}");
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::CosmicGravityField { active: true, .. })));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::PlaySound { sound, .. }
            if sound == "minecraft:entity.warden.heartbeat"
        )));

        // Persistent communion must remain open indefinitely across hundreds of ticks (no auto-close timer)
        let mut saw_heartbeat = false;
        let mut saw_golden_cosmic_dust = false;
        let mut no_cold_confetti = true;
        for tick in 1..=350 {
            let tick_cmds = handle_fire_tick(
                key, 18000 + tick, false, false, 0, true, "player-123", "Gezgin",
                103.0, 64.0, 0.5, 0, 2.5,
            );
            assert!(!tick_cmds.iter().any(|c| matches!(c, ModCommand::ClearCosmicEffects { .. })));
            assert!(tick_cmds.iter().any(|c| matches!(c, ModCommand::CosmicGravityField { active: true, .. })));
            for c in &tick_cmds {
                if let ModCommand::SpawnDustTransition { from_rgb, .. } = c {
                    if *from_rgb == RGB_COSMIC_GOLD || *from_rgb == RGB_COSMIC_AMBER || *from_rgb == RGB_COSMIC_DEEP_AMBER || *from_rgb == RGB_STAR_IVORY {
                        saw_golden_cosmic_dust = true;
                    } else {
                        no_cold_confetti = false;
                    }
                }
                if matches!(c, ModCommand::SpawnParticle { .. }) {
                    no_cold_confetti = false;
                }
                if matches!(c, ModCommand::PlaySound { sound, .. } if sound == "minecraft:entity.warden.heartbeat") {
                    saw_heartbeat = true;
                }
            }
        }
        assert!(saw_golden_cosmic_dust);
        assert!(no_cold_confetti);
        assert!(saw_heartbeat);

        // Explicitly closing Communion cleanly ends persistent trance and returns fire to Awakened
        let close_cmds = handle_communion_close(key, "player-123");
        assert!(close_cmds.iter().any(|c| matches!(
            c,
            ModCommand::BeginTrance { duration_ticks: 0, .. }
        )));
        assert!(close_cmds.iter().any(|c| matches!(c, ModCommand::ClearCosmicEffects { x: 100, y: 64, z: 0 })));

        // Right-clicking an Awakened fire reopens Communion with rotated original line
        let reopen_cmds = handle_right_click_fire(key, "player-123", "Gezgin", 18400);
        assert!(reopen_cmds.iter().any(|c| matches!(
            c,
            ModCommand::BeginTrance { duration_ticks: -1, .. }
        )));
        let reopened_text = reopen_cmds
            .iter()
            .find_map(|c| match c {
                ModCommand::OpenCommunion { display_text, .. } => Some(display_text.clone()),
                _ => None,
            })
            .expect("right-click on awakened fire should reopen Communion");
        assert!(is_pool_line(&reopened_text, "Gezgin"), "reopened: {}", crate::test_l10n::tr(&reopened_text));
        assert_ne!(open_text.replace("Metehan", ""), reopened_text.replace("Gezgin", ""));
    }

    #[test]
    fn divination_offerings_compute_compass_direction_distance_and_clean_beam() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(300);
        let cmds = handle_item_thrown(
            key, 11, "minecraft:amethyst_shard", "player-123", "Metehan", 18000,
            false, false, 0, true, 240.0, -30.0, -240.0, 302.0, 1.0,
        );

        assert!(cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 11 })));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("kuzeydoğu") && crate::test_l10n::tr(&display_text).contains("339 adım") && crate::test_l10n::tr(&display_text).contains("Uzun bir yürüyüş")
        )));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::PlaySound { sound, .. }
            if sound == "minecraft:entity.warden.heartbeat"
        )));

        let tick_cmds = handle_fire_tick(
            key, 18001, false, false, 0, true, "player-123", "Metehan",
            302.0, 64.0, 1.0, 0, 2.0,
        );
        assert!(tick_cmds.iter().any(|c| matches!(
            c,
            ModCommand::SpawnDustTransition { from_rgb, to_rgb, scale, .. }
            if (*from_rgb == RGB_WHITE_STAR || *from_rgb == RGB_WARM_GOLD)
                && (*to_rgb == RGB_STAR_IVORY || *to_rgb == RGB_WARM_GOLD)
                && (*scale - SPARK_SCALE).abs() < 0.01
        )));
        assert!(!tick_cmds.iter().any(|c| matches!(
            c,
            ModCommand::SpawnParticle { particle, .. }
            if particle == "minecraft:end_rod" || particle == "minecraft:lava"
        )));

        let pearl_cmds = handle_item_thrown(
            test_key(310), 12, "minecraft:ender_pearl", "player-123", "Metehan", 18000,
            false, false, 0, true, 0.0, 0.0, 150.0, 312.0, 1.0,
        );
        assert!(pearl_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("güney") && crate::test_l10n::tr(&display_text).contains("150 adım")
        )));

        let lapis_cmds = handle_item_thrown(
            test_key(320), 13, "minecraft:lapis_lazuli", "player-123", "Metehan", 18000,
            false, false, 0, true, -30.0, -10.0, 0.0, 322.0, 1.0,
        );
        assert!(lapis_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("batı") && crate::test_l10n::tr(&display_text).contains("30 adım") && crate::test_l10n::tr(&display_text).contains("Hemen bastığın taşın altında sayılır")
        )));
    }

    #[test]
    fn tainted_offering_rebukes_but_never_starts_the_trial() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(400);
        let cmds = handle_item_thrown(
            key, 15, "minecraft:rotten_flesh", "player-456", "Metehan", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 403.5, 0.5,
        );

        assert!(cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 15 })));
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::KnockbackPlayer { .. })));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("Karartı Tortusu") && crate::test_l10n::tr(&display_text).contains("Metehan")
        )));
        // Ateşin İmtihanı is reserved for the Eldur finale.
        assert!(!cmds.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { .. })));
    }

    fn finale_trial_query(key: FireKey, uuid: &str, world_time: i64, player_x: f64) -> Vec<ModCommand> {
        handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Metehan",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 80,
            world_time,
            question: "__PRESET_TRIAL__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x,
            player_z: 0.5,
        })
    }

    /// Starts the finale with Main Hearth lit and the seal in hand, then restores the shared flag.
    fn start_finale_trial(key: FireKey, uuid: &str, player_x: f64) -> Vec<ModCommand> {
        let _ = handle_item_thrown(
            key, 16, "minecraft:coal", uuid, "Metehan", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, player_x, 0.5,
        );
        state::set_rift_seal_held(uuid, true);
        state::set_main_hearth_rekindled(true);
        let cmds = finale_trial_query(key, uuid, 18010, player_x);
        state::set_main_hearth_rekindled(false);
        state::set_rift_seal_held(uuid, false);
        cmds
    }

    #[test]
    fn eldur_trial_spawn_names_the_paying_player() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(560);
        let uuid = "player-pays-seal";
        let cmds = start_finale_trial(key, uuid, 562.0);
        // Java takes the Yarık Mührü from this player, not from whoever stands nearest.
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::SpawnTrialEnemies { player_uuid, .. } if player_uuid == uuid
        )));
    }

    #[test]
    fn eldur_trial_needs_the_rift_seal() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(480);
        let uuid = "player-no-seal";
        let _ = handle_item_thrown(
            key, 17, "minecraft:coal", uuid, "Metehan", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 482.0, 0.5,
        );
        state::set_rift_seal_held(uuid, false);
        let cmds = finale_trial_query(key, uuid, 18010, 482.0);
        assert!(!cmds.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { .. })));
        assert!(cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if crate::test_l10n::tr(&display_text).contains("Henüz değil") || crate::test_l10n::tr(&display_text).contains("Yarık Mührü")
        )));
    }

    #[test]
    fn eldur_trial_victory_frees_eldur_and_rolls_the_credits() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(500);
        let uuid = "player-finale";
        let start = start_finale_trial(key, uuid, 502.0);
        assert!(start.iter().any(|c| matches!(c, ModCommand::CommunionReply { close_screen: true, .. })));
        assert!(start.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { count: 1, .. })));

        // A stale "0 enemies" right after the start must never count as a win, and Eldur alive keeps it going.
        for i in 0..(TRIAL_MIN_TICKS_BEFORE_VICTORY - 1) {
            let enemies = if i < 5 { 0 } else { 1 };
            let tick = handle_fire_tick(
                key, 18011 + i as i64, false, false, 0, true, uuid, "Metehan",
                503.0, 64.0, 0.5, enemies, 4.0,
            );
            assert!(!tick.iter().any(|c| matches!(c, ModCommand::BeginFinale { .. })));
        }

        let win = handle_fire_tick(
            key, 18100, false, false, 0, true, uuid, "Metehan",
            503.0, 64.0, 0.5, 0, 4.0,
        );
        assert!(win.iter().any(|c| matches!(
            c,
            ModCommand::BeginFinale { player_uuid } if player_uuid == uuid
        )));
        assert!(win.iter().any(|c| matches!(
            c,
            ModCommand::GrantGrace { player_uuid, duration_ticks }
            if player_uuid == uuid && *duration_ticks == GRACE_DURATION_TICKS
        )));
        assert!(win.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text) == "Zırh soğudu, Metehan. Komutan özgür. Ateş hattı artık tamam."
        )));
        assert!(state::is_tyrant_defeated(uuid));

        // The finale only happens once.
        state::set_rift_seal_held(uuid, true);
        let again = finale_trial_query(key, uuid, 18200, 502.0);
        state::set_rift_seal_held(uuid, false);
        assert!(!again.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { .. })));
    }

    #[test]
    fn eldur_trial_ends_without_penalty_when_player_leaves_the_arena() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(520);
        let uuid = "player-retreat";
        let start = start_finale_trial(key, uuid, 522.0);
        assert!(start.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { count: 1, .. })));
        let bond_before = get_bond_score(uuid);

        let fail_cmds = handle_fire_tick(
            key, 18012, false, false, 0, false, uuid, "Metehan",
            570.0, 64.0, 0.5, 1, TRIAL_MAX_DISTANCE + 5.0,
        );
        assert!(fail_cmds.iter().any(|c| matches!(c, ModCommand::WithdrawTrial { x: 520, y: 64, z: 0 })));
        // Retrying right away must work: the fire is still awake.
        let _ = handle_right_click_fire(key, uuid, "Metehan", 18200);
        state::set_rift_seal_held(uuid, true);
        state::set_main_hearth_rekindled(true);
        let retry = finale_trial_query(key, uuid, 18210, 522.0);
        state::set_main_hearth_rekindled(false);
        state::set_rift_seal_held(uuid, false);
        assert!(retry.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { .. })));
        assert!(fail_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("imtihandan çekildin")
        )));
        assert!(!fail_cmds.iter().any(|c| matches!(c, ModCommand::BeginFinale { .. })));
        assert_eq!(get_bond_score(uuid), bond_before);
        assert!(!state::is_tyrant_defeated(uuid));
    }

    #[test]
    fn cosmic_gravity_field_persists_until_close_and_dialogue_engine_responds() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(700);
        let _ = handle_item_thrown(
            key, 31, "minecraft:coal", "player-orb", "Metehan", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 702.0, 0.5,
        );

        // Verify Dormant fire right-click whispers to feed Coal first
        let dormant_cmds = handle_right_click_fire(test_key(705), "player-orb", "Metehan", 18000);
        assert!(dormant_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("Kömür")
        )));

        // Origin preset + low health awareness (< 35%) + rain awareness
        let origin_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: "player-orb",
            player_name: "Metehan",
            player_health: 5.0,
            player_max_health: 20.0,
            health_ratio: 0.25,
            is_raining: true,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18000,
            question: "__PRESET_ORIGIN__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 702.0,
            player_z: 0.5,
        });
        assert!(origin_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if !display_text.is_empty() && !crate::test_l10n::tr(&display_text).contains("Anor") && !crate::test_l10n::tr(&display_text).contains("...")
        )));

        // Freeform diamond/ore keyword emits directional guidance beam & close-range phrasing (< 40 steps)
        let ore_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: "player-orb",
            player_name: "Metehan",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18000,
            question: "Bana elmas madenlerini göster",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint { found: true, dx: 0.0, dy: -45.0, dz: -25.0 },
            player_x: 702.0,
            player_z: 0.5,
        });
        assert!(ore_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if crate::test_l10n::tr(&display_text).contains("kuzey")
                && crate::test_l10n::tr(&display_text).contains("25 adım")
                && (crate::test_l10n::tr(&display_text).contains("bastığın taşın")
                    || crate::test_l10n::tr(&display_text).contains("değeceksin")
                    || crate::test_l10n::tr(&display_text).contains("Çok yakında"))
        )));
        assert!(ore_cmds.iter().any(|c| matches!(c, ModCommand::SpawnDustTransition { .. })));

        // Close clears persistent trance & gravity cleanly
        let close_cmds = handle_communion_close(key, "player-orb");
        assert!(close_cmds.iter().any(|c| matches!(
            c,
            ModCommand::BeginTrance { duration_ticks: 0, .. }
        )));
        assert!(close_cmds.iter().any(|c| matches!(c, ModCommand::ClearCosmicEffects { x: 700, y: 64, z: 0 })));
        assert!(close_cmds.iter().any(|c| matches!(c, ModCommand::CosmicGravityField { active: false, .. })));

        // Reopen & trigger Trial via preset/keyword
        let _ = handle_right_click_fire(key, "player-orb", "Metehan", 18100);
        let trial_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: "player-orb",
            player_name: "Metehan",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18105,
            question: "İMTİHAN başlat!",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 702.0,
            player_z: 0.5,
        });
        // Ateşin İmtihanı is the gated finale: without a lit Main Hearth and a Yarık Mührü it only explains.
        assert!(!trial_cmds.iter().any(|c| matches!(c, ModCommand::SpawnTrialEnemies { .. })));
        assert!(trial_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if crate::test_l10n::tr(&display_text).contains("Henüz değil") || crate::test_l10n::tr(&display_text).contains("Yarık Mührü")
        )));

        // Dedicated checks for far stronghold, ancient city, grace, darkness, staff states & leave
        let talk_key = test_key(710);
        let _ = handle_item_thrown(
            talk_key, 32, "minecraft:coal", "player-talk", "Kaya", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 712.0, 0.5,
        );

        let stronghold_cmds = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18010,
            question: "kale ve geçit nerede?",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint { found: true, dx: 220.0, dy: -20.0, dz: 0.0 },
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(stronghold_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if crate::test_l10n::tr(&display_text).contains("doğu")
                && crate::test_l10n::tr(&display_text).contains("220 adım")
                && (crate::test_l10n::tr(&display_text).contains("Uzun bir yürüyüş") || crate::test_l10n::tr(&display_text).contains("Uzakta"))
        )));

        let city_cmds = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18020,
            question: "antik kent sırrı",
            ancient_city: TargetHint { found: true, dx: -100.0, dy: -40.0, dz: 100.0 },
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(city_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if crate::test_l10n::tr(&display_text).contains("güneybatı") && crate::test_l10n::tr(&display_text).contains("141 adım")
        )));

        let grace_query = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18030,
            question: "Bana güç ve lütuf ver",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(grace_query.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            // İlk Bağ now comes from the bond, not from the (finale-only) trial.
            if crate::test_l10n::tr(&display_text).contains("İlk Bağ") || crate::test_l10n::tr(&display_text).contains("iyileş") || crate::test_l10n::tr(&display_text).contains("yaranı")
        )));

        let dark_query = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18040,
            question: "karanlık ve gölge izi ne fısıldar?",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(dark_query.iter().any(|c| matches!(
            c,
            ModCommand::PlaySound { sound, .. } if sound == "minecraft:entity.warden.heartbeat"
        )));

        let freeform_query = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18050,
            question: "Rüzgarlar bugün soğuk esiyor",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(freeform_query.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { display_text, close_screen: false, .. }
            if !display_text.is_empty() && !crate::test_l10n::tr(&display_text).contains("...")
        )));

        let leave_query = handle_communion_query(CommunionContext {
            key: talk_key,
            player_uuid: "player-talk",
            player_name: "Kaya",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18060,
            question: "Artık ayrılmalıyım",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 712.0,
            player_z: 0.5,
        });
        assert!(leave_query.iter().any(|c| matches!(
            c,
            ModCommand::CommunionReply { close_screen: true, .. }
        )));
        assert!(leave_query.iter().any(|c| matches!(
            c,
            ModCommand::BeginTrance { duration_ticks: 0, .. }
        )));
    }

    #[test]
    fn bond_memory_tracks_penalties_redemption_and_ember_bearer_grace() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = state::test_memory_lock();
        let key = test_key(850);
        let uuid = "player-bond-test";
        set_bond_score(uuid, 0);

        // Awaken with coal (+5)
        let _ = handle_item_thrown(
            key, 50, "minecraft:coal", uuid, "Bora", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 852.0, 0.5,
        );
        assert_eq!(get_bond_score(uuid), 5);

        // Throw sculk (-20 -> -15, Bitter threshold)
        let _ = handle_item_thrown(
            key, 51, "minecraft:sculk", uuid, "Bora", 18010,
            false, false, 0, false, 0.0, 0.0, 0.0, 852.0, 0.5,
        );
        assert_eq!(get_bond_score(uuid), -15);

        {
            let mut map = registry().lock().unwrap();
            map.get_mut(&key).unwrap().phase = EmberPhase::Awakened;
        }
        let bitter_click = handle_right_click_fire(key, uuid, "Bora", 18020);
        assert!(!bitter_click.iter().any(|c| matches!(c, ModCommand::OpenCommunion { .. })));
        assert!(bitter_click.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("Karartı Tortusu")
        )));

        // Redeem with Gold Ingot -> resets bond_score to 0
        let redeem_cmds = handle_item_thrown(
            key, 52, "minecraft:gold_ingot", uuid, "Bora", 18030,
            false, false, 0, false, 0.0, 0.0, 0.0, 852.0, 0.5,
        );
        assert_eq!(get_bond_score(uuid), 0);
        assert!(redeem_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("Altının arı ışığı")
        )));

        set_bond_score(uuid, 65);
        let _ = handle_item_thrown(
            key, 53, "minecraft:ender_pearl", uuid, "Bora", 18040,
            false, false, 0, false, 0.0, 0.0, 0.0, 852.0, 0.5,
        );
        assert_eq!(get_bond_score(uuid), 75);

        let bearer_open = handle_right_click_fire(key, uuid, "Bora", 18050);
        assert!(bearer_open.iter().any(|c| matches!(
            c,
            ModCommand::OpenCommunion { display_text, bond_score, .. }
            if *bond_score >= 70 && crate::test_l10n::tr(&display_text).contains("Bora")
        )));

        let armor_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Bora",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 75,
            world_time: 18060,
            question: "__PRESET_EQUIP_GRACE__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 852.0,
            player_z: 0.5,
        });
        assert!(armor_cmds.iter().any(|c| matches!(
            c,
            ModCommand::GrantWhiteFlameGrace { duration_ticks: 12000, .. }
        )));

        // Save and reload memory snapshot round-trip
        let tmp_path = std::env::temp_dir().join("secretfire_memory_test.json");
        let path_str = tmp_path.to_string_lossy().to_string();
        assert!(save_memory_file(&path_str));
        set_bond_score(uuid, 0);
        assert_eq!(get_bond_score(uuid), 0);
        assert!(load_memory_file(&path_str));
        assert_eq!(get_bond_score(uuid), 75);
        let _ = std::fs::remove_file(tmp_path);
    }

    #[test]
    fn dialogue_engine_deduplicates_history_handles_repeats_and_reacts_to_lantern_and_rain() {
        let _state_guard = crate::state::test_state_lock();
        let key = test_key(950);
        let uuid = "player-smart-dialogue";
        let _ = handle_item_thrown(
            key, 70, "minecraft:coal", uuid, "Deniz", 18000,
            false, false, 0, false, 0.0, 0.0, 0.0, 952.0, 0.5,
        );

        let reply_of = |cmds: &[ModCommand]| -> String {
            let raw_reply_of = |cmds: &[ModCommand]| -> String {
            cmds.iter()
                .find_map(|c| match c {
                    ModCommand::CommunionReply { display_text, .. } => Some(display_text.clone()),
                    _ => None,
                })
                .expect("expected CommunionReply")
            };
            crate::test_l10n::tr(raw_reply_of(cmds))
        };

        // Repeat tracking: 1st -> normal, 2nd -> notice repeat, 3rd -> stern warning
        let r1 = reply_of(&handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18010,
            question: "__PRESET_ORIGIN__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        }));
        let r2 = reply_of(&handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18020,
            question: "__PRESET_ORIGIN__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        }));
        let r3 = reply_of(&handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18030,
            question: "__PRESET_ORIGIN__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        }));
        assert_ne!(r1, r2);
        assert_ne!(r2, r3);
        assert!(r3.contains("Üçüncü") || r3.contains("Üç defa") || r3.contains("üç kere"));

        // Switching to lantern_state -1 -> explains Seyyar Fener recipe
        let lantern_none_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: false,
            lantern_state: -1,
            is_remote: false,
            bond_score: 5,
            world_time: 18040,
            question: "__PRESET_LANTERN_ACTION__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        });
        assert!(reply_of(&lantern_none_cmds).to_lowercase().contains("ametist"));

        // lantern_state 0 -> emits FillLantern & awaken_lantern advancement
        let lantern0_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: false,
            lantern_state: 0,
            is_remote: false,
            bond_score: 5,
            world_time: 18050,
            question: "__PRESET_LANTERN_ACTION__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        });
        assert!(lantern0_cmds.iter().any(|c| matches!(c, ModCommand::FillLantern { charge: 100, .. })));

        // lantern_state 2 -> replies already full without draining
        let lantern2_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: false,
            lantern_state: 2,
            is_remote: false,
            bond_score: 5,
            world_time: 18060,
            question: "__PRESET_LANTERN_ACTION__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        });
        assert!(!lantern2_cmds.iter().any(|c| matches!(c, ModCommand::FillLantern { .. })));

        // Rain + low health alternate topic check & history cap <= 12
        let _ = reply_of(&handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid,
            player_name: "Deniz",
            player_health: 4.0,
            player_max_health: 20.0,
            health_ratio: 0.20,
            is_raining: true,
            is_night: false,
            lantern_state: 2,
            is_remote: false,
            bond_score: 5,
            world_time: 18070,
            question: "selam",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 952.0,
            player_z: 0.5,
        }));

        let map = registry().lock().unwrap();
        let ember = map.get(&key).unwrap();
        assert!(ember.recent_dialogue_ids.len() <= EmberState::MAX_RECENT_DIALOGUES);
    }

    #[test]
    fn first_awakening_grants_codex_once_and_advancements_fire() {
        let _state_guard = crate::state::test_state_lock();
        let uuid = "codex-test-player-uuid-1";
        let key = test_key(1200);
        let first_cmds = handle_item_thrown(
            key,
            101,
            "minecraft:coal",
            uuid,
            "Ozan",
            1000,
            false,
            false,
            0,
            false,
            0.0,
            0.0,
            0.0,
            1202.0,
            0.5,
        );
        assert!(first_cmds.iter().any(|c| matches!(
            c,
            ModCommand::GiveCodex { player_uuid } if player_uuid == uuid
        )));
        assert!(first_cmds.iter().any(|c| matches!(
            c,
            ModCommand::GrantAdvancement { player_uuid, advancement }
            if player_uuid == uuid && advancement == "root"
        )));

        let key2 = test_key(1210);
        let second_cmds = handle_altar_ignited(key2, uuid, "Ozan", true, 1020);
        assert!(!second_cmds.iter().any(|c| matches!(c, ModCommand::GiveCodex { .. })));
        assert!(second_cmds.iter().any(|c| matches!(
            c,
            ModCommand::GrantAdvancement { player_uuid, advancement }
            if player_uuid == uuid && advancement == "root"
        )));

        set_bond_score(uuid, 65);
        let gold_cmds = handle_item_thrown(
            key2,
            102,
            "minecraft:gold_ingot",
            uuid,
            "Ozan",
            1040,
            false,
            false,
            0,
            false,
            0.0,
            0.0,
            0.0,
            1212.0,
            0.5,
        );
        assert!(gold_cmds.iter().any(|c| matches!(
            c,
            ModCommand::GrantAdvancement { player_uuid, advancement }
            if player_uuid == uuid && advancement == "ember_bearer"
        )));

        let temp_path = std::env::temp_dir().join("secretfire_codex_memory_test.json");
        let path_str = temp_path.to_string_lossy().to_string();
        assert!(save_memory_file(&path_str));
        let json_raw = std::fs::read_to_string(&temp_path).expect("saved memory json");
        assert!(json_raw.contains("codex_granted"));
        assert!(json_raw.contains(uuid));
        let _ = std::fs::remove_file(&temp_path);
    }

    #[test]
    fn cosmic_vision_vow_choice_grants_bond_persists_and_shapes_dialogue() {
        let _state_guard = crate::state::test_state_lock();
        let uuid_p = "vow-test-protector-uuid";
        let uuid_s = "vow-test-seeker-uuid";
        let uuid_w = "vow-test-wanderer-uuid";
        let key = test_key(1300);

        let first_cmds = handle_item_thrown(
            key, 201, "minecraft:coal", uuid_p, "Alper", 2000,
            false, false, 0, false, 0.0, 0.0, 0.0, 1302.0, 0.5,
        );
        assert!(first_cmds.iter().any(|c| matches!(
            c,
            ModCommand::StartCosmicVision { player_uuid, open_communion_after: true, .. }
            if player_uuid == uuid_p
        )));

        let key_repeat = test_key(1310);
        let repeat_awaken = handle_altar_ignited(key_repeat, uuid_p, "Alper", true, 2020);
        assert!(!repeat_awaken.iter().any(|c| matches!(c, ModCommand::StartCosmicVision { .. })));
        assert!(repeat_awaken.iter().any(|c| matches!(c, ModCommand::BeginTrance { duration_ticks: -1, .. })));
        assert!(repeat_awaken.iter().any(|c| matches!(c, ModCommand::OpenCommunion { remote: false, .. })));

        // Choice 1 -> protector (+3 bond)
        let before_p = get_bond_score(uuid_p);
        let c1 = handle_cosmic_vision_choice(key, uuid_p, 1, 2030, false);
        assert_eq!(get_cosmic_vow(uuid_p), "protector");
        assert_eq!(get_bond_score(uuid_p), before_p + 3);
        assert!(c1.iter().any(|c| matches!(
            c,
            ModCommand::OpenCommunion { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("Ak Siper elinde daha uzun")
        )));

        // Choice 2 -> seeker (+3 bond)
        let before_s = get_bond_score(uuid_s);
        let c2 = handle_cosmic_vision_choice(key, uuid_s, 2, 2040, false);
        assert_eq!(get_cosmic_vow(uuid_s), "seeker");
        assert_eq!(get_bond_score(uuid_s), before_s + 3);
        assert!(c2.iter().any(|c| matches!(
            c,
            ModCommand::OpenCommunion { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("silik satırları senden saklanmaz")
        )));

        // Choice 3 -> wanderer (+1 bond)
        let before_w = get_bond_score(uuid_w);
        let c3 = handle_cosmic_vision_choice(key, uuid_w, 3, 2050, false);
        assert_eq!(get_cosmic_vow(uuid_w), "wanderer");
        assert_eq!(get_bond_score(uuid_w), before_w + 1);
        assert!(c3.iter().any(|c| matches!(
            c,
            ModCommand::OpenCommunion { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("ısını korumaya çalışırım")
        )));

        // Origin preset triggers StartCosmicVision
        let origin_cmds = handle_communion_query(CommunionContext {
            key,
            player_uuid: uuid_p,
            player_name: "Alper",
            player_health: 20.0,
            player_max_health: 20.0,
            health_ratio: 1.0,
            is_raining: false,
            is_night: true,
            lantern_state: -1,
            is_remote: false,
            bond_score: get_bond_score(uuid_p),
            world_time: 2060,
            question: "__PRESET_ORIGIN__",
            ancient_city: TargetHint::none(),
            stronghold: TargetHint::none(),
            valuable_ore: TargetHint::none(),
            player_x: 1302.0,
            player_z: 0.5,
        });
        assert!(origin_cmds.iter().any(|c| matches!(
            c,
            ModCommand::StartCosmicVision { player_uuid, existing_vow, .. }
            if player_uuid == uuid_p && existing_vow == "protector"
        )));

        let temp_path = std::env::temp_dir().join("secretfire_vow_memory_test.json");
        let path_str = temp_path.to_string_lossy().to_string();
        assert!(save_memory_file(&path_str));
        let json_raw = std::fs::read_to_string(&temp_path).expect("saved vow memory json");
        assert!(json_raw.contains("cosmic_vow"));
        assert!(json_raw.contains(uuid_p));
        assert!(json_raw.contains("protector"));
        let _ = std::fs::remove_file(&temp_path);
    }

    #[test]
    fn spark_shower_probability_dawn_meteor_and_raw_star_iron_forging() {
        let _state_guard = crate::state::test_state_lock();
        // Verify statistical probabilities (~18% baseline vs ~25% when max bond >= 50)
        let mut hits_base = 0;
        let mut hits_high = 0;
        for seed in 1u64..=10_000 {
            if world::roll_spark_shower_probability(seed, 0) {
                hits_base += 1;
            }
            if world::roll_spark_shower_probability(seed, 50) {
                hits_high += 1;
            }
        }
        assert!((1600..=2000).contains(&hits_base), "base hits out of range: {hits_base}");
        assert!((2300..=2700).contains(&hits_high), "high bond hits out of range: {hits_high}");

        // Force start + 1000-tick meteor cycle + dawn termination at 23000
        let test_dim = 987654321i64;
        let start_cmds = world::force_start_spark_shower(test_dim, 13000);
        assert!(start_cmds.iter().any(|c| matches!(c, ModCommand::SparkShowerState { active: true })));
        assert!(world::is_spark_shower_active(test_dim));

        let meteor_cmds = world::tick_world_night(test_dim, 13080, 13080, true, 0, true);
        assert!(meteor_cmds.iter().any(|c| matches!(c, ModCommand::SpawnMeteorite)));

        let dawn_cmds = world::tick_world_night(test_dim, 23000, 23000, true, 0, true);
        assert!(dawn_cmds.iter().any(|c| matches!(c, ModCommand::SparkShowerState { active: false })));
        assert!(!world::is_spark_shower_active(test_dim));

        // Raw star iron thrown into awakened fire converts into star_iron_ingot
        let key = test_key(1450);
        handle_item_thrown(
            key, 301, "minecraft:coal", "star-forge-player", "Ozan", 13500,
            false, false, 0, false, 0.0, 0.0, 0.0, 1452.0, 0.5,
        );
        let forge_cmds = handle_item_thrown(
            key, 302, "secretfire:raw_star_iron", "star-forge-player", "Ozan", 13520,
            false, false, 0, false, 0.0, 0.0, 0.0, 1452.0, 0.5,
        );
        assert!(forge_cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 302 })));
        assert!(forge_cmds.iter().any(|c| matches!(
            c,
            ModCommand::SpawnItemDrop { item_id, count: 1, .. }
            if item_id == "secretfire:star_iron_ingot"
        )));
        assert!(get_star_iron_forged("star-forge-player") >= 1);
    }

    #[test]
    fn spark_shower_dusk_window_rolls_once_even_when_tick_13000_skipped() {
        let _state_guard = crate::state::test_state_lock();
        // Ensures dusk window (13000..=13020) triggers at most once per day even if exact tick 13000 is skipped.
        let mut selected_seed_dim = None;
        for candidate in 10_000_000i64..10_000_200 {
            let day_index = 2i64;
            let world_time = day_index * TICKS_PER_DAY + 13007;
            let seed = (world_time as u64)
                ^ (candidate as u64).wrapping_mul(0x9E3779B97F4A7C15)
                ^ ((day_index as u64).wrapping_mul(0xD1B54A32D192ED03));
            if world::roll_spark_shower_probability(seed, 50) {
                selected_seed_dim = Some((candidate, world_time));
                break;
            }
        }
        let (test_dim, world_time) = selected_seed_dim.expect("should find triggering seed within 200 tries");
        let cmds = world::tick_world_night(test_dim, world_time, 13007, true, 50, true);
        assert!(cmds.iter().any(|c| matches!(c, ModCommand::SparkShowerState { active: true })));
        assert!(world::is_spark_shower_active(test_dim));
    }

    #[test]
    fn contextual_opening_greeting_reacts_to_injury_lantern_storm_vow_tyrant_and_never_repeats() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = state::test_memory_lock();
        let mut ember = EmberState::default();

        // 1. Injured (< 35%) gets healing/sanctuary greeting and never repeats back-to-back
        let g1 = crate::test_l10n::tr(dialogue::select_contextual_opening_greeting(
            &mut ember,
            &dialogue::OpeningContext {
                player_uuid: "ctx-player-1",
                player_name: "Kaan",
                health_ratio: 0.22,
                lantern_charge: 80,
                is_night: false,
                is_raining: false,
                cosmic_vow: String::new(),
                tyrant_defeated: false,
                bond_score: 10,
                world_time: 1000,
            },
        ));
        let g2 = crate::test_l10n::tr(dialogue::select_contextual_opening_greeting(
            &mut ember,
            &dialogue::OpeningContext {
                player_uuid: "ctx-player-1",
                player_name: "Kaan",
                health_ratio: 0.22,
                lantern_charge: 80,
                is_night: false,
                is_raining: false,
                cosmic_vow: String::new(),
                tyrant_defeated: false,
                bond_score: 10,
                world_time: 1020,
            },
        ));
        assert_ne!(g1, g2, "consecutive injured openings must not repeat the same line");

        // 2. Low lantern (< 15%) is detected when healthy
        let mut ember_l = EmberState::default();
        let low_l = crate::test_l10n::tr(dialogue::select_contextual_opening_greeting(
            &mut ember_l,
            &dialogue::OpeningContext {
                player_uuid: "ctx-player-2",
                player_name: "Kaan",
                health_ratio: 0.95,
                lantern_charge: 8,
                is_night: false,
                is_raining: false,
                cosmic_vow: String::new(),
                tyrant_defeated: false,
                bond_score: 15,
                world_time: 2000,
            },
        ));
        assert!(low_l.contains("Fener") || low_l.contains("fener") || low_l.contains("kafes"));

        // 3. Storm/rain, vow, and tyrant_defeated greetings
        let mut ember_v = EmberState::default();
        let vow_line = crate::test_l10n::tr(dialogue::select_contextual_opening_greeting(
            &mut ember_v,
            &dialogue::OpeningContext {
                player_uuid: "ctx-player-3",
                player_name: "Kaan",
                health_ratio: 1.0,
                lantern_charge: 90,
                is_night: true,
                is_raining: false,
                cosmic_vow: "protector".to_string(),
                tyrant_defeated: true,
                bond_score: 75,
                world_time: 15000,
            },
        ));
        assert!(
            crate::test_l10n::tr(&vow_line).contains("Ak Siper")
                || crate::test_l10n::tr(&vow_line).contains("Koruyucu")
                || crate::test_l10n::tr(&vow_line).contains("Eldur")
                || crate::test_l10n::tr(&vow_line).contains("ilk zırh")
                || crate::test_l10n::tr(&vow_line).contains("Ana Ocak"),
            "unexpected vow/prototip line: {vow_line}"
        );
    }

    #[test]
    fn opening_meteor_claims_once_and_persists() {
        let _state_guard = crate::state::test_state_lock();
        let first = try_claim_opening_meteor();
        let second = try_claim_opening_meteor();
        assert!(has_seen_opening_meteor());
        assert!(!second, "second opening meteor claim must never trigger again");
        let temp_path = std::env::temp_dir().join("secretfire_opening_meteor_test.json");
        let path_str = temp_path.to_string_lossy().to_string();
        if first {
            assert!(save_memory_file(&path_str));
            let json_raw = std::fs::read_to_string(&temp_path).expect("saved opening meteor json");
            assert!(json_raw.contains("\"opening_meteor_seen\": true"));
        }
        let _ = std::fs::remove_file(&temp_path);
    }

    #[test]
    fn divination_prophecies_differentiate_city_stronghold_ore_and_reject_banned_sounds() {
        let _state_guard = crate::state::test_state_lock();
        let pearl_cmds = handle_item_thrown(
            test_key(1600), 401, "minecraft:ender_pearl", "div-prophecy-uuid", "Eren", 18000,
            false, false, 0, true, 0.0, -24.0, 120.0, 1602.0, 1.0,
        );
        assert!(pearl_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("eski kale") && crate::test_l10n::tr(&display_text).contains("Derine inmen")
        )));

        let lapis_cmds = handle_item_thrown(
            test_key(1610), 402, "minecraft:lapis_lazuli", "div-prophecy-uuid", "Eren", 18000,
            false, false, 0, true, -24.0, -5.0, 0.0, 1612.0, 1.0,
        );
        assert!(lapis_cmds.iter().any(|c| matches!(
            c,
            ModCommand::CinematicWhisper { display_text, .. }
            if crate::test_l10n::tr(&display_text).contains("parlak cevher")
        )));

        let echo_cmds = handle_item_thrown(
            test_key(1620), 403, "minecraft:echo_shard", "div-prophecy-uuid", "Eren", 18010,
            false, false, 0, false, 0.0, 0.0, 0.0, 1622.0, 1.0,
        );
        assert!(echo_cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 403 })));
        assert!(echo_cmds.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { .. })));

        let blaze_cmds = handle_item_thrown(
            test_key(1630), 404, "minecraft:blaze_powder", "div-prophecy-uuid", "Eren", 18020,
            false, false, 0, false, 0.0, 0.0, 0.0, 1632.0, 1.0,
        );
        assert!(blaze_cmds.iter().any(|c| matches!(c, ModCommand::ConsumeItem { entity_id: 404 })));

        let banned = [
            "fire.ambient",
            "soul_escape",
            "blaze.shoot",
            "amethyst",
            "beacon",
            "note_block.bell",
        ];
        for cmd in pearl_cmds
            .iter()
            .chain(lapis_cmds.iter())
            .chain(echo_cmds.iter())
            .chain(blaze_cmds.iter())
        {
            if let ModCommand::PlaySound { sound, .. } = cmd {
                for b in banned {
                    assert!(
                        !sound.contains(b),
                        "banned sound emitted by Rust core: {sound}"
                    );
                }
            }
        }
    }

    #[test]
    fn rekindled_altars_deduplicate_unlock_records_and_persist_safely() {
        let _state_guard = crate::state::test_state_lock();
        // Use unique synthetic dimension to stay isolated from parallel tests
        let dim = "secretfire:test_hearth_dim";
        let uuid = "hearth-keeper-uuid-1";

        let before = crate::test_l10n::tr(altar::unlocked_records_json());
        assert!(before.contains("Soğuk taş. Henüz okunmadı."));

        let first = altar::rekindle_altar(dim, 120, 65, -40, uuid, 4000);
        assert!(first.newly_rekindled);
        assert!((1..=3).contains(&first.record_id));
        assert!(!first.commands.is_empty());

        for cmd in &first.commands {
            if let ModCommand::PlaySound { sound, .. } = cmd {
                assert!(
                    sound == "minecraft:entity.warden.heartbeat" || sound == "secretfire:ember_whisper",
                    "unexpected altar rekindle sound: {sound}"
                );
            }
        }

        // Duplicate activation at the exact same location must NOT re-trigger
        let dup = altar::rekindle_altar(dim, 120, 65, -40, uuid, 4100);
        assert!(!dup.newly_rekindled);
        assert!(dup.commands.is_empty());

        // Backward-compatible legacy JSON without Phase 1 fields must still deserialize cleanly
        let legacy_path = std::env::temp_dir().join("secretfire_legacy_mem_test.json");
        let legacy_json = r#"{ "bonds": { "legacy-u": 42 }, "opening_meteor_seen": true }"#;
        std::fs::write(&legacy_path, legacy_json).expect("write legacy json");
        let legacy_raw = std::fs::read_to_string(&legacy_path).expect("read legacy json");
        let parsed: serde_json::Value = serde_json::from_str(&legacy_raw).expect("valid json");
        assert_eq!(parsed["bonds"]["legacy-u"], 42);
        let _ = std::fs::remove_file(&legacy_path);
    }

    #[test]
    fn silence_eclipse_and_environmental_whispers_follow_story_and_sound_rules() {
        let _state_guard = crate::state::test_state_lock();
        dialogue::reset_whisper_tracker();
        let uuid = "silence-listener-uuid";

        // Low lantern (<20%) emits Silence weariness whisper with strictly allowed sounds
        let w_cmds = dialogue::poll_environmental_whisper(uuid, 12, true, false, 15000, false, 0.0, 64.0, 0.0);
        assert!(w_cmds.iter().any(|c| matches!(c, ModCommand::CinematicWhisper { .. })));
        for c in &w_cmds {
            if let ModCommand::PlaySound { sound, .. } = c {
                assert!(
                    sound == "minecraft:entity.warden.heartbeat" || sound == "secretfire:cosmic_hum",
                    "unexpected Silence whisper sound: {sound}"
                );
            }
        }

        // Eclipse snapshot starts dormant or active depending on shared test state; verify non-panicking tick & resolution
        let _snap = eclipse::get_eclipse_snapshot();
        let outcome = eclipse::tick_silence_eclipse(50000, uuid, 60, 10.0, 64.0, 10.0);
        assert!(outcome.state.required_altars == eclipse::ECLIPSE_REQUIRED_ALTARS);

        for rec in altar::all_records() {
            for forbidden in ["Tiran", "Vaelor", "Kaelen", "Nexus", "Aether", "Hükümdar", "Gaspçı"] {
                assert!(!rec.keeper_title.contains(forbidden) && !rec.body.contains(forbidden));
            }
        }
    }

    #[test]
    fn dead_earth_ascension_and_main_hearth_finale_persist_and_guide_player() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = state::test_memory_lock();
        let uuid = "dead-earth-bearer-uuid";
        state::set_ascension_unlocked(false);
        set_bond_score("stranger-save-check", 20);
        let cold_save_path = std::env::temp_dir().join("secretfire_locked_ascension_save_test.json");
        let cold_save_str = cold_save_path.to_string_lossy().to_string();
        assert!(
            save_memory_file(&cold_save_str),
            "save_memory_file must never deadlock when ascension_unlocked is false"
        );
        let saved_raw = std::fs::read_to_string(&cold_save_path).expect("saved json");
        assert!(saved_raw.contains("\"stranger-save-check\": 20"));
        let _ = std::fs::remove_file(&cold_save_path);

        state::set_ascension_unlocked(false);
        state::set_visited_dead_earth(false);
        state::set_watchman_defeated(false);
        state::set_main_hearth_rekindled(false);

        // Reaching BondTier >= 70 unlocks ascension automatically
        set_bond_score(uuid, 75);
        assert!(state::is_ascension_unlocked());

        let key = FireKey { dim_hash: 777, x: 10, y: 65, z: 10 };
        let mut ember = EmberState::default();
        let open_ctx = OpeningContext {
            player_uuid: uuid,
            player_name: "Gezgin",
            health_ratio: 1.0,
            lantern_charge: 80,
            is_night: true,
            is_raining: false,
            cosmic_vow: String::new(),
            tyrant_defeated: false,
            bond_score: 75,
            world_time: 18000,
        };
        let greeting = crate::test_l10n::tr(select_contextual_opening_greeting(&mut ember, &open_ctx));
        assert!(
            (crate::test_l10n::tr(&greeting).contains("maden sun") || crate::test_l10n::tr(&greeting).contains("bedel sun"))
                && crate::test_l10n::tr(&greeting).contains("Ana Ocak"),
            "Expected tribute guidance at bond >= 70, got: {greeting}"
        );

        let ask_cmds = evaluate_communion_query(
            &mut ember,
            &CommunionContext {
                key,
                player_uuid: uuid,
                player_name: "Gezgin",
                player_health: 20.0,
                player_max_health: 20.0,
                health_ratio: 1.0,
                is_raining: false,
                is_night: true,
                lantern_state: 2,
                is_remote: false,
                bond_score: 75,
                world_time: 18020,
                question: "Dokuzuncu Gezegen ve Ana Ocak nedir?",
                ancient_city: TargetHint::none(),
                stronghold: TargetHint::none(),
                valuable_ore: TargetHint::none(),
                player_x: 10.0,
                player_z: 10.0,
            },
        );
        let reply_text = ask_cmds
            .iter()
            .find_map(|c| match c {
                ModCommand::CommunionReply { display_text, .. } => Some(display_text.clone()),
                _ => None,
            })
            .expect("communion reply");
        let reply_text = crate::test_l10n::tr(&reply_text);
        assert!(
            reply_text.contains("Ölü Toprak") && reply_text.contains("maden ya da kalıntı sun"),
            "Unexpected Dokuzuncu Gezegen reply: {reply_text}"
        );

        let transit_cmds = handle_communion_query(CommunionContext {
                key,
                player_uuid: uuid,
                player_name: "Gezgin",
                player_health: 20.0,
                player_max_health: 20.0,
                health_ratio: 1.0,
                is_raining: false,
                is_night: true,
                lantern_state: 2,
                is_remote: false,
                bond_score: 75,
                world_time: 18040,
                question: "__PRESET_ORBITAL_TRANSIT__",
                ancient_city: TargetHint::none(),
                stronghold: TargetHint::none(),
                valuable_ore: TargetHint::none(),
                player_x: 10.0,
                player_z: 10.0,
            },
        );
        let opened_tribute = transit_cmds.iter().find_map(|c| match c {
            ModCommand::OpenFocusTribute { display_text, .. } => Some(display_text.clone()),
            _ => None,
        }).expect("OpenFocusTribute command");
        assert!(
            crate::test_l10n::tr(&opened_tribute).contains("değerli bir maden ya da kalıntı yakmam gerek")
                && !crate::test_l10n::tr(&opened_tribute).contains(';')
                && !crate::test_l10n::tr(&opened_tribute).contains('—')
        );

        // Rekindling Main Hearth unlocks finale dialogue and persists across JSON save/load
        state::set_visited_dead_earth(true);
        state::set_watchman_defeated(true);
        state::set_main_hearth_rekindled(true);

        let finale_path = std::env::temp_dir().join("secretfire_dead_earth_finale_test.json");
        let path_str = finale_path.to_string_lossy().to_string();
        assert!(save_memory_file(&path_str));
        state::set_main_hearth_rekindled(false);
        assert!(load_memory_file(&path_str));
        assert!(state::has_visited_dead_earth());
        assert!(state::is_watchman_defeated());
        assert!(state::is_main_hearth_rekindled());
        let _ = std::fs::remove_file(&finale_path);

        let mut finale_ember = EmberState::default();
        let finale_greeting = crate::test_l10n::tr(select_contextual_opening_greeting(&mut finale_ember, &open_ctx));
        assert!(
            finale_greeting.contains("Ana Ocak"),
            "Expected Main Hearth finale greeting, got: {finale_greeting}"
        );
        for forbidden in ["Kül Tiranı", "Vaelor", "Nexus", "Aether", "Boşluk Lordu", "Kadim Hükümdar"] {
            assert!(!greeting.contains(forbidden) && !finale_greeting.contains(forbidden) && !reply_text.contains(forbidden));
        }

        // Reset shared flags after test
        set_bond_score(uuid, 0);
        state::set_ascension_unlocked(false);
        state::set_visited_dead_earth(false);
        state::set_watchman_defeated(false);
        state::set_main_hearth_rekindled(false);
    }

    #[test]
    fn two_stage_tragic_narrative_and_tablet_persistence() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = state::test_memory_lock();
        state::clear_memory_registries();
        let uuid = "tragic-truth-uuid";
        set_bond_score(uuid, 78);
        state::set_visited_dead_earth(true);

        let key = FireKey { dim_hash: 909, x: 4, y: 70, z: 4 };
        let open_ctx = OpeningContext {
            player_uuid: uuid,
            player_name: "Gezgin",
            health_ratio: 1.0,
            lantern_charge: 90,
            is_night: true,
            is_raining: false,
            cosmic_vow: String::new(),
            tyrant_defeated: false,
            bond_score: 78,
            world_time: 21000,
        };

        // Stage 1: 0 tablets read -> Signal Silence suspicion without amnesia clichés
        let mut ember_early = EmberState::default();
        let g_early = crate::test_l10n::tr(select_contextual_opening_greeting(&mut ember_early, &open_ctx));
        assert!(
            g_early.contains("Ana Ocak cevap vermiyor") && g_early.contains("demir nabzı"),
            "With 0 tablets read, greeting must reflect Signal Silence suspicion, got: {g_early}"
        );

        // Stage 2: Read >= 3 tablets -> Secret Fire shifts quietly without spoiling the Watchman twist
        assert!(tablets::read_tablet(1, uuid).newly_discovered);
        assert!(tablets::read_tablet(2, uuid).newly_discovered);
        let t3 = tablets::read_tablet(3, uuid);
        assert!(t3.truth_awakened);
        let mut ember_truth = EmberState::default();
        let g_truth = crate::test_l10n::tr(select_contextual_opening_greeting(&mut ember_truth, &open_ctx));
        assert!(
            g_truth.contains("acele hüküm vermişim")
                && !g_truth.contains("O nabız yabancı değilmiş")
                && !g_truth.contains("gasp")
                && !g_truth.contains("ateşi boğuyor"),
            "After 3 tablets, greeting must shift subtly without spoiling twist or calling Watchman a usurper, got: {g_truth}"
        );

        // Verify legacy JSON backward-compatibility + new field round-trip persistence
        let legacy_path = std::env::temp_dir().join("secretfire_legacy_tablet_compat_test.json");
        let legacy_json = format!("{{\"bonds\": {{\"{uuid}\": 78}}, \"visited_dead_earth\": true}}");
        std::fs::write(&legacy_path, legacy_json).expect("write legacy json");
        let legacy_str = legacy_path.to_string_lossy().to_string();
        assert!(load_memory_file(&legacy_str));
        assert!(state::has_visited_dead_earth());
        assert_eq!(state::get_discovered_tablet_count(), 0);
        let _ = std::fs::remove_file(&legacy_path);

        // Kill Watchman before reading tablets -> watchman_killed_before_truth == true -> remorse dialogue
        state::set_watchman_defeated(true);
        assert!(state::is_watchman_killed_before_truth());
        assert!(tablets::read_tablet(4, uuid).remorse_triggered);
        let mut ember_remorse = EmberState::default();
        let g_remorse = crate::test_l10n::tr(select_contextual_opening_greeting(&mut ember_remorse, &open_ctx));
        assert!(
            g_remorse.contains("bizi bekliyormuş"),
            "Expected remorse greeting when Watchman killed before truth, got: {g_remorse}"
        );

        // Round-trip save/load preserves tablet list & observatory/foundry counts
        let obs = state::try_register_lit_observatory(altar::AltarLocation::new("secretfire:dead_earth", 10, 82, 90));
        assert_eq!(obs, Some(1));
        let roundtrip_path = std::env::temp_dir().join("secretfire_tablet_roundtrip_test.json");
        let roundtrip_str = roundtrip_path.to_string_lossy().to_string();
        assert!(save_memory_file(&roundtrip_str));
        state::clear_memory_registries();
        assert!(load_memory_file(&roundtrip_str));
        assert_eq!(state::get_discovered_tablets(), vec![4]);
        assert!(state::is_watchman_killed_before_truth());
        assert_eq!(state::get_lit_observatories(), 1);
        let _ = std::fs::remove_file(&roundtrip_path);

        for forbidden in ["Kül Tiranı", "Vaelor", "Nexus", "Aether", "Boşluk Lordu", "Kadim Hükümdar"] {
            assert!(!g_early.contains(forbidden) && !g_truth.contains(forbidden) && !g_remorse.contains(forbidden));
        }

        let _ = key;
        state::clear_memory_registries();
    }

    #[test]
    fn narrative_gap_closures_relay_pod_distant_pulse_sky_shield_and_hesitation_persist() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = state::test_memory_lock();
        state::clear_memory_registries();

        // 1. Check Tablet 2 mentions Mühendis / mavi dünya capsule launch
        let t2 = tablets::tablet_by_id(2).expect("tablet 2 exists");
        assert!(crate::test_l10n::tr(&t2.body).contains("Mühendis") && crate::test_l10n::tr(&t2.body).contains("Mavi Dünya'ya"));

        // 2. Check Pre-Record Tablet 0 unlocks separately and does not count as Dead Earth tablets
        let uuid = "midgame-envoy-uuid";
        set_bond_score(uuid, 32);
        assert!(state::try_claim_relay_pod_drop());
        assert!(!state::try_claim_relay_pod_drop());

        let t0 = tablets::read_tablet(0, uuid);
        assert!(t0.valid && t0.newly_discovered && !t0.truth_awakened);
        assert_eq!(t0.tablet_id, 0);
        assert_eq!(t0.discovered_count, 0);
        assert!(crate::test_l10n::tr(&t0.body).contains("Cilalı bazalt"));
        assert!(crate::test_l10n::tr(&t0.body).contains("yörünge çizgileri"));
        assert!(!state::knows_ninth_planet_truth());
        assert!(tablets::discovered_tablets_json().contains("\"id\":0"));

        // 2b. Asking directly about İşaret Rölesi after discovering Tablet 0 produces a silent "..." pause
        let key = FireKey { dim_hash: 808, x: 2, y: 65, z: 2 };
        let mut ember = EmberState::default();
        let relay_ask = evaluate_communion_query(
            &mut ember,
            &CommunionContext {
                key,
                player_uuid: uuid,
                player_name: "Deniz",
                player_health: 20.0,
                player_max_health: 20.0,
                health_ratio: 1.0,
                is_raining: false,
                is_night: true,
                lantern_state: 2,
                is_remote: false,
                bond_score: 38,
                world_time: 13990,
                question: "İşaret Rölesi nedir?",
                ancient_city: TargetHint::none(),
                stronghold: TargetHint::none(),
                valuable_ore: TargetHint::none(),
                player_x: 2.0,
                player_z: 2.0,
            },
        );
        let relay_reply = relay_ask
            .iter()
            .find_map(|c| match c {
                ModCommand::CommunionReply { display_text, .. } => Some(display_text.clone()),
                _ => None,
            })
            .unwrap_or_default();
        assert_eq!(relay_reply, "...");

        // 3. Check early/mid dialogues contain ZERO amnesia clichés or banned AI titles
        let open_mid = crate::test_l10n::tr(select_contextual_opening_greeting(
            &mut ember,
            &OpeningContext {
                player_uuid: uuid,
                player_name: "Deniz",
                health_ratio: 1.0,
                lantern_charge: 80,
                is_night: true,
                is_raining: false,
                cosmic_vow: String::new(),
                tyrant_defeated: false,
                bond_score: 38,
                world_time: 14000,
            },
        ));
        assert!(
            open_mid.contains("İşaret Rölesi") && open_mid.contains("Ana Ocak hâlâ cevap vermiyor"),
            "Expected relay milestone opening greeting, got: {open_mid}"
        );

        assert!(state::try_claim_distant_pulse());
        let open_pulse = crate::test_l10n::tr(select_contextual_opening_greeting(
            &mut ember,
            &OpeningContext {
                player_uuid: uuid,
                player_name: "Deniz",
                health_ratio: 1.0,
                lantern_charge: 80,
                is_night: true,
                is_raining: false,
                cosmic_vow: String::new(),
                tyrant_defeated: false,
                bond_score: 58,
                world_time: 14500,
            },
        ));
        assert!(
            open_pulse.contains("Ana Ocak cevap vermiyor") && open_pulse.contains("nabız"),
            "Expected distant pulse opening greeting, got: {open_pulse}"
        );

        let origin_mid = evaluate_communion_query(
            &mut ember,
            &CommunionContext {
                key,
                player_uuid: uuid,
                player_name: "Deniz",
                player_health: 20.0,
                player_max_health: 20.0,
                health_ratio: 1.0,
                is_raining: false,
                is_night: true,
                lantern_state: 2,
                is_remote: false,
                bond_score: 58,
                world_time: 14520,
                question: "__PRESET_ORIGIN__",
                ancient_city: TargetHint::none(),
                stronghold: TargetHint::none(),
                valuable_ore: TargetHint::none(),
                player_x: 2.0,
                player_z: 2.0,
            },
        );
        let origin_reply = origin_mid
            .iter()
            .find_map(|c| match c {
                ModCommand::CommunionReply { display_text, .. } => Some(display_text.clone()),
                _ => None,
            })
            .unwrap_or_default();

        for text in [&open_mid, &open_pulse, &origin_reply] {
            for amnesia_cliche in [
                "hafızam silindi",
                "hatırlamıyorum",
                "kopuk hafızam",
                "kırık hafızam",
                "yarım anılar",
                "hafızam eksik",
            ] {
                assert!(
                    !text.to_lowercase().contains(amnesia_cliche),
                    "Amnesia cliché '{amnesia_cliche}' leaked in: {text}"
                );
            }
            for banned in [
                "Kül Tiranı",
                "Vaelor",
                "Nexus",
                "Aether",
                "Boşluk Lordu",
                "Kadim İmparatorluk",
            ] {
                assert!(!text.contains(banned), "Banned cliché '{banned}' leaked in: {text}");
            }
        }

        // 4. Watchman hesitation flag & final whisper + persistence round-trip
        state::set_witnessed_watchman_hesitation(true);
        assert_eq!(
            crate::test_l10n::tr(tablets::watchman_final_whisper()),
            "Silahsız gelmiştin. Elimi durduramadım. Bağışla."
        );

        let roundtrip_path = std::env::temp_dir().join("secretfire_gap_closures_roundtrip.json");
        let roundtrip_str = roundtrip_path.to_string_lossy().to_string();
        assert!(save_memory_file(&roundtrip_str));
        state::clear_memory_registries();
        assert!(!state::is_relay_pod_dropped());
        assert!(!state::is_relay_tablet_discovered());
        assert!(!state::has_heard_distant_pulse());
        assert!(!state::has_witnessed_watchman_hesitation());

        assert!(load_memory_file(&roundtrip_str));
        assert!(state::is_relay_pod_dropped());
        assert!(state::is_relay_tablet_discovered());
        assert!(state::has_heard_distant_pulse());
        assert!(state::has_witnessed_watchman_hesitation());
        let _ = std::fs::remove_file(&roundtrip_path);

        state::clear_memory_registries();
    }
}
