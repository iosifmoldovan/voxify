"""Letters to sounds for words that are in no dictionary: EM alignment, then the longest context that decides."""
import sys,re,random,collections,math
R=sys.argv[1]; MODE=sys.argv[2] if len(sys.argv)>2 else 'full'
def load(a):
    W={}
    for l in open(f'{R}/en-{a}.txt',encoding='utf8'):
        k,v=l.rstrip('\n').split(' ',1); v=v.split('|')[0]
        if re.fullmatch('[a-z]{3,}',k) : W[k]=v
        elif re.fullmatch('[A-Z][a-z]{2,}',k): W.setdefault(k.lower(),v)
    return W
VOW='AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻᵊ'
def units(p):
    # stress sticks to the next sound
    return re.findall('[ˈˌ]?.ː?',p)
def align(W,it=6):
    P=collections.defaultdict(lambda:1.0); data=[(w,units(p)) for w,p in W.items() if len(units(p))<=len(w)*2]
    strip=lambda u:tuple(x.strip('ˈˌ') for x in u)
    for n in range(it):
        C=collections.Counter(); T=collections.Counter(); res={}
        for w,u in data:
            best={0:(0.0,None)}; back=[]
            for c in w:
                nx={}
                for j,(s,_) in best.items():
                    for k in range(0,4):
                        if j+k>len(u): break
                        g=strip(u[j:j+k]); q=s+math.log(P[(c,g)] if n else {0:.3,1:1,2:.05,3:.002}[k])
                        if j+k not in nx or q>nx[j+k][0]: nx[j+k]=(q,j)
                best=nx; back.append(nx)
            if len(u) not in best: continue
            j=len(u); al=[]
            for i in range(len(w)-1,-1,-1):
                pj=back[i][j][1]; al.append(''.join(u[pj:j])); g=strip(u[pj:j]); C[(w[i],g)]+=1; T[w[i]]+=1; j=pj
            res[w]=al[::-1]
        P=collections.defaultdict(lambda:1e-7,{k:v/T[k[0]] for k,v in C.items()})
    return res
CTX=[(0,0),(0,1),(1,1),(1,2),(2,2),(2,3),(3,3),(3,4),(4,4),(5,5)]
def build(al,minc=2,depth=len(CTX)):
    cnt=[collections.defaultdict(collections.Counter) for _ in CTX[:depth]]
    for w,a in al.items():
        s='^'*5+w+'$'*5
        for i,x in enumerate(a):
            for d,(l,r) in enumerate(CTX[:depth]): cnt[d][(s[i+5-l:i+5],s[i+5:i+6+r])][x]+=1
    t={}
    for d in range(depth):
        for (l,r),c in cnt[d].items():
            x,n=c.most_common(1)[0]
            if d and (n<minc): continue
            pv=None
            for e in range(d-1,-1,-1):
                le,re_=CTX[e]; k=(l[len(l)-le:],r[:re_+1])
                if k in t: pv=t[k]; break
            if pv!=x: t[(l,r)]=x
    return t
def say(t,w,depth=len(CTX)):
    s='^'*5+w+'$'*5; o=[]
    for i in range(len(w)):
        for l,r in reversed(CTX[:depth]):
            x=t.get((s[i+5-l:i+5],s[i+5:i+6+r]))
            if x is not None: o.append(x); break
    p=''.join(o); k=p.count('ˈ')
    if k>1:
        i=p.rindex('ˈ') if False else p.index('ˈ'); p=p[:i+1]+p[i+1:].replace('ˈ','ˌ')
    elif k==0:
        if 'ˌ' in p: p=p.replace('ˌ','ˈ',1)
        else:
            m=re.search('[AIOQWYaiuæɑɒɔɛɜɪʊʌ]',p); p=p[:m.start()]+'ˈ'+p[m.start():] if m else p
    return p
import subprocess
if __name__=='__main__':
    for a in ('us','gb') if MODE=='full' else ('us',):
        W=load(a); al=align(W); print(a,len(W),len(al))
        if MODE!='full':
            ks=sorted(al); random.Random(1).shuffle(ks); te=ks[:4000]; tr={k:al[k] for k in ks[4000:]}
            for minc,dep in ((2,7),(2,8),(2,10),(3,8),(3,10),(4,10)):
                t=build(tr,minc,dep); ns=lambda p:re.sub('[ˈˌ]','',p)
                pr=[(w,say(t,w,dep),W[w]) for w in te]; print(minc,dep,len(t),'exact %.3f sounds %.3f'%(sum(a==b for _,a,b in pr)/4000,sum(ns(a)==ns(b) for _,a,b in pr)/4000))
            print(pr[:40])
        else:
            t=build(al,int(sys.argv[3]),int(sys.argv[4])); open(f'{R}/en-{a}-letters.txt','w',encoding='utf8').write('\n'.join(f'{l}.{r} {x}' for (l,r),x in sorted(t.items()))+'\n')
            print(len(t),'own words',sum(say(t,w)==W[w] for w in al)/len(al))
