$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"

$Version = "3.0.0"
$Tag = "v$Version"
$RepoName = "galaxy-shutter-mute"
$ProjectSrc = "y:\내 드라이브\AI\App_Bulid\galaxy-shutter-mute"
$BuildDir = Join-Path $env:LOCALAPPDATA "Temp\galaxy-shutter-mute-build-v30"
$GitStageDir = Join-Path $env:LOCALAPPDATA "Temp\galaxy-shutter-mute-git"
$SdkRoot = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$JavaHome = "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
$GradleBat = "C:\Users\cybereun\.gradle\wrapper\dists\gradle-8.9-bin\90cnw93cvbtalezasaz0blq0a\gradle-8.9\bin\gradle.bat"
$AdbExe = Join-Path $SdkRoot "platform-tools\adb.exe"

$env:JAVA_HOME = $JavaHome
$env:ANDROID_HOME = $SdkRoot
$env:ANDROID_SDK_ROOT = $SdkRoot
$env:PATH = "$JavaHome\bin;C:\Program Files\Git\cmd;C:\Program Files\GitHub CLI;$env:PATH"

Write-Host "[1/6] Preparing clean local build directory ..."
if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null
Get-ChildItem -Path $ProjectSrc -Force | Where-Object { $_.Name -ne ".git" -and $_.Extension -ne ".apk" -and $_.Extension -ne ".zip" -and $_.Name -notlike "naver-blog*" } | ForEach-Object {
    Copy-Item -Path $_.FullName -Destination $BuildDir -Recurse -Force
}

$SdkEscaped = $SdkRoot.Replace("\", "\\")
Set-Content -Path (Join-Path $BuildDir "local.properties") -Value "sdk.dir=$SdkEscaped" -Encoding ASCII

$KeystorePath = Join-Path $env:USERPROFILE ".android\galaxy-shutter-mute-release.jks"

Write-Host "[2/6] Building standalone $Tag release APK ..."
Push-Location $BuildDir
try {
    & $GradleBat assembleRelease --no-daemon `
        "-PRELEASE_STORE_FILE=$KeystorePath" `
        "-PRELEASE_STORE_PASSWORD=shutter24" `
        "-PRELEASE_KEY_ALIAS=shutter" `
        "-PRELEASE_KEY_PASSWORD=shutter24"
    $GradleExit = $LASTEXITCODE
} finally {
    Pop-Location
}

if ($GradleExit -ne 0) {
    Write-Error "Gradle assembleRelease failed with exit code $GradleExit"
    exit 1
}

$BuiltApk = Join-Path $BuildDir "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $BuiltApk)) {
    Write-Error "APK not found at $BuiltApk"
    exit 1
}

Write-Host "[3/6] Verifying APK signature and copying to project folder ..."
& (Join-Path $SdkRoot "build-tools\35.0.0\apksigner.bat") verify --print-certs $BuiltApk
if ($LASTEXITCODE -ne 0) {
    Write-Error "apksigner verification failed!"
    exit 1
}

$DestApk = Join-Path $ProjectSrc "GalaxyShutterMute-$Tag.apk"
Copy-Item -Path $BuiltApk -Destination $DestApk -Force
$Info = Get-Item $DestApk
Write-Host "APK READY: $($Info.FullName) ($([Math]::Round($Info.Length / 1MB, 2)) MB)"

Write-Host "[4/6] Installing and configuring on Galaxy S24 Ultra (if connected) ..."
& $AdbExe start-server | Out-Null
$Devs = (& $AdbExe devices) -join "`n"
if ($Devs -match "R3CX10K3J4B\s+device") {
    & $AdbExe -s R3CX10K3J4B install -r $DestApk
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "ADB install failed with exit code $LASTEXITCODE"
    } else {
        & $AdbExe -s R3CX10K3J4B shell settings put system csc_pref_camera_forced_shuttersound_key 0
        & $AdbExe -s R3CX10K3J4B shell cmd notification allow_dnd com.shutter.mutes24
        & $AdbExe -s R3CX10K3J4B shell appops set com.shutter.mutes24 REQUEST_INSTALL_PACKAGES allow
        & $AdbExe -s R3CX10K3J4B shell dumpsys deviceidle whitelist +com.shutter.mutes24 | Out-Null

        $SvcComp = "com.shutter.mutes24/com.shutter.mutes24.CameraMuteAccessibilityService"
        $ExistingA11y = (& $AdbExe -s R3CX10K3J4B shell settings get secure enabled_accessibility_services).Trim()
        if ([string]::IsNullOrWhiteSpace($ExistingA11y) -or $ExistingA11y -eq "null") {
            $NewA11y = $SvcComp
        } elseif ($ExistingA11y -notlike "*$SvcComp*") {
            $NewA11y = "${ExistingA11y}:$SvcComp"
        } else {
            $NewA11y = $ExistingA11y
        }
        & $AdbExe -s R3CX10K3J4B shell settings put secure enabled_accessibility_services $NewA11y
        & $AdbExe -s R3CX10K3J4B shell settings put secure accessibility_enabled 1

        Write-Host "DEVICE_INSTALLED=YES"
        & $AdbExe -s R3CX10K3J4B shell am force-stop com.shutter.mutes24
        & $AdbExe -s R3CX10K3J4B shell am start -n com.shutter.mutes24/.MainActivity
    }
} else {
    Write-Host "DEVICE_INSTALLED=SKIPPED (USB not connected)"
}

