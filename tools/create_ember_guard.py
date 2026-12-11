"""Create an editable cuboid character and animated glTF from one model definition.

The model is an interpretation of a single supplied concept image. All geometry,
pixel textures and animation keyframes are authored here; no image is projected
onto the model. Requires Pillow and NumPy for producing the deliverables.
"""
from __future__ import annotations

import base64
import io
import json
import math
import random
import struct
import uuid
from collections import defaultdict
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw


PROJECT = Path(__file__).resolve().parents[1]
OUTPUT = PROJECT / 'model-assets' / 'kor-zirhli-savasci'
OUTPUT.mkdir(parents=True, exist_ok=True)
SIZE = 256
TILE = 64
NAMESPACE = uuid.UUID('745e53aa-1de0-4d5d-ad74-a94cefcf14d0')

MATERIALS = {
    'iron': ((37, 34, 34), (58, 53, 49), 0),
    'edge': ((23, 22, 24), (43, 39, 39), 1),
    'obsidian': ((19, 16, 28), (39, 31, 49), 2),
    'obsidian_light': ((31, 26, 43), (53, 43, 65), 3),
    'soot': ((17, 17, 20), (31, 30, 32), 4),
    'bronze': ((91, 52, 22), (153, 90, 30), 5),
    'ember': ((182, 65, 9), (245, 120, 20), 6),
    'gold': ((231, 139, 27), (255, 194, 63), 7),
    'bright': ((255, 190, 66), (255, 228, 139), 8),
    'ivory': ((247, 222, 167), (255, 251, 222), 9),
    'core': ((255, 243, 191), (255, 255, 239), 10),
    'ash': ((58, 54, 54), (80, 74, 70), 11),
    'iron_light': ((47, 43, 41), (70, 63, 58), 12),
    'ochre': ((131, 76, 22), (203, 119, 27), 13),
    'coal': ((10, 10, 14), (21, 19, 25), 14),
    'core_edge': ((245, 121, 19), (255, 167, 37), 15),
}


def uid(value):
    return str(uuid.uuid5(NAMESPACE, value))


