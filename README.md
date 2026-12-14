# Kiosk Satellite Amazon Extras

This plugin provides support for Kiosk Satellite devices using Amazon products for the voice assistant e.g. A Meta Portal+ plus with an Echo Dot running Echo Dot Assist, or an unlocked Fire TV cube, running Echo Dot Assist and KS.  Whatever is supported in KS can be displayed on the product display; Clock and activity overlays, visual Assist responses, music dashboards and quick controls.  The aim is to provide the audio capability of an Amazon voice assistant with the convenience and flexiblity of the brilliant Kiosk Satellite.  On Fire TV, the dashboards are shown as temporary overlays on top of the FireTV picture, no matter what is being displayed at the time.  

One plugin package supports both configurations. Select the device type, pair its Home Assistant microphone entity, and enable the features you want. Settings are local to each display.

![Weather dashboard captured from the Fire TV overlay using demonstration data](docs/screenshots/firetv-weather.png)

*Actual plugin capture with a sample, very basic, Home Assistant dashboard.*

## What it does

| Feature | Echo Dot-paired display | Fire TV |
| --- | --- | --- |
| Clock with 12/24-hour format and three sizes | Yes | Yes, over other apps |
| Up to three coloured activity icons beside the clock | Yes | Yes |
| Request and answer text popups | Yes | Yes; can be hidden independently |
| Targeted HA dashboard popups with a timeout | Yes | Yes, over other apps |
| Play an external Assist reply on the display | Optional | FireTV Assist owns speech and audio routing |
| Wake-word music ducking | Music lowers during a request and returns after the reply or cancellation | Managed by FireTV Assist |
| Automatic music view and return after temporary popups | Configure in HA for the display | Custom dashboard / Native KS / Off |
| Remote quick-control picker | — | Dashboard, light, switch, heating and person tiles |
| Overlay viewer and screenshot API | — | Native overlay captures, including supported video surfaces |

The plugin does not depend on View Assist or VACA. It does not replace your voice assistant, generate answers, perform web searches, or change the selected TTS voice. Those belong to the selected Assist pipeline or external voice runtime.

## Requirements

- Kiosk Satellite **2026.10.42 or later**, Android **8.0/API 26 or later**, with a working Home Assistant connection.
- For external voice responses: a supported Assist satellite in HA, configured with an assistant. [Echo Dot Assist](https://github.com/Gamer92000/echo-dot-assist), developed by [Gamer92000](https://github.com/Gamer92000), and FireTV Assist are the tested integrations. A normal unmodified Amazon Echo running only Alexa is not an HA Assist satellite.
- For dashboard popups: existing HA dashboard views and, for voice-driven navigation, an HA automation or script emitting the event described below.
- On Fire TV: Android **Display over other apps** permission. Open KS once after installation to initialise its overlay context.
- For a music display: an existing HA media player/group and either your own music dashboard or KS Now Playing.

Other HA Assist microphones may work if they expose the same satellite, assistant-selector and pipeline events. They are not certified by this release. See [compatibility and limitations](docs/compatibility.md).

## Installation

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=baileyboy0304/ks-amazon-extras)

1. Open **Settings → Plugin Manager** and enable plugins.
2. Choose **Add plugin**, enter `https://github.com/baileyboy0304/ks-amazon-extras`, and select **Preview**.
3. Review the details, choose **Trust and install**, then enable **Kiosk Satellite Amazon Extras** from its entry row.

The install button requires a published GitHub Actions release. Community directory availability follows approval by the Kiosk Satellite maintainers. For local development, use **Plugin Manager → Developer Tools → Install from ZIP** with the built plugin ZIP.

## Echo Dot with a display

Install this plugin **on the KS display**, not on the Dot. Configure the Dot's HA connection and assistant in Echo Dot Assist first.

| Section | Set this | Example |
| --- | --- | --- |
| Device | **Device type** | `Echo Dot` |
| Device | **Assist microphone** | Your Dot's `assist_satellite.example_dot` |
| Assist | **Display Assist responses** | On |
| Assist | **Show speech text** | On for captions; Off for dashboard visuals without a separate text popup |
| Audio | **Assist replies on this display** | On if the display should speak the Dot's HA Assist replies |
| Audio | **Reply volume** / **Music level during Assist** | Start with `75` / `25` and adjust for the room |
| Display | **Home dashboard** | Select your existing dashboard and home view |
| Display | **Keep dashboard ready** | Select a lightweight view, such as weather |

