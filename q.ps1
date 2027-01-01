# Short, low-output commands for work from the repository root.
param(
    [ValidateSet('help','status','check','read','find','results','test','build','integration','coverage','screens','sql',
        'compile','one','look','before','preview','claim','ship','waiting','approve','start','finish','release','stop')]
    [string]$Task='help',
    [string]$Value,
    [string]$From,
    [int]$To,
    [switch]$Refresh,
    [string]$Copy,
    [string]$Inline
)
$ErrorActionPreference='Stop'
$main='app/src/main/java/app/questhold'
$tests='app/src/test/java/app/questhold'
$migrations='supabase/migrations'

function Resolve-QuestSource([string]$Name) {
    if (!$Name) { throw 'Supply a filename or Kotlin class name' }
    if (Test-Path -LiteralPath $Name -PathType Leaf) { return $Name }
    foreach ($path in "$main/$Name.kt","$tests/$Name.kt","$migrations/$Name.sql") {
        if (Test-Path -LiteralPath $path -PathType Leaf) { return $path }
    }
    if ($Name -match '^\w+$') {
        $sources = @(rg --files -g "$Name.kt" -- $main)
        if ($sources.Count -eq 1) { return $sources[0] }
        if ($sources.Count -gt 1) { throw "Multiple sources named $Name. Supply the relative path." }
    }
    throw "Source not found: $Name"
}

function Show-QuestResults {
    $files=Get-ChildItem app/build/test-results/testDebugUnitTest -Filter 'TEST-*.xml' -File
    if (!$files) { throw 'No JVM results. Run .\q test first.' }
    $total=$skipped=$failures=0
    foreach ($file in $files) {
        $suite=([xml](Get-Content -Raw -LiteralPath $file.FullName)).testsuite
        $total+=[int]$suite.tests
        $skipped+=[int]$suite.skipped
        $failures+=([int]$suite.failures + [int]$suite.errors)
        foreach ($case in $suite.SelectNodes('testcase[failure or error]')) {
            Write-Output "FAIL $($suite.name).$($case.name)"
            $problem=$case.SelectSingleNode('failure | error').InnerText -split "\r?\n"
            $problem | Select-Object -First 1
            $problem | Where-Object { $_ -match 'app\.questhold\.' } | Select-Object -First 3
        }
    }
    Write-Output "JVM $($total-$skipped-$failures) passed, $skipped skipped, $failures failed"
    if ($failures) { throw 'JVM failures in latest reports' }
}

function Show-Waiting {
    $since=if(git tag --list approved) { 'approved..HEAD' } else { 'HEAD' }
    $versions=@(git log $since --format='%D|%s' --decorate-refs='refs/tags/v*' | Where-Object { $_ -match '^tag: ' } |
        ForEach-Object { $_ -replace '^tag: ([^|,]+)[^|]*\|','  $1  ' })
    if (!$versions) { 'Every version is approved.'; return }
    if ($since -eq 'HEAD') { 'No version is marked as approved yet.' }
    "Waiting for approval: $($versions.Count)"
    $versions | Select-Object -First 8
}

