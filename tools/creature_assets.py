"""Author Leshy's cuboid model and pixel-art textures. Requires Pillow."""
from pathlib import Path
import random
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/leshy'
CLIENT = ROOT / 'src/main/java/com/makar/leshy/client'
ATLAS = 128
SCALE = 2

# Pivots are parent-relative in Minecraft's Y-down model space.
# Each cuboid has a local origin, integer dimensions, and a material.
PARTS = [
    ('hips', 'root', (0, 10.6, 0), (0, 0, 0), [
        ('pelvis', -2.5, -1.6, -2, 5, 4, 4, 'charcoal'),
        ('hip_burl', -2, -2, .4, 4, 2, 3, 'bark'),
    ]),
    ('torso', 'hips', (0, -1.7, 0), (0, 0, 0), [
        ('spine', -1.5, -10.2, -.8, 3, 10, 3, 'charcoal'),
        ('chest', -3.5, -10, -2.7, 7, 6, 5, 'bark'),
        ('shoulder_blades', -3, -9.4, 1, 6, 5, 2, 'bark'),
        ('sternum', -.5, -8.8, -3.1, 1, 6, 1, 'charcoal'),
        ('back_split', -.5, -10.6, 2.4, 1, 6, 1, 'edge'),
        ('abdomen', -2, -4.1, -1.7, 4, 4, 3, 'charcoal'),
    ]),
    ('rib_l', 'torso', (1.3, -7.3, -2.2), (0, -.10, .36), [
        ('rib_l_top', -.5, 0, -1.1, 3, 1, 1, 'birch'),
        ('rib_l_lower', -.65, 1.8, -.85, 2, 1, 1, 'old_birch'),
    ]),
    ('rib_r', 'torso', (-1.35, -7.1, -2.25), (0, .10, -.39), [
        ('rib_r_top', -2.5, 0, -1, 3, 1, 1, 'old_birch'),
        ('rib_r_lower', -2.1, 2.1, -.8, 2, 1, 1, 'birch'),
    ]),
    ('head', 'torso', (-.12, -9.55, -1.15), (0, 0, 0), [
        ('skull_core', -2.5, -5.6, -2.25, 5, 6, 4, 'charcoal'),
        ('temple', 1.95, -4.8, -.55, 1, 4, 2, 'bark'),
        ('crown_bark', -2.4, -6.3, -.55, 5, 2, 3, 'bark'),
    ]),
    ('mask_l', 'head', (.12, 0, 0), (0, -.095, -.055), [
        ('mask_l', .13, -6.15, -3.1, 3, 7, 1, 'mask'),
        ('prong_l', .48, .34, -3, 2, 2, 1, 'old_birch'),
        ('crown_chip', 1.52, -6.8, -2.95, 1, 1, 1, 'old_birch'),
    ]),
    ('mask_r', 'head', (-.14, -.25, -.1), (0, .07, .065), [
        ('mask_r', -3.12, -6.45, -3.1, 3, 7, 1, 'mask'),
        ('prong_r', -2.62, .32, -3.05, 2, 3, 1, 'birch'),
        ('brow_chip', -2.85, -7, -2.94, 2, 1, 1, 'birch'),
    ]),
    ('jaw', 'head', (0, .05, -.95), (0, 0, 0), [
        ('jaw', -1.5, 1.6, -1.55, 3, 1, 3, 'charcoal'),
        ('jaw_edge', -1, 1.84, -1.69, 2, 1, 1, 'old_birch'),
    ]),
    ('horn_l', 'head', (1.7, -5.25, .6), (.43, .29, -.14), [
        ('bough_l', -.5, -.8, 0, 1, 2, 5, 'bark'),
        ('fork_l', -.55, -2.1, 3.75, 1, 2, 3, 'bark'),
        ('chip_l', .26, -2.3, 5.3, 1, 1, 1, 'edge'),
    ]),
    ('horn_r', 'head', (-1.72, -5.56, .48), (.56, -.37, .18), [
        ('bough_r', -.55, -.65, 0, 1, 2, 5, 'bark'),
        ('fork_r', -.9, -2.3, 3.1, 1, 2, 2, 'charcoal'),
        ('rake_r', -1.71, -.78, 3.65, 2, 1, 2, 'edge'),
    ]),
    ('arm_l', 'torso', (4.22, -7.75, -.03), (0, 0, 0), [
        ('shoulder_l', -1.32, -1.9, -1.9, 3, 4, 4, 'lichen'),
        ('upper_l', -.95, .4, -.95, 2, 7, 2, 'bark'),
        ('elbow_l', -1.28, 5.38, -1.4, 3, 2, 2, 'birch'),
    ]),
    ('fore_l', 'arm_l', (0, 7.4, 0), (0, 0, 0), [
        ('fore_l', -.99, -.45, -.92, 2, 7, 2, 'charcoal'),
        ('cuff_l', -.5, .15, -1.31, 2, 3, 1, 'old_birch'),
        ('splint_l', .52, 2.6, -.65, 1, 3, 1, 'bark'),
    ]),
    ('hand_l', 'fore_l', (0, 6.55, 0), (0, 0, 0), [
        ('palm_l', -1.28, -.16, -1, 3, 2, 2, 'bark'),
        ('thumb_l', -1.88, 1.28, -.85, 1, 2, 1, 'charcoal'),
        ('claw_l_1', -.48, 1.35, -.54, 1, 3, 1, 'claw'),
        ('claw_l_2', .98, 1.42, -.39, 1, 3, 1, 'claw'),
        ('claw_hook_l', -.45, 3.87, -1.11, 1, 1, 1, 'claw_tip'),
        ('claw_tip_l', 1.08, 3.65, -.96, 1, 1, 1, 'claw_tip'),
    ]),
    ('arm_r', 'torso', (-4.2, -7.83, .05), (0, 0, 0), [
        ('shoulder_r', -1.67, -2.03, -1.8, 3, 4, 4, 'lichen'),
        ('upper_r', -1, .2, -.98, 2, 7, 2, 'charcoal'),
        ('elbow_r', -1.62, 5.5, -1.32, 3, 2, 2, 'old_birch'),
    ]),
    ('fore_r', 'arm_r', (0, 7.4, 0), (0, 0, 0), [
        ('fore_r', -1.02, -.39, -.99, 2, 7, 2, 'bark'),
        ('cuff_r', -1.12, -.11, -1.37, 2, 3, 1, 'birch'),
        ('splint_r', -1.58, 2.48, -.72, 1, 3, 1, 'charcoal'),
    ]),
    ('hand_r', 'fore_r', (0, 6.55, 0), (0, 0, 0), [
        ('palm_r', -1.73, -.16, -1, 3, 2, 2, 'bark'),
        ('thumb_r', .84, 1.28, -.9, 1, 2, 1, 'charcoal'),
        ('claw_r_1', -.52, 1.35, -.54, 1, 3, 1, 'claw'),
        ('claw_r_2', -1.98, 1.43, -.39, 1, 3, 1, 'claw'),
        ('claw_hook_r', -.55, 3.91, -1.14, 1, 1, 1, 'claw_tip'),
        ('claw_tip_r', -2.08, 3.67, -.98, 1, 1, 1, 'claw_tip'),
    ]),
    ('leg_l', 'hips', (1.78, .15, 0), (0, 0, 0), [
        ('thigh_l', -1.13, -.04, -1.27, 3, 6, 3, 'bark'),
        ('knee_l', -.88, 4.7, -1.68, 2, 2, 2, 'old_birch'),
    ]),
    ('shin_l', 'leg_l', (0, 6.25, 0), (0, 0, 0), [
        ('shin_l', -.95, 0, -.91, 2, 5, 2, 'charcoal'),
        ('shin_plate_l', -.63, .22, -1.38, 2, 5, 1, 'birch'),
    ]),
    ('foot_l', 'shin_l', (0, 5.45, 0), (0, 0, 0), [
        ('foot_l', -.96, .05, -2.72, 3, 1, 4, 'bark'),
        ('toe_l', -.3, .46, -3.07, 2, 1, 2, 'charcoal'),
    ]),
    ('leg_r', 'hips', (-1.76, .15, 0), (0, 0, 0), [
        ('thigh_r', -1.83, -.04, -1.24, 3, 6, 3, 'charcoal'),
        ('knee_r', -1.2, 4.55, -1.73, 2, 2, 2, 'birch'),
    ]),
    ('shin_r', 'leg_r', (0, 6.25, 0), (0, 0, 0), [
        ('shin_r', -1.07, 0, -.99, 2, 5, 2, 'bark'),
        ('shin_plate_r', -1.4, .55, -1.5, 2, 4, 1, 'old_birch'),
        ('shin_chip_r', -.82, 4.07, -1.36, 1, 1, 1, 'birch'),
    ]),
    ('foot_r', 'shin_r', (0, 5.45, 0), (0, 0, 0), [
        ('foot_r', -2.03, .05, -2.7, 3, 1, 4, 'bark'),
        ('toe_r', -1.73, .46, -3.1, 2, 1, 2, 'charcoal'),
    ]),
]

