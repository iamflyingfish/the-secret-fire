use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

/// Voxel player form engine: every texel on the surface of the player model (head, body, arms, legs)
/// becomes one voxel at its true place, so the voxel body is a recognisable skin-accurate player.
///
/// Modes: 0 = NORMAL, 1 = BODY (walking voxel player), 2 = SWARM (loose cloud), 3 = CUBE (1x1x1),
/// 4 = DISGUISED (pixel-exact 16x16 block), 5 = BOAT (voxel hull riding a real, hidden boat).
/// One independent swarm per entity id. Zero-panic, NaN/Inf guarded.
pub const VOXEL_COUNT: usize = 1632; // 384 head + 352 body + 4 x 224 limbs
pub const CUBE_SLOTS: usize = 1536; // 6 faces x 16 x 16
pub const FLOATS_PER_VOXEL: usize = 10; // x, y, z, scale, rotY, rotX, r, g, b, alpha
pub const LAYOUT_INTS_PER_VOXEL: usize = 4; // skin u, v, overlay du, overlay dv
pub const STEP_INPUTS: usize = 16;

pub const MODE_NORMAL: i32 = 0;
pub const MODE_BODY: i32 = 1;
pub const MODE_SWARM: i32 = 2;
pub const MODE_CUBE: i32 = 3;
pub const MODE_DISGUISED: i32 = 4;
pub const MODE_BOAT: i32 = 5;

const MAX_SWARMS: usize = 64;
/// One skin pixel in blocks: the 32 px tall player model is 1.8 blocks tall.
const PIXEL: f32 = 1.8 / 32.0;
const BLOCK_TEXEL: f32 = 1.0 / 16.0;
const GRAVITY: f32 = 20.0;

// Step input layout (see step_swarm).
const IN_MODE: usize = 0;
const IN_DT: usize = 1;
const IN_TIME: usize = 2;
const IN_PX: usize = 3;
const IN_PY: usize = 4;
const IN_PZ: usize = 5;
const IN_YAW: usize = 6;
const IN_HEAD_YAW: usize = 7;
const IN_HEAD_PITCH: usize = 8;
const IN_LIMB_POS: usize = 9;
const IN_LIMB_AMT: usize = 10;
const IN_SQUISH: usize = 11;
const IN_SNAP_X: usize = 12;
const IN_SNAP_Y: usize = 13;
const IN_SNAP_Z: usize = 14;
const IN_GROUND_Y: usize = 15;

const PART_HEAD: u8 = 0;
const PART_BODY: u8 = 1;
const PART_RIGHT_ARM: u8 = 2;
const PART_LEFT_ARM: u8 = 3;
const PART_RIGHT_LEG: u8 = 4;
const PART_LEFT_LEG: u8 = 5;

/// A player model box in pixels. Local frame: +Y up from the feet, +Z = facing direction,
/// -X = the player's right side (Minecraft's model orientation).
struct PartDef {
    part: u8,
    min: [f32; 3],
    size: [i32; 3],
    pivot: [f32; 3],
    tex: (i32, i32),
    overlay: (i32, i32),
}

const PARTS: [PartDef; 6] = [
    PartDef { part: PART_HEAD, min: [-4.0, 24.0, -4.0], size: [8, 8, 8], pivot: [0.0, 24.0, 0.0], tex: (0, 0), overlay: (32, 0) },
    PartDef { part: PART_BODY, min: [-4.0, 12.0, -2.0], size: [8, 12, 4], pivot: [0.0, 24.0, 0.0], tex: (16, 16), overlay: (0, 16) },
    PartDef { part: PART_RIGHT_ARM, min: [-8.0, 12.0, -2.0], size: [4, 12, 4], pivot: [-6.0, 22.0, 0.0], tex: (40, 16), overlay: (0, 16) },
    PartDef { part: PART_LEFT_ARM, min: [4.0, 12.0, -2.0], size: [4, 12, 4], pivot: [6.0, 22.0, 0.0], tex: (32, 48), overlay: (16, 0) },
    PartDef { part: PART_RIGHT_LEG, min: [-4.0, 0.0, -2.0], size: [4, 12, 4], pivot: [-2.0, 12.0, 0.0], tex: (0, 16), overlay: (0, 16) },
    PartDef { part: PART_LEFT_LEG, min: [0.0, 0.0, -2.0], size: [4, 12, 4], pivot: [2.0, 12.0, 0.0], tex: (16, 48), overlay: (-16, 0) },
];

#[derive(Clone, Copy)]
struct BodyTexel {
    part: u8,
    /// Position relative to the part pivot, in pixels.
    lx: f32,
    ly: f32,
    lz: f32,
    /// Absolute model height in pixels (for colour layering of cube/boat forms).
    model_y: f32,
    u: i32,
    v: i32,
    ov_du: i32,
    ov_dv: i32,
}

/// Static per-voxel geometry shared by every swarm.
struct Layout {
    body: Vec<BodyTexel>,
    /// Output slot per voxel: 0..1535 = cube/disguise surface texel, 1536.. = hidden interior.
    slot: Vec<u16>,
    /// Boat hull position per voxel (blocks, local frame, forward = +Z).
    boat: Vec<(f32, f32, f32)>,
}

static LAYOUT: OnceLock<Layout> = OnceLock::new();

