package io.github.baileyboy0304.ksextras;
import java.io.IOException;
public class PickerStorageTest {
  public static void main(String[] args)throws Exception {
    assert PickerStorage.filename("Example Cube").equals("Example Cube.json");
    assert PickerStorage.filename("Example Fire TV").equals("Example Fire TV.json");
    assert PickerStorage.filename("A/B:C%").equals("A_B_C_.json");
    assert PickerStorage.filename("...").equals("KS device.json");
    assert PickerStorage.filename("CON").equals("KS CON.json");
    assert PickerStorage.filename("Français 🏡").equals("Français 🏡.json");
    assert PickerStorage.checkedName("Example Cube.json").equals("Example Cube.json");
    for(String name:new String[]{"../Example Cube.json","a\\b.json","%2e%2e%2fa.json","a.json/../b.json","config.yaml","CON.json",".json","a#.json","a\n.json"}) {
      try{PickerStorage.checkedName(name);throw new AssertionError("Unsafe name accepted");}catch(IOException expected){}
    }
    System.out.println("PASS: readable device filenames, Unicode, reserved names and traversal rejection");
  }
}

