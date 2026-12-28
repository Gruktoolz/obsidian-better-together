#!/usr/bin/env python3
"""Extract original interface PNGs from the owner's local Bedrock APK or game folder.

Outputs stay under .local and can be merged into a personal Obsidian resource ZIP.
No game binaries or extracted textures are included in source/public APKs.
"""
import argparse
import hashlib
import json
import zipfile
from pathlib import Path
from extract_bedrock_controls import unpack

UI = {'perspective.png', 'button_borderless_light.png', 'button_borderless_lightpressed.png', 'chat_keyboard.png', 'chat_keyboard_hover.png', 'chat_send.png',
      'chat_down_arrow.png', 'close_button_default.png', 'close_button_pressed.png',
      'text_edit_base.png', 'text_edit_hover.png', 'hotbar_0.png',
      'selected_hotbar_slot.png', 'elipses.png', 'joystick_frame.png', 'joystick_knob.png',
      'attack.png', 'attack_pressed.png', 'interact.png', 'interact_pressed.png',
      'jump.png', 'jump_pressed.png', 'sneak.png', 'sneak_pressed.png',
      'sprint.png', 'sprint_pressed.png'}
SHEETS = {'gui.png'}

def extract(source, output):
    archive = zipfile.ZipFile(source) if source.is_file() else None
    prefix = 'assets/assets/resource_packs/vanilla/__brarchive/'
    manifest = []
    try:
        for relative, wanted, dest in [
            ('textures/gui/controls.brarchive', None, 'controls'),
            ('textures/gui.brarchive', SHEETS, 'ui'),
            ('textures/ui.brarchive', UI, 'ui'),
        ]:
            if archive:
                raw = archive.read(prefix + relative)
            else:
                raw = (source / 'resource_packs/vanilla/__brarchive' / relative).read_bytes()
            files = unpack(raw, wanted)
            if wanted and (missing := wanted - files.keys()):
                raise ValueError(f'Missing original assets: {sorted(missing)}')
            for name, data in files.items():
                target = output / 'assets/minecraft/textures/gui/bedrock' / dest / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
                # Existing Obsidian action controls use the controls/ namespace.
                if dest == 'ui' and name in {
                    'attack.png', 'attack_pressed.png', 'interact.png', 'interact_pressed.png',
                    'jump.png', 'jump_pressed.png', 'sneak.png', 'sneak_pressed.png',
                    'sprint.png', 'sprint_pressed.png', 'joystick_frame.png', 'joystick_knob.png',
                }:
                    alias = output / 'assets/minecraft/textures/gui/bedrock/controls' / name
                    alias.parent.mkdir(parents=True, exist_ok=True)
                    alias.write_bytes(data)
                manifest.append({'file': str(target.relative_to(output)), 'source_archive': relative,
                                 'source_name': name, 'sha256': hashlib.sha256(data).hexdigest()})
    finally:
        if archive:
            archive.close()
    (output/'bedrock-ui-source.json').write_text(json.dumps({'source': source.name, 'files': manifest}, indent=2)+'\n')
    return len(manifest)

if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source',type=Path)
    parser.add_argument('--output',type=Path,default=Path('.local/android/bedrock-ui'))
    args=parser.parse_args()
    print(f'Extracted {extract(args.source,args.output)} original PNGs to {args.output}')
