# Overlay Quick Controls launcher

A small Android launcher for the Echo Mic and Fire TV Overlays picker. Assign it to a remote shortcut to open Quick controls over the current TV app.

## Install and assign a remote button

1. Enable Echo Mic and Fire TV Overlays in KS, select **FireTV**, and configure the **Quick controls** tiles.
2. Connect ADB to the Fire TV as described in the [main guide](../../README.md#enable-display-over-other-apps).
3. Download [overlay-quick-controls-0.1.1.apk](overlay-quick-controls-0.1.1.apk) and install it:

```sh
adb -s FIRE_TV_IP:5555 install -r overlay-quick-controls-0.1.1.apk
```

4. Open your remote-button mapper, such as Sidekick. Choose the button or shortcut, select its **launch app** action, and choose **Overlay Quick Controls**. Exact menu labels depend on the mapper.
5. Press the assigned button while watching a TV app. The picker opens over it. Press the same shortcut again to close it, or use **Back**.

Once open, Left/Right selects a tile, OK activates it, and Up/Down adjusts supported tile values. Back from a dashboard returns to the picker; Back again returns to the TV app. KS must have its overlay permission and have been opened once after installation.

## Source and verification

The launcher sends a package-scoped toggle request to KS and immediately closes. The manifest, Java source and drawable resources are included here under the repository's [Apache-2.0 licence](../../LICENSE).

The prebuilt APK is signed with the public certificate pinned by Echo Mic and Fire TV Overlays:

```text
80a8466ff3a162872dc39ec08426f4077a0cf02ca20127f8c498bea2a8a557b8
```

Its file checksum is in [overlay-quick-controls-0.1.1.apk.sha256](overlay-quick-controls-0.1.1.apk.sha256). The application ID is `com.mph1970.ks.pickercontrol`; the launcher activity is `.MainActivity`.

## Build from source

Install Java 21, Android platform 35 and build-tools 35.0.0. Set `JAVA_HOME`, `ANDROID_HOME` and `KS_PICKER_SIGNING_PASSWORD`, then run:

```sh
python3 build.py --keystore /path/to/signing.p12 --alias picker
```

This produces a signed APK in `build/` and prints its certificate fingerprint. A custom signing key requires the matching fingerprint in the plugin's `PickerTrust.java` and a rebuilt plugin. The distributed plugin accepts the release certificate above. Maintain the same key for compatible launcher updates.
