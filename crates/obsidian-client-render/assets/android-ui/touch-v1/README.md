# Obsidian touch-control assets (v1)

This directory contains the small authored artwork set used by Android touch
controls. The PNGs are embedded into the Android native renderer through
`include_bytes!`, then added to the existing HUD atlas at startup.

- `source/large_button.png` is used only for user-added controls. The renderer
  adapts its 70x22 artwork to a square with a nine-slice that preserves the
  original side corners and resizes only the flat centre. Added keys such as B
  are drawn from the game font, centered over this shared plate.
- Built-in attack, interact, jump, sprint, sneak, chat, perspective, and pause
  controls continue to use their existing game/Bedrock atlas artwork and
  per-state sprites.
- The nine directional-pad glyphs are the only extra touch glyph images added
  to the atlas; they share the same plate instead of duplicating button states.
- `joystick_frame.png` and `joystick_knob.png` remain the two independent
  joystick pieces.
- Individual keyboard keycap bitmaps are not added to the HUD atlas. The
  original files under `.local/android/assets` are left intact.

The project owner identified these files as Obsidian-authored artwork. This
module does not source control artwork from Minecraft Java or require the
touch-control ZIP to be installed for these controls to render.

To change artwork, replace the corresponding source PNG and rebuild the app.
Keep the square 22x22 control-tile grid and preserve directional glyph
placement inside the central area.
