// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import java.util.*;

/** Pure configuration/navigation model; shared by the remote view and offline tests. */
public final class PickerModel {
  public static final int LIMIT = 16;
  public static final class Tile {
    public final String label, path, icon, kind, entity, action;
    public final int minutes, sourceIndex;
    public final List<String> entities;
    Tile(String label, String path, String icon, String kind, String entity, String action, int minutes, int sourceIndex,List<String> entities) {
      this.label = label; this.path = path; this.icon = icon;
      this.kind = kind; this.entity = entity; this.action = action; this.minutes = minutes; this.sourceIndex=sourceIndex;
      this.entities=Collections.unmodifiableList(new ArrayList<>(entities));
    }
    public Tile heatingOption(int minutes) {return new Tile(label,path,icon,kind,entity,minutes==0?"Cancel boost":"Boost",minutes==0?60:minutes,sourceIndex,entities);}
  }
  public static List<Tile> tiles(Object raw) {
    List<Tile> result = new ArrayList<>();
    int sourceIndex=-1;
    if (raw instanceof List) for (Object value : (List<?>) raw) {
      sourceIndex++;
      if (!(value instanceof Map) || result.size() == LIMIT) continue;
      Map<?, ?> row = (Map<?, ?>) value;
      String path = text(row.get("dashboard"));
      if (path.startsWith("/")) path = path.substring(1);
      String kind = text(row.get("kind"));
      if (kind.isEmpty()) kind = "Dashboard"; // Existing dashboard-only configurations.
      String entity = "", action = ""; int minutes = 60;
      List<String> entities=new ArrayList<>();
      if ("Dashboard".equals(kind)) {
        if (!Routing.validPath(path)) continue;
      } else if ("Light".equals(kind) || "Device".equals(kind)) {
        entity = text(row.get("Light".equals(kind)?"lightEntity":"deviceEntity")); action = text(row.get("Light".equals(kind)?"lightAction":"deviceAction"));
        if (action.isEmpty()) action = "Toggle";
        if (!entity.matches("Light".equals(kind)?"(?:light|switch)\\.[a-z0-9_]+":"switch\\.[a-z0-9_]+") || !Arrays.asList("Toggle", "On", "Off").contains(action)) continue;
      } else if ("Where is".equals(kind)) {
        entity=text(row.get("personEntity"));
        if(!entity.matches("person\\.[a-z0-9_]+"))continue;
        path=text(row.get("mapDashboard"));
        if(path.isEmpty())path="kiosk-satellite/where-is";
        if(path.startsWith("/"))path=path.substring(1);
        if(!Routing.validPath(path))continue;
      } else if ("Heating".equals(kind)) {
        entity = text(row.get("roomEntity")); action = text(row.get("heatAction"));
        if(row.get("heatingRooms") instanceof List) {
          List<?> group=(List<?>)row.get("heatingRooms");if(group.size()>5)continue;
          for(Object room:group) {
            String id=room instanceof Map?text(((Map<?,?>)room).get("entity")):"";
            if(!id.matches("climate\\.[a-z0-9_]+")||entities.contains(id)){entities.clear();break;}
            entities.add(id);
          }
          if(!group.isEmpty()&&entities.size()!=group.size())continue;
        }
        if(!entities.isEmpty())entity=entities.get(0);
        else if(!entity.isEmpty())entities.add(entity);
        if (action.isEmpty()) action = "Boost";
        try { if (row.get("boostMinutes") != null) minutes = Integer.parseInt(text(row.get("boostMinutes"))); }
        catch (NumberFormatException e) { continue; }
        if (!entity.matches("climate\\.[a-z0-9_]+") || !Arrays.asList("Boost", "Cancel boost").contains(action)
            || !Arrays.asList(30,60,120,180).contains(minutes)) continue;
      } else continue;
      String label = text(row.get("label"));
      if (label.isEmpty()) label = kind + " " + (result.size() + 1);
      String icon = text(row.get("icon"));
      if (icon.isEmpty() || ("mdi:view-dashboard".equals(icon)&&!"Dashboard".equals(kind)))
        icon = "Light".equals(kind) ? "mdi:lightbulb" : "Heating".equals(kind) ? "mdi:thermometer" : "Device".equals(kind)?"mdi:power-socket-uk":"Where is".equals(kind)?"mdi:map-marker":"Action".equals(kind)?"mdi:play-circle":"mdi:view-dashboard";
      result.add(new Tile(label, path, icon, kind, entity, action, minutes, sourceIndex,entities));
    }
    return Collections.unmodifiableList(result);
  }
  public static int move(int selected, int delta, int count) {
    return count == 0 ? 0 : Math.max(0, Math.min(count - 1, selected + delta));
  }
  public static String text(Object v) { return v == null ? "" : String.valueOf(v).trim(); }
  public static boolean dimmable(Map<?,?> attrs) {
    Object modes=attrs.get("supported_color_modes");
    if(modes instanceof List) for(Object mode:(List<?>)modes)
      if(Arrays.asList("brightness","color_temp","hs","xy","rgb","rgbw","rgbww","white").contains(mode))return true;
    return false;
  }
  /** Same measured-temperature +2 C rule as the heating dashboard; no device-side timer. */
  public static double boostTarget(Map<?,?> attributes) {
    double measured = number(attributes.get("current_temperature"));
    double min = number(attributes.get("min_temp")), max = number(attributes.get("max_temp"));
    double step = number(attributes.get("target_temp_step"));
    if (!Double.isFinite(measured) || !Double.isFinite(min) || !Double.isFinite(max)
        || !Double.isFinite(step) || step <= 0 || min >= max)
      throw new IllegalArgumentException("Room temperature or thermostat limits unavailable");
    return Math.max(min, Math.min(max, Math.round((measured + 2) / step) * step));
  }
  private static double number(Object value) {
    try { return Double.parseDouble(text(value)); } catch (NumberFormatException e) { return Double.NaN; }
  }
  private PickerModel() {}
}
