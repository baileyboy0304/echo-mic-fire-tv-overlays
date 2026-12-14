// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import java.lang.ref.WeakReference;
import java.util.Collections;
import me.jxl.kiosk.plugins.PluginHost;

/** Opens the public KS view, never takes ownership of its audio player. */
final class NativeMusicView implements Application.ActivityLifecycleCallbacks {
  interface Listener {
    void dismissed();
    void status(String value, boolean error);
  }
  private final PluginHost host;
  private final Handler main;
  private final Listener listener;
  private Application app;
  private WeakReference<Activity> activity = new WeakReference<>(null);
  private boolean foreground, wanted, opening, shown, ownsTask, closed;
  private long epoch;

  NativeMusicView(PluginHost host, Handler main, Listener listener) {
    this.host = host; this.main = main; this.listener = listener;
  }

  void attach(Context context) {
    if (app != null || closed) return;
    app = (Application) context.getApplicationContext();
    app.registerActivityLifecycleCallbacks(this);
    Context c = context;
    for (int i = 0; i < 12 && c != null; i++) {
      if (c instanceof Activity) {
        activity = new WeakReference<>((Activity)c);
        foreground = ((Activity)c).hasWindowFocus();
        break;
      }
      c = c instanceof android.content.ContextWrapper
          ? ((android.content.ContextWrapper)c).getBaseContext() : null;
    }
  }

  boolean active() { return wanted || opening || shown; }

  void show() {
    if (active() || closed) return;
    if (app == null) { listener.status("Open KS once to initialize the native view", true); return; }
    wanted = opening = true;
    final long ticket = ++epoch;
    ownsTask = !foreground;
    try {
      if (!foreground) {
        Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
        if (launch == null) throw new IllegalStateException("KS launch activity unavailable");
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        app.startActivity(launch);
      }
      listener.status("Opening native KS Now Playing", false);
      main.postDelayed(() -> attempt(ticket, 0), 350);
    } catch (RuntimeException e) { fail(ticket, e.getMessage()); }
  }

  private boolean valid(long ticket) { return !closed && wanted && ticket == epoch; }
  private void attempt(long ticket, int count) {
    if (!valid(ticket)) return;
    if (!foreground) {
      if (count < 12) main.postDelayed(() -> attempt(ticket, count + 1), 250);
      else fail(ticket, "KS could not come to the foreground");
      return;
    }
    host.executeCommand("showNowPlaying", Collections.emptyMap(), (ok, data, error) -> main.post(() -> {
      if (!valid(ticket)) return;
      if (!ok) { fail(ticket, error); return; }
      host.executeCommand("isScreensaverActive", Collections.emptyMap(), (read, state, why) -> main.post(() -> {
        if (!valid(ticket)) return;
        if (read && Boolean.TRUE.equals(state)) {
          opening = false; shown = true;
          listener.status("Native KS Now Playing", false);
        } else if (count < 12) main.postDelayed(() -> attempt(ticket, count + 1), 250);
        else fail(ticket, "KS refused the view; check Now Playing and active playback");
      }));
    }));
  }

  private void fail(long ticket, String reason) {
    if (!valid(ticket)) return;
    hide();
    listener.dismissed(); // No relaunch loop; explicit Show music can retry.
    listener.status("Native display unavailable: " + reason, true);
  }

  void screensaver(boolean active) {
    if (!active && shown && !opening) {
      hide();
      listener.dismissed(); // A close/Back press remains dismissed for this playback session.
    }
  }

  void hide() {
    if (!active() && !ownsTask) return;
    final long ticket = ++epoch;
    wanted = opening = shown = false;
    host.executeCommand("hideNowPlaying", Collections.emptyMap(), (ok, data, error) -> main.post(() -> {
      if (ticket == epoch) returnTask();
    }));
    // A slow/failed host callback must not strand our foreground task.
    main.postDelayed(() -> { if (ticket == epoch) returnTask(); }, 1000);
  }

  private void returnTask() {
    if (!ownsTask) return;
    ownsTask = false;
    Activity a = activity.get();
    if (foreground && a != null && !a.isFinishing()) a.moveTaskToBack(true);
  }

  void close() {
    hide();
    returnTask();
    closed = true;
    if (app != null) app.unregisterActivityLifecycleCallbacks(this);
    app = null;
  }

  public void onActivityResumed(Activity a) { activity = new WeakReference<>(a); foreground = true; }
  public void onActivityPaused(Activity a) {
    foreground = false;
    if (shown && !opening && wanted) {
      // The user chose another app. Do not fight Home/app switching.
      ownsTask = false;
      hide();
      listener.dismissed();
    }
  }
  public void onActivityCreated(Activity a, Bundle b) {}
  public void onActivityStarted(Activity a) {}
  public void onActivityStopped(Activity a) {}
  public void onActivitySaveInstanceState(Activity a, Bundle b) {}
  public void onActivityDestroyed(Activity a) { if (activity.get() == a) activity.clear(); }
}
