# PowerShell twin of scripts/geometry-check/run.sh.
#
# Compiles the real SailGeometry and SailMesh against Gradle's compile
# classpath and runs GeometryCheck. It exists for the same reason as
# scripts/dev-build.ps1: on this machine `bash` is not on PATH inside
# PowerShell, so the .sh twin is unreachable from there.
#
# Usage:
#   .\scripts\geometry-check\run.ps1
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $root

# Same toolchain discovery as dev-build.ps1: the javapath shim in PATH may be
# an old JRE, and Gradle 8.10 needs Java 21.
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

# Gradle prints daemon notices on stdout as well, so the classpath is the last
# non-empty line of the -q output, exactly as run.sh picks it out.
$classpath = (& $gradle -I scripts/neoforged-mirror.init.gradle -q printCompileClasspath --console=plain |
        Where-Object { $_.Trim() -ne '' } |
        Select-Object -Last 1)
if (-not $classpath) {
    throw 'gradle printCompileClasspath returned nothing'
}
$classpath = $classpath.Trim()

$out = Join-Path $root 'build\geometry-check'
if (Test-Path $out) {
    Remove-Item -Recurse -Force $out
}
New-Item -ItemType Directory -Path $out -Force | Out-Null

$javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'

# -proc:none: the classpath carries NeoForge/Mixin annotation processors that
# have nothing to do here and only print noise.
& $javac -Xlint:all -proc:none -d $out -cp $classpath `
    'src\main\java\dev\sailworks\sail\SailGeometry.java' `
    'src\main\java\dev\sailworks\sail\SailMesh.java' `
    'scripts\geometry-check\GeometryCheck.java'
if ($LASTEXITCODE -ne 0) {
    throw "javac failed (exit $LASTEXITCODE)"
}

# Windows JDKs use ';' as the classpath separator.
& $java -cp "$out;$classpath" GeometryCheck
exit $LASTEXITCODE
