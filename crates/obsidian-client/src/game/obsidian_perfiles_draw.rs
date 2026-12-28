//! Obsidian (module `controles-perfiles`): draws the profile controls with the prototype's artwork (`Dibujo.kt`, file by
//! file). The art lives in the HUD atlas as `obsidian/controles/<name>` (`obsidian-client-render/src/obsidian_controles_arte.rs`);
//! the hotbar mirror shows the game's real items and selected slot. Sizes are fractions of the screen height, so the
//! same profile fits every phone.
use super::*;
use super::obsidian_perfiles::ObsEditor;
use obsidian_client::hud::Rect;
use obsidian_client_core::lang;
use obsidian_client_input::perfiles::modelo::{Contexto, Control, Tipo};
use obsidian_client_input::perfiles::motor::Motor;
use obsidian_client_render::obsidian_controles_arte::{PREFIJO, es_ficha};

const ORO: u32 = rgba(255, 205, 60, 255);
const VERDE: u32 = rgba(90, 225, 130, 255);
/// The glow of the open wheel: the prototype's violet, diffused (`Obs.Violeta`).
const BRILLO: (u8, u8, u8) = (155, 107, 255);

/// Action id -> the HUD tile that shows it (`Sprites.porAccion`).
fn sprite_de_accion(accion: &str) -> Option<&'static str> {
    Some(match accion {
        "saltar" => "jump",
        "agachar" => "sneak",
        "atacar" => "attack",
        "usar" => "interact",
        "correr" => "sprint",
        "adelante" => "up",
        "atras" => "down",
        "izq" => "left",
        "der" => "right",
        "chat" => "chat",
        "pausa" => "pause",
        "tecla:f" => "swap",
        "perspectiva" => "perspective",
        _ => return None,
    })
}

