param(
    [Parameter(Mandatory = $true)][string]$Serial,
    [ValidateSet('arm64-v8a', 'x86_64')][string]$Abi = 'x86_64',
    [string]$SdkPath = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$FixtureDirectory = 'build\native-fixtures',
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$projectPath = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
Push-Location -LiteralPath $projectPath
try {
    if (!(Test-Path -LiteralPath (Join-Path $JavaHome 'bin\javac.exe'))) { throw 'Provide a JDK 17 path with -JavaHome.' }
    $env:JAVA_HOME = $JavaHome
    if (!$SkipBuild) {
        & .\gradlew.bat --offline :app:externalNativeBuildDebug "-PtestAbi=$Abi" --max-workers=2
        if ($LASTEXITCODE) { throw 'Native build failed' }
    }
    $fixturePath = (Resolve-Path -LiteralPath $FixtureDirectory).Path
    python tests/native/prepare-fixture.py --directory $fixturePath
    if ($LASTEXITCODE) { throw 'Fixture validation failed' }
    New-Item -ItemType Directory -Path build/native-jni-classes,build/native-jni-dex -Force | Out-Null
    & (Join-Path $JavaHome 'bin\javac.exe') -encoding UTF-8 -d build/native-jni-classes tests/native/com/localslm/JniBackend.java
    if ($LASTEXITCODE) { throw 'Java test compilation failed' }
    $classFiles = Get-ChildItem build/native-jni-classes/com/localslm -Filter '*.class' | ForEach-Object FullName
    & (Join-Path $SdkPath 'build-tools\35.0.0\d8.bat') --min-api 29 --lib (Join-Path $SdkPath 'platforms\android-34\android.jar') --output build/native-jni-dex @classFiles
    if ($LASTEXITCODE) { throw 'Test DEX compilation failed' }
    $nativeLibrary = Get-ChildItem app/build/intermediates/cxx/Debug -Filter libnative-lib.so -Recurse |
        Where-Object { $_.Directory.Name -eq $Abi } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$nativeLibrary) { throw "No native library was built for $Abi" }
    $adbPath = Join-Path $SdkPath 'platform-tools\adb.exe'
    & $adbPath -s $Serial shell mkdir -p /data/local/tmp/localslm-native-tests
    if ($LASTEXITCODE) { throw 'Test device unavailable' }
    foreach ($file in (Get-ChildItem -LiteralPath $nativeLibrary.Directory.FullName -Filter '*.so')) {
        & $adbPath -s $Serial push $file.FullName /data/local/tmp/localslm-native-tests/
        if ($LASTEXITCODE) { throw 'Native library transfer failed' }
    }
    foreach ($file in @('build/native-jni-dex/classes.dex', (Join-Path $fixturePath 'stories260K.gguf'), (Join-Path $fixturePath 'stories260K-chat.gguf'))) {
        & $adbPath -s $Serial push $file /data/local/tmp/localslm-native-tests/
        if ($LASTEXITCODE) { throw 'Fixture transfer failed' }
    }
    & $adbPath -s $Serial shell 'CLASSPATH=/data/local/tmp/localslm-native-tests/classes.dex LD_LIBRARY_PATH=/data/local/tmp/localslm-native-tests app_process /data/local/tmp/localslm-native-tests com.localslm.JniBackend /data/local/tmp/localslm-native-tests/libnative-lib.so /data/local/tmp/localslm-native-tests/stories260K.gguf /data/local/tmp/localslm-native-tests/stories260K-chat.gguf' | Tee-Object -FilePath build/native-jni-test-results.txt
    if ($LASTEXITCODE) { throw 'Native JNI integration tests failed' }
} finally { Pop-Location }
