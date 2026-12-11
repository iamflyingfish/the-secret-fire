use serde::Serialize;

/// Commands emitted by the Rust core and executed by the thin Java/Fabric bridge.
#[derive(Debug, Clone, Serialize, PartialEq)]
#[serde(tag = "type")]
pub enum ModCommand {
    /// Custom color-transitioning flame/ember particle (DustColorTransitionOptions).
    SpawnDustTransition {
        from_rgb: i32,
        to_rgb: i32,
        scale: f32,
        x: f64,
        y: f64,
        z: f64,
        vx: f64,
        vy: f64,
        vz: f64,
    },
    /// Standard vanilla particle for accents (END_ROD, SCULK_SOUL, FLAME).
    SpawnParticle {
        particle: String,
        x: f64,
        y: f64,
        z: f64,
        vx: f64,
        vy: f64,
        vz: f64,
        count: i32,
    },
    /// Delicate micro-stardust burst (purple/navy/gold) above the Secret Fire.
    FireBurst {
        x: f64,
        y: f64,
        z: f64,
        intensity: f32,
        count: i32,
    },
    /// Enables or disables the cosmic low-gravity field around the Secret Fire.
    CosmicGravityField {
        x: i32,
        y: i32,
        z: i32,
        active: bool,
    },
    /// Clears active cosmic effects (gravity field & client sync) immediately.
    ClearCosmicEffects {
        x: i32,
        y: i32,
        z: i32,
    },
    PlaySound {
        sound: String,
        x: f64,
        y: f64,
        z: f64,
        volume: f32,
        pitch: f32,
    },
    /// Cinematic HUD subtitle whisper rendered with the custom whisper font.
    CinematicWhisper {
        player_uuid: String,
        title: String,
        subtitle: String,
        display_text: String,
        x: f64,
        y: f64,
        z: f64,
        fade_in: i32,
        stay: i32,
        fade_out: i32,
    },
    /// Triggers focused trance (controlled Darkness, FOV zoom, lightmap/fog darkening, audio isolation).
    /// duration_ticks < 0 = persistent until closed; 0 = end trance smoothly; > 0 = timed ticks.
    BeginTrance {
        player_uuid: String,
        duration_ticks: i32,
    },
    /// Opens the transparent Communion HUD overlay on the client for an awakened fire (or remotely via Seyyar Fener).
    OpenCommunion {
        player_uuid: String,
        x: i32,
        y: i32,
        z: i32,
        display_text: String,
        bond_score: i32,
        remote: bool,
    },
    /// Updates the fire's reply in the Communion screen or closes the screen on exit/trial.
    CommunionReply {
        player_uuid: String,
        display_text: String,
        close_screen: bool,
    },
    /// Opens the single-slot Focus Tribute confirmation window to sacrifice a valuable item (or health fallback).
    OpenFocusTribute {
        player_uuid: String,
        x: i32,
        y: i32,
        z: i32,
        display_text: String,
    },
    ConsumeItem {
        entity_id: i32,
    },
    EjectItem {
        entity_id: i32,
        vx: f64,
        vy: f64,
        vz: f64,
    },
    KnockbackPlayer {
        player_uuid: String,
        vx: f64,
        vy: f64,
        vz: f64,
    },
    SpawnTrialEnemies {
        x: i32,
        y: i32,
        z: i32,
        count: i32,
        /// The player who asked for the trial and pays the Yarik Muhru.
        player_uuid: String,
    },
    /// The trial ended without a victory: Eldur withdraws, the fire keeps burning.
    WithdrawTrial {
        x: i32,
        y: i32,
        z: i32,
    },
    /// Ateşin İmtihanı won: the story is complete, roll the closing credits for this player.
    BeginFinale {
        player_uuid: String,
    },
    GrantGrace {
        player_uuid: String,
        duration_ticks: i32,
    },
    RepelHostilesAura {
        player_uuid: String,
        radius: f64,
    },
    BlessItem {
        entity_id: i32,
        ancient_name: String,
        sensory_tag: String,
    },
    FillLantern {
        player_uuid: String,
        charge: i32,
    },
    AdjustLanternCharge {
        player_uuid: String,
        delta: i32,
    },
    TruthAuraPulse {
        player_uuid: String,
        x: f64,
        y: f64,
        z: f64,
        glow_radius: f64,
        push_radius: f64,
    },
    ApplySanctuaryGrace {
        player_uuid: String,
        duration_ticks: i32,
    },
    GrantWhiteFlameGrace {
        player_uuid: String,
        duration_ticks: i32,
    },
    GiveCodex {
        player_uuid: String,
    },
    GrantAdvancement {
        player_uuid: String,
        advancement: String,
    },
    StartCosmicVision {
        player_uuid: String,
        x: i32,
        y: i32,
        z: i32,
        existing_vow: String,
        bond_score: i32,
        open_communion_after: bool,
        remote: bool,
    },
    SparkShowerState {
        active: bool,
    },
    SpawnMeteorite,
    SpawnItemDrop {
        item_id: String,
        x: f64,
        y: f64,
        z: f64,
        vx: f64,
        vy: f64,
        vz: f64,
        count: i32,
    },
}
