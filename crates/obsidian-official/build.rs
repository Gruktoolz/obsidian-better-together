//! Gives the Windows executable Obsidian's icon and its stack, as obsidian-client's
//! (`packaging/windows/exe.rs`).
#[path = "../../packaging/windows/exe.rs"]
mod windows_exe;

fn main() {
    windows_exe::resources("obsidian-official");
}
