// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import me.jxl.kiosk.plugins.*;
import org.json.*;

/** Local, credential-free visual companion. All HA access uses KS's authenticated host. */
public class EchoMicFireTvOverlays implements KioskPlugin {
  private PluginHost host;
  private QuickPicker picker;
  private PickerControls pickerControls;
  private PickerTransfer pickerTransfer;
  private OverlayServer overlayServer;
  private OverlayInitialization overlayInitialization;
  private String overlaySession="";
  private Boolean overlayNeedsInitialization;
  private PickerSettingsTransfer pickerSettingsTransfer;
  private DiagnosticUpdates diagnosticUpdates;
  private CoalescedTask discoveryTask;
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile Map<String, Object> settings = new HashMap<>();
  private volatile boolean running, active = true, preview;
  private volatile long generation = 0, navigationGeneration = 0;
  private TextView clock, speech;
  private String lastCommand = "", requestId = "", html = "", dashboardReadyJs = "";
  private boolean dashboardOwnsSpeech = false;
  private android.os.PowerManager.WakeLock displayWakeLock;
  private long wakeLockRefreshed = 0;
  private final Runnable tick =
      new Runnable() {
        public void run() {
          updateClock();
          if (running) main.postDelayed(this, 1000);
        }
      };
  private Runnable dismiss, navigationReturn;

