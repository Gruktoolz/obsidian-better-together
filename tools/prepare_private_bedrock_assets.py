#!/usr/bin/env python3
"""Prepare the owner's local Bedrock UI as an overlay beside prepared resources."""
import argparse,hashlib,json,struct,shutil
from pathlib import Path
from extract_bedrock_controls import unpack
UI_NAMES={
 'TabTopBack.png','TabTopFront.png','dialog_background_opaque.png',
 'close_button_default_light.png','close_button_pressed_light.png',

 'StoreTopBar.png','gear.png','chevron_left.png','focus_border_white.png',
 'edit_box_indent.png','edit_box_indent_hover.png',
 'perspective.png','pocket_button_default.png','pocket_button_hover.png','pocket_button_pressed.png',
 'button_borderless_light.png','button_borderless_lighthover.png','button_borderless_lightpressed.png',
 'button_borderless_dark.png','button_borderless_darkhover.png','button_borderless_darkpressed.png',
 'settings_glyph_color_2x.png','settings_glyph_2x.png','settings_pause_menu_icon.png',
 'slider_background.png','slider_background_hover.png','slider_border.png','slider_button_default.png','slider_button_hover.png','slider_progress.png','slider_progress_hover.png',
 'close_button_default.png','close_button_hover.png','close_button_pressed.png',
 'back_button_default.png','back_button_hover.png','back_button_pressed.png',
 'dropdown_background.png','dropdown_chevron.png','dropdown_chevron_up.png',
 'checkbox_check.png','checkbox_checkHover.png','checkbox_space.png','checkbox_spaceHover.png',
 'text_edit_base.png','text_edit_hover.png','chat_keyboard.png','chat_keyboard_hover.png','chat_send.png','chat_down_arrow.png',
 'joystick_frame.png','joystick_knob.png','hotbar_0.png','selected_hotbar_slot.png','elipses.png',
 'attack.png','attack_pressed.png','interact.png','interact_pressed.png','jump.png','jump_pressed.png','sneak.png','sneak_pressed.png','sprint.png','sprint_pressed.png',
}
def prepare(source:Path,dest:Path,resources:Path):
 entries=[]
 for pack in ['vanilla_base','vanilla']:
  base=source/'resource_packs'/pack/'__brarchive'
  for relative,wanted,namespace in [('textures/ui.brarchive',UI_NAMES,'ui'),('textures/gui/controls.brarchive',None,'controls'),('textures/gui.brarchive',{'gui.png'},'ui')]:
   archive=base/relative
   if not archive.is_file():continue
   for name,blob in unpack(archive.read_bytes(),wanted).items():
    path=Path('assets/minecraft/textures/gui/bedrock')/namespace/name
    target=dest/path;target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(blob)
    resource=resources/path;resource.parent.mkdir(parents=True,exist_ok=True);resource.write_bytes(blob)
    if name in {'attack.png','attack_pressed.png','interact.png','interact_pressed.png','jump.png','jump_pressed.png','sneak.png','sneak_pressed.png','sprint.png','sprint_pressed.png','joystick_frame.png','joystick_knob.png'}:
     for root in [dest,resources]:
      alias=root/'assets/minecraft/textures/gui/bedrock/controls'/name;alias.parent.mkdir(parents=True,exist_ok=True);alias.write_bytes(blob)
    entries.append({'file':str(path),'size':len(blob),'sha256':hashlib.sha256(blob).hexdigest()})
 manifest={'schema':1,'files':entries}
 (dest/'asset-hashes.json').write_text(json.dumps(manifest,indent=2)+'\n')
 return len(entries)
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('source',type=Path);p.add_argument('--output',type=Path,default=Path('.local/android/assets'));p.add_argument('--resources',type=Path,default=Path('.local/obsidian-client/26.3'));a=p.parse_args();print(prepare(a.source,a.output,a.resources))
