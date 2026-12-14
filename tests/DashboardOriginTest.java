import io.github.baileyboy0304.ksextras.DashboardOrigin;
public class DashboardOriginTest {
  public static void main(String[] args) {
    String ha="http://ha.example:8123", proxy="http://127.0.0.1:2399";
    assert DashboardOrigin.select(ha,proxy+"/dash/weather","","").equals(proxy);
    // The main WebView is absent on a service-only restart. Reuse its known origin.
    assert DashboardOrigin.select(ha,"",ha,proxy).equals(proxy);
    assert DashboardOrigin.select(ha,"https://unrelated.example",ha,proxy).equals(proxy);
    assert DashboardOrigin.select(ha,ha,ha,proxy).equals(ha); // Proxy deliberately disabled.
    assert DashboardOrigin.select(ha,proxy.replace("2399","2400"),ha,proxy).endsWith(":2400");
    assert DashboardOrigin.select("http://new-ha.example:8123","",ha,proxy).equals("http://new-ha.example:8123");
    assert DashboardOrigin.select(ha,"",ha,"https://unrelated.example").equals(ha);
    assert DashboardOrigin.select(ha,"",ha,"http://user:secret@127.0.0.1:2325").equals(ha);
    assert DashboardOrigin.origin("file:///secret").isEmpty();
    assert DashboardOrigin.origin("http://HA.EXAMPLE:80/view?secret=hidden#fragment").equals("http://ha.example");
    assert DashboardOrigin.select("","",ha,proxy).isEmpty();
    System.out.println("Dashboard origin restart/change/privacy tests passed");
  }
}
