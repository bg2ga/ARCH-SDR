from PIL import Image, ImageDraw
from pathlib import Path
src = Path(r"D:\CODEX\ARCH\07-当前工程工作区\ARCH-USB-Windows\arch.ico")
root = Path(r"D:\CODEX\OpenWebRX+\ARCH-SDR-Android\app\src\main\res")
im = Image.open(src)
try:
    im.size = (max(im.info.get('sizes', [(256,256)])),)
except Exception:
    pass
im = im.convert('RGBA')
# Ensure a square canvas without stretching.
side = max(im.size)
canvas = Image.new('RGBA', (side, side), (0,0,0,0))
canvas.alpha_composite(im, ((side-im.width)//2, (side-im.height)//2))
sizes = {'mdpi':48,'hdpi':72,'xhdpi':96,'xxhdpi':144,'xxxhdpi':192}
for density, px in sizes.items():
    icon = canvas.resize((px, px), Image.Resampling.LANCZOS)
    d = root / f'mipmap-{density}'
    d.mkdir(parents=True, exist_ok=True)
    icon.save(d/'ic_launcher.png', optimize=True)
    mask = Image.new('L', (px, px), 0)
    ImageDraw.Draw(mask).ellipse((0,0,px-1,px-1), fill=255)
    round_icon = Image.new('RGBA', (px, px), (0,0,0,0))
    round_icon.alpha_composite(icon)
    round_icon.putalpha(mask)
    round_icon.save(d/'ic_launcher_round.png', optimize=True)
out = Path(r"D:\CODEX\OpenWebRX+\ARCH-SDR-Android\dist")
out.mkdir(parents=True, exist_ok=True)
canvas.resize((512,512), Image.Resampling.LANCZOS).save(out/'ARCH-SDR-icon.png', optimize=True)
print('icons generated', canvas.size)
