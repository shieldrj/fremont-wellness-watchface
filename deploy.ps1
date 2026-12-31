<#
.SYNOPSIS
    Builds one of the seven watch faces and installs it on Robert's Galaxy Watch 7.

.DESCRIPTION
    The watch has no stable address. Its IP, its randomized Wi-Fi MAC and its wireless-debugging
    port all change - the port is reassigned every time adbd restarts, which includes any Wi-Fi
    reconnect. The serial is the only fixed identifier, so this script always rediscovers the
    watch by mDNS rather than trusting a remembered ip:port.

    Above all it refuses to install on anything that is not a watch. The rule this replaces
    installed "if an ADB device is connected", and Robert's phone is usually connected as well.
    That is not a hypothetical: com.shieldrj.wellnesswatchface.debug was found installed on the
    phone, where a watch face does nothing at all, while the watch went without the build.

.PARAMETER Face
    Which face: fremont (the default), civic, glasses, foothills, nextstop, bengals or radarring.
    gameday is the app that feeds the bengals face, and radar the one that feeds radarring.

.PARAMETER SkipBuild
    Install the APK already in <module>\build\outputs\apk\debug without rebuilding it.

.PARAMETER SkipTests
    Build without running the unit tests first. Off by default on purpose: the tests are the
    only gate this repo has, since it has no CI.
#>
[CmdletBinding()]
param(
    [ValidateSet('fremont', 'civic', 'glasses', 'foothills', 'nextstop', 'bengals', 'gameday', 'radarring', 'radar')]
    [string]$Face = 'fremont',
    [switch]$SkipBuild,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'

# The watch's serial. Everything else about its address is temporary.
$WatchSerialFragment = 'RFAX60DJKDZ'
# Each face is its own Gradle module and its own app on the watch.
$Module, $PackageBase, $FaceName = switch ($Face) {
    'fremont' { 'app', 'com.shieldrj.wellnesswatchface', 'Fremont Wellness' }
    'civic'   { 'civic', 'com.shieldrj.civicdash', 'Civic Dash' }
    'glasses' { 'glasses', 'com.shieldrj.roundglasses', 'Round Glasses' }
    'foothills' { 'foothills', 'com.shieldrj.foothills', 'Foothills' }
    'nextstop' { 'nextstop', 'com.shieldrj.nextstop', 'Next Stop' }
    'bengals' { 'bengals', 'com.shieldrj.bengals', 'Bengals' }
    # Not a face: the app that follows the game for the Bengals face. Install it first.
    'gameday' { 'gameday', 'com.shieldrj.gameday', 'Game Day' }
    'radarring' { 'radarring', 'com.shieldrj.radarring', 'Radar Ring' }
    # Not a face: the app that draws the radar for Radar Ring. Install it first.
    'radar' { 'radar', 'com.shieldrj.radar', 'Radar' }
}
$ApkPath = Join-Path $PSScriptRoot "$Module\build\outputs\apk\debug\$Module-debug.apk"
# A hint for when the watch is dozing and not advertising. Gitignored: it is machine-local and
# goes stale constantly, so it must never be mistaken for a fact about the watch.
$AddressCachePath = Join-Path $PSScriptRoot '.watch-address'
$PackageName = "$PackageBase.debug"   # debug builds carry the .debug suffix

function Write-Step($message) { Write-Host "==> $message" -ForegroundColor Cyan }
function Write-Ok($message)   { Write-Host "    $message" -ForegroundColor Green }
function Write-Warn($message) { Write-Host "    $message" -ForegroundColor Yellow }

# --- 1. Build ---------------------------------------------------------------------------------

if (-not $SkipBuild) {
    $gradlew = Join-Path $PSScriptRoot 'gradlew.bat'
    # Built by appending, not as "$tasks = if (...) { @('one') } else { @('a','b') }". PowerShell
    # unwraps a single-element array returned from an if, so the -SkipTests branch became a bare
    # string, and splatting a string passes its characters one at a time: gradle was handed ":".
    $tasks = @()
    if (-not $SkipTests) { $tasks += ":${Module}:testDebugUnitTest" }
    $tasks += ":${Module}:assembleDebug"

    Write-Step "Building ($($tasks -join ', '))"
    & $gradlew @tasks --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Build failed. Nothing was installed - the watch keeps the version it already has."
    }
    Write-Ok 'Build succeeded.'
}

if (-not (Test-Path $ApkPath)) {
    throw "No APK at $ApkPath. Run without -SkipBuild."
}

