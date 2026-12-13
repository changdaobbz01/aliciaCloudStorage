import os
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import device_helpers as h

LAB=Path(os.environ['ALICIA_ASYNC_LAB']).resolve()
ROOT=Path(__file__).resolve().parents[3]
label=sys.argv[1]
assert re.fullmatch(r'[a-zA-Z0-9_-]+',label), 'Use a simple evidence label'
suite=sys.argv[2] if len(sys.argv)>2 else 'all'
mode_arg=sys.argv[3] if len(sys.argv)>3 else 'both'
h.results={}
original={kind:re.search('Override '+kind+r': (\S+)',h.device('shell','wm',kind),re.I) for kind in ['size','density']}
installed=[]
if suite.startswith('repro'):
    cases=[('preview','PreviewIsolationTest#closeIgnoresLateSuccess',1),('target','ShareTargetIsolationTest#closeReopenRejectsOldFolderSnapshot',1),('save','ShareSaveIsolationTest#closeReopenRejectsLateSaveSuccess',1)]
else:cases=[('preview','PreviewIsolationTest',8),('target','ShareTargetIsolationTest',6),('save','ShareSaveIsolationTest',8)]
if suite=='flows':cases=[('flows','IncomingShareFlowTest',6)]
if suite=='home':cases=[('home','HomeIsolationTest',6)]
if suite=='move-rename':cases=[('move-rename','MoveRenameIsolationTest',9)]
if suite=='mutations':cases=[('mutations','FileMutationIsolationTest',14)]
if suite=='manager':cases=[('manager','ShareManagementDeviceTest',13)]
if suite=='regression':cases += [('flows','IncomingShareFlowTest',6),('home','HomeIsolationTest',6),('move-rename','MoveRenameIsolationTest',9),('mutations','FileMutationIsolationTest',14),('manager','ShareManagementDeviceTest',13)]
try:
    assert (LAB/'ready').exists() and not (LAB/'stop').exists()
    apk=ROOT/'phoneAppAdd/app/build/outputs/apk'
    for suffix,path in [('',apk/'debug/app-debug.apk'),('.test',apk/'androidTest/debug/app-debug-androidTest.apk')]:
        h.install(path);installed.append(h.PACKAGE+suffix)
    for port in [18765,18766]:h.device('reverse',f'tcp:{port}',f'tcp:{port}')
    for mode,size in [('normal','1230x2880'),('narrow','960x2100')]:
        if mode_arg not in [mode,'both']:continue
        h.device('shell','wm','size',size);h.device('shell','wm','density','480');time.sleep(1)
        for group,classes,count in cases:
            if suite not in ['all','regression','repro',group,'repro-'+group]:continue
            name=label+'-'+group+'-'+mode
            try:
                h.instrument(name,'com.alicia.cloudstorage.phone.ui.'+classes,count,['-e','asyncIsolation','true','-e','asyncWidth','410' if mode=='normal' else '320'])
                if suite.startswith('repro'):raise RuntimeError('Expected an assertion failure on the unfixed source: '+name)
            except RuntimeError:
                if not suite.startswith('repro'):raise
                log=(LAB/(name+'.log')).read_text(encoding='utf-8')
                if 'Tests run: 1,  Failures: 1' not in log or 'java.lang.AssertionError' not in log:raise
                h.results[name]='reproduced'
                print(name+': expected isolation assertion failure reproduced',flush=True)
            finally:
                destination=LAB/(name+'-evidence')
                destination.mkdir(exist_ok=True)
                listing=h.device('shell','run-as',h.PACKAGE,'ls','cache/async-isolation-evidence')
                for filename in listing.splitlines():
                    if not filename.startswith(classes.split('#')[0]):continue
                    if filename.endswith(('.txt','.png')):
                        with (destination/filename).open('wb') as out:
                            subprocess.run(h.ADB+['exec-out','run-as',h.PACKAGE,'cat','cache/async-isolation-evidence/'+filename],stdout=out,check=True)
finally:
    for kind,match in original.items():h.device('shell','wm',kind,match.group(1) if match else 'reset')
    if installed:
        for port in [18765,18766]:h.device('reverse','--remove',f'tcp:{port}')
    for package in reversed(installed):subprocess.run(h.ADB+['uninstall',package],timeout=50,check=False)
    h.device('shell','rm','-f','/data/local/tmp/alicia-async-isolation-install.xml')
    (LAB/(label+'-'+suite+'-'+mode_arg+'-results.json')).write_text(json.dumps(h.results,indent=2),encoding='utf-8')
