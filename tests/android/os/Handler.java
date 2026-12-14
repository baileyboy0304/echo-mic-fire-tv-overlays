package android.os;
/** Offline controller test scheduler: delayed tasks never run automatically. */
public class Handler {
  public boolean post(Runnable task) { task.run(); return true; }
  public boolean postDelayed(Runnable task,long delay) { return true; }
  public void removeCallbacks(Runnable task) {}
}
