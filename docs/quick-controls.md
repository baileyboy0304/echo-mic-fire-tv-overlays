# Quick controls

FireTV mode offers up to 16 tiles. Open plugin settings, set **Picker title**, and use **Add tile**. Choose the type, existing targets and icon, then save. Reorder rows using the normal KS list controls.

- **Dashboard:** choose an HA dashboard/view.
- **Light:** choose a light or lamp switch. OK runs Toggle/On/Off; Up/Down adjusts dimmable lights by 10 percentage points. A switch remains an on/off control.
- **Device:** choose a supported switch. Unknown state is not shown as off.
- **Heating:** choose one to five Velair-managed Versatile Thermostat rooms. Up/Down selects 30, 60, 120 or 180 minutes; OK applies the selected boost. The boost uses measured temperature +2 °C, rounded/clamped to the thermostat's range. HA/Velair owns expiry. Cancellation restores normal control. Every target is validated before commands; partial failures report the applied count without an automatic rollback.
- **Where is:** choose a person entity and a compatible map dashboard. The view must understand the supplied person selection; the plugin does not create that map.

## Open the picker

### From Home Assistant or a KS shortcut

Open **Echo Mic and Fire TV Overlays → Actions → Configure Show quick controls**, enable **Expose to Home Assistant**, and save. This requires **ESPHome → Native entities** to be enabled in KS. Add the resulting button from the kiosk's ESPHome device to an HA dashboard and press it to open the picker on the paired Fire TV. The action can also be assigned to the KS drawer or a gesture.

The action links are `ks://plugin/echo-mic-fire-tv-overlays/showPicker` and `ks://plugin/echo-mic-fire-tv-overlays/togglePicker`.

### From a Fire TV remote button

Install the bundled [Overlay Quick Controls launcher](../companion/quick-controls/README.md), then map a spare remote button or shortcut to launch **Overlay Quick Controls**, using a mapper such as Sidekick. Pressing that shortcut opens the picker over the current TV app; pressing it again closes it.

### Navigate

Left/Right selects tiles. OK activates the selected tile. Up/Down changes the value on tiles that support adjustments. Back from a dashboard returns to the picker; Back again closes it and returns control to the TV app.

The picker auto-closes after 60 seconds of inactivity. A picker-opened dashboard has a five-minute failsafe. Back from a dashboard returns to the picker; Back again gives control back to the underlying TV app.

## Save and load

1. Select the running **File Editor** or **Samba** add-on under **Picker storage add-on**. HA Supervisor/admin access is required.
2. **Save picker** writes title/tiles to `www/ks-quick-controls/<device-name>.json`. Saving again replaces that device's previous file. The filename replaces unsafe path characters while retaining spaces and Unicode.
3. Select a saved picker in **Load picker**. **Confirm load** previews its title, tile count and filename before replacing this device's title/tiles.

Only title/tiles transfer, not credentials, microphone/audio settings, clock settings, other device settings or remote mappings. Changes are a one-time copy, not Fleet sync. Targets must exist in the receiving device's connected HA.

File Editor uses authenticated ingress. Samba uses add-on credentials in memory and needs a reachable HA host/config share. Saves verify the temporary file, rename and final readback. A changed configuration during confirmation prevents a stale overwrite. Legacy arbitrary Action tiles are rejected.

HA `www` files are readable without authentication. Picker exports include names, entity IDs and paths, so assess that storage model before using it.

## Manual browser transfer

**Advanced picker file transfer → Enable separate import/export page** starts the optional local server on port 2326. It uses the KS Remote Admin password and provides download/upload with preview and backup. This is an alternative for installations without Supervisor/add-ons. Leave it disabled if unused. Keep it on a trusted LAN.
