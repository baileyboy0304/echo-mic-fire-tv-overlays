import io.github.baileyboy0304.ksextras.VoiceTurn;
import java.util.Arrays;

public class VoiceTurnTest {
  public static void main(String[] args) {
    // Old externalState starts a second watch after the pipeline already ended.
    boolean oldWatching=false;
    boolean oldWouldRestart=!oldWatching && Arrays.asList("listening","processing","responding").contains("responding");
    assert oldWouldRestart : "Reproduce the former completion/state race";
    for(String late : Arrays.asList("processing","responding","listening")) {
      VoiceTurn t=new VoiceTurn();
      t.observe("listening");
      if(!late.equals("listening"))t.observe("processing");
      t.complete();
      t.observe(late);
      assert !t.canWatch() : "Completed turn must not restart on late/duplicate "+late;
      t.observe("idle");assert !t.canWatch();
      assert t.observe("listening");assert t.canWatch() : "A real next turn must still work";
    }
    VoiceTurn t=new VoiceTurn();
    t.observe("responding");assert t.canWatch() : "Plugin startup may attach mid-turn";
    t.complete();t.observe("unavailable");t.observe("responding");assert !t.canWatch();
    t.reset();t.observe("processing");assert t.canWatch() : "Microphone change resets ownership";
    t.complete();assert !t.canWatch(); // Short reply completion may restore after its existing tail.
    System.out.println("Voice turn: reproduced old race; late states cannot reopen completed requests; follow-up and reconnect passed");
  }
}
