# Fremont Wellness Watch Face — Development & Deployment Rules

## MANDATORY: Auto-Install to the Watch on Every Edit

Whenever code, layout, or resources in this repo are edited or updated, run `.\deploy.ps1`. It
runs the tests, builds the debug APK, finds the watch, installs, and reports the version it read
back *off the watch*. Then follow the standard shipping workflow (branch, PR, squash merge, pull
main). Say plainly whether the build reached the watch: if the script could not reach it, it
installed nothing, and the change is not on Robert's wrist.

**Never install with a bare `adb install`, and never on the test "is a device connected".** That
was the rule here until 2026-09-14, and it was wrong in two ways.

- **Robert's phone is usually connected to adb as well.** `com.shieldrj.wellnesswatchface.debug`
  was found installed on the *phone*, where a watch face does nothing at all, while the watch
  went without the build. `deploy.ps1` reads `ro.build.characteristics` off the device and
  refuses to install on anything that is not a watch. **That check must stay.**
- **The watch has no stable address.** Its IP, its randomized Wi-Fi MAC (a different one per
  radio band) and its wireless-debugging port all change — the port whenever adbd restarts,
  which includes any Wi-Fi reconnect. The hardware serial `RFAX60DJKDZ` is the only fixed
  identifier, so the script rediscovers the watch on every run.

The adb *transport name* is not an identifier either. Over mDNS the watch is listed as
`adb-RFAX60DJKDZ-vuXso4._adb-tls-connect._tcp`; the same watch reached by
`adb connect <ip>:<port>` is listed as `192.168.1.128:35417`, with the serial nowhere in the
line. The script asks each attached device for `ro.serialno` rather than matching the name.

**Installing a watch face does not select it.** The script says so when the new build is not the
face currently on screen, because otherwise the install succeeds and Robert sees no change and
has no way to tell which happened.

**If the watch stops accepting the connection, the pairing was cleared.** Toggling wireless
debugging on the watch makes it forget this laptop. An open TCP port with a failed handshake is
the signature; a *timeout* instead means the watch is dozing or out of range, and a *refused*
port means a stale mDNS record. Only Robert can re-pair: *Settings → Developer options →
Wireless debugging → Pair new device* shows a 6-digit code that exists nowhere but the watch
screen, and then `adb pair <ip>:<port> <code>`.

## Seven faces live here

