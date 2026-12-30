# Use a private, in-memory relay so integration tests never touch emulator profiles.
param([string]$Screens,[string]$Tests,[ValidateSet('none','jvm','screens')][string]$Coverage='none')
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
$relay=$null
$base=".tools\relay-$([guid]::NewGuid().ToString('N'))"
try {
    Copy-Item tests\relay.mjs "$base.mjs"
    $relay=Start-Process -FilePath node -ArgumentList "$base.mjs",'--temporary' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$base.port" -RedirectStandardError "$base.err"
    $deadline=[DateTime]::UtcNow.AddSeconds(90)
    do {
        Start-Sleep -Milliseconds 250
        if($relay.HasExited -or [DateTime]::UtcNow -gt $deadline){
            Get-Content "$base.err" -Tail 6
            throw 'Temporary relay failed to start'
        }
        $port=Get-Content "$base.port" -First 1
    } until($port -match '^\d+$')
    & .\scripts\Dev.ps1 test -TestPort $port -Screens $Screens -Tests $Tests -Coverage $Coverage
} finally {
    if($relay -and !$relay.HasExited){ $relay.Kill(); $relay.WaitForExit() }
    foreach($suffix in '.mjs','.port','.err'){
        $file=$base+$suffix
        if(Test-Path -LiteralPath $file){ Remove-Item -LiteralPath $file }
    }
    Pop-Location
}
