import json,re,collections
ref=json.load(open('ref.json'));f=json.load(open('freq.json'));rol=json.load(open('rol.json'))
V='aăâîeiou'
VP='aəɨeiouyʊɪɔjwʲ'
def groups(w): return re.findall('['+V+']+|[^'+V+']+',w)
# consonants
def hard(w,k):
    """the r that closes a noun keeps its sound before an ending"""
    return re.match('r(ul|ului|uri|urile|urilor)$',w[k:]) is not None or (w[k-1:k]=='u' and re.match('ri(le|lor)?$',w[k:]) is not None) or w in('fără','oră')
def cons(g,prev,nxt,w0,at=0):
    """g: consonant letters, prev/nxt: vowel groups around (or '')"""
    o='';n=len(g);i=0
    while i<n:
        c=g[i]; x=g[i+1] if i+1<n else ''; last=i==n-1; v=nxt[:1] if last else ''
        soft=(nxt[:1] if last else '') in ('e','i') and v!=''
        if c=='c':
            if x=='h' and i+2==n and nxt[:1] in ('e','i') and nxt: o+='k'; i+=2; continue
            o+='tʃ' if soft else 'k'
        elif c=='g':
            if x=='h' and i+2==n and nxt[:1] in ('e','i') and nxt: o+='ɡ'; i+=2; continue
            o+='dʒ' if soft else 'ɡ'
        elif c=='ș': o+='ʃ'
        elif c=='ț': o+='ts'
        elif c=='j': o+='ʒ'
        elif c=='q': o+='k'
        elif c=='x': o+='ɡz' if last and nxt and prev and prev[-1] in 'e' or (last and nxt and not prev and False) else 'ks'
        elif c=='r': o+='ɾ' if last and nxt and (o or prev) and not hard(w0,at+i) else 'r'
        elif c=='n': o+='ŋ' if x=='g' else 'n'
        else: o+=c
        i+=1
    return o
if __name__=='__main__':
    tab=collections.defaultdict(collections.Counter); bad={}; tot=ok=0; ex={}
    for w,r in ref.items():
        if r.count('ˈ')!=1: continue
        gs=groups(w); at=0; parts=[]
        for k,g in enumerate(gs):
            parts.append(None if g[0] in V else cons(g,gs[k-1] if k else '',gs[k+1] if k+1<len(gs) else '',w,at)); at+=len(g)
        pat='^'+''.join('(?:ˈ?)'+re.escape(p) if p is not None else '([ˈ'+VP+']*?)' for p in parts)+'$'
        # the mark stands before the vowel, or before the glide that opens the syllable
        m=re.match(pat,r.replace('ˌ','')); tot+=1
        if not m: bad[w]=f.get(w,0); continue
        ok+=1
        vs=[g for g in gs if g[0] in V]; n=0
        for k,g in enumerate(gs):
            if g[0] not in V: continue
            x=m[n+1]; prev=gs[k-1] if k else ''
            key=('^' if k==0 else '')+g+('$' if k==len(gs)-1 else '')
            soft='' if not prev else ('s' if prev[-1] in 'cg' and g[0] in 'ei' and len(g)>1 else '')
            tab[key+soft][x]+=1; ex[key+soft,x]=w; n+=1
    print(tot,ok); print([(w,ref[w]) for w in sorted(bad,key=bad.get,reverse=True)[:60]])
    json.dump({k:dict(v) for k,v in tab.items()},open('tab.json','w'),ensure_ascii=False)
    print(len(tab)); 
    for k,c in sorted(tab.items(),key=lambda t:-sum(t[1].values()))[:150]: print(k,'·',', '.join(f'{r} {n} ({ex[k,r]})' for r,n in c.most_common(5)))
