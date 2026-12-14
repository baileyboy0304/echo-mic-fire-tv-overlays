import io.github.baileyboy0304.ksextras.DiscoveryLease;

public class DiscoveryLeaseTest {
  public static void main(String[] args) {
    DiscoveryLease d = new DiscoveryLease();
    long first = d.begin(0, "mic1");
    assert first != 0;
    // A successful subscribe acknowledgement without a result must eventually retry.
    assert d.begin(9999, "mic1") == 0;
    long second = d.begin(10000, "mic1");
    assert second > first;
    d.result(first, true); // A late old response must not validate the new request.
    assert d.begin(15000, "mic1") == 0;
    d.result(second, false); // HA started before the device registry was ready.
    long third = d.begin(15000, "mic1");
    assert third > second;
    d.result(third, true);
    assert !d.due(74999);
    long fourth = d.begin(75000, "mic1"); // Renew after a silent connection loss.
    assert fourth > third;
    long replacement = d.begin(75001, "mic2"); // Changing microphone need not wait.
    assert replacement > fourth;
    d.result(fourth, true);
    assert !d.current(fourth);
    d.result(replacement, false);
    assert !d.due(80000);
    assert d.due(80001);
    System.out.println("Discovery recovery: lost result, missing registry, stale callback, renewal and microphone change passed");
  }
}
