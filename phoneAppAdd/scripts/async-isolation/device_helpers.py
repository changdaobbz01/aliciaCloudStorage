import os
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET

LAB = Path(os.environ['ALICIA_ASYNC_LAB']).resolve()
ROOT = Path(__file__).resolve().parents[3]
PACKAGE = 'com.alicia.cloudstorage.phone.asyncisolationcheck'
ADB = [os.environ.get('ALICIA_ADB', 'adb'), '-s', os.environ['ALICIA_DEVICE_SERIAL']]


def device(*args, **kwargs):
    return subprocess.check_output(ADB + list(args), stderr=subprocess.STDOUT, timeout=20, **kwargs).decode('utf8', errors='replace')


def dialog(install=False):
    focus = device('shell', 'dumpsys', 'window')
    if install and 'AdbInstallActivity' not in focus:
        return
    if not install and 'com.miui.wakepath.ui.ConfirmStartActivity' not in focus:
        return
    name = '/data/local/tmp/alicia-async-isolation-install.xml'
    device('shell', 'uiautomator', 'dump', name)
    nodes = list(ET.fromstring(device('shell', 'cat', name)).iter('node'))
    if not install and not any(PACKAGE + '.test' in n.get('text', '') for n in nodes):
        return
    for node in nodes:
        if (install and node.get('text') == '继续安装') or (not install and node.get('resource-id') == 'android:id/button1' and node.get('text') in ['允许', '始终允许']):
            x, y, xx, yy = map(int, re.findall(r'\d+', node.get('bounds')))
            device('shell', 'input', 'tap', str((x+xx)//2), str((y+yy)//2))
            return


def install(path):
    # Refuse a normal debug/release artifact before invoking adb install.
    sdk = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
    if not sdk:
        properties = (ROOT / 'phoneAppAdd/local.properties').read_text(encoding='utf8')
        sdk = re.search(r'^sdk\.dir=(.+)$', properties, re.M).group(1).strip()
        sdk = sdk.replace('\\:', ':').replace('\\\\', '\\')
    candidates = sorted((Path(sdk) / 'build-tools').glob('*/aapt.exe' if os.name == 'nt' else '*/aapt'))
    if not candidates:
        raise RuntimeError('Android build-tools aapt is required to verify the isolated APK')
    badging = subprocess.check_output([str(candidates[-1]), 'dump', 'badging', str(path)]).decode('utf8')
    expected = PACKAGE + ('.test' if 'androidTest' in path.parts else '')
    actual = re.search(r"^package: name='([^']+)'", badging, re.M)
    if not actual or actual.group(1) != expected:
        raise RuntimeError('Refusing to install an APK without the isolated application ID')
    p = subprocess.Popen(ADB + ['install', '-r', '-t', str(path)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    deadline = time.monotonic() + 150
    try:
        while p.poll() is None:
            if time.monotonic() > deadline:
                raise TimeoutError('Temporary APK install')
            dialog(install=True)
            time.sleep(.4)
        output = p.communicate()[0].decode('utf8', errors='replace')
        if p.returncode or 'Success' not in output:
            raise RuntimeError(output)
    finally:
        if p.poll() is None:
            p.terminate()


def instrument(name, classes, count, args=()):
    device('shell', 'am', 'force-stop', PACKAGE)
    device('shell', 'am', 'start', '-W', '-n', PACKAGE + '/androidx.activity.ComponentActivity')
    with (LAB / (name + '.log')).open('wb') as out:
        subprocess.run(ADB + ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class', classes, *args, PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'], stdout=out, stderr=subprocess.STDOUT, timeout=300, check=True)
    data = (LAB / (name + '.log')).read_text(encoding='utf8', errors='replace')
    if f'OK ({count} test' not in data or 'INSTRUMENTATION_STATUS_CODE: -3' in data:
        raise RuntimeError(f'{name} failed or skipped; see {LAB / (name + ".log")}')
    print(f'{name}: {count} passed', flush=True)
    results[name] = count


def pull(folder, dest):
    dest.mkdir(exist_ok=True)
    for name in device('shell', 'run-as', PACKAGE, 'ls', 'cache/' + folder).splitlines():
        if not name.endswith('.png'):
            continue
        with (dest / name).open('wb') as out:
            subprocess.run(ADB + ['exec-out', 'run-as', PACKAGE, 'cat', 'cache/' + folder + '/' + name], stdout=out, check=True)
