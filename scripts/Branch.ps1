# Feature branches start from dev and return to it. Only 'release' touches main, which GitHub then builds and publishes.
param([Parameter(Mandatory)][ValidateSet('start','finish','release')][string]$Task,[string]$Name)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
function Invoke-Git { git @args;if($LASTEXITCODE){ throw "git $($args -join ' ') failed" } }
try {
    if(git status --porcelain){ throw 'Commit the open changes first' }
    $branch=git branch --show-current
    Invoke-Git fetch -q origin
    switch($Task){
        start {
            if($Name -notmatch '^[a-z0-9][a-z0-9-]*$'){ throw 'Supply a short name such as quest-board' }
            $feature="feature/$Name"
            # A tweak or fix continues on the branch of its feature, with what dev has gained since.
            if(git branch --list $feature){ Invoke-Git switch -q $feature;Invoke-Git merge -q --no-edit dev }
            else { Invoke-Git switch -q -c $feature dev }
            Invoke-Git push -q -u origin $feature
            "Working on $feature"
        }
        finish {
            if($branch -notlike 'feature/*'){ throw "This is $branch, not a feature branch" }
            Invoke-Git push -q -u origin $branch
            Invoke-Git switch -q dev
            Invoke-Git merge -q --ff-only origin/dev
            Invoke-Git merge -q --no-edit $branch
            Invoke-Git push -q origin dev
            "Merged $branch into dev and pushed"
        }
        release {
            Invoke-Git switch -q main
            try {
                Invoke-Git merge -q --ff-only origin/main
                Invoke-Git merge -q --ff-only dev
                Invoke-Git push -q origin dev main
            } finally { git switch -q dev }
            $version=[regex]::Match([IO.File]::ReadAllText("$PWD\app\build.gradle.kts"),'versionName = "([\d.]+)"').Groups[1].Value
            "Pushed $version to main. GitHub publishes it if it is new: https://github.com/kacpermajkowski/QuestHold/actions"
        }
    }
} finally { Pop-Location }
