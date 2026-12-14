# Dashboard sessions

## Initial setup

Open the signed-in Home Assistant dashboard in KS once after installing the plugin. Echo Mic and Fire TV Overlays uses the browser address reported by KS, including its local secure-context proxy when enabled.

Dashboard fields must reference existing Home Assistant views. Select a view in **Display > Keep dashboard ready** to preload it.

## Loading and recovery

The plugin preserves the browser origin across background process restarts. The saved mapping is associated with the configured Home Assistant server and is replaced when KS reports a new browser origin. It contains no authentication credentials.

Healthy dashboard pages remain loaded between requests. If preparation fails, the affected page reloads on the next request. Overlays remain hidden until the requested view is ready.

## Configuration changes

After changing the Home Assistant address, proxy configuration or login credentials, open the KS dashboard to establish the updated session. Invalid or revoked credentials must be corrected in KS before dashboard overlays can load.
