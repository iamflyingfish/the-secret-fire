use std::cell::RefCell;

const GRID_CELL_SIZE: f64 = 16.0;
const INV_CELL_SIZE: f64 = 1.0 / GRID_CELL_SIZE;
const BUCKET_COUNT: usize = 1024;
const BUCKET_MASK: usize = BUCKET_COUNT - 1;
/// Upper bound for a hunter's search radius in blocks (keeps the cell sweep small and finite).
const MAX_PROBE_RADIUS: f64 = 256.0;

struct GridScratch {
    heads: [i32; BUCKET_COUNT],
    next: Vec<i32>,
    cell_x: Vec<i32>,
    cell_z: Vec<i32>,
}

impl GridScratch {
    fn new() -> Self {
        Self {
            heads: [-1; BUCKET_COUNT],
            next: Vec::with_capacity(256),
            cell_x: Vec::with_capacity(256),
            cell_z: Vec::with_capacity(256),
        }
    }
}

thread_local! {
    static GRID_SCRATCH: RefCell<GridScratch> = RefCell::new(GridScratch::new());
}

#[inline]
fn hash_cell(cx: i32, cz: i32) -> usize {
    let h = ((cx as u32).wrapping_mul(0x9E37_79B1)) ^ ((cz as u32).wrapping_mul(0x85EB_CA6B));
    ((h ^ (h >> 16)) as usize) & BUCKET_MASK
}

