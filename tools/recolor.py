# Recolor Diamond GUI 2.0 -> Veyrion palette (parchment + gold). Pure palette swap, geometry untouched.
from PIL import Image
import colorsys, sys, os, glob

def hx(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16) for i in (0,2,4))
INK=hx('3a2e14'); BROWN=hx('6b4a14'); DGOLD=hx('966b1c'); GOLD=hx('b8892b'); LGOLD=hx('c8b070')
CREAM=hx('f1e9d2'); PAN=hx('f5ecd4'); PARCH=hx('fffdf7')

# luminance -> colour ramp (original cyan art only spans L ~0.15..0.65)
STOPS=[(0.14,INK),(0.21,BROWN),(0.27,DGOLD),(0.37,hx('a97a22')),(0.45,GOLD),(0.53,hx('d2a843')),(0.60,hx('e6cf8a')),(0.68,CREAM),(0.80,PARCH)]
def ramp(L):
    if L<=STOPS[0][0]: return STOPS[0][1]
    for (l0,c0),(l1,c1) in zip(STOPS,STOPS[1:]):
        if L<=l1:
            t=(L-l0)/(l1-l0); return tuple(round(c0[i]+(c1[i]-c0[i])*t) for i in range(3))
    return STOPS[-1][1]

# exact-colour overrides for flat fills (slot cells) so they read as parchment like Veyrion
OVR={}
def lum(p): return (0.299*p[0]+0.587*p[1]+0.114*p[2])/255

def recolor(im, ovr):
    im=im.convert('RGBA'); px=im.load(); w,h=im.size
    for y in range(h):
        for x in range(w):
            r,g,b,a=px[x,y]
            if a==0: continue
            if (r,g,b) in ovr: px[x,y]=ovr[(r,g,b)]+(a,); continue
            hh,s,v=colorsys.rgb_to_hsv(r/255,g/255,b/255)
            if s>=0.12 and 0.40<=hh<=0.78:      # cyan/teal/blue family only
                px[x,y]=ramp(lum((r,g,b)))+(a,)
            # orange/red item art, grey and text pixels are left as-is
    return im


# ---- full pipeline ----
FLAT={(47,97,106):CREAM,        # inventory slot cells
      (42,139,151):PAN,         # top-grid slot cells
      (71,190,254):PAN,         # light button tile (sky blue)
      (0,143,236):hx('eadfbf')} # dark button tile (royal blue)

def orange_to_ink(im, box):
    """inside box: orange icon/text pixels -> dark brown ramp by luminance (Veyrion button icon style)"""
    px=im.load(); x0,y0,x1,y1=box
    for y in range(y0,y1):
        for x in range(x0,x1):
            r,g,b,a=px[x,y]
            if a==0: continue
            hh,s,v=colorsys.rgb_to_hsv(r/255,g/255,b/255)
            if s>=0.35 and (hh<=0.15 or hh>=0.95):
                L=lum((r,g,b)); t=min(1,max(0,(L-0.12)/0.5))
                a0,a1=INK,hx('7a5418'); px[x,y]=tuple(round(a0[i]+(a1[i]-a0[i])*t) for i in range(3))+(a,)

def process(im, is_menu):
    im=im.convert('RGBA')
    if is_menu:                                # ink-ify ORIGINAL orange first, so recolored gold isn't mistaken for orange
        orange_to_ink(im,(96,6,162,34))        # "MENU" lettering on header plaque
        orange_to_ink(im,(104,128,152,148))    # 3 small buttons (scroll / pumpkin / book)
        px=im.load()                           # their dark-teal backing -> parchment (cream button face, like Veyrion btn_*)
        for y in range(128,148):
            for x in range(104,152):
                r,g,b,a=px[x,y]
                if a and b>r+30 and lum((r,g,b))<0.32: px[x,y]=PAN+(a,)
    return recolor(im, FLAT)
