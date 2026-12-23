param([switch]$Software, [switch]$BootOnly, [switch]$ColdBoot, [switch]$Reinstall,
    [switch]$Single, [switch]$Preview)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$env:ANDROID_HOME = "$root\.tools\sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_AVD_HOME = "$root\.tools\avd"
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$emu = "$env:ANDROID_HOME\emulator\emulator.exe"
$ids = 'QuestHold_Cloud_A','QuestHold_Cloud_B'
if ($BootOnly) { $label = 'Boot only' }
else {
    . "$PSScriptRoot\Launch.ps1"
    $build = Get-QuestHoldBuild
    $label = "QuestHold $($build.Version)"
}
if (!(Test-Path "$env:ANDROID_HOME\system-images\android-33\google_apis\x86_64\system.img")) { throw "Missing Android 33 image" }
$indices = if ($Single) { 0 } else { 0,1 }
foreach ($tool in $adb,$emu) { if (!(Test-Path -LiteralPath $tool)) { throw "Missing $tool" } }
foreach ($i in $indices) { Write-Host "$label - $($ids[$i]) on emulator-$(5554 + 2*$i)" }
if ($Preview) { return }
& $adb start-server
if ($LASTEXITCODE) { throw 'ADB failed to start' }
$devices = (& $adb devices) -join "\n"
foreach ($i in $indices) {
    $id = $ids[$i]
    $port = 5554 + 2*$i
    $dir = "$env:ANDROID_AVD_HOME\$id.avd"
    if ($devices -match "emulator-$port\s+offline") { continue }
    if ($devices -match "emulator-$port\s") {
        $current = & $adb -s "emulator-$port" emu avd name
        if ($current -notcontains $id) { throw "Port $port occupied by another emulator" }
        continue
    }
    if (!(Test-Path "$dir\config.ini")) {
        New-Item -ItemType Directory -Force $dir | Out-Null
        "avd.ini.encoding=UTF-8","path=$dir","target=android-33" | Set-Content "$env:ANDROID_AVD_HOME\$id.ini" -Encoding ascii
        @"
AvdId=$id
avd.ini.displayname=$id
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=2048
hw.lcd.width=720
hw.lcd.height=1440
hw.lcd.density=320
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
hw.camera.back=virtualscene
hw.camera.front=none
hw.audioInput=no
disk.dataPartition.size=3G
image.sysdir.1=system-images\android-33\google_apis\x86_64\
tag.id=google_apis
tag.display=Google APIs
showDeviceFrame=no
skin.dynamic=yes
skin.name=720x1440
"@ | Set-Content "$dir\config.ini" -Encoding ascii
    }
    $left = 40 + $i*470
    "window.x=$left","window.y=50","window.scale=0.5" | Set-Content "$dir\emulator-user.ini" -Encoding ascii
    $options = @('-avd',$id,'-port',$port,'-gpu','swiftshader_indirect','-no-boot-anim','-no-metrics','-no-audio')
    if ($ColdBoot) { $options += '-no-snapshot-load' }
    if ($Software) { $options += @('-accel','off') }
    Start-Process -FilePath $emu -ArgumentList $options -RedirectStandardOutput "$root\.tools\$id.out.log" -RedirectStandardError "$root\.tools\$id.err.log"
}
if ($BootOnly) { return }
foreach ($i in $indices) {
    $serial = "emulator-$(5554 + 2*$i)"
    $deadline = (Get-Date).AddMinutes(12)
    do {
        Start-Sleep 2
        if((Get-Date) -gt $deadline) { throw "$serial boot timed out" }
        $ready = $null
        if ((& $adb devices) -match "^$serial\s+device$") {
            try { $ready = & $adb -s $serial shell getprop sys.boot_completed 2>$null }
            catch { $ready = $null }
        }
    } until ($ready -eq '1')
    $expected = $ids[$i]
    if ((& $adb -s $serial emu avd name) -notcontains $expected) { throw "Wrong AVD on $serial" }
    & $adb -s $serial shell input keyevent 82
    & $adb -s $serial shell svc power stayon true
    # Reinstalling terminates the process restored by Quick Boot.
    # Builds can share a version, so compare the APK itself.
    if ($Reinstall -or !(Test-QuestHoldInstalled $adb $serial $build.Hash)) {
        & $adb -s $serial install -r $build.Apk
        if($LASTEXITCODE) {throw "Install failed on $serial"}
    }
    $foreground = & $adb -s $serial shell dumpsys activity activities | Select-String 'ResumedActivity.*app\.questhold/'
    if (!$foreground) {
        Start-QuestHoldActivity $adb $serial
    }
}
