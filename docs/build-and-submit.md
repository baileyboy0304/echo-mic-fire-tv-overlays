# Build and submit

## Reproducible source build

Install Python 3.10+, JDK 21, Node.js 22 and Android SDK platform/build-tools 35. Set `JAVA_HOME` and `ANDROID_HOME` where needed. The repository includes the SDK interfaces and checksum-verified third-party JARs; the SDK implementation is supplied by KS at runtime.

```sh
python3 tools/build.py --android-platform 35
python3 tools/test.py
```

Build first: controller tests compile against the SDK JAR generated in `dist`. The tests exercise routing, discovery, media ducking, completed/cancelled voice turns, picker controls/storage, dashboard readiness, native view lifecycle and DEX bridge retention. They do not operate real household devices.

Build outputs:

- `dist/echo-mic-fire-tv-overlays-1.3.33.zip` — installable plugin, not a source archive.
- `dist/echo-mic-fire-tv-overlays-1.3.33.zip.sha256` — checksum.
- `dist/kiosk-satellite-plugin.json` — release manifest, identical to the manifest inside the ZIP.
- `dist/kiosk-plugin-sdk-1.jar` — local compile-time artifact; do not attach as a plugin release asset.

The licence, original dependencies, their hashes and jcifs-ng sources are included so recipients can rebuild with modified dependencies. No private signing key is needed to build/install the plugin. The optional external remote helper has a separate signing/trust relationship.

## GitHub release

Publish this repository as `baileyboy0304/echo-mic-fire-tv-overlays`, public, with one plugin per repository. If the repository name changes before submission, update the README install button and repository URL together. Keep the plugin ID `echo-mic-fire-tv-overlays` stable.

1. Commit the complete source, documentation, screenshots, recognised LICENSE and workflows. Do not commit `dist`, generated `build` folders, local credentials, settings backups or test-device captures other than the reviewed generic documentation images.
2. Confirm the Build and test workflow passes.
3. Create a stable GitHub release with tag **v1.3.33**, matching the manifest version.
4. The **Release** workflow builds, tests and attaches the ZIP, checksum and manifest using the GitHub Actions identity. Do not upload those assets by hand: KS and the store checker require Actions-uploaded release files.
5. Verify the Release workflow succeeds and the three assets appear. The workflow can also be dispatched against an existing release tag.

## Store submission

Use the current official checker from a clone of the SDK repository:

```sh
git clone https://github.com/jxlarrea/kiosk-satellite-plugins.git
cd kiosk-satellite-plugins
python3 tools/community_plugins.py check https://github.com/baileyboy0304/echo-mic-fire-tv-overlays
```

Set `GITHUB_TOKEN` only if needed for API rate limits. The online check requires the public repository and Actions-built release; a locally validated ZIP alone cannot pass those publication checks.

Submit from the repository owner's GitHub account using the official [Submit a plugin issue](https://github.com/jxlarrea/kiosk-satellite-plugins/issues/new/choose), supplying the repository URL. Approval is by the upstream maintainers. Subsequent stable releases are discovered through the existing store process.

See the [current submission requirements](https://github.com/jxlarrea/kiosk-satellite-plugins#submit-your-plugin).

## Optional remote launcher

The workflow also attaches the signed Quick Controls launcher and checksum from `companion/quick-controls`. Its source and rebuild instructions are in that folder. The plugin ZIP itself is built from source by the release workflow.
