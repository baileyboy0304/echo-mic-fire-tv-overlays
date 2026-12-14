// SPDX-License-Identifier: Apache-2.0
import io.github.baileyboy0304.ksextras.MediaDashboard;
import io.github.baileyboy0304.ksextras.Routing;

public final class RoutingTest {
  public static void main(String[] args) throws Exception {
    assert Routing.dismissRequestedVisual("On","Off");
    assert !Routing.dismissRequestedVisual("Unknown","Off");
    assert !Routing.dismissRequestedVisual("On","Unknown");
    assert Routing.musicDisplay("LyricsMachine").equals("Custom dashboard");
    assert Routing.musicDisplay("Custom dashboard").equals("Custom dashboard");
    assert Routing.musicDisplay("Native KS").equals("Native KS");
    assert Routing.musicDisplay("Off").equals("Off");
    assert Routing.musicDisplay(null).equals("Custom dashboard");
    assert Routing.clockScale("Small") == .25f;
    assert Routing.clockScale("Medium") == .5f;
    assert Routing.clockScale("Large") == 1f;
    assert Routing.clockScale("") == .5f;
    MediaDashboard v = new MediaDashboard();
    v.media("playing", 1000, 30000);
    assert v.action(1000, true, false) == MediaDashboard.Action.NONE; // unknown TV
    v.tv("On");
    assert v.action(1000, true, false) == MediaDashboard.Action.SHOW;
    assert v.action(1000, false, false) == MediaDashboard.Action.NONE; // temporary visual popup
    assert v.action(1000, false, true) == MediaDashboard.Action.NONE; // an existing player survives speech
    assert v.action(4000, true, false) == MediaDashboard.Action.SHOW; // restore after it closes
    v.tv("Off");
    assert v.action(5000, true, true) == MediaDashboard.Action.HIDE;
    v.tv("On");
    assert v.action(6000, true, false) == MediaDashboard.Action.SHOW; // music did not restart
    v.media("paused", 7000, 30000);
    assert v.action(8000, true, true) == MediaDashboard.Action.NONE;
    v.media("idle", 9000, 30000); // stopped-state changes do not restart the grace period
    assert v.stopAt() == 37000;
    assert v.action(37000, true, true) == MediaDashboard.Action.HIDE;
    assert v.action(38000, true, false) == MediaDashboard.Action.NONE;
    v.media("playing", 40000, 30000);
    v.suppress();
    assert v.action(41000, true, false)
        == MediaDashboard.Action.NONE; // dismissed or failed: no retry loop
    v.tv("Off");
    v.tv("On");
    assert v.action(42000, true, false) == MediaDashboard.Action.SHOW;
    v.media("unavailable", 43000, 30000);
    assert v.action(43000, true, true) == MediaDashboard.Action.HIDE;
    v.media("playing", 44000, 0);
    v.media("paused", 45000, 0);
    assert v.action(999999, true, true) == MediaDashboard.Action.NONE; // zero disables stop timeout
    // A temporary popup during a pause restores the paused display inside its grace period.
    assert v.action(999999, true, false) == MediaDashboard.Action.SHOW;
    v.reset();
    assert v.action(1000000, true, false) == MediaDashboard.Action.NONE;
    v.media("playing", 1000001, 30000);
    v.suppress();
    assert v.action(1000002, true, false) == MediaDashboard.Action.NONE;
    v.resume(); // explicit display-mode change or Show music command
    assert v.action(1000003, true, false) == MediaDashboard.Action.SHOW;
    v.media("paused", 1000004, 30000);
    assert v.action(1000010, true, false) == MediaDashboard.Action.SHOW;
    assert v.action(1030004, true, false) == MediaDashboard.Action.NONE;
    v.reset();
    v.media("paused", 2000000, 30000); // never display an old paused track at cold startup
    assert v.action(2000001, true, false) == MediaDashboard.Action.NONE;
    assert Routing.assistOwnsAudio("FireTV", true);
    assert !Routing.assistOwnsAudio("FireTV", false);
    assert !Routing.assistOwnsAudio("Echo Dot", true);
    assert Routing.assistTvState("On").equals("On");
    assert Routing.assistTvState("off").equals("Off");
    for (String unknown : new String[] {"Unknown", "unavailable", "standby", "", "true"})
      assert Routing.assistTvState(unknown).equals("Unknown");
    assert !Routing.replaySpeech("FireTV", true, true);
    assert !Routing.replaySpeech("FireTV", true, false);
    assert Routing.replaySpeech("Echo Dot", true, true);
    assert !Routing.replaySpeech("Echo Dot", false, true);
    assert !Routing.replaySpeech("Echo Dot", true, false);
    assert Routing.validPath("my-dashboard/weather");
    assert Routing.validPath("energy");
    for (String p :
        new String[] {
          "https://host/path", "//host/path", "../secrets", "a/../b", "a?x=y", "/a/b", "a\\b", ""
        }) assert !Routing.validPath(p) : p;
    System.out.println("Audio ownership, reported TV state and navigation checks passed");
  }
}
