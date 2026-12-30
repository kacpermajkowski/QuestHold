param(
    [ValidateSet('test','build','check','compile')][string]$Task='test',
    [int]$TestPort=0,
    [string]$Screens,
    [string]$Tests,
    [ValidateSet('none','jvm','screens')][string]$Coverage='none'
)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
$old=@($env:JAVA_HOME,$env:ANDROID_HOME,$env:GRADLE_USER_HOME,$env:GRADLE_RO_DEP_CACHE)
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
    $gradle=Get-ChildItem "$HOME\.gradle\wrapper\dists\gradle-9.6.0-bin" -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue | Select-Object -First 1
    $runner=if($gradle){$gradle.FullName}else{'.\gradlew.bat'}
    $tasks=@(if($Task -eq 'compile'){':app:compileDebugUnitTestKotlin'}else{':app:testDebugUnitTest'})
    if($Coverage -ne 'none'){
        # A local project cache can reuse JaCoCo downloaded by the wrapper in the user cache.
        if($env:GRADLE_USER_HOME -and !$env:GRADLE_RO_DEP_CACHE -and (Test-Path "$HOME\.gradle\caches\modules-2")){
            $env:GRADLE_RO_DEP_CACHE="$HOME\.gradle\caches"
        }
        $tasks=@(':app:createDebugUnitTestCoverageReport',"-Pcoverage=$Coverage")
    }
    if($Coverage -eq 'screens'){ $tasks+='-PtestMinutes=6' }
    if($Tests){ $tasks+='--tests',$Tests }
    elseif($Screens){ $tasks+='-PtestMinutes=4' }
    if($Screens -and $env:QH_GUIDE_PREVIEW_MODE -eq 'cached'){
        $tasks+='-PquestHoldLocal=true',"-Pscreens=$Screens"
    }
    elseif($TestPort){
        if($Task -ne 'test'){throw 'Only JVM tests may use the temporary relay'}
        $tasks+='-PquestHoldLocal=true','-PlocalIntegration=1',"-PrelayPort=$TestPort"
        if($Screens){ $tasks+="-Pscreens=$Screens" }
    }
    if($Task -eq 'build'){ $tasks+=':app:assembleDebug' }
    # Error lines must not end the script before Gradle has explained the problem.
    $ErrorActionPreference='Continue'
    & $runner --offline --console=plain --max-workers=1 @tasks 2>&1 | ForEach-Object { if($_ -is [Management.Automation.ErrorRecord]){$_.Exception.Message}else{$_} }
    $ErrorActionPreference='Stop'
    if($LASTEXITCODE){throw "Gradle failed ($LASTEXITCODE)"}
} finally {
    $env:JAVA_HOME,$env:ANDROID_HOME,$env:GRADLE_USER_HOME,$env:GRADLE_RO_DEP_CACHE=$old
    Pop-Location
}