# --- 2. Find the watch ------------------------------------------------------------------------

function Get-AttachedTransports {
    (& adb devices) |
        Where-Object { $_ -match '\sdevice$' } |
        ForEach-Object { ($_ -split '\s+')[0] }
}

function Get-ConnectedWatchSerial {
    # Ask each attached device what it is, rather than reading the adb transport name.
    # The transport name is NOT a reliable identifier: a device found over mDNS is listed as
    # "adb-RFAX60DJKDZ-vuXso4._adb-tls-connect._tcp", but the very same watch reached through
    # "adb connect <ip>:<port>" is listed as "192.168.1.128:35417", with the serial nowhere in
    # sight. Matching on the name silently failed to find a watch that was plainly attached.
    foreach ($transport in Get-AttachedTransports) {
        $deviceSerial = (& adb -s $transport shell getprop ro.serialno 2>$null) -join ''
        if ($deviceSerial -match $WatchSerialFragment) { return $transport }
    }
    return $null
}

function Find-WatchAddress {
    # mDNS records can be stale (right serial, dead port), so the caller retries.
    $line = (& adb mdns services) |
        Where-Object { $_ -match $WatchSerialFragment -and $_ -match '_adb-tls-connect' } |
        Select-Object -First 1
    if (-not $line) { return $null }
    if ($line -match '(\d{1,3}(?:\.\d{1,3}){3}:\d+)') { return $Matches[1] }
    return $null
}

function Connect-Watch($address) {
    if (-not $address) { return $null }
    # A watch that dozed off leaves its transport behind as "offline", and adb will not replace
    # an offline entry with a fresh connection to the same address. Clear it first - but only if
    # it is actually listed. "adb disconnect" on an unknown address writes to stderr, and under
    # $ErrorActionPreference = 'Stop' a redirected native stderr becomes a terminating
    # NativeCommandError, which killed the whole deploy over a no-op.
    if ((& adb devices) -match [regex]::Escape($address)) {
        & adb disconnect $address | Out-Null
    }
    & adb connect $address | Out-Null
    Start-Sleep -Milliseconds 1200
    return Get-ConnectedWatchSerial
}

Write-Step 'Looking for the watch'
$serial = Get-ConnectedWatchSerial

# The watch stops advertising over mDNS while it dozes, which it does within seconds of the
# screen going off. The last address that worked is therefore worth one try before giving up -
# as a hint only, never as a stored truth: it is proved by connecting, and the device is still
# made to identify itself afterwards.
if (-not $serial -and (Test-Path $AddressCachePath)) {
    # Trim() does not strip a byte-order mark, and a BOM in front of the IP makes adb fail with
    # an address that looks perfectly correct on screen. Strip it explicitly.
    $cached = (Get-Content $AddressCachePath -Raw).Trim().TrimStart([char]0xFEFF)
    Write-Warn "Not advertising; trying the last address that worked ($cached)."
    $serial = Connect-Watch $cached
}

if (-not $serial) {
    foreach ($attempt in 1..8) {
        $address = Find-WatchAddress
        if ($address) {
            $serial = Connect-Watch $address
            if ($serial) { break }
            Write-Warn "Attempt ${attempt}: $address did not accept the connection."
        } else {
            Write-Warn "Attempt ${attempt}: the watch is not advertising yet."
        }
        Start-Sleep -Seconds 3
    }
}

if (-not $serial) {
    Write-Host ''
    Write-Host 'Could not reach the watch. Nothing was installed.' -ForegroundColor Red
    Write-Host 'Wake the watch and try again - it stops advertising itself while it dozes.'
    Write-Host 'Otherwise, on the watch: Settings > Developer options > Wireless debugging must be ON.'
    Write-Host 'If a port is open but the connection is refused, the pairing was cleared.'
    Write-Host 'Tap "Pair new device" on the watch and run:  adb pair <ip>:<port> <6-digit code>'
    exit 1
}

Write-Ok "Connected: $serial"
if ($serial -match '^\d{1,3}(?:\.\d{1,3}){3}:\d+$') {
    # ascii, not utf8: Windows PowerShell 5.1 writes utf8 *with* a BOM, and an ip:port needs
    # no more than ascii anyway.
    Set-Content -Path $AddressCachePath -Value $serial -Encoding ascii
}

# --- 3. Refuse anything that is not a watch ---------------------------------------------------

$characteristics = (& adb -s $serial shell getprop ro.build.characteristics) -join ''
if ($characteristics -notmatch 'watch') {
    throw "$serial reports characteristics '$characteristics', which is not a watch. Refusing to install."
}
$model = (& adb -s $serial shell getprop ro.product.model) -join ''
Write-Ok "Confirmed a watch: $model"