PALETTE = {
    'bark': (67, 57, 48), 'charcoal': (45, 40, 35), 'edge': (114, 94, 70),
    'claw': (52, 45, 40), 'claw_tip': (92, 80, 65), 'lichen': (60, 63, 43),
    'birch': (184, 174, 151), 'old_birch': (143, 133, 109), 'mask': (198, 187, 165),
}


def paint_face(name, material, face, width, height, rng):
    tile = Image.new('RGBA', (width, height))
    draw = ImageDraw.Draw(tile)
    base = PALETTE[material]
    timber = material in {'bark', 'charcoal', 'claw', 'claw_tip', 'lichen', 'edge'}
    planes = {'top': 12, 'bottom': -17, 'front': 2, 'back': -8, 'west': -5, 'east': -3}
    for x in range(width):
        grain = rng.choice((-12, -7, -2, 4, 9)) if timber else 0
        for y in range(height):
            tone = planes[face] + grain + rng.choice((-6, -3, 0, 0, 4, 7))
            if x == 0:
                tone += 8
            if x == width-1 or y == height-1:
                tone -= 8
            color = tuple(max(0, min(255, c+tone)) for c in base)
            draw.point((x, y), fill=(*color, 255))

    if timber:
        for x in range(1, width-1, 3):
            reach = rng.randrange(1, height)
            draw.line((x, reach//2, x, reach, min(x+1, width-1), height-1), fill=(37, 31, 27, 255))
    else:
        for y in range(1, height-1, 3):
            x = rng.randrange(width)
            end = min(width-1, x+rng.randrange(1, 4))
            draw.line((x, y, end, y), fill=rng.choice(((102, 94, 77, 255), (133, 122, 102, 255), (203, 191, 166, 255))))

    if material == 'lichen' or name in {'shin_plate_r', 'brow_chip', 'crown_chip'}:
        for _ in range(max(1, width*height//16)):
            x, y = rng.randrange(width), rng.randrange(height)
            color = rng.choice(((80, 83, 53, 255), (101, 103, 65, 255), (61, 65, 44, 255)))
            draw.rectangle((x, y, min(width-1, x+1), min(height-1, y+1)), fill=color)

    if face == 'front' and material == 'mask':
        left = name == 'mask_l'
        outer = [(1, 4), (4, 3), (5, 5), (4, 9), (1, 8)] if left else [(1, 4), (4, 5), (4, 9), (2, 10), (1, 8)]
        inner = [(2, 5), (4, 4), (4, 7), (3, 8), (2, 7)] if left else [(2, 5), (3, 6), (3, 8), (2, 9)]
        draw.polygon(outer, fill=(74, 67, 55, 255))
        draw.polygon(inner, fill=(16, 15, 13, 255))
        draw.line((0, 0, 0, 3, 1, 4), fill=(57, 50, 42, 255))
        draw.line((width-1, height-1, width-2, height-4, width-2, height-5), fill=(84, 74, 59, 255))
    return tile


def model_and_textures():
    rng = random.Random(1994)
    atlas = Image.new('RGBA', (ATLAS*SCALE, ATLAS*SCALE))
    shadow = Image.new('RGBA', atlas.size)
    layers = []
    u = v = row_height = 0
    for part, parent, pivot, rotation, boxes in PARTS:
        cubes = []
        for name, x, y, z, w, h, d, material in boxes:
            width, height = 2*(w+d), h+d
            if u+width > ATLAS:
                u, v, row_height = 0, v+row_height+1, 0
            if v+height > ATLAS:
                raise ValueError(f'No UV space for {name}')
            cubes.append(f'.texOffs({u}, {v}).addBox({x}F, {y}F, {z}F, {w}F, {h}F, {d}F)')
            faces = [
                ('top', u+d, v, w, d), ('bottom', u+d+w, v, w, d),
                ('west', u, v+d, d, h), ('front', u+d, v+d, w, h),
                ('east', u+d+w, v+d, d, h), ('back', u+2*d+w, v+d, w, h),
            ]
            for face, fu, fv, fw, fh in faces:
                tile = paint_face(name, material, face, fw*SCALE, fh*SCALE, rng)
                atlas.paste(tile, (fu*SCALE, fv*SCALE))
                shade = tile.point(lambda channel: 9 + channel*7//255)
                shade.putalpha(tile.getchannel('A'))
                shadow.paste(shade, (fu*SCALE, fv*SCALE))
            u += width+1
            row_height = max(row_height, height)
        offsets = ', '.join(f'{value}F' for value in pivot+rotation)
        body = '\n                '.join(cubes)
        layers.append(f'        var {part} = {parent}.addOrReplaceChild("{part}", CubeListBuilder.create()\n'
                      f'                {body}, PartPose.offsetAndRotation({offsets}));')

    target = ASSETS / 'textures/entity'
    target.mkdir(parents=True, exist_ok=True)
    atlas.save(target/'leshy.png')
    shadow.save(target/'shadow.png')
    model = """package com.makar.leshy.client;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;

/** Birch mask and articulated roots. Geometry and UVs are authored by tools/creature_assets.py. */
final class LeshyMesh {
    private LeshyMesh() {}
    static LayerDefinition layer() {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
""" + '\n'.join(layers) + """
        return LayerDefinition.create(mesh,128,128);
    }
}
"""
    (CLIENT/'LeshyMesh.java').write_text(model, encoding='utf-8')


model_and_textures()
