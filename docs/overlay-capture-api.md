# Overlay viewer and capture API - 1.3.31

With **Device type = FireTV**, open `http://DEVICE-IP:2327/overlay`. Sign in with that device's **KS Remote Admin password**, then use **Refresh** and **Download screenshot**. The plugin settings also contain **Overlay viewer**, its address, **Capture now**, and the last capture result. The section and capture service are unavailable in Echo Dot/Portal mode; changing away from FireTV closes the listener and clears retained captures. KS currently has no embedded-image setting type, so the preview itself is in the browser viewer.

This feature captures Echo Mic and Fire TV Overlays' attached Fire TV overlay windows, including their separate Android video surfaces, clock, artwork and text. Transparent pixels outside the overlay are intentional. It does not capture the underlying TV app, KS Home, or a replacement WebView. No ADB, root, Shizuku or screen-recording permission is required for native overlay capture.

## Authentication

KS Remote Admin must be running on its standard local port 2324. This service listens on port **2327**. Use the same bearer token as KS Remote Admin, or obtain it through `POST /api/login` on 2327 with JSON `{"password":"YOUR_KS_ADMIN_PASSWORD"}`. The response contains `token`. Tokens are validated against KS on every API request; they are never written to disk by the viewer. An HA token is not accepted.

This is a local HTTP endpoint, like the configured KS admin service. Keep it on the trusted LAN; do not expose it publicly. No cross-origin browser access is enabled. The viewer HTML itself is public; images and metadata require authentication.

## Endpoints

| Method | Path | Result |
|---|---|---|
| GET | `/overlay` | Browser viewer |
| POST | `/api/login` | Existing KS session token |
| POST | `/api/overlay/captures` | Create a fresh capture and return its metadata |
| GET | `/api/overlay/captures/{capture_id}` | Immutable metadata for that capture |
| GET | `/api/overlay/captures/{capture_id}.png` | That capture's exact PNG |

Send `Authorization: Bearer TOKEN` to all capture endpoints. POST requests require `Content-Type: application/json` and a JSON body. An empty `{}` captures the current scene. Prefer `{"expected_dashboard_path":"/example-dashboard/camera"}` in automated dashboard tests: a clock-only or wrong-dashboard capture then fails explicitly.

Example request:

```sh
BASE=http://DEVICE-IP:2327
# KS_TOKEN is an existing KS Remote Admin bearer token.
curl --fail-with-body -sS -X POST "$BASE/api/overlay/captures" \
  -H "Authorization: Bearer $KS_TOKEN" -H 'Content-Type: application/json' \
  -d '{"expected_dashboard_path":"/example-dashboard/camera"}' > capture.json

# Inspect capture_complete and errors before treating this as a successful test.
IMAGE_URL=$(jq -r '.image_url // empty' capture.json)
if [ -n "$IMAGE_URL" ]; then
  curl --fail-with-body -sS "$BASE$IMAGE_URL" \
    -H "Authorization: Bearer $KS_TOKEN" -o capture.png
fi
```

Representative successful response (IDs and times are examples):

```json
{
  "capture_id": "edb09726-33ff-4f58-b8d1-4cc6a901eae2",
  "captured_at": "2026-11-18T16:41:27.000Z",
  "capture_finished_at": "2026-11-18T16:41:27.395Z",
  "overlay_visible": true,
  "overlay_kind": "dashboard",
  "dashboard_path": "/example-dashboard/camera",
  "width": 1920,
  "height": 1080,
  "capture_complete": true,
  "image_url": "/api/overlay/captures/edb09726-33ff-4f58-b8d1-4cc6a901eae2.png",
  "image_sha256": "SHA256_OF_THIS_PNG",
  "capture_method": "native_pixelcopy_composite",
  "plugin_version": "1.3.31",
  "native_video_surfaces": 1,
  "errors": []
}
```

The actual response also includes `capture_duration_ms`, `layers` with PixelCopy status/bounds, and `videos` with decoded-frame count, current time and readiness. Buffers are copied within the capture interval, not as an atomic whole-screen compositor screenshot. A changed path, window identity or geometry during capture marks it incomplete. The timestamp starts acquisition; download does not create a new image. All endpoints use `Cache-Control: no-store`.

Retain the returned metadata and download its image promptly. At most six captures and approximately 24 MiB of PNGs are retained in RAM (the newest capture is kept even if it exceeds that bound). Restarting/disabling the plugin clears them. There is deliberately no mutable `latest.png` endpoint.

## Capture status and errors

HTTP 200 means a capture attempt was recorded, **not** that it succeeded. Require `capture_complete === true`, the expected path/kind, non-null `image_url`, and no errors.

```json
{
  "capture_id": "be40f363-1f39-47dd-b093-0a24301d3e61",
  "captured_at": "2026-11-18T16:50:00Z",
  "overlay_visible": false,
  "overlay_kind": null,
  "dashboard_path": null,
  "width": 0,
  "height": 0,
  "capture_complete": false,
  "image_url": null,
  "errors": [{"code":"no_overlay","message":"No plugin overlay is attached and visible"}]
}
```

Other error codes include `dashboard_mismatch`, `overlay_preparing`, `overlay_changed`, `layer_changed`, `capture_timeout`, `layer_copy_failed`, `video_not_ready`, `video_layer_unverified`, `empty_video_layer`, `empty_capture`, and `surface_order_unknown`. The completeness gate also checks that the dashboard panel has actually been revealed and its loading indicator is gone, rather than relying only on a readiness callback.

An incomplete attempt may provide a partial **fresh** PNG for diagnosis; it is never certified as complete. No cached screenshot or background-page fallback is used.

An always-on clock counts as a visible overlay (`overlay_kind: "clock"`). For a dashboard test always pass `expected_dashboard_path`; otherwise a valid clock-only screenshot is a valid capture of what is actually present.

HTTP failures: **401** missing/invalid KS session; **403** cross-origin request; **404** unknown route or capture with no image; **410** capture no longer retained; **503** busy, stopped, or unavailable capture/authentication service. A failed request must be retried as a new POST; do not reuse an older image as its result.

## Platform limits

Native Fire TV overlays are the supported capture target. The universal plugin also installs on Portal/Echo Dot configurations, but the viewer settings are hidden and port 2327 is not opened in that mode. Native KS full-screen Now Playing is not an Echo Mic and Fire TV Overlays overlay and is not captured by this API; select Custom dashboard for these overlay tests.

Fire OS can leave retired Chromium surface objects with no queued buffer. These are recorded as excluded layers; completeness still requires a successfully copied native video surface for each visible video. Protected/unreadable layers and ambiguous composition are explicit failures. Uniform video is conservatively marked incomplete, even if a camera really happens to be showing a completely uniform frame.

## Repeatable test

1. Display webcam A; POST with its expected path twice a few seconds apart. Download both images and verify SHA-256. Compare the video region (excluding the clock) and the decoded-frame counters.
2. Repeat for webcam B; verify its path and visibly different scene.
3. Display weather; capture must show weather, not a previous webcam.
4. Start the existing music group and display the configured custom music dashboard; capture artwork and track information while position continues advancing.
5. Open the browser viewer, Refresh and Download during playback. Run an Assist request and verify it completes; viewer endpoints contain no playback/navigation/focus commands.
6. Dismiss popups and temporarily turn off the clock; capture must report no overlay and no image. Restore the clock. Also test wrong-path and unauthenticated requests.

Use ordinary existing HA/KS controls to change dashboards; the capture API intentionally has no control endpoints.
