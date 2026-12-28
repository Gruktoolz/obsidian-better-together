//! The official game executable (docs/layers.md, "How a Obsidian crate plugs in").
#![forbid(unsafe_code)]

#[global_allocator]
static ALLOCATOR: obsidian_game::Allocator = obsidian_game::ALLOCATOR;

/// The mod API level this game serves, for the launcher to read without running it; `main`
/// reads it, so the linker keeps it.
static MOD_API_LEVEL: [u8; obsidian_game::MOD_API_LEVEL.len()] = obsidian_game::MOD_API_LEVEL;

fn main() {
    std::hint::black_box(&MOD_API_LEVEL);
    obsidian_official::register();
    obsidian_game::main();
}
