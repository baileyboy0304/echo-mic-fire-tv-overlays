# Dashboard event contract

Send `ks_visual_popup` through HA after preparing any dynamic content. The selected microphone entity is the simplest target. The plugin also accepts that microphone's discovered HA device ID, the configured display-identity entity and its discovered device ID.

```yaml
event: ks_visual_popup
event_data:
  target: assist_satellite.example_cube
  kind: dashboard
  path: example-dashboard/weather
  duration: 30
  show_speech: false
```

`path` contains only a dashboard/view route, with no leading slash, URL query or hostname. `duration` is seconds; zero keeps the view open. A compatible dashboard can override its layout/timeout through the presentation contract. `show_speech: false` hides the separate transcript/answer overlay, not spoken audio.

`kind: navigate` requests navigation rather than a transient dashboard overlay. `kind: dismiss` closes the popup; an optional `path` prevents dismissing a different view. `kind: apps`, or the configured TV dashboard route, opens the native KS app launcher on a Dot-paired display. Fire TV keeps its own app launcher and ignores that Portal route.

Legacy `temperature` and `image` events use the configured Room temperature/Image dashboard and pass event content as dashboard data. New integrations should normally request an existing dashboard explicitly. The plugin does not perform image search, create person entities or maintain a family registry.

Advanced callers can pass `data` for a compatible dashboard card. Ordinary HA cards do not automatically consume that object. An optional `request_id` must match the plugin's current request; omit it for independent/manual automation requests.

## Example voice automation

[show-weather.yaml](../examples/show-weather.yaml) supplies a complete single-display conversation automation. Its response is a navigation acknowledgement. Add your own forecast generation if you want weather spoken as well as displayed. Multiple displays need explicit target routing appropriate to your HA conversation setup; do not broadcast every microphone request to all screens.

## Readiness and retention

The plugin checks that the requested HA route/content is ready before revealing the window. Separate bounded caches retain music and temporary dashboards. A timeout is reported as a failure; a later request can reload the failed view. A persistent session reduces repeat loading but does not remove network/cold-start delays.

For Fire TV, automatic music-display policy is inside the plugin. Temporary dashboards restore eligible lyrics/player visuals after closing. Do not install a competing music-screen automation that simultaneously navigates KS or dismisses its popup.
