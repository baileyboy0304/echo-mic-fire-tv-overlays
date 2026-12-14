import io.github.baileyboy0304.ksextras.PickerModel;
import java.util.*;
public final class PickerModelTest {
  private static Map<String,Object> tile(String path) {
    Map<String,Object> m=new HashMap<>(); m.put("label","Weather");m.put("dashboard",path);return m;
  }
  public static void main(String[] args) {
    List<Object> input=new ArrayList<>();
    input.add(tile("https://example.org/")); input.add(tile("javascript:alert(1)"));input.add(tile("../settings"));
    for(int i=0;i<20;i++)input.add(tile("/dashboard-test/view-"+i));
    List<PickerModel.Tile> tiles=PickerModel.tiles(input);
    if(tiles.size()!=16)throw new AssertionError("Bounded at 16 valid tiles");
    if(!tiles.get(0).path.equals("dashboard-test/view-0"))throw new AssertionError("Normalised path and order");
    if(!tiles.get(0).icon.equals("mdi:view-dashboard"))throw new AssertionError("Default icon");
    if(PickerModel.move(7,1,16)!=8 || PickerModel.move(11,4,16)!=15 || PickerModel.move(15,1,16)!=15 || PickerModel.move(0,-4,16)!=0 || PickerModel.move(0,1,0)!=0)throw new AssertionError("Navigation boundaries");
    if(!PickerModel.tiles(null).isEmpty())throw new AssertionError("Missing configuration");
    System.out.println("Picker model: invalid paths, 16-item limit, order, defaults and page boundaries passed");
  }
}
