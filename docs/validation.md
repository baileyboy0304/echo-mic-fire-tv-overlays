# Release validation

## Identity update 1.3.33

Version 1.3.33 adopts the name **Echo Mic and Fire TV Overlays** and the final plugin ID `echo-mic-fire-tv-overlays`. Plugin actions, settings transfer, overlay initialization events and the entry class use the new identity. The companion launcher is rebuilt as **Overlay Quick Controls 0.1.1** using its existing signing certificate and application ID.

The build and regression suite checks the new manifest identity, entry-class source, runtime branding and launcher text, alongside the existing behavioral tests. Hardware observations below describe the previously tested runtime; the renamed plugin has not been deployed to those devices as part of publication.

## Documentation release 1.3.32

Version 1.3.32 includes README changes describing the supported setups and remote-button mapping. The runtime implementation is unchanged from 1.3.31; only version metadata differs. The hardware checks below were performed with 1.3.31. Each release workflow builds and runs the regression suite again.

## Local checks — 14 December 2026

- Built using Android platform 35 and the declared API 26 minimum.
- Offline Java/Node regression tests cover discovery, audio ownership, music ducking, completed/cancelled voice turns, picker controls/storage, dashboard readiness and native-view lifecycle.
- The capture-scene regression exercises the actual production scene-selection method, including the interval between the readiness callback and visible dashboard reveal. A hidden panel or outstanding loading indicator now keeps capture status incomplete.
- Packaged DEX retains runtime WebView readiness annotations.
- The upstream Community Plugins validator fetched on 14 December 2026 accepts the manifest and plugin ZIP.
- The declared minimum KS version remains 2026.10.42; the plugin does not use the newer native-dashboard plugin capabilities.
- Release archives are checked recursively for known private credentials, household identifiers and private keys. Local documentation links and screenshot metadata are checked.

## Hardware validation boundary

The preceding 1.3.30 package was installed on both a Portal display and Fire TV Cube. Its device checks covered overlay initialization, a fresh weather capture, remote picker navigation, clock sizes and reply/cancellation music ducking. On 10 December, a Fire TV using KS 2026.12.12 also displayed and captured a weather request successfully.

Version 1.3.31 was installed and checked on a Fire TV Cube running KS 2026.12.12 on 14 December 2026. The installed checksum matched the release ZIP and saved plugin settings were unchanged. The overlay initialized successfully; FireTV Assist remained the audio owner, with local KS Sendspin disabled.

- Preparation captures reported `capture_complete: false` with `overlay_preparing`; a picker-launched weather capture containing only the loader and Back hint was correctly rejected as incomplete.
- Revealed weather and two separate webcam views produced complete captures of the actual overlays. Both cameras included a native video surface; successive captures had advancing decoded-frame counts and changing pixels inside the video region, excluding clock and timestamp areas.
- Image downloads matched their metadata SHA-256; retrieval by capture ID returned the same immutable metadata. Requests for a different dashboard were rejected as incomplete, and unauthenticated capture requests returned HTTP 401.
- D-pad Right/Left selection, OK to open weather, Back to the picker, and Back to the TV launcher worked. The clock remained available after closing the picker.
- An HA Assist conversation request generated a weather forecast and displayed the targeted weather overlay. This API test validates conversation routing and visuals, not acoustic playback or wake-word recognition.
- The viewer page served successfully with its Refresh and Download controls. A full browser/playback interaction test was not repeated for this capture-gate-only update.

The same Fire TV Cube was subsequently upgraded to the latest official KS release, **2026.12.17**, on 14 December 2026. The APK digest matched the upstream release and its signing certificate matched the installed app. Echo Mic and Fire TV Overlays 1.3.31 retained its checksum and settings and initialized successfully after the upgrade.

The weather conversation/overlay, both webcam views with advancing video frames, preparation-capture failures, immutable capture metadata and PNG hashes, D-pad picker navigation, Back handling and clock checks all passed again on KS 2026.12.17. FireTV Assist remained the audio owner. Capture authentication and viewer HTTP availability also passed. No compatibility fix was required.

## Publication checks

The published 1.3.31 release passed all official online submission checks on 14 December 2026. Run the online checker for each subsequent release using [Build and submit](build-and-submit.md). Passing automated checks is not store approval.
