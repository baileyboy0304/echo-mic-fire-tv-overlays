# Optional HA overlay recovery

On some background-only KS restarts the plugin cannot obtain its Android context until KS renders its bootstrap overlay. Opening KS once resolves that initialisation step. This is different from a dashboard timeout or a Fire OS compositor failure.

**Recover overlays through Home Assistant** is FireTV-only and off by default. It publishes an initialization-needed binary reading and initialization-status text reading. With recovery and Run KS in background enabled and a microphone selected, it emits:

```json
{
  "event_type": "ks_overlay_initialization",
  "data": {
    "plugin_id": "echo-mic-fire-tv-overlays",
    "plugin_version": "1.3.31",
    "satellite": "assist_satellite.example_cube",
    "session_id": "unique-plugin-session",
    "state": "needs_initialization",
    "issued_at": "2026-11-26T10:00:00Z"
  }
}
```

The startup grace is 15 seconds. Fault events repeat at most every 30 seconds; ready/permission transitions and a bounded heartbeat permit recovery after missed events. No events are sent with the option off or in Echo Dot mode. Ready means overlay context and permission are available, not that every dashboard has loaded.

This release supplies the event contract, not an automatically installed HA recovery automation. A suitable automation should:

1. Use a fixed, trusted mapping from microphone entity to the KS address and Assist TV-state entity; never accept addresses/credentials from event data.
2. Accept only fresh events. Require TV exactly On and Assist idle.
3. Keep a persistent cooldown (for example five minutes) and bounded failure count (for example three attempts).
4. Authenticate to KS Remote Admin, reread `getPluginReadings`, and stop if already ready.
5. Record the attempt before invoking `bringToFront`; verify ready afterward. Let the plugin return to the previous app via Run KS in background.
6. Stop retrying and notify the administrator after the failure limit. Reset only after verified recovery or explicit action.

Use the standard authenticated API on port 2324: `POST /api/login`, then `POST /api/commands/getPluginReadings` with `{"id":"echo-mic-fire-tv-overlays"}` and, if needed, `POST /api/commands/bringToFront` with `{}`. Keep credentials in HA secrets, and avoid storing token-bearing automation traces.

Foreground recovery can briefly display KS or pause a streaming app. It does not alter resolution, audio ownership, volume, TV power or sleep policy. Leave the option off until your recovery automation is installed and tested.