  private static Map<String, Object> m(Object... pairs) {
    Map<String, Object> r = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) r.put((String) pairs[i], pairs[i + 1]);
    return r;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object o) {
    return o instanceof Map ? (Map<String, Object>) o : new HashMap<>();
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o);
  }

  private String setting(String k) {
    return str(settings.get(k));
  }

  private boolean flag(String k) {
    return !Boolean.FALSE.equals(settings.get(k));
  }

  private boolean isTv() {
    return "FireTV".equals(setting("deviceType"));
  }

  private boolean assistOwnsAudio() {
    return Routing.assistOwnsAudio(setting("deviceType"), Boolean.TRUE.equals(settings.get("fireTvAssistAudio")));
  }

  public void start(PluginHost h, Map<String, Object> initial) throws Exception {
    host = h;
    pickerControls = new PickerControls(host, main);
    pickerSettingsTransfer = new PickerSettingsTransfer(host,main,pickerControls,()->settings,patch->{
      Map<String,Object> next=new HashMap<>(settings);next.putAll(patch);applySettings(next);
    });
    nativeMusic = new NativeMusicView(host, main, new NativeMusicView.Listener() {
      public void dismissed() { musicVisual.suppress(); scheduleMusicDashboard(); }
      public void status(String value, boolean error) {
        if (running) { diagnosticUpdates.put("media_status", "Music display status", value); if(error) host.status(value, true); }
      }
    });
    running = true;
    overlaySession=UUID.randomUUID().toString();
    overlayInitialization=new OverlayInitialization(android.os.SystemClock.uptimeMillis());
    diagnosticUpdates =
        new DiagnosticUpdates(
            (task, delay) -> main.postDelayed(task, delay),
            (key, name, value) -> {
              if (running) {
                if (name == null) host.removeTextSensor(key);
                else host.publishTextSensor(key, name, value);
              }
            });
    discoveryTask =
        new CoalescedTask(
            android.os.SystemClock::uptimeMillis,
            (task, delay) -> main.postDelayed(task, delay),
            this::performDiscovery,
            200,
            2000);
    try (InputStream in = host.openAsset("popup.html")) {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
      html = b.toString("UTF-8");
    }
    for (String asset : Arrays.asList("overlay-settings.js", "presentation.js", "dashboard-ready.js")) {
      try (InputStream in = host.openAsset(asset)) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
        dashboardReadyJs += b.toString("UTF-8") + "\n";
      }
    }
    settings = new HashMap<>(initial);
    main.post(
        () -> {
          initializeAndroid();
          applySettings(initial);
          tick.run();
          monitor.run();
        });
    host.haSubscribe(
        "visuals",
        m("type", "subscribe_events", "event_type", "ks_visual_popup"),
        (ok, data, error) -> {
          if (!ok && running) host.status("Visual events: " + error, true);
        });
    host.subscribe("voice.text");
    host.subscribe("browser.state");
    host.subscribe("screensaver.state");
    host.subscribe("sendspin.player");
    host.haSubscribe(
        "registry",
        m("type", "subscribe_events", "event_type", "entity_registry_updated"),
        (ok, data, error) -> {});
  }

  public void configure(Map<String, Object> values) {
    Map<String, Object> copy = new HashMap<>(values);
    main.post(() -> applySettings(copy));
  }

  private void applySettings(Map<String, Object> values) {
    if (!running) return;
    values = new HashMap<>(values);
    boolean changedMedia = !Objects.equals(settings.get("musicDisplay"), values.get("musicDisplay"));
    if (changedMedia) {
      if (popupOpen && backgroundPopup) hidePopup();
      if (nativeMusic != null) nativeMusic.hide();
      musicVisual.resume();
    }
    boolean nextOwned =
        Routing.assistOwnsAudio(
            str(values.get("deviceType")), Boolean.TRUE.equals(values.get("fireTvAssistAudio")));
    boolean changedOwner = nextOwned != assistOwnsAudio();
    if (changedOwner) {
      audioOwnerEpoch++;
      stopReplyPlayer();
      restoreMusic();
      // Relinquish ownership without writing the native player's volume.
    }
    boolean changedType = !Objects.equals(settings.get("deviceType"), values.get("deviceType"));
    boolean changedMic = !Objects.equals(settings.get("satellite"), values.get("satellite"));
    if (changedMic) {
      discoveredAssistTvEntity = "";
      discoveredAssistEvidenceEntity = "";
      discoveredAssistRouteEntities.clear();
    }
    if (changedType || changedMic || !Boolean.TRUE.equals(values.get("externalAssistEnabled"))) {
      stopReplyPlayer();
      restoreMusic();
      voiceEpoch++;
      voiceWatching = false;
    }
    if (changedType) {
      nativeMusic.hide();
      for (String key : Arrays.asList("clock", "speech", "popup")) {
        host.hideOverlay(key);
        removeSurface(key);
      }
      pending.clear();
    }
    settings = new HashMap<>(values);
    configureOverlayCapture();
    publishOverlayInitialization();
    if(pickerSettingsTransfer!=null)pickerSettingsTransfer.settingsChanged();
    if(isTv()&&Boolean.TRUE.equals(settings.get("pickerTransferEnabled"))&&pickerTransfer==null){
      try{pickerTransfer=new PickerTransfer(host,pickerControls,main);}catch(IOException e){host.status("Picker import/export unavailable: "+e.getMessage(),true);}
    }else if((!isTv()||!Boolean.TRUE.equals(settings.get("pickerTransferEnabled")))&&pickerTransfer!=null){pickerTransfer.close();pickerTransfer=null;}
    if (picker != null) {
      if (!isTv()) { picker.destroy(); picker = null; }
      else picker.configure(settings);
    }
    if (Boolean.FALSE.equals(settings.get("speechTextEnabled"))) {
      speechEpoch++;
      hideSurface("speech");
    }
    updateKeepAwake();
    diagnosticUpdates.remove("shizuku");
    if (!isTv()) {
      diagnosticUpdates.remove("tv_power");
      diagnosticUpdates.remove("reply_route");
    }
    configureExternalVoice();
    configureMusicDashboard();
    configureAssistTvState();
    configureAssistEvidence();
    configureAssistRouteReadings();
    configureIndicators();
    discoverRouting();
    host.publishSwitch("clock", "Clock overlay", flag("clockEnabled"));
    showClock();
    if (isTv()) {
      host.publishSelect("music_display", "Music display", new String[]{"Custom dashboard", "Native KS", "Off"}, mediaMode());
      diagnosticUpdates.put("music_display", "Music display", mediaMode());
    }
    publishAudioOwner();
    if (changedType) initializeAndroid();
  }

  public void execute(String command, Map<String, Object> args) {
    main.post(
        () -> {
          if (!running) return;
          if ("checkStatus".equals(command)) {
            discoverRouting();
            host.status(
                "Microphone: "
                    + voiceSatellite
                    + "; assistant: "
                    + assistantEntity
                    + "; overlays ready: "
                    + (appContext != null)
                    + "; windows: "
                    + surfaces.size()
                    + "; matched runs: "
                    + matchedRuns
                    + "; "
                    + speechStatus + "; state=" + voiceState + "; watching=" + voiceWatching
                    + "; completed=" + voiceTurn.completed() + "; pending=" + replyPending
                    + "; player=" + (replyPlayer != null),
                false);
          }
          if ("showMusic".equals(command)) {
            musicVisual.resume();
            scheduleMusicDashboard();
          }
          if ("select.music_display".equals(command)) {
            String option = str(args.get("option"));
            if (Arrays.asList("Custom dashboard", "Native KS", "Off").contains(option)) {
              Map<String,Object> next = new HashMap<>(settings);
              next.put("musicDisplay", option);
              host.updateSettings(m("musicDisplay", option));
              applySettings(next);
            }
          }
          if ("showPicker".equals(command) || "togglePicker".equals(command)) {
            if (picker == null) host.status("Open KS once to initialize the Fire TV picker", true);
            else if ("togglePicker".equals(command)) picker.toggle();
            else picker.show();
          }
          if ("dismiss".equals(command)) {
            if (picker != null) picker.close();
            nativeMusic.hide();
            musicVisual.suppress();
            hidePopup();
            hideSurface("speech");
            speechEpoch++;
          }
          if ("inspectDashboard".equals(command) && dashboard != null) {
            dashboard.evaluateJavascript(
                "JSON.stringify((()=>{const all=r=>[...r.querySelectorAll('*')].flatMap(e=>[e,...(e.shadowRoot?all(e.shadowRoot):[])]);const n=all(document);const dims=e=>({tag:e.localName,w:Math.round(e.getBoundingClientRect().width),h:Math.round(e.getBoundingClientRect().height)});return {readiness:window.ksDashboardDiagnostic,viewport:{w:innerWidth,h:innerHeight,scroll:document.documentElement.scrollHeight},cards:n.filter(e=>/ks-dashboard-shell|home-camera-card|hui-view|hui-error-card/.test(e.localName)).map(e=>({...dims(e),error:e._error||e.error||'',text:e.localName==='hui-error-card'?e.shadowRoot?.textContent.slice(-400):''})),frames:n.filter(e=>e.localName==='iframe').map(e=>{try{const v=e.contentDocument?.querySelector('video');return {...dims(e),url:new URL(e.src).pathname,video:v?{w:v.videoWidth,h:v.videoHeight,time:v.currentTime,ready:v.readyState,paused:v.paused,error:v.error?.message,frames:v.getVideoPlaybackQuality?.().totalVideoFrames,played:v.played.length}:null}}catch{return dims(e)}})}})())",
                value -> { if (running) host.status("Dashboard diagnostic: " + (value.length() > 400 ? value.substring(0, 400) : value), false); });
          }
          if ("previewClock".equals(command)) {
            preview = true;
            updateClock();
            main.postDelayed(
                () -> {
                  preview = false;
                  updateClock();
                },
                5000);
          }
          if ("previewResponse".equals(command)) {
            showSpeech(
                "",
                "This is a preview of a wrapped Assist reply. The selected microphone supplies the"
                    + " question; Home Assistant supplies the answer.");
            expireSpeech();
          }
          if ("initialize".equals(command)) initializeAndroid();
          if ("switch.clock".equals(command)) {
            settings.put("clockEnabled", Boolean.TRUE.equals(args.get("on")));
            host.updateSettings(m("clockEnabled", settings.get("clockEnabled")));
            host.publishSwitch("clock", "Clock overlay", flag("clockEnabled"));
            showClock();
          }
        });
  }

  public void onEvent(String event, Map<String, Object> payload) {
    Map<String, Object> p = new HashMap<>(payload);
    main.post(
        () -> {
          if (!running) return;
          if (pickerControls.event(event,p)) return;
          if(event.equals("settings.button")&&"captureOverlay".equals(p.get("id"))){
            String run=str(p.get("run"));host.setupResult(run,"running","Capturing current native overlay");
            if(!isTv()||overlayServer==null){host.setupResult(run,"error","Overlay capture is available only in FireTV mode");return;}
            overlayServer.captureForSettings(result->main.post(()->{if(running&&isTv()){diagnosticUpdates.put("overlay_capture","Last overlay capture",result);host.setupResult(run,result.startsWith("Complete:")?"success":"error",result);}}));return;
          }
          if(event.equals("settings.page")&&Boolean.TRUE.equals(p.get("open"))&&isTv()) {
            host.executeCommand("getDeviceInfo",m(),(ok,result,error)->main.post(()->{
              if(!running||!isTv()||!ok)return;
              String ip=str(map(result).get("ip"));
              diagnosticUpdates.put("overlay_viewer","Overlay viewer","http://"+(ip.isEmpty()?"<device-ip>":ip)+":2327/overlay");
            }));
          }
          if(pickerSettingsTransfer!=null&&pickerSettingsTransfer.event(event,p))return;
          if (event.equals("settings.choices") && str(p.get("key")).startsWith("pickerTiles.")) {
            pickerControls.refresh(str(p.get("run"))); return;
          }
          if (event.equals("settings.page") && Boolean.TRUE.equals(p.get("open")) && isTv()) pickerControls.refresh("");
          if (event.equals("ks.screensaver.state")) {
            nativeMusic.screensaver(Boolean.TRUE.equals(p.get("active")));
            return;
          }
          if (event.equals("ks.sendspin.player")) { scheduleMusicDashboard(); return; }
          if (event.equals("switch.clock") || event.equals("select.music_display")) {
            execute(event, p);
            return;
          }
          if (event.equals("ks.ha.subscription.routing")) {
            acceptRouting(p);
            return;
          }
          if (event.equals("ks.browser.state") || event.equals("ks.ha.subscription.registry")) {
            discoverRouting();
            return;
          }
          for (Map.Entry<String, String> reading : assistRouteEntities.entrySet()) {
            if (event.equals("ks.ha.entity." + reading.getValue())) {
              assistRouteStates.put(
                  reading.getKey(),
                  cleanEvidence(
                      "available".equals(p.get("status")) ? str(p.get("state")) : "Unknown"));
              publishAudioOwner();
            }
          }
          if (!assistEvidenceEntity.isEmpty()
              && event.equals("ks.ha.entity." + assistEvidenceEntity)) {
            assistEvidence =
                cleanEvidence(
                    "available".equals(p.get("status")) ? str(p.get("state")) : "Unknown");
            publishAudioOwner();
          }
          if (!assistTvEntity.isEmpty() && event.equals("ks.ha.entity." + assistTvEntity)) {
            assistTvState =
                Routing.assistTvState(
                    "available".equals(p.get("status")) ? str(p.get("state")) : "Unknown");
            publishAudioOwner();
          }
          if (!musicEntity.isEmpty() && event.equals("ks.ha.entity." + musicEntity))
            acceptMusicState("available".equals(p.get("status")) ? str(p.get("state")) : "unknown");
          if (!nativeInteractionEntity.isEmpty()
              && event.equals("ks.ha.entity." + nativeInteractionEntity))
            nativeInteractionState("available".equals(p.get("status")) ? str(p.get("state")) : "unavailable");
          if (event.equals("ks.ha.entity." + voiceSatellite))
            externalState(
                "available".equals(p.get("status")) ? str(p.get("state")) : "unavailable");
          for (Map<String, Object> row : indicatorRows)
            if (event.equals("ks.ha.entity." + str(row.get("entity")))) {
              indicatorStates.put(
                  str(row.get("entity")),
                  "available".equals(p.get("status")) ? str(p.get("state")) : "unavailable");
              updateClock();
            }
          if (event.equals("ks.ha.subscription.visuals") && "event".equals(p.get("type"))) {
            Map<String, Object> data = map(map(p.get("event")).get("data"));
            String target = str(data.get("target"));
            if (!target.isEmpty()
                && (target.equals(microphoneDevice)
                    || target.equals(voiceSatellite)
                    || target.equals(displayDevice)
                    || target.equals(setting("displayEntity")))) {
              String ticket = str(data.get("request_id"));
              if (ticket.isEmpty() || ticket.equals(requestId)) {
                if ("dashboard".equals(data.get("kind"))) {
                  dashboardOwnsSpeech = Boolean.FALSE.equals(data.get("show_speech"));
                  if (dashboardOwnsSpeech) {
                    hideSurface("speech");
                    speechEpoch++;
                  }
                }
                showPopup(data);
              }
            }
          }
          if (event.equals("ks.voice.text")
              && !flag("externalAssistEnabled")
              && !Boolean.TRUE.equals(p.get("announcement"))) {
            String command = str(p.get("command")).trim(), answer = str(p.get("answer")).trim();
            if (!command.isEmpty() && !command.equals(lastCommand)) {
              lastCommand = command;
              dashboardOwnsSpeech = false;
              requestId = UUID.randomUUID().toString();
              voiceCommand = "";
              voiceAnswer = "";
              externalCommand(command);
            }
            if (!answer.isEmpty()) externalAnswer(answer);
          }
        });
  }

  private final List<Map<String, Object>> indicatorRows = new ArrayList<>();
  private final Map<String, String> indicatorStates = new HashMap<>();
  private final List<ImageView> indicatorViews = new ArrayList<>();

  private void configureIndicators() {
    for (Map<String, Object> row : indicatorRows)
      host.unsubscribe("ha.entity." + str(row.get("entity")));
    indicatorRows.clear();
    indicatorStates.clear();
    Object raw = settings.get("activityIndicators");
    if (raw instanceof List)
      for (Object item : (List<?>) raw) {
        Map<String, Object> row = map(item);
        String id = str(row.get("entity"));
        if (indicatorRows.size() < 3
            && id.matches("(binary_sensor|input_boolean|switch|sensor)\\.[a-z0-9_]+")) {
          indicatorRows.add(row);
          host.subscribe("ha.entity." + id);
          host.executeCommand(
              "getHaEntityState",
              m("entityId", id),
              (ok, result, error) ->
                  main.post(
                      () -> {
                        if (running) {
                          indicatorStates.put(
                              id, ok ? str(map(result).get("state")) : "unavailable");
                          updateClock();
                        }
                      }));
        }
      }
  }

  private void showClock() {
    final float scale = Routing.clockScale(setting("clockSize"));
    if (!running) return;
    if (!flag("clockEnabled")) {
      hideSurface("clock");
      return;
    }
    showSurface(
        "clock",
        OverlaySpec.at(OverlaySpec.TOP_RIGHT)
            .inset(12)
            .closeOnBack(false)
            .onTop(true)
            .touchable(false),
        new OverlayFactory() {
          private TextView ownedClock;

          public View create(Context context, KsTheme theme) {
            LinearLayout box = new LinearLayout(context);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setPadding(
                theme.px(6 * scale), theme.px(2 * scale), theme.px(6 * scale), theme.px(2 * scale));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF101E30);
            bg.setCornerRadius(theme.px(12 * scale));
            box.setBackground(bg);
            indicatorViews.clear();
            for (Map<String, Object> row : indicatorRows) {
              ImageView icon = new ImageView(context);
              Drawable d = theme.icon(str(row.get("icon")), "primary");
              if (d != null) icon.setImageDrawable(d.mutate());
              icon.setContentDescription(str(row.get("entity")));
              LinearLayout.LayoutParams lp =
                  new LinearLayout.LayoutParams(theme.px(22 * scale), theme.px(22 * scale));
              lp.rightMargin = theme.px(4 * scale);
              box.addView(icon, lp);
              indicatorViews.add(icon);
            }
            clock = new TextView(context);
            ownedClock = clock;
            clock.setTextColor(Color.WHITE);
            clock.setTextSize(24 * scale);
            clock.setIncludeFontPadding(false);
            box.addView(clock);
            updateClock();
            return box;
          }

          public void onDestroy(View v) {
            if (clock == ownedClock) {
              clock = null;
              indicatorViews.clear();
            }
          }
        });
  }

  private void updateClock() {
    if (clock == null) return;
    clock.setText(
        new java.text.SimpleDateFormat(flag("clock24h") ? "HH:mm" : "h:mm a", Locale.getDefault())
            .format(new Date()));
    for (int i = 0; i < Math.min(indicatorViews.size(), indicatorRows.size()); i++) {
      Map<String, Object> row = indicatorRows.get(i);
      String state = indicatorStates.get(str(row.get("entity")));
      boolean known = state != null && !Arrays.asList("unknown", "unavailable", "").contains(state);
      boolean on =
          preview
              || "on".equals(state)
              || "true".equals(state)
              || "running".equals(state)
              || numericPositive(state);
      int color = 0xFF888888;
      try {
        if (known || preview) color = Color.parseColor(str(row.get(on ? "onColor" : "offColor")));
      } catch (Exception ignored) {
      }
      ImageView icon = indicatorViews.get(i);
      icon.setColorFilter(color);
      icon.setAlpha(known || preview ? 1f : .35f);
    }
  }

  private static boolean numericPositive(String state) {
    try {
      return Double.parseDouble(state) > 0;
    } catch (Exception e) {
      return false;
    }
  }

  private NativeMusicView nativeMusic;
  private String lastVisualTvState = "Unknown";
  private String mediaMode() {
    String mode = setting("musicDisplay");
    return Routing.musicDisplay(mode);
  }
  private final MediaDashboard musicVisual = new MediaDashboard();
  private String musicEntity = "";
  private boolean popupOpen, backgroundPopup;
  private String popupPath = "";
  private final Runnable reconcileMusic = () -> reconcileMusicDashboard();
  private Runnable musicStopTimer;

  private void scheduleMusicDashboard() {
    main.removeCallbacks(reconcileMusic);
    main.postDelayed(reconcileMusic, 100);
  }

  private void configureMusicDashboard() {
    String wanted = isTv() ? setting("musicEntity") : "";
    if (!wanted.matches("media_player\\.[a-z0-9_]+")) wanted = "";
    if (wanted.equals(musicEntity)) {
      scheduleMusicDashboard();
      return;
    }
    if (!musicEntity.isEmpty()) host.unsubscribe("ha.entity." + musicEntity);
    musicEntity = wanted;
    musicVisual.reset();
    acceptMusicState("unknown");
    if (wanted.isEmpty()) return;
    final String entity = wanted;
    host.subscribe("ha.entity." + entity);
    host.executeCommand(
        "getHaEntityState",
        m("entityId", entity),
        (ok, data, error) ->
            main.post(
                () -> {
                  if (running && entity.equals(musicEntity))
                    acceptMusicState(ok ? str(map(data).get("state")) : "unknown");
                }));
  }

  private void acceptMusicState(String state) {
    int seconds = 30;
    try {
      seconds = Math.max(0, Math.min(3600, Integer.parseInt(setting("musicStopSeconds"))));
    } catch (Exception ignored) {
    }
    musicVisual.media(state, android.os.SystemClock.uptimeMillis(), seconds * 1000L, flag("musicCloseImmediately"));
    if (musicStopTimer != null) main.removeCallbacks(musicStopTimer);
    long due = musicVisual.stopAt();
    if (due > 0) {
      musicStopTimer = this::scheduleMusicDashboard;
      main.postDelayed(musicStopTimer, Math.max(0, due - android.os.SystemClock.uptimeMillis()));
    }
    if (flag("musicCloseImmediately") && !"playing".equals(state)) {
      main.removeCallbacks(reconcileMusic); reconcileMusicDashboard();
    } else scheduleMusicDashboard();
  }

  private void reconcileMusicDashboard() {
    if (!running || !isTv()) return;
    if (picker != null && picker.active()) {
      boolean turnedOff = "On".equals(lastVisualTvState) && "Off".equals(assistTvState);
      lastVisualTvState = assistTvState;
      if (turnedOff) picker.close();
      else return;
    }
    String path = setting("musicDashboard"), mode = mediaMode();
    musicVisual.tv(assistTvState);
    if (!assistTvState.equals(lastVisualTvState)) {
      boolean turnedOff=Routing.dismissRequestedVisual(lastVisualTvState,assistTvState);
      lastVisualTvState = assistTvState;
      if (turnedOff) {
        hidePopup(); hideSurface("speech"); speechEpoch++;
        nativeMusic.hide();
      }
    }
    boolean lyricsShowing = popupOpen && backgroundPopup;
    boolean nativeShowing = nativeMusic.active();
    boolean temporary = popupOpen && !backgroundPopup;
    boolean enabled = !musicEntity.isEmpty() && !"Off".equals(mode);
    if (!enabled || !"Custom dashboard".equals(mode)) {
      if (lyricsShowing) { hidePopup(); lyricsShowing = false; }
    }
    if (!enabled || !"Native KS".equals(mode) || temporary) {
      if (nativeShowing) { nativeMusic.hide(); nativeShowing = false; }
    }
    if (!enabled) return;
    boolean showing = "Native KS".equals(mode) ? nativeShowing : lyricsShowing;
    // Voice text overlays the player; only a temporary visual view replaces it.
    boolean idle = !temporary;
    MediaDashboard.Action action = musicVisual.action(android.os.SystemClock.uptimeMillis(), idle, showing);
    if (action == MediaDashboard.Action.HIDE) {
      if ("Native KS".equals(mode)) nativeMusic.hide(); else hidePopup();
    }
    if (action == MediaDashboard.Action.SHOW) {
      if ("Native KS".equals(mode)) nativeMusic.show();
      else if (Routing.validPath(path)) showDashboard(m("kind", "dashboard", "path", path, "duration", 0, "background", true));
      else diagnosticUpdates.put("media_status", "Music display status", "Choose a music dashboard");
    }
  }

  private void finishPopup() {
    if (backgroundPopup) musicVisual.suppress();
    hidePopup();
    scheduleMusicDashboard();
  }

  private void hidePopup() {
    popupOpen = false;
    popupPath = "";
    generation++;
    if (dismiss != null) main.removeCallbacks(dismiss);
    if (running) hideSurface("popup");
  }

  private void showPopup(Map<String, Object> data) {
    if (picker != null) picker.close();
    String kind = str(data.get("kind"));
    // Explicit requests can arrive while CEC still says Off during wake-up.
    if ("apps".equals(kind)
        || (("navigate".equals(kind) || "dashboard".equals(kind))
            && !setting("tvDashboard").isEmpty()
            && setting("tvDashboard").equals(str(data.get("path"))))) {
      // Fire TV already owns streaming-app navigation. This route is for
      // touch displays paired with a Dot; never pull KS forward on a TV.
      if (!isTv()) openAppLauncher();
      return;
    }
    if (!Boolean.TRUE.equals(data.get("background"))) nativeMusic.hide();
    if ("navigate".equals(kind)) {
      navigate(data);
      return;
    }
    if ("dashboard".equals(kind)) {
      showDashboard(data);
      return;
    }
    if ("dismiss".equals(kind)) {
      String path = str(data.get("path"));
      if (!path.isEmpty() && !path.equals(popupPath)) return;
      if (backgroundPopup) musicVisual.suppress();
      hidePopup();
      scheduleMusicDashboard();
      return;
    }
    if (!Arrays.asList("image", "temperature").contains(kind)) return;
    String path = setting("temperature".equals(kind) ? "temperatureDashboard" : "imageDashboard");
    if (!Routing.validPath(path)) {
      host.status("Configure the " + kind + " dashboard view", true);
      return;
    }
    // Legacy event compatibility; content and history are rendered by HA cards.
    Map<String, Object> content = new HashMap<>(data);
    content.remove("target");
    Map<String, Object> request = new HashMap<>(data);
    request.put("kind", "dashboard");
    request.put("path", path);
    request.put("data", content);
    request.put("wait_ready", true);
    showDashboard(request);
  }

  private void openAppLauncher() {
    // The host owns the approved list, D-pad focus, launching and return policy.
    // Dismiss our music surface so it cannot reappear over the selected app.
    musicVisual.suppress();
    nativeMusic.hide();
    hidePopup();
    host.executeCommand("showAppLauncher", m(), (ok, result, error) ->
        host.status(ok ? "TV apps: native KS launcher" : "TV apps: " + error, !ok));
  }

  private void navigateKiosk(Map<String, Object> data) {
    final long navigationTicket = ++navigationGeneration;
    String path = str(data.get("path"));
    if (!Routing.validPath(path)) return;
    hidePopup();
    if (navigationReturn != null) main.removeCallbacks(navigationReturn);
    host.executeCommand(
        "haNavigate",
        m("path", path),
        (ok, value, error) -> {
          if (navigationTicket != navigationGeneration || !active) return;
          if (!ok || Boolean.FALSE.equals(value)) {
            host.status("Dashboard navigation failed", true);
            return;
          }
          int seconds = 30;
          try {
            seconds = Integer.parseInt(str(data.get("duration")));
          } catch (Exception ignored) {
          }
          if (seconds > 0) {
            navigationReturn =
                () -> {
                  if (!active || navigationTicket != navigationGeneration) return;
                  host.executeCommand(
                      "getDashboardState",
                      m(),
                      (read, state, err) -> {
                        if (read
                            && active
                            && navigationTicket == navigationGeneration
                            && ("/" + path).equals(map(state).get("currentPath")))
                          host.executeCommand(
                              "haNavigate", m("path", setting("homeDashboard")), (a, b, c) -> {});
                      });
                };
            main.postDelayed(navigationReturn, Math.min(seconds, 3600) * 1000L);
          }
        });
  }

  private void navigate(Map<String, Object> data) {
    if (!isTv()) {
      navigateKiosk(data);
      return;
    }
    if (str(data.get("path")).equals(setting("homeDashboard"))) {
      hidePopup();
      return;
    }
    showDashboard(data);
  }

  private void showDashboard(Map<String, Object> data) {
    String path = str(data.get("path"));
    if (!Routing.validPath(path)) return;
    if (!Boolean.TRUE.equals(data.get("background"))) nativeMusic.hide();
    hidePopup();
    popupOpen = true;
    backgroundPopup = Boolean.TRUE.equals(data.get("background"));
    popupPath = str(data.get("path"));
    final long ticket = generation;
    host.executeCommand(
        "getDashboardState",
        m(),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (ticket != generation || !running) return;
                  if (!ok) {
                    if (picker != null) picker.dashboardFailed("Dashboard connection unavailable");
                    return;
                  }
                  Map<String, Object> state = map(result);
                  String url = dashboardOrigin(state);
                  try {
                    java.net.URI base = new java.net.URI(url);
                    if (!Arrays.asList("http", "https").contains(base.getScheme())) {
                      if (picker != null) picker.dashboardFailed("Home Assistant URL unavailable");
                      return;
                    }
                    Map<String, Object> d = new HashMap<>(data);
                    dashboardPayload =
                        m(
                            "path",
                            path,
                            "data",
                            map(data.get("data")),
                            "token",
                            String.valueOf(ticket),
                            "device",
                            voiceSatellite,
                            "presentation",
                            dashboardPresentation(),
                            "wait_ready",
                            Boolean.TRUE.equals(data.get("wait_ready")));
                    d.put("kind", "dashboard");
                    d.put("_browserState", state);
                    d.put("url", base.resolve("/" + path + "?kiosk").toString());
                    renderDashboard(d, ticket);
                  } catch (Exception e) {
                    if (picker != null) picker.dashboardFailed("Dashboard URL unavailable");
                    host.status("Dashboard URL unavailable", true);
                  }
                }));
  }

  private Map<String, Object> dashboardPayload = new HashMap<>();

  private String dashboardPresentation() {
    String choice = setting("dashboardPresentation");
    if ("Display only".equals(choice)) return "display-only";
    if ("Interactive".equals(choice)) return "interactive";
    return isTv() ? "display-only" : "interactive";
  }

  private FrameLayout dashboardPanel;
  private View dashboardProgress;
  private int dashboardDuration = 30;
  private boolean dashboardRevealed;
  private JSONObject dashboardLayout = new JSONObject();

  private final class DashboardBridge {
    @JavascriptInterface
    public void ready(String token, String options) {
      main.post(
          () -> {
            if (!running
                || !token.equals(String.valueOf(generation))
                || !"dashboard".equals(popupKind)
                || dashboardPanel == null
                || dashboardRevealed) return;
            try {
              dashboardLayout = new JSONObject(options);
            } catch (Exception e) {
              dashboardLayout = new JSONObject();
            }
            int seconds = backgroundPopup || (picker != null && picker.dashboardActive()) ? 0 :
                Math.max(0, Math.min(3600, dashboardLayout.optInt("duration", dashboardDuration)));
            FrameLayout panel = dashboardPanel;
            if (!layoutDashboard()) {
              panel.postDelayed(() -> ready(token, options), 80);
              return;
            }
            dashboardRevealed = true;
            // Let the resized view finish layout before showing it. No stale frame or large loader.
            panel.postDelayed(
                () -> {
                  if (!running
                      || !token.equals(String.valueOf(generation))
                      || panel != dashboardPanel) return;
                  panel.setAlpha(1f);
                  if (dashboardProgress != null) dashboardProgress.setVisibility(View.GONE);
                  if (dismiss != null) main.removeCallbacks(dismiss);
                  if (seconds > 0) {
                    dismiss =
                        () -> {
                          if (token.equals(String.valueOf(generation))) finishPopup();
                        };
                    main.postDelayed(dismiss, seconds * 1000L);
                  }
                  diagnosticUpdates.put("media_status", "Music display status", backgroundPopup ? "Custom dashboard overlay" : "Temporary dashboard");
                  host.status("Dashboard ready: " + str(dashboardPayload.get("path")), false);
                },
                120);
          });
    }

    @JavascriptInterface
    public void failed(String token, String reason) {
      main.post(
          () -> {
            if (!running || !token.equals(String.valueOf(generation))) return;
            for (CachedDashboard page : dashboardCache.values())
              if (page.web == dashboard) page.retryOnNextRequest = true;
            if (backgroundPopup) musicVisual.suppress();
            hidePopup();
            if (picker != null) picker.dashboardFailed("Dashboard could not load; select another tile");
            scheduleMusicDashboard();
            host.status(
                "Dashboard preparation timed out: "
                    + str(dashboardPayload.get("path"))
                    + "; "
                    + reason,
                true);
          });
    }
  }

  private boolean layoutDashboard() {
    FrameLayout panel = dashboardPanel;
    if (panel == null || !(panel.getParent() instanceof View)) return false;
    View parent = (View) panel.getParent();
    int sw = parent.getWidth(), sh = parent.getHeight();
    if (sw <= 0 || sh <= 0) return false;
    int reserve = 0;
    if (speech != null) {
      speech.measure(
          View.MeasureSpec.makeMeasureSpec((int) (sw * .8), View.MeasureSpec.AT_MOST),
          View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST));
      reserve = speech.getMeasuredHeight() + 24;
    }
    int width = Math.max(20, Math.min(100, dashboardLayout.optInt("width", 80)));
    int height = Math.max(20, Math.min(100, dashboardLayout.optInt("height", 80)));
    String position = dashboardLayout.optString("position", "center");
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            sw * width / 100, Math.min(sh * height / 100, Math.max(1, sh - reserve)));
    lp.bottomMargin = reserve;
    lp.gravity =
        (position.contains("top")
                ? Gravity.TOP
                : position.contains("bottom") ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL)
            | (position.contains("left")
                ? Gravity.LEFT
                : position.contains("right") ? Gravity.RIGHT : Gravity.CENTER_HORIZONTAL);
    panel.setLayoutParams(lp);
    if (dashboard != null) dashboard.setInitialScale(lp.width * 100 / 1280);
    return true;
  }

  private void renderDashboard(Map<String, Object> data, long ticket) {
    popupKind = "dashboard";
    dashboardRevealed = false;
    dashboardLayout = new JSONObject();
    try {
      dashboardDuration = Integer.parseInt(str(data.get("duration")));
    } catch (Exception e) {
      dashboardDuration = 30;
    }
    showSurface(
        "popup",
        OverlaySpec.fullScreen().touchable(false).closeOnBack(false).onTop(true),
        new OverlayFactory() {
          FrameLayout panel;
          View progress;
          WebView page;

          public View create(Context c, KsTheme theme) {
            int sw = c.getResources().getDisplayMetrics().widthPixels;
            int sh = c.getResources().getDisplayMetrics().heightPixels;
            FrameLayout root = new FrameLayout(c);
            root.setLayoutParams(new ViewGroup.LayoutParams(sw, sh));
            panel = new FrameLayout(c);
            panel.setAlpha(0f);
            GradientDrawable background = new GradientDrawable();
            // Amazon WebView punches a hole for its hardware video underlay.
            // An opaque ancestor background fills that hole and hides playing video.
            background.setColor(isTv() ? Color.TRANSPARENT : 0xFF101E30);
            background.setCornerRadius(theme.px(18));
            panel.setBackground(background);
            roundClip(panel,theme.px(18));
            FrameLayout.LayoutParams bounds =
                new FrameLayout.LayoutParams((int) (sw * .8), (int) (sh * .8), Gravity.CENTER);
            root.addView(panel, bounds);
            // A request may have arrived before Android bootstrap. Resolve again now
            // that the persistent browser-origin mapping is available.
            String pageUrl = str(data.get("url"));
            if (data.get("_browserState") instanceof Map)
              pageUrl = dashboardOrigin(map(data.get("_browserState")))
                  + "/" + str(data.get("path")) + "?kiosk";
            WebView web = dashboardFor(pageUrl);
            page = web;
            if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
            web.setVisibility(View.VISIBLE);
            panel.addView(web, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout pill = new FrameLayout(c);
            GradientDrawable pillBackground = new GradientDrawable();
            pillBackground.setColor(0xF0202830);
            pillBackground.setCornerRadius(theme.px(24));
            pill.setBackground(pillBackground);
            ProgressBar spinner = new ProgressBar(c);
            spinner.setContentDescription("Preparing requested view");
            pill.addView(
                spinner, new FrameLayout.LayoutParams(theme.px(22), theme.px(22), Gravity.CENTER));
            FrameLayout.LayoutParams indicator =
                new FrameLayout.LayoutParams(
                    theme.px(44), theme.px(44), Gravity.BOTTOM | Gravity.RIGHT);
            indicator.setMargins(theme.px(16), theme.px(16), theme.px(16), theme.px(16));
            root.addView(pill, indicator);
            progress = pill;
            dashboardPanel = panel;
            dashboardProgress = progress;
            publishDashboardPayload();
            return root;
          }

          public void onDestroy(View v) {
            if (page != null && page.getParent() == panel) {
              panel.removeView(page);
              parkDashboard(page);
            }
            if (dashboardPanel == panel) {
              dashboardPanel = null;
              dashboardProgress = null;
            }
          }
        });
    // A stalled page cannot leave an invisible full-screen overlay indefinitely.
    main.postDelayed(
        () -> {
          if (ticket == generation && !dashboardRevealed)
            new DashboardBridge()
                .failed(String.valueOf(ticket), "WebView did not acknowledge readiness");
        },
        25000);
  }

  private void publishDashboardPayload() {
    if (dashboard == null || !dashboardLoaded || !dashboardPayload.containsKey("token")) return;
    dashboard.evaluateJavascript(
        "(()=>{const next="
            + new JSONObject(dashboardPayload).toString()
            + ";if(window.ksDashboardPopup?.token!==next.token)window.ksDashboardReadyToken=null;window.ksDashboardPopup=next;window.dispatchEvent(new"
            + " CustomEvent('ks-dashboard-popup',{detail:next}));})();"
            + dashboardReadyJs,
        null);
  }

  private FrameLayout dashboardParking;

  private void parkDashboard() { parkDashboard(dashboard); }

  private void parkDashboard(WebView page) {
    if (!running
        || !isTv()
        || page == null
        || page.getParent() != null
        || appContext == null
        || windows == null
        || !android.provider.Settings.canDrawOverlays(appContext)) return;
    try {
      if (dashboardParking == null) {
        FrameLayout parking = new FrameLayout(appContext);
        parking.setClipChildren(true);
        WindowManager.LayoutParams lp =
            new WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.alpha = 0f;
        lp.setTitle("Echo Mic and Fire TV Overlays: dashboard cache");
        windows.addView(parking, lp);
        dashboardParking = parking;
      }
      // Attached at a real viewport size: HA can render and stay connected between popups.
      // The containing window is one transparent pixel and cannot consume remote/touch input.
      dashboardParking.addView(
          page,
          new FrameLayout.LayoutParams(
              appContext.getResources().getDisplayMetrics().widthPixels,
              appContext.getResources().getDisplayMetrics().heightPixels));
    } catch (RuntimeException e) {
      host.status("Dashboard cache attachment unavailable: " + e.getClass().getSimpleName(), true);
    }
  }

  private WebView dashboard;
  private String dashboardUrl = "", popupKind = "";
  private boolean dashboardLoaded = false;
  private int imageWidth = 0, imageHeight = 0;

  private class RecoverableWebViewClient extends WebViewClient {
    @Override public boolean onRenderProcessGone(WebView web, android.webkit.RenderProcessGoneDetail detail) {
      boolean current = web == dashboard;
      dashboardCache.entrySet().removeIf(entry -> entry.getValue().web == web);
      if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
      if (current) { dashboard = null; dashboardLoaded = false; }
      web.destroy();
      if (current && running) {
        hidePopup();
        host.status("Dashboard renderer stopped; the next request will reopen it", true);
      }
      return true;
    }
  }

  private WebView newWeb(Context c) {
    WebView.setWebContentsDebuggingEnabled(false);
    WebView web = new WebView(c);
    web.setBackgroundColor(0xFF101E30);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setMediaPlaybackRequiresUserGesture(false);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings().setUseWideViewPort(true);
    web.getSettings().setLoadWithOverviewMode(true);
    web.getSettings().setDatabaseEnabled(true);
    web.getSettings().setAllowFileAccess(false);
    web.getSettings().setAllowContentAccess(false);
    web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
    return web;
  }
  /** Transparent GradientDrawables supply a zero-alpha outline on Fire OS.
   * Supply geometry explicitly so WebView content clips without filling video holes. */
  private static void roundClip(View view,final float radius) {
    view.setOutlineProvider(new ViewOutlineProvider(){
      @Override public void getOutline(View v,android.graphics.Outline outline){
        outline.setRoundRect(0,0,v.getWidth(),v.getHeight(),radius);
        outline.setAlpha(1f);
      }
    });
    view.setClipToOutline(true);
    view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->v.invalidateOutline());
  }

  private void trimDashboard(WebView v) {
    v.evaluateJavascript(
        "var m=document.querySelector('meta[name=viewport]');if(m)m.content='width=1280';", null);
    v.setInitialScale(
        (int) (appContext.getResources().getDisplayMetrics().widthPixels * .8 * 100 / 1280));
    v.evaluateJavascript(
        "(()=>{let attempts=0;function sweep(root){for(const drawer of"
            + " root.querySelectorAll('ha-drawer')){drawer.style.setProperty('--ha-sidebar-width','0px','important');drawer.type='dismissible';drawer.open=false;}for(const"
            + " node of"
            + " root.querySelectorAll('ha-sidebar,app-header'))node.style.setProperty('display','none','important');for(const"
            + " node of"
            + " root.querySelectorAll('*'))if(node.shadowRoot)sweep(node.shadowRoot);}clearInterval(window.ksTrimTimer);window.ksTrimTimer=setInterval(()=>{sweep(document);if(++attempts>=20)clearInterval(window.ksTrimTimer)},500);sweep(document)})()",
        null);
  }

  private static final class CachedDashboard {
    WebView web;
    String url;
    boolean loaded;
    boolean retryOnNextRequest;
  }

  private String dashboardOrigin(Map<String,Object> state) {
    String ha = str(state.get("homeAssistantUrl"));
    if (ha.isEmpty()) ha = str(state.get("startUrl"));
    if (appContext == null) return DashboardOrigin.select(ha, str(state.get("currentUrl")), "", "");
    android.content.SharedPreferences prefs = appContext.getSharedPreferences(
        "echo_mic_fire_tv_overlays_dashboard_origin", Context.MODE_PRIVATE);
    String origin = DashboardOrigin.select(ha, str(state.get("currentUrl")),
        prefs.getString("ha", ""), prefs.getString("browser", ""));
    if (!origin.isEmpty() && (!origin.equals(prefs.getString("browser", ""))
        || !DashboardOrigin.origin(ha).equals(prefs.getString("ha", ""))))
      prefs.edit().putString("ha", DashboardOrigin.origin(ha)).putString("browser", origin).apply();
    return origin;
  }
  // Two bounded contexts: Custom dashboard retains its iframe while temporary HA views navigate.
  private final Map<String, CachedDashboard> dashboardCache = new HashMap<>();

  private static boolean sameOrigin(String first, String second) {
    try {
      java.net.URI a = new java.net.URI(first), b = new java.net.URI(second);
      return java.util.Objects.equals(a.getScheme(), b.getScheme())
          && java.util.Objects.equals(a.getHost(), b.getHost()) && a.getPort() == b.getPort();
    } catch (Exception e) { return false; }
  }

  private WebView dashboardFor(String url) {
    boolean music = false;
    try { music = ("/" + setting("musicDashboard")).equals(new java.net.URI(url).getPath()); }
    catch (Exception ignored) {}
    String slot = music ? "music" : "views";
    CachedDashboard entry = dashboardCache.get(slot);
    if (entry != null && !sameOrigin(entry.url, url)) {
      if (entry.web.getParent() instanceof ViewGroup)
        ((ViewGroup) entry.web.getParent()).removeView(entry.web);
      entry.web.stopLoading(); entry.web.destroy();
      dashboardCache.remove(slot); entry = null;
    }
    if (entry == null) {
      entry = new CachedDashboard(); entry.url = url;
      entry.web = newWeb(appContext);
      entry.web.addJavascriptInterface(new DashboardBridge(), "KSDashboard");
      dashboardCache.put(slot, entry);
      final CachedDashboard page = entry;
      entry.web.setWebViewClient(new RecoverableWebViewClient() {
        @Override public boolean shouldOverrideUrlLoading(WebView v, String target) { return true; }
        @Override public void onPageFinished(WebView v, String target) {
          page.loaded = true;
          if (!running || v != dashboard) return;
          dashboardLoaded = true;
          trimDashboard(v);
          if (!page.url.equals(target)) navigateCached(v, page.url);
          publishDashboardPayload();
        }
      });
      dashboard = entry.web; dashboardUrl = url; dashboardLoaded = false;
      entry.web.loadUrl(url);
    } else {
      dashboard = entry.web; dashboardLoaded = entry.loaded;
      if (entry.retryOnNextRequest) {
        entry.retryOnNextRequest = false;
        entry.loaded = false;
        dashboardLoaded = false;
        entry.url = url;
        entry.web.loadUrl(url);
      } else if (!url.equals(entry.url)) {
        entry.url = url;
        if (entry.loaded) navigateCached(entry.web, url);
      }
      dashboardUrl = url;
    }
    if (dashboardLoaded) trimDashboard(dashboard);
    parkDashboard();
    publishDashboardPayload();
    return dashboard;
  }

  private void navigateCached(WebView web, String url) {
    web.evaluateJavascript("(()=>{const target=" + JSONObject.quote(url)
        + ";window.ksNavigationTarget=target;clearTimeout(window.ksNavigationTimer);"
        + "function navigate(){if(window.ksNavigationTarget!==target)return;"
        + "const ha=document.querySelector('home-assistant');"
        + "if(!ha?.hass?.states||!ha.hass.entities){window.ksNavigationTimer=setTimeout(navigate,100);return;}"
        + "history.replaceState(history.state,'',target);"
        + "window.dispatchEvent(new CustomEvent('location-changed',{detail:{replace:true}}));}navigate();})();", null);
    trimDashboard(web);
  }

  private void preloadDashboard() {
    host.executeCommand(
        "getDashboardState",
        m(),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (!ok
                      || !running
                      || appContext == null
                      || popupOpen
                      || !Routing.validPath(setting("preloadDashboard"))) return;
                  try {
                    Map<String, Object> state = map(result);
                    String url = dashboardOrigin(state);
                    java.net.URI base = new java.net.URI(url);
                    if (Arrays.asList("http", "https").contains(base.getScheme())) {
                      dashboardFor(base.resolve("/" + setting("preloadDashboard") + "?kiosk").toString());
                      if (Routing.validPath(setting("musicDashboard")))
                        dashboardFor(base.resolve("/" + setting("musicDashboard") + "?kiosk").toString());
                    }
                  } catch (Exception ignored) {
                  }
                }));
  }

  private void renderPopup(Map<String, Object> d, long ticket) {
    if (!running || !active || generation != ticket) return;
    if ("image".equals(d.get("kind"))) {
      loadImagePopup(d, ticket);
      return;
    }
    popupKind = str(d.get("kind"));
    imageWidth = 0;
    imageHeight = 0;
    showSurface(
        "popup",
        OverlaySpec.at(OverlaySpec.CENTER).touchable(false).closeOnBack(false).onTop(true),
        new OverlayFactory() {
          public View create(Context c, KsTheme theme) {
            popupKind = str(d.get("kind"));
            imageWidth = 0;
            imageHeight = 0;
            FrameLayout frame = new FrameLayout(c);
            int width = (int) (c.getResources().getDisplayMetrics().widthPixels * .8),
                height =
                    (int)
                        (c.getResources().getDisplayMetrics().heightPixels
                            * ("temperature".equals(popupKind) ? .46 : .8));
            frame.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF101E30);
            bg.setCornerRadius(theme.px(18));
            frame.setBackground(bg);
            frame.setClipToOutline(true);
            boolean isDashboard = "dashboard".equals(popupKind);
            WebView web = isDashboard ? dashboardFor(str(d.get("url"))) : newWeb(c);
            if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
            frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
            if (!isDashboard) {
              web.addJavascriptInterface(new HistoryBridge(web, ticket), "KSVisuals");
              web.setWebViewClient(
                  new RecoverableWebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, String url) {
                      return true;
                    }

                    @Override
                    public void onPageFinished(WebView v, String url) {
                      if (ticket == generation)
                        v.evaluateJavascript(
                            "showData(" + new JSONObject(d).toString() + ")", null);
                    }
                  });
              web.loadDataWithBaseURL(
                  "https://ks-visuals.invalid/", html, "text/html", "UTF-8", null);
            }
            return frame;
          }

          public void onDestroy(View v) {
            FrameLayout frame = (FrameLayout) v;
            WebView web = (WebView) frame.getChildAt(0);
            if (web == null) return; // Renderer recovery already detached it.
            frame.removeView(web);
            if (web != dashboard) {
              web.removeJavascriptInterface("KSVisuals");
              web.stopLoading();
              web.destroy();
            } else {
              // Keep the authenticated HA page and current tab alive between popups.

            }
          }
        });
    int seconds = 30;
    try {
      seconds = Integer.parseInt(str(d.get("duration")));
    } catch (Exception ignored) {
    }
    if (seconds > 0) {
      dismiss =
          () -> {
            if (ticket == generation) finishPopup();
          };
      main.postDelayed(dismiss, Math.min(seconds, 3600) * 1000L);
    }
  }

  private void layoutVisuals() {
    if ("dashboard".equals(popupKind)) {
      layoutDashboard();
      return;
    }
    Surface popup = surfaces.get("popup");
    if (!isTv() || popup == null || appContext == null || "dashboard".equals(popupKind)) return;
    int sw = appContext.getResources().getDisplayMetrics().widthPixels,
        sh = appContext.getResources().getDisplayMetrics().heightPixels;
    int available = sh;
    if (speech != null) {
      speech.measure(
          View.MeasureSpec.makeMeasureSpec((int) (sw * .8), View.MeasureSpec.AT_MOST),
          View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST));
      available -= speech.getMeasuredHeight() + overlayTheme.px(20) + 16;
    }
    int maxWidth = (int) (sw * .8),
        maxHeight = Math.min((int) (sh * .8), Math.max(200, available - 32));
    int width = maxWidth,
        height = Math.min(maxHeight, (int) (sh * ("temperature".equals(popupKind) ? .46 : .8)));
    if ("image".equals(popupKind) && imageWidth > 0 && imageHeight > 0) {
      double ratio = Math.min((double) maxWidth / imageWidth, (double) maxHeight / imageHeight);
      width = (int) (imageWidth * ratio);
      height = (int) (imageHeight * ratio);
    }
    WindowManager.LayoutParams lp = (WindowManager.LayoutParams) popup.view.getLayoutParams();
    lp.width = width;
    lp.height = height;
    lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
    lp.y = Math.max(16, (available - height) / 2);
    windows.updateViewLayout(popup.view, lp);
  }

  public class HistoryBridge {
    final WebView web;
    final long ticket;

    HistoryBridge(WebView v, long t) {
      web = v;
      ticket = t;
    }

    @JavascriptInterface
    public void imageSize(int width, int height) {
      main.post(
          () -> {
            if (ticket != generation || width <= 0 || height <= 0) return;
            imageWidth = width;
            imageHeight = height;
            layoutVisuals();
          });
    }

    @JavascriptInterface
    public void history(int id, String start, String end, String entityList) {
      if (ticket != generation) return;
      List<String> ids = new ArrayList<>();
      for (String entity : entityList.split(","))
        if (entity.matches("(climate|sensor)\\.[a-z0-9_]+")) ids.add(entity);
      if (ids.size() > 4 || ids.isEmpty()) return;
      try {
        java.text.DateFormat f =
            new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSX", Locale.UK);
        long from = f.parse(start).getTime(), to = f.parse(end).getTime();
        if (to - from > 13 * 3600000L) return;
        Map<String, List<Object>> groups = new java.util.concurrent.ConcurrentHashMap<>();
        java.util.concurrent.atomic.AtomicInteger remaining =
            new java.util.concurrent.atomic.AtomicInteger(4);
        long span = (to - from) / 4;
        for (int i = 0; i < 4; i++)
          fetchChunk(
              id,
              ids,
              from + i * span,
              i == 3 ? to : from + (i + 1) * span,
              1200000L,
              groups,
              remaining);
      } catch (Exception e) {
        answer(id, null, "History unavailable");
      }
    }

    private String iso(long time) {
      java.text.DateFormat f =
          new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.UK);
      f.setTimeZone(TimeZone.getTimeZone("UTC"));
      return f.format(new Date(time));
    }

    private void fetchChunk(
        int id,
        List<String> ids,
        long from,
        long end,
        long step,
        Map<String, List<Object>> groups,
        java.util.concurrent.atomic.AtomicInteger remaining) {
      if (ticket != generation || !running || remaining.get() < 0) return;
      if (from >= end) {
        if (remaining.decrementAndGet() == 0) answer(id, new ArrayList<>(groups.values()), null);
        return;
      }
      long to = Math.min(end, from + step);
      host.haCall(
          m(
              "type",
              "history/history_during_period",
              "start_time",
              iso(from),
              "end_time",
              iso(to),
              "entity_ids",
              ids,
              "minimal_response",
              true,
              "no_attributes",
              false,
              "significant_changes_only",
              true),
          (ok, result, error) -> {
            if (ticket != generation) return;
            if (!ok) {
              if (str(error).contains("too_large") && step > 60000) {
                main.postDelayed(
                    () -> fetchChunk(id, ids, from, end, step / 2, groups, remaining), 250);
                return;
              }
              remaining.set(-100);
              host.status("Thermostat history: " + error, true);
              answer(id, null, "History unavailable");
              return;
            }
            for (Map.Entry<String, Object> e : map(result).entrySet()) {
              List<Object> rows =
                  groups.computeIfAbsent(
                      e.getKey(), k -> Collections.synchronizedList(new ArrayList<>()));
              Map<String, Object> attrs = new HashMap<>();
              String state = "unknown";
              if (e.getValue() instanceof List)
                for (Object item : (List<?>) e.getValue()) {
                  Map<String, Object> row = map(item);
                  if (row.containsKey("a")) attrs = map(row.get("a"));
                  if (row.containsKey("s")) state = str(row.get("s"));
                  Object ts = row.containsKey("lu") ? row.get("lu") : row.get("lc");
                  if (ts instanceof Number)
                    rows.add(
                        m(
                            "entity_id",
                            e.getKey(),
                            "state",
                            state,
                            "attributes",
                            m(
                                "current_temperature",
                                attrs.get("current_temperature"),
                                "hvac_action",
                                attrs.get("hvac_action"),
                                "until",
                                attrs.get("until")),
                            "last_updated",
                            iso((long) (((Number) ts).doubleValue() * 1000))));
                }
            }
            main.postDelayed(() -> fetchChunk(id, ids, to, end, step, groups, remaining), 250);
          });
    }

    private void answer(int id, Object groups, String error) {
      String js =
          "historyResult("
              + id
              + ","
              + (groups == null ? "null" : new JSONArray((List<?>) groups).toString())
              + ","
              + (error == null ? "null" : JSONObject.quote(error))
              + ")";
      main.post(
          () -> {
            if (ticket == generation) web.evaluateJavascript(js, null);
          });
    }
  }

  public void stop() {
    // Queue cleanup on the UI thread and wait only for local cleanup, never network IO.
    java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
    main.post(
        () -> {
          try {
            if (overlayServer != null) {overlayServer.close();overlayServer=null;}
            if (picker != null) { picker.destroy(); picker = null; }
            if (pickerControls != null) pickerControls.close();
            if (pickerTransfer != null) {pickerTransfer.close();pickerTransfer=null;}
            nativeMusic.close();
            stopReplyPlayer();
            try {
              restoreMusic();
            } catch (RuntimeException ignored) {
            }
            if (musicDuck != null) musicDuck.close();
            diagnosticUpdates.close();
            discoveryTask.close();
            running = false;
            releaseKeepAwake();
            generation++;
            voiceEpoch++;
            voiceWatching = false;
            main.removeCallbacksAndMessages(null);
            for (String key : Arrays.asList("clock", "speech", "popup", "bootstrap"))
              try {
                host.hideOverlay(key);
              } catch (RuntimeException ignored) {
              }
            for (String key : new ArrayList<>(surfaces.keySet())) removeSurface(key);
            pending.clear();
            if (imageConnection != null) imageConnection.disconnect();
            if (imageWorker != null) imageWorker.interrupt();
            if (dashboardParking != null) {
              dashboardParking.removeAllViews();
              try {
                windows.removeViewImmediate(dashboardParking);
              } catch (RuntimeException ignored) {
              }
              dashboardParking = null;
            }
            for (CachedDashboard page : dashboardCache.values()) {
              if (page.web.getParent() instanceof ViewGroup) ((ViewGroup)page.web.getParent()).removeView(page.web);
              page.web.stopLoading(); page.web.destroy();
            }
            dashboardCache.clear();
            dashboard = null;
            clock = null;
            speech = null;
            appContext = null;
          } finally {
            done.countDown();
          }
        });
    try {
      done.await(2000, java.util.concurrent.TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private Context appContext;
  private KsTheme overlayTheme;
  private WindowManager windows;
  private final Map<String, Surface> surfaces = new HashMap<>(), pending = new HashMap<>();

  private static class Surface {
    final OverlaySpec spec;
    final OverlayFactory factory;
    View view;

    Surface(OverlaySpec s, OverlayFactory f) {
      spec = s;
      factory = f;
    }
  }

  private void initializeAndroid() {
    host.showOverlay(
        "bootstrap",
        OverlaySpec.at(OverlaySpec.TOP_LEFT)
            .size(2, 2)
            .onTop(true)
            .touchable(false)
            .closeOnBack(false),
        new OverlayFactory() {
          public View create(Context c, KsTheme theme) {
            appContext = c.getApplicationContext();
            initializeMusicDuck();
            nativeMusic.attach(c);
            updateKeepAwake();
            overlayTheme = theme;
            windows = (WindowManager) appContext.getSystemService(Context.WINDOW_SERVICE);
            main.post(
                () -> {
                  if (!running) return;
                  host.hideOverlay("bootstrap");
                  if (!isTv()) {
                    host.status("Kiosk overlays ready", false);
                    preloadDashboard();
                    return;
                  }
                  if (!android.provider.Settings.canDrawOverlays(appContext)) {
                    host.status("Display over other apps permission is required", true);
                    return;
                  }
                  for (Map.Entry<String, Surface> e : new HashMap<>(pending).entrySet())
                    addSurface(e.getKey(), e.getValue());
                  pending.clear();
                  if (picker == null) picker = new QuickPicker(appContext, overlayTheme, main, new QuickPicker.Listener() {
                    public void opening() {
                      nativeMusic.hide();
                      hidePopup();
                      hideSurface("speech");
                      speechEpoch++;
                    }
                    public void openDashboard(String path) {
                      showDashboard(m("kind", "dashboard", "path", path, "duration", 0, "picker", true));
                    }
                    public void closeDashboard() { hidePopup(); }
                    public void control(PickerModel.Tile tile, PickerControls.Result result) { pickerControls.execute(tile,result); }
                    public void readControl(PickerModel.Tile tile, PickerControls.Result result) { pickerControls.read(tile,result); }
                    public void dimControl(PickerModel.Tile tile,int percent,PickerControls.Result result) { pickerControls.dimTo(tile,percent,result); }
                    public void openPerson(PickerModel.Tile tile) {
                      showDashboard(m("kind","dashboard","path",tile.path,"duration",0,"picker",true,"wait_ready",true,"data",m("person",tile.entity)));
                    }
                    public void closed() {
                      // Returning to TV is deliberate: music must not immediately reopen a view.
                      musicVisual.suppress();
                      if (running) host.status("Picker closed; remote returned to TV", false);
                    }
                    public void status(String message, boolean error) {
                      if (running) host.status(message, error);
                    }
                  });
                  picker.configure(settings);
                  main.postDelayed(() -> { if (running) pickerControls.refresh(""); },5000);
                  host.status("System overlays and quick controls ready", false);
                  publishOverlayInitialization();
                  preloadDashboard();
                  if (flag("runInBackground") && !nativeMusic.active()) {
                    Context walk = c;
                    android.app.Activity activity = null;
                    for (int i = 0; i < 12 && walk != null; i++) {
                      if (walk instanceof android.app.Activity) {
                        activity = (android.app.Activity) walk;
                        break;
                      }
                      if (walk instanceof android.content.ContextWrapper)
                        walk = ((android.content.ContextWrapper) walk).getBaseContext();
                      else break;
                    }
                    if (activity != null) activity.moveTaskToBack(true);

                  }
                });
            return new View(c);
          }
        });
  }

  private void configureOverlayCapture() {
    if(!isTv()) {
      if(overlayServer!=null){overlayServer.close();overlayServer=null;}
      diagnosticUpdates.remove("overlay_viewer");
      diagnosticUpdates.remove("overlay_capture");
      return;
    }
    if(overlayServer!=null)return;
    try(InputStream in=host.openAsset("capture-probe.js")) {
      ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;
      while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);
      overlayServer=new OverlayServer(host,new OverlayCapture(main,this::captureScene,bytes.toString("UTF-8")));
    }catch(IOException e){host.status("Overlay capture unavailable: "+e.getMessage(),true);}
  }

  private OverlayCapture.Scene captureScene() {
    List<OverlayCapture.Target> targets=new ArrayList<>();
    for(String key:Arrays.asList("popup","speech","clock")) {
      Surface surface=surfaces.get(key);
      View view=isTv()&&surface!=null?surface.view:null;
      if(OverlayCapture.visible(view))targets.add(new OverlayCapture.Target(key,view));
    }
    if(picker!=null&&OverlayCapture.visible(picker.captureView()))targets.add(new OverlayCapture.Target("picker",picker.captureView()));
    String kind=targets.stream().anyMatch(t->t.key.equals("popup"))?popupKind:
        targets.stream().anyMatch(t->t.key.equals("picker"))?"picker":
        targets.stream().anyMatch(t->t.key.equals("speech"))?"speech":"clock";
    String path=kind.equals("dashboard")&&!popupPath.isEmpty()?"/"+popupPath.replaceFirst("^/+",""):"";
    // The ready callback schedules a later reveal after layout. Until the panel
    // is actually visible and its progress indicator is hidden, a capture must
    // remain incomplete even though dashboardRevealed already guards callbacks.
    boolean ready = !kind.equals("dashboard") || (dashboardRevealed
        && OverlayCapture.visible(dashboardPanel)
        && (dashboardProgress == null || dashboardProgress.getVisibility() == View.GONE));
    return new OverlayCapture.Scene(generation,kind,path,ready,targets,isTv());
  }

  private void showSurface(String key, OverlaySpec spec, OverlayFactory factory) {
    main.post(
        () -> {
          if (!running) return;
          Surface surface = new Surface(spec, factory);
          if (!isTv()) {
            if (appContext != null
                && ("speech".equals(key)
                    || ("popup".equals(key) && !"dashboard".equals(popupKind)))) {
              float density = appContext.getResources().getDisplayMetrics().density;
              int sw = appContext.getResources().getDisplayMetrics().widthPixels,
                  sh = appContext.getResources().getDisplayMetrics().heightPixels;
              int width = (int) (sw * .8),
                  height = (int) (sh * ("temperature".equals(popupKind) ? .46 : .72));
              if ("image".equals(popupKind) && imageWidth > 0 && imageHeight > 0) {
                double ratio = Math.min((double) width / imageWidth, (double) height / imageHeight);
                width = (int) (imageWidth * ratio);
                height = (int) (imageHeight * ratio);
              }
              spec.size(
                  Math.max(1, (int) (width / density)),
                  "speech".equals(key) ? OverlaySpec.WRAP : Math.max(1, (int) (height / density)));
            }
            host.showOverlay(key, spec, factory);
            return;
          }
          if (appContext == null) {
            pending.put(key, surface);
            return;
          }
          addSurface(key, surface);
        });
  }

  private void addSurface(String key, Surface surface) {
    removeSurface(key);
    try {
      if (!android.provider.Settings.canDrawOverlays(appContext)) {
        host.status("Display over other apps permission is required", true);
        return;
      }
      View view = surface.factory.create(appContext, overlayTheme);
      surface.view = view;
      ViewGroup.LayoutParams sizing = view.getLayoutParams();
      int width =
          sizing != null && sizing.width > 0
              ? sizing.width
              : WindowManager.LayoutParams.WRAP_CONTENT;
      int height =
          sizing != null && sizing.height > 0
              ? sizing.height
              : WindowManager.LayoutParams.WRAP_CONTENT;
      int flags =
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
              | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
              | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
              | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
      if (!surface.spec.touchable()) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
      WindowManager.LayoutParams lp =
          new WindowManager.LayoutParams(
              width,
              height,
              WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
              flags,
              android.graphics.PixelFormat.TRANSLUCENT);
      lp.setTitle("Echo Mic and Fire TV Overlays: " + key);
      lp.gravity =
          OverlaySpec.TOP_RIGHT.equals(surface.spec.anchor())
              ? Gravity.TOP | Gravity.RIGHT
              : OverlaySpec.BOTTOM.equals(surface.spec.anchor())
                  ? Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
                  : Gravity.CENTER;
      float density = appContext.getResources().getDisplayMetrics().density;
      lp.x = (int) (surface.spec.insetRight() * density);
      lp.y =
          (int)
              ((OverlaySpec.BOTTOM.equals(surface.spec.anchor())
                      ? surface.spec.insetBottom()
                      : surface.spec.insetTop())
                  * density);
      windows.addView(view, lp);
      surfaces.put(key, surface);
      if ("popup".equals(key) && speech != null) showSpeech(speech.getText().toString(), "");
      main.post(() -> layoutVisuals());
    } catch (Exception e) {
      if (surface.view != null) surface.factory.onDestroy(surface.view);
      host.status(
          "System overlay failed: " + e.getClass().getSimpleName() + ": " + e.getMessage(), true);
    }
  }

  private void removeSurface(String key) {
    Surface old = surfaces.remove(key);
    if (old != null) {
      try {
        windows.removeViewImmediate(old.view);
      } catch (Exception ignored) {
      }
      old.factory.onDestroy(old.view);
      if ("speech".equals(key)) main.post(() -> layoutVisuals());
    }
  }

  private void hideSurface(String key) {
    main.post(
        () -> {
          pending.remove(key);
          if (!isTv()) host.hideOverlay(key);
          removeSurface(key);
        });
  }

  private void showSpeech(String command, String answer) {
    main.post(
        () -> {
          if (Boolean.FALSE.equals(settings.get("speechTextEnabled"))) {
            hideSurface("speech");
            return;
          }
          if (!running || (isTv() && assistOwnsAudio() && !"On".equals(assistTvState))) return;
          String value = answer.isEmpty() ? command : answer;
          if (value.isEmpty()) {
            hideSurface("speech");
            return;
          }
          if (speech != null) hideSurface("speech");
          showSurface(
              "speech",
              OverlaySpec.at(OverlaySpec.BOTTOM).inset(0, 0, 0, 20).touchable(false),
              new OverlayFactory() {
                public View create(Context c, KsTheme theme) {
                  TextView text = new TextView(c);
                  text.setLayoutParams(
                      new ViewGroup.LayoutParams(
                          (int) (c.getResources().getDisplayMetrics().widthPixels * .80),
                          ViewGroup.LayoutParams.WRAP_CONTENT));
                  text.setSingleLine(false);
                  text.setHorizontallyScrolling(false);
                  text.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
                  text.setText(value);
                  text.setTextColor(Color.WHITE);
                  text.setTextSize(18);
                  text.setMaxLines(3);
                  text.setEllipsize(android.text.TextUtils.TruncateAt.END);
                  text.setMaxWidth((int) (c.getResources().getDisplayMetrics().widthPixels * .80));
                  text.setPadding(theme.px(18), theme.px(12), theme.px(18), theme.px(12));
                  GradientDrawable bg = new GradientDrawable();
                  bg.setColor(0xEE101E30);
                  bg.setCornerRadius(theme.px(12));
                  text.setBackground(bg);
                  speech = text;
                  return text;
                }

                public void onDestroy(View view) {
                  if (speech == view) speech = null;
                }
              });
        });
  }

  // External Assist owns audio. Read only this satellite's HA run while it is active.
  // HA has no public subscription for another client's pipeline events, so a short
  // state-triggered debug read supplies transcripts without a second voice pipeline.
  private String voiceSatellite = "",
      voiceState = "idle",
      voicePipeline = "",
      voiceRun = "",
      voiceCommand = "",
      voiceAnswer = "";
  private long voiceEpoch = 0, voiceSince = 0, speechEpoch = 0;
  private boolean voiceWatching = false;
  private final VoiceTurn voiceTurn = new VoiceTurn();
  private int matchedRuns = 0;

  private void configureExternalVoice() {
    String id =
        Boolean.TRUE.equals(settings.get("externalAssistEnabled")) ? setting("satellite") : "";
    if (!id.equals(voiceSatellite)) {
      voiceEpoch++;
      voiceWatching = false;
      voiceState = "idle";
      voiceTurn.reset();
      if (!voiceSatellite.isEmpty()) host.unsubscribe("ha.entity." + voiceSatellite);
      configureNativeInteraction("");
      voiceSatellite = id;
      if (!id.isEmpty()) host.subscribe("ha.entity." + id);
    }
  }

  private String nativeInteractionEntity = "", nativeInteractionState = "";
  private Runnable nativeInteractionGuard;

  private void configureNativeInteraction(String entity) {
    if (isTv() || !flag("externalAssistEnabled")) entity = "";
    if (entity.equals(nativeInteractionEntity)) return;
    if (!nativeInteractionEntity.isEmpty()) host.unsubscribe("ha.entity." + nativeInteractionEntity);
    if (nativeInteractionGuard != null) main.removeCallbacks(nativeInteractionGuard);
    nativeInteractionState = "";
    nativeInteractionEntity = entity;
    restoreNativeInteraction();
    if (!entity.isEmpty()) host.subscribe("ha.entity." + entity);
    if (diagnosticUpdates != null) diagnosticUpdates.put("native_interaction", "Native microphone ducking",
        entity.isEmpty() ? "Not available; standard Assist bridge" : "Following " + entity);
  }

  private void restoreNativeInteraction() {
    // The speech adapter owns KS's separate native reply duck. Restoring this
    // pre-reply media gain cannot clear that playback hold.
    restoreMusic();
  }

  private void nativeInteractionState(String state) {
    if (!running || state.equals(nativeInteractionState)) return;
    nativeInteractionState = state;
    boolean active = "on".equals(state);
    if (nativeInteractionGuard != null) main.removeCallbacks(nativeInteractionGuard);
    audioTrace("native interaction=" + state);
    if (active) beginMusicDuck(); else restoreNativeInteraction();
    if (active) {
      // EDA bounds native calls to 60s. This only bounds a lost end/disconnect;
      // the speech adapter owns a separate hold until actual playback completes.
      nativeInteractionGuard = () -> {
        restoreNativeInteraction();
        host.status("Native microphone interaction timed out; listening hold released", true);
      };
      main.postDelayed(nativeInteractionGuard, 90000);
    }
  }

  private void externalState(String state) {
    String previous = voiceState;
    voiceState = state;
    boolean newListening = voiceTurn.observe(state);
    if (!state.equals(previous)) audioTrace("satellite " + previous + " -> " + state);
    if ("idle".equals(state) && !"idle".equals(previous))
      main.postDelayed(this::scheduleMusicDashboard, 300);
    if (!running
        || !active
        || !Boolean.TRUE.equals(settings.get("externalAssistEnabled"))
        || voiceSatellite.isEmpty()) return;
    if (newListening) {
      stopReplyPlayer();
      beginMusicDuck();
      dashboardOwnsSpeech = false;
      if (!backgroundPopup) hidePopup();
      hideSurface("speech");
      requestId = "";
      voiceWatching = false;
      voiceEpoch++;
    }
    if (!voiceWatching && voiceTurn.canWatch()) {
      audioTrace("watch started");
      beginMusicDuck();
      voiceWatching = true;
      voiceSince = System.currentTimeMillis() - 3000;
      voiceRun = "";
      voiceCommand = "";
      voiceAnswer = "";
      final long epoch = ++voiceEpoch;
      resolveExternalPipeline(epoch);
    }
  }

  private void retryExternalPipeline(long epoch) {
    if (!voiceValid(epoch)) return;
    if (System.currentTimeMillis() - voiceSince > 18000) {
      voiceWatching = false;
      restoreMusic();
      host.status("External Assist bridge: assistant unavailable; discovery continues", true);
      return;
    }
    discoverRouting();
    main.postDelayed(() -> resolveExternalPipeline(epoch), 800);
  }

  private void resolveExternalPipeline(long epoch) {
      if (!voiceValid(epoch)) return;
      if (assistantEntity.isEmpty()) {
        retryExternalPipeline(epoch);
        return;
      }
      host.executeCommand(
          "getHaEntityState",
          m("entityId", assistantEntity),
          (ok, result, error) -> {
            String name = str(map(result).get("state"));
            host.haCall(
                m("type", "assist_pipeline/pipeline/list"),
                (good, data, err) ->
                    main.post(
                        () -> {
                          if (!voiceValid(epoch)) return;
                          voicePipeline = "";
                          Object rows = map(data).get("pipelines");
                          if (ok && good && rows instanceof List)
                            for (Object item : (List<?>) rows) {
                              Map<String, Object> row = map(item);
                              if (name.equals(row.get("name"))
                                  || ("preferred".equals(name)
                                      && str(map(data).get("preferred_pipeline")).equals(str(row.get("id")))))
                                voicePipeline = str(row.get("id"));
                            }
                          if (voicePipeline.isEmpty()) {
                            retryExternalPipeline(epoch);
                            return;
                          }
                          pollExternal(epoch);
                        }));
          });
  }

  private boolean voiceValid(long epoch) {
    return running && active && voiceWatching && epoch == voiceEpoch;
  }

  private void nextExternal(long epoch) {
    if (!voiceValid(epoch)) return;
    if (System.currentTimeMillis() - voiceSince > 120000) {
      voiceWatching = false;
      return;
    }
    main.postDelayed(() -> pollExternal(epoch), 800);
  }

  private void pollExternal(long epoch) {
    if (!voiceValid(epoch)) return;
    if (!voiceRun.isEmpty()) {
      readExternalRun(epoch, voiceRun, new ArrayList<>(), 0);
      return;
    }
    host.haCall(
        m("type", "assist_pipeline/pipeline_debug/list", "pipeline_id", voicePipeline),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (!voiceValid(epoch)) return;
                  if (!ok) {
                    voiceWatching = false;
                    host.status("External Assist bridge: " + error, true);
                    return;
                  }
                  List<String> ids = new ArrayList<>();
                  Object runs = map(result).get("pipeline_runs");
                  if (runs instanceof List)
                    for (Object item : (List<?>) runs) {
                      Map<String, Object> row = map(item);
                      try {
                        long stamp =
                            java.time.OffsetDateTime.parse(str(row.get("timestamp")))
                                .toInstant()
                                .toEpochMilli();
                        if (stamp >= voiceSince) ids.add(str(row.get("pipeline_run_id")));
                      } catch (Exception ignored) {
                      }
                    }
                  Collections.reverse(ids);
                  if (ids.isEmpty()) {
                    nextExternal(epoch);
                    return;
                  }
                  readExternalRun(epoch, ids.get(0), ids, 0);
                }));
  }

  private void readExternalRun(long epoch, String id, List<String> candidates, int index) {
    host.haCall(
        m(
            "type",
            "assist_pipeline/pipeline_debug/get",
            "pipeline_id",
            voicePipeline,
            "pipeline_run_id",
            id),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (!voiceValid(epoch)) return;
                  if (!ok) {
                    voiceWatching = false;
                    host.status("External Assist text unavailable: " + error, true);
                    return;
                  }
                  Object raw = map(result).get("events");
                  List<?> events = raw instanceof List ? (List<?>) raw : Collections.emptyList();
                  boolean matches = false;
                  for (Object item : events) {
                    Map<String, Object> e = map(item);
                    if ("run-start".equals(e.get("type")))
                      matches = voiceSatellite.equals(map(e.get("data")).get("satellite_id"));
                  }
                  if (!matches) {
                    if (index + 1 < candidates.size())
                      readExternalRun(epoch, candidates.get(index + 1), candidates, index + 1);
                    else nextExternal(epoch);
                    return;
                  }
                  if (voiceRun.isEmpty()) {
                    voiceRun = id;
                    matchedRuns++;
                    requestId = id;
                    replyEngine = "";
                    replyLanguage = "";
                    replyVoice = "";
                  }
                  boolean ended = false;
                  for (Object item : events) {
                    Map<String, Object> e = map(item), d = map(e.get("data"));
                    String type = str(e.get("type"));
                    if (type.equals("stt-end"))
                      externalCommand(str(map(d.get("stt_output")).get("text")));
                    if (type.equals("intent-start")) externalCommand(str(d.get("intent_input")));
                    if (type.equals("intent-end")) {
                      Map<String, Object> response =
                          map(map(d.get("intent_output")).get("response"));
                      externalAnswer(
                          str(map(map(response.get("speech")).get("plain")).get("speech")));
                    }
                    if (type.equals("tts-start")) {
                      externalAnswer(str(d.get("tts_input")));
                      replyEngine = str(d.get("engine"));
                      replyLanguage = str(d.get("language"));
                      replyVoice = str(d.get("voice"));
                    }
                    if (type.equals("tts-end")) speakExternalReply(id, voiceAnswer);
                    if (type.equals("error")) {
                      externalAnswer(str(d.get("message")));
                      ended = true;
                    }
                    if (type.equals("run-end")) ended = true;
                  }
                  if (ended) {
                    voiceWatching = false;
                    voiceTurn.complete();
                    audioTrace("pipeline finished");
                    if (!replyPending && replyPlayer == null)
                      main.postDelayed(
                          () -> {
                            if (!voiceWatching && !replyPending && replyPlayer == null)
                              restoreMusic();
                          },
                          700);
                    host.status(
                        "External Assist connected: last response displayed; " + speechStatus,
                        false);
                  } else nextExternal(epoch);
                }));
  }

  private String spokenRun = "", replyEngine = "", replyLanguage = "", replyVoice = "";
  private int spokenReplies = 0;
  private String speechStatus = "No spoken reply yet";
  private android.media.MediaPlayer replyPlayer;
  private long replyEpoch = 0;
  private boolean replyPending = false;
  private MusicDuck musicDuck;
  private Runnable duckGuard;

  private void audioTrace(String event) {
    android.util.Log.i("EchoMicFireTvOverlaysAudio", event + "; state=" + voiceState
        + "; watching=" + voiceWatching + "; completed=" + voiceTurn.completed()
        + "; pending=" + replyPending + "; player=" + (replyPlayer != null));
  }

  private boolean replyEnabled() {
    return Routing.replaySpeech(
        setting("deviceType"),
        flag("externalAssistEnabled"),
        Boolean.TRUE.equals(settings.get("externalReplyAudio")));
  }

  private double numberSetting(String key, double fallback) {
    try {
      return Double.parseDouble(setting(key));
    } catch (Exception e) {
      return fallback;
    }
  }

  private void armDuckGuard(long millis) {
    if (duckGuard != null) main.removeCallbacks(duckGuard);
    duckGuard =
        () -> {
          audioTrace("safety timeout");
          stopReplyPlayer();
          restoreMusic();
        };
    main.postDelayed(duckGuard, millis);
  }

  private void beginMusicDuck() {
    if (!running || !active || !replyEnabled()) return;
    armDuckGuard(120000);
    initializeMusicDuck();
    if (musicDuck != null) musicDuck.duck(numberSetting("externalDuckPercent", 25));
  }

  private void restoreMusic() {
    audioTrace("restore requested");
    if (duckGuard != null) main.removeCallbacks(duckGuard);
    duckGuard = null;
    if (musicDuck != null) musicDuck.restore();
  }

  private void initializeMusicDuck() {
    if (musicDuck != null || appContext == null || isTv()) return;
    final android.content.SharedPreferences prefs = appContext.getSharedPreferences(
        "echo_mic_fire_tv_overlays_duck_v1", Context.MODE_PRIVATE);
    musicDuck = new MusicDuck(new MusicDuck.Store() {
      public MusicDuck.Record load() {
        try {
          if (!prefs.contains("original") || !prefs.contains("lowered")) return null;
          return new MusicDuck.Record(Double.parseDouble(prefs.getString("original", "")),
              Double.parseDouble(prefs.getString("lowered", "")));
        } catch (RuntimeException e) { return null; }
      }
      public boolean save(MusicDuck.Record record) {
        android.content.SharedPreferences.Editor edit = prefs.edit();
        if (record == null) edit.remove("original").remove("lowered");
        else edit.putString("original", String.valueOf(record.original))
            .putString("lowered", String.valueOf(record.lowered));
        return edit.commit();
      }
    }, new MusicDuck.Volume() {
      public void read(java.util.function.Consumer<Double> done) {
        if (!running || isTv()) { done.accept(null); return; }
        host.executeCommand("getVolume", m("channel", "media"), (ok, data, error) ->
            main.post(() -> done.accept(ok && data instanceof Number ? ((Number)data).doubleValue() : null)));
      }
      public void write(double level, java.util.function.Consumer<Boolean> done) {
        if (!running || isTv()) { done.accept(false); return; }
        host.executeCommand("setVolume", m("channel", "media", "percent", String.valueOf(level)),
            (ok, data, error) -> main.post(() -> {
              audioTrace("media gain=" + level + " ok=" + ok);
              done.accept(ok);
            }));
      }
    }, message -> { if (running) host.status(message, true); });
    musicDuck.recover();
  }

  private void stopReplyPlayer() {
    replyEpoch++;
    replyPending = false;
    if (replyPlayer != null) {
      try {
        replyPlayer.stop();
      } catch (Exception ignored) {
      }
      replyPlayer.release();
      replyPlayer = null;
    }
  }

  private void finishReply(
      long epoch, android.media.MediaPlayer player, boolean success, String error) {
    if (epoch != replyEpoch || replyPlayer != player) return;
    player.release();
    replyPlayer = null;
    replyPending = false;
    speechStatus =
        success ? "Reply completed (" + (++spokenReplies) + ")" : "Reply failed: " + error;
    audioTrace(success ? "reply completed" : "reply failed");
    host.status(speechStatus, !success);
    main.postDelayed(
        () -> {
          if (epoch == replyEpoch && !replyPending && replyPlayer == null && !voiceWatching)
            restoreMusic();
        },
        700);
  }

  private void speakExternalReply(String run, String answer) {
    if (!running
        || !active
        || !replyEnabled()
        || run.isEmpty()
        || run.equals(spokenRun)
        || answer.isEmpty()) return;
    spokenRun = run;
    stopReplyPlayer();
    beginMusicDuck();
    replyPending = true;
    final long epoch = replyEpoch;
    String engine = replyEngine;
    if (!engine.matches("tts\\.[a-z0-9_]+")) {
      replyPending = false;
      host.status("Selected assistant has no usable TTS engine", true);
      restoreMusic();
      return;
    }
    String source;
    try {
      source =
          "media-source://tts/"
              + engine
              + "?message="
              + java.net.URLEncoder.encode(answer, "UTF-8")
              + "&language="
              + java.net.URLEncoder.encode(replyLanguage, "UTF-8")
              + "&voice="
              + java.net.URLEncoder.encode(replyVoice, "UTF-8");
    } catch (Exception e) {
      replyPending = false;
      restoreMusic();
      return;
    }
    host.haCall(
        m("type", "media_source/resolve_media", "media_content_id", source),
        (ok, data, error) ->
            main.post(
                () -> {
                  if (epoch != replyEpoch || !running || !active) return;
                  if (!ok) {
                    replyPending = false;
                    speechStatus = "Reply TTS failed: " + error;
                    host.status(speechStatus, true);
                    restoreMusic();
                    return;
                  }
                  try {
                    java.net.URI base = new java.net.URI(replyBaseUrl);
                    java.net.URI url = base.resolve(str(map(data).get("url")));
                    if (!Arrays.asList("http", "https").contains(url.getScheme())
                        || url.getUserInfo() != null
                        || !Objects.equals(base.getHost(), url.getHost())
                        || base.getPort() != url.getPort()
                        || !url.getPath().startsWith("/api/tts_proxy/"))
                      throw new IllegalArgumentException("Unexpected TTS URL");
                    android.media.MediaPlayer player = new android.media.MediaPlayer();
                    replyPlayer = player;
                    player.setAudioAttributes(
                        new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build());
                    float volume =
                        (float) Math.max(0, Math.min(100, numberSetting("externalReplyVolume", 75)))
                            / 100;
                    player.setVolume(volume, volume);
                    player.setOnPreparedListener(
                        mp -> {
                          if (epoch != replyEpoch || !running) {
                            mp.release();
                            return;
                          }
                          try {
                            startPreparedReply(epoch, mp);
                          } catch (Exception e) {
                            finishReply(epoch, mp, false, e.getMessage());
                          }
                        });
                    player.setOnCompletionListener(mp -> finishReply(epoch, mp, true, ""));
                    player.setOnErrorListener(
                        (mp, what, extra) -> {
                          finishReply(epoch, mp, false, what + "/" + extra);
                          return true;
                        });
                    player.setDataSource(url.toString());
                    player.prepareAsync();
                  } catch (Exception e) {
                    stopReplyPlayer();
                    restoreMusic();
                    speechStatus = "Reply player failed: " + e.getMessage();
                    host.status(speechStatus, true);
                  }
                }));
  }

  private void startPreparedReply(long epoch, android.media.MediaPlayer player) {
    if (!running || assistOwnsAudio() || epoch != replyEpoch || replyPlayer != player) return;
    try {
      replyPending = false;
      int duration = player.getDuration();
      armDuckGuard(duration > 0 ? Math.max(30000, duration + 15000L) : 600000);
      player.start();
      speechStatus =
          duration > 0
              ? "Playing reply: " + duration + " ms"
              : "Playing reply until audio completes";
      audioTrace("reply started duration=" + duration);
      host.status(speechStatus, false);
    } catch (RuntimeException e) {
      finishReply(epoch, player, false, e.getMessage());
    }
  }

  private void externalCommand(String command) {
    if (command.isEmpty() || command.equals(voiceCommand)) return;
    voiceCommand = command;
    if (!dashboardOwnsSpeech) {
      showSpeech(command, command + "\nThinking...");
      expireSpeech();
    }
  }

  private void externalAnswer(String answer) {
    if (answer.isEmpty() || answer.equals(voiceAnswer)) return;
    voiceAnswer = answer;
    if (!dashboardOwnsSpeech) {
      showSpeech(voiceCommand, answer);
      expireSpeech();
    }
  }

  private void expireSpeech() {
    final long epoch = ++speechEpoch;
    int seconds = 20;
    try {
      seconds = Integer.parseInt(setting("speechSeconds"));
    } catch (Exception ignored) {
    }
    if (seconds > 0)
      main.postDelayed(
          () -> {
            if (epoch == speechEpoch) {
              hideSurface("speech");
              scheduleMusicDashboard();
            }
          },
          Math.min(seconds, 300) * 1000L);
  }

  private volatile java.net.HttpURLConnection imageConnection;
  private Thread imageWorker;
  private String cachedImageUrl = "";
  private android.graphics.Bitmap cachedImage;

  private void loadImagePopup(Map<String, Object> data, long ticket) {
    String url = str(data.get("image"));
    if (url.equals(cachedImageUrl) && cachedImage != null) {
      main.post(() -> renderImagePopup(data, ticket, cachedImage));
      return;
    }
    if (imageWorker != null) imageWorker.interrupt();
    if (imageConnection != null) imageConnection.disconnect();
    imageWorker =
        new Thread(
            () -> {
              java.net.HttpURLConnection connection = null;
              try {
                connection = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                imageConnection = connection;
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("User-Agent", "EchoMicFireTVOverlays/1.0");
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                try (InputStream in = connection.getInputStream()) {
                  byte[] bytes = new byte[8192];
                  int n;
                  while (running
                      && !Thread.currentThread().isInterrupted()
                      && (n = in.read(bytes)) != -1) {
                    if (buffer.size() + n > 12 * 1024 * 1024)
                      throw new IOException("Image too large");
                    buffer.write(bytes, 0, n);
                  }
                }
                if (!running || Thread.currentThread().isInterrupted() || ticket != generation)
                  return;
                byte[] bytes = buffer.toByteArray();
                android.graphics.BitmapFactory.Options options =
                    new android.graphics.BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (options.outWidth <= 0 || options.outHeight <= 0)
                  throw new IOException("Invalid image");
                int sample = 1;
                while (Math.max(options.outWidth, options.outHeight) / sample > 2200) sample *= 2;
                options.inSampleSize = sample;
                options.inJustDecodeBounds = false;
                android.graphics.Bitmap bitmap =
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (bitmap == null) throw new IOException("Image decode failed");
                main.post(
                    () -> {
                      if (!running || !active || ticket != generation) return;
                      cachedImage = bitmap;
                      cachedImageUrl = url;
                      renderImagePopup(data, ticket, bitmap);
                    });
              } catch (Exception e) {
                if (running && ticket == generation)
                  host.status("Image unavailable: " + e.getClass().getSimpleName(), true);
              } finally {
                if (connection != null) connection.disconnect();
              }
            },
            "KS-Extras-image");
    imageWorker.start();
  }

  private void renderImagePopup(
      Map<String, Object> data, long ticket, android.graphics.Bitmap bitmap) {
    if (!running || !active || ticket != generation) return;
    popupKind = "image";
    imageWidth = bitmap.getWidth();
    imageHeight = bitmap.getHeight();
    showSurface(
        "popup",
        OverlaySpec.at(OverlaySpec.CENTER).touchable(false).closeOnBack(false).onTop(true),
        new OverlayFactory() {
          public View create(Context c, KsTheme theme) {
            popupKind = "image";
            imageWidth = bitmap.getWidth();
            imageHeight = bitmap.getHeight();
            FrameLayout frame = new FrameLayout(c);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.TRANSPARENT);
            bg.setCornerRadius(theme.px(18));
            frame.setBackground(bg);
            frame.setClipToOutline(true);
            int maxW = (int) (c.getResources().getDisplayMetrics().widthPixels * .8),
                maxH = (int) (c.getResources().getDisplayMetrics().heightPixels * .8);
            double ratio = Math.min((double) maxW / imageWidth, (double) maxH / imageHeight);
            frame.setLayoutParams(
                new ViewGroup.LayoutParams(
                    (int) (imageWidth * ratio), (int) (imageHeight * ratio)));
            ImageView image = new ImageView(c);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(bitmap);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            return frame;
          }

          public void onDestroy(View view) {
            ((ImageView) ((FrameLayout) view).getChildAt(0)).setImageDrawable(null);
          }
        });
    int seconds = 30;
    try {
      seconds = Integer.parseInt(str(data.get("duration")));
    } catch (Exception ignored) {
    }
    if (seconds > 0) {
      dismiss =
          () -> {
            if (ticket == generation) finishPopup();
          };
      main.postDelayed(dismiss, Math.min(seconds, 3600) * 1000L);
    }
  }

  private long audioOwnerEpoch = 0;
  private long lastLocalPlayerCheck = 0;
  private String localPlayerStatus = "Checking local KS player";
  private String assistTvEntity = "", discoveredAssistTvEntity = "", assistTvState = "Unknown";
  private String assistEvidenceEntity = "",
      discoveredAssistEvidenceEntity = "",
      assistEvidence = "Unknown";

  private static String cleanEvidence(String value) {
    if (value.isEmpty()
        || "unavailable".equalsIgnoreCase(value)
        || "unknown".equalsIgnoreCase(value)) return "Unknown";
    return value.length() > 240 ? value.substring(0, 240) : value;
  }

  private void configureAssistEvidence() {
    String wanted = assistOwnsAudio() ? discoveredAssistEvidenceEntity : "";
    if (wanted.equals(assistEvidenceEntity)) return;
    if (!assistEvidenceEntity.isEmpty()) host.unsubscribe("ha.entity." + assistEvidenceEntity);
    assistEvidenceEntity = wanted;
    assistEvidence = "Unknown";
    if (wanted.isEmpty()) return;
    final String entity = wanted;
    final long epoch = audioOwnerEpoch;
    host.subscribe("ha.entity." + entity);
    host.executeCommand(
        "getHaEntityState",
        m("entityId", entity),
        (ok, data, error) ->
            main.post(
                () -> {
                  if (!running
                      || !assistOwnsAudio()
                      || epoch != audioOwnerEpoch
                      || !entity.equals(assistEvidenceEntity)) return;
                  assistEvidence = cleanEvidence(ok ? str(map(data).get("state")) : "Unknown");
                  publishAudioOwner();
                }));
  }

  private final Map<String, String> discoveredAssistRouteEntities = new HashMap<>(),
      assistRouteEntities = new HashMap<>(),
      assistRouteStates = new HashMap<>();

  private void configureAssistRouteReadings() {
    for (String key :
        Arrays.asList("active_audio_output", "selected_audio_output", "audio_routing_fallback")) {
      String wanted = assistOwnsAudio() ? discoveredAssistRouteEntities.getOrDefault(key, "") : "";
      String old = assistRouteEntities.getOrDefault(key, "");
      if (wanted.equals(old)) continue;
      if (!old.isEmpty()) host.unsubscribe("ha.entity." + old);
      assistRouteEntities.put(key, wanted);
      assistRouteStates.put(key, "Unknown");
      if (wanted.isEmpty()) continue;
      final String entity = wanted;
      final long epoch = audioOwnerEpoch;
      host.subscribe("ha.entity." + entity);
      host.executeCommand(
          "getHaEntityState",
          m("entityId", entity),
          (ok, data, error) ->
              main.post(
                  () -> {
                    if (!running
                        || !assistOwnsAudio()
                        || epoch != audioOwnerEpoch
                        || !entity.equals(assistRouteEntities.get(key))) return;
                    assistRouteStates.put(
                        key, cleanEvidence(ok ? str(map(data).get("state")) : "Unknown"));
                    publishAudioOwner();
                  }));
    }
  }

  private void configureAssistTvState() {
    String wanted = assistOwnsAudio() ? setting("assistTvStateEntity") : "";
    if (assistOwnsAudio() && wanted.isEmpty()) wanted = discoveredAssistTvEntity;
    if (!wanted.matches("sensor\\.[a-z0-9_]+")) wanted = "";
    if (wanted.equals(assistTvEntity)) return;
    if (!assistTvEntity.isEmpty()) host.unsubscribe("ha.entity." + assistTvEntity);
    assistTvEntity = wanted;
    assistTvState = "Unknown";
    if (!wanted.isEmpty()) {
      final String entity = wanted;
      final long epoch = audioOwnerEpoch;
      host.subscribe("ha.entity." + entity);
      host.executeCommand(
          "getHaEntityState",
          m("entityId", entity),
          (ok, data, error) ->
              main.post(
                  () -> {
                    if (!running
                        || !assistOwnsAudio()
                        || epoch != audioOwnerEpoch
                        || !entity.equals(assistTvEntity)) return;
                    assistTvState =
                        Routing.assistTvState(ok ? str(map(data).get("state")) : "Unknown");
                    publishAudioOwner();
                  }));
    }
    publishAudioOwner();
  }

  private void checkLocalPlayer() {
    lastLocalPlayerCheck = System.currentTimeMillis();
    final long epoch = audioOwnerEpoch;
    host.executeCommand(
        "getSendspinPlayer",
        m(),
        (ok, data, error) ->
            main.post(
                () -> {
                  if (!running || !assistOwnsAudio() || epoch != audioOwnerEpoch) return;
                  localPlayerStatus =
                      !ok
                          ? "Unknown: could not read local player"
                          : Boolean.TRUE.equals(map(data).get("enabled"))
                              ? "Disable local KS Sendspin: FireTV Assist owns sound"
                              : "Disabled: FireTV Assist owns sound";
                  publishAudioOwner();
                }));
  }

  private void publishAudioOwner() {
    if (!isTv()) return;
    scheduleMusicDashboard();
    diagnosticUpdates.put(
        "audio_owner",
        "Audio owner",
        assistOwnsAudio()
            ? "FireTV Assist"
            : "Native device audio; external audio integration off");
    if (!assistOwnsAudio()) {
      diagnosticUpdates.put("tv_power", "Detected TV state", "Unknown");
      diagnosticUpdates.put("tv_evidence", "TV state evidence", "External audio integration off");
      diagnosticUpdates.put("active_output", "Active audio output", "Unknown");
      diagnosticUpdates.put("selected_output", "Selected audio output", "Unknown");
      diagnosticUpdates.put("audio_fallback", "Audio routing fallback", "Unknown");
      diagnosticUpdates.put(
          "reply_route", "Spoken reply route", "Native device audio configuration");
      return;
    }
    diagnosticUpdates.put("tv_power", "Detected TV state", assistTvState);
    diagnosticUpdates.put("tv_evidence", "TV state evidence", assistEvidence);
    diagnosticUpdates.put(
        "active_output",
        "Active audio output",
        assistRouteStates.getOrDefault("active_audio_output", "Unknown"));
    diagnosticUpdates.put(
        "selected_output",
        "Selected audio output",
        assistRouteStates.getOrDefault("selected_audio_output", "Unknown"));
    diagnosticUpdates.put(
        "audio_fallback",
        "Audio routing fallback",
        assistRouteStates.getOrDefault("audio_routing_fallback", "Unknown"));
    diagnosticUpdates.put(
        "assist_tv_sensor",
        "Assist TV state sensor",
        assistTvEntity.isEmpty() ? "Not discovered: Unknown" : assistTvEntity);
    diagnosticUpdates.put("reply_route", "Spoken reply route", "Managed by FireTV Assist");
    diagnosticUpdates.put("sendspin_audio", "KS Sendspin audio", localPlayerStatus);
  }

  private String microphoneDevice = "", displayDevice = "", assistantEntity = "", replyBaseUrl = "";
  private final DiscoveryLease routingDiscovery = new DiscoveryLease();
  private final Runnable monitor =
      new Runnable() {
        public void run() {
          if (!running) return;
          long now = System.currentTimeMillis();
          if (routingDiscovery.due(android.os.SystemClock.uptimeMillis())) discoverRouting();
          if (!isTv() && musicDuck != null) musicDuck.recover();
          publishOverlayInitialization();
          if (isTv()) {
            updateKeepAwake();
            if (appContext == null)
              host.status(
                  "Open KS once to initialize TV overlays after enabling or updating", true);
            if (assistOwnsAudio() && now - lastLocalPlayerCheck >= 10000) checkLocalPlayer();
            publishAudioOwner();
          }
          main.postDelayed(this, 3000);
        }
      };

  private void publishOverlayInitialization() {
    if(!running||diagnosticUpdates==null||overlayInitialization==null)return;
    if(!isTv()) {
      diagnosticUpdates.remove("overlay_initialization");
      if(overlayNeedsInitialization!=null){host.removeBinarySensor("overlay_initialization_needed");overlayNeedsInitialization=null;}
      return;
    }
    boolean needed=appContext==null||windows==null;
    String state=needed?"needs_initialization":
        android.provider.Settings.canDrawOverlays(appContext)?"ready":"permission_required";
    diagnosticUpdates.put("overlay_initialization","Overlay initialization",state);
    if(!Boolean.valueOf(needed).equals(overlayNeedsInitialization)) {
      host.publishBinarySensor("overlay_initialization_needed","Overlay initialization needed","problem",needed);
      overlayNeedsInitialization=needed;
    }
    boolean enabled=Boolean.TRUE.equals(settings.get("haOverlayRecovery"))&&flag("runInBackground")&&!setting("satellite").isEmpty();
    if(!overlayInitialization.due(android.os.SystemClock.uptimeMillis(),enabled,state))return;
    host.haCall(m("type","fire_event","event_type","ks_overlay_initialization","event_data",
        m("plugin_id","echo-mic-fire-tv-overlays","plugin_version",PluginVersion.VERSION,"satellite",setting("satellite"),
          "session_id",overlaySession,"state",state,"issued_at",java.time.Instant.now().toString())),
        (ok,data,error)->{if(!ok&&running)host.log("Overlay recovery event could not reach HA; will retry on next health interval");});
  }

  private void discoverRouting() {
    if (running && discoveryTask != null) discoveryTask.request();
  }

  private void performDiscovery() {
    if (!running) return;
    final String microphone = setting("satellite"), display = setting("displayEntity");
    final long epoch = routingDiscovery.begin(
        android.os.SystemClock.uptimeMillis(), microphone + "|" + display);
    if (epoch == 0) return;
    host.executeCommand(
        "getDashboardState",
        m(),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (!running || !routingDiscovery.current(epoch)) return;
                  Map<String, Object> state = map(result);
                  String base = str(state.get("homeAssistantUrl"));
                  if (base.isEmpty()) base = str(state.get("currentUrl"));
                  try {
                    java.net.URI uri = new java.net.URI(base);
                    if (Arrays.asList("http", "https").contains(uri.getScheme())
                        && uri.getUserInfo() == null) replyBaseUrl = base;
                  } catch (Exception ignored) {
                  }
                }));

    String template =
        "{% set mic="
            + JSONObject.quote(microphone)
            + " %}{% set display="
            + JSONObject.quote(display)
            + " %}{% set device=device_id(mic) %}{{"
            + " {'microphone':mic,'device':device,'display':device_id(display) if display else '',"
            + " 'attempt':" + epoch + ", 'entities':device_entities(device) if device else []} | to_json }}";
    host.haUnsubscribe("routing");
    host.haSubscribe(
        "routing",
        m("type", "render_template", "template", template),
        (ok, result, error) ->
            main.post(
                () -> {
                  if (!running || !routingDiscovery.current(epoch)) return;
                  if (!ok) {
                    routingDiscovery.result(epoch, false);
                    host.status("Microphone discovery will retry: " + error, true);
                  }
                }));
  }

  private void acceptRouting(Map<String, Object> payload) {
    if (!"event".equals(payload.get("type"))) return;
    try {
      JSONObject result =
          (map(payload.get("event")).get("result") instanceof Map
              ? new JSONObject(map(map(payload.get("event")).get("result")))
              : new JSONObject(str(map(payload.get("event")).get("result"))));
      if (!setting("satellite").equals(result.optString("microphone"))) return;
      long attempt = result.optLong("attempt", 0);
      if (!routingDiscovery.current(attempt)) return;
      microphoneDevice = result.optString("device", "");
      displayDevice = result.optString("display", "");
      assistantEntity = "";
      String nativeEntity = "";
      discoveredAssistTvEntity = "";
      discoveredAssistEvidenceEntity = "";
      discoveredAssistRouteEntities.clear();
      JSONArray entities = result.optJSONArray("entities");
      if (entities == null) entities = new JSONArray();
      for (int i = 0; i < entities.length(); i++) {
        String entity = entities.optString(i);
        if (entity.startsWith("binary_sensor.") && entity.endsWith("_native_voice_interaction")) nativeEntity = entity;
        for (String key :
            Arrays.asList("active_audio_output", "selected_audio_output", "audio_routing_fallback"))
          if (entity.startsWith("sensor.") && entity.endsWith("_" + key))
            discoveredAssistRouteEntities.put(key, entity);
        if (entity.startsWith("sensor.") && entity.endsWith("_tv_state_evidence"))
          discoveredAssistEvidenceEntity = entity;
        if (entity.startsWith("sensor.") && entity.endsWith("_detected_tv_state"))
          discoveredAssistTvEntity = entity;
        if (entity.startsWith("select.") && entity.endsWith("_assistant")) assistantEntity = entity;
      }
      routingDiscovery.result(attempt, !microphoneDevice.isEmpty() && !assistantEntity.isEmpty()
          && (setting("displayEntity").isEmpty() || !displayDevice.isEmpty()));
      configureNativeInteraction(nativeEntity);
      configureAssistTvState();
      configureAssistEvidence();
      configureAssistRouteReadings();
      diagnosticUpdates.put(
          "microphone",
          "Assist microphone",
          setting("satellite").isEmpty() ? "Not selected" : setting("satellite"));
      diagnosticUpdates.put(
          "assistant",
          "Discovered assistant",
          assistantEntity.isEmpty() ? "Not found" : assistantEntity);
      host.status(
          assistantEntity.isEmpty()
              ? "Choose an Assist microphone with an Assistant selector"
              : "Assist microphone connected",
          assistantEntity.isEmpty());
      if (!isTv())
        diagnosticUpdates.put(
            "reply_route",
            "Spoken reply route",
            replyEnabled() ? "This display" : "Microphone device");
    } catch (Exception e) {
      host.status(
          "Microphone discovery failed: " + e.getClass().getSimpleName() + ": " + e.getMessage(),
          true);
    }
  }

  private void releaseKeepAwake() {
    if (displayWakeLock != null) {
      if (displayWakeLock.isHeld()) displayWakeLock.release();
      displayWakeLock = null;
    }
  }

  private void publishSleepProtection() {
    if (!running || diagnosticUpdates == null || !isTv() || appContext == null) return;
    try {
      int sleep =
          android.provider.Settings.Secure.getInt(
              appContext.getContentResolver(), "sleep_timeout", -1);
      int screen =
          android.provider.Settings.System.getInt(
              appContext.getContentResolver(), "screen_off_timeout", -1);
      boolean held = displayWakeLock != null && displayWakeLock.isHeld();
      String value =
          (held ? "Wake lock held" : "Wake lock off")
              + "; Fire OS sleep timer "
              + (sleep == 0
                  ? "disabled by device setting"
                  : sleep < 0 ? "unknown" : (sleep / 60000) + " min")
              + "; screen timeout "
              + (screen == Integer.MAX_VALUE
                  ? "extended by device setting"
                  : screen < 0 ? "unknown" : (screen / 60000) + " min");
      diagnosticUpdates.put("sleep_protection", "Sleep protection", value);
    } catch (RuntimeException e) {
      diagnosticUpdates.put(
          "sleep_protection", "Sleep protection", "System timeout readings unavailable");
    }
  }

  private void updateKeepAwake() {
    if (!running || !isTv() || !Boolean.TRUE.equals(settings.get("preventSleep"))) {
      releaseKeepAwake();
      publishSleepProtection();
      return;
    }
    if (appContext == null) return;
    try {
      if (displayWakeLock == null) {
        android.os.PowerManager power =
            (android.os.PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
        displayWakeLock =
            power.newWakeLock(
                android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "KS:EchoMicFireTvOverlaysDisplay");
        displayWakeLock.setReferenceCounted(false);
      }
      long now = android.os.SystemClock.elapsedRealtime();
      if (!displayWakeLock.isHeld() || now - wakeLockRefreshed >= 300000) {
        displayWakeLock.acquire(600000);
        wakeLockRefreshed = now;
      }
      publishSleepProtection();
    } catch (RuntimeException e) {
      host.status("Prevent sleep unavailable: " + e.getMessage(), true);
    }
  }
}