![Portal Assist text and spoken reply settings](docs/screenshots/portal-assist-audio.jpg)

**Replies on the display:** configure the Dot to remain silent separately to avoid hearing two copies. In the standard HA Assist bridge, the plugin obtains the reply audio and ducks the display's music. Reply volume is a proportion of the display's hardware volume; it is not an independent system volume.

**Music ducking:** music lowers when the paired microphone starts a request and returns after the spoken reply finishes. Cancelling a request also restores the music. The plugin discovers the microphone's supported interaction signals automatically. See [microphone integration details](docs/native-microphone-ducking.md).

## Fire TV with FireTV Assist

Install the plugin in KS **on the Fire TV**. FireTV Assist continues to own the microphone, echo cancellation, music, speech, ducking and TV/Cube audio selection.

| Section | Set this | Example |
| --- | --- | --- |
| Device | **Device type** | `FireTV` |
| Device | **Assist microphone** | The Cube's `assist_satellite.example_cube` |
| Assist | **Display Assist responses** | On |
| Assist | **Show speech text** | Off for a lean-back experience; On for captions |
| FireTV Assist audio | **Audio handled by FireTV Assist** | On |
| FireTV Assist audio | **Detected TV state** | Leave blank for automatic discovery; override only if necessary |
| Display | **Run KS in background** | On |
| Display | **Keep dashboard ready** | An existing lightweight HA view |

![Fire TV audio ownership controls](docs/screenshots/firetv-audio.jpg)

Choose **Auto**, **Cube speaker** or **TV** in FireTV Assist itself. Amazon Extras reads Assist's detected TV state, evidence and selected/active audio outputs; it does not run a second CEC detector. Missing or unavailable state stays **Unknown**. These readings are diagnostics, not commands to turn the TV on or change its volume.

Keep **KS local Sendspin disabled** when FireTV Assist supplies the same music. Select the Assist player or its Music Assistant group as **Music playback entity** so the visuals follow its playback state.

### Enable Display over other apps

This Android permission lets KS draw the clock and popups over TV apps. On Fire TV, grant it from a computer using ADB:

1. On the Fire TV, open **Settings → My Fire TV → Developer options** and enable **ADB debugging**. If Developer options is hidden, select the device name under **About** seven times, then return to My Fire TV.
2. Find its address under **About → Network**. Connect using the command below and accept the debugging prompt on the TV. Replace `FIRE_TV_IP` with that address.
3. Grant and check the overlay permission:

```sh
adb connect FIRE_TV_IP:5555
adb -s FIRE_TV_IP:5555 shell appops set me.jxl.kiosk_satellite SYSTEM_ALERT_WINDOW allow
adb -s FIRE_TV_IP:5555 shell appops get me.jxl.kiosk_satellite SYSTEM_ALERT_WINDOW
```

The last command should report **allow**. Open KS once, then return to your TV app. Enable **Show clock** in Amazon Extras to display the clock. See Amazon's [ADB connection guide](https://developer.amazon.com/docs/fire-tv/connecting-adb-to-device) for computer setup.

### Music display

Choose under **Music display**:

- **Custom dashboard:** show any existing HA music view as an overlay. Set **Music playback entity** to the player or group to follow, then choose **Music dashboard**. For example, follow `media_player.example_music_group` and display `music/now-playing`, containing artwork, track information and playback controls.
- **Native KS:** open KS's full-screen Now Playing interface for the externally followed MA player/group. Configure that same group under KS Media Player. This brings KS forward; it is not an overlay over a TV app.
- **Off:** leave music playback alone without opening a music screen.

For Native KS, disable KS's separate automatic launch-on-play option so that one controller owns navigation. Enable **Keep playing when dismissed** if playback should continue when the player closes.

Set **Close music display after stopping** to `30` for a 30-second pause/stop delay. `0` disables automatic close on stop. **Close music display immediately** overrides that delay. TV Off/Unknown hides the automatic music screen. When TV state becomes On while music is already playing, the plugin re-evaluates the music view without needing a new track or a separate music-screen automation.

A requested weather or camera popup temporarily replaces the music view. When it closes, eligible music visuals return. **Dismiss popups** deliberately suppresses music visuals until a new playback/viewing session or **Show music display**. Neither action stops the music.

## Clock and activity indicators

![Clock size and three example activity indicators](docs/screenshots/clock-indicators.jpg)

