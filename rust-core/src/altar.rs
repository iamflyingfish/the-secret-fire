use serde::{Deserialize, Serialize};

use crate::commands::ModCommand;
use crate::state::{
    adjust_bond_score, get_rekindled_count, get_unlocked_records, try_register_rekindled_altar,
};
use crate::{push_sound, push_whisper_cmd, RGB_COSMIC_GOLD, RGB_STAR_IVORY};

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct AltarLocation {
    pub dimension: String,
    pub x: i32,
    pub y: i32,
    pub z: i32,
}

impl AltarLocation {
    pub fn new(dimension: impl Into<String>, x: i32, y: i32, z: i32) -> Self {
        Self {
            dimension: dimension.into(),
            x,
            y,
            z,
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct AltarRecord {
    pub id: u8,
    pub keeper_title: &'static str,
    pub body: &'static str,
}

#[derive(Debug, Clone, Serialize)]
pub struct UnlockedRecordView {
    pub id: u8,
    pub keeper_title: &'static str,
    pub body: &'static str,
    pub unlocked: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct AltarRekindleOutcome {
    pub newly_rekindled: bool,
    pub record_id: u8,
    pub keeper_title: String,
    pub subtitle: String,
    pub total_rekindled: usize,
    pub bond_score: i32,
    pub commands: Vec<ModCommand>,
}

pub const RECORD_COUNT: usize = 3;

pub static ALTAR_RECORDS: [AltarRecord; RECORD_COUNT] = [
    AltarRecord {
        id: 1,
        keeper_title: "⟦secretfire.altar.t001⟧",
        body: "⟦secretfire.altar.t002⟧",
    },
    AltarRecord {
        id: 2,
        keeper_title: "⟦secretfire.altar.t003⟧",
        body: "⟦secretfire.altar.t004⟧",
    },
    AltarRecord {
        id: 3,
        keeper_title: "⟦secretfire.altar.t005⟧",
        body: "⟦secretfire.altar.t006⟧",
    },
];

pub fn all_records() -> &'static [AltarRecord] {
    &ALTAR_RECORDS
}

pub fn record_by_id(id: u8) -> Option<&'static AltarRecord> {
    ALTAR_RECORDS.iter().find(|r| r.id == id)
}

/// Registers an ancient hearth as rekindled if it has not been lit before,
/// unlocking the next keeper record cleanly without duplicate rewards.
pub fn rekindle_altar(
    dimension: &str,
    x: i32,
    y: i32,
    z: i32,
    player_uuid: &str,
    _world_time: i64,
) -> AltarRekindleOutcome {
    let dim_clean = if dimension.trim().is_empty() {
        "minecraft:overworld".to_string()
    } else {
        dimension.trim().to_string()
    };
    let loc = AltarLocation::new(dim_clean, x, y, z);

    let Some(record_id) = try_register_rekindled_altar(loc) else {
        let total = get_rekindled_count();
        let bond = crate::state::get_bond_score(player_uuid);
        return AltarRekindleOutcome {
            newly_rekindled: false,
            record_id: 0,
            keeper_title: String::new(),
            subtitle: String::new(),
            total_rekindled: total,
            bond_score: bond,
            commands: Vec::new(),
        };
    };

    let bond = if !player_uuid.trim().is_empty() {
        adjust_bond_score(player_uuid, 12)
    } else {
        0
    };
    let total = get_rekindled_count();
    let rec = record_by_id(record_id).unwrap_or(&ALTAR_RECORDS[0]);

    let fx = x as f64 + 0.5;
    let fy = y as f64 + 0.9;
    let fz = z as f64 + 0.5;
    let mut cmds = Vec::new();
    push_sound(&mut cmds, "minecraft:entity.warden.heartbeat", fx, fy, fz, 0.92, 0.78);
    push_sound(&mut cmds, "secretfire:ember_whisper", fx, fy, fz, 0.78, 0.95);

    for i in 0..8 {
        let ang = (i as f64 / 8.0) * std::f64::consts::TAU;
        cmds.push(ModCommand::SpawnDustTransition {
            from_rgb: RGB_STAR_IVORY,
            to_rgb: RGB_COSMIC_GOLD,
            scale: 0.42,
            x: fx + ang.cos() * 0.45,
            y: fy + 0.15,
            z: fz + ang.sin() * 0.45,
            vx: ang.cos() * 0.04,
            vy: 0.06,
            vz: ang.sin() * 0.04,
        });
    }

    let subtitle = format!("⟦secretfire.altar.rekindled¦{}¦{}⟧", rec.keeper_title, rec.body);
    if !player_uuid.trim().is_empty() {
        push_whisper_cmd(&mut cmds, player_uuid, subtitle.clone(), fx, fy, fz, 12, 92, 24);
    }

    AltarRekindleOutcome {
        newly_rekindled: true,
        record_id: rec.id,
        keeper_title: rec.keeper_title.to_string(),
        subtitle,
        total_rekindled: total,
        bond_score: bond,
        commands: cmds,
    }
}

pub fn unlocked_records_json() -> String {
    let unlocked = get_unlocked_records();
    let views: Vec<UnlockedRecordView> = ALTAR_RECORDS
        .iter()
        .map(|rec| {
            let is_open = unlocked.contains(&rec.id);
            UnlockedRecordView {
                id: rec.id,
                keeper_title: if is_open { rec.keeper_title } else { "⟦secretfire.altar.t007⟧" },
                body: if is_open {
                    rec.body
                } else {
                    "⟦secretfire.altar.t008⟧"
                },
                unlocked: is_open,
            }
        })
        .collect();
    serde_json::to_string(&views).unwrap_or_else(|_| "[]".to_string())
}
