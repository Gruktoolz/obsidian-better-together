fn main() {
    // PGO instrumented builds pass `--cfg obsidian_pgo` (obsidian_nucleos.rs).
    println!("cargo::rustc-check-cfg=cfg(obsidian_pgo)");
}
