import re,json,unicodedata,sys
import piper_tts.phonemize_espeak as p
e=p.EspeakPhonemizer()
rx=re.compile(r"^[a-zăâîșț]+$")
freq={}
for l in open('ro_50k.txt',encoding='utf8'):
    w,n=l.split(); w=w.replace('ş','ș').replace('ţ','ț')
    if rx.match(w): freq[w]=freq.get(w,0)+int(n)
rol={}
for l in open('rolex/rolex.v1.txt',encoding='utf-8-sig'):
    c=l.rstrip('\n').split('\t'); w=c[0].lower()
    if rx.match(w) and "'" in c[4]: rol.setdefault(w,{}).setdefault((c[4].lower(),c[3].lower(),c[5]),0); rol[w][(c[4].lower(),c[3].lower(),c[5])]+=1
print(len(freq),len(rol),sum(w in rol for w in freq), 'multi-stress',sum(len({k[0] for k in v})>1 for v in rol.values()))
# only real Romanian words: in RoLEX and frequent
words=[w for w in sorted(freq,key=freq.get,reverse=True) if w in rol]
out={}
for w in words: out[w]="".join(e.phonemize("ro","casa "+w+" casa.")[0])
json.dump(out,open('ref.json','w'),ensure_ascii=False); json.dump({w:[list(k) for k in rol[w]] for w in rol},open('rol.json','w'),ensure_ascii=False); json.dump(freq,open('freq.json','w'),ensure_ascii=False)
print(len(words)); 
for w in words[:260]: print(w,out[w][7:-7],end=' | ')
