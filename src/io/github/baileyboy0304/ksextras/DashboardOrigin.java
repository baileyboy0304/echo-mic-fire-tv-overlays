package io.github.baileyboy0304.ksextras;

import java.net.URI;

/** Browser origins, not HA credentials. The HA origin and its mapped origin are a pair. */
public final class DashboardOrigin {
  private DashboardOrigin() {}
  public static String origin(String value) {
    try {
      URI uri = new URI(value);
      if ((!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme()))
          || uri.getHost() == null || uri.getUserInfo() != null) return "";
      int port = uri.getPort();
      if (("http".equals(uri.getScheme()) && port == 80)
          || ("https".equals(uri.getScheme()) && port == 443)) port = -1;
      return new URI(uri.getScheme(), null, uri.getHost().toLowerCase(java.util.Locale.ROOT), port, null, null, null).toString();
    } catch (Exception ignored) { return ""; }
  }
  public static boolean local(String value) {
    try {
      String host = new URI(value).getHost();
      return "127.0.0.1".equals(host) || "localhost".equals(host)
          || "[::1]".equals(host) || "::1".equals(host);
    } catch (Exception ignored) { return false; }
  }
  public static String select(String configured, String current, String savedHa, String savedBrowser) {
    String ha = origin(configured), browser = origin(current);
    if (ha.isEmpty()) return "";
    if (browser.equals(ha) || (!browser.isEmpty() && local(browser))) return browser;
    String saved = origin(savedBrowser);
    if (ha.equals(origin(savedHa)) && !saved.isEmpty() && (saved.equals(ha) || local(saved))) return saved;
    return ha;
  }
}
