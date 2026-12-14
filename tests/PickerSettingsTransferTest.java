package io.github.baileyboy0304.ksextras;
import java.util.*;
import java.lang.reflect.*;
import android.os.Handler;
import me.jxl.kiosk.plugins.PluginHost;

/** No network/files: cover commands waiting for an in-flight background list refresh. */
public class PickerSettingsTransferTest {
  public static void main(String[] args)throws Exception {
    final boolean[] active={true};final int[] applied={0};final ArrayDeque<Runnable> timers=new ArrayDeque<>();
    Handler handler=new Handler(){public boolean postDelayed(Runnable task,long delay){timers.add(task);return true;}};
    PluginHost host=(PluginHost)Proxy.newProxyInstance(PluginHost.class.getClassLoader(),new Class[]{PluginHost.class},(p,m,a)->m.getName().equals("setupResult")?active[0]:null);
    PickerSettingsTransfer ui=new PickerSettingsTransfer(host,handler,null,()->Collections.emptyMap(),v->{});
    Field busy=PickerSettingsTransfer.class.getDeclaredField("busy");busy.setAccessible(true);busy.set(ui,true);
    Method ready=PickerSettingsTransfer.class.getDeclaredMethod("whenReady",String.class,Runnable.class,int.class);ready.setAccessible(true);
    Runnable action=()->applied[0]++;
    ready.invoke(ui,"run",action,0);assert applied[0]==0&&timers.size()==1;
    busy.set(ui,false);timers.remove().run();assert applied[0]==1:"User operation resumes after list refresh";
    busy.set(ui,true);ready.invoke(ui,"run",action,0);active[0]=false;timers.remove().run();assert applied[0]==1&&timers.isEmpty():"Cancelled run never starts a write";
    active[0]=true;ready.invoke(ui,"run",action,0);ui.close();timers.remove().run();assert applied[0]==1:"Stopped plugin never starts a queued write";
    System.out.println("PASS: background refresh handoff, cancelled run and stopped session");
  }
}
