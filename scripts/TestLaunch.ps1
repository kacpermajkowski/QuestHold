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
Write-Host 'Launch checks passed'
