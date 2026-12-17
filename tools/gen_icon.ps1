Add-Type -AssemblyName System.Drawing
$ErrorActionPreference = 'Stop'
$root = "C:\Users\hjz666\WorkBuddy\2026-12-15-16-01-08\PadRemote"

function New-RoundedPath([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

function New-StarPath([single]$cx, [single]$cy, [single]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $pts = @(
        (New-Object System.Drawing.PointF $cx, ($cy - $r)),
        (New-Object System.Drawing.PointF ($cx + $r * 0.22), ($cy - $r * 0.22)),
        (New-Object System.Drawing.PointF ($cx + $r), $cy),
        (New-Object System.Drawing.PointF ($cx + $r * 0.22), ($cy + $r * 0.22)),
        (New-Object System.Drawing.PointF $cx, ($cy + $r)),
        (New-Object System.Drawing.PointF ($cx - $r * 0.22), ($cy + $r * 0.22)),
        (New-Object System.Drawing.PointF ($cx - $r), $cy),
        (New-Object System.Drawing.PointF ($cx - $r * 0.22), ($cy - $r * 0.22))
    )
    $p.AddPolygon($pts)
    return $p
}

$size = 1024
$bmp = New-Object System.Drawing.Bitmap $size, $size, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
$g.Clear([System.Drawing.Color]::Transparent)

# 圆角方形渐变背景
$bgPath = New-RoundedPath 0 0 $size $size 232
$rect = New-Object System.Drawing.RectangleF 0, 0, $size, $size
$grad = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.ColorTranslator]::FromHtml("#FFBE72"), [System.Drawing.ColorTranslator]::FromHtml("#FF5C7E"), 55)
$g.FillPath($grad, $bgPath)

# 柔光装饰
$soft = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(30, 255, 255, 255))
$g.FillEllipse($soft, -210, -260, 800, 800)
$g.FillEllipse($soft, 640, 700, 600, 600)
$dotSoft = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(60, 255, 255, 255))
$g.FillEllipse($dotSoft, 180, 236, 44, 44)
$g.FillEllipse($dotSoft, 846, 700, 36, 36)

# 遥控器投影
$shadow = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(46, 110, 26, 52))
$sp = New-RoundedPath 380 236 272 600 128
Write-Output ('sp null=' + ($null -eq $sp) + ' count=' + (@($sp)).Count + ' type=' + ($sp.GetType().FullName))
$g.FillPath($shadow, [System.Drawing.Drawing2D.GraphicsPath]$sp)

# 遥控器白色机身
$white = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::White)
$bp = New-RoundedPath 376 212 272 600 128
$g.FillPath($white, $bp)

# 顶部播放按钮圆
$circRect = New-Object System.Drawing.RectangleF 424, 304, 176, 176
$circBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush($circRect, [System.Drawing.ColorTranslator]::FromHtml("#FF8A5C"), [System.Drawing.ColorTranslator]::FromHtml("#FF4D79"), 45)
$g.FillEllipse($circBrush, $circRect)
# 播放三角
$tri = @(
    (New-Object System.Drawing.PointF 484, 360),
    (New-Object System.Drawing.PointF 484, 444),
    (New-Object System.Drawing.PointF 556, 402)
)
$g.FillPolygon($white, $tri)

# 中间两个圆角音量键
$lav = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml("#B9A7FF"))
$sky = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml("#8FD3FF"))
$b1 = New-RoundedPath 452 548 120 30 15
$b2 = New-RoundedPath 452 602 120 30 15
$g.FillPath($lav, $b1)
$g.FillPath($sky, $b2)

# 底部小横条
$mint = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml("#7FE3C4"))
$b3 = New-RoundedPath 476 684 72 22 11
$g.FillPath($mint, $b3)

# 四角星光
$yellow = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml("#FFE27A"))
$g.FillPath($yellow, (New-StarPath 800 252 84))
$whiteStar = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(235, 255, 255, 255))
$g.FillPath($whiteStar, (New-StarPath 222 732 52))
$g.FillPath($whiteStar, (New-StarPath 812 540 32))

$master = Join-Path $root "icon_master.png"
$bmp.Save($master, [System.Drawing.Imaging.ImageFormat]::Png)

# 输出各密度
$dens = @{ "mdpi" = 48; "hdpi" = 72; "xhdpi" = 96; "xxhdpi" = 144; "xxxhdpi" = 192 }
$apps = @((Join-Path $root "remote\res"), (Join-Path $root "agent\res"))
foreach ($res in $apps) {
    foreach ($k in $dens.Keys) {
        $dir = Join-Path $res ("mipmap-" + $k)
        if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir | Out-Null }
        $s = $dens[$k]
        $small = New-Object System.Drawing.Bitmap $s, $s, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $sg = [System.Drawing.Graphics]::FromImage($small)
        $sg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $sg.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
        $sg.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
        $sg.DrawImage($bmp, 0, 0, $s, $s)
        $small.Save((Join-Path $dir "ic_launcher.png"), [System.Drawing.Imaging.ImageFormat]::Png)
        $sg.Dispose()
        $small.Dispose()
    }
}
$g.Dispose()
$bmp.Dispose()
Write-Output "icon done: $master"
Get-ChildItem (Join-Path $root "remote\res") -Directory -Filter "mipmap-*" | ForEach-Object { $_.Name + ": " + (Get-ChildItem $_.FullName).Length }
