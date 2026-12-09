# 앱 아이콘을 머지하기 전에 찾은 빈틈 (도구를 돌린 뒤의 바뀐 파일, PR 전 검토)

- **종류**: 찾은 문제 (빌드 설정, 그림)와 미리 막은 문제. JM-133 앱 아이콘을 `flutter_launcher_icons` 0.14.4로 만드는 동안, 도구를 처음 돌린 뒤의 바뀐 파일과 PR 전 검토로 찾았다. 커밋하기 전에 고쳤다
- **발견**: 2026-12-09
  - ①: 도구를 처음 돌린 뒤 `git diff`
  - ② ~ ④: PR 전 검토 (에이전트 하나: 설정과 그림 파일. 찾은 것은 actool과 그림 비교로 하나씩 다시 재서 맞춰 봄)
- **상태**: 해결 (JM-133, PR #124, 12-09 23:36 머지. 앱과 문서만 바뀌어 서버 배포는 없음). 고치지 않은 것은 아래 "남긴 것"
- **영향**: 그대로 나갔다면 다음 일이 있었다
  - 아이콘과 상관없는 iOS 빌드 설정 두 줄이 켜고 끄는 값에 맞지 않는 값이 되었다 (①)
  - iOS 빌드마다 Xcode가 아이콘 경고 넷을 냈고, 앱의 Info.plist에 아이콘 파일 목록(`CFBundleIconFiles`)과 따로 두는 아이콘 그림 둘이 빠졌다. 홈 화면 아이콘은 그림 묶음(`Assets.car`)에서 와서 시뮬레이터에서는 보이지 않았고, 앱 스토어에 올릴 때의 검사에 걸리는지는 해 보지 않았다 (②, ③)
  - 작은 아이콘의 틀, 밥, 그릇 둘레에 어두운 테두리가 생겼다 (④. 안드로이드 앞 그림, 아이폰 다크와 틴트)

## 현상과 원인과 해결

| | 찾은 방법 | 현상 (고치기 전) | 원인 | 해결 | 확인 (고친 뒤) |
|---|---|---|---|---|---|
| ① | 도구를 처음 돌린 뒤 바뀐 파일 | `ios/Runner.xcodeproj/project.pbxproj`에서 프로젝트 Debug와 Release의 `ASSETCATALOG_COMPILER_GENERATE_SWIFT_ASSET_SYMBOL_EXTENSIONS = YES` 두 줄이 `= AppIcon` | 도구(`lib/ios.dart`)는 빌드 설정에서 xcconfig를 가리키는 첫 줄 뒤에 나오는, `ASSETCATALOG`가 들어간 줄의 값을 이름과 상관없이 모두 아이콘 이름으로 바꾼다. 아이콘 이름 줄 셋은 이미 `AppIcon`이고, Profile의 같은 줄은 그 첫 줄 앞이라 그대로다 | 돌린 뒤 `git diff`로 그 두 줄뿐인지 보고 그 파일을 되돌린다. 설정 파일 머리의 "돌린 뒤 할 일" 1 | 복사한 폴더에서 두 번 다시 돌려 두 번 모두 같은 두 줄(445, 503)만 바뀌는 것을 봤고, "돌린 뒤 할 일"대로 하자 아이콘 파일이 이 PR의 것과 바이트까지 같았다. 이 PR에 그 파일은 없다 |
| ② | PR 전 검토 | Xcode(actool) 경고 셋: 아이폰 60x60@2x, 아이패드 76x76@2x와 83.5x83.5@2x 아이콘이 없다. 출시 앱의 Info.plist에 `CFBundleIconFiles`가 없고 `AppIcon60x60@2x.png`, `AppIcon76x76@2x~ipad.png`가 없다 (main은 다 있다) | 도구가 `Contents.json`의 1024 universal 세 줄(기본, 다크, 틴트)에 `"scale":"1x"`를 넣는다. Xcode의 틀에는 이 칸이 없다 | 세 줄의 scale만 지운다 (sed 한 줄, 앱 스토어용 ios-marketing 줄은 그대로). 설정 파일 머리의 "돌린 뒤 할 일" 2 | actool 경고 6줄 → 0 (main도 0). 출시 빌드에 `CFBundleIconFiles`(아이폰 AppIcon60x60, 아이패드는 AppIcon76x76까지)와 두 그림이 돌아옴. 그림 묶음은 이 고침만으로는 같다 (601,576바이트, 그림 133장) |
| ③ | PR 전 검토 | 쓰지 않게 된 플러터 기본 아이콘 1x 넉 장(`Icon-App-20x20@1x` 등, 282 ~ 762바이트)이 폴더에 남아 Xcode가 "4 unassigned children"으로 경고 | main의 `Contents.json`이 쓰던 파일인데, 도구는 옛 파일을 지우지 않는다. 저장소에 이미 있던 파일이라 바뀐 파일 목록에도 나오지 않았다 | 넉 장을 지운다. 설정 파일 머리의 "돌린 뒤 할 일" 3 | 경고 0 |
| ④ | PR 전 검토 | 바탕이 투명한 그림을 줄인 아이콘의 가장자리가 어둡다. 도구와 같은 칸 경계에서 알파로 무게 둔 평균(바른 그림)과 같은 바탕 위에서 견주면, 24 넘게 다른 칸이 안드로이드 앞 그림 mdpi(108) 255칸(최대 61), xxxhdpi(432) 362칸(60), 아이폰 다크 60@3x(180) 570칸(57), 틴트 522칸(57) | 도구가 쓰는 image 4.13.1의 평균 줄이기가 색과 투명도를 따로 평균 낸다. 원본의 투명한 칸 색이 검정(0, 0, 0)이라 가장자리 칸의 색을 검게 끈다. 한 가지 색 판은 안드로이드가 알파만 써서 상관없다 | 원본 세 장의 투명한 칸(알파 0)에, 그림 칸에서 32칸까지 가까운 그림의 색을 채운다 (기록 저장소 `logo-src/bleed_edges.py`). 알파와 보이는 칸의 색은 바이트까지 그대로다 | 24 넘게 다른 칸: 255 → 16, 362 → 11, 570 → 33, 522 → 0 (최대 61 → 47, 60 → 38, 57 → 28, 57 → 17). 남은 칸은 색이 다른 두 그림의 가장자리가 줄이는 한 칸 안에 함께 드는 자리다. 아이폰 다크의 33칸은 모두 kcal 딱지 아랫변과 그 밑 진한 그림자의 반투명한 가장자리이고, 안드로이드는 mdpi 16칸 중 11칸, xxxhdpi 11칸 중 8칸이 그렇다 (나머지는 투명한 칸이 가까운 다른 그림의 색을 받은 자리). 반투명한 칸끼리 색이 달라 생기는 것은 투명한 칸에 색을 채워도 없어지지 않는다 |

## 남긴 것

- 앱 스토어에 올릴 때의 검사는 해 보지 않았다 (유료 개발자 계정 전). 경고와 Info.plist가 main과 같아진 것까지 봤다
- 색을 채운 투명한 칸이 PNG에서 덜 줄어, 저장소의 아이콘 PNG가 커졌다: 아이폰 363,452 → 422,502바이트, 안드로이드 101,627 → 120,646바이트. 출시 앱의 그림 묶음은 272바이트만 늘었다 (Xcode가 다시 압축한다)
- `Contents.json`과 `colors.xml`은 끝 줄바꿈이 없고 `Contents.json`은 한 줄이다. 다시 돌렸을 때 같은 파일이 되도록 도구의 출력 그대로 두었다 (Xcode에서 아이콘을 고치면 여러 줄로 바뀐다)

## 재는 법

- 경고와 Info.plist, 그림 묶음 (mobile 폴더에서. 이 명령의 `Assets.car`가 출시 빌드의 것과 바이트 수까지 같았다: 초안 601,576, 고친 뒤 601,848): `xcrun actool --compile <빈 폴더> --platform iphoneos --minimum-deployment-target 15.0 --app-icon AppIcon --output-partial-info-plist <폴더>/partial.plist --target-device iphone --target-device ipad --compress-pngs --output-format human-readable-text --warnings --notices ios/Runner/Assets.xcassets`. 초안의 경고 6줄은 ②의 셋과 ③의 같은 경고("4 unassigned children")가 세 번
- 가장자리: 기록 저장소 `update_picture/JM-133/tools/fringe_check.py`. 도구의 평균 줄이기를 그대로 흉내 낸 것이 실제 파일과 모든 칸이 같은지 먼저 보고, 알파로 무게 둔 평균과 같은 바탕에 얹어 견준다. 확대 그림은 `review-app-icon-fringe.jpg`

## 다시 일어나지 않게

- 도구를 다시 돌릴 때: 설정 파일(`mobile/flutter_launcher_icons.yaml`) 머리의 "돌린 뒤 할 일" 셋 ([미리 막은 문제: 앱](prevent-app.md) 1, 2)
- 그림을 다시 내보낼 때: 로고 원본 README의 "다시 만드는 법" 4 (`bleed_edges.py`) ([미리 막은 문제: 앱](prevent-app.md) 3)

## 머지 뒤 확인

12-09 23:36:54 머지 (머지 커밋 36d9270)

- main의 실행(2분 50초): 서버 검사와 앱 검사가 통과하고, 이미지만 만들고(어느 머지로든 되돌릴 수 있게) 배포는 건너뛰었다. 배포를 정하는 단계가 23:39:23에 "앱과 문서만 바뀌었다. 배포를 건너뛴다"를 찍었다 (바뀐 파일 84개가 모두 `mobile/`과 `docs/` 아래)
- 운영 첫 화면: 23:38:50과 23:40:42에 봇 이름표로 읽어 둘 다 200, 38,307바이트로 같았다
- 머지된 main으로 두 기기에 다시 빌드해 깔고 다섯 모양을 다시 봤다: 아이폰 18 Pro 시뮬레이터의 홈 화면 기본, 다크, 틴트와 안드로이드 17 에뮬레이터의 앱 목록(적응형), 홈 화면의 테마 아이콘(아이콘 스타일 Minimal). 찍은 뒤 두 기기의 아이콘 설정은 원래대로 돌렸다
- 실기기와 앱 스토어에 올릴 때의 검사는 아직이다 (위 "남긴 것")

## 기록

- 기록 저장소 `update_picture/JM-133`: `review-app-icon.txt` (찾은 것, 고친 것, 숫자), `review-app-icon-size.txt` (출시 빌드 크기), `review-app-icon-fringe.jpg`, `review-app-icon-home-iphone.jpg`, `review-app-icon-apps-android.jpg`, `tools/fringe_check.py`, `tools/fringe_sheet.py`, `logo-src/bleed_edges.py`, 머지 뒤의 `after-app-icon-*` 사진 다섯 장과 `after-app-icon-compare.jpg`(만들기 전과 머지 뒤를 한 장에)
