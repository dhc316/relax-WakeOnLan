param(
    [string[]]$Tasks = @('assembleDebug', 'testDebugUnitTest'),
    [switch]$GenerateKeystore,
    [string]$KeystorePath = (Join-Path $HOME '.quickwake\release.jks')
)
$ErrorActionPreference = 'Stop'

# Windows PowerShell -File passes comma-separated tasks as a single argument.
$Tasks = @($Tasks -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if (!$Tasks.Count) { throw 'Specify at least one Gradle task.' }

if (!$env:JAVA_HOME -or !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe")) {
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
}
if (!(Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe")) { throw 'Set JAVA_HOME to JDK 17 or 21.' }

if ($GenerateKeystore -or $PSBoundParameters.ContainsKey('KeystorePath')) {
    $KeystorePath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($KeystorePath)
    if ($GenerateKeystore) {
        $keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
        if (!(Test-Path -LiteralPath $keytool)) { throw "Missing keytool: $keytool" }
        if (Test-Path -LiteralPath $KeystorePath) { throw "Refusing to overwrite existing keystore: $KeystorePath" }
        [IO.Directory]::CreateDirectory((Split-Path -Parent $KeystorePath)) | Out-Null
        if ([string]::IsNullOrWhiteSpace($env:KEY_ALIAS)) { $env:KEY_ALIAS = 'quickwake' }
        $keyArgs = @('-genkeypair', '-keystore', $KeystorePath, '-storetype', 'JKS',
            '-alias', $env:KEY_ALIAS, '-keyalg', 'RSA', '-keysize', '3072',
            '-validity', '10000', '-dname', 'CN=Relax WoL')
        # Never include a password in the process command line. Prompt for missing values.
        if ($env:KEYSTORE_PASSWORD) { $keyArgs += @('-storepass:env', 'KEYSTORE_PASSWORD') }
        if ($env:KEY_PASSWORD) { $keyArgs += @('-keypass:env', 'KEY_PASSWORD') }
        & $keytool @keyArgs
        if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $KeystorePath -PathType Leaf)) {
            throw 'Keystore generation failed.'
        }
        Write-Host "Created $KeystorePath (alias: $env:KEY_ALIAS). Back it up securely; do not commit it."
    }
    $env:KEYSTORE_PATH = $KeystorePath
}

if ($GenerateKeystore -or ($Tasks -match '(^|:)assembleRelease$')) {
    Write-Host 'For -Tasks assembleRelease set these environment variables before building:'
    Write-Host '  KEYSTORE_PATH     Absolute path to the release keystore'
    Write-Host '  KEYSTORE_PASSWORD Keystore password'
    Write-Host '  KEY_ALIAS         Signing key alias (default generated alias: quickwake)'
    Write-Host '  KEY_PASSWORD      Private key password (same as store password if accepted at prompt)'
    if ($GenerateKeystore -and !$PSBoundParameters.ContainsKey('Tasks')) { return }
    if ([string]::IsNullOrWhiteSpace($env:KEYSTORE_PATH) -or
        !(Test-Path -LiteralPath $env:KEYSTORE_PATH -PathType Leaf) -or
        [string]::IsNullOrWhiteSpace($env:KEYSTORE_PASSWORD) -or
        [string]::IsNullOrWhiteSpace($env:KEY_ALIAS) -or
        [string]::IsNullOrWhiteSpace($env:KEY_PASSWORD)) {
        Write-Warning 'Release signing is incomplete. The app falls back to debug signing; do not publish that APK.'
    }
}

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
