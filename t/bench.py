import json,time,re,sys,numpy as np,onnxruntime as ort,hashlib,os
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
tok=json.load(open('tokenizer.json')); V=tok['model']['vocab']; print('VOCAB',len(V),json.dumps(V,ensure_ascii=False))
C=json.load(open('cases.json'))
W=lambda t:re.findall(r"[\w']+",t.lower())
def wer(a,b):
    D=np.zeros((len(a)+1,len(b)+1),int); D[:,0]=range(len(a)+1); D[0]=range(len(b)+1)
    for i in range(len(a)):
        for j in range(len(b)): D[i+1,j+1]=min(D[i,j+1]+1,D[i+1,j]+1,D[i,j]+(a[i]!=b[j]))
    return D[-1,-1]
w=WhisperModel('small.en',device='cpu',compute_type='int8',cpu_threads=4)
def voice(n): return np.fromfile(n+'.bin',np.float32).reshape(-1,1,256)
def run(s,ph,v):
    ids=[V[c] for c in ph if c in V]; return s.run(None,dict(zip([i.name for i in s.get_inputs()],[np.array([[0,*ids,0]],np.int64),v[len(ids)],np.ones(1,np.float32)])))[0].squeeze()
def test(m,vn='af_heart',n=2,asr=True,key='mine_us'):
    o=ort.SessionOptions(); o.intra_op_num_threads=n; o.enable_mem_pattern=False
    t=time.time(); s=ort.InferenceSession(m,o); l=time.time()-t; v=voice(vn); d=x=0;e=k=0;pk=[];rms=[];lead=[];tail=[];bad=[]
    if vn=='af_heart' and n==2: print('IO',[(i.name,i.shape,i.type) for i in s.get_inputs()],[(i.name,i.shape) for i in s.get_outputs()])
    for c in C:
        t=time.time(); a=run(s,c[key].replace('❓',''),v); x+=time.time()-t; d+=len(a)/24000; pk.append(float(abs(a).max())); rms.append(float(np.sqrt((a**2).mean())))
        loud=np.where(abs(a)>.01)[0]; lead.append(loud[0]/24000); tail.append((len(a)-loud[-1])/24000)
        if asr:
            h=' '.join(g.text for g in w.transcribe(resample_poly(a.astype(np.float32),2,3).astype('float32'),language='en',beam_size=1)[0]); q=wer(W(c['text']),W(h)); e+=q;k+=len(W(c['text']))
            if q: bad.append(h.strip())
    print('BENCH',key,m,vn,'threads',n,'load %.2f RTF %.3f'%(l,x/d),'WER',e,'/',k,'peak %.2f-%.2f rms %.3f-%.3f lead %.2f tail %.2f'%(min(pk),max(pk),min(rms),max(rms),np.mean(lead),np.mean(tail)),bad[:14],flush=True)
M='model_quantized.onnx'
for k in ('mine_us','ref_us'): test(M,key=k)
test(M,'am_michael'); test(M,'af_bella')
for v in ('bf_emma','bm_george'):
    for k in ('mine_gb','ref_gb'): test(M,v,key=k)
test(M,n=1,asr=False); test(M,n=4,asr=False)
import resource; print('MEM',resource.getrusage(resource.RUSAGE_SELF).ru_maxrss)
