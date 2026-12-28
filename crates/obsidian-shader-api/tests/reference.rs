//! The stages' WGSL against the Rust definitions: the preludes of both lines compile, the
//! frame's WGSL layout is the uploaded struct's, 0.1's WGSL is what it always was, and
//! docs/api/shaders-reference.md and shaders-reference-0.2.md are up to date. Rewrite the
//! references with `OBSIDIAN_WRITE_DOCS=1 cargo test -p obsidian-shader-api --test reference`.
use obsidian_shader_api::{Api, Frame, Pack, StageKind, compose, package::sha256_hex, reference};
use std::path::Path;

fn root() -> &'static Path {
    Path::new(concat!(env!("CARGO_MANIFEST_DIR"), "/../.."))
}

fn validate(text: &str) -> naga::Module {
    let module = naga::front::wgsl::parse_str(text)
        .unwrap_or_else(|e| panic!("{}\n{text}", e.emit_to_string(text)));
    naga::valid::Validator::new(
        naga::valid::ValidationFlags::all(),
        naga::valid::Capabilities::default(),
    )
    .validate(&module)
    .unwrap_or_else(|e| panic!("{}\n{text}", e.emit_to_string(text)));
    module
}

/// Vanilla's look, written as each stage.
fn vanilla(kind: StageKind) -> &'static str {
    match kind {
        StageKind::Sky => "fn sky(input: SkyInput) -> vec4<f32> { return input.color; }\n",
        StageKind::Material => {
            "fn material(input: MaterialInput) -> Surface {\n    \
             return Surface(input.albedo * input.tint * vec4<f32>(input.lightmap, 1.0));\n}\n"
        }
        StageKind::Vertex => {
            "fn vertex(input: VertexInput) -> vec3<f32> { return input.position; }\n"
        }
        StageKind::Weather => {
            "fn weather(input: WeatherInput) -> vec4<f32> { return input.color; }\n"
        }
        StageKind::Post => "fn post(input: PostInput) -> vec4<f32> { return input.color; }\n",
        StageKind::Tonemap => {
            "fn tonemap(input: TonemapInput) -> vec3<f32> { return input.color; }\n"
        }
    }
}

#[test]
fn every_stage_compiles_with_vanilla_s_function() {
    for api in Api::SERVED {
        for &kind in api.stages() {
            let text = format!(
                "{}{}{}",
                kind.prelude(api),
                vanilla(kind),
                kind.entries(api)
            );
            let module = validate(&text);
            assert!(
                module
                    .entry_points
                    .iter()
                    .all(|e| e.name.starts_with("obsidian_")),
                "{api} {kind:?}"
            );
        }
    }
    assert_eq!(Api::V0_1.stages().len(), 5);
    assert!(!Api::V0_1.stages().contains(&StageKind::Tonemap));
}

/// The SHA-256 of 0.1's prelude and entries of each stage, as they were before 0.2: the line
/// packs run on today doesn't move.
const PINNED_0_1: [(StageKind, &str, &str); 5] = [
    (
        StageKind::Sky,
        "2064d2e1f97fd405e0891c76eea5968cddcf3289c0cdf84422cd15ac316c2a11",
        "efb9f7c04de0a9116e94d6b57efb5ee08e3f5b5f57a5ce0371d0a213706dbd2c",
    ),
    (
        StageKind::Vertex,
        "a78d9e3e8babf27a0a386dd50119313c09a1d81c34f7711403ed912197b782f8",
        "ad8b6aa5d79adf07c18d0a3f443f2e2fccf332450a732617405fe15da2cf8afb",
    ),
    (
        StageKind::Material,
        "6f3249d55f80c1864892d39827ac38e5231292979e5b372e56d782941aa4c04b",
        "23e23542baa05cf7951f376d4f91f68fba93a2e48642aa83a59993a9c7d7bb2e",
    ),
    (
        StageKind::Weather,
        "255b40f8bb7a20075a20971eada7b02e054659b57f1e469bc5e72d6abb5a71e9",
        "8970da746a52615c43962366ebe4c326d686c89af31ea85c1ef0a076ca8870e9",
    ),
    (
        StageKind::Post,
        "d4c1a6ecfadc3329c022919f6a0029d21664168d394f8adb932f5d618d0a8318",
        "a158e1f4e5b841505c47fb2ef6024ec04a7e61bd2a4c3dab37030134d7c097fc",
    ),
];

