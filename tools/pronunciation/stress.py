import json,collections,random,gzip
rol=json.load(open('rol.json'));f=json.load(open('freq.json'));ref=json.load(open('ref.json'))
V='aăâîeiou'
def idx(m): return m.index("'")           # letter that carries the stress
lab={};amb={}
for w,v in rol.items():
    c=collections.Counter()
    for k in v:
        i=idx(k[0])
        if i<len(w) and w[i] in V: c[i]+=1
    if not c: continue
    lab[w]=c.most_common(1)[0][0]
    if len(c)>1: amb[w]=dict(c)
print(len(lab),len(amb)); print([(w,amb[w]) for w in sorted(amb,key=lambda w:-f.get(w,0))[:120]])
def build(words):
    root=[None,{},collections.Counter()]
    for w in words:
        l=len(w)-lab[w]; wt=1
        n=root; n[2][l]+=wt
        for ch in reversed('^'+w):
            n=n[1].setdefault(ch,[None,{},collections.Counter()]); n[2][l]+=wt
    out=[]
    def go(n,p,suf):
        best=n[2].most_common(1)[0]; l=p
        if n[2].get(p,0)<best[1]: l=best[0]; out.append((suf,l))
        if len(n[2])==1 and l==best[0]: return
        for ch,c in n[1].items(): go(c,l,ch+suf)
    import sys; sys.setrecursionlimit(10000); go(root,-1,''); return out
def pred(tab,w):
    s='^'+w; r=None
    for i in range(len(s),-1,-1):
        x=tab.get(s[i:]); 
        if x is not None: r=x
    return len(w)-r
if __name__=='__main__':
    ws=sorted(lab); random.seed(1); random.shuffle(ws); a,b=ws[20000:],ws[:20000]
    t=dict(build(a)); hit=sum(pred(t,w)==lab[w] for w in b)/len(b); print('unseen',round(hit,4))
    t=build(ws); T=dict(t); print('entries',len(t),'all',sum(pred(T,w)==lab[w] for w in ws)/len(ws))
    raw='\n'.join(f'{s} {l}' for s,l in sorted(t)); print(len(raw),len(gzip.compress(raw.encode(),9)))
    # the reference's own stress, against RoLEX
    import re
    VP=re.compile('[aəɨeiouyɔ]'); 