Under **Clock**, enable **Show clock**, choose 12- or 24-hour time, and select a size. **Medium** is the default. Icons and the opaque background scale with the time; each device has its own setting.

| Size | Time font | Activity icon | Time font at 2× display scale | Icon at 2× display scale |
| --- | --- | --- | --- | --- |
| Small | 6 sp | 5.5 × 5.5 dp | **12 px** | **11 × 11 px** |
| Medium (default) | 12 sp | 11 × 11 dp | **24 px** | **22 × 22 px** |
| Large | 24 sp | 22 × 22 dp | **48 px** | **44 × 44 px** |

The pixel examples use Android density 320 dpi (2×) and 100% font size, as on the Fire TV Cube used for these screenshots. Other display/font scales change the pixel sizes. The background fits the time and enabled icons, so its total width varies with the time format and indicator count. Small is one-quarter of Large; Medium is one-half. For the illustrated 24-hour clock with three activity icons, measured background sizes were **Small: 76 × 16 px**, **Medium: 148 × 32 px**, and **Large: 300 × 65 px**. These are examples of the complete clock badge, including its padding.

Under **Activity indicators**, add up to three entries:

| Purpose | Example entity | Icon | On / Off colours |
| --- | --- | --- | --- |
| Heating active | `binary_sensor.example_heating` | `mdi:fire` | Orange / grey |
| Door open | `binary_sensor.example_door` | `mdi:door` | Amber / grey |
| Washing cycle | `binary_sensor.example_laundry` | `mdi:washing-machine` | Cyan / grey |

![Activity indicator entity, icon and colour editor](docs/screenshots/indicator-editor.jpg)

Use a binary entity whose meaning is reliable for your installation. The plugin displays the entity's state; it does not infer boiler operation or verify a heating integration. Unknown/unavailable states are dim grey. Numeric values above zero also count as active. Indicators are shown to the left of the clock in list order.

## Dashboard popups and HA automations

Amazon Extras displays your HA views; it does not create those views or install voice phrases. The supplied [example automation](examples/show-weather.yaml) demonstrates a conversation trigger and a targeted popup. Replace its example satellite and path with your own.

```yaml
action: # inside an automation
  - event: ks_visual_popup
    event_data:
      target: assist_satellite.example_cube
      kind: dashboard
      path: example-dashboard/weather
      duration: 30
      show_speech: false
```

Paths are dashboard/view routes **without a leading slash**, hostname or query string. The target can be the selected microphone entity or a configured display-identity entity. `duration: 0` keeps the popup open. `show_speech: false` hides the separate speech text overlay for that request; it does not silence the spoken response.

The event only requests a visual. A spoken forecast still needs to be generated by the HA conversation/automation path. A fixed phrase such as “Here is the weather” is not a forecast. The example is intentionally a navigation example; use HA weather data or your existing assistant to construct the spoken answer.

Webcams, weather, room temperatures, maps and general-knowledge answers all use this same dashboard event. Images and answer lookup belong in HA. For maps, supply your own map view. For answer cards, update their content before requesting the popup so old content is not briefly shown.

**Dashboard presentation** defaults to Auto: Fire TV requests display-only presentation; Dot-paired displays request interactive presentation. Hiding controls requires support in the dashboard/card; it cannot remove arbitrary controls from every third-party card. Fire TV dashboard overlays do not automatically accept remote input.

**Keep dashboard ready** retains the selected view between popups and uses KS's authenticated HA session. Prefer weather or another lightweight page; a permanently loaded camera consumes streaming resources. Cold start, HA reconnection and third-party card startup can still take time. A preparation spinner means the requested view is not ready; failures are reported rather than replaced with a stale page.

### Target the display directly (optional)

For voice requests, set the event's `target` to the selected **Assist microphone**, as in the example above. The paired screen then receives the popup.

**Device → Display identity (optional)** provides a second address for automations that should select a screen directly. For example, a doorbell automation can target the hallway screen regardless of which microphone is paired with it:

1. In HA, open **Settings → Devices & services → Devices** and select that Kiosk Satellite display.
2. Choose one of its entities, such as `sensor.hallway_display_battery`, in the plugin's **Display identity** field.
3. Use `target: sensor.hallway_display_battery` in the dashboard event.

The entity identifies the screen; its battery reading has no effect on whether the popup opens. For a setup using only microphone-targeted requests, leave this field blank.

See [event contract and dashboard behaviour](docs/dashboard-events.md) and [dashboard session handling](docs/dashboard-session.md).

