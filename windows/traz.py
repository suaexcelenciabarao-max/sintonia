# Traz o código da TV para o projeto do Windows, com os ajustes de cada lugar. Rodar de novo recria tudo.
import re,os,shutil,sys
R=os.path.dirname(os.path.abspath(__file__)); S=R+'/tv-original/main/java/tv/sintonia/app'; D=R+'/app/build/da-tv/tv/sintonia/app'
FORA={'HomeRows.kt','Floating.kt','Update.kt','Flyer.kt','Downloads.kt','Alerts.kt','Reminders.kt','Recorder.kt','ui/Share.kt','ui/Fit.kt'}
sys.path.insert(0,R); from ajustes import AJ, GERAL, TEXTO
out={}; erros=[]
for d,_,fs in os.walk(S):
    for f in fs:
        p=os.path.relpath(os.path.join(d,f),S).replace('\\','/')
        if p in FORA or p.startswith('ui/Phone'): continue
        t=open(os.path.join(S,p),encoding='utf-8').read()
        for a,b in GERAL: t=re.sub(a,b,t,flags=re.M)
        for a,b in AJ.get(p,[]):
            if callable(a):
                try: t=a(t)
                except SystemExit as e: erros.append((p,str(e)))
                continue
            if a not in t: erros.append((p,a[:90])); continue
            t=t.replace(a,b)
        out[p]=t
usou=set()
for p in out:
    for a,b in TEXTO:
        if a in out[p]: usou.add(a); out[p]=out[p].replace(a,b)
for a,_ in TEXTO:
    if a not in usou: erros.append(('TEXTO',a))
for p,t in out.items():
    q=os.path.join(D,p); os.makedirs(os.path.dirname(q),exist_ok=True)
    if not os.path.exists(q) or open(q,encoding='utf-8').read()!=t: open(q,'w',encoding='utf-8',newline='\n').write(t)
for d,_,fs in os.walk(D):
    for f in fs:
        if os.path.relpath(os.path.join(d,f),D).replace('\\','/') not in out: os.remove(os.path.join(d,f))
for e in erros: print('AJUSTE NAO ENCONTROU',e)
print(len(out),'arquivos')
