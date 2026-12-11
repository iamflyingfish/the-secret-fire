"""Build detailed Minecraft-style planetary cube atlases from NASA map data.

Earth, Mars, and Moon keep the large-scale features of their source maps, while
their materials are color graded and quantized to crisp five-bit channels. The
Sun uses seamless procedural plasma instead of a flat, repeated face pattern.
"""
from pathlib import Path
import argparse

import numpy as np
from PIL import Image

FACE = 512
ART_SIZE = 384
TILE = FACE + 2
PROJECT = Path(__file__).resolve().parents[1]
DEFAULT_OUTPUT = PROJECT / 'src/main/resources/assets/secretfire/textures/cosmic'

SUN_PALETTE = np.array([
    (105, 34, 12), (134, 39, 10), (169, 46, 9), (202, 59, 10),
    (230, 78, 12), (248, 104, 18), (255, 137, 25), (255, 167, 38),
    (255, 195, 58), (255, 219, 89), (255, 235, 133), (255, 246, 185),
], dtype=np.uint8)

def cube_directions(face, size):
    axis = np.linspace(-1.0, 1.0, size, dtype=np.float32)
    s, t = np.meshgrid(axis, axis)
    one = np.ones_like(s)
    vectors = [
        (s, -t, one), (-s, -t, -one), (one, -t, -s),
        (-one, -t, s), (s, one, t), (s, -one, -t),
    ]
    x, y, z = vectors[face]
    direction = np.stack((x, y, z), axis=-1)
    return direction / np.linalg.norm(direction, axis=-1, keepdims=True)


def sample_map(source, face):
    direction = cube_directions(face, FACE)
    x, y, z = direction[..., 0], direction[..., 1], direction[..., 2]
    lon = np.arctan2(x, z)
    lat = np.arcsin(np.clip(y, -1.0, 1.0))
    height, width = source.shape[:2]
    px = (lon / (2 * np.pi) + 0.5) * width - 0.5
    py = np.clip((0.5 - lat / np.pi) * height - 0.5, 0, height - 1)
    x0, y0 = np.floor(px).astype(np.int32), np.floor(py).astype(np.int32)
    fx, fy = (px - x0)[..., None], (py - y0)[..., None]
    x1, y1 = (x0 + 1) % width, np.minimum(y0 + 1, height - 1)
    x0 %= width
    upper = source[y0, x0] * (1 - fx) + source[y0, x1] * fx
    lower = source[y1, x0] * (1 - fx) + source[y1, x1] * fx
    return np.uint8(np.clip(upper * (1 - fy) + lower * fy, 0, 255))


def remap_material(image, material):
    """Keep natural terrain structure while tuning the planet's material palette."""
    image = Image.fromarray(image).resize((ART_SIZE, ART_SIZE), Image.Resampling.LANCZOS)
    pixels = np.asarray(image).astype(np.float32)
    if material == 'earth':
        red, green, blue = pixels[..., 0], pixels[..., 1], pixels[..., 2]
        ocean = np.clip((blue - green - 4.0) / 18.0, 0.0, 1.0)
        ocean *= np.clip((82.0 - blue) / 35.0, 0.0, 1.0)
        pixels[..., 0] = red * (1.0 - 0.12 * ocean)
        pixels[..., 1] = green * (1.0 + 0.04 * ocean) + 2.0 * ocean
        pixels[..., 2] = blue * (1.0 + 0.18 * ocean) + 7.0 * ocean
    elif material == 'mars':
        red, green, blue = pixels[..., 0], pixels[..., 1], pixels[..., 2]
        pixels[..., 0] = red * 1.02 + 2.0
        pixels[..., 1] = green * 0.91 + 3.0
        pixels[..., 2] = blue * 0.82 + 4.0
        pale = np.clip((np.max(pixels, axis=-1) - 165.0) / 75.0, 0.0, 0.78)
        dusty_cap = np.array((207.0, 158.0, 118.0), dtype=np.float32)
        pixels = pixels * (1.0 - pale[..., None]) + dusty_cap * pale[..., None]
    else:
        luminance = pixels[..., 0] * 0.299 + pixels[..., 1] * 0.587 + pixels[..., 2] * 0.114
        luminance = 116.0 + (luminance - 128.0) * 1.10
        pixels[...] = luminance[..., None]

    # Five-bit channels retain relief and coastlines while removing photo softness.
    # The renderer samples this 384px art map with nearest filtering.
    pixels = np.clip(np.floor((pixels + 4.0) / 8.0) * 8.0, 0.0, 255.0).astype(np.uint8)
    return Image.fromarray(pixels, 'RGB').resize((FACE, FACE), Image.Resampling.NEAREST)