fn layout() -> &'static Layout {
    LAYOUT.get_or_init(build_layout)
}

fn push_box_texels(def: &PartDef, out: &mut Vec<BodyTexel>) {
    let [w, h, d] = def.size;
    let (u0, v0) = def.tex;
    let [x0, y0, z0] = def.min;
    let (wf, hf, df) = (w as f32, h as f32, d as f32);
    let mut push = |x: f32, y: f32, z: f32, u: i32, v: i32| {
        out.push(BodyTexel {
            part: def.part,
            lx: x - def.pivot[0],
            ly: y - def.pivot[1],
            lz: z - def.pivot[2],
            model_y: y,
            u,
            v,
            ov_du: def.overlay.0,
            ov_dv: def.overlay.1,
        });
    };
    // Front (+Z): u = 0 is the player's right (-X).
    for j in 0..h {
        for i in 0..w {
            push(x0 + i as f32 + 0.5, y0 + hf - j as f32 - 0.5, z0 + df - 0.5, u0 + d + i, v0 + d + j);
        }
    }
    // Back (-Z): mirrored.
    for j in 0..h {
        for i in 0..w {
            push(x0 + wf - i as f32 - 0.5, y0 + hf - j as f32 - 0.5, z0 + 0.5, u0 + 2 * d + w + i, v0 + d + j);
        }
    }
    // Right side (-X): u = 0 at the back.
    for j in 0..h {
        for i in 0..d {
            push(x0 + 0.5, y0 + hf - j as f32 - 0.5, z0 + i as f32 + 0.5, u0 + i, v0 + d + j);
        }
    }
    // Left side (+X): u = 0 at the front.
    for j in 0..h {
        for i in 0..d {
            push(x0 + wf - 0.5, y0 + hf - j as f32 - 0.5, z0 + df - i as f32 - 0.5, u0 + d + w + i, v0 + d + j);
        }
    }
    // Top (+Y) and bottom (-Y).
    for j in 0..d {
        for i in 0..w {
            push(x0 + i as f32 + 0.5, y0 + hf - 0.5, z0 + j as f32 + 0.5, u0 + d + i, v0 + j);
        }
    }
    for j in 0..d {
        for i in 0..w {
            push(x0 + i as f32 + 0.5, y0 + 0.5, z0 + j as f32 + 0.5, u0 + d + w + i, v0 + j);
        }
    }
}

/// Exact 6-face x 16x16 texel surface position for a flush 1x1x1 block [y: 0..1], centred on x/z.
/// Face order: 0=+Y, 1=-Y, 2=+Z, 3=-Z, 4=+X, 5=-X; within a face local = ty * 16 + tx.
fn cube_slot_offset(slot: usize) -> (f32, f32, f32) {
    if slot >= CUBE_SLOTS {
        // Hidden interior filler, spread a little so it never pokes through the shell.
        let k = (slot - CUBE_SLOTS) as u32;
        return (
            (hash_f32(k * 3 + 1) - 0.5) * 0.5,
            0.25 + hash_f32(k * 5 + 2) * 0.5,
            (hash_f32(k * 7 + 3) - 0.5) * 0.5,
        );
    }
    let face = slot / 256;
    let local = slot % 256;
    let tx = (local % 16) as f32;
    let ty = (local / 16) as f32;
    let u = (tx + 0.5) / 16.0 - 0.5;
    let v_top = (ty + 0.5) / 16.0 - 0.5;
    let v_from_bottom = (15.0 - ty + 0.5) / 16.0;
    let edge = 0.5_f32 - (0.5_f32 / 16.0);
    match face {
        0 => (u, 1.0 - (0.5 / 16.0), v_top),
        1 => (u, 0.5 / 16.0, -v_top),
        2 => (u, v_from_bottom, edge),
        3 => (-u, v_from_bottom, -edge),
        4 => (edge, v_from_bottom, -u),
        _ => (-edge, v_from_bottom, u),
    }
}

/// Voxel hull of a small boat (1.75 x 0.875 blocks, open top), local frame forward = +Z.
fn boat_hull_positions() -> Vec<(f32, f32, f32)> {
    let s = BLOCK_TEXEL;
    let (len, wid) = (28_i32, 14_i32);
    let pos = |a: i32, b: i32, row: i32| {
        (
            -(wid as f32) * s * 0.5 + (b as f32 + 0.5) * s,
            (row as f32 + 0.5) * s,
            -(len as f32) * s * 0.5 + (a as f32 + 0.5) * s,
        )
    };
    let mut out = Vec::with_capacity(VOXEL_COUNT + 128);
    for row in 0..2 {
        for a in 0..len {
            for b in 0..wid {
                out.push(pos(a, b, row));
            }
        }
    }
    for row in 2..9 {
        for a in 0..len {
            for b in 0..wid {
                if a == 0 || a == len - 1 || b == 0 || b == wid - 1 {
                    out.push(pos(a, b, row));
                }
            }
        }
    }
    for row in 2..7 {
        for a in 1..len - 1 {
            for b in 1..wid - 1 {
                if a == 1 || a == len - 2 || b == 1 || b == wid - 2 {
                    out.push(pos(a, b, row));
                }
            }
        }
    }
    let mut k = 0;
    while out.len() < VOXEL_COUNT {
        let (x, _, z) = out[k];
        out.push((x, 0.5 * s, z));
        k += 1;
    }
    out.truncate(VOXEL_COUNT);
    out
}

