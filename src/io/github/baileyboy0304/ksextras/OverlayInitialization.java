// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** Bounded HA health notification cadence. It never launches an activity itself. */
public final class OverlayInitialization {
  private final long started;
  private String last="";
  private long next=0;
  public OverlayInitialization(long now){started=now;}
  public boolean due(long now,boolean enabled,String state){
    if(!enabled){last="";next=0;return false;}
    if("needs_initialization".equals(state)&&now-started<15000)return false;
    if(state.equals(last)&&now<next)return false;
    last=state;next=now+("needs_initialization".equals(state)?30000:300000);
    return true;
  }
}
