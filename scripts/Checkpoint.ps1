param([Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$dir="$root\checkpoints\$Version"
if(Test-Path $dir){throw "Checkpoint $Version already exists"}
$apkRoot="$root\app\build\outputs\apk\debug"
$meta=Get-Content "$apkRoot\output-metadata.json" -Raw | ConvertFrom-Json
if($meta.elements.Count -ne 3 -or ($meta.elements | Where-Object versionName -ne $Version)){ throw 'Unexpected build version or missing ABI' }
$signer="$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat"
foreach($item in $meta.elements){
    & $signer verify "$apkRoot\$($item.outputFile)"
    if($LASTEXITCODE){throw 'Signature verification failed'}
}
New-Item -ItemType Directory $dir | Out-Null
foreach($item in $meta.elements){
    $abi=$item.filters[0].value
    $name="QuestHold-$Version-$abi.apk"
    Copy-Item "$apkRoot\$($item.outputFile)" "$dir\$name"
    "$((Get-FileHash "$dir\$name").Hash)  $name" | Add-Content "$dir\SHA256SUMS.txt" -Encoding ascii
}
