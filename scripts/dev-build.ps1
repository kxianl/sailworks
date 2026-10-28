# PowerShell twin of scripts/dev-build.sh.
#
# Why this exists: the Gradle distribution is unpacked locally and the NeoForged
# maven needs the mirror init script on this network, so `gradlew` alone is not
# enough. And on this machine `bash` is not on PATH inside PowerShell, so the
# .sh wrapper is not reachable either.
#
# Usage:
#   .\scripts\dev-build.ps1 runClient
#   .\scripts\dev-build.ps1 build
#   .\scripts\dev-build.ps1 -q printCompileClasspath
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]] $GradleArgs
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

# The launcher JVM in PATH is an Oracle javapath shim that may point at an old
# JRE; Gradle 8.10 and the mod toolchain both want Java 21.
if (-not $env:JAVA_HOME) {
    $jdk = 'D:\Program Files\Java\jdk-21'
    if (-not (Test-Path $jdk)) {
        throw "JAVA_HOME is unset and $jdk does not exist; set JAVA_HOME to a JDK 21."
    }
    $env:JAVA_HOME = $jdk
}

$gradle = Join-Path 'E:\document\_tools\gradle-dist\gradle-8.10.2\bin' 'gradle.bat'
if (-not (Test-Path $gradle)) {
    throw "Gradle not found at $gradle; set the path or install one."
}

if (-not $GradleArgs) {
    $GradleArgs = @('build')
}

& $gradle -I scripts/neoforged-mirror.init.gradle @GradleArgs --console=plain
exit $LASTEXITCODE