## Fire TV quick controls

![Actual Fire TV picker with Weather selected using the remote D-pad](docs/screenshots/firetv-picker-dashboard.png)

*Left/Right selects a tile; OK opens it. The weather view offers Back to return to Quick controls.*

![Reading lamp selected with remote brightness and action hints](docs/screenshots/firetv-picker-light.png)

*A dimmable light shows its current level and Up/Down brightness hints. The example lamp and fan are simulated HA entities.*

![Quick controls with generic dashboard, light and device tiles](docs/screenshots/firetv-picker.jpg)

In **Quick controls**, set a title and add up to 16 tiles. Select existing HA entities or dashboard views; example names do not create devices.

| Tile | Example | Remote behaviour |
| --- | --- | --- |
| Dashboard | Weather → `example-dashboard/weather` | OK opens the view |
| Light | Reading lamp → `light.example_reading_lamp` | OK toggles; Up/Down adjusts brightness by 10% where supported |
| Device | Desk fan → `switch.example_fan` | OK runs Toggle, On or Off |
| Heating | Office + bedroom thermostats | Up/Down selects a boost duration; OK applies it |
| Where is | `person.example_person` + your map view | Opens the configured view with the selected person |

**Heating is integration-specific:** it currently supports Velair-managed Versatile Thermostat rooms, not arbitrary thermostats. A tile contains one to five rooms. Boost duration choices are 30/60/120/180 minutes. All targets are validated before commands begin; partial failure is reported, not silently rolled back. Cancelling a boost restores normal control and does not necessarily turn heating off.

### Open the picker

**From Home Assistant:** in the plugin's **Actions** section, choose **Configure Show quick controls**, enable **Expose to Home Assistant**, and save. This requires **ESPHome → Native entities** to be enabled in KS. Add the resulting button from the kiosk's ESPHome device to an HA dashboard. Pressing it opens the picker on that Fire TV. The same action can be assigned to a KS drawer shortcut or gesture.

