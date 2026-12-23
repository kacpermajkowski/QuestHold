$ErrorActionPreference='Stop'
. "$PSScriptRoot\Launch.ps1"
function Invoke-FakeAndroid {
    $script:LASTEXITCODE=0
    $script:calls++
    if (($args -ccontains '-S') -ne ($script:calls -eq 2)) {throw 'Unexpected restart flag'}
    "Status: $($script:states[$script:calls-1])"
}
function Test-ActivityLaunch([string[]]$Responses, [bool]$Success) {
    $script:states=$Responses
    $script:calls=0
    try { Start-QuestHoldActivity Invoke-FakeAndroid test }
    catch {
        if ($Success -or $_.Exception.Message -notlike 'QuestHold failed to open*') { throw }
        if ($script:calls -ne $Responses.Count) {throw 'Wrong attempt count'}
        return
    }
    if (!$Success -or $script:calls -ne $Responses.Count) { throw 'Unexpected result' }
}
Test-ActivityLaunch @('ok') $true
Test-ActivityLaunch @('timeout','ok') $true
Test-ActivityLaunch @('error') $false
Test-ActivityLaunch @('timeout','timeout') $false

function Invoke-FakePackage {
    if ($args -contains 'pm') { return $script:paths }
    if ($args[-1] -ne '/data/app/x==/base.apk') { throw "Unexpected path $($args[-1])" }
    "$($script:sum)  $($args[-1])"
}
function Test-Installed($Paths, [string]$Sum, [bool]$Expected) {
    $script:paths=$Paths
    $script:sum=$Sum
    if ((Test-QuestHoldInstalled Invoke-FakePackage test ('AB'*32)) -ne $Expected) { throw 'Wrong installed result' }
}
$base='package:/data/app/x==/base.apk'
Test-Installed $base ('ab'*32) $true
Test-Installed @($base,'package:/data/app/x==/split.apk') ('ab'*32) $true
Test-Installed $base ('cd'*32) $false
Test-Installed $null '' $false

function Invoke-FakePhone {
    $script:LASTEXITCODE=0
    if ($args[0] -eq 'devices') { return $script:phones }
    if ($args[1] -ne 'S21') { throw "Unexpected device $($args[1])" }
    $script:steps+=$args[2]
    'Status: ok'
}
function Test-Phone([string[]]$Phones,[string]$Problem) {
    $script:phones=@('List of devices attached')+$Phones
    $script:steps=@()
    try { Install-QuestHoldPhone Invoke-FakePhone ([pscustomobject]@{Apk='a.apk';Version='1'}) | Out-Null }
    catch { if (!$Problem -or $_.Exception.Message -notlike $Problem) { throw };return }
    if ($Problem -or "$($script:steps)" -ne 'install shell') { throw 'Unexpected phone result' }
}
Test-Phone @("emulator-5554`tdevice","S21`tdevice") ''
Test-Phone @("S21`tunauthorized") 'Unlock*'
Test-Phone @("emulator-5554`tdevice") '*Found 0.'
Test-Phone @("S21`tdevice","S22`tdevice") '*Found 2.'
Write-Host 'Launch checks passed'
