// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** HA pipeline completion and satellite state arrive independently. */
public final class VoiceTurn {
  private String state = "idle";
  private boolean completed;
  public void reset() { state = "idle"; completed = false; }
  public boolean observe(String next) {
    boolean newListening = "listening".equals(next) && !"listening".equals(state);
    state = next;
    if (newListening) completed = false;
    return newListening;
  }
  public void complete() { completed = true; }
  public boolean canWatch() {
    return !completed && ("listening".equals(state) || "processing".equals(state) || "responding".equals(state));
  }
  public boolean completed() { return completed; }
}
