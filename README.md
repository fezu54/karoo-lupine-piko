# Karoo Lupine Piko Extension

Hammerhead Karoo Extension to control **Lupine** Bluetooth lights during rides.

## Supported lamps
- **Lupine Piko, Blika, Blika 2, and Alpha**
- **Lupine SL Nano AF, older generation** (Bluetooth 4.x, 1200 lm, firmware `230701`, original Bluetooth remote)
- **Not tested: the newer Lupine SL Nano AF generation with Bluetooth 5.2.** It may use a different protocol. The Karoo also seems to support Bluetooth 5.2 only partly, see issue #29.

## Features
- **In-Ride Graphical Data Fields**: View active mode, power wattage, battery voltage, and beam status directly on your Karoo ride screens.
- **Fast High-Beam / Dimmed Toggle (Dazzle Protection)**: Instantly dim the light for oncoming traffic with a single tap or Karoo button action, and return to your high-beam preset.
- **Interactive Brightness Bar**: Directly select brightness levels (`DIM`, `LOW`, `MED`, `HIGH`, `MAX`) on ride pages.
- **Cockpit Configuration App**: Customize your high-beam and dimmed presets, choose which modes cycle, and set your battery capacity for accurate telemetry.

## In-Ride Data Fields

### Lupine Light Control
Instant one-touch toggle between your high-beam preset and dimmed mode (dazzle protection), showing beam status, power wattage, and battery voltage:

<p align="center">
  <img src="docs/images/tile_light_control.png" width="340" alt="Lupine Light Control - Dimmed" />
  &nbsp;&nbsp;
  <img src="docs/images/tile_light_control_high_beam.png" width="340" alt="Lupine Light Control - High Beam" />
  <br />
  <em>Dimmed mode (0.5W) vs High Beam mode (5W)</em>
</p>

### Lupine Brightness Bar
Multi-step direct brightness control tile with active segment indicators and header telemetry:

<p align="center">
  <img src="docs/images/tile_brightness_bar.png" width="340" alt="Lupine Brightness Bar - Dimmed" />
  &nbsp;&nbsp;
  <img src="docs/images/tile_brightness_bar_high_beam.png" width="340" alt="Lupine Brightness Bar - High Beam" />
  <br />
  <em>Direct step selection across configured power levels</em>
</p>

### In-Ride Screen Preview
<p align="center">
  <img src="docs/images/datafields_ride.png" width="240" alt="Karoo In-Ride Page - Dimmed" />
  &nbsp;&nbsp;
  <img src="docs/images/datafields_high_beam.png" width="240" alt="Karoo In-Ride Page - High Beam" />
  <br />
  <em>Full Karoo ride screens showing data fields in action</em>
</p>

## Cockpit Companion UI
<p align="center">
  <img src="docs/images/cockpit_main.png" width="240" alt="Cockpit Main Screen" />
  <img src="docs/images/cockpit_settings.png" width="240" alt="Cockpit Settings" />
  <img src="docs/images/cockpit_modes.png" width="240" alt="Direct Mode Selection" />
</p>

## Installation & Setup

### Option A: Karoo Extension Library (Store & Auto-Updates)

Once listed in Hammerhead's Extension Library (or configured via the Hammerhead Developer Dashboard using `https://github.com/fezu54/karoo-lupine-piko/releases/latest/download/manifest.json`), you can install **Karoo Lupine Piko** directly on your Karoo and receive automatic update prompts when new releases are published.

### Option B: Manual Sideloading

1. **Download the APK**: Grab the latest `app-release.apk` from the [Releases](https://github.com/fezu54/karoo-lupine-piko/releases) page.
2. **Sideload onto Karoo**: Install the APK via ADB or the Karoo Companion App (Karoo 3):

   ```bash
   adb install -r app-release.apk
   ```

### First-Time Pairing & Configuration

1. **Pair the Sensor**:
   - Turn on your Lupine Piko lamp so Bluetooth is active.
   - On the Karoo, open **Settings** > **Sensors** > **Add Sensor**.
   - Select your Lupine lamp.
   - **Lupine SL Nano AF:** If the Karoo loses the lamp, stop and switch the lamp off with a long press on the main button of the remote. Then start the sensor scan on the Karoo right away. Switch the lamp on again once it is connected.
2. **Add Data Fields**:
   - Open your preferred Karoo Ride Profile.
   - Edit the screen layout and add Lupine fields such as `Lupine Light Control`, `Lupine Brightness Bar`, or battery and power telemetry fields.
3. **Configure Parameters**:
   - Open the **Karoo Lupine Piko** companion app from the main app launcher.
   - Adjust your high-beam and dimmed presets, enabled cycle modes, battery pack capacity, and auto-dim when stopped settings.
4. **Assign Bonus Buttons (optional)**:
   - Pair a controller with bonus buttons, such as SRAM AXS shifters, with your Karoo.
   - Open the button configuration of that controller on the Karoo and choose a Karoo action.
   - Under **Karoo Lupine Piko**, select `Toggle high/low beam`, `Cycle Mode`, or `Power On/Off`.
