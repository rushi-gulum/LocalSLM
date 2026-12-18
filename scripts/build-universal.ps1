param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$SigningDirectory = (Join-Path $env:USERPROFILE '.android\localslm'),
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
$projectPath = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
Push-Location -LiteralPath $projectPath
try {
    if (!$JavaHome) {
        $localJdk = Get-ChildItem .tools -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue |
            Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin\javac.exe') } | Select-Object -First 1
        if ($localJdk) { $JavaHome = $localJdk.FullName }
    }
    if (!$JavaHome -or !(Test-Path -LiteralPath (Join-Path $JavaHome 'bin\keytool.exe'))) { throw 'Provide JDK 17 with -JavaHome.' }
    $env:JAVA_HOME = $JavaHome
    New-Item -ItemType Directory -Path $SigningDirectory -Force | Out-Null
    $keyPath = Join-Path $SigningDirectory 'localslm-distribution.p12'
    $credentialPath = Join-Path $SigningDirectory 'localslm-distribution.password.xml'
    if (!(Test-Path -LiteralPath $keyPath) -and (Test-Path -LiteralPath $credentialPath)) {
        throw 'The protected password exists but the signing key is missing. Restore the key to preserve update compatibility.'
    }
    if ((Test-Path -LiteralPath $keyPath) -and !(Test-Path -LiteralPath $credentialPath)) {
        throw 'The signing key exists but its protected password is missing. Restore it; do not replace the key.'
    }
    if (!(Test-Path -LiteralPath $credentialPath)) {
        $randomBytes = New-Object byte[] 32
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($randomBytes) } finally { $rng.Dispose() }
        $secret = ConvertTo-SecureString ([Convert]::ToBase64String($randomBytes)) -AsPlainText -Force
        $secret | Export-Clixml -LiteralPath $credentialPath
    }
    $securePassword = Import-Clixml -LiteralPath $credentialPath
    $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    try { $env:LOCALSLM_KEY_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer) }
    if (!(Test-Path -LiteralPath $keyPath)) {
        & (Join-Path $JavaHome 'bin\keytool.exe') -genkeypair -noprompt -keystore $keyPath -storetype PKCS12 -alias localslm -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=LocalSLM' -storepass:env LOCALSLM_KEY_PASSWORD -keypass:env LOCALSLM_KEY_PASSWORD
        if ($LASTEXITCODE) { throw 'Signing key creation failed' }
    }
    $env:LOCALSLM_KEYSTORE = $keyPath
    $buildArguments = @(':app:assembleUniversal', ':app:testDebugUnitTest', ':app:lintUniversal', '--console=plain', '--max-workers=2')
    if ($Offline) { $buildArguments += '--offline' }
    & .\gradlew.bat @buildArguments
    if ($LASTEXITCODE) { throw 'Universal build or validation failed' }
    $sourceApk = 'app/build/outputs/apk/universal/app-universal.apk'
    if (!(Test-Path -LiteralPath $sourceApk)) { throw 'Signed universal APK was not produced' }
    New-Item -ItemType Directory -Path build/outputs/installers -Force | Out-Null
    Copy-Item -LiteralPath $sourceApk -Destination build/outputs/installers/LocalSLM-Android-universal.apk
    Write-Output 'Built build/outputs/installers/LocalSLM-Android-universal.apk'
    Write-Output 'Keep the signing key and its protected password for future updates. The password is protected for this Windows account.'
} finally {
    Remove-Item Env:LOCALSLM_KEY_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:LOCALSLM_KEYSTORE -ErrorAction SilentlyContinue
    Pop-Location
}
