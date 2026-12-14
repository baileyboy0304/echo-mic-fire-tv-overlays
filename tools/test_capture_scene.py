#!/usr/bin/env python3
"""Exercise the production capture scene selection with lightweight view fakes."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def run():
    source = (ROOT / 'src/io/github/baileyboy0304/ksextras/EchoMicFireTvOverlays.java').read_text(encoding='utf-8')
    start = source.index('  private OverlayCapture.Scene captureScene() {')
    end = source.index('\n  private void showSurface(', start)
    method = source[start:end]
    harness = r'''
import java.util.*;
public class CaptureSceneTest {
  static class View {
    static final int VISIBLE=0, INVISIBLE=4, GONE=8;
    int visibility=VISIBLE; float alpha=1; boolean attached=true;
    int getVisibility(){return visibility;}
  }
  static class Surface { View view; Surface(View v){view=v;} }
  static class Picker { View view=new View(); View captureView(){return view;} }
  static class OverlayCapture {
    static boolean visible(View v){return v!=null && v.attached && v.alpha>=.99f && v.visibility==View.VISIBLE;}
    static class Target { String key; View view; Target(String k,View v){key=k;view=v;} }
    static class Scene {
      String kind,path; boolean ready; List<Target> targets;
      Scene(long g,String k,String p,boolean r,List<Target> t,boolean tv){kind=k;path=p;ready=r;targets=t;}
    }
  }
  Map<String,Surface> surfaces=new HashMap<>();
  Picker picker; String popupKind="dashboard",popupPath="example-dashboard/weather";
  long generation=1; boolean dashboardRevealed, tv=true;
  View dashboardPanel=new View(), dashboardProgress=new View();
  boolean isTv(){return tv;}
  __METHOD__
  public static void main(String[] args){
    CaptureSceneTest f=new CaptureSceneTest();
    f.surfaces.put("popup",new Surface(new View()));
    f.surfaces.put("clock",new Surface(new View()));
    f.dashboardPanel.alpha=0;
    assert !f.captureScene().ready : "Loading dashboard must be incomplete";
    // ready() has fired, but its delayed reveal has not run yet.
    f.dashboardRevealed=true;
    assert !f.captureScene().ready : "Ready callback cannot certify the spinner-only frame";
    f.dashboardPanel.alpha=1;
    assert !f.captureScene().ready : "An outstanding progress indicator still blocks completion";
    f.dashboardProgress.visibility=View.GONE;
    OverlayCapture.Scene shown=f.captureScene();
    assert shown.ready && shown.kind.equals("dashboard") && shown.path.equals("/example-dashboard/weather");
    f.dashboardPanel.attached=false;
    assert !f.captureScene().ready : "Detached content is not a complete dashboard";
    f.dashboardPanel.attached=true;
    f.dashboardPanel=null;
    assert !f.captureScene().ready : "Missing content is not a complete dashboard";
    f.surfaces.remove("popup");
    assert f.captureScene().ready && f.captureScene().kind.equals("clock") && f.captureScene().path.isEmpty();
    f.picker=new Picker();
    assert f.captureScene().kind.equals("picker") && f.captureScene().ready;
    System.out.println("Capture scene: loading/reveal interval, visible panel, detached panel, clock and picker passed");
  }
}
'''.replace('__METHOD__', method)
    java_home = os.environ.get('JAVA_HOME')
    def java(name):
        return str(Path(java_home) / 'bin' / name) if java_home else name
    with tempfile.TemporaryDirectory(prefix='ks-capture-scene-') as folder:
        file = Path(folder) / 'CaptureSceneTest.java'
        file.write_text(harness, encoding='utf-8')
        subprocess.run([java('javac'), '--release', '8', '-d', folder, str(file)], check=True)
        subprocess.run([java('java'), '-ea', '-cp', folder, 'CaptureSceneTest'], check=True)


if __name__ == '__main__':
    run()
