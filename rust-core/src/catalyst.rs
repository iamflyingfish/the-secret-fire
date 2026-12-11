/// Offerings / catalysts that can be thrown into a Soul Fire.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Catalyst {
    Coal,
    AmethystShard,
    EnderPearl,
    LapisLazuli,
    WrathOffering,
    EchoShard,
    BlazePowder,
    GoldIngot,
    TemperableBlade,
    RawStarIron,
    Unknown,
}

impl Catalyst {
    /// Maps a Minecraft registry item ID (e.g. "minecraft:coal") to a Catalyst variant.
    pub fn from_item_id(item_id: &str) -> Self {
        match item_id {
            "minecraft:coal" | "minecraft:charcoal" => Self::Coal,
            "minecraft:amethyst_shard" => Self::AmethystShard,
            "minecraft:ender_pearl" => Self::EnderPearl,
            "minecraft:lapis_lazuli" => Self::LapisLazuli,
            "minecraft:rotten_flesh"
            | "minecraft:poisonous_potato"
            | "minecraft:bone"
            | "minecraft:sculk" => Self::WrathOffering,
            "minecraft:echo_shard" => Self::EchoShard,
            "minecraft:blaze_powder" => Self::BlazePowder,
            "minecraft:gold_ingot" => Self::GoldIngot,
            "minecraft:iron_sword" | "minecraft:diamond_sword" => Self::TemperableBlade,
            "secretfire:raw_star_iron" => Self::RawStarIron,
            _ => Self::Unknown,
        }
    }

    pub fn is_divination(self) -> bool {
        matches!(self, Self::AmethystShard | Self::EnderPearl | Self::LapisLazuli)
    }
}
