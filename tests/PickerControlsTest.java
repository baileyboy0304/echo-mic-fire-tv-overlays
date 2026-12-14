package io.github.baileyboy0304.ksextras;
import java.util.*;
import java.lang.reflect.*;
import me.jxl.kiosk.plugins.PluginHost;
import android.os.Handler;

public final class PickerControlsTest {
  static Map<String,Object> state, sent;
  static Map<String,Map<String,Object>> overrides=new HashMap<>();
  static boolean serviceOk=true, readOk=true, failed;
  static String message, actionPath, readFailEntity;
  static List<Map<String,Object>> serviceCalls=new ArrayList<>();
  static PickerModel.Tile tile(Object... values) {
    return PickerModel.tiles(Collections.singletonList(PickerControls.map(values))).get(0);
  }
  static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
  static void run(PickerControls c,PickerModel.Tile t) {sent=null;message=null;c.execute(t,(m,e)->{message=m;failed=e;});}
  public static void main(String[] args)throws Exception {
    PluginHost host=(PluginHost)Proxy.newProxyInstance(PluginHost.class.getClassLoader(),new Class[]{PluginHost.class},(p,m,a)->{
      if(m.getName().equals("executeCommand"))((PluginHost.CommandCallback)a[2]).onResult(readOk&&!Objects.equals(readFailEntity,((Map<?,?>)a[1]).get("entityId")),overrides.getOrDefault(((Map<?,?>)a[1]).get("entityId"),state),"offline");
      if(m.getName().equals("haCall")){sent=(Map<String,Object>)a[0];serviceCalls.add(sent);((PluginHost.CommandCallback)a[1]).onResult(serviceOk,null,serviceOk?null:"connection failed");}
      if(m.getName().equals("runAction")){actionPath=(String)a[0];((PluginHost.CommandCallback)a[1]).onResult(true,null,null);}
      return null;
    });
    PickerControls c=new PickerControls(host,new Handler());
    Field rooms=PickerControls.class.getDeclaredField("rooms");rooms.setAccessible(true);((Set<String>)rooms.get(c)).add("climate.room");
    Field units=PickerControls.class.getDeclaredField("celsius");units.setAccessible(true);units.set(c,true);
    state=PickerControls.map("status","available","state","off");
    run(c,tile("kind","Light","lightEntity","light.lamp"));
    check(sent.get("domain").equals("light")&&sent.get("service").equals("turn_on"),"Toggle off light turns on");
    state.put("state","on");run(c,tile("kind","Light","lightEntity","switch.lamp"));
    check(sent.get("domain").equals("switch")&&sent.get("service").equals("turn_off"),"Lamp switch toggles through switch domain");
    run(c,tile("kind","Light","lightEntity","light.lamp","lightAction","On"));
    check(sent.get("service").equals("turn_on"),"Explicit On remains idempotent");
    state.put("status","unavailable");run(c,tile("kind","Light","lightEntity","light.lamp"));
    check(sent==null&&failed,"Unavailable device never receives service");
    state=PickerControls.map("status","available","state","heat","attributes",PickerControls.map("current_temperature",18.3,"min_temp",5,"max_temp",30,"target_temp_step",0.5));
    PickerModel.Tile heat=tile("kind","Heating","roomEntity","climate.room","boostMinutes","120");
    run(c,heat);Map<?,?> values=(Map<?,?>)sent.get("service_data");
    check(sent.get("domain").equals("velair")&&sent.get("service").equals("boost"),"Velair owns boost timer");
    check(values.get("temperature").equals(20.5)&&values.get("duration_minutes").equals(120)&&values.get("entity_id").equals("climate.room"),"Measured plus2, rounded target and chosen duration/room");
    serviceOk=false;run(c,heat);check(failed&&message.contains("failed"),"HA errors aren't reported as success");serviceOk=true;
    units.set(c,false);run(c,heat);check(sent==null&&failed,"Do not interpret Fahrenheit as Celsius");units.set(c,true);
    state.put("attributes",PickerControls.map("current_temperature","unknown"));run(c,heat);check(sent==null&&failed,"Missing temperature never sends boost");
    run(c,tile("kind","Heating","roomEntity","climate.room","heatAction","Cancel boost"));
    check(sent.get("service").equals("cancel_boost")&&((Map<?,?>)sent.get("service_data")).size()==1,"Cancellation does not need a temperature or write a target");
    run(c,tile("kind","Heating","roomEntity","climate.boiler"));check(sent==null&&failed,"Only discovered room thermostats can boost");
    state=PickerControls.map("status","available","state","on","attributes",PickerControls.map("supported_color_modes",Arrays.asList("brightness"),"brightness",128));
    c.dim(tile("kind","Light","lightEntity","light.lamp"),1,(m,e)->{message=m;failed=e;});
    check(((Map<?,?>)sent.get("service_data")).get("brightness_step_pct").equals(10),"Up uses HA brightness step +10%");
    c.dimTo(tile("kind","Light","lightEntity","light.lamp"),80,(m,e)->failed=e);
    check(((Map<?,?>)sent.get("service_data")).get("brightness_pct").equals(80),"Coalesced brightness applies final absolute target");
    c.dimTo(tile("kind","Light","lightEntity","light.lamp"),150,(m,e)->failed=e);
    check(((Map<?,?>)sent.get("service_data")).get("brightness_pct").equals(100),"Absolute brightness clamps at100");
    c.dimTo(tile("kind","Light","lightEntity","light.lamp"),0,(m,e)->failed=e);
    check(sent.get("service").equals("turn_off"),"Zero brightness turns off");
    final PickerState[] visual={null};
    c.read(tile("kind","Light","lightEntity","light.lamp"),new PickerControls.Result(){public void done(String m,boolean e){}public void state(PickerState s){visual[0]=s;}});
    check(visual[0].on&&visual[0].dimmable&&visual[0].brightness==50,"Confirmed light state drives filled bulb and percentage");
    check(visual[0].brightness(0).on==false&&visual[0].brightness(110).brightness==100,"Immediate visual boundaries agree with service targets");
    state.put("state","off");sent=null;c.dim(tile("kind","Light","lightEntity","light.lamp"),-1,(m,e)->{});check(sent==null,"Down never turns an off light on");
    c.dim(tile("kind","Light","lightEntity","light.lamp"),1,(m,e)->{});check(((Map<?,?>)sent.get("service_data")).get("brightness_pct").equals(10),"Up from off starts at10%");
    state.put("attributes",PickerControls.map("supported_color_modes",Arrays.asList("onoff")));sent=null;c.dim(tile("kind","Light","lightEntity","light.lamp"),1,(m,e)->failed=e);check(sent==null&&failed,"Non-dimmable light rejected");
    run(c,tile("kind","Device","deviceEntity","switch.bed","deviceAction","Off"));check(sent.get("domain").equals("switch")&&sent.get("service").equals("turn_off"),"Device switch Off uses proper domain/action");
    state=PickerControls.map("status","available","state","heat","attributes",PickerControls.map("current_temperature",18.3,"min_temp",5,"max_temp",30,"target_temp_step",0.5));
    ((Set<String>)rooms.get(c)).add("climate.room2");
    PickerModel.Tile group=tile("kind","Heating","heatingRooms",Arrays.asList(PickerControls.map("entity","climate.room"),PickerControls.map("entity","climate.room2")),"boostMinutes","180");
    serviceCalls.clear();run(c,group);check(serviceCalls.size()==2&&message.contains("2 rooms"),"All rooms receive selected duration");
    readFailEntity="climate.room2";serviceCalls.clear();run(c,group);check(serviceCalls.isEmpty()&&failed,"Preflight validates every room before changing any");readFailEntity=null;
    Field sensors=PickerControls.class.getDeclaredField("boostSensors");sensors.setAccessible(true);
    Map<String,String> sensorMap=(Map<String,String>)sensors.get(c);sensorMap.put("climate.room","sensor.boost1");sensorMap.put("climate.room2","sensor.boost2");
    overrides.put("sensor.boost1",PickerControls.map("status","available","state","none"));overrides.put("sensor.boost2",PickerControls.map("status","available","state","none"));
    PickerControls.Result capture=new PickerControls.Result(){public void done(String m,boolean e){}public void state(PickerState s){visual[0]=s;}};
    c.read(group,capture);check(visual[0].on&&visual[0].boosts==0&&visual[0].text(group).equals("↑ to boost"),"Heat mode without a Velair override is not a boost and shows no duration");
    overrides.get("sensor.boost1").put("state","boost");c.read(group,capture);check(visual[0].boosts==1&&visual[0].text(group).equals("Boost active · 1/2 rooms"),"Only confirmed boosted rooms count");
    overrides.get("sensor.boost2").put("status","unavailable");c.read(group,capture);check(visual[0].boosts==-1&&visual[0].text(group).equals("Boost status unknown"),"Missing override state never implies no boost");
    overrides.clear();sensorMap.clear();c.read(group,capture);check(visual[0].boosts==-1,"Undiscovered override sensors are unknown");
    check(PickerModel.tiles(Collections.singletonList(PickerControls.map("kind","Action","runAction",PickerControls.map("opaque",true)))).isEmpty(),"Automation/script tiles are not supported in this release");
    List<Map<String,Object>> tooMany=new ArrayList<>();for(int i=0;i<6;i++)tooMany.add(PickerControls.map("entity","climate.room"+i));
    check(PickerModel.tiles(Collections.singletonList(PickerControls.map("kind","Heating","heatingRooms",tooMany))).isEmpty(),"Heating group capped at5");
    final ArrayDeque<PluginHost.CommandCallback> pendingCalls=new ArrayDeque<>();final int[] outstanding={0},peak={0},attempts={0};
    PluginHost slow=(PluginHost)Proxy.newProxyInstance(PluginHost.class.getClassLoader(),new Class[]{PluginHost.class},(p,m,a)->{
      if(m.getName().equals("haCall")||m.getName().equals("haSubscribe")){
        if(attempts[0]++==0)throw new IllegalStateException("At most 8 KS commands may be pending");
        outstanding[0]++;peak[0]=Math.max(peak[0],outstanding[0]);pendingCalls.add((PluginHost.CommandCallback)a[a.length-1]);
      }return null;
    });
    PickerControls queued=new PickerControls(slow,new Handler());queued.refresh("");
    Method pump=PickerControls.class.getDeclaredMethod("pump");pump.setAccessible(true);pump.invoke(queued);
    while(!pendingCalls.isEmpty()){PluginHost.CommandCallback cb=pendingCalls.remove();outstanding[0]--;cb.onResult(true,Collections.emptyMap(),null);}
    check(peak[0]==1&&attempts[0]>=5,"Discovery serializes requests and recovers from host capacity refusal");queued.close();
    c.close();run(c,heat);check(sent==null&&message==null,"Stopped session cannot operate controls");
    check(PickerModel.tiles(Collections.singletonList(PickerControls.map("kind","Light","lightEntity","lock.front_door"))).isEmpty(),"Reject non-light domains");
    check(PickerModel.tiles(Collections.singletonList(PickerControls.map("kind","Heating","roomEntity","climate.room","boostMinutes","0"))).isEmpty(),"Reject invalid duration");
    check(PickerModel.boostTarget(PickerControls.map("current_temperature",29.8,"min_temp",5,"max_temp",30,"target_temp_step",0.5))==30,"Clamp target to thermostat maximum");
    System.out.println("PASS: light commands, Velair target/duration/cancellation, unavailable/error cases, Celsius and room guards, stopped session, validation");
  }
}
