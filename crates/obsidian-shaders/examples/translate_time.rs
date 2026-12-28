//! How long a shader pack takes to translate on this machine, split by phase:
//! `cargo run --release -p obsidian-shaders --example translate_time -- <pack.zip>`.
//! Only the programs that need no game geometry (composite, deferred, final, compute) are read.
use std::time::Instant;

fn main() {
    let path = std::env::args().nth(1).expect("a pack path");
    let started = Instant::now();
    let pack = obsidian_shaders::Pack::open(std::path::Path::new(&path)).expect("pack");
    let mut macros = obsidian_shaders::Macros::standard();
    macros.define_renderer(4);
    let (properties, _) = obsidian_shaders::read_properties(&pack, &mut macros);
    println!("open + properties: {} ms", started.elapsed().as_millis());
    let started = Instant::now();
    let post = obsidian_shaders::load_post(
        &pack,
        std::env::args().nth(2).as_deref().unwrap_or(""),
        &properties,
        &macros,
        &Default::default(),
    );
    for n in post.notes.iter().take(8) {
        println!("note: {}", n.chars().take(300).collect::<String>());
    }
    let mut sizes: Vec<(usize, String)> = post
        .programs
        .iter()
        .filter_map(|p| {
            let m = &p.program.as_ref()?.fragment;
            let exprs: usize = m
                .functions
                .iter()
                .map(|(_, f)| f.expressions.len())
                .sum::<usize>()
                + m.entry_points
                    .iter()
                    .map(|e| e.function.expressions.len())
                    .sum::<usize>();
            Some((
                exprs,
                format!(
                    "{} ({} functions, {} types)",
                    p.name,
                    m.functions.len(),
                    m.types.len()
                ),
            ))
        })
        .collect();
    sizes.sort_by_key(|a| std::cmp::Reverse(a.0));
    for (exprs, what) in sizes.iter().take(8) {
        println!("  {exprs:>7} expressions  {what}");
    }
    let (total, compile, stages) = obsidian_shaders::translate_stats();
    println!(
        "load_post: {} ms for {} programs; translate {total} ms, of it compile {compile} ms ({stages} stages)",
        started.elapsed().as_millis(),
        post.programs.len()
    );
}
