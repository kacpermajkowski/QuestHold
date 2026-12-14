param([string]$Version = '0.8.10', [switch]$Software, [switch]$BootOnly, [switch]$ColdBoot, [switch]$Reinstall)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$env:ANDROID_HOME = "$root\.tools\sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_AVD_HOME = "$root\.tools\avd"
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$emu = "$env:ANDROID_HOME\emulator\emulator.exe"
$apk = "$root\checkpoints\$Version\QuestHold-$Version-x86_64.apk"
if (!$BootOnly -and !(Test-Path $apk)) { throw "Missing $apk" }
$cloud = [version]$Version -ge [version]'0.7.1'
$tag = if ($cloud) {'google_apis'} else {'default'}
$display = if ($cloud) {'Google APIs'} else {'Default'}
$ids = if ($cloud) {@('QuestHold_Cloud_A','QuestHold_Cloud_B')} else {@('QuestHold_A','QuestHold_B')}
if (!(Test-Path "$env:ANDROID_HOME\system-images\android-33\$tag\x86_64\system.img")) { throw "Missing Android 33 image" }
if (!$cloud -and [version]$Version -ge [version]'0.2.0') {
    $connection=Get-NetTCPConnection -LocalPort 17841 -State Listen -ErrorAction SilentlyContinue
    if (!$connection) {
        Copy-Item "$root\tests\relay.mjs" "$root\.tools\relay.mjs"
        Start-Process -FilePath (Get-Command node.exe).Source -WorkingDirectory $root -ArgumentList '.tools/relay.mjs' -WindowStyle Hidden -RedirectStandardOutput "$root\.tools\relay.log" -RedirectStandardError "$root\.tools\relay.err.log"
    }
}
& $adb start-server
$devices = (& $adb devices) -join "\n"
foreach ($i in 0,1) {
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
image.sysdir.1=system-images\android-33\$tag\x86_64\
tag.id=$tag
tag.display=$display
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
foreach ($i in 0,1) {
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
    if (!$cloud -and [version]$Version -ge [version]'0.2.0') { & $adb -s $serial reverse tcp:17841 tcp:17841 }
    # Reinstalling terminates the process restored by Quick Boot.
    $packageInfo = & $adb -s $serial shell dumpsys package app.questhold
    $installed = $packageInfo -match ('^\s*versionName=' + [regex]::Escape($Version) + '\s*$')
    if ($Reinstall -or !$installed) {
        & $adb -s $serial install -r $apk
        if($LASTEXITCODE) {throw "Install failed on $serial"}
    }
    $foreground = & $adb -s $serial shell dumpsys activity activities | Select-String 'ResumedActivity.*app\.questhold/'
    if (!$foreground) { & $adb -s $serial shell am start -W -n app.questhold/.MainActivity }
}
