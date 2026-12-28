//! The plugin channels Obsidian handles itself, before the mods.

/// Whether a guest's plugin channel message is for one of Obsidian's own handlers in
/// `lan_guest_packet` (its `CustomPayload` arms), not for the mods.
pub(super) fn obsidian_channel(channel: &str) -> bool {
    [
        obsidian_protocol::quiet::CHANNEL,
        obsidian_protocol::mod_net::CHANNEL,
        obsidian_client::lod_net::CHANNEL,
        obsidian_client::lan::recipes::TRANSFER_CHANNEL,
    ]
    .contains(&channel)
}
