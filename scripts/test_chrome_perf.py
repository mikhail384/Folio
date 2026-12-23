"""Desktop-only exact UI state/geometry tests and baseline-vs-candidate microbenchmarks.
   Usage: python scripts/test_chrome_perf.py --baseline /path/to/original --out /tmp/folio-chrome-qa
   No Android device or SDK required. This is not a measurement of Android display FPS.
"""
from pathlib import Path
import argparse, os, shutil, subprocess
ROOT=Path(__file__).resolve().parents[1]
def run(*args):
    subprocess.run([str(x) for x in args],check=True)
def compiler():
    java=shutil.which("java")
    if not java: raise RuntimeError("Java missing")
    javac=shutil.which("javac")
    return [javac] if javac else [java,"-m","jdk.compiler/com.sun.tools.javac.Main"]
def compile_files(source,out,extended):
    out.mkdir(parents=True,exist_ok=True)
    s=source/"app/src/main/java/ru/folio/notes"
    names=["PopoverMotion","FrameClock","RadialPalette","SmoothSpring","SpringDriver","EventTiming","PenGestures"]
    tests=["CommandTimingTests","PaletteTests","PopoverMotionTests","AnimationMicrobench"]
    if extended: names+=["ChromeVisualState"];tests+=["ChromePerformanceTests"]
    files=[s/(n+".java") for n in names]+[ROOT/"tests"/(n+".java") for n in tests]+[ROOT/"tests/desktop/android/view"/(n+".java") for n in ("View","Choreographer")]
    run(*compiler(),"-source","8","-target","8","-encoding","UTF-8","-d",out,*files)
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--baseline",type=Path,required=True)
    parser.add_argument("--out",type=Path,required=True)
    args=parser.parse_args()
    for phase,path,extended in (("baseline",args.baseline,False),("candidate",ROOT,True)):
        print(f"PHASE {phase}",flush=True)
        dst=args.out/phase;compile_files(path,dst,extended)
        tests=["CommandTimingTests","PaletteTests","PopoverMotionTests"]+["ChromePerformanceTests"]*extended+["AnimationMicrobench"]
        for test in tests:run("java","-Djava.awt.headless=true","-cp",dst,"ru.folio.notes."+test,dst/"preview")
    before=args.out/"baseline"/"preview";after=args.out/"candidate"/"preview"
    names=sorted(p.name for p in before.glob("*.png"))
    assert len(names)==120 and names==sorted(p.name for p in after.glob("*.png"))
    assert all((before/name).read_bytes()==(after/name).read_bytes() for name in names)
    print("PASS 120 desktop popover preview frames byte-identical")
if __name__=="__main__":main()
