"""Temporary original mono audio and simple textures. Requires numpy, scipy, Pillow, ffmpeg."""
from pathlib import Path
import json, subprocess, tempfile
import numpy as np
from scipy.signal import butter, sosfilt
from scipy.io.wavfile import write
from PIL import Image, ImageDraw, ImageFilter
root=Path(__file__).resolve().parents[1]/'src/main/resources/assets/leshy'
sounds=root/'sounds'; sounds.mkdir(parents=True,exist_ok=True)
rng=np.random.default_rng(12831); sr=24000

def time(n): return np.arange(int(sr*n))/sr

def noise(t,low,high):
    return sosfilt(butter(2,[low,high],fs=sr,btype='bandpass',output='sos'),rng.normal(0,1,len(t)))
def hit(t,at,f,decay):
    u=np.maximum(t-at,0); mask=t>=at
    return mask*(np.sin(2*np.pi*f*u)*np.exp(-u*decay)*np.minimum(1,u*130))
def envelope(t,attack,release): return np.minimum(1,t/attack)*np.minimum(1,np.maximum(0,(t[-1]-t)/release))
def save(name,t,y,peak=.60):
    y=y*envelope(t,.015,.07); y=y/max(1e-8,np.max(np.abs(y)))*peak
    with tempfile.TemporaryDirectory() as td:
        f=Path(td)/'sound.wav'; write(f,sr,(y*32767).astype(np.int16))
        subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-i',str(f),'-c:a','libvorbis','-q:a','5','-ac','1',str(sounds/(name+'.ogg'))],check=True)
t=time(3.0); y=np.zeros_like(t); n=noise(t,250,4500)
for i,a in enumerate([.18,.83,1.56,2.38]):
    u=np.maximum(t-a,0);env=(t>=a)*np.minimum(1,u*65)*np.exp(-u*14)
    y+=(.55*n*env+hit(t,a,65+i*7,18)*.35)*(1-i*.11)
save('footsteps',t,y)
t=time(1.7);y=np.zeros_like(t);n=noise(t,160,2600)
for a in [.15,.37,.83]:
    u=np.maximum(t-a,0);y+=.35*n*(t>=a)*np.exp(-u*28)*np.minimum(1,u*180)+.8*hit(t,a,135,21)+.3*hit(t,a,320,26)
save('knock',t,y,.53)
t=time(3.2); y=noise(t,400,4800)*(.2+.8*np.sin(2*np.pi*1.35*t)**4)*envelope(t,.4,.6)
y+=.12*noise(t,100,650)*np.sin(2*np.pi*.8*t)**2
save('whisper',t,y,.42)
t=time(2.9);y=noise(t,100,1800)*(.3+.7*np.sin(np.pi*t/1.45)**2)*envelope(t,.35,.55)
y+=.12*np.sin(2*np.pi*(37*t+2*np.sin(t)))*envelope(t,.4,.5)
save('breath',t,y,.48)
t=time(1.9);y=np.zeros_like(t)
for a in [.12,.42,1.01,1.29]:
    y+=hit(t,a,52 if a in [.12,1.01] else 68,16)+.2*hit(t,a,105,19)
save('heartbeat',t,y,.52)
t=time(.77); y=(.30*noise(t,280,3500)+.35*np.sin(2*np.pi*(170*t+110*t*t))+.23*np.sin(2*np.pi*(263*t+80*t*t)))*np.exp(-t*3.4)
y+=.48*hit(t,0,66,8);save('sting',t,y,.68)
# Solid dark silhouette texture (vanilla humanoid UVs). No borrowed assets.
entity=root/'textures/entity'; entity.mkdir(parents=True,exist_ok=True)
Image.new('RGBA',(64,64),(9,11,13,255)).save(entity/'shadow.png')
# Temporary symbolic face for the short non-flashing screamer overlay, transparent edges.
gui=root/'textures/gui';gui.mkdir(parents=True,exist_ok=True)
im=Image.new('RGBA',(128,128)); d=ImageDraw.Draw(im)
d.polygon([(64,5),(91,14),(106,40),(102,78),(82,116),(47,116),(25,78),(22,40),(37,14)],fill=(5,7,9,230))
d.polygon([(25,23),(15,7),(39,16),(46,31)],fill=(5,7,9,220));d.polygon([(103,23),(113,7),(89,16),(82,31)],fill=(5,7,9,220))
d.polygon([(34,45),(55,50),(49,57),(34,54)],fill=(140,143,133,220));d.polygon([(94,45),(73,50),(79,57),(94,54)],fill=(140,143,133,220))
d.polygon([(50,78),(64,74),(78,78),(72,96),(56,96)],fill=(29,27,26,220))
im.filter(ImageFilter.GaussianBlur(1.2)).save(gui/'sting.png')
entries={name:{'subtitle':'subtitles.leshy.'+name,'sounds':[{'name':'leshy:'+name,'attenuation_distance':24}]} for name in ['footsteps','knock','whisper','breath','heartbeat','sting']}
(root/'sounds.json').write_text(json.dumps(entries,indent=2)+'\n')
for lang,labels in {'en_us':['Footsteps','Knocking','Whispering','Heavy breathing','Heartbeat','Leshy shriek'],'ru_ru':['Шаги','Стук','Шёпот','Тяжёлое дыхание','Сердцебиение','Вопль Лешего']}.items():
    path=root/'lang'/f'{lang}.json'; data=json.loads(path.read_text());data.update({'subtitles.leshy.'+key:value for key,value in zip(entries,labels)});path.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
