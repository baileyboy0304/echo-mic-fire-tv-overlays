"""Regenerate the original plugin icon. Optional authoring dependency: Pillow."""
from pathlib import Path
from PIL import Image, ImageDraw

scale = 4
image = Image.new('RGBA', (256 * scale, 256 * scale), (0, 0, 0, 0))
draw = ImageDraw.Draw(image)
def box(coords): return tuple(int(v * scale) for v in coords)
draw.rounded_rectangle(box((8, 8, 248, 248)), radius=52*scale, fill='#142B3B')
draw.rounded_rectangle(box((38, 59, 218, 183)), radius=15*scale, fill='#254A5B', outline='#7BDAD5', width=7*scale)
draw.line(box((100, 206, 156, 206)), fill='#7BDAD5', width=8*scale)
draw.line(box((128, 184, 128, 205)), fill='#7BDAD5', width=8*scale)
draw.rounded_rectangle(box((58, 82, 157, 105)), radius=7*scale, fill='#EAF7F6')
draw.rounded_rectangle(box((58, 117, 135, 140)), radius=7*scale, fill='#568997')
draw.ellipse(box((158, 121, 203, 166)), fill='#FFB768')
draw.line(box((181, 130, 181, 144, 190, 149)), fill='#142B3B', width=4*scale)
image.resize((256,256),Image.Resampling.LANCZOS).save(Path(__file__).resolve().parents[1]/'assets/icon.png')
