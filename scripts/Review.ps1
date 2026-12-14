param(
    [ValidateSet('start','screen','tap','back','stop','update','status')][string]$Task='screen',
    [int]$X,[int]$Y
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$env:ANDROID_HOME="$root\.tools\sdk"
$env:ANDROID_AVD_HOME="$root\.tools\avd"
$adb="$env:ANDROID_HOME\platform-tools\adb.exe"
$serial='emulator-5580'
$id='QuestHold_Cloud_A'
$marker="$root\.tools\review.pid"
function Invoke-ReviewDevice {
    & $adb -s $serial @args
    if($LASTEXITCODE){throw "Device command failed on $serial"}
}
if($Task -eq 'start'){
    if((& $adb devices) -match '^emulator-'){throw 'Another emulator is running'}
    $emu=Start-Process "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList "-avd $id -port 5580 -read-only -no-window -no-snapshot-save -no-boot-anim -no-metrics -no-audio -gpu swiftshader_indirect" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$root\.tools\review.out.log" -RedirectStandardError "$root\.tools\review.err.log"
    Set-Content $marker $emu.Id
    $until=(Get-Date).AddMinutes(5)
    do {
        Start-Sleep 2
        if($emu.HasExited -or (Get-Date) -gt $until){Get-Content "$root\.tools\review.err.log" -Tail 4; throw 'Review boot failed or timed out'}
    } until(((& $adb devices) -match "^$serial\s+device") -and ((& $adb -s $serial shell getprop sys.boot_completed) -eq '1'))
}
if(!(Test-Path $marker) -or (Get-Process -Id (Get-Content $marker) -ErrorAction SilentlyContinue).ProcessName -ne 'emulator'){throw 'No review emulator'}
if((Invoke-ReviewDevice emu avd name) -notcontains $id){throw 'Wrong AVD'}
if($Task -eq 'stop'){Invoke-ReviewDevice emu kill;return}
if($Task -in 'start','update'){
    $latest=Get-ChildItem "$root\checkpoints" -Directory | Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
    $apk="$($latest.FullName)\QuestHold-$($latest.Name)-x86_64.apk"
    if((Get-Content "$($latest.FullName)\SHA256SUMS.txt") -notcontains "$((Get-FileHash $apk).Hash)  $(Split-Path $apk -Leaf)"){throw 'Invalid APK'}
    Invoke-ReviewDevice shell input keyevent 82
    Invoke-ReviewDevice install -r $apk
    . "$PSScriptRoot\Launch.ps1"
    Start-QuestHoldActivity $adb $serial
    Start-Sleep 3
}
if($Task -eq 'tap'){Invoke-ReviewDevice shell input tap $X $Y}
if($Task -eq 'back'){Invoke-ReviewDevice shell input keyevent 4}
if($Task -eq 'status'){Invoke-ReviewDevice shell dumpsys activity activities | Select-String 'ResumedActivity' | Select-Object -First 1;return}
Start-Sleep -Milliseconds 850
Invoke-ReviewDevice shell screencap -p /data/local/tmp/qh-preview.png
Invoke-ReviewDevice pull /data/local/tmp/qh-preview.png "$root\.tools\screen.png" | Out-Null
