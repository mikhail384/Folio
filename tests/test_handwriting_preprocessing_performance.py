"""Exact differential tests and optional CPU timings using synthetic strokes only."""
from pathlib import Path
import importlib.util
import sys
import argparse
import time
import statistics
import math
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
def load(root):
    source = root / 'integrations/folio-handwriting'
    sys.path.insert(0,str(source))
    old = sys.modules.pop('dataset',None)
    try:
        modules=[]
        for name in ('dataset','word_data'):
            spec=importlib.util.spec_from_file_location(name,source/(name+'.py'))
            module=importlib.util.module_from_spec(spec)
            spec.loader.exec_module(module)
            modules.append(module)
            sys.modules[name]=module
        return modules
    finally:
        sys.path.pop(0)
        if old is not None: sys.modules['dataset']=old

def fixtures():
    random=np.random.default_rng(20261223)
    for i in range(1200):
        paths=[]
        for j in range(1+i%12):
            coords=random.normal(loc=(j*5+i%3,j%3),scale=4,size=(1+(i+j*7)%46,2)).astype(np.float32)
            if j%5==1:coords[:]=coords[0]
            paths.append(coords)
        count=32+32*(i%4)
        width=np.ptp(np.concatenate(paths),axis=0)
        if min(width)<.2 or not .1<=float(width[0]/width[1])<=5:continue
        word=[np.column_stack([p,random.uniform(.021,2,len(p)).astype(np.float32)]) for p in paths]
        coords=np.concatenate(paths).flatten().tolist()
        times=random.integers(0,200,len(coords)//2).tolist()
        yield paths,word,count,coords,times,i%2==0

def compare(baseline, candidate, samples):
    a,b=baseline;c,d=candidate
    checks=0
    for paths,word,count,coords,times,flip in samples:
        original=a.inferred_paths(coords,times);actual=c.inferred_paths(coords,times)
        assert original==actual
        for normalized in (paths,a.normalize(paths,flip_y=flip)):
            p=a.resample(normalized,count);q=c.resample(normalized,count)
            assert p.shape==q.shape and p.tobytes()==q.tobytes()
            assert np.count_nonzero(q[:,2])==len(paths)
            checks+=1
        p,x=b.trajectory(word,flip=flip,count=count);q,y=d.trajectory(word,flip=flip,count=count)
        assert p.shape==q.shape and p.tobytes()==q.tobytes() and x==y
        assert np.count_nonzero(q[:,3])==len(paths)
        checks+=2
    print(f"PASS {checks} exact preprocessing comparisons; {len(samples)} synthetic fixtures")
def benchmark(modules,samples):
    a,b=modules
    names=['single-character resample + time splits','word trajectory']
    def trial(which):
        t=time.perf_counter()
        for paths,word,count,coords,times,flip in samples:
            if which==0:
                a.inferred_paths(coords,times);a.resample(paths,count)
            else:
                b.trajectory(word,flip=flip,count=count)
        return (time.perf_counter()-t)*1000
    for which in range(2):
        trial(which)
        print(f"{names[which]} {statistics.median(trial(which) for _ in range(5)):.3f} ms")
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('baseline',type=Path)
    parser.add_argument('--benchmark',action='store_true')
    args=parser.parse_args()
    base=load(args.baseline.resolve());candidate=load(ROOT)
    samples=list(fixtures())
    compare(base,candidate,samples)
    if args.benchmark:
        print('Baseline');benchmark(base,samples)
        print('Candidate');benchmark(candidate,samples)
if __name__=='__main__':main()
