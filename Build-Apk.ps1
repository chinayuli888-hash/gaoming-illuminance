[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $OutputApk,
    [string] $JdkRoot = $env:JAVA_HOME,
    [string] $SdkRoot = $env:ANDROID_HOME,
    [string] $ToolchainRoot,
    [string] $BuildToolsVersion = '35.0.0',
    [string] $KeyStore,
    [string] $KeyAlias = 'gaoming-illuminance',
    [string] $PasswordVariable = 'GAOMING_ILLUMINANCE_STORE_PASSWORD'
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Invoke-Checked([string] $Executable, [string[]] $Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Build command exited with code ${LASTEXITCODE}: $Executable"
    }
}

function Remove-TemporaryDirectory([string] $Directory, [string] $Parent, [string] $Prefix) {
    if (!(Test-Path -LiteralPath $Directory -PathType Container)) { return }
    $resolved = (Resolve-Path -LiteralPath $Directory).Path
    $resolvedParent = (Resolve-Path -LiteralPath $Parent).Path.TrimEnd('\', '/')
    if ((Split-Path -Parent $resolved) -ne $resolvedParent -or
        !(Split-Path -Leaf $resolved).StartsWith($Prefix)) {
        throw "Unexpected temporary directory: $resolved"
    }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}

function New-LocalSigner([string] $Parent, [string] $SignerDirectory, [string] $Keytool) {
    $staging = Join-Path $Parent ('signer-staging-' + [Guid]::NewGuid().ToString('N'))
    [void][IO.Directory]::CreateDirectory($staging)
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $passwordBytes = New-Object byte[] 32
    try {
        $random.GetBytes($passwordBytes)
        $password = [Convert]::ToBase64String($passwordBytes)
        $securePassword = ConvertTo-SecureString -String $password -AsPlainText -Force
        $encrypted = ConvertFrom-SecureString -SecureString $securePassword
        [IO.File]::WriteAllText((Join-Path $staging 'password.dpapi'), $encrypted)
        [Environment]::SetEnvironmentVariable($PasswordVariable, $password, 'Process')
        Invoke-Checked $Keytool @(
            '-J-Duser.language=en', '-genkeypair', '-noprompt', '-storetype', 'PKCS12',
            '-keystore', (Join-Path $staging 'release.p12'),
            '-storepass:env', $PasswordVariable, '-keypass:env', $PasswordVariable,
            '-alias', $KeyAlias, '-keyalg', 'RSA', '-keysize', '3072', '-validity', '10950',
            '-dname', 'CN=Gaoming Illuminance, O=Gaoming Architecture, C=CN'
        )
        try { [IO.Directory]::Move($staging, $SignerDirectory) }
        catch [IO.IOException] {
            if (!(Test-Path -LiteralPath $SignerDirectory -PathType Container)) { throw }
        }
    } finally {
        $random.Dispose()
        [Array]::Clear($passwordBytes, 0, $passwordBytes.Length)
        Remove-TemporaryDirectory $staging $Parent 'signer-staging-'
    }
}

$project = Join-Path $PSScriptRoot 'app/src/main'
$OutputApk = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputApk)
if (Test-Path -LiteralPath $OutputApk) { throw "Output already exists: $OutputApk" }
if (![IO.Directory]::Exists((Split-Path -Parent $OutputApk))) {
    throw "Create the output directory before building: $(Split-Path -Parent $OutputApk)"
}

