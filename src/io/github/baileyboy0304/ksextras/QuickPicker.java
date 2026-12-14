// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.security.MessageDigest;
import java.util.*;
import me.jxl.kiosk.plugins.KsTheme;

/** Focus belongs only to this window, never to a replacement foreground Activity. */
public final class QuickPicker {
  static final String HELPER = "com.mph1970.ks.pickercontrol";
  static final String ACTION = HELPER + ".TOGGLE_PICKER";
  static final String PERMISSION = HELPER + ".permission.CONTROL_PICKER";
  public interface Listener {
    void opening();
    void openDashboard(String path);
    void closeDashboard();
    void closed();
    void status(String message, boolean error);
    void control(PickerModel.Tile tile, PickerControls.Result result);
    void readControl(PickerModel.Tile tile, PickerControls.Result result);
    void dimControl(PickerModel.Tile tile, int direction, PickerControls.Result result);
    void openPerson(PickerModel.Tile tile);
  }
  private final Context context;
  private final KsTheme theme;
  private final Handler main;
  private final Listener listener;
  View captureView(){return root;}
  private final WindowManager windows;
  private List<PickerModel.Tile> tiles = Collections.emptyList();
  private String title = "Quick controls";
  private int selected;
  private FrameLayout root;
  private HorizontalScrollView scroll;
  private LinearLayout tileRow;
  private TextView footer;
  private TextView feedback;
  private boolean busy, reading;
  private int viewEpoch;
  private final Map<Integer,Integer> heatingOptions=new HashMap<>();
  private final Map<Integer,PickerState> states=new HashMap<>();
  private int stateRevision,readCursor;
  private PickerModel.Tile pendingDim;
  private int pendingPercent;
  private final Runnable sendDim=()->flushDim();
  private final Runnable refresh = () -> readSelected();
  private boolean dashboard, registered, systemRegistered;
  private long lastToggle;
  private final Runnable idle = () -> close();
  private final BroadcastReceiver receiver = new BroadcastReceiver() {
    @Override public void onReceive(Context c, Intent intent) {
      if (!ACTION.equals(intent.getAction())) return;
      // The framework checks the sender's signature permission before delivery.
      if (isOrderedBroadcast()) setResultCode(1);
      long now = SystemClock.elapsedRealtime();
      if (now - lastToggle < 400) return;
      lastToggle = now;
      toggle();
    }
  };
  private final BroadcastReceiver system = new BroadcastReceiver() {
    @Override public void onReceive(Context c, Intent intent) {
      if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) close();
      else if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(intent.getAction())) {
        String reason = intent.getStringExtra("reason");
        if ("homekey".equals(reason) || "recentapps".equals(reason)) close();
      }
    }
  };
  public QuickPicker(Context context, KsTheme theme, Handler main, Listener listener) {
    this.context = context; this.theme = theme; this.main = main; this.listener = listener;
    windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
    if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(system, filter, Context.RECEIVER_EXPORTED);
    else context.registerReceiver(system, filter);
    systemRegistered = true;
    connectHelper();
  }
  public void configure(Map<String, Object> settings) {
    title = PickerModel.text(settings.get("pickerTitle"));
    if (title.isEmpty()) title = "Quick controls";
    tiles = PickerModel.tiles(settings.get("pickerTiles"));
    heatingOptions.clear();
    states.clear();pendingDim=null;main.removeCallbacks(sendDim);stateRevision++;
    viewEpoch++; reading = false;
    selected = PickerModel.move(selected, 0, tiles.size());
    if (root != null && !dashboard) render();
    connectHelper();
  }
  @SuppressWarnings("deprecation")
  private void connectHelper() {
    if (registered) return;
    try {
      PackageManager pm = context.getPackageManager();
      PackageInfo info = pm.getPackageInfo(HELPER, PackageManager.GET_SIGNATURES);
      PermissionInfo permission = pm.getPermissionInfo(PERMISSION, 0);
      if (!HELPER.equals(permission.packageName)
          || (permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_SIGNATURE)
        throw new SecurityException("Unexpected helper permission owner");
      boolean trusted = false;
      for (Signature signature : info.signatures) {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray());
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        if (PickerTrust.CERT_SHA256.equals(hex.toString())) trusted = true;
      }
      if (!trusted) throw new SecurityException("Helper signing certificate does not match");
      if (Build.VERSION.SDK_INT >= 33)
        context.registerReceiver(receiver, new IntentFilter(ACTION), PERMISSION, main, Context.RECEIVER_EXPORTED);
      else context.registerReceiver(receiver, new IntentFilter(ACTION), PERMISSION, main);
      registered = true;
    } catch (PackageManager.NameNotFoundException e) {
      listener.status("Picker helper not installed; Show picker remains available", false);
    } catch (Exception e) {
      listener.status("Picker helper: " + e.getMessage(), true);
    }
  }
  public boolean active() { return root != null; }
  public boolean dashboardActive() { return active() && dashboard; }
  public void toggle() { if (active()) close(); else show(); }
  public void show() {
    if (active()) return;
    if (!android.provider.Settings.canDrawOverlays(context)) {
      listener.status("Grant Display over other apps before opening the picker", true); return;
    }
    listener.opening();
    dashboard = false;
    root = new FrameLayout(context) {
      @Override public boolean dispatchKeyEvent(KeyEvent event) { return key(event); }
    };
    root.setFocusable(true); root.setFocusableInTouchMode(true);
    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT);
    lp.gravity = Gravity.CENTER;
    lp.setTitle("Overlay Quick Controls");
    try {
      render(); windows.addView(root, lp); root.requestFocus();
      resetIdle(); listener.status("Picker open: " + tiles.size() + " tiles", false);
    } catch (Exception e) {
      close(); listener.status("Picker window: " + e.getMessage(), true);
    }
  }
  private void resetIdle() {
    main.removeCallbacks(idle);
    if (active()) main.postDelayed(idle, dashboard ? 300000 : 60000);
  }
  private boolean key(KeyEvent e) {
    int key = e.getKeyCode();
    // Consume both halves of every D-pad/select/back press so dismissal never leaks a key-up.
    if (key == KeyEvent.KEYCODE_BACK) {
      if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
      return true;
    }
    if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
      if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled() && !dashboard) activate(selected);
      return true;
    }
    int delta = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
    if (delta != 0) {
      if (e.getAction() == KeyEvent.ACTION_DOWN && !dashboard) {
        selected = PickerModel.move(selected, delta, tiles.size()); updateSelection(true); resetIdle();
      }
      return true;
    }
    if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
      if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0&&!dashboard&&!tiles.isEmpty()&&"Heating".equals(tiles.get(selected).kind)) {
        PickerModel.Tile tile=tiles.get(selected);List<Integer> options=Arrays.asList(30,60,120,180,0);
        int current=options.indexOf(heatingMinutes(tile));
        heatingOptions.put(tile.sourceIndex,heatingOptions.containsKey(tile.sourceIndex)?options.get((current+(key==KeyEvent.KEYCODE_DPAD_UP?1:4))%5):key==KeyEvent.KEYCODE_DPAD_UP?tile.minutes:0);
        showFeedback("OK applies "+(heatingMinutes(tile)==0?"Cancel boost":heatingMinutes(tile)+" minutes")+" to "+tile.entities.size()+" room(s)",false);
        paintState(tile,false);resetIdle();
      }
      if(e.getAction()==KeyEvent.ACTION_DOWN && !dashboard && !tiles.isEmpty() && "Light".equals(tiles.get(selected).kind)) {
        if(e.getRepeatCount()==0 || e.getRepeatCount()%3==0) adjustBrightness(tiles.get(selected),key==KeyEvent.KEYCODE_DPAD_UP?1:-1);
        resetIdle();
      }
      return true;
    }
    // No key injection or global key hook. Media and volume behaviour is tested separately.
    return false;
  }
  private void activate(int index) {
    if (index < 0 || index >= tiles.size()) return;
    selected = index;
    PickerModel.Tile original=tiles.get(index);
    if("Heating".equals(original.kind)&&!heatingOptions.containsKey(original.sourceIndex)){
      heatingOptions.put(original.sourceIndex,original.minutes);paintState(original,false);
      showFeedback("↑↓ choose duration · OK starts boost",false);resetIdle();return;
    }
    PickerModel.Tile tile = effective(original);
    if ("Dashboard".equals(tile.kind)||"Where is".equals(tile.kind)) {
      dashboard=true;render();resetIdle();
      if("Where is".equals(tile.kind))listener.openPerson(tile);else listener.openDashboard(tile.path);
    } else {updateSelection(false);resetIdle();runControl(tile,0);}
  }
  private int heatingMinutes(PickerModel.Tile tile){return heatingOptions.containsKey(tile.sourceIndex)?heatingOptions.get(tile.sourceIndex):"Cancel boost".equals(tile.action)?0:tile.minutes;}
  private PickerModel.Tile effective(PickerModel.Tile tile){return "Heating".equals(tile.kind)?tile.heatingOption(heatingMinutes(tile)):tile;}
  private void adjustBrightness(PickerModel.Tile tile,int direction){
    PickerState current=states.get(tile.sourceIndex);
    if(current==null||current.on==null){showFeedback("Reading light state…",false);readSelected();return;}
    if(!current.dimmable){showFeedback("This light does not support dimming",true);return;}
    if(current.brightness<0&&Boolean.TRUE.equals(current.on)){showFeedback("Brightness unavailable",true);return;}
    if(busy&&pendingDim==null){showFeedback("Finishing previous command…",false);return;}
    if(pendingDim!=null&&pendingDim.sourceIndex!=tile.sourceIndex){showFeedback("Finishing previous light…",false);return;}
    PickerState next=current.brightness((Boolean.TRUE.equals(current.on)?current.brightness:0)+direction*10);
    states.put(tile.sourceIndex,next);stateRevision++;paintState(tile,true);
    pendingDim=tile;pendingPercent=next.brightness;showFeedback(tile.label+": "+next.brightness+"% · pending",false);
    main.removeCallbacks(sendDim);main.postDelayed(sendDim,150);
  }
  private void flushDim(){
    if(pendingDim==null||busy||root==null)return;
    final PickerModel.Tile tile=pendingDim;final int target=pendingPercent,epoch=viewEpoch,revision=stateRevision;
    busy=true;
    listener.dimControl(tile,target,(message,error)->{
      busy=false;
      if(root==null||epoch!=viewEpoch){if(pendingDim!=null)flushDim();return;}
      if(error){pendingDim=null;states.remove(tile.sourceIndex);stateRevision++;paintState(tile,false);showFeedback(tile.label+": "+message,true);}
      else if(revision!=stateRevision&&pendingDim!=null){flushDim();return;}
      else {pendingDim=null;paintState(tile,false);showFeedback(tile.label+": "+message,false);}
      listener.status(message,error);main.removeCallbacks(refresh);main.postDelayed(refresh,error?0:1000);
    });
  }
  private void runControl(PickerModel.Tile tile,int direction) {
      if (busy||pendingDim!=null) { showFeedback("Waiting for Home Assistant…",false); return; }
      busy = true;
      final int epoch=viewEpoch;
      final PickerState previous=states.get(tile.sourceIndex);
      if(previous!=null&&previous.on!=null){
        boolean on="Heating".equals(tile.kind)?("Boost".equals(tile.action)||Boolean.TRUE.equals(previous.on)):"On".equals(tile.action)||("Toggle".equals(tile.action)&&!previous.on);
        states.put(tile.sourceIndex,"Heating".equals(tile.kind)?previous.boost("Boost".equals(tile.action),tile.entities.size()):previous.power(on));stateRevision++;paintState(tile,true);
      }
      showFeedback("Sending " + tile.label + "…",false);
      PickerControls.Result callback=(message,error)->{
        busy=false;
        if(root==null || epoch!=viewEpoch) return;
        if(error){if(previous==null)states.remove(tile.sourceIndex);else states.put(tile.sourceIndex,previous);stateRevision++;}
        if("Heating".equals(tile.kind))heatingOptions.remove(tile.sourceIndex);
        paintState(tile,false);
        showFeedback(tile.label+": "+message,error);listener.status(message,error);
        main.removeCallbacks(refresh);main.postDelayed(refresh,700);
      };
      if(direction==0)listener.control(tile,callback);else listener.dimControl(tile,direction,callback);
  }
  public void dashboardFailed(String reason) {
    if (!dashboardActive()) return;
    dashboard = false; listener.closeDashboard(); render(); resetIdle();
    listener.status(reason, true);
  }
  public void back() {
    if (!active()) return;
    if (dashboard) {
      dashboard = false; listener.closeDashboard(); render(); root.requestFocus(); resetIdle();
    } else close();
  }
  public void close() {
    main.removeCallbacks(idle);
    main.removeCallbacks(refresh);main.removeCallbacks(sendDim);pendingDim=null;heatingOptions.clear();viewEpoch++; reading=false;
    if (root == null) return;
    FrameLayout old = root; root = null; scroll = null; tileRow = null; footer = null; feedback=null;
    boolean hadDashboard = dashboard; dashboard = false;
    try { windows.removeViewImmediate(old); } catch (RuntimeException ignored) {}
    if (hadDashboard) listener.closeDashboard();
    listener.closed();
  }
  public void destroy() {
    close();
    if (registered) context.unregisterReceiver(receiver);
    if (systemRegistered) context.unregisterReceiver(system);
    registered = systemRegistered = false;
  }
  private int dp(float n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }
  private GradientDrawable background(int color, int border) {
    GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(16));
    if (border != 0) d.setStroke(dp(3), border);
    return d;
  }
  private TextView text(String value, float size, int color) {
    TextView t = new TextView(context); t.setText(value); t.setTextSize(size); t.setTextColor(color);
    t.setGravity(Gravity.CENTER); return t;
  }
  private void render() {
    if (root == null) return;
    root.removeAllViews();
    scroll = null; tileRow = null; footer = null; feedback=null;
    if (dashboard) {
      TextView back = text("Back  ·  " + title, 15, Color.WHITE);
      back.setPadding(dp(18), dp(8), dp(18), dp(8)); back.setBackground(background(0xF0222C36, 0));
      back.setOnClickListener(v -> back());
      FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      lp.bottomMargin = dp(20); root.addView(back, lp); return;
    }
    LinearLayout panel = new LinearLayout(context); panel.setOrientation(LinearLayout.VERTICAL);
    panel.setPadding(dp(24), dp(16), dp(24), dp(16)); panel.setBackground(background(0xE62B4050, 0));
    int width = (int) (context.getResources().getDisplayMetrics().widthPixels * .88);
    FrameLayout.LayoutParams outer = new FrameLayout.LayoutParams(width, -2, Gravity.CENTER);
    root.addView(panel, outer);
    TextView heading = text(title, 25, Color.WHITE); heading.setPadding(0,0,0,dp(12)); panel.addView(heading);
    if (tiles.isEmpty()) panel.addView(text("Add tiles in KS → Plugins → Echo Mic and Fire TV Overlays → Quick controls", 18, Color.WHITE));
    scroll = new HorizontalScrollView(context);
    scroll.setHorizontalScrollBarEnabled(false); scroll.setSmoothScrollingEnabled(true);
    scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    scroll.setFocusable(false); scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    tileRow = new LinearLayout(context); scroll.addView(tileRow);
    panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
    int cellWidth = (int) ((width - dp(48)) / (tiles.size() > 4 ? 4.25 : 4.0));
    for (int n = 0; n < tiles.size(); n++) {
        final int index = n;
        LinearLayout tile = new LinearLayout(context); tile.setOrientation(LinearLayout.VERTICAL); tile.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(cellWidth-dp(8), dp(152)); cell.setMargins(dp(4),dp(4),dp(4),dp(4));
        tileRow.addView(tile, cell);
        PickerModel.Tile item = tiles.get(index);
        tile.setBackground(background(index == selected ? 0xFF215971 : 0xFF263440, index == selected ? 0xFF88DDFF : 0));
        tile.setPadding(dp(10),dp(10),dp(10),dp(10));
        tile.setContentDescription(item.label + ", " + item.kind + " " + (index + 1) + " of " + tiles.size());
        Drawable image = null;
        try { image = theme.icon(item.icon, "onSurface"); } catch (LinkageError | RuntimeException ignored) {}
        if (image != null) { image.setTint(Color.WHITE); ImageView icon = new ImageView(context);icon.setTag("icon"); icon.setImageDrawable(image); tile.addView(icon,new LinearLayout.LayoutParams(dp(42),dp(42))); }
        TextView label = text(item.label, 17, Color.WHITE); label.setMaxLines(3); label.setEllipsize(android.text.TextUtils.TruncateAt.END); label.setPadding(0,dp(8),0,0); tile.addView(label);
        if (!"Dashboard".equals(item.kind)) {
          String detail="Light".equals(item.kind)||"Device".equals(item.kind)?item.action:"Heating".equals(item.kind)?"Reading boost…":"Where is".equals(item.kind)?"Open map":"Run action";
          TextView state=text(detail,12,0xFFD1DEE8);state.setTag("state");tile.addView(state);
        }
        tile.setOnClickListener(v -> activate(index));
    }
    footer = text("", 14, 0xFFD1DEE8);
    footer.setPadding(0,dp(12),0,0); panel.addView(footer);
    feedback=text("",14,0xFFD1DEE8);panel.addView(feedback);
    updateSelection(false);
    for(PickerModel.Tile tile:tiles)paintState(tile,false);
    root.post(() -> updateSelection(false));
    root.requestFocus();
    main.removeCallbacks(refresh);main.postDelayed(refresh,200);
  }
  private void showFeedback(String message,boolean error) {
    if(feedback==null)return;feedback.setText(message);feedback.setTextColor(error?0xFFFFB7AA:0xFFD1DEE8);
  }
  private void readSelected() {
    if(root==null||dashboard)return;
    main.removeCallbacks(refresh);main.postDelayed(refresh,1500);
    if(reading||busy||pendingDim!=null||tiles.isEmpty())return;
    int candidate=selected;
    if(states.containsKey(tiles.get(selected).sourceIndex)||!Arrays.asList("Light","Device","Heating").contains(tiles.get(selected).kind)){
      candidate=-1;for(int n=0;n<tiles.size();n++){int i=(readCursor++)%tiles.size();if(Arrays.asList("Light","Device","Heating").contains(tiles.get(i).kind)){candidate=i;break;}}
    }
    if(candidate<0)return;
    final PickerModel.Tile tile=effective(tiles.get(candidate));final int epoch=viewEpoch,revision=stateRevision;
    reading=true;
    listener.readControl(tile,new PickerControls.Result(){
      public void state(PickerState value){if(epoch==viewEpoch&&revision==stateRevision&&!busy&&pendingDim==null)states.put(tile.sourceIndex,value);}
      public void done(String message,boolean error){
        if(epoch!=viewEpoch)return;reading=false;
        if(revision==stateRevision&&!busy&&pendingDim==null)paintState(tile,false);
      }
    });
  }
  private void paintState(PickerModel.Tile tile,boolean pending){
    if(tileRow==null)return;int index=tiles.indexOf(tile);if(index<0){for(int i=0;i<tiles.size();i++)if(tiles.get(i).sourceIndex==tile.sourceIndex){index=i;break;}}if(index<0)return;
    View cell=tileRow.getChildAt(index);PickerState state=states.get(tile.sourceIndex);
    if(!Arrays.asList("Light","Device","Heating").contains(tile.kind))return;
    TextView label=cell.findViewWithTag("state");
    if(label!=null){String text=state==null?"Reading…":("Heating".equals(tile.kind)&&heatingOptions.containsKey(tile.sourceIndex)?(heatingMinutes(tile)==0?"Cancel boost · OK":heatingMinutes(tile)+" min · OK to boost"):state.text(tile))+(pending?" …":"");if(!text.contentEquals(label.getText()))label.setText(text);int tint=state!=null&&state.on!=null?0xFFD1DEE8:0xFFFFD28A;if(label.getCurrentTextColor()!=tint)label.setTextColor(tint);}
    ImageView icon=cell.findViewWithTag("icon");if(icon==null)return;
    int color=Color.WHITE;String name=tile.icon;
    if(state!=null&&state.on!=null){
      if("Light".equals(tile.kind))name=state.on?"mdi:lightbulb":"mdi:lightbulb-outline";
      else color=state.on?0xFFFF6B6B:0xFF65DB88;
    }else color=0xFF9AA9B5;
    String appearance=name+":"+color;if(appearance.contentEquals(icon.getContentDescription()==null?"":icon.getContentDescription()))return;
    try{Drawable d=theme.icon(name,"onSurface");if(d!=null){d=d.mutate();d.setTint(color);icon.setImageDrawable(d);icon.setContentDescription(appearance);}}catch(LinkageError|RuntimeException ignored){}
  }
  private void updateSelection(boolean animate) {
    if (tileRow == null || scroll == null || footer == null) return;
    String kind=tiles.isEmpty()?"":tiles.get(selected).kind;
    footer.setText(tiles.isEmpty() ? "Back to return to TV" : "◀ ▶  Choose     "+("Heating".equals(kind)?"↑↓ Duration     ":"Light".equals(kind)?"↑↓ Brightness     ":"")+"OK  "+(Arrays.asList("Dashboard","Where is").contains(kind)?"Open":"Run")+"     Back  TV     ·     " + (selected + 1) + " / " + tiles.size());
    for (int i=0;i<tileRow.getChildCount();i++) {
      View tile = tileRow.getChildAt(i);
      tile.setSelected(i == selected);
      tile.setBackground(background(i == selected ? 0xFF215971 : 0xFF263440, i == selected ? 0xFF88DDFF : 0));
    }
    if (tiles.isEmpty()) return;
    View tile = tileRow.getChildAt(selected);
    int left = tile.getLeft() - dp(4), right = tile.getRight() + dp(4);
    int target = scroll.getScrollX();
    if (left < target) target = left;
    else if (right > target + scroll.getWidth()) target = right - scroll.getWidth();
    if (animate) scroll.smoothScrollTo(Math.max(0,target),0);
    else scroll.scrollTo(Math.max(0,target),0);
  }
}