def texture_atlas():
    image = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 255))
    draw = ImageDraw.Draw(image)
    for name, (dark, light, index) in MATERIALS.items():
        rng = random.Random(7100 + index * 43)
        ox, oy = (index % 4) * TILE, (index // 4) * TILE
        for y in range(0, TILE, 4):
            for x in range(0, TILE, 4):
                amount = rng.random() * 0.8 + (0.14 if x % 16 == 0 else 0)
                color = tuple(round(dark[c] * (1 - amount) + light[c] * amount) for c in range(3))
                draw.rectangle((ox + x, oy + y, ox + x + 3, oy + y + 3), fill=color + (255,))
        if name in ('iron', 'edge', 'iron_light', 'obsidian', 'obsidian_light'):
            for _ in range(10):
                x = rng.randrange(0, 16) * 4
                y = rng.randrange(0, 16) * 4
                length = rng.choice((4, 8, 12))
                color = tuple(max(0, int(c * .83)) for c in dark)
                draw.rectangle((ox + x, oy + y, min(ox + x + 3, ox + 63),
                                min(oy + y + length, oy + 63)), fill=color + (255,))
    return image


groups = {}
elements = []
names = set()


def group(name, origin, parent=None):
    groups[name] = {'name': name, 'origin': list(origin), 'parent': parent, 'uuid': uid('group:' + name),
                    'elements': [], 'groups': []}
    if parent:
        groups[parent]['groups'].append(name)
    return name


def cube(group_name, name, lower, upper, material, rotation=None, origin=None, glow=False):
    assert name not in names, name
    names.add(name)
    item = {'name': name, 'uuid': uid('cube:' + name), 'group': group_name,
            'from': list(map(float, lower)), 'to': list(map(float, upper)),
            'material': material, 'rotation': list(rotation or (0, 0, 0)),
            'origin': list(origin or tuple((a+b)/2 for a, b in zip(lower, upper))), 'glow': glow}
    assert all(a < b for a, b in zip(item['from'], item['to'])), name
    elements.append(item)
    groups[group_name]['elements'].append(item)
    return item


def segment(group_name, name, start, end, width, depth, material, glow=False, layer=0.0):
    ax, ay, az = start
    bx, by, bz = end
    assert abs(az-bz) < 0.0001
    length = math.hypot(bx-ax, by-ay)
    angle = -math.degrees(math.atan2(bx-ax, by-ay))
    cx, cy, cz = (ax+bx)/2, (ay+by)/2, az + layer
    return cube(group_name, name, (cx-width/2, cy-length/2, cz-depth/2),
                (cx+width/2, cy+length/2, cz+depth/2), material,
                rotation=(0, 0, angle), origin=(cx, cy, cz), glow=glow)


def slab(group_name, name, x, y, w, h, z, material, depth=.18, glow=False):
    return cube(group_name, name, (x-w/2, y-h/2, z), (x+w/2, y+h/2, z+depth), material, glow=glow)


def crack(group_name, name, points, z, color='gold', width=.32, glow=True):
    for index, (a, b) in enumerate(zip(points, points[1:])):
        segment(group_name, f'{name}_{index:02}', (a[0], a[1], z), (b[0], b[1], z),
                width, .12, color, glow=glow)


def make_geometry():
    group('root', (0, 0, 0))
    group('body', (0, 23, 0), 'root')
    group('head', (0, 37, 0), 'body')
    group('core', (0, 29, 3.4), 'body')
    group('arm_left', (-7.2, 36.0, 0), 'body')
    group('forearm_left', (-10.1, 27.2, .2), 'arm_left')
    group('arm_right', (7.2, 36.0, 0), 'body')
    group('forearm_right', (10.1, 27.2, .2), 'arm_right')
    group('leg_left', (-3.4, 20.8, 0), 'root')
    group('leg_right', (3.4, 20.8, 0), 'root')
    group('floating_left', (-6, 44, -2), 'body')
    group('floating_right', (6, 44, -2), 'body')

    # Torso and exposed fire: layered slabs keep a strongly pixelated silhouette.
    cube('body', 'torso', (-6.2, 22, -2.5), (6.2, 36.4, 2.5), 'iron')
    cube('body', 'collar', (-6.2, 35.5, -2.8), (6.2, 37.1, 3.0), 'edge')
    cube('body', 'belt', (-6.5, 21.1, -2.8), (6.5, 23.6, 3.0), 'obsidian')
    cube('body', 'belt_buckle', (-1.2, 21.2, 3.05), (1.2, 23.4, 3.25), 'bronze')
    slab('body', 'belt_lit', 0, 22.1, 1.2, .55, 3.30, 'gold', glow=True)
    for sign, suffix in ((-1, 'left'), (1, 'right')):
        x0, x1 = sorted((sign * .55, sign * 6.0))
        cube('body', f'breast_{suffix}', (x0, 31.7, 2.4), (x1, 36.0, 3.15), 'obsidian')
        slab('body', f'breast_ridge_{suffix}', sign*3.1, 34.8, 3.5, .45, 3.17, 'obsidian_light')
        slab('body', f'breast_seam_{suffix}', sign*5.25, 32.8, .52, 3.4, 3.17, 'edge')
        crack('body', f'chest_gold_{suffix}', [(sign*4.4, 34.3), (sign*3.0, 34.3),
              (sign*3.0, 33.65), (sign*1.9, 33.65)], 3.28, 'ochre', .32, False)
        crack('body', f'belt_crack_{suffix}', [(sign*5, 22.9), (sign*4.2, 22.9),
              (sign*4.2, 22.1), (sign*3.2, 22.1)], 3.3, 'gold', .28, True)

    slab('core', 'heart_backplate', 0, 28.8, 9.8, 7.8, 2.52, 'edge', depth=.18)
    slab('core', 'heart_outer', 0, 28.8, 8.0, 6.6, 2.73, 'core_edge', depth=.16, glow=True)
    slab('core', 'heart_outer_wings', 0, 28.9, 9.0, 3.1, 2.76, 'ember', depth=.16, glow=True)
    slab('core', 'heart_gold', 0, 28.9, 6.2, 6.3, 2.94, 'gold', depth=.16, glow=True)
    slab('core', 'heart_flame_lower', 0, 26.2, 3.8, 1.1, 3.10, 'bright', glow=True)
    slab('core', 'heart_flame_middle', 0, 28.5, 4.8, 4.6, 3.12, 'bright', glow=True)
    slab('core', 'heart_flame_peak', 0, 31.5, 2.3, 2.1, 3.14, 'ivory', glow=True)
    slab('core', 'heart_white', 0, 28.8, 2.6, 3.7, 3.34, 'core', glow=True)
    slab('core', 'heart_white_wide', 0, 28.8, 3.6, 1.9, 3.35, 'core', glow=True)
    for index, (x, y, w, h, material) in enumerate((
            (-3.9,31.7,.6,1.4,'ember'), (3.8,31.8,.6,1.5,'gold'),
            (-2.9,32.4,.55,1.2,'gold'), (2.8,32.4,.55,1.1,'bright'),
            (-4.2,26.5,.55,1.1,'ember'), (4.2,26.3,.55,1.4,'gold'),
            (-1.6,25.3,.60,.65,'gold'), (1.6,25.3,.60,.65,'gold'))):
        slab('core', f'heart_flame_tongue_{index}', x, y, w, h, 3.18, material, glow=True)
    for sign, suffix in ((-1, 'left'), (1, 'right')):
        for i, y in enumerate((27.2, 29.4)):
            slab('core', f'rib_{suffix}_{i}', sign*4.05, y, 2.55, .62, 3.70, 'obsidian', depth=.45)
            slab('core', f'rib_tip_{suffix}_{i}', sign*2.9, y+.18, .80, .52, 3.73, 'obsidian_light', depth=.38)

    # Solid helmet, illuminated visor and segmented, raised horns.
    cube('head', 'helmet', (-3.5, 37.1, -2.6), (3.5, 45.5, 2.7), 'edge')
    cube('head', 'helmet_crest', (-.85, 42.1, -2.8), (.85, 46.5, 2.88), 'iron_light')
    cube('head', 'faceplate', (-2.65, 37.2, 2.65), (2.65, 44.2, 3.05), 'iron')
    slab('head', 'visor_amber', 0, 40.5, 1.65, 5.4, 3.10, 'gold', glow=True)
    slab('head', 'visor_white', 0, 40.5, .8, 5.0, 3.28, 'ivory', glow=True)
    slab('head', 'visor_cross', 0, 41.4, 4.0, .65, 3.30, 'ivory', glow=True)
    slab('head', 'visor_flame_tip', 0, 43.75, .42, 1.0, 3.32, 'bright', glow=True)
    for sign, suffix in ((-1, 'left'), (1, 'right')):
        horn = [(sign*3.0, 42.2), (sign*5.9, 42.9), (sign*7.6, 44.5),
                (sign*7.8, 46.7), (sign*7.0, 48.0)]
        for i, (a, b) in enumerate(zip(horn, horn[1:])):
            segment('head', f'horn_{suffix}_{i}', (a[0],a[1],.0), (b[0],b[1],.0),
                    2.2-i*.23, 2.8-i*.25, 'obsidian' if i%2==0 else 'obsidian_light')
        slab('head', f'cheek_{suffix}', sign*2.65, 39.4, .7, 3.0, 3.0, 'edge', depth=.32)

    # Arms, hands and layered shoulder pads. Their pivots stay at the joints.
    for sign, suffix in ((-1, 'left'), (1, 'right')):
        arm = f'arm_{suffix}'
        forearm = f'forearm_{suffix}'
        x0, x1 = sorted((sign*6.3, sign*11.7))
        cube(arm, f'shoulder_{suffix}', (x0, 32.3, -2.9), (x1, 37.6, 3.0), 'iron')
        cube(arm, f'shoulder_cap_{suffix}', (x0-.25, 36.4, -3.05), (x1+.25, 37.9, 3.15), 'iron_light')
        slab(arm, f'pauldron_plate_{suffix}', sign*9.0, 34.9, 4.6, 4.2, 3.05, 'edge', depth=.20)
        slab(arm, f'pauldron_outer_rim_{suffix}', sign*11.15, 34.4, .37, 3.8, 3.27, 'bronze')
        crack(arm, f'pauldron_trim_{suffix}', [(sign*7.0, 37), (sign*7.0, 34.2),
              (sign*8.2, 34.2), (sign*8.2, 33.5), (sign*11.2, 33.5)], 3.35, 'ivory', .35, True)
        a, b = sorted((sign*8.1, sign*11.8))
        cube(arm, f'upper_arm_{suffix}', (a, 26.6, -2.3), (b, 33.1, 2.3), 'iron')
        slab(arm, f'upper_plate_{suffix}', sign*9.9, 30.0, 3.1, 5.4, 2.35, 'edge', depth=.17)
        crack(arm, f'upper_crack_{suffix}', [(sign*10.7,32.5), (sign*10.0,31.2),
              (sign*10.0,29.9), (sign*9.4,28.7)], 2.62, 'ochre', .30, False)
        a, b = sorted((sign*8.1, sign*12.3))
        cube(forearm, f'forearm_{suffix}', (a, 20.2, -2.5), (b, 27.2, 2.5), 'iron')
        slab(forearm, f'forearm_plate_{suffix}', sign*10.15, 23.8, 3.5, 6.3, 2.55, 'edge', depth=.17)
        slab(forearm, f'forearm_rim_outer_{suffix}', sign*11.65, 23.5, .25, 5.5, 2.74, 'bronze')
        slab(forearm, f'forearm_rim_inner_{suffix}', sign*8.7, 23.5, .25, 5.5, 2.74, 'bronze')
        crack(forearm, f'forearm_rune_{suffix}', [(sign*11.5,26.3), (sign*10.5,25.3),
              (sign*10.5,22.2), (sign*9.0,22.2), (sign*9.0,21.2)], 2.79, 'ochre', .29, False)
        slab(forearm, f'wrist_rim_{suffix}', sign*10.2, 20.7, 4.3, .45, 2.76, 'gold', glow=True)
        a, b = sorted((sign*8.2, sign*12.0))
        cube(forearm, f'hand_{suffix}', (a, 17.7, -2.3), (b, 20.5, 2.45), 'edge')
        for j in range(3):
            slab(forearm, f'finger_{suffix}_{j}', sign*(8.7+j*.95), 18.4, .65, 1.7, 2.48, 'iron_light')

    # Separate thigh, greave and foot plates preserve the familiar blocky silhouette.
    for sign, suffix in ((-1, 'left'), (1, 'right')):
        leg = f'leg_{suffix}'
        x0, x1 = sorted((sign*.7, sign*6.2))
        cube(leg, f'thigh_{suffix}', (x0, 12.1, -2.4), (x1, 21.4, 2.45), 'iron')
        slab(leg, f'thigh_plate_{suffix}', sign*3.45, 17.3, 4.8, 7.1, 2.5, 'edge', depth=.25)
        slab(leg, f'knee_{suffix}', sign*3.45, 12.8, 5.0, 2.7, 2.65, 'iron_light', depth=.40)
        cube(leg, f'greave_{suffix}', (x0+.2, 2.1, -2.3), (x1-.2, 12.0, 2.55), 'iron')
        slab(leg, f'greave_plate_{suffix}', sign*3.45, 7.0, 4.2, 8.8, 2.60, 'edge', depth=.22)
        cube(leg, f'boot_{suffix}', (x0-.2, 0, -2.5), (x1+.2, 2.9, 4.05), 'edge')
        slab(leg, f'boot_top_{suffix}', sign*3.45, 2.8, 5.2, .55, 3.08, 'iron_light', depth=.7)
        for j in range(3):
            slab(leg, f'toe_{suffix}_{j}', sign*(1.8+j*1.2), 1.2, .75, 1.6, 4.08, 'iron_light')
        crack(leg, f'thigh_rune_{suffix}', [(sign*2.1,20.2), (sign*2.1,17.9),
              (sign*3.0,17.9), (sign*3.0,16.2), (sign*4.8,15.1)], 2.83, 'ivory', .34, True)
        crack(leg, f'shin_rune_{suffix}', [(sign*2.0,11.2), (sign*2.8,10.4),
              (sign*2.8,7.4), (sign*4.0,6.4), (sign*4.0,3.4)], 2.90, 'ochre', .34, False)
        slab(leg, f'greave_side_rim_{suffix}', sign*5.25, 7.0, .22, 7.4, 2.91, 'bronze')

    # Long greatsword, held on the image's right side.
    weapon = 'forearm_right'
    segment(weapon, 'sword_grip', (10.8,18.2,1.7), (13.4,23.7,1.7), 1.25, 1.5, 'coal')
    segment(weapon, 'sword_grip_wrap', (11.8,20.1,2.55), (12.6,21.8,2.55), .55, .24, 'bronze')
    segment(weapon, 'sword_guard', (11.8,24.1,1.7), (17.4,22.0,1.7), 1.2, 2.0, 'obsidian')
    segment(weapon, 'sword_blade', (14.3,23.8,1.7), (25.5,48.4,1.7), 4.0, 1.15, 'obsidian')
    segment(weapon, 'sword_spine', (13.2,24.3,2.4), (24.4,48.9,2.4), .75, .30, 'obsidian_light')
    segment(weapon, 'sword_gold_edge', (16.0,23.0,1.75), (27.2,47.6,1.75), 1.0, 1.2, 'gold', glow=True)
    segment(weapon, 'sword_hot_edge', (16.2,23.1,2.45), (27.35,47.6,2.45), .40, .18, 'ivory', glow=True)
    segment(weapon, 'sword_tip', (25.5,48.4,1.7), (26.0,50.0,1.7), 2.0, 1.05, 'obsidian')
    for i, (x, y) in enumerate(((16.1,28.2), (18.0,32.4), (20.0,36.8), (22.0,41.1), (24.0,45.3))):
        cube(weapon, f'sword_ridge_{i}', (x-1.6,y-.5,2.3), (x-.35,y+.55,2.65), 'obsidian_light')

    # Segmented molten tether attached to the left fist, with an irregular loop.
    whip = [(-10.9,19.2), (-14.7,23.0), (-18.0,23.0), (-20.3,20.0),
            (-21.0,16.5), (-20.0,13.0), (-18.0,9.4), (-15.7,5.9),
            (-12.8,3.5), (-9.7,3.1), (-7.5,5.0), (-6.5,8.0),
            (-6.3,11.5), (-7.0,15.0), (-8.9,17.7)]
    for i, (a, b) in enumerate(zip(whip, whip[1:])):
        mat = 'gold' if i % 3 else 'ember'
        segment('forearm_left', f'whip_outer_{i:02}', (*a, 1.3), (*b, 1.3), 1.25, 1.25, 'bronze')
        segment('forearm_left', f'whip_fire_{i:02}', (*a, 2.01), (*b, 2.01), .82, .20, mat, glow=True)
        if i % 2 == 0:
            mx, my = (a[0]+b[0])/2, (a[1]+b[1])/2
            slab('forearm_left', f'whip_hot_{i:02}', mx, my, .45, .70, 2.14, 'bright', glow=True)
    for i, (x, y, size) in enumerate(((-20.6,22.6,.45), (-21.8,20,.35), (-19.8,8.5,.45),
                                     (-14.6,4.0,.35), (-7.0,12.6,.42), (-22.0,15.1,.30))):
        slab('forearm_left', f'whip_ash_{i}', x, y, size, size, .65, 'soot', depth=.45)

    # Floating obsidian fragments remain distinct, individually placed pieces.
    shards = [(-13.9,44.6,1.4,2.9,-22), (-13.0,48.4,1.3,3.7,-24),
              (-10.6,51.2,1.5,2.5,-48), (-15.0,40.4,1.4,2.0,28),
              (-11.2,39.1,.9,1.5,-35), (-15.7,37.3,.9,1.7,-45)]
    for sign, suffix in ((1,'left'),(-1,'right')):
        g = f'floating_{suffix}'
        for i, (x, y, w, h, angle) in enumerate(shards):
            cx = x*sign
            cube(g, f'shard_{suffix}_{i}', (cx-w/2,y-h/2,-3.0), (cx+w/2,y+h/2,-1.4),
                 'obsidian' if i%2 else 'obsidian_light', rotation=(0,0,angle*sign),
                 origin=(cx,y,-2.2))
        for i, (x, y) in enumerate(((-14.8,47),(-11.1,49),(-16.4,42))):
            slab(g, f'ash_{suffix}_{i}', x*sign,y,.35,.35,-2.8,'soot',depth=.35)


def build_animations():
    # Angles are local XYZ degrees in the same coordinate system as the model.
    return [
        {'name': 'bekleme', 'length': 3.0, 'loop': 'loop', 'bones': {
            'body': [('rotation', [(0,(0,0,0)),(.75,(0,0,.8)),(1.5,(0,0,0)),(2.25,(0,0,-.8)),(3,(0,0,0))])],
            'head': [('rotation', [(0,(0,-3,0)),(1.5,(1,3,0)),(3,(0,-3,0))])],
            'arm_left': [('rotation', [(0,(0,0,1)),(1.5,(1,0,-2)),(3,(0,0,1))])],
            'arm_right': [('rotation', [(0,(0,0,-1)),(1.5,(-1,0,2)),(3,(0,0,-1))])],
            'floating_left': [('rotation', [(0,(0,0,-2)),(1.5,(0,0,3)),(3,(0,0,-2))])],
            'floating_right': [('rotation', [(0,(0,0,2)),(1.5,(0,0,-3)),(3,(0,0,2))])],
            'core': [('scale', [(0,(1,1,1)),(.75,(1.04,1.04,1)),(1.5,(1,1,1)),(2.25,(1.04,1.04,1)),(3,(1,1,1))])],
        }},
        {'name': 'yuruyus', 'length': 1.2, 'loop': 'loop', 'bones': {
            'leg_left': [('rotation', [(0,(22,0,0)),(.3,(0,0,0)),(.6,(-22,0,0)),(.9,(0,0,0)),(1.2,(22,0,0))])],
            'leg_right': [('rotation', [(0,(-22,0,0)),(.3,(0,0,0)),(.6,(22,0,0)),(.9,(0,0,0)),(1.2,(-22,0,0))])],
            'arm_left': [('rotation', [(0,(-11,0,3)),(.6,(11,0,3)),(1.2,(-11,0,3))])],
            'arm_right': [('rotation', [(0,(10,0,-4)),(.6,(-10,0,-4)),(1.2,(10,0,-4))])],
            'body': [('rotation', [(0,(0,-2,0)),(.6,(0,2,0)),(1.2,(0,-2,0))])],
        }},
        {'name': 'kilic_saldirisi', 'length': 1.25, 'loop': 'once', 'bones': {
            'arm_right': [('rotation', [(0,(0,0,0)),(.35,(-25,0,-38)),(.57,(15,0,58)),(.85,(8,0,25)),(1.25,(0,0,0))])],
            'forearm_right': [('rotation', [(0,(0,0,0)),(.35,(-12,0,-15)),(.57,(22,0,28)),(.85,(8,0,10)),(1.25,(0,0,0))])],
            'body': [('rotation', [(0,(0,0,0)),(.35,(0,-8,-2)),(.57,(0,12,3)),(1.25,(0,0,0))])],
            'head': [('rotation', [(0,(0,0,0)),(.35,(0,5,0)),(.57,(0,-5,0)),(1.25,(0,0,0))])],
        }},
    ]


def bbmodel(atlas_bytes, animations):
    texture = {'name': 'kor_zirhi.png', 'id': '0', 'uuid': uid('texture'), 'particle': False,
               'mode': 'bitmap', 'saved': True, 'visible': True, 'width': SIZE, 'height': SIZE,
               'uv_width': SIZE, 'uv_height': SIZE, 'internal': True,
               'source': 'data:image/png;base64,' + base64.b64encode(atlas_bytes).decode('ascii')}
    texture_elements = []
    for item in elements:
        index = MATERIALS[item['material']][2]
        u, v = (index % 4) * TILE, (index // 4) * TILE
        face = {'uv': [u+.5, v+.5, u+TILE-.5, v+TILE-.5], 'texture': 0}
        texture_elements.append({'name': item['name'], 'uuid': item['uuid'], 'type': 'cube',
                                 'from': item['from'], 'to': item['to'], 'origin': item['origin'],
                                 'rotation': item['rotation'], 'autouv': 0, 'box_uv': False,
                                 'faces': {name: dict(face) for name in ('north','east','south','west','up','down')}})

    def outliner(name):
        node = groups[name]
        return {'name': name, 'origin': node['origin'], 'rotation': [0,0,0], 'uuid': node['uuid'],
                'isOpen': True, 'children': [e['uuid'] for e in node['elements']] +
                [outliner(child) for child in node['groups']]}

    bb_animations = []
    for anim in animations:
        animators = {}
        for bone, channels in anim['bones'].items():
            frames = []
            for channel, values in channels:
                for t, xyz in values:
                    frames.append({'uuid': uid(f"{anim['name']}:{bone}:{channel}:{t}"), 'channel': channel,
                                   'time': t, 'interpolation': 'linear',
                                   'data_points': [{'x': str(xyz[0]), 'y': str(xyz[1]), 'z': str(xyz[2])}]})
            animators[groups[bone]['uuid']] = {'name': bone, 'type': 'bone', 'keyframes': frames}
        bb_animations.append({'uuid': uid('animation:' + anim['name']), 'name': anim['name'],
                              'loop': anim['loop'], 'length': anim['length'], 'snapping': 20,
                              'animators': animators})
    return {'meta': {'format_version': '4.10', 'model_format': 'free', 'box_uv': False},
            'name': 'Kor Zirhli Savasci', 'model_identifier': 'kor_zirhli_savasci',
            'resolution': {'width': SIZE, 'height': SIZE}, 'elements': texture_elements,
            'outliner': [outliner('root')], 'textures': [texture], 'animations': bb_animations}


def quat_xyz(degrees):
    x, y, z = [math.radians(v) / 2 for v in degrees]
    sx, cx, sy, cy, sz, cz = math.sin(x), math.cos(x), math.sin(y), math.cos(y), math.sin(z), math.cos(z)
    return [sx*cy*cz+cx*sy*sz, cx*sy*cz-sx*cy*sz, cx*cy*sz+sx*sy*cz, cx*cy*cz-sx*sy*sz]


def rotate_xyz(vertices, degrees, center):
    qx, qy, qz, qw = quat_xyz(degrees)
    qvec = np.array([qx,qy,qz], dtype=np.float64)
    points = vertices - center
    crossed = np.cross(np.broadcast_to(qvec, points.shape), points)
    return points + 2 * (qw * crossed + np.cross(np.broadcast_to(qvec, points.shape), crossed)) + center


def glb(atlas_bytes, animations):
    doc = {'asset': {'version': '2.0', 'generator': 'Secret Fire model tool'},
           'scene': 0, 'scenes': [{'nodes': []}], 'nodes': [], 'meshes': [],
           'materials': [], 'textures': [{'sampler': 0, 'source': 0}],
           'samplers': [{'magFilter': 9728, 'minFilter': 9728, 'wrapS': 33071, 'wrapT': 33071}],
           'images': [], 'buffers': [{'byteLength': 0}], 'bufferViews': [], 'accessors': [], 'animations': []}
    binary = bytearray()

    def store(data, target=None):
        while len(binary) % 4:
            binary.append(0)
        view = {'buffer': 0, 'byteOffset': len(binary), 'byteLength': len(data)}
        if target:
            view['target'] = target
        doc['bufferViews'].append(view)
        binary.extend(data)
        return len(doc['bufferViews']) - 1

    def accessor(array, component, kind, target=None, extrema=False):
        array = np.ascontiguousarray(array)
        view = store(array.tobytes(), target)
        spec = {'bufferView': view, 'componentType': component, 'count': len(array), 'type': kind}
        if extrema:
            reshaped = array.reshape((len(array), -1))
            spec['min'] = [float(x) for x in reshaped.min(axis=0)]
            spec['max'] = [float(x) for x in reshaped.max(axis=0)]
        doc['accessors'].append(spec)
        return len(doc['accessors']) - 1

    image_view = store(atlas_bytes)
    doc['images'].append({'bufferView': image_view, 'mimeType': 'image/png', 'name': 'kor_zirhi'})
    doc['materials'] = [
        {'name': 'Zirh', 'pbrMetallicRoughness': {'baseColorTexture': {'index': 0}, 'metallicFactor': .12, 'roughnessFactor': .8}},
        {'name': 'Kor Isigi', 'pbrMetallicRoughness': {'baseColorTexture': {'index': 0}, 'metallicFactor': 0, 'roughnessFactor': .8},
         'emissiveTexture': {'index': 0}, 'emissiveFactor': [1, 1, 1]},
    ]
    node_indices = {}
    for name, group_data in groups.items():
        parent = group_data['parent']
        relative = np.array(group_data['origin'], dtype=np.float32)
        if parent:
            relative -= np.array(groups[parent]['origin'], dtype=np.float32)
        node = {'name': name, 'translation': relative.tolist(), 'children': []}
        node_indices[name] = len(doc['nodes'])
        doc['nodes'].append(node)
    for name, group_data in groups.items():
        node_index = node_indices[name]
        if group_data['parent']:
            doc['nodes'][node_indices[group_data['parent']]]['children'].append(node_index)
        else:
            doc['scenes'][0]['nodes'].append(node_index)

    # Each bone receives two combined meshes, one opaque and one emissive.
    face_data = [
        ([0,1,2,3],(0,0,1)), ([5,4,7,6],(0,0,-1)),
        ([1,5,6,2],(1,0,0)), ([4,0,3,7],(-1,0,0)),
        ([3,2,6,7],(0,1,0)), ([4,5,1,0],(0,-1,0)),
    ]
    for name, group_data in groups.items():
        primitive_list = []
        for emission in (False, True):
            positions, normals, uvs, indices = [], [], [], []
            for item in group_data['elements']:
                if item['glow'] != emission:
                    continue
                x0,y0,z0 = item['from']
                x1,y1,z1 = item['to']
                corners = np.array([[x0,y0,z1],[x1,y0,z1],[x1,y1,z1],[x0,y1,z1],
                                    [x0,y0,z0],[x1,y0,z0],[x1,y1,z0],[x0,y1,z0]], dtype=np.float64)
                corners = rotate_xyz(corners, item['rotation'], np.array(item['origin']))
                corners -= np.array(group_data['origin'])
                tile = MATERIALS[item['material']][2]
                u0, v0 = ((tile%4)*TILE+.5)/SIZE, ((tile//4)*TILE+.5)/SIZE
                u1, v1 = ((tile%4+1)*TILE-.5)/SIZE, ((tile//4+1)*TILE-.5)/SIZE
                tex = [(u0,v1),(u1,v1),(u1,v0),(u0,v0)]
                for ids, normal in face_data:
                    start = len(positions)
                    positions.extend(corners[ids])
                    n = rotate_xyz(np.array([normal], dtype=np.float64), item['rotation'], np.zeros(3))[0]
                    normals.extend([n]*4)
                    uvs.extend(tex)
                    indices.extend((start,start+1,start+2,start,start+2,start+3))
            if positions:
                attrs = {'POSITION': accessor(np.array(positions, dtype='<f4'),5126,'VEC3',34962,True),
                         'NORMAL': accessor(np.array(normals, dtype='<f4'),5126,'VEC3',34962),
                         'TEXCOORD_0': accessor(np.array(uvs, dtype='<f4'),5126,'VEC2',34962)}
                primitive_list.append({'attributes': attrs, 'indices': accessor(np.array(indices,dtype='<u4'),5125,'SCALAR',34963),
                                       'material': int(emission)})
        if primitive_list:
            mesh_index = len(doc['meshes'])
            doc['meshes'].append({'name': name + '_mesh', 'primitives': primitive_list})
            doc['nodes'][node_indices[name]]['mesh'] = mesh_index

    for anim in animations:
        result = {'name': anim['name'], 'samplers': [], 'channels': []}
        for bone, channels in anim['bones'].items():
            for channel, keyframes in channels:
                times = np.array([p[0] for p in keyframes], dtype='<f4')
                if channel == 'rotation':
                    values = np.array([quat_xyz(p[1]) for p in keyframes], dtype='<f4')
                    gltf_channel, value_type = 'rotation', 'VEC4'
                else:
                    values = np.array([p[1] for p in keyframes], dtype='<f4')
                    gltf_channel, value_type = channel, 'VEC3'
                sampler = {'input': accessor(times,5126,'SCALAR',extrema=True),
                           'output': accessor(values,5126,value_type), 'interpolation': 'LINEAR'}
                sampler_index = len(result['samplers'])
                result['samplers'].append(sampler)
                result['channels'].append({'sampler': sampler_index,
                                           'target': {'node': node_indices[bone], 'path': gltf_channel}})
        doc['animations'].append(result)
    for node in doc['nodes']:
        if not node.get('children'):
            node.pop('children', None)
    while len(binary) % 4:
        binary.append(0)
    doc['buffers'][0]['byteLength'] = len(binary)
    encoded = json.dumps(doc, separators=(',', ':'), ensure_ascii=True).encode('utf-8')
    encoded += b' ' * ((-len(encoded)) % 4)
    total = 12 + 8 + len(encoded) + 8 + len(binary)
    return (struct.pack('<4sII', b'glTF', 2, total) + struct.pack('<I4s', len(encoded), b'JSON') + encoded +
            struct.pack('<I4s', len(binary), b'BIN\x00') + binary)


def main():
    make_geometry()
    animations = build_animations()
    texture = texture_atlas()
    buffer = io.BytesIO()
    texture.save(buffer, format='PNG', optimize=True)
    atlas = buffer.getvalue()
    (OUTPUT / 'kor_zirhi.png').write_bytes(atlas)
    (OUTPUT / 'kor_zirhli_savasci.bbmodel').write_text(
        json.dumps(bbmodel(atlas, animations), indent=2, ensure_ascii=False), encoding='utf-8')
    (OUTPUT / 'kor_zirhli_savasci.glb').write_bytes(glb(atlas, animations))
    print(f'Output: {OUTPUT}')
    print(f'Geometry: {len(elements)} cuboids, {len(groups)} motion groups')
    print('Animations:', ', '.join(a['name'] for a in animations))


if __name__ == '__main__':
    main()
