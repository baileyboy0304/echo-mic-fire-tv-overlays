# Native microphone ducking

For Echo Dot-paired displays, Echo Mic and Fire TV Overlays discovers a binary sensor ending in
`_native_voice_interaction` on the selected microphone's HA device. Compatible
Echo Dot Assist exposes this only in native voice mode.

The plugin uses its existing persistent music-channel ducking controller during
listening and processing. It restores this channel when the interaction ends,
is cancelled, or becomes unavailable. Master and Music Assistant volume are not
changed. The speech adapter independently keeps playback ducked until the reply
finishes. A missing interaction-end signal is bounded to 90 seconds.

Microphones without this sensor continue through the existing Assist bridge.