fn build_layout() -> Layout {
    let mut body = Vec::with_capacity(VOXEL_COUNT);
    for def in PARTS.iter() {
        push_box_texels(def, &mut body);
    }
    debug_assert_eq!(body.len(), VOXEL_COUNT);

    // Rank voxels top to bottom by model height so cube and boat forms keep the skin's colour
    // layers in order: hair on top, shirt in the middle, trousers and shoes at the bottom.
    let mut by_height: Vec<usize> = (0..body.len()).collect();
    by_height.sort_by(|&a, &b| {
        body[b].model_y.partial_cmp(&body[a].model_y).unwrap_or(std::cmp::Ordering::Equal).then(a.cmp(&b))
    });

    let mut cube_slots: Vec<usize> = (0..CUBE_SLOTS).collect();
    cube_slots.sort_by(|&a, &b| {
        cube_slot_offset(b).1.partial_cmp(&cube_slot_offset(a).1).unwrap_or(std::cmp::Ordering::Equal).then(a.cmp(&b))
    });
    let mut slot = vec![0_u16; body.len()];
    let (mut surface, mut interior) = (0_usize, 0_usize);
    let extra = VOXEL_COUNT - CUBE_SLOTS;
    for (rank, &voxel) in by_height.iter().enumerate() {
        let take_interior = interior < extra && (rank % 17 == 16 || surface >= CUBE_SLOTS);
        if take_interior {
            slot[voxel] = (CUBE_SLOTS + interior) as u16;
            interior += 1;
        } else {
            slot[voxel] = cube_slots[surface] as u16;
            surface += 1;
        }
    }

    let hull = boat_hull_positions();
    let mut hull_order: Vec<usize> = (0..hull.len()).collect();
    hull_order.sort_by(|&a, &b| hull[b].1.partial_cmp(&hull[a].1).unwrap_or(std::cmp::Ordering::Equal).then(a.cmp(&b)));
    let mut boat = vec![(0.0, 0.0, 0.0); body.len()];
    for (rank, &voxel) in by_height.iter().enumerate() {
        boat[voxel] = hull[hull_order[rank]];
    }

    Layout { body, slot, boat }
}

#[derive(Clone, Copy)]
struct Voxel {
    px: f32,
    py: f32,
    pz: f32,
    vx: f32,
    vy: f32,
    vz: f32,
    rot_y: f32,
    rot_x: f32,
    skin_r: f32,
    skin_g: f32,
    skin_b: f32,
    block_r: f32,
    block_g: f32,
    block_b: f32,
    cur_r: f32,
    cur_g: f32,
    cur_b: f32,
    phase: f32,
    /// Seconds left flying loose (scattered by a fall or shed while walking); 0 = attached.
    detach: f32,
}

struct SwarmState {
    voxels: Vec<Voxel>,
    last_px: f32,
    last_py: f32,
    last_pz: f32,
    has_last: bool,
    shed_counter: u32,
    shed_budget: f32,
}

static SWARMS: OnceLock<Mutex<HashMap<i32, SwarmState>>> = OnceLock::new();

fn swarms() -> &'static Mutex<HashMap<i32, SwarmState>> {
    SWARMS.get_or_init(|| Mutex::new(HashMap::new()))
}

#[inline]
fn hash_f32(seed: u32) -> f32 {
    let mut x = seed.wrapping_mul(0x9E37_79B9);
    x ^= x >> 16;
    x = x.wrapping_mul(0x85EB_CA6B);
    x ^= x >> 13;
    (x & 0xFFFF) as f32 / 65535.0
}

#[inline]
fn wrap_angle(a: f32) -> f32 {
    (a + std::f32::consts::PI).rem_euclid(std::f32::consts::TAU) - std::f32::consts::PI
}

fn rgb_to_f(rgb: i32) -> (f32, f32, f32) {
    (
        ((rgb >> 16) & 0xFF) as f32 / 255.0,
        ((rgb >> 8) & 0xFF) as f32 / 255.0,
        (rgb & 0xFF) as f32 / 255.0,
    )
}

fn fallback_part_rgb(part: u8) -> i32 {
    match part {
        PART_HEAD => 0x6B4426,
        PART_BODY | PART_RIGHT_ARM | PART_LEFT_ARM => 0x2B9BB5,
        _ => 0x343E7A,
    }
}

/// Fills `out` with (u, v, overlay du, overlay dv) per voxel in the standard 64x64 skin layout.
/// Returns the number of voxels written.
pub fn body_layout_uvs(out: &mut [i32]) -> usize {
    let body = &layout().body;
    let n = (out.len() / LAYOUT_INTS_PER_VOXEL).min(body.len());
    for (i, t) in body.iter().take(n).enumerate() {
        let b = i * LAYOUT_INTS_PER_VOXEL;
        out[b] = t.u;
        out[b + 1] = t.v;
        out[b + 2] = t.ov_du;
        out[b + 3] = t.ov_dv;
    }
    n
}

