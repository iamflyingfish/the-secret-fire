use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

/// 2x2x2 voxel cell 3D decaying thermal field for Planet 9 Thermotropic AI.
/// Zero-panic, bounded memory (MAX_CELLS), microsecond batch queries.
pub const CELL_SHIFT: i32 = 1; // 2x2x2 blocks per cell
pub const MAX_CELLS: usize = 4096;
pub const PRUNE_THRESHOLD: f32 = 0.03;

pub const SOURCE_TRAIL: u8 = 0;
pub const SOURCE_PLAYER_HOT: u8 = 1;
pub const SOURCE_HEATER_DECOY: u8 = 2;
pub const SOURCE_THERMAL_FLASH: u8 = 3;

#[derive(Clone, Copy, Debug)]
pub struct ThermalCell {
    pub cx: i32,
    pub cy: i32,
    pub cz: i32,
    pub heat: f32,
    pub source_kind: u8,
    pub last_tick: i64,
}

#[derive(Default)]
struct ThermalFieldState {
    cells: HashMap<u64, ThermalCell>,
}

static FIELD: OnceLock<Mutex<ThermalFieldState>> = OnceLock::new();

fn field_mutex() -> &'static Mutex<ThermalFieldState> {
    FIELD.get_or_init(|| Mutex::new(ThermalFieldState {
        cells: HashMap::with_capacity(512),
    }))
}

#[inline]
pub fn pack_cell_key(cx: i32, cy: i32, cz: i32) -> u64 {
    let ux = (cx as i64 & 0x3F_FFFF) as u64;
    let uy = (cy as i64 & 0xF_FFFF) as u64;
    let uz = (cz as i64 & 0x3F_FFFF) as u64;
    (ux << 42) | (uy << 22) | uz
}

#[inline]
pub fn world_to_cell(v: f64) -> i32 {
    (v.floor() as i32) >> CELL_SHIFT
}

#[inline]
pub fn cell_center(c: i32) -> f64 {
    ((c << CELL_SHIFT) as f64) + 1.0
}

pub fn reset_field() {
    let mut guard = field_mutex().lock().unwrap_or_else(|e| e.into_inner());
    guard.cells.clear();
}

pub fn deposit_batch(
    count: usize,
    xs: &[f64],
    ys: &[f64],
    zs: &[f64],
    heats: &[f32],
    kinds: &[i32],
    world_tick: i64,
) -> i32 {
    let len = count
        .min(xs.len())
        .min(ys.len())
        .min(zs.len())
        .min(heats.len())
        .min(kinds.len());
    if len == 0 {
        return 0;
    }

    let mut guard = field_mutex().lock().unwrap_or_else(|e| e.into_inner());
    for i in 0..len {
        if !xs[i].is_finite() || !ys[i].is_finite() || !zs[i].is_finite() || !heats[i].is_finite() {
            continue;
        }
        let h = heats[i].clamp(0.0, 3.0);
        if h < PRUNE_THRESHOLD {
            continue;
        }
        let cx = world_to_cell(xs[i]);
        let cy = world_to_cell(ys[i]);
        let cz = world_to_cell(zs[i]);
        let kind = (kinds[i].clamp(0, 3)) as u8;
        let key = pack_cell_key(cx, cy, cz);

        if let Some(cell) = guard.cells.get_mut(&key) {
            if h >= cell.heat || kind >= cell.source_kind {
                cell.heat = (cell.heat * 0.35 + h).min(3.0).max(h);
                if kind >= cell.source_kind || h > cell.heat * 0.9 {
                    cell.source_kind = kind;
                }
            }
            cell.last_tick = world_tick;
        } else {
            if guard.cells.len() >= MAX_CELLS {
                prune_coldest_quarter(&mut guard.cells);
            }
            guard.cells.insert(
                key,
                ThermalCell {
                    cx,
                    cy,
                    cz,
                    heat: h,
                    source_kind: kind,
                    last_tick: world_tick,
                },
            );
        }
    }
    guard.cells.len() as i32
}

fn prune_coldest_quarter(cells: &mut HashMap<u64, ThermalCell>) {
    if cells.is_empty() {
        return;
    }
    // Evict exactly the coldest quarter (at least one cell), ordered by (heat, key). A heat cutoff
    // would wipe the whole map when many cells share the same heat.
    let mut order: Vec<(f32, u64)> = cells.iter().map(|(k, c)| (c.heat, *k)).collect();
    order.sort_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(&b.1)));
    let evict = (order.len() / 4).max(1);
    for (_, key) in order.into_iter().take(evict) {
        cells.remove(&key);
    }
}

pub fn decay_and_prune(world_tick: i64, decay_factor: f32) -> i32 {
    let mut guard = field_mutex().lock().unwrap_or_else(|e| e.into_inner());
    // A NaN factor would turn every heat into NaN and wipe the whole field: skip the decay instead.
    if !decay_factor.is_finite() {
        return guard.cells.len() as i32;
    }
    let factor = decay_factor.clamp(0.50, 0.999);
    guard.cells.retain(|_, c| {
        if world_tick > c.last_tick {
            c.heat *= factor;
        }
        c.heat.is_finite() && c.heat >= PRUNE_THRESHOLD
    });
    guard.cells.len() as i32
}

