// SPDX-License-Identifier: Apache-2.0
import io.github.baileyboy0304.ksextras.*;
import java.util.*;

public final class UpdateBurstTest {
  static class Job {
    final long time;
    final Runnable work;

    Job(long time, Runnable work) {
      this.time = time;
      this.work = work;
    }
  }

  static class Timer {
    long now;
    PriorityQueue<Job> jobs = new PriorityQueue<>(Comparator.comparingLong(j -> j.time));

    void after(Runnable work, Long delay) {
      jobs.add(new Job(now + delay, work));
    }

    void until(long end) {
      while (!jobs.isEmpty() && jobs.peek().time <= end) {
        Job j = jobs.remove();
        now = j.time;
        j.work.run();
      }
      now = end;
    }
  }

  static final String[] keys = {
    "audio_owner",
    "tv_power",
    "tv_evidence",
    "active_output",
    "selected_output",
    "audio_fallback",
    "assist_tv_sensor",
    "reply_route",
    "sendspin_audio"
  };

  public static void main(String[] args) {
    Timer timer = new Timer();
    List<Long> writes = new ArrayList<>();
    Map<String, String> result = new HashMap<>();
    DiagnosticUpdates updates =
        new DiagnosticUpdates(
            timer::after,
            (k, n, v) -> {
              writes.add(timer.now);
              if (n == null) result.remove(k);
              else result.put(k, v);
            });
    // Five sensor initial reads, subscription callbacks and repeated identical heartbeats.
    for (int callback = 0; callback < 1000; callback++)
      for (String k : keys) updates.put(k, k, "initial");
    updates.put("tv_power", "tv_power", "On");
    updates.put("active_output", "active_output", "TV");
    timer.until(1000);
    assert writes.size() == 9 : writes.size();
    assert result.get("tv_power").equals("On");
    assert result.get("active_output").equals("TV");
    int count = writes.size();
    for (int i = 0; i < 1000; i++) for (String k : keys) updates.put(k, k, result.get(k));
    timer.until(2000);
    assert writes.size() == count : "unchanged values were republished";
    // Continuous state bursts cannot bypass the per-flush budget; latest state must arrive.
    for (int i = 0; i < 1000; i++) {
      for (String k : keys) updates.put(k, k, "state-" + i);
      timer.until(2000 + i * 10);
    }
    timer.until(14000);
    for (String k : keys) assert result.get(k).equals("state-999");
    for (long stamp : writes) {
      long inWindow = writes.stream().filter(t -> t >= stamp && t < stamp + 1000).count();
      assert inWindow <= 16 : inWindow;
    }
    count = writes.size();
    updates.put("tv_power", "tv_power", "Off");
    updates.put("tv_power", "tv_power", "state-999");
    timer.until(14500);
    assert writes.size() == count : "reverted pending value should be suppressed";
    updates.remove("tv_power");
    updates.remove("tv_power");
    timer.until(15000);
    assert !result.containsKey("tv_power");
    updates.put("tv_power", "tv_power", "On");
    timer.until(15500);
    assert result.get("tv_power").equals("On");
    count = writes.size();
    updates.put("tv_power", "tv_power", "Off");
    updates.close();
    timer.until(16000);
    assert writes.size() == count;

    Timer discoveryTimer = new Timer();
    List<Long> runs = new ArrayList<>();
    CoalescedTask discovery =
        new CoalescedTask(
            () -> discoveryTimer.now,
            discoveryTimer::after,
            () -> runs.add(discoveryTimer.now),
            200,
            2000);
    for (int i = 0; i < 10000; i++) {
      discovery.request();
      discoveryTimer.until(i);
    }
    discoveryTimer.until(12000);
    assert runs.size() <= 6 : runs.size();
    for (int i = 1; i < runs.size(); i++) assert runs.get(i) - runs.get(i - 1) >= 2000;
    int before = runs.size();
    discovery.request();
    discovery.close();
    discoveryTimer.until(14000);
    assert runs.size() == before;
    System.out.println(
        "Five-sensor startup, deduplication, sustained bursts, discovery storms and shutdown"
            + " passed");
  }
}
