"""Create a Blender project and a studio preview of the generated glTF model."""
from pathlib import Path
import math
import bpy
from mathutils import Vector

project = Path(__file__).resolve().parents[1]
out = project / 'model-assets' / 'kor-zirhli-savasci'
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete(use_global=False)
bpy.context.scene.render.fps = 20
bpy.ops.import_scene.gltf(filepath=str(out / 'kor_zirhli_savasci.glb'))
model_objects = set(bpy.context.scene.objects)

scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 32
scene.cycles.use_denoising = True
scene.render.resolution_x = 1000
scene.render.resolution_y = 1200
scene.render.resolution_percentage = 100
scene.render.image_settings.file_format = 'PNG'
scene.render.film_transparent = False
scene.world.color = (0.035, 0.035, 0.035)
scene.render.fps = 20
scene.frame_start = 1
scene.frame_end = 60

world = scene.world
world.use_nodes = True
world.node_tree.nodes['Background'].inputs['Color'].default_value = (0.035, .041, .055, 1)
world.node_tree.nodes['Background'].inputs['Strength'].default_value = .68

def area_light(name, location, color, power, size, target):
    data = bpy.data.lights.new(name, type='AREA')
    data.energy = power
    data.color = color
    data.shape = 'DISK'
    data.size = size
    obj = bpy.data.objects.new(name, data)
    scene.collection.objects.link(obj)
    obj.location = location
    obj.rotation_euler = (Vector(target) - obj.location).to_track_quat('-Z', 'Y').to_euler()

area_light('Sicak ana isik', (-35, -70, 78), (1.0,.78,.53), 21000, 42, (0,0,24))
area_light('Yumusak dolgu', (42, -38, 55), (.67,.75,1.0), 16000, 34, (0,0,25))
area_light('Arka cizgi', (0, 38, 65), (1.0,.36,.12), 13000, 28, (0,0,27))

camera_data = bpy.data.cameras.new('Kamera')
camera = bpy.data.objects.new('Kamera', camera_data)
scene.collection.objects.link(camera)
camera.location = (34, -150, 69)
target = Vector((2, 0, 25.5))
camera.rotation_euler = (target - camera.location).to_track_quat('-Z', 'Y').to_euler()
camera_data.type = 'ORTHO'
camera_data.ortho_scale = 68
scene.camera = camera

# A neutral floor makes the model's feet and shadows easy to read.
bpy.ops.mesh.primitive_plane_add(size=250, location=(0,0,-.12))
floor = bpy.context.object
floor.name = 'Zemin - sadece onizleme'
floor_mat = bpy.data.materials.new('Zemin')
floor_mat.diffuse_color = (.042,.047,.058,1)
floor_mat.use_nodes = True
floor_mat.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value = (.042,.047,.058,1)
floor_mat.node_tree.nodes['Principled BSDF'].inputs['Roughness'].default_value = .92
floor.data.materials.append(floor_mat)

scene.view_settings.view_transform = 'AgX'
scene.view_settings.exposure = .65
scene.use_nodes = True
nodes = scene.node_tree.nodes
nodes.clear()
render_layer = nodes.new('CompositorNodeRLayers')
glare = nodes.new('CompositorNodeGlare')
glare.glare_type = 'FOG_GLOW'
glare.quality = 'HIGH'
glare.threshold = 1.5
glare.mix = -.9
composite = nodes.new('CompositorNodeComposite')
scene.node_tree.links.new(render_layer.outputs['Image'], glare.inputs['Image'])
scene.node_tree.links.new(glare.outputs['Image'], composite.inputs['Image'])

scene.frame_set(1)
scene.render.filepath = str(out / 'onizleme.png')
bpy.ops.wm.save_as_mainfile(filepath=str(out / 'kor_zirhli_savasci.blend'))
bpy.ops.render.render(write_still=True)
print('Imported model objects:', len(model_objects))
print('Imported actions:', ', '.join(a.name for a in bpy.data.actions))