# --- 4. Install -------------------------------------------------------------------------------

Write-Step 'Installing'
$installOutput = & adb -s $serial install -r $ApkPath 2>&1
$installText = $installOutput -join "`n"
Write-Host $installText

if ($installText -notmatch 'Success') {
    throw 'Install failed. The watch keeps the version it already has.'
}

# The installed version, read back from the watch rather than assumed from the build.
$versionLine = (& adb -s $serial shell dumpsys package $PackageName) |
    Where-Object { $_ -match 'versionName=' } |
    Select-Object -First 1
$onWatch = if ($versionLine -match 'versionName=(.*)$') { $Matches[1].Trim() } else { $null }
Write-Ok "Installed $PackageName - versionName=$onWatch"

# Compare against what was just built. Observed once in the sibling repo: a deploy reported an
# older commit than HEAD because a stale APK got installed. The whole point of this script is
# that what it says is on the watch really is on the watch, so the two are checked against each
# other rather than trusted.
$builtManifest = Join-Path $PSScriptRoot "$Module\build\intermediates\merged_manifests\debug\processDebugManifest\AndroidManifest.xml"
if ((Test-Path $builtManifest) -and $onWatch) {
    $match = Select-String -Path $builtManifest -Pattern 'android:versionName="([^"]*)"' |
        Select-Object -First 1
    if ($match) {
        $built = $match.Matches[0].Groups[1].Value
        if ($built -ne $onWatch) {
            Write-Host ''
            Write-Host "MISMATCH: built '$built' but the watch reports '$onWatch'." -ForegroundColor Red
            Write-Host 'The watch is NOT running what was just built. Re-run with a clean build:'
            Write-Host "  .\gradlew.bat :${Module}:clean ; .\deploy.ps1 -Face $Face"
            exit 1
        }
    }
}

if ($Face -in 'gameday', 'radar') {
    Write-Host ''
    $fed = if ($Face -eq 'radar') { 'Radar Ring face gets its radar' } else { 'Bengals face gets its game' }
    Write-Host "Done. The $fed from this app." -ForegroundColor Green
    exit 0
}

# --- 5. Say whether the new build is actually the face on screen -------------------------------

# Installing a watch face does not select it, so the install can succeed while Robert sees no
# change whatsoever. A watch face is the live wallpaper, so "dumpsys wallpaper" is the authority
# - the package merely being installed says nothing about what is on screen.
#
# Read only the component under "System wallpaper state:". The dump is full of decoys that also
# name a plausible watch face: mDefaultWallpaperComponent near the top, and a second
# mWallpaperComponent under "Fallback wallpaper state:" lower down. Both reported Samsung's
# DefaultWatchFace while the watch was actually showing Ultra Info Board.
$activeFace = $null
$inSystemState = $false
foreach ($line in (& adb -s $serial shell dumpsys wallpaper 2>$null)) {
    if ($line -match '^\s*System wallpaper state:') { $inSystemState = $true; continue }
    if ($line -match '^\S' -and $line -notmatch '^\s*System wallpaper state:') { $inSystemState = $false }
    if ($inSystemState -and $line -match '^\s*mWallpaperComponent=ComponentInfo\{([^}]+)\}') {
        $activeFace = $Matches[1]
        break
    }
}

# Every Watch Face Format face, including all of ours, runs inside a shared "runtime" service, so
# the wallpaper names that service and not the face. The watch answers this question directly.
# Give it a moment first: replacing the face on screen shows Samsung's default for a second or two.
Start-Sleep -Seconds 4
$answer = (& adb -s $serial shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation current-watchfaceid) -join ' '
if ($answer -match 'result=1, data="([^"]+)"') { $activeFace = $Matches[1] }

Write-Host ''
if ($activeFace -and $activeFace -match [regex]::Escape($PackageName)) {
    Write-Host 'Done. This build is the face on the watch right now.' -ForegroundColor Green
} elseif ($activeFace) {
    Write-Host 'Installed, but this is NOT the face on the watch right now.' -ForegroundColor Yellow
    Write-Host "The watch is showing: $activeFace"
    Write-Host 'Nothing will look different until the face is switched: press and hold the'
    Write-Host "watch face, swipe to '$FaceName' and tap it."
} else {
    Write-Host 'Installed. Could not tell which face is selected.' -ForegroundColor Yellow
}
