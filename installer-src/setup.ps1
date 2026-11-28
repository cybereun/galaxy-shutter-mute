param(
    [ValidateSet("install", "restore")]
    [string]$Mode = "install",
    [switch]$CheckOnly
)

$ErrorActionPreference = "Continue"
try { [Console]::InputEncoding = [System.Text.Encoding]::UTF8 } catch {}
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch {}
$OutputEncoding = [System.Text.Encoding]::UTF8
try { $Host.UI.RawUI.WindowTitle = "갤럭시 셔터음 무음 — 원클릭 자동 설치기" } catch {}
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Adb = Join-Path $Root "tools\adb.exe"
$Apk = Get-ChildItem -Path $Root -Filter "GalaxyShutterMute*.apk" | Select-Object -First 1 -ExpandProperty FullName

try { Clear-Host } catch {}
Write-Host "============================================================" -ForegroundColor Cyan
if ($Mode -eq "install") {
    Write-Host "   갤럭시 셔터음 무음 — 원클릭 자동 설치기 (S24·S25·S26+)" -ForegroundColor Cyan
} else {
    Write-Host "   갤럭시 셔터음 무음 — 강제 셔터음 원래대로 복원" -ForegroundColor Yellow
}
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host ""

if (-not (Test-Path $Adb)) {
    Write-Host "[오류] tools\adb.exe 파일이 없습니다. 압축을 모두 푼 폴더에서 실행해 주세요." -ForegroundColor Red
    exit 1
}

if ($Mode -eq "install" -and (-not $Apk -or -not (Test-Path $Apk))) {
    Write-Host "[오류] APK 파일을 찾을 수 없습니다. 압축을 모두 푼 폴더에서 실행해 주세요." -ForegroundColor Red
    exit 1
}

Write-Host " 연결 방식을 선택해 주세요:" -ForegroundColor White
Write-Host "  [1] USB 케이블로 연결 (가장 간편 · 추천)" -ForegroundColor Green
Write-Host "  [2] Wi-Fi 무선으로 연결 (USB 케이블 없을 때)" -ForegroundColor Yellow
Write-Host ""
if ($CheckOnly) {
    Write-Host "SELF_CHECK_OK"
    exit 0
}
$Choice = (Read-Host "번호 입력 후 엔터 (기본값 1)").Trim()
if ([string]::IsNullOrWhiteSpace($Choice)) { $Choice = "1" }

& $Adb start-server | Out-Null
$TargetSerial = $null

if ($Choice -eq "2") {
    Write-Host ""
    Write-Host " [Wi-Fi 무선 연결 안내]" -ForegroundColor Yellow
    Write-Host "  1. PC와 휴대폰을 같은 Wi-Fi에 연결해 주세요."
    Write-Host "  2. 휴대폰 [설정 > 개발자 옵션 > 무선 디버깅]을 켜고 메뉴로 들어가세요."
    Write-Host "     (개발자 옵션이 없으면 설정 > 휴대전화 정보 > 소프트웨어 정보 > '빌드번호' 7회 터치)"
    Write-Host ""
    Write-Host "  * 처음 연결하는 경우 [페어링 코드로 기기 페어링]을 눌러 나오는 정보를 입력하세요."
    Write-Host "    (이미 페어링된 PC라면 그냥 엔터를 눌러 건너뛰세요)"
    $PairAddr = (Read-Host "  페어링 IP:포트 (예: 192.168.0.10:37123 / 건너뛰기=엔터)").Trim()
    if (-not [string]::IsNullOrWhiteSpace($PairAddr)) {
        $PairCode = (Read-Host "  6자리 페어링 코드 입력").Trim()
        Write-Host "  >> 페어링 시도 중..." -ForegroundColor Cyan
        & $Adb pair $PairAddr $PairCode
        Write-Host ""
    }

    Write-Host "  * 이제 [무선 디버깅] 메인 화면에 표시된 'IP 주소 및 포트'를 입력하세요."
    $ConnAddr = (Read-Host "  연결 IP:포트 (예: 192.168.0.10:41289)").Trim()
    if ([string]::IsNullOrWhiteSpace($ConnAddr)) {
        Write-Host "[오류] 연결 IP:포트가 입력되지 않았습니다." -ForegroundColor Red
        exit 1
    }
    Write-Host "  >> 무선 연결 시도 중 ($ConnAddr)..." -ForegroundColor Cyan
    $ConnOut = (& $Adb connect $ConnAddr) -join "`n"
    Write-Host "  $ConnOut"
    if ($ConnOut -match "connected to") {
        $TargetSerial = $ConnAddr
    } else {
        Write-Host "[연결 실패] IP와 포트 번호, 같은 Wi-Fi 연결 여부를 확인 후 다시 시도해 주세요." -ForegroundColor Red
        exit 1
    }
} else {
    Write-Host ""
    Write-Host " [USB 연결 안내]" -ForegroundColor White
    Write-Host "  1. 휴대폰 [설정 > 개발자 옵션 > USB 디버깅]을 켜주세요."
    Write-Host "     (개발자 옵션이 없으면 설정 > 휴대전화 정보 > 소프트웨어 정보 > '빌드번호' 7회 터치)"
    Write-Host "  2. USB 케이블로 휴대폰을 PC에 연결해 주세요."
    Write-Host "  3. 휴대폰 화면에 'USB 디버깅 허용' 팝업이 뜨면 [허용]을 눌러주세요."
    Write-Host ""
    Write-Host ">> 갤럭시 휴대폰 USB 연결을 기다리는 중입니다 (최대 60초)..." -ForegroundColor Yellow

    for ($i = 0; $i -lt 60; $i++) {
        $lines = & $Adb devices -l
        $usbPhones = @()
        foreach ($line in $lines) {
            if ($line -match "^(\S+)\s+device\s+(.*)$") {
                $serial = $Matches[1]
                $meta = $Matches[2]
                if ($meta -notmatch "model:SM_R" -and $serial -notmatch "_adb-tls-connect") {
                    $usbPhones += $serial
                }
            }
        }
        if ($usbPhones.Count -ge 1) {
            $TargetSerial = $usbPhones[0]
            break
        }
        Start-Sleep -Seconds 1
    }
}

