"""Opt-in real-device transfer recovery lab; never installs the production application ID."""
import argparse,json,os,re,socket,subprocess,sys,time,urllib.request
from pathlib import Path

HERE=Path(__file__).resolve().parent;ROOT=HERE.parents[2];PACKAGE='com.alicia.cloudstorage.phone.transfercheck'

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial',required=True)
    parser.add_argument('--report-dir',type=Path,required=True)
    parser.add_argument('--include-lock',action='store_true',help='Run lock-screen upload last; unlock the phone manually afterwards.')
    args=parser.parse_args();report=args.report_dir.resolve();report.mkdir(parents=True,exist_ok=False)
    os.environ.update(ALICIA_ASYNC_LAB=str(report),ALICIA_TRANSFER_LAB=str(report),ALICIA_DEVICE_SERIAL=args.serial)
    sys.path.insert(0,str(ROOT/'phoneAppAdd/scripts/async-isolation'));import device_helpers as h
    h.PACKAGE=PACKAGE;h.results={}
    original={kind:re.search('Override '+kind+r': (\S+)',h.device('shell','wm',kind),re.I) for kind in ['size','density']}
    fixture=ROOT/'CloudStorageApi/src/test/java/com/alicia/cloudstorage/api/IsolatedMultipartLabTest.java'
    contents=(HERE/'IsolatedMultipartLabTest.java').read_bytes();created=False;processes=[];installed=[];reverse=False
    def read(name):
        try:return json.loads(h.device('shell','run-as',PACKAGE,'cat','files/lifecycle-'+name+'.json'))
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired,json.JSONDecodeError):return None
    def wait(name,timeout=90):
        deadline=time.monotonic()+timeout
        while time.monotonic()<deadline:
            value=read(name)
            if value is not None:return value
            time.sleep(.4)
        raise TimeoutError('No lifecycle '+name+' result; inspect the instrumentation log.')
    def save(name,value): (report/name).write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    def lifecycle(mode,action='resume',width='normal'):
        label=mode+'-'+action+'-'+width
        h.device('shell','wm','size','1230x2880' if width=='normal' else '960x2100');h.device('shell','wm','density','480');time.sleep(2)
        h.device('shell','am','force-stop',PACKAGE)
        h.device('shell','run-as',PACKAGE,'rm','-f','files/lifecycle-ready.json','files/lifecycle-done.json','files/lifecycle-restored.json')
        h.device('shell','am','start','-W','-n',PACKAGE+'/androidx.activity.ComponentActivity')
        with (report/(label+'-prepare.log')).open('wb') as output:
            process=subprocess.Popen(h.ADB+['shell','am','instrument','-w','-r','-e','class','com.alicia.cloudstorage.phone.ui.TransferLifecycleDeviceTest#uploadAcrossLifecycle','-e','transferRecovery','true','-e','lifecycleMode',mode,PACKAGE+'.test/androidx.test.runner.AndroidJUnitRunner'],stdout=output,stderr=subprocess.STDOUT)
            try:
                ready=wait('ready');save(label+'-ready.json',ready)
                partials=[p.parent for p in report.glob('objects-*/*/1') if not (p.parent/'final').exists()]
                partial=max(partials,key=lambda p:(p/'1').stat().st_mtime) if partials else None
                if partial is not None:save(label+'-object-before.json',{'directory':str(partial),'files':sorted(p.name for p in partial.iterdir())})
                if mode=='kill':
                    h.device('shell','am','force-stop',PACKAGE)
                    check=subprocess.run(h.ADB+['shell','pidof',PACKAGE],capture_output=True,text=True)
                    assert str(ready['pid']) not in check.stdout.split()
                    save(label+'-process-stop.json',{'oldPid':ready['pid'],'oldProcessAbsent':True})
                elif mode=='lock':h.device('shell','input','keyevent','223')
                else:h.device('shell','input','keyevent','3')
                if mode!='kill':
                    time.sleep(10)
                    if mode=='lock':
                        policy=h.device('shell','dumpsys','window','policy')
                        save(label+'-keyguard.json',{'locked':bool(re.search(r'^\s+showing=true',policy,re.M))})
                        assert re.search(r'^\s+showing=true',policy,re.M)
                urllib.request.urlopen('http://127.0.0.1:18765/lab/release').close()
                if mode=='kill':
                    process.wait(timeout=30)
                    h.instrument(label+'-restore','com.alicia.cloudstorage.phone.ui.TransferLifecycleDeviceTest#inspectRestartedUpload',1,['-e','transferRecovery','true','-e','expectRecovery','true','-e','recoveryAction',action])
                    result=wait('restored')
                    if action in ['reselect','cancel']:
                        assert partial is not None and partial.resolve().is_relative_to(report)
                        assert list(partial.iterdir())==[], 'Canceled multipart data remains in the isolated object store'
                        result['canceledObjectDirectoryEmpty']=True
                    save(label+'-result.json',result);h.pull('lifecycle-evidence',report/(label+'-screenshots'))
                else:
                    result=wait('done');process.wait(timeout=30)
                    assert 'OK (1 test)' in (report/(label+'-prepare.log')).read_text(encoding='utf8')
                    h.results[label]=1;save(label+'-result.json',result)
            finally:
                if process.poll() is None:process.terminate();process.wait(timeout=10)
    try:
        for port in [18764,18765]:
            with socket.socket() as probe:probe.bind(('127.0.0.1',port))
        assert not fixture.exists(),'Existing fixture source must be preserved.'
        fixture.write_bytes(contents);created=True
        processes.append(subprocess.Popen([sys.executable,'-X','utf8',str(HERE/'proxy.py')],stdout=(report/'proxy.log').open('wb'),stderr=subprocess.STDOUT))
        processes.append(subprocess.Popen([str(ROOT/'mvnw.cmd'),'-f','CloudStorageApi/pom.xml','-Dtest=IsolatedMultipartLabTest','-Dlab.dir='+str(report),'test'],cwd=ROOT,stdout=(report/'cloud.log').open('wb'),stderr=subprocess.STDOUT))
        base='http://127.0.0.1:18765'
        command=[str(ROOT/'phoneAppAdd/gradlew.bat'),'-I',str(HERE/'isolated.gradle'),'-PALICIA_API_BASE_URL='+base,'-PALICIA_RAG_BASE_URL='+base+'/rag','-PALICIA_RAG_EXECUTION_BASE_URL='+base+'/rag-execution','-PALICIA_RAG_CLOUD_EXECUTION_ENABLED=false',':app:testDebugUnitTest',':app:assembleDebug',':app:assembleDebugAndroidTest']
        with (report/'build.log').open('wb') as output:subprocess.run(command,cwd=ROOT/'phoneAppAdd',stdout=output,stderr=subprocess.STDOUT,check=True)
        deadline=time.monotonic()+120
        while not (report/'ready').exists():
            if time.monotonic()>deadline or any(p.poll() is not None for p in processes):raise RuntimeError('Isolated service startup failed.')
            time.sleep(.3)
        h.device('reverse','--no-rebind','tcp:18765','tcp:18765');reverse=True
        apk=ROOT/'phoneAppAdd/app/build/outputs/apk'
        for suffix,path in [('',apk/'debug/app-debug.apk'),('.test',apk/'androidTest/debug/app-debug-androidTest.apk')]:h.install(path);installed.append(PACKAGE+suffix)
        # Obtain MIUI's explicit launch consent for this test helper before UiAutomation owns the window.
        helper = PACKAGE + '.test/androidx.test.core.app.InstrumentationActivityInvoker$EmptyActivity'
        consent = subprocess.Popen(h.ADB+['shell', "am start -W -n '"+helper+"'"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(15):
            try:h.dialog()
            except (subprocess.CalledProcessError,subprocess.TimeoutExpired):pass
            if consent.poll() is not None:break
            time.sleep(.3)
        if consent.poll() is None:consent.terminate();consent.wait(timeout=10)
        h.device('shell','am','force-stop',PACKAGE+'.test')
        lifecycle('background')
        for action,width in [('resume','normal'),('reselect','narrow'),('cancel','normal')]:lifecycle('kill',action,width)
        h.instrument('network-regression','com.alicia.cloudstorage.phone.ui.MultipartDeviceVerification',7)
        h.instrument('history-migration','com.alicia.cloudstorage.phone.ui.TransferHistoryIsolationDeviceTest,com.alicia.cloudstorage.phone.data.TransferHistoryDaoTest',4)
        h.instrument('picker-scope','com.alicia.cloudstorage.phone.ui.TransferLifecycleDeviceTest#pickerResultIsBoundToItsTaskAndAccountService',1,['-e','transferRecovery','true'])
        save('picker-scope.json',read('scope-check'))
        for width,size in [('normal','1230x2880'),('narrow','960x2100')]:
            h.device('shell','am','force-stop',PACKAGE)
            h.device('shell','wm','size',size);h.device('shell','wm','density','480');time.sleep(4)
            h.instrument('transfer-ui-'+width,'com.alicia.cloudstorage.phone.ui.TransferScreenTest',1,['-e','visualArtifacts','true'])
            h.pull('alicia-transfer-visual',report/('transfer-ui-'+width))
        if args.include_lock:lifecycle('lock')
    finally:
        (report/'stop').touch()
        for kind,value in original.items():h.device('shell','wm',kind,value.group(1) if value else 'reset')
        for package in reversed(installed):subprocess.run(h.ADB+['uninstall',package],timeout=50,check=False)
        if reverse:subprocess.run(h.ADB+['reverse','--remove','tcp:18765'],check=False,stdout=subprocess.DEVNULL)
        for process in reversed(processes):
            try:process.wait(timeout=15)
            except subprocess.TimeoutExpired:process.terminate();process.wait(timeout=15)
        if created and fixture.is_file() and fixture.read_bytes()==contents:fixture.unlink()
        save('results.json',h.results)
        h.device('shell','rm','-f','/data/local/tmp/alicia-async-isolation-install.xml')
    print(json.dumps(h.results,indent=2))

if __name__=='__main__':main()
