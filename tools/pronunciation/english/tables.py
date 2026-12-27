"""Packs the misaki dictionaries (Apache 2.0) for EnglishSounds: what its rules make by themselves is left out."""
import json,sys,os,re
from misaki import en
D=os.path.dirname(en.__file__)+'/data/'
OUT=sys.argv[1]
PH=dict(AA='ɑ',AE='æ',AH='ʌ',AO='ɔ',AW='W',AY='I',B='b',CH='ʧ',D='d',DH='ð',EH='ɛ',ER='ɜɹ',EY='A',F='f',G='ɡ',HH='h',IH='ɪ',IY='i',JH='ʤ',K='k',L='l',M='m',N='n',NG='ŋ',OW='O',OY='Y',P='p',R='ɹ',S='s',SH='ʃ',T='t',TH='θ',UH='ʊ',UW='u',V='v',W='w',Y='j',Z='z',ZH='ʒ')
def accent(p,a):
    if a=='us': return p
    p=re.sub('ɜɹ','ɜː',p); p=re.sub('ɑɹ(?![ˈˌ]?[AIOQWYaiuæɑɒɔəɛɜɪʊʌ])','ɑː',p); p=re.sub('ɔɹ(?![ˈˌ]?[AIOQWYaiuæɑɒɔəɛɜɪʊʌ])','ɔː',p); p=re.sub('(?<!^)ɹ(?![ˈˌ]?[AIOQWYaiuæɑɒɔəɛɜɪʊʌ])','',p)
    p=re.sub('ɑ(?!ː)','ɒ',p); p=re.sub('ɔ(?!ː)','ɔː',p); p=re.sub('i(?=$|[^ˈˌ]?z$)','i',p); p=re.sub('(?<=[ˈˌ])i','iː',p); p=re.sub('(?<=[ˈˌ])u','uː',p)
    return p.replace('O','Q').replace('æ','a').replace('ɾ','t').replace('ᵻ','ɪ')
def names(a):
    import cmudict
    N={}
    for w,ways in cmudict.dict().items():
        if not re.fullmatch('[a-z]{2,}',w): continue
        o=''; q=ways[0]
        for i,x in enumerate(q):
            b,s=x.rstrip('012'),x[-1]
            if s.isdigit():
                v={'AH':'ə','ER':'əɹ','IH':'ə' if i<len(q)-1 and q[i+1] not in ('NG','K','SH','G') else 'ɪ'}.get(b,PH[b]) if s=='0' else PH[b]
                o+={'0':'','1':'ˈ','2':'ˌ'}[s]+v
            elif b=='T' and i and i+1<len(q) and q[i+1][-1]=='0' and (q[i-1][-1].isdigit() or q[i-1]=='R'): o+='ɾ'
            else: o+=PH[b]
        N[w]=accent(o,a)
    return N
KEEP=('NOUN','VERB','ADJ','VBD','None')
for a in ('us','gb'):
    L=en.Lexicon(a=='gb'); ctx=en.TokenContext(future_vowel=False)
    gold=json.load(open(D+a+'_gold.json')); silver=json.load(open(D+a+'_silver.json'))
    out={}; dropped=0; droppedw=[]
    def low(k): return k.lower() if k==k.lower().capitalize() and len(k)>1 else k
    for src in (silver,gold):
        for k,v in src.items():
            if not re.fullmatch(r"[A-Za-z']+",k): continue
            if isinstance(v,dict):
                d=v['DEFAULT']; v='|'.join([d]+[f'{t}={v[t]}' for t in KEEP if v.get(t) and v[t]!=d])
            k2=low(k)
            if k2!=k and k2 in src: k2=k if src[k2]!=src[k] else None
            if k2: out[k2]=v
    # leave out regular forms
    full={k for k in out}
    for k in list(out):
        if k!=k.lower() or '|' in out[k] or not re.search(r"(s|ed|ing)$",k) or k in ('is','as','us','his'): continue
        g,s=L.golds,L.silvers; sg={x:g.pop(x) for x in (k,k.capitalize()) if x in g}; ss={x:s.pop(x) for x in (k,k.capitalize()) if x in s}
        p=None
        for f,st in ((L.stem_s,None),(L.stem_ed,None),(L.stem_ing,0.5)):
            if p is None:
                try: p,_=f(k,'NN',st,ctx)
                except Exception: p=None
        if p==out[k]: droppedw.append((k,out[k])); del out[k]; dropped+=1
        g.update(sg); s.update(ss)
    # kept after all where the rules of the app say it otherwise
    for l in (open(f'back-{a}.txt',encoding='utf8') if os.path.exists(f'back-{a}.txt') else []):
        k,v=l.rstrip('\n').split(' ',1); out[k]=v
    for k,v in {**names(a),**{l.split(' ')[0]:accent(l.rstrip('\n').split(' ')[1],a) for l in open('names.txt',encoding='utf8')}}.items():
        if any(f(k,'NN',st,ctx)[0] for f,st in ((L.stem_s,None),(L.stem_ed,None),(L.stem_ing,0.5))): continue
        if k not in full and k.capitalize() not in full or k in ('st','iosif'): out[k]=v
    gone=[(k,v) for k,v in droppedw]; open(f'gone-{a}.txt','w',encoding='utf8').write('\n'.join(f'{k} {v}' for k,v in gone)+'\n')
    b=sorted((k.encode()+b' '+v.encode()) for k,v in out.items())
    b.sort(key=lambda l:l.split(b' ')[0])
    open(f'{OUT}/en-{a}.txt','wb').write(b'\n'.join(b)+b'\n'); print(a,len(out),'left out',dropped,os.path.getsize(f'{OUT}/en-{a}.txt'))
