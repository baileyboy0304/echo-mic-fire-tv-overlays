package com.mph1970.ks.pickercontrol;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.widget.Toast;

/** No layout, network credentials, background service or audio focus. */
public final class MainActivity extends Activity {
  @Override public void onCreate(Bundle saved) {
    super.onCreate(saved);
    final Context app = getApplicationContext();
    try {
      Intent toggle = new Intent("com.mph1970.ks.pickercontrol.TOGGLE_PICKER");
      toggle.setPackage("me.jxl.kiosk_satellite");
      toggle.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
      sendOrderedBroadcast(toggle, null, new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
          if (getResultCode() != 1) Toast.makeText(app,
              "Open KS once and enable Echo Mic and Fire TV Overlays Quick Controls, then try again.", Toast.LENGTH_LONG).show();
        }
      }, null, 0, null, null);
    } finally {
      finish(); overridePendingTransition(0, 0);
    }
  }
}
