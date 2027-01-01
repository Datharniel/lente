"""Compara o shader do visor com a fotografia final, efeito a efeito. Precisa de: pip install skia-python pillow numpy
   java -cp build/test io.github.datharniel.lente.ShadeDump foto.jpg /tmp/visor && python3 tools/visor.py /tmp/visor"""
import skia,sys,numpy as np
from PIL import Image,ImageFilter
d=sys.argv[1]
e=skia.RuntimeEffect.MakeForShader(open(d+'/fx.sksl').read())
im=skia.Image.open(d+'/in.png'); w,h=im.width(),im.height()
lin=skia.SamplingOptions(skia.FilterMode.kLinear)
bad=0; outs=[]
for row in open(d+'/fx.txt'):
    v=list(map(float,row.split())); i=int(v[0]); turn=int(v[12])
    # quartos de volta, como no visor
    q=turn//90
    b=skia.RuntimeShaderBuilder(e) if hasattr(skia,'RuntimeShaderBuilder') else None
    b.setChild('content',im.makeShader(skia.TileMode.kClamp,skia.TileMode.kClamp,lin)); b.setChild('lut',skia.Image.open(f'{d}/l{i}.png').makeShader(skia.TileMode.kClamp,skia.TileMode.kClamp,lin))
    b.setUniform('area',[0.,0.,float(w),float(h)]); b.setUniform('turn',float(q)); b.setUniform('front',0.); b.setUniform('seed',3.); b.setUniform('first',v[1:5]); b.setUniform('second',v[5:9]); b.setUniform('glow',v[9:12])
    s=skia.Surface(w,h); p=skia.Paint(); p.setShader(b.makeShader()); s.getCanvas().drawPaint(p); s.makeImageSnapshot().save(f'{d}/s{i}.png',skia.kPNG)
    A=Image.open(f'{d}/s{i}.png').convert('RGB'); B=Image.open(f'{d}/j{i}.png').convert('RGB')
    f=lambda x:np.asarray(x.filter(ImageFilter.GaussianBlur(4))).astype(float)
    m=np.abs(f(A)-f(B)).mean(); M=np.abs(np.asarray(A).astype(float)-np.asarray(B)).mean(); print(i,turn,round(m,2),round(M,2)); bad=max(bad,m)
print('pior',bad)
assert bad<3,'o visor e a fotografia não concordam'
