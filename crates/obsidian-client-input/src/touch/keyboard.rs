//! Stable physical-key identity and native input mapping for touch-created keys.
use winit::keyboard::KeyCode;

#[derive(Clone, Copy, Debug)]
pub struct KeyPreset {
    pub id: &'static str,
    pub label: &'static str,
    pub codes: &'static [KeyCode],
}

pub const KEY_PRESETS: &[KeyPreset] = &[
    KeyPreset {
        id: "letras/A",
        label: "A",
        codes: &[KeyCode::KeyA],
    },
    KeyPreset {
        id: "letras/B",
        label: "B",
        codes: &[KeyCode::KeyB],
    },
    KeyPreset {
        id: "letras/C",
        label: "C",
        codes: &[KeyCode::KeyC],
    },
    KeyPreset {
        id: "letras/D",
        label: "D",
        codes: &[KeyCode::KeyD],
    },
    KeyPreset {
        id: "letras/E",
        label: "E",
        codes: &[KeyCode::KeyE],
    },
    KeyPreset {
        id: "letras/F",
        label: "F",
        codes: &[KeyCode::KeyF],
    },
    KeyPreset {
        id: "letras/G",
        label: "G",
        codes: &[KeyCode::KeyG],
    },
    KeyPreset {
        id: "letras/H",
        label: "H",
        codes: &[KeyCode::KeyH],
    },
    KeyPreset {
        id: "letras/I",
        label: "I",
        codes: &[KeyCode::KeyI],
    },
    KeyPreset {
        id: "letras/J",
        label: "J",
        codes: &[KeyCode::KeyJ],
    },
    KeyPreset {
        id: "letras/K",
        label: "K",
        codes: &[KeyCode::KeyK],
    },
    KeyPreset {
        id: "letras/L",
        label: "L",
        codes: &[KeyCode::KeyL],
    },
    KeyPreset {
        id: "letras/M",
        label: "M",
        codes: &[KeyCode::KeyM],
    },
    KeyPreset {
        id: "letras/N",
        label: "N",
        codes: &[KeyCode::KeyN],
    },
    KeyPreset {
        id: "letras/O",
        label: "O",
        codes: &[KeyCode::KeyO],
    },
    KeyPreset {
        id: "letras/P",
        label: "P",
        codes: &[KeyCode::KeyP],
    },
    KeyPreset {
        id: "letras/Q",
        label: "Q",
        codes: &[KeyCode::KeyQ],
    },
    KeyPreset {
        id: "letras/R",
        label: "R",
        codes: &[KeyCode::KeyR],
    },
    KeyPreset {
        id: "letras/S",
        label: "S",
        codes: &[KeyCode::KeyS],
    },
    KeyPreset {
        id: "letras/T",
        label: "T",
        codes: &[KeyCode::KeyT],
    },
    KeyPreset {
        id: "letras/U",
        label: "U",
        codes: &[KeyCode::KeyU],
    },
    KeyPreset {
        id: "letras/V",
        label: "V",
        codes: &[KeyCode::KeyV],
    },
    KeyPreset {
        id: "letras/W",
        label: "W",
        codes: &[KeyCode::KeyW],
    },
    KeyPreset {
        id: "letras/X",
        label: "X",
        codes: &[KeyCode::KeyX],
    },
    KeyPreset {
        id: "letras/Y",
        label: "Y",
        codes: &[KeyCode::KeyY],
    },
    KeyPreset {
        id: "letras/Z",
        label: "Z",
        codes: &[KeyCode::KeyZ],
    },
    KeyPreset {
        id: "numeros/0",
        label: "0",
        codes: &[KeyCode::Digit0],
    },
    KeyPreset {
        id: "numeros/1",
        label: "1",
        codes: &[KeyCode::Digit1],
    },
    KeyPreset {
        id: "numeros/2",
        label: "2",
        codes: &[KeyCode::Digit2],
    },
    KeyPreset {
        id: "numeros/3",
        label: "3",
        codes: &[KeyCode::Digit3],
    },
    KeyPreset {
        id: "numeros/4",
        label: "4",
        codes: &[KeyCode::Digit4],
    },
    KeyPreset {
        id: "numeros/5",
        label: "5",
        codes: &[KeyCode::Digit5],
    },
    KeyPreset {
        id: "numeros/6",
        label: "6",
        codes: &[KeyCode::Digit6],
    },
    KeyPreset {
        id: "numeros/7",
        label: "7",
        codes: &[KeyCode::Digit7],
    },
    KeyPreset {
        id: "numeros/8",
        label: "8",
        codes: &[KeyCode::Digit8],
    },
    KeyPreset {
        id: "numeros/9",
        label: "9",
        codes: &[KeyCode::Digit9],
    },
    KeyPreset {
        id: "funciones/F1",
        label: "F1",
        codes: &[KeyCode::F1],
    },
    KeyPreset {
        id: "funciones/F2",
        label: "F2",
        codes: &[KeyCode::F2],
    },
    KeyPreset {
        id: "funciones/F3",
        label: "F3",
        codes: &[KeyCode::F3],
    },
    KeyPreset {
        id: "funciones/F4",
        label: "F4",
        codes: &[KeyCode::F4],
    },
    KeyPreset {
        id: "funciones/F5",
        label: "F5",
        codes: &[KeyCode::F5],
    },
    KeyPreset {
        id: "funciones/F6",
        label: "F6",
        codes: &[KeyCode::F6],
    },
    KeyPreset {
        id: "funciones/F7",
        label: "F7",
        codes: &[KeyCode::F7],
    },
    KeyPreset {
        id: "funciones/F8",
        label: "F8",
        codes: &[KeyCode::F8],
    },
    KeyPreset {
        id: "funciones/F9",
        label: "F9",
        codes: &[KeyCode::F9],
    },
    KeyPreset {
        id: "funciones/F10",
        label: "F10",
        codes: &[KeyCode::F10],
    },
    KeyPreset {
        id: "funciones/F11",
        label: "F11",
        codes: &[KeyCode::F11],
    },
    KeyPreset {
        id: "funciones/F12",
        label: "F12",
        codes: &[KeyCode::F12],
    },
    KeyPreset {
        id: "especiales/ESC",
        label: "Esc",
        codes: &[KeyCode::Escape],
    },
    KeyPreset {
        id: "especiales/TAB",
        label: "Tab",
        codes: &[KeyCode::Tab],
    },
    KeyPreset {
        id: "especiales/SHIFT",
        label: "Shift",
        codes: &[KeyCode::ShiftLeft],
    },
    KeyPreset {
        id: "especiales/CTRL",
        label: "Ctrl",
        codes: &[KeyCode::ControlLeft],
    },
    KeyPreset {
        id: "especiales/WIN",
        label: "Win",
        codes: &[KeyCode::SuperLeft],
    },
    KeyPreset {
        id: "especiales/ALT",
        label: "Alt",
        codes: &[KeyCode::AltLeft],
    },
    KeyPreset {
        id: "especiales/SPACE",
        label: "Space",
        codes: &[KeyCode::Space],
    },
    KeyPreset {
        id: "especiales/ENTER",
        label: "Enter",
        codes: &[KeyCode::Enter],
    },
    KeyPreset {
        id: "especiales/BACKSPACE",
        label: "Backspace",
        codes: &[KeyCode::Backspace],
    },
    KeyPreset {
        id: "especiales/DEL",
        label: "Del",
        codes: &[KeyCode::Delete],
    },
    KeyPreset {
        id: "especiales/INS",
        label: "Ins",
        codes: &[KeyCode::Insert],
    },
    KeyPreset {
        id: "especiales/HOME",
        label: "Home",
        codes: &[KeyCode::Home],
    },
    KeyPreset {
        id: "especiales/END",
        label: "End",
        codes: &[KeyCode::End],
    },
    KeyPreset {
        id: "especiales/PGUP",
        label: "PgUp",
        codes: &[KeyCode::PageUp],
    },
    KeyPreset {
        id: "especiales/PGDN",
        label: "PgDn",
        codes: &[KeyCode::PageDown],
    },
    KeyPreset {
        id: "especiales/CAPSLOCK",
        label: "Caps",
        codes: &[KeyCode::CapsLock],
    },
    KeyPreset {
        id: "especiales/NUMLOCK",
        label: "Num",
        codes: &[KeyCode::NumLock],
    },
    KeyPreset {
        id: "especiales/PRINTSCREEN",
        label: "PrtSc",
        codes: &[KeyCode::PrintScreen],
    },
    KeyPreset {
        id: "especiales/PAUSE",
        label: "Pause",
        codes: &[KeyCode::Pause],
    },
    KeyPreset {
        id: "especiales/MENU",
        label: "Menu",
        codes: &[KeyCode::ContextMenu],
    },
    KeyPreset {
        id: "flechas/ARROW_LEFT",
        label: "←",
        codes: &[KeyCode::ArrowLeft],
    },
    KeyPreset {
        id: "flechas/ARROW_DOWN",
        label: "↓",
        codes: &[KeyCode::ArrowDown],
    },
    KeyPreset {
        id: "flechas/ARROW_RIGHT",
        label: "→",
        codes: &[KeyCode::ArrowRight],
    },
    KeyPreset {
        id: "flechas/ARROW_UP",
        label: "↑",
        codes: &[KeyCode::ArrowUp],
    },
    KeyPreset {
        id: "simbolos/BACKTICK",
        label: "`",
        codes: &[KeyCode::Backquote],
    },
    KeyPreset {
        id: "simbolos/TILDE",
        label: "~",
        codes: &[KeyCode::ShiftLeft, KeyCode::Backquote],
    },
    KeyPreset {
        id: "simbolos/EXCLAMATION",
        label: "!",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit1],
    },
    KeyPreset {
        id: "simbolos/AT",
        label: "@",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit2],
    },
    KeyPreset {
        id: "simbolos/HASH",
        label: "#",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit3],
    },
    KeyPreset {
        id: "simbolos/DOLLAR",
        label: "$",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit4],
    },
    KeyPreset {
        id: "simbolos/PERCENT",
        label: "%",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit5],
    },
    KeyPreset {
        id: "simbolos/CARET",
        label: "^",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit6],
    },
    KeyPreset {
        id: "simbolos/AMPERSAND",
        label: "&",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit7],
    },
    KeyPreset {
        id: "simbolos/ASTERISK",
        label: "*",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit8],
    },
    KeyPreset {
        id: "simbolos/LPAREN",
        label: "(",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit9],
    },
    KeyPreset {
        id: "simbolos/RPAREN",
        label: ")",
        codes: &[KeyCode::ShiftLeft, KeyCode::Digit0],
    },
    KeyPreset {
        id: "simbolos/MINUS",
        label: "-",
        codes: &[KeyCode::Minus],
    },
    KeyPreset {
        id: "simbolos/UNDERSCORE",
        label: "_",
        codes: &[KeyCode::ShiftLeft, KeyCode::Minus],
    },
    KeyPreset {
        id: "simbolos/EQUAL",
        label: "=",
        codes: &[KeyCode::Equal],
    },
    KeyPreset {
        id: "simbolos/PLUS",
        label: "+",
        codes: &[KeyCode::ShiftLeft, KeyCode::Equal],
    },
    KeyPreset {
        id: "simbolos/LBRACKET",
        label: "[",
        codes: &[KeyCode::BracketLeft],
    },
    KeyPreset {
        id: "simbolos/RBRACKET",
        label: "]",
        codes: &[KeyCode::BracketRight],
    },
    KeyPreset {
        id: "simbolos/LBRACE",
        label: "{",
        codes: &[KeyCode::ShiftLeft, KeyCode::BracketLeft],
    },
    KeyPreset {
        id: "simbolos/RBRACE",
        label: "}",
        codes: &[KeyCode::ShiftLeft, KeyCode::BracketRight],
    },
    KeyPreset {
        id: "simbolos/BACKSLASH",
        label: "\\",
        codes: &[KeyCode::Backslash],
    },
    KeyPreset {
        id: "simbolos/PIPE",
        label: "|",
        codes: &[KeyCode::ShiftLeft, KeyCode::Backslash],
    },
    KeyPreset {
        id: "simbolos/SEMICOLON",
        label: ";",
        codes: &[KeyCode::Semicolon],
    },
    KeyPreset {
        id: "simbolos/COLON",
        label: ":",
        codes: &[KeyCode::ShiftLeft, KeyCode::Semicolon],
    },
    KeyPreset {
        id: "simbolos/APOSTROPHE",
        label: "'",
        codes: &[KeyCode::Quote],
    },
    KeyPreset {
        id: "simbolos/QUOTE",
        label: "\"",
        codes: &[KeyCode::ShiftLeft, KeyCode::Quote],
    },
    KeyPreset {
        id: "simbolos/COMMA",
        label: ",",
        codes: &[KeyCode::Comma],
    },
    KeyPreset {
        id: "simbolos/PERIOD",
        label: ".",
        codes: &[KeyCode::Period],
    },
    KeyPreset {
        id: "simbolos/SLASH",
        label: "/",
        codes: &[KeyCode::Slash],
    },
    KeyPreset {
        id: "simbolos/QUESTION",
        label: "?",
        codes: &[KeyCode::ShiftLeft, KeyCode::Slash],
    },
    KeyPreset {
        id: "simbolos/LESS",
        label: "<",
        codes: &[KeyCode::ShiftLeft, KeyCode::Comma],
    },
    KeyPreset {
        id: "simbolos/GREATER",
        label: ">",
        codes: &[KeyCode::ShiftLeft, KeyCode::Period],
    },
    KeyPreset {
        id: "simbolos/YEN",
        label: "¥",
        codes: &[KeyCode::IntlYen],
    },
];

pub fn key_preset(id: &str) -> Option<&'static KeyPreset> {
    KEY_PRESETS.iter().find(|preset| preset.id == id)
}