if (-not $TargetSerial) {
    Write-Host ""
    Write-Host "[연결 실패] 연결된 갤럭시 휴대폰을 찾지 못했습니다." -ForegroundColor Red
    Write-Host " - USB 케이블이 데이터 전송을 지원하는지 확인해 주세요."
    Write-Host " - 휴대폰 화면의 'USB 디버깅 허용' 팝업에서 [허용]을 눌렀는지 확인해 주세요."
    Write-Host " - 삼성 '보안 위험 자동 차단'이 켜져 있다면 잠시 끄고 다시 실행해 주세요."
    exit 1
}

$Model = (& $Adb -s $TargetSerial shell getprop ro.product.model).Trim()
$AndroidVer = (& $Adb -s $TargetSerial shell getprop ro.build.version.release).Trim()
Write-Host ""
Write-Host "✓ 연결 확인: $Model (Android $AndroidVer / $TargetSerial)" -ForegroundColor Green
Write-Host ""

if ($Mode -eq "restore") {
    Write-Host ">> 강제 셔터음 설정을 기본값(1)으로 복원하는 중..."
    & $Adb -s $TargetSerial shell settings put system csc_pref_camera_forced_shuttersound_key 1
    $Val = (& $Adb -s $TargetSerial shell settings get system csc_pref_camera_forced_shuttersound_key).Trim()
    Write-Host ""
    Write-Host "✓ 복원 완료! (현재 시스템 값: $Val)" -ForegroundColor Green
    Write-Host "  이제 연결을 해제하셔도 됩니다."
    exit 0
}

Write-Host "[1/5] 셔터음 무음 앱 설치 중..." -ForegroundColor Cyan
& $Adb -s $TargetSerial install -r $Apk
if ($LASTEXITCODE -ne 0) {
    Write-Host "[오류] 앱 설치에 실패했습니다. 휴대폰에서 '보안 위험 자동 차단'을 잠시 끄고 다시 시도해 주세요." -ForegroundColor Red
    exit 1
}

Write-Host "[2/5] 한국 정발 강제 셔터음 잠금 해제 중..." -ForegroundColor Cyan
& $Adb -s $TargetSerial shell settings put system csc_pref_camera_forced_shuttersound_key 0

Write-Host "[3/5] 자동 무음 · 업데이트 · 배터리 절전 예외 권한 설정 중..." -ForegroundColor Cyan
& $Adb -s $TargetSerial shell cmd notification allow_dnd com.shutter.mutes24 2>$null
& $Adb -s $TargetSerial shell appops set com.shutter.mutes24 REQUEST_INSTALL_PACKAGES allow 2>$null
& $Adb -s $TargetSerial shell dumpsys deviceidle whitelist +com.shutter.mutes24 | Out-Null

Write-Host "[4/5] 카메라 자동 무음 엔진 활성화 중..." -ForegroundColor Cyan
$SvcComp = "com.shutter.mutes24/com.shutter.mutes24.CameraMuteAccessibilityService"
$ExistingA11y = (& $Adb -s $TargetSerial shell settings get secure enabled_accessibility_services).Trim()
if ([string]::IsNullOrWhiteSpace($ExistingA11y) -or $ExistingA11y -eq "null") {
    $NewA11y = $SvcComp
} elseif ($ExistingA11y -notlike "*$SvcComp*") {
    $NewA11y = "${ExistingA11y}:$SvcComp"
} else {
    $NewA11y = $ExistingA11y
}
& $Adb -s $TargetSerial shell settings put secure enabled_accessibility_services $NewA11y
& $Adb -s $TargetSerial shell settings put secure accessibility_enabled 1

Write-Host "[5/5] 설정 확인 및 앱 실행 중..." -ForegroundColor Cyan
$FinalKey = (& $Adb -s $TargetSerial shell settings get system csc_pref_camera_forced_shuttersound_key).Trim()
& $Adb -s $TargetSerial shell am force-stop com.shutter.mutes24
& $Adb -s $TargetSerial shell am start -n com.shutter.mutes24/.MainActivity | Out-Null

Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
if ($FinalKey -eq "0") {
    Write-Host "  🎉 모든 설치와 설정이 완벽하게 완료되었습니다!" -ForegroundColor Green
} else {
    Write-Host "  ⚠ 앱은 설치되었으나 시스템 값 확인이 필요합니다 (값: $FinalKey)" -ForegroundColor Yellow
}
Write-Host "============================================================" -ForegroundColor Green
Write-Host ""
Write-Host "  • 이제 연결을 해제하셔도 됩니다. (재부팅해도 유지됩니다)"
Write-Host "  • 앞으로는 휴대폰의 '셔터음 무음' 앱에서 버튼 한 번으로 켜고 끄세요!"
Write-Host "  • 기본 카메라뿐 아니라 카카오톡 사진 촬영도 자동 무음됩니다."
Write-Host ""
exit 0
