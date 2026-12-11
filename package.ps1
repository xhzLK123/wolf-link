param()
$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
$workspaceRoot = Split-Path -Parent $projectRoot
$outputRoot = Join-Path $projectRoot 'dist'
$artifact = Join-Path $projectRoot 'mod\build\libs\wolf-link-1.0.2.jar'
$sourceJar = Join-Path $projectRoot 'mod\build\libs\wolf-link-1.0.2-sources.jar'
if (-not (Test-Path -LiteralPath $artifact -PathType Leaf)) {
    throw 'Build the mod first with build.cmd.'
}
New-Item -ItemType Directory -Path $outputRoot -Force | Out-Null
foreach ($file in @($artifact, $sourceJar, (Join-Path $projectRoot 'README.zh-CN.md'),
        (Join-Path $projectRoot 'LICENSE'), (Join-Path $projectRoot 'THIRD_PARTY_NOTICES.md'))) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing deliverable: $file" }
    Copy-Item -LiteralPath $file -Destination $outputRoot -Force
}
$stage = Join-Path (Join-Path $workspaceRoot '.tmp') ('wolf-link-package-' + [Guid]::NewGuid().ToString('N'))
$stagedProject = Join-Path $stage 'wolf-link'
$stagedMod = Join-Path $stagedProject 'mod'
New-Item -ItemType Directory -Path $stagedMod -Force | Out-Null
foreach ($name in @('src', 'gradle', 'gradlew', 'gradlew.bat', 'build.gradle', 'settings.gradle', 'gradle.properties', '.gitignore')) {
    Copy-Item -LiteralPath (Join-Path (Join-Path $projectRoot 'mod') $name) -Destination $stagedMod -Recurse
}
foreach ($name in @('.gitignore', '.gitattributes', 'build.cmd', 'test.cmd', 'package.ps1', 'README.md', 'README.zh-CN.md', 'LICENSE', 'THIRD_PARTY_NOTICES.md')) {
    Copy-Item -LiteralPath (Join-Path $projectRoot $name) -Destination $stagedProject
}
Compress-Archive -LiteralPath $stagedProject -DestinationPath (Join-Path $outputRoot 'wolf-link-1.0.2-project.zip') -Force
Get-ChildItem -LiteralPath $outputRoot -File | ForEach-Object {
    if ($_.Extension -eq '.jar' -or $_.Extension -eq '.zip') {
        $digest = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        [IO.File]::WriteAllText(($_.FullName + '.sha256'), ($digest + '  ' + $_.Name + [Environment]::NewLine))
    }
}
Get-ChildItem -LiteralPath $outputRoot -File | Select-Object Name, Length
