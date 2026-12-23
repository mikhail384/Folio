"""Run isolated Android performance workload; always restore the ordinary APK."""
import json
import re
import sys
from device import adb, ROOT

def read_report(stdout, phase):
    # Instrumentation writes the full synthetic JSON to its result bundle even when
    # external app storage is unavailable. Use this same output instead of pulling
    # a stale file, or asking for access to private app/cache contents.
    decoder = json.JSONDecoder()
    for match in re.finditer(r'\{', stdout):
        try:
            candidate, _ = decoder.raw_decode(stdout[match.start():])
        except (ValueError, json.JSONDecodeError):
            continue
        if isinstance(candidate, dict) and candidate.get('phase') == phase and 'checksPassed' in candidate:
            return candidate
    raise RuntimeError('No verified synthetic performance report in instrumentation output')

def main():
    phase = sys.argv[1] if len(sys.argv)>1 else 'after'
    assert phase in ('before','after')
    try:
        adb('install','-r',str(ROOT/'build/embedded/Folio.apk'))
        result = adb('shell','am','instrument','-w','-e','phase',phase,'ru.folio.notes/ru.folio.notes.PerformanceTests')
        (ROOT/'dist'/('native-performance-'+phase+'.txt')).write_text(result+'\n',encoding='utf-8')
        report = read_report(result,phase)
        (ROOT/'dist'/('performance-'+phase+'.json')).write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
        verdict = re.search(r'(?m)^(?:INSTRUMENTATION_RESULT: stream=)?(PASS|FAIL) (\d+) native performance checks\r?$', result)
        if not (verdict and verdict.group(1) == 'PASS' and int(verdict.group(2)) == report.get('assertions') and report.get('checksPassed') is True and report.get('reportWritten') is True and 'INSTRUMENTATION_FAILED' not in result):
            raise RuntimeError('Performance checks or report persistence failed')
    finally:
        adb('install','-r',str(ROOT/'dist/Folio.apk'))
        adb('shell','am','start','-n','ru.folio.notes/.MainActivity')

if __name__ == '__main__':
    main()