if (!$SdkRoot) { $SdkRoot = $env:ANDROID_SDK_ROOT }
if (!$SdkRoot -and !$ToolchainRoot) { $SdkRoot = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
if ($ToolchainRoot) {
    if (!$JdkRoot) {
        $installedJdk = Get-ChildItem -LiteralPath (Join-Path $ToolchainRoot 'jdk') -Directory |
            Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin/javac.exe') -PathType Leaf } |
            Select-Object -First 1
        if ($installedJdk) { $JdkRoot = $installedJdk.FullName }
    }
    if (!$SdkRoot) {
        $buildTools = Join-Path $ToolchainRoot 'build/android-15'
        $platform = Join-Path $ToolchainRoot 'platform/android-35/android.jar'
    }
}
if (!$JdkRoot) {
    $javac = Get-Command javac.exe -CommandType Application -ErrorAction SilentlyContinue
    if ($javac) { $JdkRoot = Split-Path -Parent (Split-Path -Parent $javac.Source) }
}
if (!$JdkRoot) { throw 'Specify a JDK using -JdkRoot or JAVA_HOME.' }
if ($SdkRoot) {
    $buildTools = Join-Path $SdkRoot "build-tools/$BuildToolsVersion"
    $platform = Join-Path $SdkRoot 'platforms/android-35/android.jar'
}
if (!$buildTools -or !$platform) { throw 'Specify an Android SDK using -SdkRoot or ANDROID_HOME.' }

$java = Join-Path $JdkRoot 'bin/java.exe'
$javac = Join-Path $JdkRoot 'bin/javac.exe'
$jar = Join-Path $JdkRoot 'bin/jar.exe'
$keytool = Join-Path $JdkRoot 'bin/keytool.exe'
$aapt2 = Join-Path $buildTools 'aapt2.exe'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$d8 = Join-Path $buildTools 'lib/d8.jar'
$apksigner = Join-Path $buildTools 'lib/apksigner.jar'
$lambdaStubs = Join-Path $buildTools 'core-lambda-stubs.jar'
foreach ($file in @($java, $javac, $jar, $keytool, $aapt2, $zipalign, $d8, $apksigner, $platform, $lambdaStubs)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing build tool: $file" }
}

$manifestPath = Join-Path $project 'AndroidManifest.xml'
[xml]$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding utf8
$minSdk = $manifest.manifest.'uses-sdk'.GetAttribute('minSdkVersion', 'http://schemas.android.com/apk/res/android')
if (!$minSdk) { throw 'The manifest must specify minSdkVersion.' }

$scratchParent = [IO.Path]::GetTempPath()
$scratch = Join-Path $scratchParent ('gaoming-illuminance-' + [Guid]::NewGuid().ToString('N'))
$previousPassword = [Environment]::GetEnvironmentVariable($PasswordVariable, 'Process')
try {
    foreach ($dir in @($scratch, "$scratch/generated", "$scratch/classes", "$scratch/dex")) {
        [void][IO.Directory]::CreateDirectory($dir)
    }
    Invoke-Checked $aapt2 @('compile', '--dir', "$project/res", '-o', "$scratch/res.zip")
    Invoke-Checked $aapt2 @(
        'link', '-I', $platform, '--manifest', $manifestPath, '--java', "$scratch/generated",
        '-o', "$scratch/base.apk", "$scratch/res.zip"
    )

    $javaSources = @(Get-ChildItem -Path "$project/java", "$scratch/generated" -File -Filter '*.java' -Recurse |
        ForEach-Object FullName)
    $bootClasspath = $platform + [IO.Path]::PathSeparator + $lambdaStubs
    Invoke-Checked $javac (@(
        '-J-Duser.language=en', '-source', '8', '-target', '8', '-encoding', 'UTF-8',
        '-bootclasspath', $bootClasspath,
        '-d', "$scratch/classes"
    ) + $javaSources)
    Invoke-Checked $jar @('cf', "$scratch/classes.jar", '-C', "$scratch/classes", '.')
    Invoke-Checked $java @(
        '-cp', $d8, 'com.android.tools.r8.D8', '--release', '--lib', $platform,
        '--min-api', $minSdk, '--output', "$scratch/dex", "$scratch/classes.jar"
    )

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::Open("$scratch/base.apk", 'Update')
    try {
        foreach ($dex in Get-ChildItem -LiteralPath "$scratch/dex" -File -Filter '*.dex') {
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $dex.FullName, $dex.Name)
        }
    } finally { $archive.Dispose() }
    Invoke-Checked $zipalign @('-f', '4', "$scratch/base.apk", "$scratch/aligned.apk")

    if (!$KeyStore) {
        $signerParent = Join-Path $env:LOCALAPPDATA 'Gaoming/Illuminance'
        $signer = Join-Path $signerParent 'signing'
        [void][IO.Directory]::CreateDirectory($signerParent)
        if (!(Test-Path -LiteralPath $signer -PathType Container)) {
            New-LocalSigner $signerParent $signer $keytool
        }
        $KeyStore = Join-Path $signer 'release.p12'
        $secretFile = Join-Path $signer 'password.dpapi'
        if (!(Test-Path -LiteralPath $secretFile -PathType Leaf)) {
            throw "The existing local signer lacks its DPAPI password file: $secretFile"
        }
        $securePassword = ConvertTo-SecureString -String ([IO.File]::ReadAllText($secretFile))
        $password = [System.Net.NetworkCredential]::new('', $securePassword).Password
        [Environment]::SetEnvironmentVariable($PasswordVariable, $password, 'Process')
    }
    $KeyStore = (Resolve-Path -LiteralPath $KeyStore).Path
    if (![Environment]::GetEnvironmentVariable($PasswordVariable, 'Process')) {
        throw "Set the signing password in the process environment variable $PasswordVariable."
    }
    Invoke-Checked $java @(
        '-jar', $apksigner, 'sign', '--ks', $KeyStore, '--ks-key-alias', $KeyAlias,
        '--ks-pass', "env:$PasswordVariable", '--key-pass', "env:$PasswordVariable",
        '--min-sdk-version', $minSdk, '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'true',
        '--v3-signing-enabled', 'true', '--v4-signing-enabled', 'false',
        '--out', "$scratch/signed.apk", "$scratch/aligned.apk"
    )
    Invoke-Checked $java @('-jar', $apksigner, 'verify', '--verbose', '--print-certs', "$scratch/signed.apk")
    Invoke-Checked $zipalign @('-c', '4', "$scratch/signed.apk")
    [IO.File]::Copy("$scratch/signed.apk", $OutputApk)
    Get-FileHash -LiteralPath $OutputApk -Algorithm SHA256
} finally {
    [Environment]::SetEnvironmentVariable($PasswordVariable, $previousPassword, 'Process')
    Remove-TemporaryDirectory $scratch $scratchParent 'gaoming-illuminance-'
}
