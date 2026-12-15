# Generates legacy PNG launcher icons (mdpi..xxxhdpi) so API 24-25 devices
# also get a proper icon. API 26+ uses the adaptive icon XML instead.
Add-Type -AssemblyName System.Drawing

$sizes = @{
    "mipmap-mdpi"     = 48
    "mipmap-hdpi"     = 72
    "mipmap-xhdpi"    = 96
    "mipmap-xxhdpi"   = 144
    "mipmap-xxxhdpi"  = 192
}
$bg = [System.Drawing.Color]::FromArgb(255, 11, 107, 82)   # #0B6B52
$fg = [System.Drawing.Color]::White
$resDir = Join-Path $PSScriptRoot "..\app\src\main\res"

foreach ($entry in $sizes.GetEnumerator()) {
    $size = $entry.Value
    $dir = Join-Path $resDir $entry.Key
    New-Item -ItemType Directory -Force $dir | Out-Null
    $bmp = New-Object System.Drawing.Bitmap($size, $size)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.Clear($bg)

    # Pin body: circle head + tapered point (classic map-pin silhouette).
    $cx = [float]($size / 2.0)
    $headR = [float]($size * 0.30)
    $headCy = [float]($size * 0.36)
    $tipY = [float]($size * 0.92)
    $brush = New-Object System.Drawing.SolidBrush($fg)
    $g.FillEllipse($brush, ($cx - $headR), ($headCy - $headR), ($headR * 2), ($headR * 2))
    $pinPoints = [System.Drawing.PointF[]]@(
        (New-Object System.Drawing.PointF([float]($cx - $headR * 0.72), [float]($headCy + $headR * 0.55))),
        (New-Object System.Drawing.PointF([float]($cx + $headR * 0.72), [float]($headCy + $headR * 0.55))),
        (New-Object System.Drawing.PointF($cx, $tipY))
    )
    $g.FillPolygon($brush, $pinPoints)
    # Centre hole in background colour.
    $holeBrush = New-Object System.Drawing.SolidBrush($bg)
    $holeR = $headR * 0.45
    $g.FillEllipse($holeBrush, $cx - $holeR, $headCy - $holeR, $holeR * 2, $holeR * 2)

    $g.Dispose()
    $bmp.Save((Join-Path $dir "ic_launcher.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Host "wrote $($entry.Key)/ic_launcher.png ($size px)"
}
Write-Host "done"
