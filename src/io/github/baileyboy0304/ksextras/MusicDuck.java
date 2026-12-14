// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import java.util.function.Consumer;

/** Serializes gain changes and journals ownership before lowering music. Main-thread only. */
public final class MusicDuck {
  public static final class Record {
    public final double original, lowered;
    public Record(double original, double lowered) {
      if (!Double.isFinite(original) || !Double.isFinite(lowered)
          || original < 0 || original > 100 || lowered < 0 || lowered > original)
        throw new IllegalArgumentException("Invalid duck levels");
      this.original = original;
      this.lowered = lowered;
    }
    public boolean owns(double current) { return Math.abs(current - lowered) < 1.1; }
  }
  public interface Store {
    Record load();
    boolean save(Record record); // null clears only after restoration or an external volume change.
  }
  public interface Volume {
    void read(Consumer<Double> done); // null means read failed.
    void write(double level, Consumer<Boolean> done);
  }
  private final Store store;
  private final Volume volume;
  private final Consumer<String> warning;
  private Record record;
  private boolean wanted, applied, busy, closed;
  private double percent = 25;

  public MusicDuck(Store store, Volume volume, Consumer<String> warning) {
    this.store = store;
    this.volume = volume;
    this.warning = warning;
    record = store.load();
  }
  public void duck(double percent) {
    if (closed) return;
    if (!wanted) applied = false;
    wanted = true;
    this.percent = Math.max(0, Math.min(100, percent));
    pump();
  }
  public void restore() { if (!closed) { wanted = false; applied = false; pump(); } }
  public void recover() { if (!wanted) pump(); }
  public void close() { closed = true; }
  public boolean pending() { return record != null; }

  private boolean clear() {
    if (!store.save(null)) { warning.accept("Music recovery record could not be cleared"); return false; }
    record = null;
    return true;
  }
  private void pump() {
    if (closed || busy || (wanted ? applied : record == null)) return;
    busy = true;
    volume.read(current -> {
      if (closed) { busy = false; return; }
      if (current == null || !Double.isFinite(current) || current < 0 || current > 100) {
        busy = false;
        warning.accept("Music volume unavailable; recovery retained");
        return;
      }
      if (wanted) {
        if (record != null && record.owns(current)) {
          applied = true; // Adopt the interrupted turn; never duck the already lowered level again.
          busy = false;
          return;
        }
        if (record != null && !clear()) { busy = false; return; }
        Record next = new Record(current, current * percent / 100);
        if (!store.save(next)) {
          busy = false;
          warning.accept("Music duck skipped: recovery record could not be saved");
          return;
        }
        record = next;
        volume.write(next.lowered, ok -> {
          busy = false;
          if (closed) return;
          applied = ok;
          if (!ok) warning.accept("Music duck failed; recovery retained");
          if (!wanted) pump();
        });
      } else if (record == null) {
        busy = false;
      } else if (!record.owns(current)) {
        clear(); // Already restored, or explicitly changed by the user: do not overwrite.
        busy = false;
      } else {
        volume.write(record.original, ok -> {
          busy = false;
          if (closed) return;
          if (ok) clear();
          else warning.accept("Music restore failed; will retry");
          if (wanted) pump();
        });
      }
    });
  }
}
