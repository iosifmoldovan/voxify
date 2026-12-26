import json,hashlib,time,re,numpy as np,onnxruntime as ort,soundfile as sf
from faster_whisper import WhisperModel
J=open('m.onnx.json').read(); print('SHA json',hashlib.sha256(J.encode()).hexdigest(),len(J)); c=json.loads(J)
print('CONF',{k:v for k,v in c.items() if k!='phoneme_id_map'}); m={k:v[0] for k,v in c['phoneme_id_map'].items()}
print('SHA onnx',hashlib.sha256(open('m.onnx','rb').read()).hexdigest())
o=ort.SessionOptions(); o.intra_op_num_threads=2
t=time.time(); s=ort.InferenceSession('m.onnx',o); print('LOAD',time.time()-t,[ (i.name,i.shape,i.type) for i in s.get_inputs()],[(i.name,i.shape) for i in s.get_outputs()])
hz=c['audio']['sample_rate']
def say(p):
    ids=[1,0]; miss=[x for x in p if x not in m]
    if miss: print('MISSING',miss)
    for x in p:
        if x in m: ids+=[m[x],0]
    ids.append(2); r=s.run(None,{'input':np.array([ids],np.int64),'input_lengths':np.array([len(ids)],np.int64),'scales':np.array([.667,1,.8],np.float32)})
    return r[0].squeeze()
w=WhisperModel('large-v3-turbo',device='cpu',compute_type='int8',cpu_threads=4)
W=lambda t:re.findall(r'\w+',t.lower().replace('ş','ș').replace('ţ','ț'))
def wer(a,b):
    D=np.zeros((len(a)+1,len(b)+1),int); D[:,0]=range(len(a)+1); D[0]=range(len(b)+1)
    for i in range(len(a)):
        for j in range(len(b)): D[i+1,j+1]=min(D[i,j+1]+1,D[i+1,j]+1,D[i,j]+(a[i]!=b[j]))
    return D[-1,-1]
C=json.load(open('cases.json')); tot={}
for kind in ('mine','espeak'):
    err=n=ch=0; dur=tim=0; allx=[]; peaks=[];rms=[];lead=[];tail=[]
    for k,x in enumerate(C):
        for rep in range(3):
            t=time.time(); a=np.concatenate([say(p) for p in x[kind]]); tim+=time.time()-t; dur+=len(a)/hz; ch+=len(x['text'])
            peaks.append(float(abs(a).max())); rms.append(float(np.sqrt((a**2).mean())))
            loud=np.where(abs(a)>.01)[0]; lead.append(loud[0]/hz); tail.append((len(a)-loud[-1])/hz)
            if rep==0: allx+=[a,np.zeros(int(.2*hz))]
            from scipy.signal import resample_poly; seg,_=w.transcribe(resample_poly(a,320,441).astype('float32'),language='ro',beam_size=1); h=' '.join(g.text for g in seg)
            e=wer(W(x['text']),W(h)); err+=e; n+=len(W(x['text']))
            if e: print(kind,k,rep,e,h)
    print('RESULT',kind,'WER %.2f%%'%(100*err/n),'RTF %.3f'%(tim/dur),'chars/s %.1f'%(ch/dur),'peak %.2f..%.2f'%(min(peaks),max(peaks)),'rms %.3f..%.3f'%(min(rms),max(rms)),'lead %.3f tail %.3f'%(np.mean(lead),np.mean(tail)))
    sf.write(kind+'.wav',np.concatenate(allx),hz)
import resource; print('MEM',resource.getrusage(resource.RUSAGE_SELF).ru_maxrss)
