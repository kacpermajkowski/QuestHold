# Pushes main and the version tag, then publishes the APKs of the last build as a GitHub release for Obtainium.
$ErrorActionPreference = 'Stop'
$gh=(Get-Command gh -ErrorAction SilentlyContinue).Source
if (!$gh) { $gh="$env:ProgramFiles\GitHub CLI\gh.exe" }
if (!(Test-Path $gh)) { throw 'Install the GitHub CLI: winget install --id GitHub.cli' }
if ((git branch --show-current) -ne 'main') { throw 'Switch to main first' }
if (git status --porcelain) { throw 'Commit or set aside the open changes first' }
$folder="$PWD\app\build\outputs\apk\debug"
$build=Get-Content "$folder\output-metadata.json" -Raw | ConvertFrom-Json
$version=$build.elements[0].versionName
$tag="v$version"
$current=[regex]::Match((git show "HEAD:app/build.gradle.kts" | Out-String),'versionName = "([^"]+)"').Groups[1].Value
if ($version -ne $current) { throw "The last build is $version, but the current version is $current. Run .\q build first." }
git rev-parse --verify --quiet "refs/tags/$tag" | Out-Null
if ($LASTEXITCODE) { throw "There is no tag $tag" }
git push origin main "refs/tags/$tag"
if ($LASTEXITCODE) { throw 'Push failed' }
# Updates install only when every release has the same signature.
$output="$PWD\.tools\release"
New-Item -ItemType Directory -Force $output | Out-Null
$files=foreach ($item in $build.elements) {
    $abi=($item.filters | Where-Object filterType -eq 'ABI').value
    $copy="$output\QuestHold-$version-$abi.apk"
    Copy-Item "$folder\$($item.outputFile)" $copy -Force
    $copy
}
$last=& $gh release list --limit 1 --json tagName --jq '.[0].tagName'
$range=if ($last -and $last -ne $tag) { "$last..$tag" } else { "$tag~1..$tag" }
$notes="$output\notes.md"
[IO.File]::WriteAllLines($notes,[string[]]@(git log $range --format='- %s'),(New-Object Text.UTF8Encoding $false))
& $gh release create $tag @files --verify-tag --title "QuestHold $version" --notes-file $notes
if ($LASTEXITCODE) { throw 'The release was not created' }
