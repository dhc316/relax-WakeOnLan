param([string[]]$Tasks = @('assembleDebug', 'testDebugUnitTest'))
$ErrorActionPreference = 'Stop'

# Windows PowerShell -File passes comma-separated tasks as a single argument.
$Tasks = @($Tasks -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if (!$Tasks.Count) { throw 'Specify at least one Gradle task.' }

if (-not ('QuickWakeShortPath' -as [type])) {
    Add-Type -TypeDefinition 'using System; using System.Text; using System.Runtime.InteropServices;
    public static class QuickWakeShortPath {
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
        public static extern uint GetShortPathName(string path, StringBuilder result, uint length);
    }'
}

function Get-ToolPath([string]$Path) {
    $full = (Get-Item -LiteralPath $Path).FullName
    $buf = [Text.StringBuilder]::new(32768)
    $n = [QuickWakeShortPath]::GetShortPathName($full, $buf, $buf.Capacity)
    if ($n -gt 0 -and $n -lt $buf.Capacity) { return $buf.ToString() }
    return $full
}

$projectRoot = Split-Path -Parent $PSScriptRoot
# Keep this file ASCII for Windows PowerShell 5.1 regardless of system code page.
$sibling = '08_LLM' + [char]0x7ffb + [char]0x8bd1 + 'App'
$tools = Get-ToolPath (Join-Path (Split-Path -Parent $projectRoot) "$sibling\.local")
$android = Get-ToolPath (Join-Path $projectRoot 'android')
$gradleExecutable = Join-Path $tools 'gradle\gradle-8.11.1\bin\gradle.bat'
if (!(Test-Path -LiteralPath $gradleExecutable)) { throw "Missing Gradle: $gradleExecutable" }
if (!$env:JAVA_HOME -or !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe")) {
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
}
if (!(Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe")) { throw 'Set JAVA_HOME to JDK 17 or 21.' }
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:ANDROID_HOME = Join-Path $tools 'sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

# Reuse downloaded dependencies without locking or writing the sibling project.
$env:GRADLE_RO_DEP_CACHE = Join-Path $tools 'gradle-home\caches'
$work = Join-Path $android '.gradle\quickwake'
$env:GRADLE_USER_HOME = Join-Path $work 'gradle-home'
$env:ANDROID_USER_HOME = Join-Path $work 'android-user'
$env:TEMP = Join-Path $work 'tmp'
$env:TMP = $env:TEMP
New-Item -ItemType Directory -Force -Path $env:TEMP,$env:ANDROID_USER_HOME,$env:GRADLE_USER_HOME | Out-Null

& $gradleExecutable -p $android --console=plain @Tasks
exit $LASTEXITCODE
