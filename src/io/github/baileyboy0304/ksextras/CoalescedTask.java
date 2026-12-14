// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/** Main-thread event coalescer with minimum spacing, including reentrant requests. */
public final class CoalescedTask {
  private final LongSupplier clock;
  private final BiConsumer<Runnable, Long> schedule;
  private final Runnable work;
  private final long delay, spacing;
  private long last = -1;
  private boolean queued, closed;

  public CoalescedTask(
      LongSupplier clock,
      BiConsumer<Runnable, Long> schedule,
      Runnable work,
      long delay,
      long spacing) {
    this.clock = clock;
    this.schedule = schedule;
    this.work = work;
    this.delay = delay;
    this.spacing = spacing;
  }

  public void request() {
    if (closed || queued) return;
    queued = true;
    long wait = Math.max(delay, last < 0 ? 0 : last + spacing - clock.getAsLong());
    schedule.accept(
        () -> {
          queued = false;
          if (!closed) {
            last = clock.getAsLong();
            work.run();
          }
        },
        wait);
  }

  public void close() {
    closed = true;
  }
}