Write-Host "[5/6] Pushing source code to GitHub ..."
$GhUser = (& gh api user --jq .login).Trim()
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($GhUser)) {
    Write-Error "GitHub CLI is not authenticated."
    exit 1
}
$FullRepo = "$GhUser/$RepoName"
Write-Host "GITHUB_REPO=$FullRepo"

if (Test-Path $GitStageDir) { Remove-Item -Recurse -Force $GitStageDir }
New-Item -ItemType Directory -Force -Path $GitStageDir | Out-Null

# Check if remote repo already exists
& gh repo view $FullRepo *> $null
$RepoExists = ($LASTEXITCODE -eq 0)

if ($RepoExists) {
    & gh repo clone $FullRepo $GitStageDir
    Get-ChildItem -Path $GitStageDir -Force | Where-Object { $_.Name -ne ".git" } | Remove-Item -Recurse -Force
} else {
    Push-Location $GitStageDir
    & git init -b main
    Pop-Location
}

Get-ChildItem -Path $ProjectSrc -Force | Where-Object { $_.Name -ne ".git" -and $_.Extension -ne ".apk" -and $_.Extension -ne ".zip" -and $_.Name -notlike "naver-blog*" } | ForEach-Object {
    Copy-Item -Path $_.FullName -Destination $GitStageDir -Recurse -Force
}

Push-Location $GitStageDir
try {
    & git config user.name "Lebi_Cybereun"
    & git config user.email "$GhUser@users.noreply.github.com"
    & git add -A
    $Status = & git status --porcelain
    if (-not [string]::IsNullOrWhiteSpace(($Status -join ""))) {
        & git commit -m "Release ${Tag}: header icon, version badge, developer sheet, and GitHub auto-updater"
    }

    if (-not $RepoExists) {
        & gh repo create $FullRepo --public --description "갤럭시 S24 울트라 원클릭 카메라 셔터음 무음 앱" --source . --remote origin --push
        if ($LASTEXITCODE -ne 0) {
            Write-Error "gh repo create failed!"
            exit 1
        }
    } else {
        & git push -u origin main
        if ($LASTEXITCODE -ne 0) {
            Write-Error "git push failed!"
            exit 1
        }
    }
} finally {
    Pop-Location
}

Write-Host "[6/6] Publishing GitHub Release $Tag with APK asset ..."
$ReleaseNotes = @"
## 셔터음 무음 $Tag (완전 올인원 단독 앱!)

- **PC · 터미널 · 보조 앱(Shizuku) 완전 불필요!** 앱 내부에 무선 디버깅 페어링·자동 잠금 해제 엔진 탑재
- **깔끔한 2탭 구성**: [1. 초기 설정] 탭에서 알림창 6자리 코드 입력만으로 최초 1회 잠금 해제 → [2. 셔터음 무음] 탭에서 버튼 한 번으로 바로 사용
- 갤럭시 S24 · S25 · S26 · Z폴드/플립 전 기종 지원
- 삼성 기본 카메라 + 카카오톡·인스타그램·QR 등 모든 앱 카메라 자동 무음 및 종료 시 벨소리 자동 복원
- 미니멀 개발자 정보 시트 및 GitHub Releases 자동 업데이트 지원
"@

$NotesFile = Join-Path $env:LOCALAPPDATA "Temp\release-notes-$Tag.md"
Set-Content -Path $NotesFile -Value $ReleaseNotes -Encoding UTF8

& gh release view $Tag --repo $FullRepo *> $null
if ($LASTEXITCODE -eq 0) {
    & gh release upload $Tag $DestApk --repo $FullRepo --clobber
    & gh release edit $Tag --repo $FullRepo --title "셔터음 무음 $Tag" --notes-file $NotesFile
} else {
    & gh release create $Tag $DestApk --repo $FullRepo --title "셔터음 무음 $Tag" --notes-file $NotesFile
}
if ($LASTEXITCODE -ne 0) {
    Write-Error "gh release publish failed!"
    exit 1
}

$ReleaseUrl = (& gh release view $Tag --repo $FullRepo --json url --jq .url).Trim()
Write-Host "RELEASE_URL=$ReleaseUrl"
exit 0
