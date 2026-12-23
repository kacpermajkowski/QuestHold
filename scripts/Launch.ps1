function Get-QuestHoldBuild([string]$Folder = "$PSScriptRoot\..\app\build\outputs\apk\debug",[string]$Abi = 'x86_64') {
    if (!(Test-Path -LiteralPath "$Folder\output-metadata.json")) { throw 'No APK found. Run .\q build first.' }
    $meta = Get-Content -LiteralPath "$Folder\output-metadata.json" -Raw | ConvertFrom-Json
    $item = $meta.elements | Where-Object { $_.filters[0].value -eq $Abi }
    $apk = "$Folder\$($item.outputFile)"
    if (!$item -or !(Test-Path -LiteralPath $apk -PathType Leaf)) { throw "No $Abi APK found. Run .\q build first." }
    [pscustomobject]@{ Version=$item.versionName; Apk=(Resolve-Path -LiteralPath $apk).Path; Hash=(Get-FileHash -LiteralPath $apk).Hash }
}
function Test-QuestHoldInstalled([string]$AdbPath,[string]$Device,[string]$Hash) {
    $path = @(& $AdbPath -s $Device shell pm path app.questhold) -match '^package:.*/base\.apk\s*$' | Select-Object -First 1
    if (!$path) { return $false }
    $sum = & $AdbPath -s $Device shell sha256sum ($path.Trim() -replace '^package:','')
    return [bool]("$sum" -match "^$Hash\s")
}
# Installs over the current app, so its data stays. Emulators are ignored.
function Install-QuestHoldPhone([string]$AdbPath,$Build) {
    $list = @(& $AdbPath devices)
    if ($list -match '\sunauthorized\s*$') { throw 'Unlock the phone and allow USB debugging.' }
    $phones = @($list | Where-Object { $_ -match '^(?!emulator-)\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
    # Over Wi-Fi one phone can be listed under several addresses.
    $phones = @($phones | Group-Object { "$(& $AdbPath -s $_ shell getprop ro.serialno)".Trim() } | ForEach-Object { $_.Group[0] })
    if ($phones.Count -ne 1) { throw "Connect exactly one phone with USB debugging. Found $($phones.Count)." }
    & $AdbPath -s $phones[0] install -r $Build.Apk
    if ($LASTEXITCODE) { throw 'Install failed. Do not uninstall the app, because that deletes its keys.' }
    Write-Host "Installed $($Build.Version)"
    Start-QuestHoldActivity $AdbPath $phones[0]
}
function Start-QuestHoldActivity([string]$AdbPath,[string]$Device) {
    foreach ($attempt in 1,2) {
        $options = @('-W')
        if ($attempt -eq 2) {
            Write-Host "Android timed out on $Device. Retrying QuestHold once."
            Start-Sleep 5
            $options += '-S'
        }
        $result = & $AdbPath -s $Device shell am start @options -n app.questhold/.MainActivity
        if ($LASTEXITCODE) { throw "Launch failed on $Device" }
        if ($result -match '^Status:\s+ok\s*$') { Write-Host "QuestHold opened on $Device"; return }
        if (!($result -match '^Status:\s+timeout\s*$')) { break }
    }
    throw "QuestHold failed to open on $Device. $result"
}