/// Creates (or rebuilds) the swarm for `id` around the player, coloured by `skin_rgb` (one colour per
/// voxel, in layout order). Missing colours fall back to plain hair/shirt/trouser tones.
pub fn init_swarm(id: i32, player_x: f32, player_y: f32, player_z: f32, skin_rgb: &[i32]) {
    if !player_x.is_finite() || !player_y.is_finite() || !player_z.is_finite() {
        return;
    }
    let lay = layout();
    let mut voxels = Vec::with_capacity(VOXEL_COUNT);
    for (i, t) in lay.body.iter().enumerate() {
        let rgb = skin_rgb.get(i).copied().unwrap_or_else(|| fallback_part_rgb(t.part));
        let (sr, sg, sb) = rgb_to_f(rgb);
        let phase = hash_f32(i as u32 * 13 + 7) * std::f32::consts::TAU;
        voxels.push(Voxel {
            px: player_x + (hash_f32(i as u32 * 17 + 3) - 0.5) * 1.6,
            py: player_y + t.model_y * PIXEL + (hash_f32(i as u32 * 19 + 5) - 0.5) * 0.8,
            pz: player_z + (hash_f32(i as u32 * 23 + 9) - 0.5) * 1.6,
            vx: (hash_f32(i as u32 * 29 + 1) - 0.5) * 1.5,
            vy: hash_f32(i as u32 * 31 + 2) * 1.2,
            vz: (hash_f32(i as u32 * 37 + 4) - 0.5) * 1.5,
            rot_y: wrap_angle(phase),
            rot_x: wrap_angle(phase * 0.65),
            skin_r: sr,
            skin_g: sg,
            skin_b: sb,
            block_r: sr,
            block_g: sg,
            block_b: sb,
            cur_r: sr,
            cur_g: sg,
            cur_b: sb,
            phase,
            detach: 0.0,
        });
    }
    let mut map = swarms().lock().unwrap_or_else(|e| e.into_inner());
    if !map.contains_key(&id) && map.len() >= MAX_SWARMS {
        return;
    }
    map.insert(id, SwarmState {
        voxels,
        last_px: player_x,
        last_py: player_y,
        last_pz: player_z,
        has_last: true,
        shed_counter: 0,
        shed_budget: 0.0,
    });
}

pub fn has_swarm(id: i32) -> bool {
    swarms().lock().unwrap_or_else(|e| e.into_inner()).contains_key(&id)
}

pub fn remove_swarm(id: i32) {
    swarms().lock().unwrap_or_else(|e| e.into_inner()).remove(&id);
}

pub fn clear_all() {
    swarms().lock().unwrap_or_else(|e| e.into_inner()).clear();
}

pub fn active_swarm_count() -> usize {
    swarms().lock().unwrap_or_else(|e| e.into_inner()).len()
}

/// Sets the disguise block colours, indexed by cube surface slot (0..1535, face-major 16x16).
pub fn set_block_palette(id: i32, block_rgb: &[i32]) {
    if block_rgb.is_empty() {
        return;
    }
    let lay = layout();
    let mut map = swarms().lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = map.get_mut(&id) else {
        return;
    };
    for (i, v) in state.voxels.iter_mut().enumerate() {
        let slot = lay.slot[i] as usize;
        let rgb = block_rgb[slot.min(CUBE_SLOTS - 1) % block_rgb.len()];
        let (r, g, b) = rgb_to_f(rgb);
        v.block_r = r;
        v.block_g = g;
        v.block_b = b;
    }
}

/// A hard landing breaks the body apart: the harder the fall (`strength` 0..1), the more voxels
/// fly off, the farther they scatter and the longer they take to come back together.
pub fn impact(id: i32, strength: f32) {
    if !strength.is_finite() {
        return;
    }
    let s = strength.clamp(0.0, 1.0);
    let mut map = swarms().lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = map.get_mut(&id) else {
        return;
    };
    let (cx, cz) = (state.last_px, state.last_pz);
    // The body itself breaks apart: even a small drop sheds most of it, a real fall shatters all of it,
    // so the scattered voxels visibly leave holes and the body has to reassemble from them.
    let share = (0.7 + 1.2 * s).min(1.0);
    for (i, v) in state.voxels.iter_mut().enumerate() {
        let h = hash_f32(i as u32 * 97 + 11);
        if h > share {
            continue;
        }
        let mut dx = v.px - cx;
        let mut dz = v.pz - cz;
        let len = (dx * dx + dz * dz).sqrt();
        if len < 1e-3 {
            let a = hash_f32(i as u32 * 7 + 5) * std::f32::consts::TAU;
            dx = a.cos();
            dz = a.sin();
        } else {
            dx /= len;
            dz /= len;
        }
        let speed = (1.5 + 5.0 * s) * (0.5 + hash_f32(i as u32 * 41 + 3));
        v.vx = dx * speed;
        v.vz = dz * speed;
        v.vy = 1.0 + 3.0 * s * hash_f32(i as u32 * 43 + 9);
        v.detach = 0.5 + 2.5 * s + h * 0.5;
    }
}

