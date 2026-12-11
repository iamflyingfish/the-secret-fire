"""Render a lightweight preview loop from the generated Blender project."""
from pathlib import Path
import bpy

project = Path(__file__).resolve().parents[1]
output = project / 'model-assets' / 'kor-zirhli-savasci'
frames = project / 'build' / 'modeling-tools' / 'model-preview-frames'
frames.mkdir(parents=True, exist_ok=True)

bpy.ops.wm.open_mainfile(filepath=str(output / 'kor_zirhli_savasci.blend'))
scene = bpy.context.scene
scene.render.resolution_x = 500
scene.render.resolution_y = 600
scene.render.resolution_percentage = 100
scene.cycles.samples = 8
scene.cycles.use_denoising = True
scene.camera.data.ortho_scale = 76

def activate_clip(name):
    for obj in scene.objects:
        ad = obj.animation_data
        if not ad:
            continue
        ad.action = None
        for track in ad.nla_tracks:
            track.mute = track.name != name

number = 0
for clip, samples in [('bekleme', range(1, 60, 5)), ('kilic_saldirisi', range(1, 26, 2))]:
    activate_clip(clip)
    for frame in samples:
        scene.frame_set(frame)
        scene.render.filepath = str(frames / f'frame_{number:03d}.png')
        bpy.ops.render.render(write_still=True)
        number += 1
print(f'Rendered {number} preview frames in {frames}')
