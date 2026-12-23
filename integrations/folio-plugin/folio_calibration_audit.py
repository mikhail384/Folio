#!/usr/bin/env python3
"""Offline calibration coverage and sample-quality audit for Folio personal notes.

Does not generate, reproduce, identify, or export handwriting trajectories.
Accept only the user's own or explicitly consented note sample corpus. The result
contains aggregate symbol coverage, no source text labels longer than one char,
document identifiers, filenames, images, strokes, or timing trajectories.
"""
from __future__ import annotations
import argparse, collections, hashlib, json, math, unicodedata
from pathlib import Path

ALPHABETS = {
    "ru_lower": "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
    "ru_upper": "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ",
    "latin_lower": "abcdefghijklmnopqrstuvwxyz",
    "latin_upper": "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
    "digits": "0123456789",
    "punctuation": ".,!?;:-–—()[]{}'\"«»",
    "mathematics": "+=−×÷√π∞≤≥∫∑∈∉⊂⊆∪∩¬∧∨°±",
}
KNOWN = frozenset("".join(ALPHABETS.values()))
VALID_SOURCE = {"manual", "ocr-reviewed"}
MAX_BYTES = 16 * 1024 * 1024
MAX_POINTS = 16000
MAX_FILE_COUNT = 10000
MAX_DURATION_MS = 600000

def _valid_points(p):
    return isinstance(p, list) and 5 <= len(p) <= MAX_POINTS * 5 and len(p) % 5 == 0 \
        and all(type(v) in (float, int) and math.isfinite(v) for v in p) \
        and all(abs(p[i]) <= 1e7 and abs(p[i+1]) <= 1e7 and 0 <= p[i+2] <= 2
                for i in range(0, len(p), 5))

def audit_examples(examples, min_variants=3):
    if type(min_variants) is not int or not 1 <= min_variants <= 10:
        raise ValueError("min_variants must be an integer from 1 to 10")
    variants = collections.defaultdict(set)
    timed = collections.Counter()
    counts = collections.Counter()
    seen = set()
    for example in examples:
        counts["total"] += 1
        if not isinstance(example,dict) or example.get("format") != "folio-training-example-v1" \
            or example.get("source") not in VALID_SOURCE or example.get("kind") not in {"text","formula","unknown"}:
            counts["rejected"] += 1; continue
        label = example.get("text")
        if not isinstance(label,str):
            counts["rejected"] += 1; continue
        label = unicodedata.normalize("NFC",label)
        if not label.strip() or len(label)>64 or any(ord(c)<32 or ord(c)==127 for c in label):
            counts["rejected"] += 1; continue
        strokes=example.get("strokes")
        if not isinstance(strokes,list) or not 1<=len(strokes)<=128 or any(not isinstance(s,dict) or not _valid_points(s.get("points")) for s in strokes):
            counts["rejected"] += 1; continue
        if sum(len(s["points"])//5 for s in strokes)>MAX_POINTS:
            counts["rejected"] += 1; continue
        if any(str(s.get("action","")).startswith("ai:") or s.get("cuts") or s.get("tool","pen") not in {"pen","fountain","brush","pencil"} for s in strokes):
            counts["rejected"] += 1; continue
        # Count independent traces only: duplicate same strokes do not inflate coverage.
        trace = hashlib.sha256(json.dumps([s["points"] for s in strokes],separators=(",",":"),allow_nan=False).encode()).digest()
        key=(label,trace)
        if key in seen:
            counts["duplicate"] += 1; continue
        seen.add(key)
        counts["accepted"] += 1
        timings_ok=True; last=-1; first=None
        for s in strokes:
            t=s.get("pointTimesMs")
            if not isinstance(t,list) or len(t)!=len(s["points"])//5:
                timings_ok=False; break
            for v in t:
                if type(v) not in (int,float) or not math.isfinite(v) or v!=int(v) or v<last or v<0 or v>MAX_DURATION_MS:
                    timings_ok=False; break
                if first is None:first=v
                last=v
            if not timings_ok:break
        timings_ok = timings_ok and first is not None and last>first
        if timings_ok:counts["timed_accepted"] += 1
        if len(label)!=1 or label not in KNOWN:
            counts["multi_or_other"] += 1; continue
        if example["kind"]=="formula" and label not in ALPHABETS["mathematics"] and label not in ALPHABETS["digits"]:
            counts["formula_not_prose"] += 1; continue
        variants[label].add(trace)
        if timings_ok:timed[label]+=1
    result={}
    for group,alphabet in ALPHABETS.items():
        covered=[c for c in alphabet if variants.get(c)]
        enough=[c for c in alphabet if len(variants.get(c,()))>=min_variants]
        result[group]={"total":len(alphabet),"covered":len(covered),"ready":len(enough),
            "missing":[c for c in alphabet if not variants.get(c)],
            "needs_more":[c for c in covered if c not in enough],
            "needs_timed":[c for c in covered if timed[c]==0],
            "repeats":{c:len(variants.get(c,())) for c in alphabet},
        }
    return {"schema":"folio-calibration-coverage-v1","min_variants":min_variants,
        "examples":dict(counts),"groups":result,
        "limitations":"Geometry and timing validation only; not identity, OCR, spelling, or handwriting quality. No automatic extraction or sample export."}

def read_corpus(root):
    root=root.resolve(strict=True)
    if not root.is_dir():raise ValueError("Corpus directory required")
    files=sorted(root.glob("*.json"))
    if len(files)>MAX_FILE_COUNT:raise ValueError("Too many corpus entries")
    for p in files:
        if p.is_symlink() or p.resolve().parent!=root:raise ValueError("External file denied")
        if p.stat().st_size>MAX_BYTES:raise ValueError("Oversized corpus entry")
        b=p.read_bytes()
        # Existing Folio Corpus.examples verifies content-addressed file names.
        if len(p.stem)!=64 or hashlib.sha256(b).hexdigest()!=p.stem:
            raise ValueError("Sample filename digest mismatch")
        yield json.loads(b.decode("utf-8"))

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("corpus",type=Path)
    parser.add_argument("--min-variants",type=int,default=3)
    parser.add_argument("--consented-own-notes",action="store_true",help="Required: own or explicitly authorized personal notes only")
    args=parser.parse_args()
    if not args.consented_own_notes:parser.error("--consented-own-notes is required")
    print(json.dumps(audit_examples(read_corpus(args.corpus),args.min_variants),ensure_ascii=False,indent=2))
if __name__=="__main__":main()
