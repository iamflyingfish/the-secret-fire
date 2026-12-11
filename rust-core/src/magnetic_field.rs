use std::sync::{Mutex, OnceLock};

/// Bounded 3D Magnetic Dipole Flux Solver for Planet 9 Magnetosphere & Ferric Physics.
/// Zero-panic, bounded node count (MAX_NODES), clamped anti-yeet acceleration output.
pub const MAX_NODES: usize = 256;
pub const MAX_ACCEL: f32 = 0.18;

#[derive(Clone, Copy, Debug)]
pub struct MagneticNode {
    pub x: f64,
    pub y: f64,
    pub z: f64,
    pub strength: f32,
    pub polarity: i8, // +1 = ATTRACT, -1 = REPEL
    pub radius: f32,
    pub expiry_tick: i64,
}

#[derive(Default)]
struct MagneticFieldState {
    nodes: Vec<MagneticNode>,
}

static MAG_FIELD: OnceLock<Mutex<MagneticFieldState>> = OnceLock::new();

fn mag_mutex() -> &'static Mutex<MagneticFieldState> {
    MAG_FIELD.get_or_init(|| Mutex::new(MagneticFieldState {
        nodes: Vec::with_capacity(64),
    }))
}

pub fn reset_field() {
    let mut guard = mag_mutex().lock().unwrap_or_else(|e| e.into_inner());
    guard.nodes.clear();
}

pub fn upsert_node(
    x: f64,
    y: f64,
    z: f64,
    strength: f32,
    polarity: i32,
    radius: f32,
    expiry_tick: i64,
) -> i32 {
    if !x.is_finite() || !y.is_finite() || !z.is_finite() || !strength.is_finite() || !radius.is_finite() {
        let guard = mag_mutex().lock().unwrap_or_else(|e| e.into_inner());
        return guard.nodes.len() as i32;
    }
    let pol: i8 = if polarity < 0 { -1 } else { 1 };
    let str_c = strength.clamp(0.05, 4.0);
    let rad_c = radius.clamp(2.0, 28.0);
    let mut guard = mag_mutex().lock().unwrap_or_else(|e| e.into_inner());

    for n in &mut guard.nodes {
        let dx = n.x - x;
        let dy = n.y - y;
        let dz = n.z - z;
        if dx * dx + dy * dy + dz * dz < 1.5 {
            n.strength = str_c;
            n.polarity = pol;
            n.radius = rad_c;
            n.expiry_tick = expiry_tick;
            return guard.nodes.len() as i32;
        }
    }

    if guard.nodes.len() >= MAX_NODES {
        guard.nodes.remove(0);
    }
    guard.nodes.push(MagneticNode {
        x,
        y,
        z,
        strength: str_c,
        polarity: pol,
        radius: rad_c,
        expiry_tick,
    });
    guard.nodes.len() as i32
}

pub fn prune_expired(world_tick: i64) -> i32 {
    let mut guard = mag_mutex().lock().unwrap_or_else(|e| e.into_inner());
    guard.nodes.retain(|n| n.expiry_tick > world_tick);
    guard.nodes.len() as i32
}