/// Inserts all sound/vibration emitters into a fixed-bucket spatial hash grid and matches
/// each Seismic Hunter query in O(1) average neighborhood lookups with zero heap churn.
pub fn match_hunters_spatial_grid(
    hunter_count: usize,
    hunter_x: &[f64],
    hunter_y: &[f64],
    hunter_z: &[f64],
    hunter_range: &[f32],
    emitter_count: usize,
    emitter_x: &[f64],
    emitter_y: &[f64],
    emitter_z: &[f64],
    emitter_radius: &[f32],
    out_matched_emitter_idx: &mut [i32],
) -> i32 {
    let h_len = hunter_count
        .min(hunter_x.len())
        .min(hunter_y.len())
        .min(hunter_z.len())
        .min(hunter_range.len())
        .min(out_matched_emitter_idx.len());
    if h_len == 0 {
        return 0;
    }

    let e_len = emitter_count
        .min(emitter_x.len())
        .min(emitter_y.len())
        .min(emitter_z.len())
        .min(emitter_radius.len());

    if e_len == 0 {
        for slot in &mut out_matched_emitter_idx[..h_len] {
            *slot = -1;
        }
        return 0;
    }

    GRID_SCRATCH.with(|cell| {
        let mut grid = cell.borrow_mut();
        grid.heads.fill(-1);
        grid.next.resize(e_len, -1);
        grid.cell_x.resize(e_len, 0);
        grid.cell_z.resize(e_len, 0);

        let mut max_emitter_r = 0.0_f64;
        for ei in 0..e_len {
            let er = emitter_radius[ei] as f64;
            if er.is_finite() && er > max_emitter_r {
                max_emitter_r = er;
            }
            let cx = (emitter_x[ei] * INV_CELL_SIZE).floor() as i32;
            let cz = (emitter_z[ei] * INV_CELL_SIZE).floor() as i32;
            grid.cell_x[ei] = cx;
            grid.cell_z[ei] = cz;
            let bucket = hash_cell(cx, cz);
            grid.next[ei] = grid.heads[bucket];
            grid.heads[bucket] = ei as i32;
        }

        let mut matched_count = 0_i32;
        for hi in 0..h_len {
            let hx = hunter_x[hi];
            let hy = hunter_y[hi];
            let hz = hunter_z[hi];
            let hr = hunter_range[hi] as f64;
            // NaN/Infinity input or a huge radius must never turn the cell sweep below into a
            // near-endless loop that freezes the server tick.
            if !hx.is_finite() || !hy.is_finite() || !hz.is_finite() {
                out_matched_emitter_idx[hi] = -1;
                continue;
            }
            let probe_r = if hr.is_finite() && hr > 0.0 {
                max_emitter_r.min(hr)
            } else {
                max_emitter_r
            }
            .min(MAX_PROBE_RADIUS);

            if probe_r <= 0.0 {
                out_matched_emitter_idx[hi] = -1;
                continue;
            }

            let min_cx = ((hx - probe_r) * INV_CELL_SIZE).floor() as i32;
            let max_cx = ((hx + probe_r) * INV_CELL_SIZE).floor() as i32;
            let min_cz = ((hz - probe_r) * INV_CELL_SIZE).floor() as i32;
            let max_cz = ((hz + probe_r) * INV_CELL_SIZE).floor() as i32;

            let mut best_idx = -1_i32;
            let mut best_dist_sq = f64::INFINITY;

            for cx in min_cx..=max_cx {
                for cz in min_cz..=max_cz {
                    let bucket = hash_cell(cx, cz);
                    let mut ei = grid.heads[bucket];
                    while ei >= 0 {
                        let e_usize = ei as usize;
                        if grid.cell_x[e_usize] == cx && grid.cell_z[e_usize] == cz {
                            let er = emitter_radius[e_usize] as f64;
                            let limit = (if hr.is_finite() && hr > 0.0 { er.min(hr) } else { er }).min(MAX_PROBE_RADIUS);
                            if limit > 0.0 {
                                let dx = emitter_x[e_usize] - hx;
                                let dy = emitter_y[e_usize] - hy;
                                let dz = emitter_z[e_usize] - hz;
                                let dist_sq = dx * dx + dy * dy + dz * dz;
                                if dist_sq <= limit * limit && dist_sq < best_dist_sq {
                                    best_dist_sq = dist_sq;
                                    best_idx = ei;
                                }
                            }
                        }
                        ei = grid.next[e_usize];
                    }
                }
            }

            out_matched_emitter_idx[hi] = best_idx;
            if best_idx >= 0 {
                matched_count += 1;
            }
        }

        matched_count
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn infinite_or_nan_input_returns_quickly_without_endless_sweep() {
        let start = std::time::Instant::now();
        let mut out = [0_i32; 3];
        let matched = match_hunters_spatial_grid(
            3,
            &[0.0, f64::NAN, 10.0],
            &[64.0, 64.0, 64.0],
            &[0.0, 0.0, f64::INFINITY],
            &[0.0, 8.0, 8.0],
            2,
            &[1.0, 2.0],
            &[64.0, 64.0],
            &[1.0, 2.0],
            &[f32::INFINITY, f32::NAN],
            &mut out,
        );
        assert!(start.elapsed().as_millis() < 500, "sweep took too long");
        assert_eq!(out[1], -1);
        assert_eq!(out[2], -1);
        assert!(matched <= 1);
    }

    #[test]
    fn matches_nearest_emitter_within_radius_and_ignores_distant() {
        let hx = [0.0, 200.0, 12.0];
        let hy = [64.0, 64.0, 64.0];
        let hz = [0.0, 200.0, 12.0];
        let hr = [24.0_f32, 24.0, 24.0];

        let ex = [22.0, 5.0, 11.0];
        let ey = [64.0, 64.0, 64.0];
        let ez = [0.0, 0.0, 11.0];
        let er = [18.0_f32, 12.0, 16.0];

        let mut out = [-9_i32; 3];
        let count = match_hunters_spatial_grid(3, &hx, &hy, &hz, &hr, 3, &ex, &ey, &ez, &er, &mut out);
        assert_eq!(count, 2);
        assert_eq!(out[0], 1); // Hunter 0 picks emitter 1 at 5m over emitter 0 at 22m
        assert_eq!(out[1], -1); // Hunter 1 at 200,200 misses all
        assert_eq!(out[2], 2); // Hunter 2 picks emitter 2 at (11,11) ~1.4m
    }

    #[test]
    fn zero_emitters_resets_output_to_negative_one() {
        let hx = [0.0];
        let hy = [64.0];
        let hz = [0.0];
        let hr = [18.0_f32];
        let mut out = [99_i32; 1];
        let count = match_hunters_spatial_grid(1, &hx, &hy, &hz, &hr, 0, &[], &[], &[], &[], &mut out);
        assert_eq!(count, 0);
        assert_eq!(out[0], -1);
    }
}
