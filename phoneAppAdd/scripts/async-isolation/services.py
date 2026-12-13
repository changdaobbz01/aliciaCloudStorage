"""Run the opt-in loopback backend; stop by creating <ALICIA_ASYNC_LAB>/stop."""
import os
from pathlib import Path
import socket
import subprocess
import sys
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
LAB = Path(os.environ['ALICIA_ASYNC_LAB']).resolve()
fixture = ROOT / 'CloudStorageApi/src/test/java/com/alicia/cloudstorage/api/IsolatedIncomingShareLabTest.java'
contents = (HERE / fixture.name).read_bytes()
cloud = proxy = None
created = False
try:
    LAB.mkdir(parents=True, exist_ok=True)
    if fixture.exists() or any((LAB / name).exists() for name in ['ready', 'stop']):
        raise RuntimeError('Use an isolated checkout and a fresh output directory')
    for port in [18764, 18765, 18766]:
        with socket.socket() as probe:
            probe.bind(('127.0.0.1', port))
    fixture.write_bytes(contents)
    created = True
    proxy = subprocess.Popen([sys.executable, '-X', 'utf8', str(HERE / 'proxy.py')],
                             stdout=(LAB / 'proxy.log').open('wb'), stderr=subprocess.STDOUT)
    cloud = subprocess.Popen([str(ROOT / 'mvnw.cmd'), '-f', 'CloudStorageApi/pom.xml',
                              '-Dtest=IsolatedIncomingShareLabTest', '-Dlab.dir=' + str(LAB), 'test'],
                             cwd=ROOT, stdout=(LAB / 'cloud.log').open('wb'), stderr=subprocess.STDOUT)
    deadline = time.monotonic() + 180
    while not (LAB / 'ready').exists():
        if cloud.poll() is not None or proxy.poll() is not None or time.monotonic() > deadline:
            raise RuntimeError('Fixture readiness failed; see cloud.log and proxy.log')
        time.sleep(.5)
    print('Loopback API + H2 ready', flush=True)
    deadline = time.monotonic() + 3600
    while not (LAB / 'stop').exists() and time.monotonic() < deadline:
        time.sleep(.4)
finally:
    if created:
        (LAB / 'stop').touch()
    if cloud:
        try:
            cloud.wait(timeout=40)
        except subprocess.TimeoutExpired:
            cloud.terminate()
            cloud.wait(timeout=20)
    if proxy:
        proxy.terminate()
        proxy.wait(timeout=10)
    if created:
        if fixture.read_bytes() != contents:
            raise RuntimeError('Temporary Java fixture changed; left in place for review')
        fixture.unlink()
