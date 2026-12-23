# Only to deploy. Puts the staged files and all app commits since the last version into a new version, with a build and a tag.
param([Parameter(Mandatory)][string]$Message)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
$gradle="$PWD\app\build.gradle.kts"
$status="$PWD\STATUS.md"
$utf8=New-Object Text.UTF8Encoding $false
function Save-Commit {
    $file="$PWD\.tools\commit.txt"
    [IO.File]::WriteAllText($file,$Message.Replace("`r",''),$utf8)
    try { git commit -q -F $file;if($LASTEXITCODE){ throw 'Commit failed' } }
    finally { Remove-Item -LiteralPath $file }
}
try {
    $staged=@(git diff --cached --name-only)
    $last=git describe --tags --abbrev=0 --match 'v*'
    $app=@(git diff --cached --name-only $last -- app/src/main app/build.gradle.kts)
    if(!$staged -and !$app){ throw "Nothing changed since $last" }
    git diff --cached --check
    if($LASTEXITCODE){ throw 'Whitespace errors' }
    if(!$app){ Save-Commit;git log -1 --oneline;return }
    git diff --quiet -- app/build.gradle.kts STATUS.md
    if($LASTEXITCODE){ throw 'app/build.gradle.kts or STATUS.md has unstaged changes. Stage or remove them first.' }
    $loose=@(git status --porcelain -- app | Where-Object { $_ -match '^(.[^ ]|\?\?)' })
    if($loose){ throw "The build would include files outside this commit:`n$($loose -join "`n")" }

    $was=[IO.File]::ReadAllText($gradle),[IO.File]::ReadAllText($status)
    $version=[regex]::Match($was[0],'versionName = "([\d.]+)"').Groups[1].Value
    $done=$false
    try {
        # A version without a tag was already raised for this change.
        if(git tag --list "v$version") {
            $parts=$version.Split('.')
            $version="$($parts[0]).$($parts[1]).$([int]$parts[2]+1)"
            $code=[int][regex]::Match($was[0],'versionCode = (\d+)').Groups[1].Value+1
            $text=$was[0] -replace 'versionCode = \d+',"versionCode = $code" -replace 'versionName = "[\d.]+"',"versionName = `"$version`""
            [IO.File]::WriteAllText($gradle,$text,$utf8)
        }
        [IO.File]::WriteAllText($status,([regex]'(?m)^(# QuestHold \S+ v)[\d.]+').Replace($was[1],"`${1}$version",1),$utf8)
        & .\q.ps1 build
        git add app/build.gradle.kts STATUS.md
        Save-Commit
        $done=$true
    } finally {
        if(!$done){
            [IO.File]::WriteAllText($gradle,$was[0],$utf8);[IO.File]::WriteAllText($status,$was[1],$utf8)
            git add app/build.gradle.kts STATUS.md
        }
    }
    git tag "v$version"
    if($LASTEXITCODE){ throw 'Tag failed' }
    if(Test-Path .tools\look\before){ Remove-Item .tools\look\before\*.png }
    git log -1 --oneline --decorate
    'Phone APK: app/build/outputs/apk/debug/app-arm64-v8a-debug.apk'
} finally { Pop-Location }
