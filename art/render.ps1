<#
.SYNOPSIS
    Redraws the fixed artwork of the Civic, Round Glasses, Foothills, Bengals and Radar Ring faces from art\faces.html.
    Uses Microsoft Edge without opening a window. Only needed after changing faces.html.
#>
$ErrorActionPreference = 'Stop'
$edge = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$root = Split-Path $PSScriptRoot
$page = 'file:///' + ($PSScriptRoot -replace '\\', '/') + '/faces.html'
# In the same order as WX in faces.html.
$weather = 'sun moon partly_day partly_night cloud light_rain rain heavy_rain thunder snow heavy_snow sleet fog wind' -split ' '
$sheet = Join-Path $env:TEMP 'watchface-weather.png'
$layers = @{ 'weather' = ''; 'civic-bg' = 'civic\civic_bg'; 'civic-eco' = 'civic\civic_eco'; 'glasses-bg' = 'glasses\glasses_bg'; 'glasses-ambient' = 'glasses\glasses_ambient'
    'hills-sky-day' = 'foothills\sky_day'; 'hills-sky-dusk' = 'foothills\sky_dusk'; 'hills-sky-night' = 'foothills\sky_night'
    'hills-land-day' = 'foothills\land_day'; 'hills-land-dusk' = 'foothills\land_dusk'; 'hills-land-night' = 'foothills\land_night'
    'hills-sun' = 'foothills\sun'; 'hills-ambient' = 'foothills\hills_ambient'
    'bengals-field' = 'bengals\field'; 'bengals-preview' = 'bengals\preview'
    'radar-panel' = 'radarring\panel'; 'radar-sweep' = 'radarring\sweep' }
$jobs = foreach ($name in $layers.Keys) {
    $face, $file = $layers[$name] -split '\\'
    $out = if ($name -eq 'weather') { $sheet } else { Join-Path $root "$face\src\main\res\drawable-nodpi\$file.png" }
    $size = if ($name -eq 'hills-sun') { 80 } else { 480 }
    $tempProfile = Join-Path $env:TEMP "watchface-art-$name"
    Start-Process $edge -PassThru -WindowStyle Hidden -ArgumentList @('--headless=new', '--disable-gpu', '--hide-scrollbars',
        '--allow-file-access-from-files', '--default-background-color=00000000', "--user-data-dir=`"$tempProfile`"",
        '--virtual-time-budget=3000', "--window-size=$size,$size", "--screenshot=`"$out`"", "`"${page}?layer=$name`"")
}
$jobs | Wait-Process -Timeout 40

# Cut the weather sheet into one picture each. The faces share them.
Add-Type -AssemblyName System.Drawing
$bitmap = [System.Drawing.Bitmap]::FromFile($sheet)
for ($i = 0; $i -lt $weather.Count; $i++) {
    $square = New-Object System.Drawing.Rectangle (($i % 6) * 72), ([math]::Floor($i / 6) * 72), 72, 72
    $piece = $bitmap.Clone($square, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $piece.Save((Join-Path $root "shared-res\drawable-nodpi\wx_$($weather[$i]).png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $piece.Dispose()
}
$bitmap.Dispose()
