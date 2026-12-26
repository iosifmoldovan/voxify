import json,time,numpy as np,onnxruntime as ort
m={k:v[0] for k,v in json.load(open('m.onnx.json'))['phoneme_id_map'].items()}; C=json.load(open('cases.json')); print(ort.__version__,ort.get_available_providers())
def test(n,opt=None,label=''):
    o=ort.SessionOptions(); o.intra_op_num_threads=n; o.enable_mem_pattern=False; o.add_session_config_entry('session.intra_op.allow_spinning','0')
    for k,v in (opt or {}).items(): o.add_session_config_entry(k,v)
    t=time.time(); s=ort.InferenceSession('m.onnx',o); l=time.time()-t; d=w=0
    for x in C[:8]:
        for p in x['mine']:
            ids=[1,0]+[i for c in p if c in m for i in (m[c],0)]+[2]; t=time.time()
            r=s.run(None,{'input':np.array([ids],np.int64),'input_lengths':np.array([len(ids)],np.int64),'scales':np.array([.667,1,.8],np.float32)})[0]; w+=time.time()-t; d+=r.size/22050
    print('BENCH',label,'threads',n,'load %.2f RTF %.3f'%(l,w/d),flush=True)
for n in (1,2,4): test(n)
test(4,{'mlas.enable_gemm_fastmath_arm64_bfloat16':'1'},'bf16')
test(4,{'session.set_denormal_as_zero':'1'},'denormal')
