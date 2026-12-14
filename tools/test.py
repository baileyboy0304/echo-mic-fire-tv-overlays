#!/usr/bin/env python3
"""Offline tests; uses no household configuration, credentials or network."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from community_plugins import validate_manifest, validate_package

root=Path(__file__).resolve().parents[1]
manifest=json.loads((root/'kiosk-satellite-plugin.json').read_text(encoding='utf-8'))
validate_manifest(manifest)
keys={s['key'] for s in manifest['settings']}
assert not keys.intersection({'modeEntity','target','assistantEntity','boilerEntity','tideEntity','knowledgeImages','imageScript','tvReplyMode','cubeSpeakerVolume'})
assert next(s for s in manifest['settings'] if s['key']=='activityIndicators')['maxItems']==3
assert manifest['id']=='echo-mic-fire-tv-overlays'
assert manifest['name']=='Echo Mic and Fire TV Overlays'
assert (root/'src'/Path(*manifest['entryClass'].split('.'))).with_suffix('.java').is_file()
tile_setting=next(s for s in manifest['settings'] if s['key']=='pickerTiles')
def holds_action(s):return s['type']=='action' or any(holds_action(f) for f in s.get('fields',[]))
assert not holds_action(tile_setting), 'Native config loading requires an unprotected tile list'
assert 'Action' not in next(f for f in tile_setting['fields'] if f['key']=='kind')['options']
assert 'shizuku' not in manifest['capabilities']
source='\n'.join(p.read_text(encoding='utf-8') for folder in ['src','assets'] for p in (root/folder).rglob('*') if p.is_file() and p.suffix in {'.java','.js','.html','.css','.txt'})
assert not re.search(r'amazon[ _-]?extras',source,re.I), 'Retired plugin identity remains in runtime code'
launcher_source=(root/'companion/quick-controls/src/com/mph1970/ks/pickercontrol/MainActivity.java').read_text(encoding='utf-8')
assert manifest['name'] in launcher_source
assert not re.search(r'amazon[ _-]?extras',launcher_source,re.I)
assert not re.search(r'192\.168\.1\.|ks_portal_ecosystem|sensor\.lyme_regis|view_assist\.|vaca_vision\.',source)
assert 'popup.html' in [p.name for p in (root/'assets').iterdir()]
java_home=os.environ.get('JAVA_HOME')
def java(name):return str(Path(java_home)/'bin'/name) if java_home else name
with tempfile.TemporaryDirectory(prefix='ks-extras-test-') as temp:
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/DashboardOrigin.java'),str(root/'tests/DashboardOriginTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'DashboardOriginTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/OverlayInitialization.java'),str(root/'tests/OverlayInitializationTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'OverlayInitializationTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/Routing.java'),str(root/'tests/RoutingTest.java'),str(root/'src/io/github/baileyboy0304/ksextras/MediaDashboard.java'),str(root/'src/io/github/baileyboy0304/ksextras/DiagnosticUpdates.java'),str(root/'src/io/github/baileyboy0304/ksextras/CoalescedTask.java'),str(root/'tests/UpdateBurstTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'RoutingTest'],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'UpdateBurstTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/DiscoveryLease.java'),str(root/'tests/DiscoveryLeaseTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'DiscoveryLeaseTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/MusicDuck.java'),str(root/'tests/MusicDuckTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'MusicDuckTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/VoiceTurn.java'),str(root/'tests/VoiceTurnTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'VoiceTurnTest'],check=True)
    subprocess.run([java('javac'),'--release','8','-cp',temp,'-d',temp,str(root/'src/io/github/baileyboy0304/ksextras/PickerModel.java'),str(root/'tests/PickerModelTest.java')],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp,'PickerModelTest'],check=True)
# Controller tests use an immediate Handler and mock HA transport; no household actions.
from android_sdk import android_platform
sdk=Path(os.environ.get('ANDROID_HOME', str(Path.home()/'android-sdk')))
platform=android_platform(sdk,'35')
with tempfile.TemporaryDirectory(prefix='ks-picker-actions-') as temp:
    cp=os.pathsep.join([str(root/'dist/kiosk-plugin-sdk-1.jar'),str(platform),*[str(root/'vendor'/r['file']) for r in json.loads((root/'vendor/dependencies.json').read_text(encoding='utf-8')) if not r['file'].endswith('-sources.jar')]])
    files=['tests/android/os/Handler.java','src/io/github/baileyboy0304/ksextras/Routing.java','src/io/github/baileyboy0304/ksextras/PickerModel.java','src/io/github/baileyboy0304/ksextras/PickerState.java','src/io/github/baileyboy0304/ksextras/PickerControls.java','tests/PickerControlsTest.java','src/io/github/baileyboy0304/ksextras/PickerTransfer.java','src/io/github/baileyboy0304/ksextras/PickerStorage.java','tests/PickerStorageTest.java','src/io/github/baileyboy0304/ksextras/PickerSettingsTransfer.java','tests/PickerSettingsTransferTest.java']
    subprocess.run([java('javac'),'--release','8','-cp',cp,'-d',temp,*[str(root/f) for f in files]],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp+os.pathsep+cp,'io.github.baileyboy0304.ksextras.PickerControlsTest'],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp+os.pathsep+cp,'io.github.baileyboy0304.ksextras.PickerStorageTest'],check=True)
    subprocess.run([java('java'),'-ea','-cp',temp+os.pathsep+cp,'io.github.baileyboy0304.ksextras.PickerSettingsTransferTest'],check=True)
package=root/'dist'/f"{manifest['id']}-{manifest['version']}.zip"
if package.exists():
    validate_package(package.read_bytes(),manifest)
    from test_dex_bridges import verify
    verify(package)
    expected=package.with_suffix('.zip.sha256').read_text().split()[0]
    assert hashlib.sha256(package.read_bytes()).hexdigest()==expected
    print('Official offline package validation and checksum passed')
print('Manifest and portable-source checks passed')
subprocess.run(['node','--test',str(root/'tests/dashboard.test.cjs')],check=True)

from test_native_view import run as test_native
test_native()

from test_capture_scene import run as test_capture
test_capture()