impl Game<'_> {
    pub(super) fn rect_arte(&self, nombre: &str) -> Option<Rect> {
        self.gui.atlas.sprites.get(&format!("{PREFIJO}{nombre}")).copied()
    }
    /// A sprite centred on (cx, cy), `mitad` its half size; the proportion is kept (an icon is never stretched).
    pub(super) fn arte(&self, batch: &mut HudBatch, nombre: &str, cx: f32, cy: f32, mitad: f32, alpha: u8, brillo: u8) -> bool {
        let Some(r) = self.rect_arte(nombre) else { return false };
        let esc = (mitad * 2.0) / r.w.max(r.h).max(1) as f32;
        let (dw, dh) = (r.w as f32 * esc, r.h as f32 * esc);
        batch.rect_uv(cx - dw / 2.0, cy - dh / 2.0, dw, dh, r, rgba(brillo, brillo, brillo, alpha));
        true
    }
    pub(super) fn marco(&self, batch: &mut HudBatch, x: f32, y: f32, w: f32, h: f32, g: f32, color: u32) {
        let a = &self.gui.atlas;
        batch.fill(a, x, y, w, g, color);
        batch.fill(a, x, y + h - g, w, g, color);
        batch.fill(a, x, y, g, h, color);
        batch.fill(a, x + w - g, y, g, h, color);
    }
    /// Text centred on (cx, cy), shrunk to fit `ancho`, with the shadow the game's font gives.
    pub(super) fn texto_perfil(&self, batch: &mut HudBatch, texto: &str, cx: f32, cy: f32, ancho: f32, color: u32) {
        if texto.is_empty() {
            return;
        }
        let atlas = &self.gui.atlas;
        let w = atlas.font.width(texto).max(1.0);
        let escala = (ancho / w).min(1.6).max(0.4);
        let inicio = batch.vertices.len();
        batch.text(atlas, texto, cx - w / 2.0, cy - 4.0, color, true);
        batch.scale_since(inicio, cx, cy, escala, escala);
    }
    /// A wide button: the Bedrock `large_button` in nine pieces (corners keep their size, the middle stretches).
    pub(super) fn boton9(&self, batch: &mut HudBatch, x: f32, y: f32, w: f32, h: f32, pulsado: bool, alpha: u8) {
        let Some(r) = self.rect_arte(if pulsado { "large_button_pressed" } else { "large_button" }) else {
            batch.fill(&self.gui.atlas, x, y, w, h, rgba(139, 139, 139, alpha));
            return;
        };
        let b = 3.0_f32;
        let e = h / r.h.max(1) as f32;
        let eb = (b * e).min(w / 2.0);
        let (du, dv) = ((r.u1 - r.u0) / r.w.max(1) as f32, (r.v1 - r.v0) / r.h.max(1) as f32);
        let xs = [0.0, eb, w - eb, w];
        let ys = [0.0, eb, h - eb, h];
        let us = [0.0, b, r.w as f32 - b, r.w as f32];
        let vs = [0.0, b, r.h as f32 - b, r.h as f32];
        let color = rgba(255, 255, 255, alpha);
        for i in 0..3 {
            for j in 0..3 {
                let sub = Rect { u0: r.u0 + us[i] * du, u1: r.u0 + us[i + 1] * du, v0: r.v0 + vs[j] * dv, v1: r.v0 + vs[j + 1] * dv, w: (us[i + 1] - us[i]) as u32, h: (vs[j + 1] - vs[j]) as u32 };
                batch.rect_uv(x + xs[i], y + ys[j], xs[i + 1] - xs[i], ys[j + 1] - ys[j], sub, color);
            }
        }
    }
    /// Text that must fit a box: shrunk to its width and to its height (the font is 8 px tall).
    pub(super) fn texto_caja(&self, batch: &mut HudBatch, texto: &str, cx: f32, cy: f32, ancho: f32, alto: f32, color: u32) {
        if texto.is_empty() {
            return;
        }
        let atlas = &self.gui.atlas;
        let w = atlas.font.width(texto).max(1.0);
        let escala = (ancho / w).min(alto / 8.0).min(1.6).max(0.3);
        let inicio = batch.vertices.len();
        batch.text(atlas, texto, cx - w / 2.0, cy - 4.0, color, true);
        batch.scale_since(inicio, cx, cy, escala, escala);
    }
    /// The plate every button shares (`placa`), or a grey square while the art is missing.
    pub(super) fn placa(&self, batch: &mut HudBatch, cx: f32, cy: f32, m: f32, pulsado: bool, alpha: u8) {
        if !self.arte(batch, if pulsado { "placa_pressed" } else { "placa" }, cx, cy, m, alpha, 255) {
            batch.fill(&self.gui.atlas, cx - m, cy - m, m * 2.0, m * 2.0, rgba(139, 139, 139, alpha));
        }
    }
    /// An object chip: the hotbar slot frame, the object (the real one of that slot) and its number.
    pub(super) fn ficha_objeto(&self, batch: &mut HudBatch, cx: f32, cy: f32, r: f32, icono: Option<&str>, accion: Option<&str>, activa: bool, alpha: u8) {
        let m = r * 0.9;
        batch.fill(&self.gui.atlas, cx - m, cy - m + r * 0.07, m * 2.0, m * 2.0, rgba(0, 0, 0, 115));
        if !self.arte(batch, "hotbar_0", cx, cy, m, alpha, 255) {
            batch.fill(&self.gui.atlas, cx - m, cy - m, m * 2.0, m * 2.0, rgba(139, 139, 139, alpha));
        }
        let n = accion.and_then(|a| a.strip_prefix("hotbar_")).and_then(|n| n.parse::<usize>().ok());
        if matches!(accion, Some("mano2" | "usar_mano2")) {
            // the second hand's frame: shows what the off hand holds; a tap swaps it with the main hand
            if let Some(stack) = self.offhand.as_ref() {
                self.objeto_real(batch, stack, cx, cy, m * 0.62);
            }
        } else if accion == Some("hotbar_sel") {
            // the mirror frame: whatever is selected on the hotbar now
            if let Some(stack) = self.inventory.get(self.selected).and_then(|s| s.as_ref()) {
                self.objeto_real(batch, stack, cx, cy, m * 0.62);
            }
        } else if let Some(stack) = n.and_then(|n| self.inventory.get(n - 1)).and_then(|s| s.as_ref()) {
            self.objeto_real(batch, stack, cx, cy, m * 0.62);
        } else if accion == Some("equipar") && icono.is_some_and(|i| self.rect_arte(i).is_some()) {
            self.arte(batch, icono.unwrap_or_default(), cx, cy, m * 0.62, 255, 255);
        } else if let Some(n) = n {
            self.texto_perfil(batch, &n.to_string(), cx, cy, m, rgba(255, 255, 255, 140));
        }
        if activa {
            self.arte(batch, "selected_hotbar_slot", cx, cy, m * 1.12, 255, 255);
        }
    }
    /// The game's own item model, scaled so its 16 px fit `mitad * 2`.
    pub(super) fn objeto_real(&self, batch: &mut HudBatch, stack: &ItemStack, cx: f32, cy: f32, mitad: f32) {
        let inicio = batch.vertices.len();
        self.draw_item(batch, stack, cx - 8.0, cy - 8.0);
        let k = mitad * 2.0 / 16.0;
        batch.scale_since(inicio, cx, cy, k, k);
    }

    /// The factor that undoes the stretch of the picked screen resolution across the controls (1: none):
    /// Android stretches the buffer by `screen / buffer` on each axis; a control drawn `sy / sx` as wide
    /// comes out round (module `shaders-moviles`).
    fn unstretch_controls(&self) -> f32 {
        #[cfg(target_os = "android")]
        {
            let (sx, sy) = obsidian_client::android::surface_stretch();
            let factor = (sy / sx) as f32;
            if (factor - 1.0).abs() > 0.01 { return factor.clamp(0.25, 4.0); }
        }
        1.0
    }

    /// Draws the controls of the game context while playing.
    pub(super) fn draw_perfiles(&self, batch: &mut HudBatch) {
        let Some(p) = &self.obs.perfiles else { return };
        // the editor is open over the game: its own controls are what the player sees, not these
        if self.obs.recargar != ObsEditor::Ninguno {
            return;
        }
        let ctx = if matches!(self.screen, Screen::Inventory | Screen::Creative) { Contexto::Inventario } else { Contexto::Juego };
        // obsidian:hook entrada-fisica - with the HUD hidden (a pad, a keyboard), a wheel they hold
        // open still shows, and so does the joystick: its knob follows the keys or the stick, so
        // physical movement has a visible home on screen.
        if !self.obs_tactil_visible() {
            let abiertas: Vec<Control> = p.motor.perfil().controles.iter()
                .filter(|c| p.motor.sector_abierto(&c.id).is_some() || c.tipo == Tipo::Joystick)
                .cloned()
                .collect();
            self.dibujar_perfil(batch, &abiertas, ctx, Some(&p.motor), p.motor.ancho, p.motor.alto);
            return;
        }
        self.dibujar_perfil(batch, &p.motor.perfil().controles, ctx, Some(&p.motor), p.motor.ancho, p.motor.alto);
    }

    /// The controls of one context. `motor` is the live engine (fingers, toggles, open wheel); the editor passes none.
    pub(super) fn dibujar_perfil(&self, batch: &mut HudBatch, controles: &[Control], ctx: Contexto, motor: Option<&Motor>, ancho_px: f32, alto_px: f32) {
        let k = 1.0 / batch.scale;
        let (w, h) = (ancho_px * k, alto_px * k);
        let mut rueda_abierta = None;
        // obsidian:hook shaders-moviles
        let unstretch = self.unstretch_controls();
        for c in controles.iter().filter(|c| c.contexto == ctx) {
            let alpha = (255.0 * c.opacidad.clamp(0.1, 1.0)) as u8;
            let (cx, cy, r) = (c.x * w, c.y * h, c.tam * h / 2.0);
            let activo = motor.is_some_and(|m| m.pulsado(&c.id));
            let inicio = batch.vertices.len();
            match c.tipo {
                // the hotbar is the game's own, drawn where this control says (`perfiles_hotbar_transformacion`)
                Tipo::Hotbar => {}
                Tipo::Item => self.ficha_objeto(batch, cx, cy, r, c.icono.as_deref(), c.accion.as_deref(), activo, alpha),
                Tipo::Joystick => self.dibujar_joystick(batch, motor, c, cx, cy, r, alpha, k),
                Tipo::Radial => {
                    if motor.is_some_and(|m| m.sector_abierto(&c.id).is_some()) {
                        rueda_abierta = Some(c);
                    } else if !self.dibujar_icono_elegido(batch, c, cx, cy, r, activo, alpha) {
                        self.placa(batch, cx, cy, r * 0.9, false, alpha);
                        let et = if c.etiqueta.is_empty() { "◎" } else { c.etiqueta.as_str() };
                        self.texto_perfil(batch, et, cx, cy, r * 1.7, u32::MAX);
                    }
                    // obsidian:hook entrada-fisica - R or the pad's radial opener opens it.
                    if motor.is_some() && rueda_abierta.is_none() {
                        self.obs_insignia(batch, "rueda", cx, cy, r);
                    }
                }
                Tipo::Boton | Tipo::Deslizar => {
                    self.dibujar_boton(batch, c, cx, cy, r, activo, alpha);
                    // obsidian:hook entrada-fisica - the physical button that does it, in a corner.
                    self.obs_insignia(batch, c.accion.as_deref().unwrap_or_default(), cx, cy, r);
                }
                Tipo::Modos => self.dibujar_modos(batch, c, motor, w, h, alpha),
                Tipo::Camara => {}
            }
            // The control as drawn is as wide as the buffer is, not as the screen: shrunk across about its
            // own centre, it comes out as round on the screen as it was designed.
            if unstretch != 1.0 {
                batch.scale_since(inicio, cx, cy, unstretch, 1.0);
            }
        }
        // the open wheel goes over everything
        if let (Some(c), Some(m)) = (rueda_abierta, motor) {
            let inicio = batch.vertices.len();
            self.dibujar_rueda(batch, m, c, w, h, k);
            if unstretch != 1.0 {
                batch.scale_since(inicio, c.x * w, c.y * h, unstretch, 1.0);
            }
        }
    }

    fn dibujar_hotbar(&self, batch: &mut HudBatch, c: &Control, w: f32, h: f32, alpha: u8) {
        let s = c.tam * h;
        let largo = s * 9.0;
        let (an, al) = if c.vertical { (s, largo) } else { (largo, s) };
        let (x0, y0) = (c.x * w - an / 2.0, c.y * h - al / 2.0);
        let kt = s / 20.0; // screen units per texel
        let col = rgba(255, 255, 255, alpha);
        if let Some(r) = self.rect_arte("juego_hotbar") {
            if !c.vertical {
                batch.rect_uv(x0 - kt, y0 - kt, r.w as f32 * kt, r.h as f32 * kt, r, col);
            } else {
                for i in 0..9 {
                    let (a, b) = ((i * 20) as f32 / r.w as f32, (i * 20 + 22) as f32 / r.w as f32);
                    let sub = Rect { u0: r.u0 + (r.u1 - r.u0) * a, u1: r.u0 + (r.u1 - r.u0) * b.min(1.0), w: 22, ..r };
                    batch.rect_uv(x0 - kt, y0 + s * i as f32 - kt, 22.0 * kt, 22.0 * kt, sub, col);
                }
            }
        } else {
            batch.fill(&self.gui.atlas, x0, y0, an, al, rgba(0, 0, 0, 204));
        }
        for i in 0..9 {
            let (cx, cy) = if c.vertical { (x0 + s / 2.0, y0 + s * i as f32 + s / 2.0) } else { (x0 + s * i as f32 + s / 2.0, y0 + s / 2.0) };
            if let Some(stack) = self.inventory[i].as_ref() {
                self.objeto_real(batch, stack, cx, cy, 8.0 * kt);
            }
            if i == self.selected as usize {
                self.arte(batch, "juego_hotbar_selection", cx, cy, 12.0 * kt, 255, 255);
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn dibujar_joystick(&self, batch: &mut HudBatch, motor: Option<&Motor>, c: &Control, cx: f32, cy: f32, r: f32, alpha: u8, k: f32) {
        let activo = motor.and_then(|m| m.dedo_en(&c.id));
        let (bx, by) = if activo.is_some() { motor.and_then(|m| m.centro_de(&c.id)).map_or((cx, cy), |q| (q[0] * k, q[1] * k)) } else { (cx, cy) };
        let fijado = activo.is_none() && motor.is_some_and(|m| m.pulsado(&c.id));
        let tope = (bx, by - r * c.altura_auto);
        // No finger on it: a key, the D-pad or the gamepad stick still moves the knob.
        let fisico = if activo.is_none() { self.input_visual_move() } else { None };
        let (px, py) = match (activo, fisico) {
            (Some(q), _) => (q[0] * k, q[1] * k),
            (None, _) if fijado => tope,
            (None, Some([left, forward])) => (bx - left * r, by - forward * r),
            (None, None) => (bx, by),
        };
        if !self.arte(batch, "joystick_frame", bx, by, r, alpha, 255) {
            batch.fill(&self.gui.atlas, bx - r, by - r, r * 2.0, r * 2.0, rgba(30, 35, 45, alpha));
        }
        // the knob never leaves the frame by more than a radius
        let (dx, dy) = (px - bx, py - by);
        let d = (dx * dx + dy * dy).sqrt();
        let (px, py) = if d > r * 1.02 { (bx + dx * r * 1.02 / d, by + dy * r * 1.02 / d) } else { (px, py) };
        if !self.arte(batch, "joystick_knob", px, py, r * 0.42, alpha, 255) {
            batch.fill(&self.gui.atlas, px - r * 0.42, py - r * 0.42, r * 0.84, r * 0.84, rgba(200, 190, 255, alpha));
        }
        if fijado {
            batch.fill(&self.gui.atlas, px - r * 0.38, py - r * 0.38, r * 0.76, r * 0.76, rgba(255, 255, 255, 77));
        }
    }

    /// A chosen icon: a complete HUD tile alone, any other icon over the plate. Buttons and the closed radial share it.
    #[allow(clippy::too_many_arguments)]
    fn dibujar_icono_elegido(&self, batch: &mut HudBatch, c: &Control, cx: f32, cy: f32, r: f32, on: bool, alpha: u8) -> bool {
        let Some(ic) = c.icono.as_deref().filter(|i| self.rect_arte(i).is_some()) else { return false };
        if es_ficha(ic) {
            let con_variante = format!("{ic}_pressed");
            let n = if on && self.rect_arte(&con_variante).is_some() { con_variante } else { ic.to_owned() };
            let brillo = if on && n == ic { 180 } else { 255 };
            self.arte(batch, &n, cx, cy, r, alpha, brillo);
        } else {
            self.placa(batch, cx, cy, r * 0.9, on, alpha);
            // the glyphs taken from Bedrock's own tiles fill more of the plate than the item icons do
            let lado = if matches!(ic, "emote" | "construir" | "ojo") { 0.62 } else { 0.5 };
            self.arte(batch, ic, cx, cy, r * lado, alpha, 255);
        }
        true
    }

    #[allow(clippy::too_many_arguments)]
    fn dibujar_boton(&self, batch: &mut HudBatch, c: &Control, cx: f32, cy: f32, r: f32, on: bool, alpha: u8) {
        let accion = c.accion.as_deref().unwrap_or_default();
        // The button shows what the game is doing, not only the finger: flying or swimming change jump and sneak into
        // ascend and descend, riding turns sneak into dismount, and a held sprint or sneak looks pressed (Bedrock's states).
        let (vuela, nada, monta) = match self.player.as_ref() {
            Some(p) => (p.flying, p.fluids.was_touching_water, self.riding.is_some()),
            None => (false, false, false),
        };
        let del_juego = match accion {
            "saltar" => self.keys.held(Mapping::Jump),
            "agachar" => self.keys.held(Mapping::Sneak),
            "correr" => self.keys.held(Mapping::Sprint),
            _ => false,
        };
        let on = on || del_juego;
        let vertical = obsidian_client_input::touch::vertical_control_sprites(vuela, nada, false);
        let spr = match accion {
            "saltar" if vuela || nada => Some(vertical.0),
            "agachar" if monta => Some("dismount"),
            "agachar" if vuela || nada => Some(vertical.1),
            _ => sprite_de_accion(accion),
        };
        // the inventory chip: the slot frame with the three dots
        if c.icono.is_none() && accion == "inventario" && self.rect_arte("hotbar_0").is_some() {
            self.arte(batch, "hotbar_0", cx, cy, r, alpha, 255);
            self.arte(batch, "elipses", cx, cy, r * 0.62, 255, 255);
            return;
        }
        let con_variante = |n: &str| -> String {
            let p = format!("{n}_pressed");
            if on && self.rect_arte(&p).is_some() { p } else { n.to_owned() }
        };
        if self.dibujar_icono_elegido(batch, c, cx, cy, r, on, alpha) {
            return;
        }
        if c.tipo == Tipo::Boton && c.etiqueta.is_empty() {
            if let Some(s) = spr {
                let n = con_variante(s);
                let brillo = if on && n == s { 180 } else { 255 };
                if self.arte(batch, &n, cx, cy, r, alpha, brillo) {
                    return;
                }
            }
        }
        self.placa(batch, cx, cy, r * 0.9, on, alpha);
        let et = if c.etiqueta.is_empty() { self.nombre_accion_corto(accion) } else { c.etiqueta.clone() };
        self.texto_perfil(batch, &et, cx, cy, r * 1.7, if on { ORO } else { u32::MAX });
        if c.tipo == Tipo::Deslizar {
            let o = r * 0.78;
            for (d, (ox, oy)) in [("arriba", (0.0, -o)), ("abajo", (0.0, o)), ("izq", (-o, 0.0)), ("der", (o, 0.0))] {
                if c.dirs.contains_key(d) {
                    batch.fill(&self.gui.atlas, cx + ox - 2.0, cy + oy - 2.0, 4.0, 4.0, u32::MAX);
                }
            }
        }
    }

    /// A filled circle (a fan of triangles).
    pub(super) fn circulo(&self, batch: &mut HudBatch, cx: f32, cy: f32, r: f32, color: u32) {
        let atlas = &self.gui.atlas;
        let n = 48;
        for i in 0..n {
            let (a, b) = (i as f32 / n as f32 * std::f32::consts::TAU, (i + 1) as f32 / n as f32 * std::f32::consts::TAU);
            batch.fill_quad(atlas, [[cx, cy], [cx + a.cos() * r, cy + a.sin() * r], [cx + b.cos() * r, cy + b.sin() * r], [cx, cy]], color);
        }
    }
    /// A ring: the band between `r - grosor` and `r`.
    pub(super) fn aro(&self, batch: &mut HudBatch, cx: f32, cy: f32, r: f32, grosor: f32, color: u32) {
        let atlas = &self.gui.atlas;
        let n = 64;
        let dentro = (r - grosor).max(0.0);
        for i in 0..n {
            let (a, b) = (i as f32 / n as f32 * std::f32::consts::TAU, (i + 1) as f32 / n as f32 * std::f32::consts::TAU);
            batch.fill_quad(atlas, [[cx + a.cos() * r, cy + a.sin() * r], [cx + b.cos() * r, cy + b.sin() * r], [cx + b.cos() * dentro, cy + b.sin() * dentro], [cx + a.cos() * dentro, cy + a.sin() * dentro]], color);
        }
    }

    /// The name of an action for a button without an icon (translated; unknown ids show as they are).
    pub(super) fn nombre_accion_corto(&self, id: &str) -> String {
        if let Some(n) = id.strip_prefix("hotbar_") {
            return n.to_owned();
        }
        lang::get_or(&format!("obsidian.act.{id}"), id)
    }

    /// The open wheel: every option is a chip of the HUD (with its icon or number), the chosen one grows and its name shows in the centre.
    fn dibujar_rueda(&self, batch: &mut HudBatch, motor: &Motor, c: &Control, w: f32, h: f32, k: f32) {
        let n = c.sectores.len();
        if n == 0 {
            return;
        }
        let r = c.tam * h / 2.0;
        let sel = motor.sector_abierto(&c.id).unwrap_or(-1);
        let (ox, oy) = motor.centro_de(&c.id).map_or((c.x * w, c.y * h), |q| (q[0] * k, q[1] * k));
        let orbita = r * if n > 7 { 2.9 } else { 2.5 };
        batch.fill(&self.gui.atlas, 0.0, 0.0, w, h, rgba(0, 0, 0, 140));
        // a violet glow that deepens towards the centre (a radial gradient as the prototype's), and a dark ring where the options sit
        let (gr, gg, gb) = BRILLO;
        for i in 0..28 {
            self.circulo(batch, ox, oy, orbita * 1.9 * (1.0 - i as f32 / 28.0), rgba(gr, gg, gb, 3));
        }
        self.aro(batch, ox, oy, orbita + r, r * 0.5, rgba(0, 0, 0, 115));
        let paso = std::f32::consts::TAU / n as f32;
        for (i, s) in c.sectores.iter().enumerate() {
            let on = i as i32 == sel;
            let ang = -std::f32::consts::FRAC_PI_2 + paso * i as f32;
            let (x, y) = (ox + ang.cos() * orbita, oy + ang.sin() * orbita);
            let mitad = r * if on { 1.0 } else { 0.78 };
            let accion = s.accion.as_deref();
            if accion.is_some_and(|a| a.starts_with("hotbar_") || a == "equipar") {
                self.ficha_objeto(batch, x, y, mitad, s.icono.as_deref(), accion, on, 255);
            } else {
                let ic = s.icono.as_deref().or_else(|| accion.and_then(sprite_de_accion));
                match ic.filter(|i| self.rect_arte(i).is_some()) {
                    Some(i) if es_ficha(i) => {
                        let nom = if on && self.rect_arte(&format!("{i}_pressed")).is_some() { format!("{i}_pressed") } else { i.to_owned() };
                        self.arte(batch, &nom, x, y, mitad * 0.98, 255, if on && nom == i { 180 } else { 255 });
                    }
                    Some(i) => {
                        self.placa(batch, x, y, mitad * 0.9, on, 255);
                        self.arte(batch, i, x, y, mitad * 0.52, 255, 255);
                    }
                    None => {
                        self.placa(batch, x, y, mitad * 0.9, on, 255);
                        let et = if !s.etiqueta.is_empty() { s.etiqueta.clone() } else { accion.map(|a| a.trim_start_matches("msg:").chars().take(8).collect()).unwrap_or_default() };
                        self.texto_perfil(batch, &et, x, y, mitad * 1.6, if on { rgba(0, 0, 0, 255) } else { u32::MAX });
                    }
                }
            }
            if on {
                self.marco(batch, x - mitad * 0.9, y - mitad * 0.9, mitad * 1.8, mitad * 1.8, 2.5, ORO);
            }
        }
        // the centre: a circle with the name of the chosen option, "cancel", or the hint
        self.circulo(batch, ox, oy, r * 1.15, rgba(17, 12, 26, 230));
        self.aro(batch, ox, oy, r * 1.15, 3.0, rgba(0, 0, 0, 255));
        let nombre = match c.sectores.get(sel.max(0) as usize) {
            Some(s) if sel >= 0 => match s.accion.as_deref() {
                Some(a) if a.starts_with("msg:") => a[4..].to_owned(),
                _ if !s.etiqueta.is_empty() => s.etiqueta.clone(),
                Some(a) => self.nombre_accion_corto(a),
                None => String::new(),
            },
            _ if sel == -2 => lang::get_or("obsidian.rueda.cancelar", "Cancel"),
            _ => lang::get_or("obsidian.rueda.desliza", "Slide"),
        };
        self.texto_perfil(batch, &nombre, ox, oy, r * 2.0, if sel == -2 { rgba(255, 123, 123, 255) } else { VERDE });
    }

    /// The inventory's mode selector: the modes that stay on the left, the "one time" ones on the right; the active one sunk with a green frame.
    fn dibujar_modos(&self, batch: &mut HudBatch, c: &Control, motor: Option<&Motor>, w: f32, h: f32, alpha: u8) {
        use obsidian_client_input::perfiles::motor::MODOS_INV;
        let ctrl = |m: &Motor| m.geo_modos(c);
        let geo: Vec<[f32; 4]> = match motor {
            Some(m) => ctrl(m),
            None => {
                // editor: the same geometry from a throw-away engine
                let m = Motor::nuevo(obsidian_client_input::perfiles::modelo::Perfil { version: 1, nombre: String::new(), estilo: String::new(), controles: Vec::new(), sin_hotbar: false, sin_mano2: false }, w, h);
                m.geo_modos(c)
            }
        };
        let k = 1.0; // geometry is in the engine's pixels = HUD units here (the caller passes HUD-sized w/h only when scaled)
        let escala = motor.map_or(1.0, |m| w / m.ancho);
        for (i, (id, nombre, una_vez)) in MODOS_INV.iter().enumerate() {
            let r = geo[i].map(|v| v * escala * k);
            let (cx, cy, mitad) = (r[0] + r[2] / 2.0, r[1] + r[3] / 2.0, r[2] / 2.0);
            let on = motor.is_some_and(|m| m.modo_inv == *id);
            self.placa(batch, cx, cy, mitad * 0.9, on, alpha);
            let n = lang::get_or(&format!("obsidian.mode.{id}"), nombre);
            self.texto_perfil(batch, &n, cx, cy, mitad * 1.5, if on { VERDE } else { u32::MAX });
            if *una_vez {
                self.texto_perfil(batch, "1x", r[0] + r[2] - mitad * 0.28, r[1] + mitad * 0.3, mitad * 0.5, ORO);
            }
            if on {
                self.marco(batch, cx - mitad * 0.9, cy - mitad * 0.9, mitad * 1.8, mitad * 1.8, 2.0, VERDE);
            }
        }
    }
}
