// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.os.Handler;
import java.util.*;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.*;

/** Uses the host's HA session. Never stores a token or schedules heating on the Cube. */
final class PickerControls {
  interface Result { void done(String message, boolean error); default void state(PickerState state) {} }
  private final PluginHost host;
  private final Handler main;
  private boolean stopped, discovering, celsius;
  private final Map<String,String> boostSensors=new HashMap<>();
  private int discoveryEpoch;
  private final Set<String> rooms = new HashSet<>();
  private final Map<String,List<Map<String,Object>>> catalogs = new HashMap<>();
  private final Set<String> waiting = new HashSet<>();
  private final List<String> runs = new ArrayList<>();
  private final Runnable timeout = () -> finishDiscovery("Home Assistant discovery timed out. Refresh to try again.", true);
  PickerControls(PluginHost host, Handler main) { this.host = host; this.main = main; }
  private interface Request { void send(PluginHost.CommandCallback callback); }
  private static final class Work {
    final Request request; final PluginHost.CommandCallback callback;
    final long queued=System.currentTimeMillis();
    Work(Request request,PluginHost.CommandCallback callback){this.request=request;this.callback=callback;}
  }
  private final ArrayDeque<Work> requests=new ArrayDeque<>();
  private Work pending;
  private final Runnable retry=()->pump();
  private void enqueue(Request request,PluginHost.CommandCallback callback){
    if(stopped)return;requests.add(new Work(request,callback));pump();
  }
  private void pump(){
    if(stopped||pending!=null||requests.isEmpty())return;
    final Work work=requests.peek();pending=work;
    try { work.request.send((ok,data,error)->main.post(()->{
      if(stopped||pending!=work)return;
      requests.remove(work);pending=null;
      work.callback.onResult(ok,data,error);pump();
    })); } catch(RuntimeException error){
      pending=null;
      String message=String.valueOf(error.getMessage());
      if((message.contains("pending")||message.contains("Too many"))&&System.currentTimeMillis()-work.queued<15000){
        main.removeCallbacks(retry);main.postDelayed(retry,400);
      }else{requests.remove(work);work.callback.onResult(false,null,message);pump();}
    }
  }
  void haCall(Map<String,Object> args,PluginHost.CommandCallback cb){enqueue(done->host.haCall(args,done),cb);}
  void executeCommand(String name,Map<String,Object> args,PluginHost.CommandCallback cb){enqueue(done->host.executeCommand(name,args,done),cb);}
  private void haSubscribe(String key,Map<String,Object> args,PluginHost.CommandCallback cb){enqueue(done->host.haSubscribe(key,args,done),cb);}
  static Map<String,Object> map(Object... pairs) {
    Map<String,Object> m = new LinkedHashMap<>();
    for(int i=0;i<pairs.length;i+=2) m.put((String)pairs[i],pairs[i+1]); return m;
  }
  static Map<?,?> object(Object v) { return v instanceof Map ? (Map<?,?>)v : Collections.emptyMap(); }
  void refresh(String run) {
    if (stopped) return;
    if (!run.isEmpty()) runs.add(run);
    if (discovering) return;
    discovering = true; discoveryEpoch++; boostSensors.clear(); catalogs.clear(); waiting.clear(); waiting.addAll(Arrays.asList("light","switch","person","rooms","boostSensors"));
    main.postDelayed(timeout, 20000);
    haCall(map("type","get_config"),(ok,data,error) -> main.post(() -> {
      if (!stopped) celsius = ok && "°C".equals(object(object(data).get("unit_system")).get("temperature"));
    }));
    for (String domain : Arrays.asList("light","switch","person")) {
      subscribeDomain(domain,0);
    }
    // Velair's target sensors identify its managed zones. Only room thermostats appear,
    // excluding boiler/water circuits and individual radiator valves.
    String template = "{% set ns = namespace(rows=[], ids=[]) %}"
        + "{% set managed = integration_entities('velair') %}"
        + "{% set thermostats = integration_entities('versatile_thermostat') %}"
        + "{% for s in states.sensor if s.entity_id in managed %}"
        + "{% set e = s.attributes.get('entity_id','') %}"
        + "{% if e in thermostats and e not in ns.ids %}"
        + "{% set ns.ids = ns.ids + [e] %}"
        + "{% set ns.rows = ns.rows + [[e, (state_attr(e,'friendly_name') or e)[:80]]] %}"
        + "{% endif %}{% endfor %}{{ ns.rows | to_json }}";
    subscribe("rooms",template);
    subscribe("boostSensors","{% set ns=namespace(rows=[]) %}{% set managed=integration_entities('velair') %}"
        +"{% for s in states.sensor if s.entity_id in managed and 'boost' in s.attributes.get('options',[]) %}"
        +"{% set ns.rows=ns.rows+[[s.entity_id,s.entity_id]] %}{% endfor %}{{ ns.rows | to_json }}");
  }
  private void subscribeDomain(String domain,int offset) {
    String template="{% set ns = namespace(rows=[]) %}{% for s in (states."+domain+" | sort(attribute='entity_id'))["+offset+":"+(offset+100)+"] %}"
        + "{% set ns.rows = ns.rows + [[s.entity_id, s.name[:80]]] %}{% endfor %}{{ ns.rows | to_json }}";
    subscribe(domain,template);
  }
  private void subscribe(String key,String template) {
    haSubscribe("picker."+key,map("type","render_template","template",template),
        (ok,data,error) -> main.post(() -> {
          if (!stopped && discovering && !ok) finishDiscovery("Could not list controls: "+error,true);
        }));
  }
  boolean event(String event, Map<String,Object> payload) {
    if (!event.startsWith("ks.ha.subscription.picker.")) return false;
    String key = event.substring("ks.ha.subscription.picker.".length());
    if (stopped || !discovering || !waiting.contains(key)) return true;
    if (!"event".equals(payload.get("type"))) {
      if (Arrays.asList("ended","too_large","disconnected").contains(payload.get("type")))
        finishDiscovery("Home Assistant discovery unavailable. Refresh to try again.",true);
      return true;
    }
    try {
      Object raw = object(payload.get("event")).get("result");
      JSONArray rows = raw instanceof List ? new JSONArray((List<?>) raw) : new JSONArray(String.valueOf(raw));
      if("boostSensors".equals(key)){
        host.haUnsubscribe("picker."+key);List<String> ids=new ArrayList<>();
        for(int i=0;i<rows.length();i++){String id=rows.getJSONArray(i).getString(0);if(id.matches("sensor\\.[a-z0-9_]+"))ids.add(id);}
        resolveBoostSensors(ids,0,discoveryEpoch);return true;
      }
      List<Map<String,Object>> choices = new ArrayList<>();
      for (int i=0;i<rows.length();i++) {
        JSONArray row=rows.getJSONArray(i);
        String id=row.getString(0), label=row.getString(1);
        if (!id.matches("(?:light|switch|climate|person)\\.[a-z0-9_]+")) continue;
        choices.add(map("id",id,"label",label,"group","rooms".equals(key)?"Heating rooms":"light".equals(key)?"Lights":"person".equals(key)?"People":"Switches and plugs"));
      }
      choices.sort(Comparator.comparing(m -> String.valueOf(m.get("label")),String.CASE_INSENSITIVE_ORDER));
      if(catalogs.containsKey(key)) choices.addAll(catalogs.get(key));
      catalogs.put(key,choices); host.haUnsubscribe("picker."+key);
      if(!"rooms".equals(key)&&rows.length()==100&&choices.size()<1000) { subscribeDomain(key,choices.size());return true; }
      waiting.remove(key);
      publishDiscovery();
    } catch (RuntimeException | JSONException e) { finishDiscovery("Could not read control choices. Refresh to try again.",true); }
    return true;
  }
  private void resolveBoostSensors(List<String> ids,int offset,int epoch){
    if(stopped||!discovering||epoch!=discoveryEpoch)return;
    if(offset>=ids.size()){waiting.remove("boostSensors");publishDiscovery();return;}
    int end=Math.min(offset+8,ids.size());
    haCall(map("type","config/entity_registry/get_entries","entity_ids",new ArrayList<>(ids.subList(offset,end))),(ok,data,error)->main.post(()->{
      if(stopped||!discovering||epoch!=discoveryEpoch)return;
      if(ok)for(Object value:object(data).values()){
        Map<?,?> entry=object(value);String unique=PickerModel.text(entry.get("unique_id"));
        java.util.regex.Matcher match=java.util.regex.Pattern.compile("_climate_([a-z0-9_]+)_override_state$").matcher(unique);
        if("velair".equals(entry.get("platform"))&&match.find())boostSensors.put("climate."+match.group(1),PickerModel.text(entry.get("entity_id")));
      }
      resolveBoostSensors(ids,end,epoch);
    }));
  }
  private void publishDiscovery(){
if (waiting.isEmpty()) {
        List<Map<String,Object>> lights = new ArrayList<>(catalogs.get("light")); lights.addAll(catalogs.get("switch"));
        publish("pickerTiles.lightEntity",lights);
        publish("pickerTiles.deviceEntity",catalogs.get("switch"));
        publish("pickerTiles.personEntity",catalogs.get("person"));
        publish("pickerTiles.heatingRooms.entity",catalogs.get("rooms"));
        rooms.clear(); for(Map<String,Object> r:catalogs.get("rooms")) rooms.add(String.valueOf(r.get("id")));
        finishDiscovery("Found "+lights.size()+" lights/switches and "+rooms.size()+" heating rooms. Only select switches connected to lamps.",false);
      }
  }
  private void publish(String key,List<Map<String,Object>> choices) {
    try { host.setSettingChoices(key,choices); }
    catch (UnsupportedOperationException e) {
      int n=Math.min(200,choices.size()); String[] ids=new String[n],labels=new String[n];
      for(int i=0;i<n;i++){ids[i]=String.valueOf(choices.get(i).get("id"));labels[i]=String.valueOf(choices.get(i).get("label"));}
      host.setSettingChoices(key,ids,labels);
    }
  }
  private void finishDiscovery(String message,boolean error) {
    if (!discovering || stopped) return;
    discovering=false; main.removeCallbacks(timeout);
    for(String key:waiting) host.haUnsubscribe("picker."+key); waiting.clear();
    for(String run:runs) host.setupResult(run,error?"error":"success",message);
    runs.clear();
    if(error) host.status(message,true);
  }
  void read(PickerModel.Tile tile, Result result) {
    if(!Arrays.asList("Light","Device","Heating").contains(tile.kind))return;
    if("Heating".equals(tile.kind)) {readHeating(tile,0,false,false,0,false,result);return;}
    executeCommand("getHaEntityState",map("entityId",tile.entity),(ok,data,error)->main.post(()->{
      if(stopped)return;
      Map<?,?> state=object(data), attrs=object(state.get("attributes"));
      if(!ok || !"available".equals(state.get("status"))) { result.state(new PickerState(null,false,-1,""));result.done("Unavailable",true);return; }
      if("Light".equals(tile.kind)||"Device".equals(tile.kind)) {
        String value="on".equals(state.get("state"))?"On":"off".equals(state.get("state"))?"Off":"Unavailable";
        if("Light".equals(tile.kind)&&PickerModel.dimmable(attrs)) {
          if("On".equals(value)&&attrs.get("brightness") instanceof Number)value+=" · "+Math.round(((Number)attrs.get("brightness")).doubleValue()*100/255)+"%";
          value+=" · ↑↓ dim";
        }
        Boolean on="on".equals(state.get("state"))?Boolean.TRUE:"off".equals(state.get("state"))?Boolean.FALSE:null;
        int brightness=attrs.get("brightness") instanceof Number?(int)Math.round(((Number)attrs.get("brightness")).doubleValue()*100/255):-1;
        result.state(new PickerState(on,"Light".equals(tile.kind)&&PickerModel.dimmable(attrs),Boolean.FALSE.equals(on)?0:brightness,""));
        result.done(value,on==null);
      }
      else result.done(PickerModel.text(attrs.get("current_temperature"))+"° · "+("Boost".equals(tile.action)?tile.minutes+" min boost":"Cancel boost"),false);
    }));
  }
  private void readHeating(PickerModel.Tile tile,int index,boolean anyOn,boolean unknown,int boosts,boolean boostUnknown,Result result){
    if(stopped)return;
    if(index==tile.entities.size()){
      PickerState visual=new PickerState(unknown?null:anyOn,false,-1,tile.entities.size()>1?tile.entities.size()+" rooms":"",boostUnknown?-1:boosts);
      result.state(visual);result.done(visual.text(tile),unknown||boostUnknown);return;
    }
    String entity=tile.entities.get(index);
    executeCommand("getHaEntityState",map("entityId",entity),(ok,data,error)->main.post(()->{
      if(stopped)return;
      Map<?,?> state=object(data),attrs=object(state.get("attributes"));String mode=PickerModel.text(state.get("state"));
      boolean unavailable=!ok||!"available".equals(state.get("status"))||Arrays.asList("unknown","unavailable","").contains(mode);
      boolean on=!unavailable&&(!"off".equals(mode)||"heating".equals(attrs.get("hvac_action")));
      String sensor=boostSensors.get(entity);
      if(sensor==null){readHeating(tile,index+1,anyOn||on,unknown||unavailable,boosts,true,result);return;}
      executeCommand("getHaEntityState",map("entityId",sensor),(good,response,err)->main.post(()->{
        Map<?,?> override=object(response);String value=PickerModel.text(override.get("state"));
        boolean missing=!good||!"available".equals(override.get("status"))||!Arrays.asList("none","boost","paused","disabled").contains(value);
        boolean boosted=!missing&&"boost".equals(value);
        readHeating(tile,index+1,anyOn||on||boosted,unknown||unavailable,boosts+(boosted?1:0),boostUnknown||missing,result);
      }));
    }));
  }
  void dimTo(PickerModel.Tile tile,int percent,Result result){
    if(stopped)return;
    if(!"Light".equals(tile.kind)||!tile.entity.startsWith("light.")){result.done("This device does not support dimming",true);return;}
    final int target=Math.max(0,Math.min(100,percent));
    executeCommand("getHaEntityState",map("entityId",tile.entity),(ok,data,error)->main.post(()->{
      if(stopped)return;Map<?,?> state=object(data);
      if(!ok||!"available".equals(state.get("status"))||!PickerModel.dimmable(object(state.get("attributes")))||!Arrays.asList("on","off").contains(state.get("state"))){result.done("Dimming is unavailable for this light",true);return;}
      Map<String,Object> values=map("entity_id",tile.entity);if(target>0)values.put("brightness_pct",target);
      haCall(map("type","call_service","domain","light","service",target==0?"turn_off":"turn_on","service_data",values),(good,response,err)->main.post(()->{
        if(!stopped)result.done(good?(target==0?"Off":target+"% brightness"):"Dimming failed: "+err,!good);
      }));
    }));
  }
  void execute(PickerModel.Tile tile, Result result) {
    if(stopped)return;
    if("Heating".equals(tile.kind)) {
      if(!rooms.containsAll(tile.entities)||tile.entities.isEmpty()) {
        result.done("A room is not a discovered Velair heating zone. Refresh the Room choices in settings.",true);return;
      }
      prepareHeating(tile,0,new ArrayList<>(),result);return;
    }
    executeCommand("getHaEntityState",map("entityId",tile.entity),(ok,data,error)->main.post(()->{
      if(stopped)return;
      Map<?,?> state=object(data);
      if(!ok || !"available".equals(state.get("status"))) {result.done("Control unavailable; nothing sent",true);return;}
      String domain, service; Map<String,Object> values;
      if("Light".equals(tile.kind)||"Device".equals(tile.kind)) {
        if(!Arrays.asList("on","off").contains(state.get("state"))) {result.done("Light state unavailable; nothing sent",true);return;}
        domain=tile.entity.substring(0,tile.entity.indexOf('.'));
        service="Toggle".equals(tile.action)?("on".equals(state.get("state"))?"turn_off":"turn_on"):"On".equals(tile.action)?"turn_on":"turn_off";
        values=map("entity_id",tile.entity);
      } else {
        domain="velair";service="Cancel boost".equals(tile.action)?"cancel_boost":"boost";
        values=map("entity_id",tile.entity);
        if("boost".equals(service)) {
          if(!celsius){result.done("This +2°C boost requires Home Assistant temperatures in Celsius",true);return;}
          try {values.put("temperature",PickerModel.boostTarget(object(state.get("attributes"))));}
          catch(IllegalArgumentException e){result.done(e.getMessage(),true);return;}
          values.put("duration_minutes",tile.minutes);values.put("hvac_mode","heat");
        }
      }
      haCall(map("type","call_service","domain",domain,"service",service,"service_data",values),(good,response,err)->main.post(()->{
        if(stopped)return;
        result.done(good?("Light".equals(tile.kind)||"Device".equals(tile.kind)?"Command sent":"Cancel boost".equals(tile.action)?"Boost cancelled":tile.minutes+" minute boost started"):"Action failed: "+err,!good);
      }));
    }));
  }
  private void prepareHeating(PickerModel.Tile tile,int index,List<Map<String,Object>> commands,Result result) {
    if(stopped)return;
    if(index==tile.entities.size()){sendHeating(tile,commands,0,result);return;}
    String entity=tile.entities.get(index);
    executeCommand("getHaEntityState",map("entityId",entity),(ok,data,error)->main.post(()->{
      if(stopped)return;Map<?,?> state=object(data);
      if(!ok||!"available".equals(state.get("status"))){result.done("Room "+(index+1)+" unavailable; no group commands sent",true);return;}
      Map<String,Object> values=map("entity_id",entity);
      if("Boost".equals(tile.action)) {
        if(!celsius){result.done("This +2°C boost requires Celsius temperatures",true);return;}
        try {values.put("temperature",PickerModel.boostTarget(object(state.get("attributes"))));}
        catch(IllegalArgumentException e){result.done("Room "+(index+1)+": "+e.getMessage()+"; no group commands sent",true);return;}
        values.put("duration_minutes",tile.minutes);values.put("hvac_mode","heat");
      }
      commands.add(map("type","call_service","domain","velair","service","Boost".equals(tile.action)?"boost":"cancel_boost","service_data",values));
      prepareHeating(tile,index+1,commands,result);
    }));
  }
  private void sendHeating(PickerModel.Tile tile,List<Map<String,Object>> commands,int index,Result result) {
    if(stopped)return;
    if(index==commands.size()){result.done(("Boost".equals(tile.action)?tile.minutes+" minute boost started":"Boost cancelled")+" · "+index+" room"+(index==1?"":"s"),false);return;}
    haCall(commands.get(index),(ok,data,error)->main.post(()->{
      if(stopped)return;
      if(!ok){result.done("Applied to "+index+" of "+commands.size()+" rooms; room "+(index+1)+" failed: "+error+". Remaining rooms unchanged.",true);return;}
      sendHeating(tile,commands,index+1,result);
    }));
  }
  void dim(PickerModel.Tile tile,int direction,Result result) {
    if(stopped)return;
    if(!"Light".equals(tile.kind)||!tile.entity.startsWith("light.")){result.done("This device does not support dimming",true);return;}
    executeCommand("getHaEntityState",map("entityId",tile.entity),(ok,data,error)->main.post(()->{
      if(stopped)return;
      Map<?,?> state=object(data),attrs=object(state.get("attributes"));
      if(!ok||!"available".equals(state.get("status"))||!PickerModel.dimmable(attrs)){result.done("Dimming is unavailable for this light",true);return;}
      // Lowering an off light must never turn it on. Raise starts at 10%.
      if("off".equals(state.get("state"))&&direction<0){result.done("Already off",false);return;}
      Map<String,Object> values=map("entity_id",tile.entity);
      if("off".equals(state.get("state")))values.put("brightness_pct",10);
      else if("on".equals(state.get("state")))values.put("brightness_step_pct",direction>0?10:-10);
      else {result.done("Light state unavailable; nothing sent",true);return;}
      haCall(map("type","call_service","domain","light","service","turn_on","service_data",values),(good,response,err)->main.post(()->{
        if(!stopped)result.done(good?(direction>0?"Brightness up":"Brightness down"):"Dimming failed: "+err,!good);
      }));
    }));
  }
  void close(){stopped=true;requests.clear();pending=null;main.removeCallbacks(retry);main.removeCallbacks(timeout);runs.clear();waiting.clear();}
}
