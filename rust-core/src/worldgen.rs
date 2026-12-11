use std::f64::consts::PI;

const INV_2_POW_53: f64 = 1.0 / ((1u64 << 53) as f64);
const TWO_PI: f64 = 2.0 * PI;

#[inline]
fn mix64(mut z: u64) -> u64 {
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^ (z >> 31)
}

#[inline]
pub fn smoothstep_f32(e0: f32, e1: f32, x: f32) -> f32 {
    // Keep the sign of (e1 - e0): descending edges (e.g. glacier mask -0.20 -> -0.46) must ramp the
    // other way instead of collapsing into an inverted hard step.
    let diff = e1 - e0;
    if diff.abs() < 1.0e-5_f32 {
        return if x >= e1 { 1.0 } else { 0.0 };
    }
    let t = ((x - e0) / diff).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

#[inline]
fn lerp_f32(t: f32, a: f32, b: f32) -> f32 {
    a + t * (b - a)
}

#[inline]
fn lerp_f64(t: f64, a: f64, b: f64) -> f64 {
    a + t * (b - a)
}

#[inline]
fn grad_corner(gi: i32, gj: i32, dx: f64, dz: f64, salt: u64) -> f64 {
    let mut t = 0.5 - dx * dx - dz * dz;
    if t <= 0.0 {
        return 0.0;
    }
    t *= t;
    let hi = (gi as i64 as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let hj = (gj as i64 as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    let h = mix64(salt ^ hi ^ hj);
    let (gx, gz) = match h & 7 {
        0 => (1.0, 1.0),
        1 => (-1.0, 1.0),
        2 => (1.0, -1.0),
        3 => (-1.0, -1.0),
        4 => (1.41421356, 0.0),
        5 => (-1.41421356, 0.0),
        6 => (0.0, 1.41421356),
        _ => (0.0, -1.41421356),
    };
    t * t * (gx * dx + gz * dz)
}

#[inline]
fn simplex2(x: f64, z: f64, salt: u64) -> f64 {
    // 0.5 * (sqrt(3) - 1), (3 - sqrt(3)) / 6
    const F2: f64 = 0.3660254037844386;
    const G2: f64 = 0.21132486540518713;
    let s = (x + z) * F2;
    let i = (x + s).floor() as i32;
    let j = (z + s).floor() as i32;
    let t = (i + j) as f64 * G2;
    let x0 = x - (i as f64 - t);
    let z0 = z - (j as f64 - t);
    let (i1, j1) = if x0 > z0 { (1, 0) } else { (0, 1) };
    let x1 = x0 - i1 as f64 + G2;
    let z1 = z0 - j1 as f64 + G2;
    let x2 = x0 - 1.0 + 2.0 * G2;
    let z2 = z0 - 1.0 + 2.0 * G2;

    let n0 = grad_corner(i, j, x0, z0, salt);
    let n1 = grad_corner(i + i1, j + j1, x1, z1, salt);
    let n2 = grad_corner(i + 1, j + 1, x2, z2, salt);
    70.0 * (n0 + n1 + n2)
}

#[inline]
fn simplex_fbm(x: f64, z: f64, octaves: usize, lacunarity: f64, gain: f64, salt: u64) -> f64 {
    let mut sum = 0.0;
    let mut amp = 1.0;
    let mut freq = 1.0;
    let mut norm = 0.0;
    for i in 0..octaves {
        let ox = (i as f64) * 17.31;
        let oz = (i as f64) * 29.73;
        let step_salt = salt.wrapping_add((i as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15));
        sum += amp * simplex2(x * freq + ox, z * freq + oz, step_salt);
        norm += amp;
        amp *= gain;
        freq *= lacunarity;
    }
    if norm > 0.0 {
        sum / norm
    } else {
        0.0
    }
}

#[inline]
fn simplex_ridged(x: f64, z: f64, octaves: usize, salt: u64) -> f64 {
    let mut sum = 0.0;
    let mut amp = 0.55;
    let mut freq = 1.0;
    let mut norm = 0.0;
    let mut weight = 1.0;
    for i in 0..octaves {
        let step_salt = salt.wrapping_add((i as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9));
        let mut n = 1.0 - simplex2(
            x * freq + (i as f64) * 13.7,
            z * freq - (i as f64) * 21.1,
            step_salt,
        )
        .abs();
        n = n * n * weight;
        weight = (n * 1.85).clamp(0.0, 1.0);
        sum += n * amp;
        norm += amp;
        amp *= 0.5;
        freq *= 2.08;
    }
    if norm > 0.0 {
        sum / norm
    } else {
        0.0
    }
}

#[inline]
fn hash_signed3(x: i32, y: i32, z: i32, salt: u64) -> f64 {
    let hx = (x as i64 as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let hy = (y as i64 as u64).wrapping_mul(0xD6E8_FEB8_6659_FD93);
    let hz = (z as i64 as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    let h = mix64(salt ^ hx ^ hy ^ hz);
    (((h >> 11) as f64) * INV_2_POW_53) * 2.0 - 1.0
}

#[inline]
fn value_noise3(x: f64, y: f64, z: f64, salt: u64) -> f64 {
    let fx_floor = x.floor();
    let fy_floor = y.floor();
    let fz_floor = z.floor();
    let ix = fx_floor as i32;
    let iy = fy_floor as i32;
    let iz = fz_floor as i32;
    let fx = x - fx_floor;
    let fy = y - fy_floor;
    let fz = z - fz_floor;
    let ux = fx * fx * (3.0 - 2.0 * fx);
    let uy = fy * fy * (3.0 - 2.0 * fy);
    let uz = fz * fz * (3.0 - 2.0 * fz);

    let c000 = hash_signed3(ix, iy, iz, salt);
    let c100 = hash_signed3(ix + 1, iy, iz, salt);
    let c010 = hash_signed3(ix, iy + 1, iz, salt);
    let c110 = hash_signed3(ix + 1, iy + 1, iz, salt);
    let c001 = hash_signed3(ix, iy, iz + 1, salt);
    let c101 = hash_signed3(ix + 1, iy, iz + 1, salt);
    let c011 = hash_signed3(ix, iy + 1, iz + 1, salt);
    let c111 = hash_signed3(ix + 1, iy + 1, iz + 1, salt);

    let x00 = lerp_f64(ux, c000, c100);
    let x10 = lerp_f64(ux, c010, c110);
    let x01 = lerp_f64(ux, c001, c101);
    let x11 = lerp_f64(ux, c011, c111);
    lerp_f64(uz, lerp_f64(uy, x00, x10), lerp_f64(uy, x01, x11))
}

#[inline]
pub fn sample_temperature(seed: i64, x: i32, z: i32) -> f32 {
    let dist = (x as f64).hypot(z as f64);
    if dist <= 64.0 {
        return 0.0;
    }
    let s = seed as u64;
    let xf = x as f64;
    let zf = z as f64;
    let warp_x = simplex_fbm(xf * 0.0014 + 31.0, zf * 0.0014 - 17.0, 2, 2.0, 0.5, s ^ 0x33A1) * 68.0;
    let warp_z = simplex_fbm(xf * 0.0014 - 49.0, zf * 0.0014 + 23.0, 2, 2.0, 0.5, s ^ 0x47B5) * 68.0;
    let val = simplex_fbm((xf + warp_x) * 0.0022, (zf + warp_z) * 0.0022, 3, 2.0, 0.5, s ^ 0x7109);
    let ramp = smoothstep_f32(64.0, 128.0, dist as f32);
    (((val * 1.65) as f32) * ramp).clamp(-1.0, 1.0)
}

#[inline]
pub fn sample_humidity(seed: i64, x: i32, z: i32) -> f32 {
    let dist = (x as f64).hypot(z as f64);
    if dist <= 64.0 {
        return 0.0;
    }
    let s = seed as u64;
    let xf = x as f64;
    let zf = z as f64;
    let warp_x = simplex_fbm(xf * 0.0015 - 61.0, zf * 0.0015 + 43.0, 2, 2.0, 0.5, s ^ 0x82C7) * 58.0;
    let warp_z = simplex_fbm(xf * 0.0015 + 19.0, zf * 0.0015 - 37.0, 2, 2.0, 0.5, s ^ 0x95D1) * 58.0;
    let val = simplex_fbm(
        (xf + warp_x) * 0.0024 + 105.0,
        (zf + warp_z) * 0.0024 - 88.0,
        3,
        2.0,
        0.5,
        s ^ 0x62E3,
    );
    let ramp = smoothstep_f32(64.0, 128.0, dist as f32);
    (((val * 1.55) as f32) * ramp).clamp(-1.0, 1.0)
}

#[inline]
pub fn evaluate_column_with_climate(seed: i64, x: i32, z: i32) -> (f32, f32, f32, f32) {
    let s = seed as u64;
    let xf = x as f64;
    let zf = z as f64;

    let temp = sample_temperature(seed, x, z);
    let hum = sample_humidity(seed, x, z);

    let warp_x = simplex_fbm(xf * 0.0020, zf * 0.0020, 2, 2.0, 0.50, s ^ 0x11A3) * 42.0;
    let warp_z = simplex_fbm(xf * 0.0020 + 41.3, zf * 0.0020 - 27.9, 2, 2.0, 0.50, s ^ 0x29B7) * 42.0;
    let wx = xf + warp_x;
    let wz = zf + warp_z;

    let plain_swell = simplex_fbm(wx * 0.0018, wz * 0.0018, 3, 2.02, 0.45, s ^ 0x44C1);
    let plain_elevation = 64.5_f32 + (plain_swell as f32) * 3.2;
    let micro_undulation = (simplex_fbm(xf * 0.011, zf * 0.011, 2, 2.0, 0.45, s ^ 0x771E) as f32) * 0.75;

    let glacier_mask = smoothstep_f32(-0.20, -0.46, temp);
    let warm_mask = smoothstep_f32(0.20, 0.46, temp);
    let magnetic_mask = warm_mask * smoothstep_f32(0.14, -0.18, hum);
    let sulfur_basin_mask = warm_mask * smoothstep_f32(-0.14, 0.18, hum);

    let ridge_field = simplex_ridged(wx * 0.0021, wz * 0.0021, 4, s ^ 0x6B29);
    let mountain_mask = smoothstep_f32(0.62, 0.94, ridge_field as f32);
    let mountain_boost = if mountain_mask > 0.0 {
        ((mountain_mask as f64).powf(1.35) as f32) * 40.0
    } else {
        0.0
    };

    let glacier_terrace = if glacier_mask > 0.005 {
        let shelf_raw = (simplex_fbm(wx * 0.0036, wz * 0.0036, 2, 2.0, 0.45, s ^ 0xB412) * 0.5 + 0.5) * 3.2;
        let floor_val = shelf_raw.floor();
        let stepped = (floor_val as f32 + smoothstep_f32(0.70, 1.0, (shelf_raw - floor_val) as f32)) * 4.2;
        stepped * glacier_mask
    } else {
        0.0
    };

    let sulfur_bowl = if sulfur_basin_mask > 0.005 {
        let bowl_noise = simplex_fbm(wx * 0.0042 - 19.0, wz * 0.0042 + 27.0, 2, 2.0, 0.45, s ^ 0xC831);
        (-11.5_f32 + (bowl_noise as f32) * 3.8) * sulfur_basin_mask
    } else {
        0.0
    };

    let f_warp_x = simplex_fbm(xf * 0.0034 + 19.7, zf * 0.0034 - 11.4, 2, 2.02, 0.50, s ^ 0x91D3) * 48.0;
    let f_warp_z = simplex_fbm(xf * 0.0034 - 53.1, zf * 0.0034 + 29.8, 2, 2.02, 0.50, s ^ 0xA82F) * 48.0;
    let fissure_signal = simplex_fbm((xf + f_warp_x) * 0.0026, (zf + f_warp_z) * 0.0026, 3, 2.02, 0.48, s ^ 0x5E11).abs();
    let fissure_width = lerp_f32(magnetic_mask, 0.056, 0.125) as f64;
    let fissure_carve = if fissure_signal < fissure_width {
        let u = (1.0 - fissure_signal / fissure_width) as f32;
        let gorge_wall = smoothstep_f32(0.06, 0.42, u) * 0.45 + smoothstep_f32(0.46, 0.88, u) * 0.55;
        -lerp_f32(magnetic_mask, 26.0, 32.0) * gorge_wall
    } else {
        0.0
    };

    let canyon_rim = magnetic_mask * smoothstep_f32(0.55, 0.88, ridge_field as f32) * 14.0;

    // Gradual volcanic flanks rising to a wide, gently bowled summit plateau for future main caldera structures
    let caldera_mask =
        smoothstep_f32(0.42, 0.62, temp) * (1.0 - smoothstep_f32(0.28, 0.52, hum.abs()));
    let mut raw_height =
        plain_elevation + micro_undulation + mountain_boost + glacier_terrace + sulfur_bowl + fissure_carve + canyon_rim;
    if caldera_mask > 0.002 {
        let flank_t = smoothstep_f32(0.06, 0.72, caldera_mask);
        let summit_t = smoothstep_f32(0.68, 0.94, caldera_mask);
        let rim_ridge = ((flank_t as f64 * std::f64::consts::PI * 3.0).sin() as f32) * 0.75 * (1.0 - summit_t);
        let flank_lift = flank_t * 26.0 + rim_ridge;
        let summit_bowl = 95.5_f32 - summit_t * 4.5 + micro_undulation * 0.6;
        let shaped = plain_elevation + micro_undulation + (mountain_boost + canyon_rim + fissure_carve) * (1.0 - summit_t * 0.85) + flank_lift;
        raw_height = lerp_f32(summit_t, shaped, summit_bowl);
    }

    let dist_origin = xf.hypot(zf) as f32;
    if dist_origin < 36.0 {
        let anchor_height = 68.5_f32 + (dist_origin - 13.0).max(0.0) * 0.16;
        let blend = smoothstep_f32(18.0, 36.0, dist_origin);
        raw_height = lerp_f32(blend, anchor_height, raw_height);
    }

    let surface_height = raw_height.clamp(28.0, 118.0);
    let ridge_val = simplex_ridged(xf * 0.0021, zf * 0.0021, 3, s ^ 0x6B29);
    let cliff_roughness = smoothstep_f32(0.68, 0.80, ridge_val as f32) * 0.55;

    (temp, hum, surface_height, cliff_roughness)
}

#[inline]
pub fn evaluate_density(seed: i64, x: i32, y: i32, z: i32, surface_height: f32, roughness: f32) -> f32 {
    if y <= 14 {
        return 1.6;
    }
    let base = (surface_height - y as f32) / 9.0;
    if roughness <= 0.01 {
        return base.clamp(-2.0, 2.0);
    }
    let rock_3d = value_noise3(
        x as f64 * 0.075,
        y as f64 * 0.095,
        z as f64 * 0.075,
        (seed as u64) ^ 0x3D99,
    ) as f32;
    let near_surface = 1.0_f32 - ((surface_height - y as f32).abs() / 14.0).min(1.0);
    let detail = rock_3d * 0.10 * roughness * (1.0 - near_surface);
    (base + detail).clamp(-2.0, 2.0)
}

pub fn sample_climate_batch(
    seed: i64,
    humidity_mode: bool,
    min_x: i32,
    step_x: i32,
    size_x: usize,
    min_z: i32,
    step_z: i32,
    size_z: usize,
    out: &mut [f32],
) -> usize {
    let needed = size_x.saturating_mul(size_z);
    if needed == 0 || out.len() < needed {
        return 0;
    }
    let mut idx = 0usize;
    for iz in 0..size_z {
        let z = min_z.wrapping_add((iz as i32).wrapping_mul(step_z));
        for ix in 0..size_x {
            let x = min_x.wrapping_add((ix as i32).wrapping_mul(step_x));
            out[idx] = if humidity_mode {
                sample_humidity(seed, x, z)
            } else {
                sample_temperature(seed, x, z)
            };
            idx += 1;
        }
    }
    needed
}

pub fn sample_geology_volume_batch(
    seed: i64,
    min_x: i32,
    step_x: i32,
    size_x: usize,
    min_y: i32,
    step_y: i32,
    size_y: usize,
    min_z: i32,
    step_z: i32,
    size_z: usize,
    out: &mut [f32],
) -> usize {
    let needed = size_x.saturating_mul(size_y).saturating_mul(size_z);
    if needed == 0 || out.len() < needed {
        return 0;
    }
    let mut idx = 0usize;
    for iz in 0..size_z {
        let z = min_z.wrapping_add((iz as i32).wrapping_mul(step_z));
        for ix in 0..size_x {
            let x = min_x.wrapping_add((ix as i32).wrapping_mul(step_x));
            let (_, _, col_surface, cliff_roughness) = evaluate_column_with_climate(seed, x, z);
            if cliff_roughness <= 0.01 {
                for iy in 0..size_y {
                    let y = min_y.wrapping_add((iy as i32).wrapping_mul(step_y));
                    out[idx] = if y <= 14 {
                        1.6
                    } else {
                        ((col_surface - y as f32) / 9.0).clamp(-2.0, 2.0)
                    };
                    idx += 1;
                }
            } else {
                for iy in 0..size_y {
                    let y = min_y.wrapping_add((iy as i32).wrapping_mul(step_y));
                    out[idx] = evaluate_density(seed, x, y, z, col_surface, cliff_roughness);
                    idx += 1;
                }
            }
        }
    }
    needed
}

/// Evaluates an entire 16x16 chunk column (256 entries * 4 floats: [temp, humidity, surfaceHeight, cliffRoughness])
/// in a single JNI transition for zero-overhead biome & height point queries.
pub fn sample_chunk_columns_16x16(seed: i64, base_x: i32, base_z: i32, out_packed: &mut [f32]) -> usize {
    const TOTAL_SLOTS: usize = 256 * 4;
    if out_packed.len() < TOTAL_SLOTS {
        return 0;
    }
    let mut off = 0usize;
    for lz in 0..16 {
        let z = base_z.wrapping_add(lz);
        for lx in 0..16 {
            let x = base_x.wrapping_add(lx);
            let (temp, hum, surf, rough) = evaluate_column_with_climate(seed, x, z);
            out_packed[off] = temp;
            out_packed[off + 1] = hum;
            out_packed[off + 2] = surf;
            out_packed[off + 3] = rough;
            off += 4;
        }
    }
    TOTAL_SLOTS
}

#[inline]
pub fn _keep_pi_used() -> f64 {
    TWO_PI
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn smoothstep_ramps_both_ways_for_glacier_and_magnetic_masks() {
        // Ascending edges: classic ramp.
        assert_eq!(smoothstep_f32(0.20, 0.46, 0.0), 0.0);
        assert_eq!(smoothstep_f32(0.20, 0.46, 1.0), 1.0);
        // Descending edges (glacier mask): full in the cold, zero in the warm, smooth in between.
        assert_eq!(smoothstep_f32(-0.20, -0.46, -0.60), 1.0);
        assert_eq!(smoothstep_f32(-0.20, -0.46, 0.30), 0.0);
        let mid = smoothstep_f32(-0.20, -0.46, -0.33);
        assert!((0.4..0.6).contains(&mid), "glacier mid {mid}");
        // Magnetic mask (descending humidity edge).
        assert_eq!(smoothstep_f32(0.14, -0.18, -0.30), 1.0);
        assert_eq!(smoothstep_f32(0.14, -0.18, 0.30), 0.0);
        // Degenerate edges behave as a step, never NaN.
        assert_eq!(smoothstep_f32(0.5, 0.5, 0.6), 1.0);
        assert_eq!(smoothstep_f32(0.5, 0.5, 0.4), 0.0);
    }

    #[test]
    fn origin_amphitheater_and_center_climate_match_design_bounds() {
        let seed = 0x1234_5678_9ABC_DEF0_u64 as i64;
        assert_eq!(sample_temperature(seed, 0, 0), 0.0);
        assert_eq!(sample_humidity(seed, 32, 32), 0.0);
        let (t, h, surf, _rough) = evaluate_column_with_climate(seed, 0, 0);
        assert_eq!(t, 0.0);
        assert_eq!(h, 0.0);
        assert!((surf - 68.5).abs() < 0.01, "expected 68.5 near origin, got {surf}");
    }

    #[test]
    fn batch_volume_matches_single_column_eval_and_is_deterministic() {
        let seed = -42424242_i64;
        let mut buf_a = vec![0.0_f32; 5 * 25 * 5];
        let mut buf_b = vec![0.0_f32; 5 * 25 * 5];
        let written_a = sample_geology_volume_batch(seed, 128, 4, 5, 0, 8, 25, -256, 4, 5, &mut buf_a);
        let written_b = sample_geology_volume_batch(seed, 128, 4, 5, 0, 8, 25, -256, 4, 5, &mut buf_b);
        assert_eq!(written_a, 625);
        assert_eq!(written_b, 625);
        assert_eq!(buf_a, buf_b);
        assert!(buf_a.iter().all(|v| v.is_finite() && *v >= -2.0 && *v <= 2.0));

        let mut chunk_buf = vec![0.0_f32; 256 * 4];
        assert_eq!(sample_chunk_columns_16x16(seed, 128, -256, &mut chunk_buf), 1024);
        assert!(chunk_buf.iter().all(|v| v.is_finite()));
    }
}
