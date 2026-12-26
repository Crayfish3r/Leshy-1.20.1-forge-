"""Original LESHY procedural model/texture and sound source. Optional authoring tool.
Requires Python 3, numpy, scipy, Pillow, ffmpeg. Not needed to install/build the mod.
Run from project root: python tools/creature_assets.py
"""
from pathlib import Path
import math, json, random, subprocess, tempfile, wave
import numpy as np
from scipy.signal import butter, sosfilt
from PIL import Image, ImageDraw

ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/leshy'
CLIENT=ROOT/'src/main/java/com/makar/leshy/client'
S=2 # 2 texels per model unit; logical atlas 128 x 128, actual 256 x 256
# ModelPart pivots, relative to their parent, then cubes: name, x,y,z,w,h,d, material.
# Parent-relative rotations and coordinates follow Minecraft's Y-down model space.
parts=[
 ('hips','root',(0,13,0),(0,0,0), [('pelvis',-3,-2,-2,6,4,4,'bark')]),
 ('torso','hips',(0,-2,0),(0,0,0), [('spine',-2,-10,-1,4,10,2,'bark'),('chest',-4,-10,-3,8,7,5,'bark'),('mantle',-5,-11,-1,10,4,4,'moss'),('belly',-2,-4,-2,4,4,2,'dark'),('rib_l',1,-7,-4,3,1,1,'bone'),('rib_r',-4,-7,-4,3,1,1,'bone'),('rib_l2',1,-5,-4,2,1,1,'bone'),('rib_r2',-3,-5,-4,2,1,1,'bone'),('spike',-1,-12,1,2,3,2,'wood')]),
 ('head','torso',(0,-10,-1),(0,0,0), [('skull',-3,-6,-3,6,6,5,'mask'),('jaw',-2,0,-3,4,2,4,'jaw'),('snout',-1,-3,-4,2,2,1,'bone')]),
 ('horn_l','head',(2,-5,0),(0,0,-0.28), [('horn_l_base',0,-4,0,1,4,2,'wood'),('horn_l_tip',0,-6,0,1,2,1,'wood'),('horn_l_branch',1,-4,0,2,1,1,'wood')]),
 ('horn_r','head',(-2,-5,0),(0,0,0.40), [('horn_r_base',-1,-3,0,1,3,2,'wood'),('horn_r_tip',-1,-5,0,1,2,1,'wood'),('horn_r_branch',-3,-3,0,2,1,1,'wood')]),
 ('arm_l','torso',(5,-8,0),(0,0,0), [('shoulder_l',-1,-2,-2,3,4,4,'moss'),('upper_l',0,1,-1,2,7,2,'bark')]),
 ('fore_l','arm_l',(1,8,0),(0,0,0), [('forearm_l',-1,0,-1,2,6,2,'bark'),('hand_l',-2,6,-2,3,2,3,'wood'),('claw_l1',-2,8,-2,1,2,1,'bone'),('claw_l2',0,8,-1,1,2,1,'bone')]),
 ('arm_r','torso',(-5,-8,0),(0,0,0), [('shoulder_r',-2,-2,-2,3,4,4,'moss'),('upper_r',-2,1,-1,2,7,2,'bark')]),
 ('fore_r','arm_r',(-1,8,0),(0,0,0), [('forearm_r',-1,0,-1,2,6,2,'bark'),('hand_r',-1,6,-2,3,2,3,'wood'),('claw_r1',-1,8,-2,1,2,1,'bone'),('claw_r2',1,8,-1,1,2,1,'bone')]),
 ('leg_l','hips',(2,1,0),(0,0,0), [('thigh_l',-1,0,-1,3,5,3,'bark')]),
 ('shin_l','leg_l',(0,5,0),(0,0,0), [('shin_l',-1,0,-1,2,4,2,'wood'),('foot_l',-1,4,-3,3,1,4,'bark')]),
 ('leg_r','hips',(-2,1,0),(0,0,0), [('thigh_r',-2,0,-1,3,5,3,'bark')]),
 ('shin_r','leg_r',(0,5,0),(0,0,0), [('shin_r',-1,0,-1,2,4,2,'wood'),('foot_r',-2,4,-3,3,1,4,'bark')]),
]
# Atlas pack: standard Minecraft cube unwrap. Texture size declared in layer is
# 128x128, but actual pixel resolution is 2x for sharper material detail.
colors={'bark':(59,49,39),'moss':(52,57,38),'dark':(30,26,23),'wood':(77,61,44),'bone':(140,126,97),'mask':(155,146,117),'jaw':(87,78,59)}
rng=random.Random(503)
# Actual high resolution detail is authored at 2x in each face, not merely scaled.
atlas=Image.new('RGBA',(128*S,128*S),(0,0,0,0));shadow=Image.new('RGBA',atlas.size,(0,0,0,0));draw=ImageDraw.Draw(atlas);sd=ImageDraw.Draw(shadow)
u=v=row_h=0; layers=[]
for name,parent,pivot,rot,boxes in parts:
    lines=[]
    for box,x,y,z,w,h,d,mat in boxes:
        bw=2*(w+d); bh=h+d
        if u+bw>128: u=0;v+=row_h+1;row_h=0
        assert v+bh<=128,(box,u,v)
        lines.append(f'.texOffs({u}, {v}).addBox({x}F, {y}F, {z}F, {w}F, {h}F, {d}F)')
        faces=[('top',u+d,v,w,d),('bottom',u+d+w,v,w,d),('west',u,v+d,d,h),('front',u+d,v+d,w,h),('east',u+d+w,v+d,d,h),('back',u+2*d+w,v+d,w,h)]
        for face,fu,fv,fw,fh in faces:
            ox,oy=fu*S,fv*S; W,H=fw*S,fh*S
            base=colors[mat]; side={'top':12,'bottom':-16,'front':4,'back':-8,'west':-4,'east':-2}[face]
            for i in range(W):
                vein=(math.sin(i*1.6+rng.random()*.7)*8 if mat in ('wood','bark','moss') else 0)
                for j in range(H):
                    noise=rng.randrange(-13,14)+vein+side+(6 if i==0 else -6 if i==W-1 else 0)
                    rgb=tuple(max(0,min(255,int(c+noise))) for c in base)
                    if mat=='moss' and rng.random()<.22:rgb=(69+rng.randrange(12),76+rng.randrange(14),40+rng.randrange(12))
                    draw.point((ox+i,oy+j),fill=(*rgb,255))
                    sd.point((ox+i,oy+j),fill=(9+rng.randrange(6),12+rng.randrange(5),11+rng.randrange(5),255))
            if mat in ('bark','wood') and H>=5:
                for i in range(1,W,4):
                    k=rng.randrange(1,max(2,H//2)); draw.line((ox+i,oy,ox+i,oy+k,ox+min(W-1,i+1),oy+H-1),fill=(31,27,22,255),width=1)
            if box=='skull' and face=='front':
                # Bone-like mask, hollow black sockets, two pale amber pinpoints.
                draw.polygon([(ox,oy),(ox+W-1,oy),(ox+W-2,oy+H-4),(ox+W//2,oy+H-1),(ox+1,oy+H-4)],fill=(152,145,119,255))
                for ex in (2,W-5):
                    draw.rectangle((ox+ex,oy+3,ox+ex+2,oy+6),fill=(15,17,14,255));draw.point((ox+ex+1,oy+4),fill=(238,202,125,255));sd.point((ox+ex+1,oy+4),fill=(105,92,55,255))
                draw.line((ox+W//2,oy+1,ox+W//2-1,oy+3,ox+W//2,oy+7),fill=(91,80,61,255))
                draw.rectangle((ox+W//2-1,oy+8,ox+W//2+1,oy+9),fill=(34,30,24,255))
            if box=='jaw' and face=='front':
                draw.rectangle((ox+1,oy+1,ox+W-2,oy+H-2),fill=(17,15,12,255))
                for i in range(1,W-1,2): draw.point((ox+i,oy+1),fill=(190,174,132,255))
        u+=bw+1;row_h=max(row_h,bh)
    offsets=', '.join(f'{x}F' for x in pivot+rot)
    layers.append(f'        var {name} = {parent}.addOrReplaceChild("{name}", CubeListBuilder.create()\n                '+ '\n                '.join(lines)+f', PartPose.offsetAndRotation({offsets}));')
(ASSETS/'textures/entity').mkdir(parents=True,exist_ok=True)
atlas.save(ASSETS/'textures/entity/leshy.png');shadow.save(ASSETS/'textures/entity/shadow.png')
# High-res portrait matching the mask. No flash or animated flicker.
img=Image.new('RGBA',(128,128),(0,0,0,0)); p=ImageDraw.Draw(img)
for y in range(128):
    for x in range(128):
        dx=(x-64)/54;dy=(y-67)/58;r=dx*dx+dy*dy
        if r<1:
            a=int(min(1,(1-r)*3)*255);k=int(13+9*(1-r)+rng.randrange(0,8));p.point((x,y),fill=(k,k+2,k-1,a))
p.polygon([(35,36),(29,13),(19,4),(27,27),(22,18),(20,38),(33,49)],fill=(77,61,45,245))
p.polygon([(89,38),(99,12),(112,4),(102,28),(113,19),(107,41),(94,50)],fill=(77,61,45,245))
p.polygon([(31,36),(52,27),(76,27),(98,39),(94,72),(81,94),(65,107),(46,96),(33,74)],fill=(138,130,103,255))
for _ in range(480):
    x=rng.randint(32,96); y=rng.randint(28,103)
    if img.getpixel((x,y))[0]==138:
        k=rng.randint(-28,17);p.point((x,y),fill=(138+k,130+k,103+k,255))
for poly in [[(36,48),(54,45),(59,55),(55,68),(41,66)],[(92,48),(74,45),(69,55),(73,68),(87,66)]]:p.polygon(poly,fill=(9,12,10,255))
for x in [48,80]:p.ellipse((x-2,54,x+2,58),fill=(237,200,119,255))
p.line([(64,31),(61,48),(65,58),(60,72)],fill=(67,56,41,255),width=2)
p.polygon([(59,70),(69,70),(73,80),(63,83),(55,80)],fill=(19,17,13,255))
p.polygon([(44,85),(84,85),(78,98),(65,106),(51,98)],fill=(13,12,10,255))
for x in range(48,82,6):p.polygon([(x,86),(x+3,86),(x+2,91)],fill=(181,167,128,255))
img.save(ASSETS/'textures/gui/sting.png')
# Layer definition generated separately; animation source is hand-maintained.
model='''package com.makar.leshy.client;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;

/** Original articulated mesh; regenerate geometry/UVs with tools/creature_assets.py. */
final class LeshyMesh {
    private LeshyMesh() {}
    static LayerDefinition layer() {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
'''+ '\n'.join(layers)+'''
        return LayerDefinition.create(mesh,128,128);
    }
}
'''
# Correct Java float literals for negative and fractional values.
(CLIENT/'LeshyMesh.java').write_text(model,encoding='utf-8')
# Original mono Foley-style synthetic assets. Filtered noise, resonances, layered impacts.
SR=44100; gen=np.random.default_rng(5005)
def time(sec):return np.arange(int(sec*SR))/SR
def band(sec,lo,hi):return sosfilt(butter(2,[lo,hi],btype='bandpass',fs=SR,output='sos'),gen.normal(0,1,int(sec*SR)))
def fade(x,attack=.015,release=.08):
    a=min(len(x),int(attack*SR));b=min(len(x),int(release*SR));x=x.copy()
    if a:x[:a]*=np.linspace(0,1,a)
    if b:x[-b:]*=np.linspace(1,0,b)
    return x
def mix(sec,*events):
    x=np.zeros(int(sec*SR))
    for start,y,gain in events:
        i=int(start*SR);n=min(len(y),len(x)-i)
        if n>0:x[i:i+n]+=gain*y[:n]
    return x
def impact(sec=.4,f=67):
    t=time(sec);return fade((np.sin(2*np.pi*(f*t-25*t*t))*.65+band(sec,220,2200)*.75)*np.exp(-t*14),.003,.06)
def crunch(sec=.43):
    t=time(sec);return fade((impact(sec,72)*.75+band(sec,700,3900)*np.exp(-t*11)*.6),.007,.06)
def breath(sec,low=75):
    t=time(sec);env=np.sin(np.pi*t/sec)**1.4;return fade((band(sec,170,1700)*.5+np.sin(2*np.pi*(low*t+4*np.sin(t*5)))*.11+band(sec,45,160)*.4)*env,.08,.14)
def growl(sec,base=45,aggression=1):
    t=time(sec);freq=base+12*np.sin(t*4)+7*np.sin(t*17)+aggression*15*t/sec;phase=2*np.pi*np.cumsum(freq)/SR
    voice=sum(np.sin(phase*k)/(k**.85) for k in range(1,9))*.23
    env=np.sin(np.pi*t/sec)**.6*(.77+.23*np.sin(t*25))
    return fade((voice+band(sec,130,2300)*.65+band(sec,45,120)*.4)*env,.07,.2)
def heart():return mix(2.0,(.05,impact(.28,55),1),(.26,impact(.25,65),.7),(.94,impact(.28,55),.9),(1.15,impact(.25,65),.65))
def scream(sec):
    t=time(sec);freq=115+200*np.sin(np.pi*t/sec)+40*np.sin(t*29);phase=2*np.pi*np.cumsum(freq)/SR
    return fade((np.sin(phase)*.24+np.sin(phase*1.46)*.18+np.sin(phase*2.7)*.12+band(sec,280,4200)*.72)*np.sin(np.pi*t/sec)**.6,.035,.15)
sounds={}
def add(name,variants,peak=.60):
    names=[]
    for i,x in enumerate(variants,1):
        nm=f'{name}_{i:02d}';names.append(nm);x=fade(x,.012,.07)
        x=x/max(1e-8,np.max(np.abs(x)))*peak
        # Short subtle reflections; no stereo, so positional audio remains valid.
        delay=int(.047*SR);x[delay:]+=x[:-delay]*.07
        x=np.clip(x,-.95,.95)
        with tempfile.TemporaryDirectory() as tmp:
            wav=Path(tmp)/'sound.wav'
            with wave.open(str(wav),'wb') as f:f.setnchannels(1);f.setsampwidth(2);f.setframerate(SR);f.writeframes((x*32767).astype('<i2').tobytes())
            subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-i',str(wav),'-c:a','libvorbis','-q:a','5',str(ASSETS/'sounds'/f'{nm}.ogg')],check=True)
    sounds[name]={'subtitle':'subtitles.leshy.'+name,'sounds':[{'name':'leshy:'+n,'attenuation_distance':24 if name not in ('creature_manifest','creature_hunt') else 32} for n in names]}
add('footsteps',[mix(2.8,(.15,crunch(),.8),(.95,crunch(),1),(1.83,crunch(),.83)),mix(2.4,(.1,crunch(),.8),(.72,crunch(),.7),(1.6,crunch(),.9)),mix(2.8,(.3,crunch(),.7),(1.3,crunch(),1),(2.1,crunch(),.5))],.54)
add('knock',[mix(1.7,(.1,impact(.38,105),.8),(.42,impact(.4,100),1),(1.02,impact(.35,115),.75)),mix(1.5,(.1,impact(.45,82),1),(.85,impact(.45,88),.8))],.58)
add('whisper',[mix(3.2,(.1,breath(1.1,95),.85),(1.35,breath(1.6,70),1)),mix(3.1,(.2,breath(.85,82),.9),(1.2,breath(1.5,110),1))],.48)
add('breath',[mix(3.0,(.1,breath(1.3),1),(1.48,breath(1.25,52),.85)),mix(2.9,(.1,breath(1.5,64),1),(1.8,breath(.9,47),.8))],.52)
add('heartbeat',[heart(),mix(2,(.06,impact(.24,58),1),(.25,impact(.24,65),.7),(.83,impact(.24,58),1),(1.02,impact(.24,65),.7),(1.54,impact(.24,58),.9),(1.73,impact(.24,65),.7))],.57)
add('sting',[mix(.85,(0,scream(.8),1),(.02,impact(.35,54),.65)),mix(.82,(0,scream(.76),.9),(.02,impact(.4,67),.65))],.68)
add('creature_manifest',[growl(2.3,49),growl(2.2,53)],.65)
add('creature_hunt',[growl(1.7,64,2),mix(1.8,(0,growl(1.7,59,2),1),(.07,impact(.42,52),.5))],.67)
add('creature_strike',[mix(.65,(0,breath(.6,95),.7),(.17,growl(.45,85,2),1)),mix(.7,(0,band(.52,240,3500)*np.sin(np.pi*time(.52)/.52),.5),(.1,growl(.55,72,2),1))],.59)
add('creature_retreat',[growl(2.0,41),growl(1.8,45)],.55)
add('creature_step',[crunch(.42),crunch(.36),crunch(.48)],.52)
(ASSETS/'sounds.json').write_text(json.dumps(sounds,indent=2)+'\n',encoding='utf-8')