/// Target position of a voxel in the walking body pose (world space).
fn body_target(t: &BodyTexel, input: &[f32]) -> (f32, f32, f32) {
    let limb = input[IN_LIMB_POS] * 0.6662;
    let amt = input[IN_LIMB_AMT].clamp(0.0, 1.5);
    let angle = match t.part {
        PART_HEAD => -input[IN_HEAD_PITCH],
        PART_RIGHT_LEG => limb.cos() * 1.4 * amt,
        PART_LEFT_LEG => (limb + std::f32::consts::PI).cos() * 1.4 * amt,
        PART_RIGHT_ARM => (limb + std::f32::consts::PI).cos() * amt,
        PART_LEFT_ARM => limb.cos() * amt,
        _ => 0.0,
    };
    // Rotation about the part pivot's X axis: positive swings the part forward (+Z).
    let (sa, ca) = angle.sin_cos();
    let mut ly = t.ly * ca + t.lz * sa;
    let mut lz = -t.ly * sa + t.lz * ca;
    let mut lx = t.lx;
    if t.part == PART_HEAD {
        let (sy, cy) = input[IN_HEAD_YAW].sin_cos();
        let (x, z) = (lx * cy - lz * sy, lx * sy + lz * cy);
        lx = x;
        lz = z;
    }
    let pivot = &PARTS[t.part as usize].pivot;
    let squish = input[IN_SQUISH].clamp(0.0, 1.0);
    let sy = 1.0 - 0.68 * squish;
    let sxz = 1.0 + 0.25 * squish;
    let mx = (pivot[0] + lx) * PIXEL * sxz;
    ly = (pivot[1] + ly) * PIXEL * sy;
    lz = (pivot[2] + lz) * PIXEL * sxz;
    let (s, c) = input[IN_YAW].sin_cos();
    (
        input[IN_PX] + mx * c - lz * s,
        input[IN_PY] + ly,
        input[IN_PZ] + mx * s + lz * c,
    )
}

