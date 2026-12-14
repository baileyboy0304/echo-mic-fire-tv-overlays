# Settings reference

Settings are saved per device. The same release serves both device types. Entity IDs below are examples, not automatically created entities.

## Device

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Device type (`deviceType`) | `"Echo Dot"` | Echo Dot: install on the KS display paired with the Dot. FireTV: install on the Fire TV running KS and Cube Assist. |
| Assist microphone (`satellite`) | `""` | Choose the HA assist_satellite entity. Its device ID, assistant selector and native speaker are discovered automatically. |
| Display identity (optional) (`displayEntity`) | `""` | Optional direct target for this screen. Select an entity from this Kiosk Satellite device, for example its battery sensor, then use that entity as the target in a ks_visual_popup event. Voice requests normally target the Assist microphone. |

## Quick controls

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Picker title (`pickerTitle`) | `"Quick controls"` | Heading shown above the dashboard and control tiles. **FireTV only.** |
| Picker tiles (`pickerTiles`) | `[]` | Up to 16 scrolling tiles. Light: Up/Down dims by 10%. Heating: Up/Down chooses a boost for 1–5 devices; OK applies it. Save and load pickers below. **FireTV only.** |
| Picker storage add-on (`pickerStorageMethod`) | `"File Editor"` | Install and start File Editor or Samba share in Home Assistant, then select it here. Picker files are saved in www/ks-quick-controls using each device name. **FireTV only.** |

## Save picker

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Filename (`pickerSaveFilename`) | `""` | Destination file, based on this unit’s device name. **FireTV only.** |

## Load picker

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Load picker (`pickerSavedConfig`) | `""` | Open this list to choose a saved configuration from Home Assistant. Then confirm the load below. **FireTV only.** |

## Advanced picker file transfer

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Enable separate import/export page (`pickerTransferEnabled`) | `false` | Optional browser file downloads/uploads on port 2326. Normal Save picker and Load picker work directly in Quick controls. **FireTV only.** |

## Display

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Dashboard presentation (`dashboardPresentation`) | `"Auto"` | Auto hides marked action controls on Fire TV and keeps them on Dot-paired displays. Views can override this. Embedded apps must support the presentation contract; this does not enable remote input on overlays. |
| Prevent Fire TV sleep (`preventSleep`) | `false` | Holds a display wake lock while the plugin runs. Some Fire OS builds still apply system idle timers: see Sleep protection below and the ADB setup guide. Device timeout changes persist independently of this switch. Explicit power-off remains available. **FireTV only.** |
| Run KS in background (`runInBackground`) | `true` | Return to the previous TV app after initialization. Requires Android display-over-other-apps permission. **FireTV only.** |
| Home dashboard (`homeDashboard`) | `""` | Existing Home Assistant view to use as the home destination. **Echo Dot only.** |
| Keep dashboard ready (`preloadDashboard`) | `""` | Keep this HA view loaded between popups to avoid repeated HA startup. Choose a light view, such as weather, without continuous camera streams. |
| Room temperature dashboard (`temperatureDashboard`) | `"kiosk-satellite/thermostat"` | One HA view accepting a room or entity in the popup data. Legacy temperature events use this view. |
| Image dashboard (`imageDashboard`) | `"kiosk-satellite/image"` | HA view accepting an image URL and title. Legacy image events use this view. |
| TV dashboard route (`tvDashboard`) | `"kiosk-satellite/tv"` | Touch-display TV route: opens the native KS app launcher on Echo Dot/Portal displays. Fire TV ignores this route and uses its own Home screen. |
| Recover overlays through Home Assistant (`haOverlayRecovery`) | `false` | Report missing background initialization to HA. Requires the Echo Mic and Fire TV Overlays recovery automation and this device in its mapping. HA may briefly bring KS forward, then return to your TV app. **FireTV only.** |

## Assist

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Display Assist responses (`externalAssistEnabled`) | `true` | Follow the selected external microphone and its Assist responses. |
| Show speech text (`speechTextEnabled`) | `true` | Show recognised requests and spoken-answer text in a separate popup. Turn off to keep spoken audio and dashboard visuals without text over the screen. |
| Speech popup timeout (`speechSeconds`) | `20` | Seconds; 0 keeps the popup open. |

