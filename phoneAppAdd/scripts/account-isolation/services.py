"""Opt-in real Identity + Cloud API, separate H2 databases and a loopback delay proxy."""
import os
from pathlib import Path
import socket
import subprocess
import sys
import time

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[2]
IDENTITY=Path(os.environ['ALICIA_IDENTITY_CHECKOUT']).resolve()
LAB=Path(os.environ['ALICIA_ACCOUNT_LAB']).resolve()
assert IDENTITY.name=='mainSite' and (IDENTITY/'mainSiteApi/pom.xml').is_file()
fixtures=[(HERE/'IdentityAccountLabTest.java',IDENTITY/'mainSiteApi/src/test/java/com/alicia/cloudstorage/identity/IdentityAccountLabTest.java'),
          (HERE/'CloudAccountLabTest.java',ROOT/'CloudStorageApi/src/test/java/com/alicia/cloudstorage/api/CloudAccountLabTest.java')]
created=[];processes=[]
try:
    LAB.mkdir(parents=True,exist_ok=True)
    assert not any((LAB/name).exists() for name in ['ready','stop'])
    for port in [18962,18964,18965,18966]:
        with socket.socket() as probe:probe.bind(('127.0.0.1',port))
    for source,target in fixtures:
        assert not target.exists(),str(target)
        contents=source.read_bytes();target.write_bytes(contents);created.append((target,contents))
    for cwd,module,klass,log in [(IDENTITY,'mainSiteApi','IdentityAccountLabTest','identity.log'),(ROOT,'CloudStorageApi','CloudAccountLabTest','cloud.log')]:
        wrapper=cwd/'mvnw.cmd'
        if not wrapper.exists():wrapper=ROOT/'mvnw.cmd'
        processes.append(subprocess.Popen([str(wrapper),'-f',str(cwd/module/'pom.xml'),'-Dtest='+klass,'-Daccount.lab.dir='+str(LAB),'test'],cwd=cwd,stdout=(LAB/log).open('wb'),stderr=subprocess.STDOUT))
    deadline=time.monotonic()+180
    while not all((LAB/name).exists() for name in ['identity-ready','cloud-ready']):
        if any(p.poll() is not None for p in processes) or time.monotonic()>deadline:raise RuntimeError('Backend startup failed; see identity.log/cloud.log')
        time.sleep(.5)
    processes.append(subprocess.Popen([sys.executable,'-X','utf8',str(HERE/'proxy.py')],stdout=(LAB/'proxy.log').open('wb'),stderr=subprocess.STDOUT))
    time.sleep(.6)
    assert processes[-1].poll() is None
    (LAB/'ready').write_text('real Identity + Cloud API ready')
    print('Real Identity + Cloud API + H2 ready on loopback 18962/18964/18965/18966',flush=True)
    deadline=time.monotonic()+43200
    while not (LAB/'stop').exists() and time.monotonic()<deadline:
        if any(p.poll() is not None for p in processes):raise RuntimeError('A lab service exited; see logs')
        time.sleep(.5)
finally:
    if created:(LAB/'stop').touch()
    for process in processes:
        if process is processes[-1] and (LAB/'ready').exists():process.terminate()
        try:process.wait(timeout=45)
        except subprocess.TimeoutExpired:process.terminate();process.wait(timeout=20)
    for target,contents in created:
        if target.read_bytes()!=contents:raise RuntimeError('Temporary fixture changed; kept for inspection: '+str(target))
        target.unlink()
