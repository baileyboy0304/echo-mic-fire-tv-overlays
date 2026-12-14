// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.os.Handler;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.*;

/** HA-file transfers from the normal KS settings page, using the host's session. */
final class PickerSettingsTransfer implements AutoCloseable {
  private final PluginHost host;
  private final Handler main;
  private final PickerStorage storage;
  private final Supplier<Map<String,Object>> current;
  private final Consumer<Map<String,Object>> apply;
  private final ExecutorService worker=Executors.newSingleThreadExecutor();
  private volatile boolean closed;
  private boolean busy;
  private boolean filenameBusy;
  private String displayedFilename="";
  private long lastRefresh;
  private String listedMethod="",pendingRun="",pendingName="",pendingMethod="",pendingBefore="";
  private JSONObject pending;

  PickerSettingsTransfer(PluginHost host,Handler main,PickerControls controls,Supplier<Map<String,Object>> current,Consumer<Map<String,Object>> apply){
    this.host=host;this.main=main;this.storage=new PickerStorage(controls,main);this.current=current;this.apply=apply;
    host.setSettingChoicesEnabled("pickerSaveFilename",false);
  }
  private void showFilename(String device){
    if(closed)return;
    String name=PickerStorage.filename(device);
    host.setSettingChoices("pickerSaveFilename",Collections.singletonList(PickerControls.map("id",name,"label",name,"icon","mdi:file-document-outline")));
    if(!name.equals(displayedFilename)){
      Map<String,Object> patch=PickerControls.map("pickerSaveFilename",name);
      // Display metadata only: do not reconfigure overlays or HA subscriptions.
      host.updateSettings(patch);displayedFilename=name;
    }
  }
  private void refreshFilename(){
    if(closed||filenameBusy)return;filenameBusy=true;
    worker.execute(()->{
      try{String name=storage.deviceName();main.post(()->{filenameBusy=false;showFilename(name);});}
      catch(Exception e){main.post(()->{filenameBusy=false;});}
    });
  }
  private static JSONObject export(Map<String,Object> values,String device)throws Exception{
    JSONObject saved=new JSONObject(values);
    JSONObject file=new JSONObject().put("format","ks-quick-controls").put("version",1)
        .put("deviceName",device).put("filename",PickerStorage.filename(device))
        .put("settings",new JSONObject().put("pickerTitle",saved.optString("pickerTitle","Quick controls"))
          .put("pickerTiles",saved.optJSONArray("pickerTiles")==null?new JSONArray():saved.getJSONArray("pickerTiles")));
    PickerTransfer.validate(file);return file;
  }
  private String method(){return String.valueOf(current.get().getOrDefault("pickerStorageMethod","File Editor"));}
  private String selected(){return String.valueOf(current.get().getOrDefault("pickerSavedConfig",""));}
  private String fingerprint()throws Exception{return export(current.get(),"snapshot").getJSONObject("settings").toString();}
  private boolean alive(String run,String message){return !closed&&(run.isEmpty()||host.setupResult(run,"running",message));}
  private void done(String run,String message,boolean error){if(!closed&&!run.isEmpty())host.setupResult(run,error?"error":"success",message);}
  private void failed(String run,Exception e){done(run,e instanceof java.io.IOException||e instanceof IllegalArgumentException?e.getMessage():"Could not transfer this picker. Check the selected add-on and try again.",true);}
  private boolean begin(String run){
    if(closed)return false;
    if(busy||pending!=null){done(run,"A picker transfer is already in progress. Finish or cancel it first.",true);return false;}
    busy=true;return true;
  }
  private void publish(JSONObject result)throws Exception{
    JSONArray files=result.getJSONArray("files");List<Map<String,Object>> choices=new ArrayList<>();
    for(int i=0;i<files.length()&&i<2000;i++){String name=files.getString(i);choices.add(PickerControls.map("id",name,"label",name.substring(0,name.length()-5),"detail",name,"icon","mdi:view-dashboard"));}
    host.setSettingChoices("pickerSavedConfig",choices);lastRefresh=System.currentTimeMillis();listedMethod=result.getString("method");
  }
  void refresh(String run){
    if(!begin(run))return;String backend=method();
    if(!alive(run,"Reading saved pickers…")){busy=false;return;}
    worker.execute(()->{
      try{JSONObject result=storage.operate("list",backend,"",null);main.post(()->{
        busy=false;if(!alive(run,"Reading saved pickers…"))return;
        if(!backend.equals(method())){done(run,"Storage choice changed. Refresh the list again.",true);return;}
        try{publish(result);done(run,result.getJSONArray("files").length()+" saved pickers found.",false);}catch(Exception e){failed(run,e);}
      });}catch(Exception e){main.post(()->{busy=false;failed(run,e);});}
    });
  }
  private void save(String run){
    if(!begin(run))return;String backend=method();Map<String,Object> snapshot=new HashMap<>(current.get());
    if(!alive(run,"Saving picker…")){busy=false;return;}
    worker.execute(()->{
      try{String device=storage.deviceName();JSONObject file=export(snapshot,device);
        main.post(()->showFilename(device));
        if(!alive(run,"Saving "+PickerStorage.filename(device)+"…")){main.post(()->busy=false);return;}
        JSONObject result=storage.operate("save",backend,"",file);
        // Saving has succeeded even if a subsequent directory refresh fails.
        JSONObject listing=null;try{listing=storage.operate("list",backend,"",null);}catch(Exception ignored){}
        final JSONObject files=listing;
        main.post(()->{busy=false;if(closed)return;try{
          if(files!=null&&backend.equals(method()))publish(files);
          done(run,"Saved "+result.getString("filename")+" to Home Assistant.",false);
        }catch(Exception e){failed(run,e);}});
      }catch(Exception e){main.post(()->{busy=false;failed(run,e);});}
    });
  }
  private void load(String run){
    String name=selected();if(name.isEmpty()){done(run,"Choose a saved picker first.",true);return;}
    if(!begin(run))return;String backend=method();final String before;
    try{before=fingerprint();}catch(Exception e){busy=false;failed(run,e);return;}
    if(!alive(run,"Reading "+name+"…")){busy=false;return;}
    worker.execute(()->{
      try{JSONObject file=storage.operate("load",backend,name,null);JSONObject values=PickerTransfer.validate(file);
        main.post(()->{busy=false;if(!alive(run,"Picker ready to load"))return;
          try{
            if(!backend.equals(method())||!name.equals(selected())||!before.equals(fingerprint())){done(run,"Selection or picker changed. Choose Load picker again.",true);return;}
            pending=values;pendingRun=run;pendingName=name;pendingMethod=backend;pendingBefore=before;
            String preview=values.getString("pickerTitle")+" · "+values.getJSONArray("pickerTiles").length()+" tiles\n\nReplace this unit’s picker with "+name+"? Other device settings stay as they are. Save your current picker first if you want to keep it.";
            if(!host.confirmSetup(run,"Load saved picker",preview,"Load picker"))clearPending();
          }catch(Exception e){clearPending();failed(run,e);}
        });
      }catch(Exception e){main.post(()->{busy=false;failed(run,e);});}
    });
  }
  private void clearPending(){pending=null;pendingRun="";pendingName="";pendingMethod="";pendingBefore="";}
  private void whenReady(String run,Runnable task,int attempts){
    if(!alive(run,"Preparing picker transfer…"))return;
    if(pending!=null){done(run,"Finish or cancel the open load preview first.",true);return;}
    if(!busy){task.run();return;}
    if(attempts>=160){done(run,"The previous transfer has not finished. Try again shortly.",true);return;}
    main.postDelayed(()->whenReady(run,task,attempts+1),250);
  }
  @SuppressWarnings("unchecked")
  private void confirmed(String run,boolean accepted){
    if(pending==null||!run.equals(pendingRun))return;
    try{
      if(!accepted){done(run,"Load cancelled. Current picker kept.",false);return;}
      if(!pendingMethod.equals(method())||!pendingName.equals(selected())||!pendingBefore.equals(fingerprint())){done(run,"Picker changed while the preview was open. Load again to review it.",true);return;}
      if(!alive(run,"Applying saved picker…"))return;
      Map<String,Object> values=(Map<String,Object>)PickerTransfer.convert(pending);
      // No action-typed fields remain in pickerTiles. KS validates this patch synchronously.
      host.updateSettings(values);apply.accept(values);
      done(run,"Loaded "+pendingName+". The picker title and tiles have been updated.",false);
    }catch(Exception e){failed(run,e);}finally{clearPending();}
  }
  boolean event(String event,Map<String,Object> p){
    String run=String.valueOf(p.getOrDefault("run",""));
    if(event.equals("settings.page")&&Boolean.TRUE.equals(p.get("open"))&&"FireTV".equals(current.get().get("deviceType")))refreshFilename();
    if(event.equals("settings.cancel")&&run.equals(pendingRun)){clearPending();return true;}
    if(event.equals("settings.confirm")&&run.equals(pendingRun)){confirmed(run,Boolean.TRUE.equals(p.get("accepted")));return true;}
    if(event.equals("settings.choices")&&"pickerSavedConfig".equals(p.get("key"))){whenReady(run,()->refresh(run),0);return true;}
    if(event.equals("settings.button")){
      if("pickerSave".equals(p.get("id"))){whenReady(run,()->save(run),0);return true;}
      if("pickerLoad".equals(p.get("id"))){whenReady(run,()->load(run),0);return true;}
    }
    if(event.equals("settings.page")&&Boolean.TRUE.equals(p.get("open"))&&"FireTV".equals(current.get().get("deviceType"))
        &&(!method().equals(listedMethod)||System.currentTimeMillis()-lastRefresh>30000))refresh("");
    return false;
  }
  void settingsChanged(){
    if(!method().equals(listedMethod)){lastRefresh=0;host.setSettingChoices("pickerSavedConfig",Collections.emptyList());}
  }
  public void close(){closed=true;clearPending();worker.shutdownNow();}
}
