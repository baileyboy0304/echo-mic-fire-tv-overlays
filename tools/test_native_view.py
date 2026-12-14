#!/usr/bin/env python3
"""Exercise the production native-view controller with deterministic Android/KS fakes."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    'android/os/Bundle.java': 'package android.os; public class Bundle {}',
    'android/os/Handler.java': '''package android.os; import java.util.*;
public class Handler {
 static class Task {long at; Runnable r; Task(long a,Runnable x){at=a;r=x;}}
 long now; List<Task> tasks=new ArrayList<>();
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long d){tasks.add(new Task(now+d,r));return true;}
 public void drain(){for(int i=0;!tasks.isEmpty()&&i<300;i++){tasks.sort(Comparator.comparingLong(t->t.at));Task t=tasks.remove(0);now=t.at;t.r.run();}if(!tasks.isEmpty())throw new AssertionError("unbounded retry");}
}''',
    'android/content/Intent.java': '''package android.content; public class Intent {
public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_REORDER_TO_FRONT=2;
public Intent addFlags(int f){return this;}}''',
    'android/content/pm/PackageManager.java': '''package android.content.pm;
public class PackageManager {public android.content.Intent getLaunchIntentForPackage(String p){return new android.content.Intent();}}''',
    'android/content/Context.java': '''package android.content; public class Context {
public Context getApplicationContext(){return this;}
public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
public String getPackageName(){return "ks.test";} public void startActivity(Intent i){}
}''',
    'android/content/ContextWrapper.java': '''package android.content;
public class ContextWrapper extends Context {public Context getBaseContext(){return null;}}''',
    'android/app/Activity.java': '''package android.app; public class Activity extends android.content.Context {
public Application app; public boolean focused; public int backs;
public Activity(Application a){app=a;}
public android.content.Context getApplicationContext(){return app;}
public boolean hasWindowFocus(){return focused;} public boolean isFinishing(){return false;}
public boolean moveTaskToBack(boolean x){backs++;focused=false;app.callback.onActivityPaused(this);return true;}
}''',
    'android/app/Application.java': '''package android.app; import android.os.Bundle;
public class Application extends android.content.Context {
public ActivityLifecycleCallbacks callback; public Activity activity; public int launches;
public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks c){callback=c;}
public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks c){callback=null;}
public void startActivity(android.content.Intent i){launches++;activity.focused=true;callback.onActivityResumed(activity);}
public interface ActivityLifecycleCallbacks {
void onActivityResumed(Activity a);void onActivityPaused(Activity a);
void onActivityCreated(Activity a,Bundle b);void onActivityStarted(Activity a);
void onActivityStopped(Activity a);void onActivitySaveInstanceState(Activity a,Bundle b);void onActivityDestroyed(Activity a);
}}
''',
    'me/jxl/kiosk/plugins/PluginHost.java': '''package me.jxl.kiosk.plugins; import java.util.Map;
public interface PluginHost {interface CommandCallback {void onResult(boolean ok,Object value,String error);}
void executeCommand(String name,Map<String,Object> args,CommandCallback callback);}
''',
    'io/github/baileyboy0304/ksextras/NativeMusicViewTest.java': '''package io.github.baileyboy0304.ksextras;
import android.app.*;import android.os.*;import java.util.*;import me.jxl.kiosk.plugins.*;
public class NativeMusicViewTest {
 static class Fixture implements PluginHost, NativeMusicView.Listener {
  Application app=new Application();Activity activity=new Activity(app);Handler handler=new Handler();
  NativeMusicView view=new NativeMusicView(this,handler,this);int dismissed,errors,shows;
  boolean refuse,hold;CommandCallback pending;List<String> commands=new ArrayList<>();
  Fixture(boolean front){app.activity=activity;activity.focused=front;view.attach(activity);}
  public void executeCommand(String n,Map<String,Object>a,CommandCallback cb){
   commands.add(n);if(n.equals("showNowPlaying")){shows++;if(hold){pending=cb;return;}}
   cb.onResult(true,n.equals("isScreensaverActive")?!refuse:null,null);
  }
  public void dismissed(){dismissed++;}public void status(String s,boolean e){if(e)errors++;}
  void checkAudio(){for(String n:commands)assert Arrays.asList("showNowPlaying","hideNowPlaying","isScreensaverActive").contains(n):n;}
 }
 public static void main(String[]args){
  Fixture f=new Fixture(false);f.view.show();f.handler.drain();assert f.view.active();assert f.app.launches==1;
  f.view.show();f.handler.drain();assert f.app.launches==1; // idempotent
  f.view.hide();f.handler.drain();assert !f.view.active();assert f.activity.backs==1;assert f.dismissed==0;f.checkAudio();
  f=new Fixture(true);f.view.show();f.handler.drain();f.view.hide();f.handler.drain();assert f.activity.backs==0;assert f.app.launches==0;
  f=new Fixture(false);f.view.show();f.handler.drain();f.view.screensaver(false);f.handler.drain();assert f.dismissed==1;assert f.activity.backs==1;
  f=new Fixture(false);f.view.show();f.handler.drain();f.view.onActivityPaused(f.activity);f.handler.drain();assert f.dismissed==1;assert f.activity.backs==0;assert !f.view.active();
  f=new Fixture(false);f.hold=true;f.view.show();f.handler.drain();assert f.pending!=null;
  f.view.hide();f.pending.onResult(true,null,null);f.handler.drain();assert !f.view.active();assert f.activity.backs==1;
  f=new Fixture(false);f.refuse=true;f.view.show();f.handler.drain();assert f.errors==1;assert f.dismissed==1;assert f.shows<=13;assert !f.view.active();assert f.activity.backs==1;
  f=new Fixture(false);f.view.show();f.handler.drain();f.view.close();f.handler.drain();assert f.app.callback==null;assert f.activity.backs==1;f.checkAudio();
  System.out.println("Native view: launch/return, foreground ownership, Back/Home, stale callback, bounded failure and shutdown passed");
 }
}''',
}

def run():
    java_root = os.environ.get('JAVA_HOME')
    def java(name):
        return str(Path(java_root) / 'bin' / name) if java_root else name
    with tempfile.TemporaryDirectory(prefix='ks-native-test-') as directory:
        temp = Path(directory)
        files = []
        for name, source in SOURCES.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(source, encoding='utf8')
            files.append(str(path))
        files.append(str(ROOT / 'src/io/github/baileyboy0304/ksextras/NativeMusicView.java'))
        subprocess.run([java('javac'), '--release', '8', '-d', directory, *files], check=True)
        subprocess.run([java('java'), '-ea', '-cp', directory,
                        'io.github.baileyboy0304/ksextras/NativeMusicViewTest'], check=True)

if __name__ == '__main__':
    run()