def hash3(ix, iy, iz, seed):
    with np.errstate(over='ignore'):
        x = np.asarray(ix, dtype=np.int64).astype(np.uint64)
        y = np.asarray(iy, dtype=np.int64).astype(np.uint64)
        z = np.asarray(iz, dtype=np.int64).astype(np.uint64)
        value = x * np.uint64(0x9E3779B185EBCA87)
        value ^= y * np.uint64(0xC2B2AE3D27D4EB4F)
        value ^= z * np.uint64(0x165667B19E3779F9)
        value ^= np.uint64(seed)
        value ^= value >> np.uint64(30)
        value *= np.uint64(0xBF58476D1CE4E5B9)
        value ^= value >> np.uint64(27)
        value *= np.uint64(0x94D049BB133111EB)
        value ^= value >> np.uint64(31)
    return ((value >> np.uint64(40)).astype(np.float32)) / float(1 << 24)


def noise3(direction, frequency, seed):
    q = direction * frequency
    base = np.floor(q).astype(np.int32)
    frac = q - base
    blend = frac * frac * (3.0 - 2.0 * frac)
    x, y, z = base[..., 0], base[..., 1], base[..., 2]
    u, v, w = blend[..., 0], blend[..., 1], blend[..., 2]

    n000 = hash3(x, y, z, seed)
    n100 = hash3(x + 1, y, z, seed)
    n010 = hash3(x, y + 1, z, seed)
    n110 = hash3(x + 1, y + 1, z, seed)
    n001 = hash3(x, y, z + 1, seed)
    n101 = hash3(x + 1, y, z + 1, seed)
    n011 = hash3(x, y + 1, z + 1, seed)
    n111 = hash3(x + 1, y + 1, z + 1, seed)
    lower = (n000 * (1-u) + n100 * u) * (1-v) + (n010 * (1-u) + n110 * u) * v
    upper = (n001 * (1-u) + n101 * u) * (1-v) + (n011 * (1-u) + n111 * u) * v
    return lower * (1-w) + upper * w


def generate_sun_faces():
    faces = []
    for face in range(6):
        direction = cube_directions(face, FACE)
        value = np.zeros((FACE, FACE), dtype=np.float32)
        total = 0.0
        amplitude = 1.0
        for octave, frequency in enumerate((4.5, 9.0, 18.0, 36.0, 72.0, 144.0)):
            value += noise3(direction, frequency, 0xA31 + octave * 131) * amplitude
            total += amplitude
            amplitude *= 0.52
        value /= total
        # Concentrate hot cells into small pale-gold flecks; keep most of the face
        # in layered amber and orange so the cube reads as a textured star.
        heat = np.clip((value - 0.34) / 0.34, 0.0, 0.999)
        index = np.floor(heat * len(SUN_PALETTE)).astype(np.int32)
        image = Image.fromarray(SUN_PALETTE[index])
        image = image.resize((ART_SIZE, ART_SIZE), Image.Resampling.LANCZOS)
        image = image.resize((FACE, FACE), Image.Resampling.NEAREST)
        faces.append(image)
    return faces


def pack_faces(faces, destination):
    atlas = Image.new('RGB', (TILE * 3, TILE * 2))
    for index, image in enumerate(faces):
        data = np.asarray(image.convert('RGB').resize((FACE, FACE), Image.Resampling.NEAREST))
        padded = np.pad(data, ((1, 1), (1, 1), (0, 0)), mode='edge')
        atlas.paste(Image.fromarray(padded), ((index % 3) * TILE, (index // 3) * TILE))
    atlas.save(destination, optimize=True)


def planetary_cube(filename, destination, material):
    source = np.asarray(Image.open(filename).convert('RGB'))
    faces = [remap_material(sample_map(source, i), material) for i in range(6)]
    pack_faces(faces, destination)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--source-dir', type=Path, required=True,
                        help='Directory containing earth.jpg, mars.jpg, and moon.jpg')
    parser.add_argument('--output-dir', type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    for name in ('earth', 'mars', 'moon'):
        output = args.output_dir / f'{name}_cube.png'
        planetary_cube(args.source_dir / f'{name}.jpg', output, name)
        print(f'{name}: {output}')
    sun_output = args.output_dir / 'sun_cube.png'
    pack_faces(generate_sun_faces(), sun_output)
    print(f'sun: {sun_output}')


if __name__ == '__main__':
    main()