/// Advances the swarm for `id` by one frame and writes it to `out` (FLOATS_PER_VOXEL per voxel,
/// voxel `i` written at index `slot[i]` so cube/disguise faces are face-major for the renderer).
///
/// `input` layout: mode, dt, time, player x/y/z, yaw (body yaw, or boat yaw in BOAT mode, radians),
/// head yaw relative to body, head pitch, limb swing position, limb swing amount, squish 0..1,
/// snap x/y/z (disguise block centre, or boat position in BOAT mode), ground y.
/// Returns the number of voxels written, 0 if the swarm is missing or any input is not finite.
pub fn step_swarm(id: i32, input: &[f32], out: &mut [f32]) -> i32 {
    if input.len() < STEP_INPUTS || input.iter().take(STEP_INPUTS).any(|f| !f.is_finite()) {
        return 0;
    }
    if out.len() < VOXEL_COUNT * FLOATS_PER_VOXEL {
        return 0;
    }
    let lay = layout();
    let mode = input[IN_MODE] as i32;
    let dt = input[IN_DT].clamp(0.001, 0.05);
    let time = input[IN_TIME];
    let (px, py, pz) = (input[IN_PX], input[IN_PY], input[IN_PZ]);
    let ground_y = input[IN_GROUND_Y];

    let mut map = swarms().lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = map.get_mut(&id) else {
        return 0;
    };
    if state.voxels.len() < VOXEL_COUNT {
        return 0;
    }

    // Carry attached voxels along with the player so walking does not leave the body behind,
    // keeping a little lag for a loose, living look.
    let follow = match mode {
        MODE_BODY => 0.93,
        MODE_SWARM => 0.55,
        MODE_CUBE => 0.95,
        MODE_BOAT => 1.0,
        _ => 0.0,
    };
    let (mut fdx, mut fdy, mut fdz) = (0.0, 0.0, 0.0);
    if state.has_last {
        let (dx, dy, dz) = (px - state.last_px, py - state.last_py, pz - state.last_pz);
        if dx * dx + dy * dy + dz * dz < 16.0 {
            fdx = dx * follow;
            fdy = dy * follow;
            fdz = dz * follow;
        }
    }
    state.last_px = px;
    state.last_py = py;
    state.last_pz = pz;
    state.has_last = true;

    // While walking in body form a few voxels shake loose and fall, then rejoin.
    let mut shed_now = 0;
    if mode == MODE_BODY {
        state.shed_budget += input[IN_LIMB_AMT].clamp(0.0, 1.0) * 30.0 * dt;
        shed_now = state.shed_budget as usize;
        state.shed_budget -= shed_now as f32;
    }
    for _ in 0..shed_now {
        state.shed_counter = state.shed_counter.wrapping_add(1);
        let i = (hash_f32(state.shed_counter.wrapping_mul(7919).wrapping_add(13)) * (VOXEL_COUNT as f32 - 1.0)) as usize;
        let v = &mut state.voxels[i];
        if v.detach <= 0.0 {
            v.detach = 0.35 + hash_f32(state.shed_counter.wrapping_mul(31).wrapping_add(7)) * 0.25;
            v.vx *= 0.3;
            v.vz *= 0.3;
            v.vy = 0.4;
        }
    }

    let (stiffness, damping, target_scale) = match mode {
        MODE_BODY => (110.0_f32, 21.0_f32, 0.0625_f32),
        MODE_SWARM => (14.0, 4.4, 0.072),
        MODE_CUBE => (60.0, 14.0, 0.078),
        MODE_DISGUISED => (54.0, 13.5, BLOCK_TEXEL),
        MODE_BOAT => (90.0, 19.0, BLOCK_TEXEL),
        _ => (40.0, 10.0, 0.0625),
    };
    let color_alpha = (6.5 * dt).clamp(0.0, 1.0);
    let align = (12.0 * dt).min(1.0);
    let (yaw_s, yaw_c) = input[IN_YAW].sin_cos();

    for i in 0..VOXEL_COUNT {
        let t = &lay.body[i];
        let slot = lay.slot[i] as usize;
        let v = &mut state.voxels[i];

        let (tx, ty, tz) = match mode {
            MODE_SWARM => {
                let (bx, by, bz) = body_target(t, input);
                let swirl = time * 2.5 + v.phase;
                (
                    bx + (swirl + by * 3.1).sin() * 0.30 + (swirl * 1.7).cos() * 0.12,
                    by + 0.15 + (swirl * 1.3 + bx * 4.0).cos() * 0.18,
                    bz + (swirl * 1.1 + bz * 3.7).cos() * 0.30 + (swirl * 1.9).sin() * 0.12,
                )
            }
            MODE_CUBE => {
                let (cx, cy, cz) = cube_slot_offset(slot);
                let pulse = (time * 3.2 + v.phase).sin() * 0.010;
                (px + cx * 0.96 + pulse, py + cy * 0.96 + 0.02 - pulse * 0.6, pz + cz * 0.96 + pulse * 0.8)
            }
            MODE_DISGUISED => {
                let (cx, cy, cz) = cube_slot_offset(slot);
                (input[IN_SNAP_X] + cx, input[IN_SNAP_Y] + cy, input[IN_SNAP_Z] + cz)
            }
            MODE_BOAT => {
                let (bx, by, bz) = lay.boat[i];
                (
                    input[IN_SNAP_X] + bx * yaw_c - bz * yaw_s,
                    input[IN_SNAP_Y] + by,
                    input[IN_SNAP_Z] + bx * yaw_s + bz * yaw_c,
                )
            }
            _ => body_target(t, input),
        };

        if v.detach > 0.0 {
            // Loose voxel: ballistic flight with a bouncy floor, then it rejoins the body.
            v.detach -= dt;
            v.vy -= GRAVITY * dt;
            v.px += v.vx * dt;
            v.py += v.vy * dt;
            v.pz += v.vz * dt;
            let floor = ground_y + target_scale * 0.5;
            if v.py < floor {
                v.py = floor;
                v.vy = -v.vy * 0.25;
                v.vx *= 0.6;
                v.vz *= 0.6;
            }
            v.rot_y = wrap_angle(v.rot_y + 4.0 * dt);
            v.rot_x = wrap_angle(v.rot_x + 3.0 * dt);
        } else {
            v.px += fdx;
            v.py += fdy;
            v.pz += fdz;
            let dx = tx - v.px;
            let dy = ty - v.py;
            let dz = tz - v.pz;
            if dx * dx + dy * dy + dz * dz > 256.0 {
                // Teleport safety (player moved more than 16 blocks).
                v.px = tx;
                v.py = ty;
                v.pz = tz;
                v.vx = 0.0;
                v.vy = 0.0;
                v.vz = 0.0;
            } else {
                v.vx += (dx * stiffness - v.vx * damping) * dt;
                v.vy += (dy * stiffness - v.vy * damping) * dt;
                v.vz += (dz * stiffness - v.vz * damping) * dt;
                v.px += v.vx * dt;
                v.py += v.vy * dt;
                v.pz += v.vz * dt;
            }

            match mode {
                MODE_SWARM => {
                    v.rot_y = wrap_angle(v.rot_y + (1.8 + (v.phase * 0.3).sin()) * dt);
                    v.rot_x = wrap_angle(v.rot_x + (1.4 + (v.phase * 0.5).cos()) * dt);
                }
                MODE_CUBE => {
                    v.rot_y = wrap_angle(v.rot_y + (0.55 + (v.phase * 0.7).sin() * 0.35) * dt);
                    v.rot_x = wrap_angle(v.rot_x + (0.42 + (v.phase * 0.9).cos() * 0.30) * dt);
                }
                MODE_DISGUISED => {
                    // Settle onto the world axes so the block reads as one flush surface.
                    v.rot_y = wrap_angle(v.rot_y) * (1.0 - align);
                    v.rot_x = wrap_angle(v.rot_x) * (1.0 - align);
                }
                _ => {
                    // Body / boat: align with the facing direction, with a tiny per-voxel wobble.
                    let wobble = (time * 2.0 + v.phase).sin() * 0.06;
                    let target_y = -input[IN_YAW] + wobble;
                    v.rot_y = wrap_angle(v.rot_y + wrap_angle(target_y - v.rot_y) * align);
                    v.rot_x = wrap_angle(v.rot_x + wrap_angle(wobble * 0.5 - v.rot_x) * align);
                }
            }
        }

        let (tr, tg, tb) = if mode == MODE_DISGUISED {
            (v.block_r, v.block_g, v.block_b)
        } else {
            (v.skin_r, v.skin_g, v.skin_b)
        };
        v.cur_r += (tr - v.cur_r) * color_alpha;
        v.cur_g += (tg - v.cur_g) * color_alpha;
        v.cur_b += (tb - v.cur_b) * color_alpha;

        // Interior filler voxels are hidden once the block is assembled.
        let hidden = mode == MODE_DISGUISED && slot >= CUBE_SLOTS && v.detach <= 0.0;
        let base = slot * FLOATS_PER_VOXEL;
        out[base] = v.px;
        out[base + 1] = v.py;
        out[base + 2] = v.pz;
        out[base + 3] = target_scale;
        out[base + 4] = v.rot_y;
        out[base + 5] = v.rot_x;
        out[base + 6] = v.cur_r;
        out[base + 7] = v.cur_g;
        out[base + 8] = v.cur_b;
        out[base + 9] = if hidden { 0.0 } else { 1.0 };
    }

    VOXEL_COUNT as i32
}