## Audio

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Assist replies on this display (`externalReplyAudio`) | `false` | Keep the Dot silent separately. Plays replies on this display with music ducking from the listening event. **Echo Dot only.** |
| Reply volume (`externalReplyVolume`) | `75` | Percentage of this device hardware volume. **Echo Dot only.** |
| Music level during Assist (`externalDuckPercent`) | `25` | Percentage of the previous KS media level. Fire TV apps additionally receive an Android audio-focus duck request; app support varies. **Echo Dot only.** |

## FireTV Assist audio

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Audio handled by FireTV Assist (`fireTvAssistAudio`) | `false` | YES: follow FireTV Assist audio ownership and read its TV state/evidence. Set Auto / Cube speaker / TV in Assist. KS never replays external speech on FireTV. NO leaves native device audio configuration in charge and stops following Assist routing status. Keep local KS Sendspin off when Assist supplies music. **FireTV only.** |
| Detected TV state (optional override) (`assistTvStateEntity`) | `""` | Leave empty to discover the Detected TV state sensor on the selected Assist microphone device. On / Off are used as reported; missing, unavailable or other states remain Unknown. **True only.** |

## Clock

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Show clock (`clockEnabled`) | `true` | Show the time overlay. |
| 24-hour clock (`clock24h`) | `true` | Use 24-hour time; disable for 12-hour time. |
| Clock size (`clockSize`) | `"Medium"` | Scales the time, activity icons and background together. Small: quarter size; Medium: half size; Large: original size. |

## Activity indicators

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Activity indicators (`activityIndicators`) | `[]` | Up to three icons left of the clock. Unknown states are dim grey. Binary entities are recommended; numeric sensors above zero also count as on. |

## Music display

| Setting | Default | Purpose and availability |
| --- | --- | --- |
| Music display (`musicDisplay`) | `"Custom dashboard"` | Custom dashboard opens your chosen Home Assistant music view over TV apps. Native KS opens the full-screen KS Now Playing interface. Off keeps music playback without an automatic music screen. **FireTV only.** |
| Music playback entity (`musicEntity`) | `""` | The HA entity of the same Music Assistant player/group selected in KS Media Player. Used for pause/stop/unavailable state; never controls audio. **FireTV only.** |
| Music dashboard (`musicDashboard`) | `""` | Automatically shown while music plays and Assist reports TV On. Returns after speech or temporary popups close; no music-screen automation needed. **Custom dashboard only.** |
| Close music display after stopping (`musicStopSeconds`) | `30` | Seconds after playback stops or pauses. Zero disables automatic close on stop. TV Off or Unknown still hides it. **FireTV only.** |
| Close music display immediately (`musicCloseImmediately`) | `false` | Hide the music overlay as soon as playback stops or pauses. Overrides the close delay; does not stop audio or close other dashboards. **FireTV only.** |

## Actions

Actions can be assigned to KS gestures, drawer shortcuts or exposed Home Assistant buttons. The plugin settings action row configures that exposure; it is not itself a run button.

- **Dismiss popups** — `ks://plugin/echo-mic-fire-tv-overlays/dismiss`
- **Preview clock and indicators** — `ks://plugin/echo-mic-fire-tv-overlays/previewClock`
- **Preview speech popup** — `ks://plugin/echo-mic-fire-tv-overlays/previewResponse`
- **Refresh microphone discovery** — `ks://plugin/echo-mic-fire-tv-overlays/checkStatus`
- **Initialize display overlays** — `ks://plugin/echo-mic-fire-tv-overlays/initialize`
- **Inspect dashboard readiness** — `ks://plugin/echo-mic-fire-tv-overlays/inspectDashboard`
- **Show music display** — `ks://plugin/echo-mic-fire-tv-overlays/showMusic`
- **Show quick controls** — `ks://plugin/echo-mic-fire-tv-overlays/showPicker`
- **Toggle quick controls** — `ks://plugin/echo-mic-fire-tv-overlays/togglePicker`