#[test]
fn the_0_1_wgsl_is_unchanged() {
    for (kind, prelude, entries) in PINNED_0_1 {
        let have = (
            sha256_hex(kind.prelude(Api::V0_1).as_bytes()),
            sha256_hex(kind.entries(Api::V0_1).as_bytes()),
        );
        assert_eq!(have, (prelude.to_owned(), entries.to_owned()), "{kind:?}");
    }
}

/// The `Frame` struct the line's sky prelude declares, as (name, offset) and its span.
fn frame_layout(api: Api) -> (Vec<(String, usize)>, usize) {
    let text = format!("{}{}", StageKind::Sky.prelude(api), vanilla(StageKind::Sky));
    let module = validate(&text);
    let (_, ty) = module
        .types
        .iter()
        .find(|(_, t)| t.name.as_deref() == Some("Frame"))
        .expect("Frame in the prelude");
    let naga::TypeInner::Struct { members, span } = &ty.inner else {
        panic!("Frame is a struct")
    };
    let members = members
        .iter()
        .map(|m| (m.name.clone().unwrap(), m.offset as usize))
        .collect();
    (members, *span as usize)
}

#[test]
fn the_frame_s_wgsl_layout_is_the_uploaded_struct_s() {
    let rust: Vec<_> = Frame::WGSL
        .fields
        .iter()
        .zip(Frame::OFFSETS)
        .map(|(f, &o)| (f.name.to_owned(), o))
        .collect();
    let (wgsl, span) = frame_layout(Api::V0_2);
    assert_eq!(span, std::mem::size_of::<Frame>());
    assert_eq!(wgsl, rust);
    // 0.1 declares the start of the same buffer.
    let (wgsl, span) = frame_layout(Api::V0_1);
    assert_eq!(wgsl, rust[..Frame::FIELDS_0_1]);
    assert_eq!(span, rust[Frame::FIELDS_0_1].1);
}

#[test]
fn the_sample_pack_s_stages_compile() {
    let dir = root().join("crates/obsidian-shader-api/tests/samples/schema-1");
    let pack = Pack::read(&dir).unwrap();
    let m = &pack.manifest;
    let stages = [
        (StageKind::Sky, m.sky.iter().collect::<Vec<_>>()),
        (StageKind::Material, m.material.iter().collect()),
        (StageKind::Post, m.post.iter().collect()),
    ];
    for (kind, list) in stages {
        for stage in list {
            let composed = compose(&pack, kind, &stage.file);
            validate(&composed.text);
            // Errors point into the pack's own file.
            let part = composed.parts.iter().find(|(f, _)| *f == stage.file);
            let part = part.unwrap().1.clone();
            let needle = format!("fn {}(", kind.function());
            let at = part.start + composed.text[part].find(&needle).unwrap();
            let source = pack.source(&stage.file).unwrap();
            let line = source.lines().position(|l| l.starts_with(&needle)).unwrap() + 1;
            assert_eq!(composed.locate(at), (stage.file.as_str(), line, 1));
        }
    }
}

#[test]
fn the_references_are_up_to_date() {
    for api in Api::SERVED {
        let doc = reference::path(api);
        let path = root().join(doc);
        let want = reference::markdown(api);
        if std::env::var_os("OBSIDIAN_WRITE_DOCS").is_some() {
            std::fs::write(&path, &want).unwrap();
        }
        let have = std::fs::read_to_string(&path)
            .unwrap_or_default()
            .replace("\r\n", "\n");
        assert!(
            have == want,
            "{doc} is out of date: OBSIDIAN_WRITE_DOCS=1 cargo test -p obsidian-shader-api --test reference"
        );
    }
}