Push-Location $PSScriptRoot
try {
    switch ($Task) {
        help {
            '.\q status | check | results | test | integration | coverage [screens] | screens [options] | build | sql [suite or all]'
            '.\q compile | one <Class or Class.test> | stop'
            '.\q preview "board; chat" or "guide list|all|COLORS,MOVE" [en,pl-large-narrow,en-font125-412x915,pl-800x360] [-Refresh] [-Copy file.json] [-Inline folder]'
            '.\q before|look "chat; board > New quest for Ola" [en,pl-large-narrow]   Picture: .tools/look/sheet.png'
            '.\q claim ["task and files"] | ship "message" [patch, minor or major] | waiting | approve [version]'
            '.\q start <name> | finish   Feature branch from dev, and back into dev'
            '.\q release   After a server deploy, or when the user says to merge to main. GitHub then publishes the version'
            '.\q build   Before a release, or when the user asks'
            '.\q read <file or class> [first line] [last line]'
            '.\q find <regex> [class, file, app, tests or db]'
        }
        preview {
            if (!$Value) { throw 'Use .\q preview "board; chat" or .\q preview "guide list"' }
            $options=@($Value)
            if ($From) { $options+='--variants',$From }
            if ($Refresh) { $options+='--refresh' }
            if ($Copy) { $options+='--copy',$Copy }
            if ($Inline) { $options+='--inline',$Inline }
            $folder=New-Item -ItemType Directory -Force .tools/preview
            try { $lock=[IO.File]::Open((Join-Path $folder.FullName 'preview.lock'),'OpenOrCreate','Write','None') }
            catch [IO.IOException] { throw 'Another preview is running. Retry after it completes.' }
            try { & node .\scripts\Preview.mjs @options }
            finally { $lock.Dispose() }
            if ($LASTEXITCODE) { throw 'Preview failed' }
        }
        status {
            git log -1 --oneline --decorate
            git status --short --branch
            Get-Content -LiteralPath AGENTS\STATUS.md -Encoding UTF8
        }
        check {
            git log -1 --oneline --decorate
            & .\scripts\Dev.ps1 check
            Show-Waiting
        }
        waiting { Show-Waiting }
        approve {
            $version=if ($Value) { $Value } else { git describe --tags --abbrev=0 --match 'v*' }
            git rev-parse --verify --quiet "refs/tags/$version" | Out-Null
            if ($LASTEXITCODE) { throw "Unknown version $version" }
            git tag -f approved "$version^{commit}" | Out-Null
            "Approved up to $version"
            Show-Waiting
        }
        claim {
            $path="$PWD\AGENTS\STATUS.md"
            $text=[IO.File]::ReadAllText($path)
            $line=[regex]'(?m)^(\*\*Current work\*\* \S+ )[^\r\n]*'
            if (!$line.IsMatch($text)) { throw 'STATUS.md has no Current work line' }
            $note=if ($Value) { "Claimed $(Get-Date -Format yyyy-MM-dd): $Value" } else { 'None claimed.' }
            $text=$line.Replace($text,[Text.RegularExpressions.MatchEvaluator]{ param($m) $m.Groups[1].Value+$note },1)
            [IO.File]::WriteAllText($path,$text,(New-Object Text.UTF8Encoding $false))
            $note
        }
        ship { & .\scripts\Ship.ps1 $Value $(if ($From) { $From } else { 'patch' }) }
        { $_ -in 'start','finish','release' } { & .\scripts\Branch.ps1 $Task $Value }
        stop {
            # Only test workers and temporary relays of this folder.
            $found=@(Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='node.exe'" | Where-Object {
                ($_.Name -eq 'java.exe' -and $_.CommandLine -like '*GradleWorkerMain*' -and $_.CommandLine -like "*$PWD*") -or
                ($_.Name -eq 'node.exe' -and $_.CommandLine -match 'relay-([0-9a-f]{32})\.mjs' -and (Test-Path ".tools\relay-$($Matches[1]).mjs"))
            })
            foreach ($item in $found) { Stop-Process -Id $item.ProcessId -Force -ErrorAction SilentlyContinue;"Stopped $($item.Name) $($item.ProcessId)" }
            if ($found) { Start-Sleep 1 }
            Get-ChildItem .tools -File | Where-Object { $_.Name -match '^relay-[0-9a-f]{32}\.(mjs|port|err)$' } | Remove-Item
            if (!$found) { 'Nothing was running' }
        }
        read {
            $path=Resolve-QuestSource $Value
            $line=if ($From) { [int]$From } else { 1 }
            if (!$To) { $To=$line+19 }
            if ($line -lt 1 -or $To -lt $line) { throw 'Invalid line range' }
            Get-Content -LiteralPath $path -TotalCount $To | Select-Object -Skip ($line-1) |
                ForEach-Object { '{0}: {1}' -f $line,$_; $line++ }
        }
        find {
            if (!$Value) { throw 'Supply a search pattern' }
            $path=switch ($From) {
                '' { $main }
                app { $main }
                tests { $tests; 'tests' }
                db { $migrations }
                default { Resolve-QuestSource $From }
            }
            $matchesFound=rg -n --no-heading --max-columns 160 --max-columns-preview -- $Value $path
            if ($LASTEXITCODE -gt 1) { throw 'Search failed' }
            if ($LASTEXITCODE -eq 1) { 'No matches'; return }
            $matchesFound | Select-Object -First 20 | ForEach-Object { $_.Replace("$main\",'').Replace("$migrations\",'').Replace("$tests\",'') }
            if (@($matchesFound).Count -gt 20) { "Showing 20 of $(@($matchesFound).Count) matches" }
        }
        results { Show-QuestResults }
        sql {
            if ($Value -eq 'all') {
                foreach ($suite in 'devices','holds','game','chat','alerts','storage','sync','blobs','polling','rules','notices','faces','removal','reminders','series','feedback') {
                    Write-Output "Running $suite"
                    & .\scripts\Sql.ps1 $suite
                }
            }
            elseif ($Value) { & .\scripts\Sql.ps1 $Value }
            else { & .\scripts\Sql.ps1 }
        }
        { $_ -in 'test','build','integration','coverage','screens','compile','one','look','before' } {
            if ($Task -eq 'coverage' -and $Value -and $Value -ne 'screens') { throw 'Use .\q coverage [screens]' }
            $log=".tools/$Task.log"
            $began=Get-Date
            New-Item -ItemType Directory -Force .tools | Out-Null
            try {
                if ($Task -eq 'integration') { & .\scripts\Integration.ps1 *> $log }
                elseif ($Task -eq 'coverage') {
                    & .\scripts\Integration.ps1 -Coverage $(if ($Value) { 'screens' } else { 'jvm' }) *> $log
                }
                elseif ($Task -eq 'screens') { & .\scripts\Integration.ps1 -Screens $(if ($Value) { $Value } else { 'all' }) *> $log }
                elseif ($Task -eq 'one') {
                    if (!$Value) { throw 'Supply a test class or Class.test' }
                    & .\scripts\Integration.ps1 -Tests "*$Value" -Screens $(if ($Value -like 'ScreenTest*') { 'en' }) *> $log
                }
                elseif ($Task -in 'look','before') {
                    $choice=@{Before=$Task -eq 'before'}
                    if ($Value) { $choice.Screens=$Value }
                    if ($From) { $choice.Variants=$From }
                    & .\scripts\Look.ps1 @choice *> $log
                }
                else { & .\scripts\Dev.ps1 $Task *> $log }
            }
            catch {
                Select-String -Path $log -Pattern '(^|: )e: |FAILED|^> .*failed' |
                    Select-Object -First 10 -ExpandProperty Line
                Select-String -Path $log -Pattern '^\* What went wrong:' -Context 0,2 | ForEach-Object { $_.Context.PostContext }
                $fresh=Get-ChildItem app/build/test-results/testDebugUnitTest -Filter 'TEST-*.xml' -File -ErrorAction SilentlyContinue |
                    Where-Object { $_.LastWriteTime -gt $began }
                if ($fresh) { try { Show-QuestResults } catch { } } else { Get-Content $log -Tail 8 }
                throw
            }
            $cached=Select-String -Path $log -Pattern ':app:testDebugUnitTest (UP-TO-DATE|FROM-CACHE)' -Quiet
            "Completed $Task in $([int]((Get-Date)-$began).TotalSeconds) s. Log: $log"
            if ($Task -eq 'compile') { return }
            if ($Task -eq 'look') { 'Picture: .tools/look/sheet.png' }
            if ($cached) { 'Gradle reused JVM results.' }
            Show-QuestResults
            if ($Task -eq 'coverage') {
                $folder='app/build/reports/coverage/test/debug'
                $report=([xml](Get-Content "$folder/report.xml" -Raw)).report
                foreach ($counter in $report.counter | Where-Object type -in 'LINE','BRANCH') {
                    $covered=[int]$counter.covered
                    $total=$covered+[int]$counter.missed
                    '{0} coverage {1:P1} ({2}/{3})' -f $counter.type,($covered/$total),$covered,$total
                }
                "JaCoCo report: $PWD/$folder/index.html"
            }
        }
    }
} finally { Pop-Location }
