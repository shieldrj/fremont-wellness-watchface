# Fremont Wellness Watch Face (Galaxy Watch 7 / Wear OS 5)

This repo holds seven watch faces: **Fremont Wellness** (`app`, described below), **Civic Dash**
(`civic`), modeled on the dashboard of a 2013 Honda Civic, and **Round Glasses** (`glasses`), with
the hour in one lens and the minutes in the other. The last two show weather, a four-hour forecast,
heart rate, steps, battery, UV, sunset, and the school period or home air reading. They use the
Saira Condensed and League Gothic fonts under the SIL Open Font License (`art/fonts/`).

**Foothills** (`foothills`) and **Next Stop** (`nextstop`) are built around the school day. In Foothills
an orange rises over the San Gabriels at 8:00 and sets at 4:30, along arcs that are the class periods.
In Next Stop the day is a metro line and a train rides from bell to bell. Both show the minutes left,
weather, UV, steps, seconds, heart rate and battery. They need the companion `school-period-complication`
app, and use the National Park and Golos Text fonts under the same license.

**Bengals** (`bengals`) is a football field seen from above that follows the Cincinnati Bengals live: score, clock,
possession, down and ball position. The `gameday` watch app feeds it from ESPN's public scoreboard, and
between games it counts down to the next kickoff. It uses Barlow Condensed under the same license. This is a
personal project, not connected with the Bengals, the NFL or ESPN.

**Radar Ring** (`radarring`) is a small radar station: live rain on a map of highways and towns, a sweeping beam, and the
next hour of rain around the rim. The `radar` watch app feeds it from NOAA radar, NASA GIBS satellite pictures, the
Terrain Tiles elevation data on AWS and US Census Bureau highways. Town names are from [GeoNames](https://www.geonames.org)
(CC BY 4.0). It uses Barlow Semi Condensed under the same license. It is not an official weather service: do not rely on it
for safety.

Custom high-density watch face designed for Robert's workday at the Fremont Academy Wellness Center. Built using Google & Samsung's official **Watch Face Format (WFF)** standard for maximum battery efficiency, OLED burn-in protection, and full complication customization.

---

## Features

- **6 Balanced Complication Slots**: Curated layout for school bell schedules, biometrics, campus walk tracking, outdoor weather, UV index, and battery life.
- **Dedicated School Bell Period Pod (Slot 3)**: Seamlessly integrates with the companion `school-period-complication` app to display active periods (`P1`, `P2`, `Lunch`, etc.) and countdown timers.
- **Fremont Academy Crest & Colors**: Forest Green (`#0E4D2D`), Aztec Gold (`#FFC72C`), Warm Cream (`#FFF8E7`), Tactical Slate, and Midnight Teal palettes.
- **OLED Always-On Display (AOD)**: Optimized low-power mode with <5% pixel ratio to preserve Galaxy Watch 7 battery throughout long workdays.
- **Full Wear OS 5 Compliance**: Uses declarative Watch Face Format XML without background runtime battery drain.

---

## Complication Slot Layout

```
        [ Slot 1: WEATHER ]     ( Fremont Shield )     [ Slot 2: UV INDEX ]
       (Temp & Conditions)            44x44               (UV Level & Sun)
                  \                                        /
                   \     [ MON, AUG 30 ]  (Aztec Gold)    /
                    \      10:42 AM       (Crisp White)  /
                     -----------------------------------
                     [  SLOT 3: SCHOOL BELL PERIOD POD  ]
                     [     P2 • English  |  18m left    ]
                     -----------------------------------
                    /                                   \
                   /                                     \
        [ Slot 4: STEPS ]       [ Slot 5: HEART RATE ]    [ Slot 6: BATTERY ]
       (Activity & Count)           (Pulse & BPM)           (% & Gauge Ring)
```

| Slot ID | Position | Recommended Provider | Supported Types |
| :--- | :--- | :--- | :--- |
| **Slot 1** | Top Left | Weather (Temperature / Conditions) | `SHORT_TEXT`, `RANGED_VALUE`, `SMALL_IMAGE`, `MONOCHROMATIC_IMAGE` |
| **Slot 2** | Top Right | UV Index (Sun exposure / UV scale) | `SHORT_TEXT`, `RANGED_VALUE`, `SMALL_IMAGE`, `MONOCHROMATIC_IMAGE` |
| **Slot 3** | Center Hero Pod | School Bell Period (`com.shieldrj.schoolperiod`) | `SHORT_TEXT`, `RANGED_VALUE`, `LONG_TEXT` |
| **Slot 4** | Bottom Left | Samsung Health Daily Steps | `SHORT_TEXT`, `GOAL_PROGRESS`, `RANGED_VALUE`, `MONOCHROMATIC_IMAGE` |
| **Slot 5** | Bottom Center | Samsung Health Heart Rate (Pulse / BPM) | `SHORT_TEXT`, `RANGED_VALUE`, `MONOCHROMATIC_IMAGE` |
| **Slot 6** | Bottom Right | Watch Battery Level | `SHORT_TEXT`, `RANGED_VALUE`, `MONOCHROMATIC_IMAGE` |

---

## How to Set Up Auto-Switch at Work (Modes & Routines)

To have your Galaxy Watch 7 automatically switch to this watch face when you arrive at school:

1. On your Galaxy Phone, open **Settings** > **Modes and Routines**.
2. Tap **Modes** > **Work** (or create a custom "Fremont School" routine under the **Routines** tab).
3. Under **Turn on automatically**, add a condition:
   - **Place (Location)**: Select Fremont Academy / Wellness Center on the map (e.g. 100m radius).
   - *Optional additional condition*: **Time period** (Mon–Fri 7:30 AM – 4:00 PM) or **Wi-Fi network** (School Wi-Fi).
4. Under **Other actions** (or **Watch Face** section):
   - Tap **Change watch face**.
   - Select **Fremont Wellness Watch Face**.
5. Save the mode/routine.

Now, whenever you arrive at work, your Galaxy Watch 7 will automatically switch to your Fremont Wellness Watch Face and switch back when you leave!

---

## Building and Installing to Galaxy Watch 7

### Prerequisites
- Android SDK installed (`minSdk 33`, `compileSdk 35`)
- Java 21+
- Galaxy Watch 7 with **Developer Options** and **Wireless Debugging** enabled.

### Run Tests Locally
```powershell
.\gradlew.bat test
```

### Build Debug APK
```powershell
.\gradlew.bat assembleDebug
```

### Install onto Galaxy Watch 7 via ADB
1. Connect to your watch over Wi-Fi:
   ```powershell
   adb connect <WATCH_IP>:<DEBUG_PORT>
   ```
2. Install the watch face APK:
   ```powershell
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```
3. Long-press on your watch screen, tap **Add watch face**, and select **Fremont Wellness Watch Face**.

