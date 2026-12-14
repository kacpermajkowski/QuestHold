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
