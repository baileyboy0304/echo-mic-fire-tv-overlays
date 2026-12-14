// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import java.util.*;
import java.util.function.BiConsumer;

/** Main-thread, latest-value publication queue. At most four writes per 250 ms. */
public final class DiagnosticUpdates {
  public interface Sink {
    void write(String key, String name, String value);
  }

  private static final class Value {
    final String name, value;

    Value(String name, String value) {
      this.name = name;
      this.value = value;
    }

    public boolean equals(Object o) {
      if (!(o instanceof Value)) return false;
      Value v = (Value) o;
      return Objects.equals(name, v.name) && Objects.equals(value, v.value);
    }

    public int hashCode() {
      return Objects.hash(name, value);
    }
  }

  private final BiConsumer<Runnable, Long> schedule;
  private final Sink sink;
  private final Map<String, Value> sent = new HashMap<>();
  private final LinkedHashMap<String, Value> pending = new LinkedHashMap<>();
  private boolean queued, closed;

  public DiagnosticUpdates(BiConsumer<Runnable, Long> schedule, Sink sink) {
    this.schedule = schedule;
    this.sink = sink;
  }

  public void put(String key, String name, String value) {
    if (closed) return;
    Value next = new Value(name, value);
    if (next.equals(sent.get(key))) pending.remove(key);
    else pending.put(key, next);
    if (!queued && !pending.isEmpty()) {
      queued = true;
      schedule.accept(this::flush, 250L);
    }
  }

  public void remove(String key) {
    put(key, null, null);
  }

  private void flush() {
    queued = false;
    if (closed) return;
    for (int n = 0; n < 4 && !pending.isEmpty(); n++) {
      String key = pending.keySet().iterator().next();
      Value value = pending.remove(key);
      sink.write(key, value.name, value.value);
      sent.put(key, value);
    }
    if (!pending.isEmpty()) {
      queued = true;
      schedule.accept(this::flush, 250L);
    }
  }

  public void close() {
    closed = true;
    pending.clear();
  }
}
