#!/usr/bin/env python3
"""Generates every visual asset for VeyrionIdentity (deterministic, no network).
Inputs : the supplied Diamond GUI package (slot geometry) + Kartu_Identitas_Veyrion.png (master reference).
Outputs: ItemsAdder pack (src/main/resources/itemsadder/contents/veyrion) + glyphs.properties.
"""
import os, sys, json
from PIL import Image, ImageDraw
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import recolor as RC   # palette swap Diamond GUI -> Veyrion (parchment + gold)
ROOT=os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DG=os.environ.get("DG",f"{ROOT}/third_party/DiamondGUI_2_0/")
REF=os.environ.get("REF",f"{ROOT}/third_party/Kartu_Identitas_Veyrion.png")
RES=f"{ROOT}/src/main/resources"
PACK=f"{RES}/itemsadder/contents/veyrion"
TEX=f"{PACK}/resourcepack/assets/veyrion/textures"
MOD=f"{PACK}/resourcepack/assets/veyrion/models"
for d in (TEX,MOD,f"{PACK}/configs"): os.makedirs(d,exist_ok=True)

PARCH=(255,253,247,255); CREAM=(241,233,210,255); PAN=(247,240,220,255)
GOLD=(184,137,43,255); DGOLD=(150,107,28,255); LGOLD=(200,176,112,255); INK=(58,46,20,255)
GREEN=(74,107,42,255); RED=(138,59,28,255)

# ---------- bitmap font ----------
FONT={}
for ln in open(f"{RES}/bitmapfont.txt",encoding="utf8"):
    if ln.startswith("#") or "=" not in ln: continue
    k,v=ln.rstrip("\n").split("=",1); FONT[k]=v.split("|")
def text_w(s,sc=1): return max(0,len(s)*6-1)*sc
def draw_text(d,x,y,s,col,sc=1):
    for ch in s.upper():
        g=FONT.get(ch)
        if g:
            for r,row in enumerate(g):
                for c,p in enumerate(row):
                    if p=="#": d.rectangle([x+c*sc,y+r*sc,x+c*sc+sc-1,y+r*sc+sc-1],fill=col)
        x+=6*sc if ch!=" " else 4*sc

ref=Image.open(REF).convert("RGBA")
logo=ref.crop((92,76,268,276)); seal=ref.crop((1336,792,1424,880))

