"""Offline desktop stress test for production Folio streams, queries and PDF keys.
Needs Java 8+ with compiler tools (Java 21 compiler module also works without javac executable).
The fallback JSON stub supports only quoting; Python independently parses exported JSON.
This does not test native PDF/PNG rendering, Android providers, GPU, or tablet FPS.
"""
from pathlib import Path
import json, shutil, subprocess, tempfile, zipfile

ROOT=Path(__file__).resolve().parents[1]

def main():
    source=ROOT/'app/src/main/java/ru/folio/notes'
    java=shutil.which('java')
    if not java: raise RuntimeError('Java unavailable')
    compiler=[shutil.which('javac')] if shutil.which('javac') else [java,'com.sun.tools.javac.Main']
    with tempfile.TemporaryDirectory(prefix='folio-export-perf-') as tmp:
        work=Path(tmp); classes=work/'classes'; classes.mkdir(); out=work/'fixtures'
        names=['Ink.java','InkGeometry.java','InkJsonWriter.java','FolioStreams.java','PdfExportFingerprint.java','NotebookQueries.java']
        stubs=list((ROOT/'tests/export-perf-stubs/org/json').glob('*.java'))
        subprocess.run([*compiler,'-encoding','UTF-8','-source','8','-target','8','-Xlint:-options','-d',str(classes),*[str(source/n) for n in names],*[str(p) for p in stubs],str(ROOT/'tests/FolioExportPerfTests.java')],check=True)
        subprocess.run([java,'-Xmx768m','-cp',str(classes),'ru.folio.notes.FolioExportPerfTests',str(out)],check=True)
        with zipfile.ZipFile(out/'before.folio') as before, zipfile.ZipFile(out/'after.folio') as after:
            a=before.read('document.json'); b=after.read('document.json'); assert a==b
            doc=json.loads(b); assert doc['format']=='folio' and doc['version']==3 and len(doc['pages'])==5
            assert sum(len(p['strokes']) for p in doc['pages'])==40
            assert all(len(p['layers'])==64 for p in doc['pages'])
            assert all(len(s['points'])==60 and len(s['azimuths'])==12 for p in doc['pages'] for s in p['strokes'])
            assert len([n for n in after.namelist() if n.startswith('assets/')])==1
            assert all(before.read(n)==after.read(n) for n in before.namelist())
        print('PASS independent Python JSON parse and full ZIP payload equality')

if __name__=='__main__':main()
