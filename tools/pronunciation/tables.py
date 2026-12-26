import json,collections
import stress as S
over={'era':2,'există':2,'copii':3,'copiilor':3,'război':4,'director':6,'oferi':4,'referi':5,'reveni':5,'acele':2,'voia':3,'fotografii':8,'fotografie':8,'întregi':4,'auzi':1,'salva':4,'dura':1,'maria':3,'ochi':0,'griji':2,'fugi':1,'minți':1,'răni':1,'pui':1,'taxi':1,'alex':0,'peter':1,'sarah':1,'real':2,'george':1}
for w,v in S.amb.items(): S.lab[w]=over.get(w,min(v))
for w,i in over.items(): S.lab[w]=i
t=S.build(sorted(S.lab)); T=dict(t); print(len(t),sum(S.pred(T,w)==S.lab[w] for w in S.lab)/len(S.lab))
R='/home/claude/voxify/core/src/main/resources/ro/voxify/core/'
open(R+'ro-stress.txt','w',encoding='utf8').write('\n'.join(f'{s} {l}' for s,l in sorted(t))+'\n')
tab=json.load(open('tab.json')); L=[]
for k,c in sorted(tab.items()):
    xs=[r for r,n in sorted(c.items(),key=lambda t:-t[1]) if n>=2 or len(c)==1]
    if len(k.strip('^s').replace('$','').replace('s',''))<2 or not xs: continue
    L.append(k+' '+' '.join(x for x in xs if x))
L=[l if not l.startswith('ii ') else l+' iʲˈi' for l in L]
open(R+'ro-vowels.txt','w',encoding='utf8').write('\n'.join(L)+'\n')