/// Evaluates net 3D magnetic force vector (fx, fy, fz), peak flux intensity, and dominant polarity
/// for a batch of entities (players, arrows, items, bosses).
pub fn query_forces_batch(
    count: usize,
    ex: &[f64],
    ey: &[f64],
    ez: &[f64],
    ferric_mass: &[f32],
    out_fx: &mut [f32],
    out_fy: &mut [f32],
    out_fz: &mut [f32],
    out_flux: &mut [f32],
    out_polarity: &mut [i32],
) -> i32 {
    let len = count
        .min(ex.len())
        .min(ey.len())
        .min(ez.len())
        .min(ferric_mass.len())
        .min(out_fx.len())
        .min(out_fy.len())
        .min(out_fz.len())
        .min(out_flux.len())
        .min(out_polarity.len());
    if len == 0 {
        return 0;
    }

    let guard = mag_mutex().lock().unwrap_or_else(|e| e.into_inner());
    if guard.nodes.is_empty() {
        for i in 0..len {
            out_fx[i] = 0.0;
            out_fy[i] = 0.0;
            out_fz[i] = 0.0;
            out_flux[i] = 0.0;
            out_polarity[i] = 0;
        }
        return 0;
    }

    let mut affected = 0_i32;
    for i in 0..len {
        if !ex[i].is_finite() || !ey[i].is_finite() || !ez[i].is_finite() || !ferric_mass[i].is_finite() {
            out_fx[i] = 0.0;
            out_fy[i] = 0.0;
            out_fz[i] = 0.0;
            out_flux[i] = 0.0;
            out_polarity[i] = 0;
            continue;
        }
        let mass = ferric_mass[i].clamp(0.0, 2.0);
        if mass <= 0.01 {
            out_fx[i] = 0.0;
            out_fy[i] = 0.0;
            out_fz[i] = 0.0;
            out_flux[i] = 0.0;
            out_polarity[i] = 0;
            continue;
        }
        let px = ex[i];
        let py = ey[i];
        let pz = ez[i];

        let mut fx = 0.0_f32;
        let mut fy = 0.0_f32;
        let mut fz = 0.0_f32;
        let mut peak_flux = 0.0_f32;
        let mut dom_pol = 0_i32;

        for node in &guard.nodes {
            let dx = (node.x - px) as f32;
            let dy = (node.y - py) as f32;
            let dz = (node.z - pz) as f32;
            let dist_sq = dx * dx + dy * dy + dz * dz;
            let max_r_sq = node.radius * node.radius;
            if dist_sq > max_r_sq || dist_sq < 0.04 {
                continue;
            }
            let dist = dist_sq.sqrt();
            let falloff = (1.0 - dist / node.radius).clamp(0.0, 1.0);
            let flux = node.strength * falloff * falloff;
            if flux > peak_flux {
                peak_flux = flux;
                dom_pol = node.polarity as i32;
            }
            let dir_sign = node.polarity as f32; // +1 pulls toward node, -1 pushes away
            let mag = (flux * 0.14 * mass).min(MAX_ACCEL);
            let inv_d = 1.0 / dist;
            fx += dx * inv_d * dir_sign * mag;
            fy += dy * inv_d * dir_sign * mag;
            fz += dz * inv_d * dir_sign * mag;
        }

        // Anti-yeet safety clamp on total acceleration magnitude
        let total_mag = (fx * fx + fy * fy + fz * fz).sqrt();
        if total_mag > MAX_ACCEL {
            let scale = MAX_ACCEL / total_mag;
            fx *= scale;
            fy *= scale;
            fz *= scale;
        }

        out_fx[i] = fx;
        out_fy[i] = fy;
        out_fz[i] = fz;
        out_flux[i] = peak_flux;
        out_polarity[i] = dom_pol;
        if peak_flux > 0.02 {
            affected += 1;
        }
    }
    affected
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn attract_repel_clamp_and_prune_work() {
        reset_field();
        assert_eq!(upsert_node(10.0, 64.0, 10.0, 2.0, 1, 12.0, 500), 1);

        let mut fx = [0.0; 1];
        let mut fy = [0.0; 1];
        let mut fz = [0.0; 1];
        let mut flux = [0.0; 1];
        let mut pol = [0; 1];
        let hits = query_forces_batch(
            1, &[6.0], &[64.0], &[10.0], &[1.0],
            &mut fx, &mut fy, &mut fz, &mut flux, &mut pol,
        );
        assert_eq!(hits, 1);
        assert!(fx[0] > 0.0, "ATTRACT should pull +X toward coil");
        assert!(fx[0] <= MAX_ACCEL + 1e-5);
        assert_eq!(pol[0], 1);

        // Flip polarity to REPEL (-1)
        assert_eq!(upsert_node(10.0, 64.0, 10.0, 2.0, -1, 12.0, 500), 1);
        query_forces_batch(
            1, &[6.0], &[64.0], &[10.0], &[1.0],
            &mut fx, &mut fy, &mut fz, &mut flux, &mut pol,
        );
        assert!(fx[0] < 0.0, "REPEL should push -X away from coil");
        assert_eq!(pol[0], -1);

        // Expiry pruning
        assert_eq!(prune_expired(501), 0);
    }

    #[test]
    fn nan_and_infinity_forces_never_corrupt_entities() {
        reset_field();
        assert_eq!(upsert_node(f64::NAN, 64.0, 0.0, f32::NAN, 1, 10.0, 500), 0);
        assert_eq!(upsert_node(10.0, 64.0, 10.0, 2.0, 1, 12.0, 500), 1);
        let mut fx = [1.0; 1];
        let mut fy = [1.0; 1];
        let mut fz = [1.0; 1];
        let mut flux = [1.0; 1];
        let mut pol = [1; 1];
        let hits = query_forces_batch(
            1, &[f64::NAN], &[64.0], &[10.0], &[f32::INFINITY],
            &mut fx, &mut fy, &mut fz, &mut flux, &mut pol,
        );
        assert_eq!(hits, 0);
        assert!(fx[0].is_finite() && fy[0].is_finite() && fz[0].is_finite());
        assert_eq!(fx[0], 0.0);
    }
}
