# Draws chosen screens without a device and joins them into one picture for approval.
param([string]$Screens='board; chat; reward; penalty',[string]$Variants='en,pl-dark',[switch]$Before)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    $folder=if($Before){'.tools\look\before'}else{'.tools\look\after'}
    New-Item -ItemType Directory -Force $folder | Out-Null
    Get-ChildItem $folder -Filter *.png | Remove-Item
    $env:QH_LOOK=$Screens
    $env:QH_LOOK_OUT=(Resolve-Path $folder).Path
    try { & .\scripts\Integration.ps1 -Screens ($Variants -replace '[,\s]+','_') -Tests '*ScreenTest.look' }
    finally { $env:QH_LOOK=$null;$env:QH_LOOK_OUT=$null }
    if($Before){ return }

    Add-Type -AssemblyName System.Drawing
    $cells=@(foreach($file in Get-ChildItem $folder -Filter *.png | Sort-Object Name) {
        $old=".tools\look\before\$($file.Name)"
        if(Test-Path $old){ [pscustomobject]@{Path=(Resolve-Path $old).Path;Label="BEFORE $($file.BaseName)"} }
        [pscustomobject]@{Path=$file.FullName;Label=$(if(Test-Path $old){'AFTER '})+$file.BaseName}
    })
    if(!$cells){ throw 'No screens were drawn' }
    $width=360;$gap=16;$caption=26
    $columns=[Math]::Min(4,$cells.Count)
    $images=@($cells | ForEach-Object { [Drawing.Image]::FromFile($_.Path) })
    $height=[int](($images | ForEach-Object { $_.Height*$width/$_.Width } | Measure-Object -Maximum).Maximum)
    $rows=[Math]::Ceiling($cells.Count/$columns)
    $sheet=New-Object Drawing.Bitmap ([int]($columns*($width+$gap)+$gap)),([int]($rows*($height+$caption+$gap)+$gap))
    $canvas=[Drawing.Graphics]::FromImage($sheet)
    $font=New-Object Drawing.Font 'Segoe UI',10
    try {
        $canvas.InterpolationMode='HighQualityBicubic'
        $canvas.Clear([Drawing.Color]::FromArgb(120,126,130))
        for($i=0;$i -lt $cells.Count;$i++) {
            $x=$gap+($i % $columns)*($width+$gap)
            $y=$gap+[Math]::Floor($i/$columns)*($height+$caption+$gap)
            $canvas.DrawString($cells[$i].Label,$font,[Drawing.Brushes]::White,[single]$x,[single]$y)
            $canvas.DrawImage($images[$i],[int]$x,[int]($y+$caption),$width,[int]($images[$i].Height*$width/$images[$i].Width))
        }
        $sheet.Save("$PWD\.tools\look\sheet.png",[Drawing.Imaging.ImageFormat]::Png)
    } finally { $font.Dispose();$canvas.Dispose();$sheet.Dispose();$images | ForEach-Object { $_.Dispose() } }
} finally { Pop-Location }
