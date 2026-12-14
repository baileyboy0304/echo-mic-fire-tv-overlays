// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** Event-driven visual policy; no audio commands, HA polling or household-specific paths. */
public final class MediaDashboard {
  public enum Action {
    NONE,
    SHOW,
    HIDE
  }

  private String media = "unknown", tv = "Unknown";
  private long stopAt;
  private boolean suppressed, session;

  public void media(String state, long now, long grace) {
    media(state, now, grace, false);
  }

  public void media(String state, long now, long grace, boolean closeImmediately) {
    if (state.equals(media)) return;
    media = state;
    if ("playing".equals(state)) {
      suppressed = false;
      session = true;
      stopAt = 0;
    } else if ("paused".equals(state)
        || "idle".equals(state)
        || "off".equals(state)
        || "standby".equals(state)) {
      if (closeImmediately) stopAt = now;
      else if (stopAt == 0) stopAt = grace == 0 ? Long.MAX_VALUE : now + grace;
    } else { stopAt = now; session = false; }
  }

  public void tv(String state) {
    String next = Routing.assistTvState(state);
    if ("On".equals(next) && !next.equals(tv)) suppressed = false;
    tv = next;
  }

  public long stopAt() {
    return stopAt == Long.MAX_VALUE ? 0 : stopAt;
  }

  public void resume() { suppressed = false; }

  public void reset() { media = "unknown"; stopAt = 0; suppressed = false; session = false; }

  public String state() { return media; }

  public void suppress() {
    suppressed = true;
  }

  public Action action(long now, boolean idle, boolean showing) {
    if (showing && (!"On".equals(tv) || (!"playing".equals(media) && now >= stopAt)))
      return Action.HIDE;
    if (!showing && idle && !suppressed && "On".equals(tv) && session
        && ("playing".equals(media) || now < stopAt))
      return Action.SHOW;
    return Action.NONE;
  }
}