**From the Fire TV remote while watching another app:** install the [KS Quick Controls launcher](companion/quick-controls/README.md), then use a remote-button mapper such as Sidekick (https://www.amazon.com/gp/product/B0HNDLWBJM) to assign a spare button on a FireTV Voice Remote Pro to the **KS Quick Controls** app. Press that button to open the picker over the current TV app; press it again to close it. The launcher APK and source are included in the release bundle.

### Use the remote

- **Left / Right:** select a tile; the highlight shows which one is active.
- **OK:** open a dashboard or perform the selected tile's action.
- **Up / Down:** change brightness or boost duration where the tile supports it.
- **Back:** return from a dashboard to the picker; press Back again to return to the TV app.

The picker closes after 60 seconds without input. See [quick controls](docs/quick-controls.md) for launcher installation, action links and storage details.

**Save/load:** choose File Editor or Samba under **Picker storage add-on**. Saving writes the picker title and tiles to HA `www/ks-quick-controls`; loading offers a confirmation before replacing them. These operations need HA Supervisor and the selected add-on. They do not transfer microphone, audio or other device settings. The optional import/export page on port 2326 supports installations without those add-ons.

## Overlay viewer and screenshot API

FireTV mode provides `http://DEVICE-IP:2327/overlay`. Sign in with that device's **KS Remote Admin password**, then use **Refresh** or **Download screenshot**. Settings also offer **Overlay viewer → Capture now**; KS settings cannot embed the preview image itself.

The capture uses actual attached overlay buffers and supported separate video surfaces. It does not capture the underlying TV programme, substitute the KS home page, or re-render a separate webpage. Areas outside the overlay are transparent.

```sh
curl -X POST "http://DEVICE-IP:2327/api/overlay/captures" \
  -H "Authorization: Bearer $KS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"expected_dashboard_path":"/example-dashboard/weather"}'
```

The response contains a unique `capture_id`, UTC timestamps, `overlay_visible`, `dashboard_path`, dimensions, `capture_complete`, `image_url` and `errors`. Download `image_url` using the same bearer token: it identifies the exact capture described by the metadata. Missing/empty/unreadable video is reported as incomplete, not success. A visible clock alone counts as an overlay; pass an expected dashboard path when testing a dashboard.

Read the [complete capture API](docs/overlay-capture-api.md) for authentication, examples, errors, retention and video limitations. Port 2327 and its settings are disabled in Echo Dot mode.

## Background operation and sleep

**Prevent Fire TV sleep** holds a display wake lock while the plugin runs. Some Fire OS builds also enforce independent system idle policies; the switch does not grant root, rewrite system timeouts or prevent explicit power-off. Check the **Sleep protection** reading rather than assuming every firmware behaves identically.

After a background-only KS restart, the SDK may not yet provide the Android overlay context. Opening KS once initialises it. **Recover overlays through Home Assistant** is an optional signal for a separately configured recovery automation; it is not a self-contained auto-start fix. Leave it off unless that automation and its device mapping exist. See [recovery contract](docs/ha-overlay-recovery.md).

## Data access and privacy

- The plugin uses KS's existing authenticated HA connection for entity discovery/states, selected Assist pipeline events, dashboard content and requested control actions. Recognised requests, answer text and audio URLs are processed to provide the configured visuals/replies.
- Dashboard pages and their embedded resources load from your HA instance and any services those pages reference. Those pages retain their own privacy policies and authentication requirements.
- There is no plugin analytics service or developer-operated cloud endpoint. KS's own update checks, HA integrations, voice services and dashboard resources are separate.
- Settings and limited recovery/session state are stored in KS. Debug/status messages may include configured entity IDs and dashboard paths. Do not share full settings or logs without reviewing them.
- The Fire TV viewer (2327) and optional picker transfer server (2326) are local HTTP services authenticated through KS Remote Admin (2324). Use a trusted network; do not expose them directly to the Internet. Capture images and metadata are retained only in bounded in-memory storage.
- Picker exports contain labels, entity IDs and dashboard paths. **HA files under `www` are readable without HA authentication**, even though save/load operations are authenticated. They contain no saved passwords or person coordinates, but names and entity IDs may still be private. Use the optional manual transfer method if that storage model is unsuitable.
- Samba save/load reads the selected add-on's connection credentials into memory through HA; they are not written into picker exports. Third-party dependencies and their licences are listed in [NOTICE](NOTICE) and `assets/licenses/`.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| No external voice response | Select the correct HA microphone and verify its assistant selector; refresh microphone discovery. Check that Display Assist responses is enabled. |
| Two spoken replies | Configure a single audio owner. Fire TV uses Assist; a Dot/display setup needs the Dot silenced separately or the display replay disabled. |
| Music stays quiet | Check the microphone returns to idle/off, the native interaction sensor if used, and whether another audio holder is active. The native interaction guard is 90 seconds; it is a failsafe, not the normal release path. |
| Dashboard spinner or timeout | Verify the path exists, HA is signed in, required custom cards are installed and the view loads normally. Inspect dashboard readiness. A failed view is retried on a later request. |
| Clock missing after restart | Check overlay permission, Show clock, and the initialization reading; open KS once. Background recovery requires its separate HA automation. |
| Screenshot contains only a clock | No dashboard is visible; request a capture with the expected dashboard path to detect this explicitly. |
| Picker save/load fails | Check Supervisor access, the selected File Editor/Samba add-on and its running/configured state. Use manual transfer if Supervisor is unavailable. |

## Documentation and development

- [All settings and action links](docs/settings-reference.md)
- [Compatibility and limits](docs/compatibility.md)
- [Build, checks and store submission](docs/build-and-submit.md)
- [Release validation](docs/validation.md)
- [Release history](CHANGELOG.md)

## Credits

- **[Gamer92000](https://github.com/Gamer92000)** — developer of [Echo Dot Assist](https://github.com/Gamer92000/echo-dot-assist), which brings Home Assistant voice capabilities to supported Echo devices.
- **[R0rt1z2](https://xdaforums.com/t/unlock-root-twrp-unbrick-amazon-echo-dot-2nd-gen-2016-biscuit.4761416/)** — the extensive Echo unlock, root and recovery work shared on XDA that makes projects such as Echo Dot Assist possible. Follow the model-specific XDA instructions linked from Echo Dot Assist.
- **[Pro-me3us](https://xdaforums.com/t/unlock-magisk-twrp-firetv-3nd-gen-cube-gazelle-ps7717.4800530/)** — Fire TV Cube generation 3 unlock work and documentation on XDA.
- **[jxlarrea](https://github.com/jxlarrea)** — Kiosk Satellite and its plugin platform.

Licensed under [Apache-2.0](LICENSE), with third-party notices included. Independent community software; not affiliated with or endorsed by Amazon or the Kiosk Satellite project.
