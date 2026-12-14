// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** Confirmed or pending visual state. Null on means unknown, never falsely off. */
final class PickerState {
  final Boolean on;
  final boolean dimmable;
  final int brightness;
  final String detail;
  final int boosts;
  PickerState(Boolean on,boolean dimmable,int brightness,String detail){this(on,dimmable,brightness,detail,-1);}
  PickerState(Boolean on,boolean dimmable,int brightness,String detail,int boosts){this.on=on;this.dimmable=dimmable;this.brightness=brightness;this.detail=detail;this.boosts=boosts;}
  PickerState brightness(int value){int bounded=Math.max(0,Math.min(100,value));return new PickerState(bounded>0,true,bounded,"");}
  PickerState power(boolean value){return new PickerState(value,dimmable,value?brightness:0,detail,boosts);}
  PickerState boost(boolean active,int count){return new PickerState(active?true:on,false,-1,detail,active?count:0);}
  String text(PickerModel.Tile tile){
    if("Heating".equals(tile.kind))return boosts<0?"Boost status unknown":boosts==0?"↑ to boost":"Boost active"+(tile.entities.size()>1?" · "+boosts+"/"+tile.entities.size()+" rooms":"");
    return (on==null?"Unknown":on?"On":"Off")+(dimmable?(Boolean.TRUE.equals(on)&&brightness>=0?" · "+brightness+"%":"")+" · ↑↓ dim":"");
  }
}
