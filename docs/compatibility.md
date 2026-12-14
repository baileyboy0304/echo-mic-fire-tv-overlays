# Compatibility and limitations

## Earlier pre-listing installations

Version 1.3.33 introduces the final plugin ID `echo-mic-fire-tv-overlays`. KS treats it as a separate plugin from versions 1.3.32 and earlier. Save the earlier plugin's settings, disable that installation, then configure and enable the renamed plugin. Settings are not automatically transferred between plugin IDs.

Update any plugin action links or HA recovery mappings to the new ID. The `ks_visual_popup` event contract is unchanged. The companion launcher retains its Android application ID and signing certificate, so version 0.1.1 updates the existing launcher and preserves remote-button mappings.

## Supported configurations

The same plugin package supports Android 8+ KS displays paired with Echo Dot Assist and Fire TV Cubes running FireTV Assist. Settings select behaviour. No separate Portal/Fire TV fork is needed.

External speech discovery uses the HA device registry, the selected `assist_satellite` entity and an assistant selector belonging to that device. The standard bridge follows HA Assist pipeline/debug events. Those interfaces can change across HA versions; unrelated microphones are not guaranteed compatible just because they have an `assist_satellite` entity.

For native voice mode, a compatible Echo Dot Assist build publishes a binary sensor ending `_native_voice_interaction` on the selected microphone's HA device. The plugin uses that to duck while listening and processing, restores on off/unavailable/cancellation, and bounds a missing end event to 90 seconds. It does not install Echo Dot Assist or a native runtime's spoken-reply adapter. Stock Echo Dot Assist without that sensor continues through the standard bridge.

FireTV Assist must provide its Detected TV state for automatic TV/music reconciliation. Unknown is not inferred as On or Off. Explicit dashboard requests can arrive while TV-state detection is catching up. Audio stays owned by Assist: the plugin neither replays Fire TV speech nor changes Cube/TV volume, mute or audio focus.

## External components

| Component | Needed for |
| --- | --- |
| Home Assistant views and voice automation | Voice-driven weather, camera, temperature, maps and knowledge dashboards |
| Existing HA music dashboard | Custom music artwork, track information and controls |
| Music Assistant | Following a MA group and Native KS Now Playing |
| File Editor or Samba add-on + Supervisor | Native picker save/load into HA |
| Compatible Quick Controls helper + remote mapping | Opening the picker from a mapped remote shortcut while another app is in front |
| Velair-managed Versatile Thermostat | Heating boost tiles |
| Separate bounded HA recovery automation | Opt-in background overlay initialisation recovery |

None of these components is installed by the plugin ZIP. Basic clock/indicators do not require all of them.

## Known limits

- Native KS Now Playing is a foreground screen, not an Android overlay. Backgrounding some streaming apps can pause playback.
- Arbitrary HA cards may need their own responsive styles/readiness support. The plugin's presentation mode does not automatically make every third-party dashboard remote-controllable.
- The screenshot API captures plugin overlays only. Protected, missing or ambiguous video layers are explicit capture failures. Uniform video may conservatively be marked incomplete.
- The optional wake lock cannot override every Fire OS system idle policy. Explicit power-off remains available.
- The current SDK can require KS to enter the foreground once after a background-only restart before the plugin gets its Android overlay context. The recovery event is an opt-in integration point, not an embedded HA automation.
- No guarantees are made for every Android firmware, external microphone, streaming application or future HA/KS API revision.
