import io.github.baileyboy0304.ksextras.MusicDuck;
import java.util.*;
import java.util.function.Consumer;

public class MusicDuckTest {
  static class Store implements MusicDuck.Store {
    MusicDuck.Record record;
    boolean writable = true;
    public MusicDuck.Record load() { return record; }
    public boolean save(MusicDuck.Record r) { if (!writable) return false; record=r; return true; }
  }
  static class Volume implements MusicDuck.Volume {
    double level=100;
    boolean failWrite;
    List<Double> writes=new ArrayList<>();
    Queue<Runnable> jobs=new ArrayDeque<>();
    public void read(Consumer<Double> done) { jobs.add(()->done.accept(level)); }
    public void write(double value, Consumer<Boolean> done) {
      jobs.add(()->{writes.add(value); if(!failWrite) level=Math.round(value); done.accept(!failWrite);});
    }
    void drain() { int cap=30; while(!jobs.isEmpty() && cap-->0) jobs.remove().run(); assert cap>0; }
  }
  static MusicDuck make(Store s,Volume v) { return new MusicDuck(s,v,message->{}); }
  public static void main(String[] args) {
    Store s=new Store(); Volume v=new Volume(); MusicDuck d=make(s,v);
    d.duck(25);v.drain();assert v.level==25 && s.record.original==100;
    d.duck(25);v.drain();assert v.writes.size()==1; // Duplicate voice stages do not compound ducking.
    d.restore();v.drain();assert v.level==100 && s.record==null;
    d.duck(25);v.drain();d.close(); // Abrupt shutdown before restore.
    d=make(s,v);d.recover();v.drain();assert v.level==100 && s.record==null;
    v.level=37;d.duck(25);v.drain();assert v.level==9;
    d.close();d=make(s,v);d.duck(25);v.drain();assert v.level==9 && s.record.original==37;
    d.restore();v.drain();assert v.level==37;
    d.duck(25);v.drain();v.level=42;d.restore();v.drain();assert v.level==42 && s.record==null;
    v.level=100;d.duck(25);v.jobs.remove().run(); // Journal saved, lowering command still queued.
    d.restore();v.drain();assert v.level==100 && s.record==null; // Restore waits for lowering to finish.
    d.duck(25);v.drain();v.failWrite=true;d.restore();v.drain();assert v.level==25 && s.record!=null;
    v.failWrite=false;d.recover();v.drain();assert v.level==100 && s.record==null;
    s.writable=false;d.duck(25);v.drain();assert v.level==100; // Never duck without a durable record.
    s.writable=true;d.restore();v.drain();
    d.duck(25);v.drain();d.restore();v.jobs.remove().run();d.duck(25);v.drain();
    assert v.level==25 && s.record.original==100;d.restore();v.drain();assert v.level==100;
    d.duck(25);v.drain();d.restore();v.jobs.remove().run();d.close();v.drain();
    assert s.record!=null;d=make(s,v);d.recover();v.drain();assert s.record==null && v.level==100;
    v.level=0;d.duck(25);v.drain();d.restore();v.drain();assert v.level==0;
    System.out.println("Persistent duck: restart, rounded levels, user override, failed writes, overlapping turns and shutdown passed");
  }
}
