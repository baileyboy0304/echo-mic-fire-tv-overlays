// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

/** Device ownership, reported state and navigation validation. */
public final class Routing {
  private Routing() {}

  public static boolean assistOwnsAudio(String deviceType, boolean enabled) {
    return "FireTV".equals(deviceType) && enabled;
  }

  public static boolean replaySpeech(
      String deviceType, boolean externalAssist, boolean displayReplies) {
    return !"FireTV".equals(deviceType) && externalAssist && displayReplies;
  }

  public static String assistTvState(String state) {
    if ("On".equalsIgnoreCase(state)) return "On";
    if ("Off".equalsIgnoreCase(state)) return "Off";
    return "Unknown";
  }

  public static String musicDisplay(String mode) {
    // Preserve the dashboard selection stored by pre-public builds.
    if ("LyricsMachine".equals(mode)) return "Custom dashboard";
    if ("Native KS".equals(mode) || "Off".equals(mode)) return mode;
    return "Custom dashboard";
  }

  public static float clockScale(String size) {
    if ("Small".equals(size)) return .25f;
    if ("Large".equals(size)) return 1f;
    return .5f;
  }

  // Preserve explicit popups during wake-up while CEC may still report Off.
  public static boolean dismissRequestedVisual(String previous,String current){
    return "On".equals(assistTvState(previous))&&"Off".equals(assistTvState(current));
  }
  public static boolean validPath(String path) {
    return path != null && path.matches("[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-]+)*");
  }
}