/// Queries hottest perceived thermal cell within each agent's range.
/// Score weights heat / (1 + dist * 0.09) so nearby strong decoys cleanly beat distant faint trails.
pub fn query_batch(
    agent_count: usize,
    ax: &[f64],
    ay: &[f64],
    az: &[f64],
    aranges: &[f32],
    out_tx: &mut [f64],
    out_ty: &mut [f64],
    out_tz: &mut [f64],
    out_heat: &mut [f32],
    out_kind: &mut [i32],
) -> i32 {
    let len = agent_count
        .min(ax.len())
        .min(ay.len())
        .min(az.len())
        .min(aranges.len())
        .min(out_tx.len())
        .min(out_ty.len())
        .min(out_tz.len())
        .min(out_heat.len())
        .min(out_kind.len());
    if len == 0 {
        return 0;
    }

    let guard = field_mutex().lock().unwrap_or_else(|e| e.into_inner());
    if guard.cells.is_empty() {
        for i in 0..len {
            out_heat[i] = 0.0;
            out_kind[i] = -1;
        }
        return 0;
    }

    let mut hits = 0_i32;
    for i in 0..len {
        let px = ax[i];
        let py = ay[i];
        let pz = az[i];
        if !px.is_finite() || !py.is_finite() || !pz.is_finite() || !aranges[i].is_finite() {
            out_heat[i] = 0.0;
            out_kind[i] = -1;
            continue;
        }
        let range = (aranges[i] as f64).max(1.0);
        let range_sq = range * range;

        let mut best_score = 0.0_f32;
        let mut best_heat = 0.0_f32;
        let mut best_kind = -1_i32;
        let mut bx = px;
        let mut by = py;
        let mut bz = pz;

        for cell in guard.cells.values() {
            let cx = cell_center(cell.cx);
            let cy = cell_center(cell.cy);
            let cz = cell_center(cell.cz);
            let dx = cx - px;
            let dy = cy - py;
            let dz = cz - pz;
            let dist_sq = dx * dx + dy * dy + dz * dz;
            if dist_sq > range_sq {
                continue;
            }
            let dist = dist_sq.sqrt() as f32;
            let decoy_bonus = if cell.source_kind == SOURCE_HEATER_DECOY { 1.18 } else { 1.0 };
            let score = (cell.heat * decoy_bonus) / (1.0 + dist * 0.09);
            if score > best_score {
                best_score = score;
                best_heat = cell.heat;
                best_kind = cell.source_kind as i32;
                bx = cx;
                by = cy;
                bz = cz;
            }
        }

        out_tx[i] = bx;
        out_ty[i] = by;
        out_tz[i] = bz;
        out_heat[i] = best_heat;
        out_kind[i] = best_kind;
        if best_kind >= 0 {
            hits += 1;
        }
    }
    hits
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn coldest_quarter_prune_keeps_three_quarters_even_when_heats_are_equal() {
        let mut cells: HashMap<u64, ThermalCell> = HashMap::new();
        for i in 0..100_i32 {
            cells.insert(
                pack_cell_key(i, 0, 0),
                ThermalCell { cx: i, cy: 0, cz: 0, heat: 1.0, source_kind: 0, last_tick: 0 },
            );
        }
        prune_coldest_quarter(&mut cells);
        assert_eq!(cells.len(), 75);
        // A single cell is still pruned (map never stays full forever).
        let mut one: HashMap<u64, ThermalCell> = HashMap::new();
        one.insert(1, ThermalCell { cx: 0, cy: 0, cz: 0, heat: 2.0, source_kind: 0, last_tick: 0 });
        prune_coldest_quarter(&mut one);
        assert!(one.is_empty());
    }

    #[test]
    fn thermal_decay_and_decoy_priority_work() {
        reset_field();
        let active = deposit_batch(
            2,
            &[10.0, 14.0],
            &[64.0, 64.0],
            &[10.0, 10.0],
            &[0.55, 1.85],
            &[SOURCE_TRAIL as i32, SOURCE_HEATER_DECOY as i32],
            100,
        );
        assert_eq!(active, 2);

        let mut tx = [0.0; 1];
        let mut ty = [0.0; 1];
        let mut tz = [0.0; 1];
        let mut heat = [0.0; 1];
        let mut kind = [-1; 1];
        let hits = query_batch(
            1,
            &[12.0],
            &[64.0],
            &[10.0],
            &[20.0],
            &mut tx,
            &mut ty,
            &mut tz,
            &mut heat,
            &mut kind,
        );
        assert_eq!(hits, 1);
        assert_eq!(kind[0], SOURCE_HEATER_DECOY as i32);
        assert!(heat[0] >= 1.80);

        // Decay ~30 seconds (150 steps at 4-tick cadence with 0.965 factor -> 0.965^150 < 0.005)
        let mut remaining = active;
        for step in 1..=160 {
            remaining = decay_and_prune(100 + step * 4, 0.965);
        }
        assert_eq!(remaining, 0);
    }

    #[test]
    fn nan_and_infinity_inputs_are_safely_ignored() {
        reset_field();
        let active = deposit_batch(
            2,
            &[f64::NAN, f64::INFINITY],
            &[64.0, 64.0],
            &[0.0, 0.0],
            &[f32::NAN, 2.0],
            &[1, 2],
            10,
        );
        assert_eq!(active, 0);
        let mut tx = [0.0; 1];
        let mut ty = [0.0; 1];
        let mut tz = [0.0; 1];
        let mut heat = [0.0; 1];
        let mut kind = [-1; 1];
        let hits = query_batch(1, &[f64::NAN], &[64.0], &[0.0], &[f32::NAN], &mut tx, &mut ty, &mut tz, &mut heat, &mut kind);
        assert_eq!(hits, 0);
        assert_eq!(kind[0], -1);
    }
}
