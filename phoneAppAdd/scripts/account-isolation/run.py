import json,os,re,subprocess,sys,time
from pathlib import Path

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[2]
sys.path.insert(0,str(ROOT/'phoneAppAdd/scripts/async-isolation'))
os.environ['ALICIA_ASYNC_LAB']=os.environ['ALICIA_ACCOUNT_LAB']
import device_helpers as h
LAB=Path(os.environ['ALICIA_ACCOUNT_LAB']).resolve()
label=sys.argv[1];suite=sys.argv[2];mode_arg=sys.argv[3] if len(sys.argv)>3 else 'both'
assert re.fullmatch(r'[a-zA-Z0-9_-]+',label)
cases={'before':('BeforeAccountIsolationReproductionTest',6),'profile':('ProfileIsolationTest',12),'password':('PasswordIsolationTest',10),'admin':('AdminIsolationTest',16),'admin-ui':('AdminIsolationTest#actualDialogsKeepBusyBackAndReopenAfterCompletion',1)}
cases['all']=('ProfileIsolationTest,PasswordIsolationTest,AdminIsolationTest',38)
cases['list-repro']=('AdminIsolationTest#preMutationListCannotReplaceCommittedCreateOrQuota',1)
klass,count=cases[suite]
original={kind:re.search('Override '+kind+r': (\S+)',h.device('shell','wm',kind),re.I) for kind in ['size','density']}
installed=[];h.results={}
try:
    assert (LAB/'ready').exists() and not (LAB/'stop').exists()
    apk=ROOT/'phoneAppAdd/app/build/outputs/apk'
    for suffix,path in [('',apk/'debug/app-debug.apk'),('.test',apk/'androidTest/debug/app-debug-androidTest.apk')]:
        h.install(path);installed.append(h.PACKAGE+suffix)
    for port in [18965,18966]:h.device('reverse',f'tcp:{port}',f'tcp:{port}')
    for mode,size in [('normal','1230x2880'),('narrow','960x2100')]:
        if mode_arg not in [mode,'both']:continue
        h.device('shell','wm','size',size);h.device('shell','wm','density','480');time.sleep(1)
        name=f'{label}-{suite}-{mode}'
        # Keep each viewport's raw evidence separate, including states Android cannot capture.
        h.device('shell',f'run-as {h.PACKAGE} sh -c "rm -f cache/account-isolation-evidence/*.png cache/account-isolation-evidence/*.txt"')
        try:
            try:
                class_names=','.join('com.alicia.cloudstorage.phone.ui.'+part for part in klass.split(','))
                h.instrument(name,class_names,count,['-e','accountIsolation','true','-e','asyncWidth','410' if mode=='normal' else '320'])
                if suite=='before':raise AssertionError('Expected the original source to fail all isolation assertions')
            except RuntimeError:
                if suite!='before':raise
                log=(LAB/(name+'.log')).read_text(encoding='utf8')
                assert f'Tests run: {count},  Failures: {count}' in log
                assert len(re.findall(r'INSTRUMENTATION_STATUS: stack=(?:java.lang.AssertionError|org.junit.ComparisonFailure)',log))==count
                h.results[name]={'reproduced':count};print(name+': all '+str(count)+' assertion failures reproduced',flush=True)
        finally:
            dest=LAB/(name+'-evidence');dest.mkdir(exist_ok=True)
            for filename in h.device('shell','run-as',h.PACKAGE,'ls','cache/account-isolation-evidence').splitlines():
                if not any(filename.startswith(part.split('#')[0]) for part in klass.split(',')) or not filename.endswith(('.png','.txt')):continue
                with (dest/filename).open('wb') as out:subprocess.run(h.ADB+['exec-out','run-as',h.PACKAGE,'cat','cache/account-isolation-evidence/'+filename],stdout=out,check=True)
finally:
    for kind,match in original.items():h.device('shell','wm',kind,match.group(1) if match else 'reset')
    if installed:
        for port in [18965,18966]:h.device('reverse','--remove',f'tcp:{port}')
    for package in reversed(installed):subprocess.run(h.ADB+['uninstall',package],timeout=50,check=False)
    h.device('shell','rm','-f','/data/local/tmp/alicia-async-isolation-install.xml')
    if 'package:com.alicia.cloudstorage.phone.accountisolationpreview' in h.device('shell','pm','list','packages').splitlines():
        h.device('shell','am','start','-W','-n','com.alicia.cloudstorage.phone.accountisolationpreview/com.alicia.cloudstorage.phone.MainActivity')
    (LAB/f'{label}-{suite}-{mode_arg}-results.json').write_text(json.dumps(h.results,indent=2)+'\n',encoding='utf8')
