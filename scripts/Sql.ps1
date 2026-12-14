param([ValidatePattern('^[a-z]+$')][string]$Suite='chat')
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    $fixture=".tools\test-$Suite.mjs"
    if(Test-Path $fixture){throw "Already exists $fixture"}
    Copy-Item "tests\$Suite.mjs" $fixture
    try {
        node $fixture
        if($LASTEXITCODE){throw "$Suite failed"}
    } finally { Remove-Item -LiteralPath $fixture }
} finally { Pop-Location }