#[cfg(test)]
mod tests {
    use super::*;

    static TEST_LOCK: Mutex<()> = Mutex::new(());

    fn input(mode: i32, dt: f32, time: f32) -> [f32; STEP_INPUTS] {
        let mut a = [0.0_f32; STEP_INPUTS];
        a[IN_MODE] = mode as f32;
        a[IN_DT] = dt;
        a[IN_TIME] = time;
        a[IN_PY] = 64.0;
        a[IN_SNAP_X] = 0.5;
        a[IN_SNAP_Y] = 64.0;
        a[IN_SNAP_Z] = 0.5;
        a[IN_GROUND_Y] = 64.0;
        a
    }

    fn run(id: i32, inp: &[f32; STEP_INPUTS], frames: usize, out: &mut [f32]) {
        let mut a = *inp;
        for f in 0..frames {
            a[IN_TIME] = inp[IN_TIME] + f as f32 * inp[IN_DT];
            assert_eq!(step_swarm(id, &a, out), VOXEL_COUNT as i32);
        }
    }

    #[test]
    fn layout_covers_every_skin_surface_texel_once_per_part() {
        let lay = layout();
        assert_eq!(lay.body.len(), VOXEL_COUNT);
        let head = lay.body.iter().filter(|t| t.part == PART_HEAD).count();
        let torso = lay.body.iter().filter(|t| t.part == PART_BODY).count();
        assert_eq!(head, 384);
        assert_eq!(torso, 352);
        for p in [PART_RIGHT_ARM, PART_LEFT_ARM, PART_RIGHT_LEG, PART_LEFT_LEG] {
            assert_eq!(lay.body.iter().filter(|t| t.part == p).count(), 224);
        }
        // The face (head front) sits at skin texels 8..16 x 8..16.
        let face = lay.body.iter().filter(|t| t.part == PART_HEAD && (8..16).contains(&t.u) && (8..16).contains(&t.v)).count();
        assert_eq!(face, 64);
        assert!(lay.body.iter().all(|t| (0..64).contains(&t.u) && (0..64).contains(&t.v)));
        let mut uvs = vec![0_i32; VOXEL_COUNT * LAYOUT_INTS_PER_VOXEL];
        assert_eq!(body_layout_uvs(&mut uvs), VOXEL_COUNT);
    }

    #[test]
    fn cube_slots_are_a_permutation_and_keep_hair_on_top() {
        let lay = layout();
        let mut seen = vec![false; VOXEL_COUNT];
        for &s in &lay.slot {
            assert!(!seen[s as usize], "slot {s} used twice");
            seen[s as usize] = true;
        }
        let avg = |part: u8| {
            let ys: Vec<f32> = lay.body.iter().zip(&lay.slot)
                .filter(|(t, &s)| t.part == part && (s as usize) < CUBE_SLOTS)
                .map(|(_, &s)| cube_slot_offset(s as usize).1)
                .collect();
            ys.iter().sum::<f32>() / ys.len() as f32
        };
        assert!(avg(PART_HEAD) > avg(PART_BODY));
        assert!(avg(PART_BODY) > avg(PART_RIGHT_LEG));
    }

    #[test]
    fn walking_swings_legs_in_opposite_directions_and_body_stays_with_player() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let id = 9001;
        init_swarm(id, 0.0, 64.0, 0.0, &[]);
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        let mut a = input(MODE_BODY, 0.016, 0.0);
        a[IN_LIMB_POS] = 0.0; // cos = 1: right leg forward, left leg back
        a[IN_LIMB_AMT] = 1.0;
        run(id, &a, 240, &mut out);

        let lay = layout();
        let foot_z = |part: u8| {
            let zs: Vec<f32> = (0..VOXEL_COUNT)
                .filter(|&i| lay.body[i].part == part && lay.body[i].model_y < 2.0)
                .map(|i| out[lay.slot[i] as usize * FLOATS_PER_VOXEL + 2])
                .collect();
            zs.iter().sum::<f32>() / zs.len() as f32
        };
        assert!(foot_z(PART_RIGHT_LEG) > 0.2, "right foot should swing forward");
        assert!(foot_z(PART_LEFT_LEG) < -0.2, "left foot should swing back");

