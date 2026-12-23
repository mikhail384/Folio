import tempfile, hashlib, json, unittest
from pathlib import Path
from folio_calibration_audit import audit_examples,read_corpus

def sample(label="е", offset=0, timed=True, kind="text", source="manual"):
    stroke={"points":[offset,0,1,0,0,offset+1,2,1,0,0]}
    if timed:stroke["pointTimesMs"]=[0,20]
    return {"format":"folio-training-example-v1","source":source,"kind":kind,
            "text":label,"document_id":"private-doc","page_id":"private-page","strokes":[stroke]}
class AuditTests(unittest.TestCase):
    def test_duplicates(self):
        r=audit_examples([sample(),sample(),sample(offset=2)])
        self.assertEqual(r["groups"]["ru_lower"]["repeats"]["е"],2)
        self.assertEqual(r["examples"]["duplicate"],1)
    def test_case_distinct(self):
        r=audit_examples([sample("е"),sample("Е",1)])
        self.assertEqual(r["groups"]["ru_lower"]["covered"],1)
        self.assertEqual(r["groups"]["ru_upper"]["covered"],1)
    def test_normalize_nfc(self):
        r=audit_examples([sample("е\u0308")])
        self.assertEqual(r["groups"]["ru_lower"]["repeats"]["ё"],1)
    def test_word_no_letter_coverage(self):
        r=audit_examples([sample("функция")])
        self.assertEqual(r["groups"]["ru_lower"]["covered"],0)
        self.assertEqual(r["examples"]["multi_or_other"],1)
    def test_formula_no_prose_coverage(self):
        r=audit_examples([sample("е",kind="formula"),sample("∫",kind="formula")])
        self.assertEqual(r["groups"]["ru_lower"]["covered"],0)
        self.assertEqual(r["groups"]["mathematics"]["covered"],1)
    def test_timing(self):
        r=audit_examples([sample(timed=False),sample("ю",1)])
        self.assertEqual(r["examples"]["timed_accepted"],1)
        self.assertIn("е",r["groups"]["ru_lower"]["needs_timed"])
    def test_invalid_times(self):
        s=sample();s["strokes"][0]["pointTimesMs"]=[5,4]
        r=audit_examples([s])
        self.assertEqual(r["examples"].get("timed_accepted",0),0)
    def test_reject_ai(self):
        s=sample();s["strokes"][0]["action"]="ai:x"
        self.assertEqual(audit_examples([s])["examples"]["rejected"],1)
    def test_malformed(self):
        s=sample();s["strokes"][0]["points"][0]=float("nan")
        self.assertEqual(audit_examples([s])["examples"]["rejected"],1)
    def test_reviewed_only(self):
        r=audit_examples([sample(source="ocr"),sample(source="ocr-reviewed", offset=4)])
        self.assertEqual(r["examples"]["rejected"],1)
        self.assertEqual(r["examples"]["accepted"],1)
    def test_minimum(self):
        r=audit_examples([sample(offset=i) for i in range(3)])
        self.assertEqual(r["groups"]["ru_lower"]["ready"],1)
    def test_privacy(self):
        r=json.dumps(audit_examples([sample("private sentence")]))
        for fragment in ("private sentence","private-doc","private-page","pointTimesMs","strokes"):
            self.assertNotIn(fragment,r)
    def test_digest(self):
        with tempfile.TemporaryDirectory() as d:
            raw=json.dumps(sample()).encode()
            p=Path(d)/(hashlib.sha256(raw).hexdigest()+".json")
            p.write_bytes(raw)
            self.assertEqual(audit_examples(read_corpus(Path(d)))["examples"]["accepted"],1)
            p.write_bytes(raw+b" ")
            with self.assertRaises(ValueError):list(read_corpus(Path(d)))
    def test_existing_real_corpus_entrypoint(self):
        from corpus import Corpus
        with tempfile.TemporaryDirectory() as d:
            c=Corpus(d,'personal')
            c.add('е',sample()['strokes'])
            c.add('е',sample()['strokes'])
            c.add('е',sample(offset=7)['strokes'])
            c.add('функция',sample(offset=8)['strokes'])
            c.add('∫',sample(offset=9)['strokes'],'formula')
            r=audit_examples(read_corpus(Path(d)/'personal'))
            self.assertEqual(r['examples']['accepted'],4)
            self.assertEqual(r['groups']['ru_lower']['repeats']['е'],2)
            self.assertEqual(r['groups']['ru_lower']['covered'],1)
            self.assertEqual(r['groups']['mathematics']['covered'],1)
            self.assertEqual(r['examples']['timed_accepted'],4)
if __name__=="__main__":unittest.main(verbosity=2)
