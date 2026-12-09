param([string]$Logo, [string]$Res)
# Builds launcher-icon layers and the system-splash icon from the square logo.
Add-Type -AssemblyName System.Drawing
$ErrorActionPreference = 'Stop'
$src = [System.Drawing.Bitmap]::FromFile($Logo)
$densities = [ordered]@{ mdpi = 1.0; hdpi = 1.5; xhdpi = 2.0; xxhdpi = 3.0; xxxhdpi = 4.0 }

function New-Layer([int]$canvasPx, [int]$logoPx, [switch]$Mono) {
    $bmp = New-Object System.Drawing.Bitmap $canvasPx, $canvasPx, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.InterpolationMode = 'HighQualityBicubic'; $g.SmoothingMode = 'HighQuality'; $g.PixelOffsetMode = 'HighQuality'
    $g.Clear([System.Drawing.Color]::Transparent)
    $off = [int](($canvasPx - $logoPx) / 2)
    $g.DrawImage($src, $off, $off, $logoPx, $logoPx)
    $g.Dispose()
    if ($Mono) {
        # Themed icons: keep the bright gold outlines and lettering as white, drop the dark background.
        $rect = New-Object System.Drawing.Rectangle 0, 0, $canvasPx, $canvasPx
        $data = $bmp.LockBits($rect, 'ReadWrite', [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $n = $data.Stride * $canvasPx
        $px = New-Object byte[] $n
        [System.Runtime.InteropServices.Marshal]::Copy($data.Scan0, $px, 0, $n)
        for ($i = 0; $i -lt $n; $i += 4) {
            $l = (0.114 * $px[$i] + 0.587 * $px[$i + 1] + 0.299 * $px[$i + 2]) / 255
            $a = [Math]::Min(1.0, [Math]::Max(0.0, ($l - 0.30) / 0.25)) * ($px[$i + 3] / 255)
            $px[$i] = 255; $px[$i + 1] = 255; $px[$i + 2] = 255; $px[$i + 3] = [byte]([int](255 * $a))
        }
        [System.Runtime.InteropServices.Marshal]::Copy($px, 0, $data.Scan0, $n)
        $bmp.UnlockBits($data)
    }
    $bmp
}

foreach ($d in $densities.Keys) {
    $f = $densities[$d]
    $dir = Join-Path $Res "mipmap-$d"; New-Item -ItemType Directory -Force $dir | Out-Null
    # Adaptive icon layers are 108dp; the logo goes in at 80dp so the card stack sits in the safe zone.
    $fg = New-Layer ([int](108 * $f)) ([int](80 * $f)); $fg.Save((Join-Path $dir 'ic_launcher_foreground.png'), [System.Drawing.Imaging.ImageFormat]::Png); $fg.Dispose()
    $mono = New-Layer ([int](108 * $f)) ([int](80 * $f)) -Mono; $mono.Save((Join-Path $dir 'ic_launcher_monochrome.png'), [System.Drawing.Imaging.ImageFormat]::Png); $mono.Dispose()
    # System splash icon (no icon background): 288dp canvas, content must fit the 192dp circle.
    $ddir = Join-Path $Res "drawable-$d"; New-Item -ItemType Directory -Force $ddir | Out-Null
    $sp = New-Layer ([int](288 * $f)) ([int](180 * $f)); $sp.Save((Join-Path $ddir 'splash_icon.png'), [System.Drawing.Imaging.ImageFormat]::Png); $sp.Dispose()
}
$src.Dispose()
Get-ChildItem $Res -Recurse -Include ic_launcher_*.png, splash_icon.png | Select-Object @{n = 'File'; e = { $_.FullName.Substring($Res.Length) } }, Length