| Module | Name on the watch | Install with |
|---|---|---|
| `app` | Fremont Wellness | `.\deploy.ps1` |
| `civic` | Civic Dash (the 2013 Civic's two-level dashboard) | `.\deploy.ps1 -Face civic` |
| `glasses` | Round Glasses (after Trotsky's) | `.\deploy.ps1 -Face glasses` |
| `foothills` | Foothills (an orange crosses the sky over the school day) | `.\deploy.ps1 -Face foothills` |
| `nextstop` | Next Stop (the school day as a metro line) | `.\deploy.ps1 -Face nextstop` |
| `bengals` | Bengals (the field from above, live during a game) | `.\deploy.ps1 -Face gameday`, then `-Face bengals` |
| `radarring` | Radar Ring (live weather radar, with him at the blue dot) | `.\deploy.ps1 -Face radar`, then `-Face radarring` |

Robert chose Foothills and Next Stop on 2026-12-29 for work, 6:00 AM to 4:30 PM, Monday to Friday. Round
Glasses is for after 4:30. His phone does the switching (Modes and Routines); no face can.

- `civic` and `glasses` are drawn in two parts. The fixed artwork is a picture made by
  `art/faces.html` (redraw it with `art/render.ps1`); everything that changes is in each module's
  `res/raw/watchface.xml`. Both use a 480 x 480 canvas, the watch's real screen size.
- `foothills` and `nextstop` get the whole day from the school app: `SchoolDayService` (the line, the
  train, the minutes, the next stop) and `SchoolSkyService` (the arcs). No bell time is in this repo.
  **Install the school app first.** A face installed before it keeps an empty slot until the face is
  removed and installed again.
- The places and sizes of those pictures, and the sun's path, are fixed in two repos: here and in
  `SchoolDayArt.kt` over there. Change both or neither.
- They leave out Period 0 and 7, the number of students in the center, and appointments. Robert
  asked for that.
- Shared tests are in `shared-test/`: `every-face`, `hourly` (civic, glasses) and `workday`
  (foothills, nextstop).
- **Do not add a days-off countdown.** Robert asked for that spot to show his own complication
  exactly as it is: school period by day, home PM2.5 after hours and on breaks.
- **Never commit a screenshot from the watch.** It shows his real heart rate and steps, and this
  repo is public. The `preview.png` files use sample readings.
- Google's checker catches mistakes the build does not: download `wff-validator.jar` from the
  releases of github.com/google/watchface and run it with `2 <path to watchface.xml>`.

## The Bengals face and Game Day

`gameday` is not a face. It is the watch app that follows the game and draws it for `bengals`. The face
draws only the grass, the time, and the readings between games.

- **Data:** ESPN's public scoreboard feed, one game at a time (about 3.5 KB a request). It is not an
  official product and can change without notice. The feed moves play by play, so the game clock jumps.
- **Timing:** `GameService` runs from 20 minutes before kickoff to the final. It asks every 3 seconds with
  the wrist up and 12 with it down. An exact alarm starts it, because Android lets nothing else do so.
- **The feed counts yards from the home goal line.** `Game.kt` turns that into yards from ours.
- **Logos are downloaded by the watch and never committed.** This repo is public.
- The places in `FieldArt.kt` must match the `bengals-field` layer in `art/faces.html`.
- **Trying it without a Bengals game:** follow any live game, college too, by its ESPN numbers:
  `adb -s <watch> shell am start -n com.shieldrj.gameday.debug/com.shieldrj.gameday.LiveActivity --es league
  college-football --es team 97 --es event 401874427`. Add `--ez touchdown true` alone for the touchdown
  screen. **Always finish with `--ez bengals true`**, or the watch keeps following the other team.
- Tapping the face opens the same field full screen. Tapping that sets the TV delay.

## The Radar Ring face and the Radar app

`radar` is not a face. It is the watch app that draws the map and the ring for `radarring`. The face itself draws
the beam, the time with seconds, the temperature, and the high and low, so those work with no signal.

- **Robert chose it on 2026-12-31** over nine other drawings. What he asked for: a map he can place himself on
  (highways and town names), modern, like a radar station, and easy to read. He asked for hours, minutes and seconds.
- **Data, all free and with no account:** NOAA radar (lower 48 states only), NASA's satellite clouds when no rain is
  in view by day, public elevation tiles, and Census Bureau highways. Town names are GeoNames (CC BY 4.0).
- **It runs only while Radar Ring is the face on the watch.** The system asks every 5 minutes; nothing else wakes it.
- **Privacy:** it has only the rough location. The weather servers get it rounded to a tenth of a degree (6 miles), and
  the map servers get whole tiles. Keep both. Never commit a map drawn around his real location: this repo is public.
- **The ring is a guess that fades.** It slides the storm along its own path. Scored on a real storm, "rain or no rain" was
  right 82% of the time at 10 minutes, 73% at 30, and 57% at 60, no better than a coin toss. So the words stop at 40
  minutes. To score it again, save pictures as `000.png`, `010.png`... and set `RADAR_BACKTEST` to the folder.
- **An old or missing picture must say so on the map** ("Radar from 12:05", "No signal"). Never leave the last map up alone.
- **NASA sometimes sends a blank or solid yellow picture.** `Store.clouds` skips those.
- The dot (240,208), the panel (y 302) and the ring (radius 208 out) are in `Art.kt`, `watchface.xml` and `art/faces.html`.
- **Trying it somewhere else:** `adb -s <watch> shell am start -n com.shieldrj.radar.debug/com.shieldrj.radar.LoopActivity
  --ef lat 39.10 --ef lon -84.52`. **Always finish with `--ez here true`**, or the watch stays in the other city.
- Tapping the face plays the last hour of radar full screen.

## Slot 3 comes from another repo

The school period shown in slot 3 is published by `school-period-complication`, which shares
this watch and carries the same deploy script. Its bell schedule is a hand-copied subset and is
known to be stale — the "Bell Schedule" tab of the Wellness Center spreadsheet is the source of
truth. Do not fix a wrong period by editing this repo.

## Communication Style for Robert

- Robert runs a school wellness center. He is not a developer.
- Keep explanations plain, short, and in active voice.
- Before giving a command, say what it does to his machine and what it changes.
