#!/usr/bin/env python3
"""Build the companion using an explicitly supplied signing key."""
from pathlib import Path
import argparse, hashlib, os, subprocess, tempfile, zipfile

parser=argparse.ArgumentParser()
parser.add_argument('--keystore',required=True)
parser.add_argument('--alias',default='picker')
args=parser.parse_args()
root=Path(__file__).resolve().parent
sdk=Path(os.environ['ANDROID_HOME'])
java=Path(os.environ['JAVA_HOME'])/'bin'
bt=sdk/'build-tools/35.0.0'
android=sdk/'platforms/android-35/android.jar'
assert os.environ.get('KS_PICKER_SIGNING_PASSWORD'),'Set KS_PICKER_SIGNING_PASSWORD'
win=os.name=='nt'
def exe(folder,name,batch=False):
    return folder/(name+('.bat' if batch else '.exe') if win else name)
def run(*args):
    subprocess.run([str(a) for a in args],check=True)
out=root/'build';out.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory() as tmp:
    work=Path(tmp)
    resources=work/'resources';classes=work/'classes';dex=work/'dex'
    for d in [resources,classes,dex]:d.mkdir()
    run(exe(bt,'aapt2'),'compile','--dir',root/'res','-o',resources)
    unsigned=work/'unsigned.apk'
    run(exe(bt,'aapt2'),'link','-o',unsigned,'--manifest',root/'AndroidManifest.xml','-I',android,*resources.glob('*.flat'))
    run(exe(java,'javac'),'--release','8','-cp',android,'-d',classes,*sorted((root/'src').rglob('*.java')))
    run(exe(bt,'d8',True),'--min-api','26','--lib',android,'--output',dex,*classes.rglob('*.class'))
    with zipfile.ZipFile(unsigned,'a',zipfile.ZIP_DEFLATED) as z:
        for p in dex.glob('*.dex'):z.write(p,p.name)
    aligned=work/'aligned.apk'
    run(exe(bt,'zipalign'),'-f','4',unsigned,aligned)
    apk=out/'overlay-quick-controls-0.1.1.apk'
    run(exe(bt,'apksigner',True),'sign','--ks',Path(args.keystore).resolve(),'--ks-key-alias',args.alias,'--ks-pass','env:KS_PICKER_SIGNING_PASSWORD','--out',apk,aligned)
    run(exe(bt,'apksigner',True),'verify','--verbose','--print-certs',apk)
    apk.with_suffix('.apk.sha256').write_text(hashlib.sha256(apk.read_bytes()).hexdigest()+'  '+apk.name+'\n')
    print(apk)
