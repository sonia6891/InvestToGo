import sys
from PIL import Image, ImageFilter, ImageDraw
hero=Image.open(sys.argv[1]).convert('RGB'); out=sys.argv[2]
W,H=1024,500
def feather(size, r):
    m=Image.new('L',size,0); d=ImageDraw.Draw(m)
    d.rectangle((r,r,size[0]-r,size[1]-r),fill=255)
    return m.filter(ImageFilter.GaussianBlur(r/2))
# background: the hero's own left edge strip, stretched, so tones match
strip=hero.crop((0,0,40,2868)).resize((1,H)).resize((W,H))
canvas=strip.filter(ImageFilter.GaussianBlur(8))
art=hero.crop((0,700,1320,2760))
ah=H+20; aw=int(art.width*ah/art.height)
art=art.resize((aw,ah),Image.LANCZOS)
canvas.paste(art,(W-aw+10,-5),feather((aw,ah),36))
title=hero.crop((40,150,1280,720))
tw=W-aw-10; th=int(title.height*tw/title.width)
title=title.resize((tw,th),Image.LANCZOS)
canvas.paste(title,(16,(H-th)//2),feather((tw,th),30))
canvas.save(out)
