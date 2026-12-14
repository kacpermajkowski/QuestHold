param(
    [ValidateSet('test','build','check','archive')][string]$Task='test',
    [string]$Version,
    [int]$TestPort=0
)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
$old=@($env:JAVA_HOME,$env:ANDROID_HOME,$env:GRADLE_USER_HOME)
try {
    if($Task -eq 'check'){
        git diff --check
        if($LASTEXITCODE){throw 'Working tree whitespace errors'}
        git diff --cached --check
        if($LASTEXITCODE){throw 'Index whitespace errors'}
        git status --short
        return
    }
    if(Test-Path 'C:\Program Files\Java\jdk-21'){ $env:JAVA_HOME='C:\Program Files\Java\jdk-21' }
    if(Test-Path .tools\sdk){ $env:ANDROID_HOME="$PWD\.tools\sdk" }
    if(Test-Path .tools\gradle){ $env:GRADLE_USER_HOME="$PWD\.tools\gradle" }
    if($Task -eq 'archive'){
        if(!$Version){throw 'Supply a checkpoint version'}
        & .\scripts\Checkpoint.ps1 -Version $Version
        return
    }
    $gradle=Get-ChildItem "$HOME\.gradle\wrapper\dists\gradle-9.6.0-bin" -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue | Select-Object -First 1
    $runner=if($gradle){$gradle.FullName}else{'.\gradlew.bat'}
    $tasks=@(':app:testDebugUnitTest')
    if($TestPort){
        if($Task -ne 'test'){throw 'Only JVM tests may use the temporary relay'}
        $tasks+='-PquestHoldLocal=true','-PlocalIntegration=1',"-PrelayPort=$TestPort"
    }
    if($Task -eq 'build'){ $tasks+=':app:assembleDebug' }
    & $runner --offline --console=plain --max-workers=1 @tasks
    if($LASTEXITCODE){throw "Gradle failed ($LASTEXITCODE)"}
} finally {
    $env:JAVA_HOME,$env:ANDROID_HOME,$env:GRADLE_USER_HOME=$old
    Pop-Location
}