        // Head voxels sit about 1.4..1.8 blocks above the feet.
        let head_y: Vec<f32> = (0..VOXEL_COUNT)
            .filter(|&i| lay.body[i].part == PART_HEAD)
            .map(|i| out[lay.slot[i] as usize * FLOATS_PER_VOXEL + 1] - 64.0)
            .collect();
        let avg = head_y.iter().sum::<f32>() / head_y.len() as f32;
        assert!((1.3..1.9).contains(&avg), "head height {avg}");
        remove_swarm(id);
    }

    #[test]
    fn squish_flattens_the_body_under_one_block() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let id = 9002;
        init_swarm(id, 0.0, 64.0, 0.0, &[]);
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        let mut a = input(MODE_BODY, 0.016, 0.0);
        a[IN_SQUISH] = 1.0;
        run(id, &a, 240, &mut out);
        let max_y = (0..VOXEL_COUNT).map(|i| out[i * FLOATS_PER_VOXEL + 1]).fold(f32::MIN, f32::max);
        assert!(max_y - 64.0 < 0.75, "squished top {max_y}");
        remove_swarm(id);
    }

    #[test]
    fn disguise_assembles_a_flush_block_and_hides_interior_filler() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let id = 9003;
        init_swarm(id, 0.0, 64.0, 0.0, &[0xD68932; VOXEL_COUNT]);
        set_block_palette(id, &[0x594225; CUBE_SLOTS]);
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        run(id, &input(MODE_DISGUISED, 0.016, 0.0), 120, &mut out);
        // Slot 0 = top face, first texel.
        assert!((out[1] - 64.96875).abs() < 0.02, "top face y {}", out[1]);
        assert!(out[4].abs() < 0.02 && out[5].abs() < 0.02);
        assert!((out[6] - 0x59 as f32 / 255.0).abs() < 0.04);
        for s in CUBE_SLOTS..VOXEL_COUNT {
            assert_eq!(out[s * FLOATS_PER_VOXEL + 9], 0.0);
        }
        remove_swarm(id);
    }

    #[test]
    fn hard_landing_scatters_more_voxels_and_they_reassemble() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        let a = input(MODE_BODY, 0.016, 0.0);
        let spread = |id: i32, strength: f32, out: &mut Vec<f32>| {
            init_swarm(id, 0.0, 64.0, 0.0, &[]);
            run(id, &a, 200, out);
            impact(id, strength);
            run(id, &a, 30, out);
            let far = (0..VOXEL_COUNT)
                .filter(|&i| {
                    let b = i * FLOATS_PER_VOXEL;
                    out[b] * out[b] + out[b + 2] * out[b + 2] > 1.0
                })
                .count();
            far
        };
        let light = spread(9004, 0.1, &mut out);
        let heavy = spread(9005, 1.0, &mut out);
        assert!(heavy > light, "heavy {heavy} light {light}");
        // A real fall breaks the body itself apart: almost every voxel leaves the body.
        assert!(heavy > VOXEL_COUNT * 9 / 10, "body should shatter, only {heavy} voxels left it");
        // After the regeneration time everything is back on the body.
        run(9005, &a, 400, &mut out);
        let far_after = (0..VOXEL_COUNT)
            .filter(|&i| {
                let b = i * FLOATS_PER_VOXEL;
                out[b] * out[b] + out[b + 2] * out[b + 2] > 1.0
            })
            .count();
        assert!(far_after < 20, "still scattered: {far_after}");
        remove_swarm(9004);
        remove_swarm(9005);
    }

    #[test]
    fn boat_hull_follows_boat_yaw() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let id = 9006;
        init_swarm(id, 0.0, 62.0, 0.0, &[]);
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        let mut a = input(MODE_BOAT, 0.016, 0.0);
        a[IN_SNAP_X] = 0.0;
        a[IN_SNAP_Y] = 62.0;
        a[IN_SNAP_Z] = 0.0;
        a[IN_YAW] = std::f32::consts::FRAC_PI_2; // facing -X
        run(id, &a, 240, &mut out);
        let (mut max_x, mut max_z) = (0.0_f32, 0.0_f32);
        for i in 0..VOXEL_COUNT {
            let b = i * FLOATS_PER_VOXEL;
            max_x = max_x.max(out[b].abs());
            max_z = max_z.max(out[b + 2].abs());
        }
        assert!(max_x > 0.8 && max_z < 0.5, "hull should lie along X: x {max_x} z {max_z}");
        remove_swarm(id);
    }

    #[test]
    fn swarms_are_independent_and_guard_bad_input() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        init_swarm(9007, 0.0, 64.0, 0.0, &[]);
        init_swarm(9008, 100.0, 64.0, 100.0, &[]);
        let mut out = vec![0.0_f32; VOXEL_COUNT * FLOATS_PER_VOXEL];
        let mut a = input(MODE_CUBE, 0.016, 0.0);
        a[IN_PX] = 100.0;
        a[IN_PZ] = 100.0;
        run(9008, &a, 120, &mut out);
        assert!((out[0] - 100.0).abs() < 1.0);
        let mut bad = input(MODE_CUBE, f32::NAN, 0.0);
        assert_eq!(step_swarm(9007, &bad, &mut out), 0);
        bad[IN_DT] = 0.016;
        bad[IN_PX] = f32::INFINITY;
        assert_eq!(step_swarm(9007, &bad, &mut out), 0);
        assert_eq!(step_swarm(424242, &input(MODE_BODY, 0.016, 0.0), &mut out), 0);
        remove_swarm(9007);
        remove_swarm(9008);
        assert!(!has_swarm(9007));
    }
}
