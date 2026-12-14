// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** A subscription is usable only after a complete result, not after it was requested. */
public final class DiscoveryLease {
  private String key = "";
  private long epoch, attemptedAt;
  private boolean pending, ready;

  public boolean due(long now) {
    return epoch == 0 || now - attemptedAt >= (pending ? 10000 : ready ? 60000 : 5000);
  }

  public long begin(long now, String wanted) {
    if (wanted.equals(key) && !due(now)) return 0;
    key = wanted;
    attemptedAt = now;
    pending = true;
    ready = false;
    return ++epoch;
  }

  public boolean current(long attempt) { return attempt != 0 && attempt == epoch; }

  public void result(long attempt, boolean complete) {
    if (!current(attempt)) return;
    pending = false;
    ready = complete;
  }
}