# ---------- GUI frames ----------
# key -> (rows, header text). Every VeyrionIdentity page has its own painted header, same frame system.
TITLES={
 "main_admin":(6,"ADMIN"),"citizen_menu":(6,"KEWARGAAN"),
 "register_form":(6,"FORMULIR"),"race_select":(3,"PILIH RAS"),
 "applications":(6,"PENGAJUAN"),"application_detail":(6,"DETAIL KTP"),
 "residents":(6,"WARGA"),"citizen_detail":(6,"IDENTITAS"),
 "edit_identity":(6,"UBAH DATA"),"revoke":(6,"PENCABUTAN"),
 "name_requests":(6,"GANTI NAMA"),"name_request_detail":(6,"NAMA BARU"),
 "history":(6,"RIWAYAT"),"appeals":(6,"BANDING"),
 "appeal_detail":(6,"PERKARA"),"audit":(6,"AUDIT LOG"),
 "confirm":(3,"KONFIRMASI"),"move_uuid":(6,"PINDAH ID"),
}
PLAQUE_FACE=(18,203,207)   # header plaque fill in the original Diamond GUI frames
def frame(rows,title):
    src=Image.open(DG+f"sizes/{rows}.png").convert("RGBA")
    xs=[x for y in range(src.height) for x in range(src.width) if src.getpixel((x,y))[:3]==PLAQUE_FACE]
    ys=[y for y in range(src.height) for x in range(src.width) if src.getpixel((x,y))[:3]==PLAQUE_FACE]
    px0,px1,py0,py1=min(xs),max(xs),min(ys),max(ys)            # plaque face box (62x14)
    im=RC.process(src,False)                                    # recolor only; geometry and slot grid untouched
    tw=text_w(title); assert tw<=px1-px0+1-2, f"title too wide for plaque: {title}"
    draw_text(ImageDraw.Draw(im),(px0+px1+1)//2-tw//2,py0+(py1-py0+1-7)//2,title,INK)
    return im
glyphs={}; sym=0xE100
os.makedirs(f"{RES}",exist_ok=True)
prev=os.path.join(ROOT,"preview"); os.makedirs(prev,exist_ok=True)
lines=[]
for key,(rows,title) in TITLES.items():
    im=frame(rows,title); name=f"frame_{key}"
    im.save(f"{TEX}/{name}.png"); glyphs[key]=(chr(sym),rows,name); sym+=1
    lines.append(f"{key}={chr(sym-1)}:{rows}")
    if key in("main_admin","confirm"): im.resize((512,512),0).save(f"{prev}/{name}.png")
open(f"{RES}/glyphs.properties","w",encoding="utf8").write("\n".join(lines)+"\n")

# ---------- KTP HUD card template (dynamic values removed from the master reference) ----------
card=ref.copy(); cd=ImageDraw.Draw(card)
for y0,y1 in((356,414),(466,524),(574,632),(684,742)): cd.rectangle([738,y0,1426,y1],fill=PARCH)
cd.rectangle([112,352,394,758],fill=(245,236,212,255))
card=card.resize((380,240),Image.NEAREST); card.save(f"{TEX}/ktp_card.png"); card.resize((760,480),0).save(f"{prev}/ktp_card.png")
glyphs["ktp_card"]=(chr(sym),240,"ktp_card"); sym+=1
lines.append(f"ktp_card={chr(sym-1)}:240")
open(f"{RES}/glyphs.properties","w",encoding="utf8").write("\n".join(lines)+"\n")

# ---------- portrait pixel glyph (white 9x9, tinted per-character by text colour) + default skin ----------
Image.new("RGBA",(9,9),(255,255,255,255)).save(f"{TEX}/ktp_px.png")
glyphs["ktp_px"]=(chr(sym),9,"ktp_px"); sym+=1
lines.append(f"ktp_px={chr(sym-1)}:9")
open(f"{RES}/glyphs.properties","w",encoding="utf8").write("\n".join(lines)+"\n")
sk=Image.new("RGBA",(64,64),(0,0,0,0)); sd=ImageDraw.Draw(sk)
sd.rectangle([0,0,31,15],fill=(190,140,105,255)); sd.rectangle([8,8,15,15],fill=(190,140,105,255)); sd.rectangle([10,11,11,12],fill=(60,40,30,255)); sd.rectangle([12,11,13,12],fill=(60,40,30,255)); sd.rectangle([8,8,15,9],fill=(70,45,30,255))
sd.rectangle([16,16,39,31],fill=(60,100,170,255)); sd.rectangle([40,16,55,31],fill=(190,140,105,255)); sd.rectangle([32,48,47,63],fill=(190,140,105,255)); sd.rectangle([0,16,15,31],fill=(50,50,120,255))
os.makedirs(f"{RES}/assets",exist_ok=True); sk.save(f"{RES}/assets/default_skin.png")
# ---------- button icons ----------
def icon(name,ops,col=INK,text=None):
    im=Image.new("RGBA",(16,16),(0,0,0,0)); d=ImageDraw.Draw(im)
    d.rectangle([0,0,15,15],fill=DGOLD); d.rectangle([1,1,14,14],fill=CREAM); d.rectangle([2,2,13,13],fill=GOLD); d.rectangle([3,3,12,12],fill=PARCH)
    for px in((0,0),(15,0),(0,15),(15,15)): d.point(px,fill=(0,0,0,0))
    for op in ops:
        k=op[0]; co=op[1][0] if isinstance(op[1][0],tuple) else op[1]
        if k=="l": d.line(co,fill=col,width=1)
        elif k=="r": d.rectangle(co,outline=col)
        elif k=="R": d.rectangle(co,fill=col)
        elif k=="e": d.ellipse(co,outline=col)
        elif k=="E": d.ellipse(co,fill=col)
        elif k=="p": d.point(co,fill=col)
    if text:
        draw_text(d,8-(len(text)*6-1)//2,5,text,col)
    im.save(f"{TEX}/{name}.png"); return name
IC={}
IC["btn_accept"]=icon("btn_accept",[("l",[(4,8,6,10)]),("l",[(6,10,11,5)]),("l",[(4,9,6,11)]),("l",[(6,11,11,6)])],GREEN)
IC["btn_reject"]=icon("btn_reject",[("l",[(4,4,11,11)]),("l",[(11,4,4,11)]),("l",[(5,4,11,10)]),("l",[(10,4,4,10)])],RED)
IC["btn_back"]=icon("btn_back",[("l",[(11,8,4,8)]),("l",[(4,8,7,5)]),("l",[(4,8,7,11)]),("l",[(11,7,5,7)])])
IC["btn_prev"]=icon("btn_prev",[("l",[(10,4,5,8)]),("l",[(5,8,10,12)]),("l",[(9,4,4,8)]),("l",[(4,8,9,12)])])
IC["btn_next"]=icon("btn_next",[("l",[(5,4,10,8)]),("l",[(10,8,5,12)]),("l",[(6,4,11,8)]),("l",[(11,8,6,12)])])
IC["btn_close"]=icon("btn_close",[("r",[(5,4,10,11)]),("R",[(9,8,9,8)])],RED)
IC["btn_search"]=icon("btn_search",[("e",[(4,4,9,9)]),("l",[(9,9,12,12)]),("l",[(10,9,12,11)])])
IC["btn_list"]=icon("btn_list",[("l",[(5,5,11,5)]),("l",[(5,8,11,8)]),("l",[(5,11,11,11)]),("p",[(4,5)]),("p",[(4,8)]),("p",[(4,11)])])
IC["btn_person"]=icon("btn_person",[("E",[(6,4,9,7)]),("R",[(5,9,10,12)]),("R",[(4,11,11,12)])])
IC["btn_card"]=icon("btn_card",[("r",[(4,5,11,11)]),("l",[(9,7,10,7)]),("l",[(9,9,10,9)]),("r",[(5,6,7,9)])],GOLD)
IC["btn_pending"]=icon("btn_pending",[("r",[(5,4,10,11)]),("l",[(6,6,9,6)]),("l",[(6,8,9,8)]),("l",[(6,10,8,10)])])
IC["btn_edit"]=icon("btn_edit",[("l",[(4,11,11,4)]),("l",[(5,11,12,4)]),("l",[(4,11,4,12)]),("l",[(4,12,6,12)])])
IC["btn_history"]=icon("btn_history",[("e",[(4,4,11,11)]),("l",[(8,5,8,8)]),("l",[(8,8,10,9)])])
IC["btn_appeal"]=icon("btn_appeal",[("l",[(8,4,8,11)]),("l",[(4,5,11,5)]),("l",[(4,5,4,8)]),("l",[(11,5,11,8)]),("l",[(3,8,5,8)]),("l",[(10,8,12,8)]),("l",[(6,11,10,11)])])
IC["btn_audit"]=icon("btn_audit",[("r",[(4,4,11,11)]),("l",[(6,4,6,11)]),("l",[(8,6,10,6)]),("l",[(8,8,10,8)])])
IC["btn_revoke"]=icon("btn_revoke",[("e",[(4,4,11,11)]),("l",[(5,10,10,5)])],RED)
IC["btn_perma"]=icon("btn_perma",[("e",[(4,4,11,11)]),("l",[(5,10,10,5)]),("l",[(5,9,9,5)]),("R",[(7,7,8,8)])],RED)
IC["btn_move"]=icon("btn_move",[("l",[(4,6,11,6)]),("l",[(11,6,9,4)]),("l",[(11,6,9,8)]),("l",[(11,10,4,10)]),("l",[(4,10,6,8)]),("l",[(4,10,6,12)])])
IC["btn_info"]=icon("btn_info",[("R",[(7,4,8,5)]),("R",[(7,7,8,12)])],GOLD)
IC["btn_name"]=icon("btn_name",[],INK,"AB")
IC["btn_save"]=icon("btn_save",[("r",[(4,4,11,11)]),("R",[(6,4,9,6)]),("r",[(6,8,9,11)])],GREEN)
IC["btn_eye"]=icon("btn_eye",[("e",[(3,5,12,10)]),("E",[(7,6,8,9)])],GOLD)
for k,t in(("elf","E"),("beast","B"),("dragon","D"),("human","H")): IC[f"race_{k}"]=icon(f"race_{k}",[],GOLD,t)
# ItemsAdder item configs + explicit models (same scheme as the Diamond GUI invisible_item)
items=["info:\n  namespace: \"veyrion\"\n","items:"]
mid=71001
for n in IC:
    json.dump({"parent":"item/generated","textures":{"layer0":f"veyrion:{n}"}},open(f"{MOD}/{n}.json","w"))
    items.append(f"  {n}:\n    display_name: \" \"\n    permission: 0\n    resource:\n      generate: false\n      material: PAPER\n      model_id: {mid}\n      model_path: {n}\n      textures:\n      - \"{n}\"")
    mid+=1
open(f"{PACK}/configs/items.yml","w",encoding="utf8").write("\n".join(items)+"\n")
fi=["info:\n  namespace: \"veyrion\"\nfont_images:"]
for key,(ch,h,name) in glyphs.items():
    ratio,ypos={'ktp_card':(240,200),'ktp_px':(9,8)}.get(key,(256,31))
    fi.append(f"  {name}:\n    permission: 0\n    show_in_gui: false\n    symbol: \"{ch}\"\n    suggest_in_command: false\n    path: \"{name}.png\"\n    scale_ratio: {ratio}\n    y_position: {ypos}")
open(f"{PACK}/configs/glyphs.yml","w",encoding="utf8").write("\n".join(fi)+"\n")
# logo/seal resources (used for documentation previews only)
print("glyphs",len(glyphs),"icons",len(IC))
# manifest of pack files for the in-plugin installer
mf=[]
for dp,_,fs in os.walk(PACK):
    for f in fs:
        rel=os.path.relpath(os.path.join(dp,f),PACK).replace(os.sep,"/")
        if not rel.startswith(".") : mf.append(rel)
os.makedirs(f"{RES}/itemsadder",exist_ok=True)
open(f"{RES}/itemsadder/manifest.txt","w").write("\n".join(sorted(mf))+"\n")
