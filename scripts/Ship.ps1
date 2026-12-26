# Commits the staged files on a feature branch and pushes them. If the app changed since the last version, also raises
# the version (its patch, minor or major part) and tags it. Never builds.
param([Parameter(Mandatory)][string]$Message,[ValidateSet('patch','minor','major')][string]$Part='patch')
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
$gradle="$PWD\app\build.gradle.kts"
$status="$PWD\AGENTS\STATUS.md"
$utf8=New-Object Text.UTF8Encoding $false
$branch=git branch --show-current
if($branch -notlike 'feature/*'){ throw "This is $branch. Run .\q start <name> first." }
# The commit stays when there is no connection. The next push sends it.
function Send-Branch([string[]]$Tag) {
    git push -q -u origin $branch @Tag
    if($LASTEXITCODE){ Write-Warning 'Committed, but not pushed' }
}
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
    if(!$app){ Save-Commit;Send-Branch;git log -1 --oneline;return }
    git diff --quiet -- app/build.gradle.kts AGENTS/STATUS.md
    if($LASTEXITCODE){ throw 'app/build.gradle.kts or AGENTS/STATUS.md has unstaged changes. Stage or remove them first.' }

    $was=[IO.File]::ReadAllText($gradle),[IO.File]::ReadAllText($status)
    $version=[regex]::Match($was[0],'versionName = "([\d.]+)"').Groups[1].Value
    $done=$false
    try {
        # A version without a tag was already raised for this change.
        if(git tag --list "v$version") {
            $major,$minor,$patch=[int[]]$version.Split('.')
            $version=switch($Part){ major { "$($major+1).0.0" } minor { "$major.$($minor+1).0" } patch { "$major.$minor.$($patch+1)" } }
            $code=[int][regex]::Match($was[0],'versionCode = (\d+)').Groups[1].Value+1
            $text=$was[0] -replace 'versionCode = \d+',"versionCode = $code" -replace 'versionName = "[\d.]+"',"versionName = `"$version`""
            [IO.File]::WriteAllText($gradle,$text,$utf8)
        }
        [IO.File]::WriteAllText($status,([regex]'(?m)^(# Ganek \S+ v)[\d.]+').Replace($was[1],"`${1}$version",1),$utf8)
        git add app/build.gradle.kts AGENTS/STATUS.md
        Save-Commit
        $done=$true
    } finally {
        if(!$done){
            [IO.File]::WriteAllText($gradle,$was[0],$utf8);[IO.File]::WriteAllText($status,$was[1],$utf8)
            git add app/build.gradle.kts AGENTS/STATUS.md
        }
    }
    git tag "v$version"
    if($LASTEXITCODE){ throw 'Tag failed' }
    Send-Branch "refs/tags/v$version"
    if(Test-Path .tools\look\before){ Remove-Item .tools\look\before\*.png }
    git log -1 --oneline --decorate
} finally { Pop-Location }
