# Prompt3D

말(음성/텍스트)로 3D 모델을 만들고, 대화하듯 중간 수정을 요청하는 안드로이드 앱.

## 동작 구조

```
안드로이드 앱 (음성/채팅/STL 미리보기)
   │  localhost HTTP (브리지 URL)
   ▼
bridge.py  ── 세션별 작업 폴더/대화 상태 관리
   │  Claude Code headless (`claude -p`)
   │   - ANTHROPIC_BASE_URL=https://inference.coralbricks.ai
   │   - ANTHROPIC_AUTH_TOKEN=<사용자가 앱에 입력한 cb_... 키>
   │   - Blender MCP (mcp.json)
   ▼
Blender에서 모델 생성/수정 → STL 내보내기 → 앱으로 다운로드
```

- 앱은 프롬프트와 사용자의 CoralBricks API 키를 **로컬 브리지**에만 보낸다.
- 브리지는 Claude Code를 CoralBricks API로 실행하고, Claude는 Blender MCP로 실제 모델을 만든다.
- STL 생성은 텍스트 전용인 **Ergo value**가 담당한다.
- 완성 후 썸네일은 이미지 입력이 가능한 **DeepSeek value**가 Blender로 렌더하고
  `look`으로 확인한다. 앱 대화창에 썸네일이 표시되며, 탭하면 크게 볼 수 있다.
- 같은 대화에서 "더 크게", "납작하게"처럼 요청하면 Claude Code 세션을 `--resume`으로 이어서
  기존 모델을 수정한다. 앱의 "새 대화"는 새 세션을 시작한다.
- 브리지/키가 없으면 데모 모드(내장 오리 STL 변형)로 동작한다.

## 사용 방법

### 1. 브리지 실행 (Termux/proot)

```bash
cd /root/workspace/claude/projects/Prompt3D/bridge
./start-bridge.sh
# Prompt3D bridge on http://127.0.0.1:8787
```

켜 둔 채로 앱을 사용한다. 필요 조건:

- `claude` CLI (`/root/.local/bin/claude`)
- Blender MCP 서버 (`uvx --python 3.11 mcp-for-blender`) 및 실행 중인 Blender
- 인터넷 연결 (CoralBricks API 호출)

### 2. 앱 설치

- 빌드된 `app/build/outputs/apk/debug/app-debug.apk`를 폰의 `Download` 폴더로 복사한 뒤 탭해서 설치
  - 예: `cp app/build/outputs/apk/debug/app-debug.apk /storage/emulated/0/Download/Prompt3D-v0.2.2.apk`
  - "출처를 알 수 없는 앱 설치"를 허용해야 한다
- 기존 버전이 설치되어 있으면 데이터를 유지한 채 업데이트 설치된다

### 3. 앱 설정 (API 설정)

- 앱 상단 **API 설정**을 연다
  - **브리지 URL**: 기본 `http://127.0.0.1:8787` (같은 폰의 Termux 브리지)
  - **CoralBricks API Key**: 본인 키 `cb_...`
  - **모델 ID**: 기본 `amazon-ergo-1.0-value` (키 등급에 따라 허용 모델이 다름)
- **브리지 연결 테스트**로 "브리지 연결 성공"을 확인한 뒤 **저장**
  - 연결이 실패하면 브리지가 꺼져 있는지 확인한다. 먼저 `bridge/start-bridge.sh`로 브리지를 실행할 것

### 4. 앱 사용법

1. **모델 생성**: 하단 입력창에 "노란 오리 만들어줘"처럼 입력하고 **전송**, 또는 **음성 입력** 버튼으로 말해서 요청한다.
   - 생성 중에는 진행 바와 경과 시간("모델 생성 중... N분 N초")이 표시된다. 보통 1~2분, 최대 30분까지 걸릴 수 있다.
2. **결과 확인**: 응답의 썸네일을 탭하면 크게 볼 수 있고, **3D 모델 보기**를 누르면 STL 뷰어가 열린다.
3. **수정 요청**: 같은 대화에서 "더 크게", "부리를 길게", "납작하게"처럼 이어서 요청하면 기존 모델을 바탕으로 수정한다.
4. **새 대화**: 상단 **새 대화**를 누르면 새 세션으로 처음부터 시작한다.
5. **뷰어/내보내기**: 뷰어에서 드래그로 회전, 핀치로 줌, **공유** 버튼으로 STL 파일을 내보낸다.
6. **데모 모드**: 브리지나 API 키가 없어도 내장 오리 STL 변형으로 앱 동작을 맛볼 수 있다.

예시 결과물(코끼리 모델):

![예시 썸네일](samples/elephant.png)

- STL: [`samples/elephant.stl`](samples/elephant.stl) (32,952 삼각형)

## 프로젝트 구조

```
bridge/
  bridge.py          localhost HTTP 브리지 (/health, /chat, /model)
  mcp.json           Blender MCP 서버 설정
  start-bridge.sh    브리지 실행 스크립트
agent/
  CLAUDE.md          Claude Code용 모델링 지침
app/src/main/java/com/prompt3d/
  MainActivity.kt    채팅/음성 입력
  ChatViewModel.kt   세션/수정 흐름 상태 관리
  SettingsActivity.kt 브리지/API 키/모델 설정
  ViewerActivity.kt  STL 뷰어 + 공유
  data/
    ModelGenerator.kt DemoGenerator + BridgeGenerator
    Stl.kt            STL 파서/라이터/변형
    Session.kt        대화/브리지 세션 저장
    SettingsStore.kt  설정 저장(DataStore)
  ui/
    ChatAdapter.kt
    ModelRenderer.kt  외부 라이브러리 없는 OpenGL ES STL 렌더러
samples/
  elephant.stl       예시 생성 결과 STL
  elephant.png       예시 썸네일
```

## 빌드

```bash
cd /root/workspace/claude/projects/Prompt3D
./build-apk.sh
# app/build/outputs/apk/debug/app-debug.apk
```

이 환경(ARM64)에서는 x86_64 AAPT2를 QEMU로 실행하도록
`gradle.properties`의 `android.aapt2FromMavenOverride`가 설정되어 있다.

## 보안 메모

- 브리지는 `127.0.0.1`에만 바인드된다. 외부에 노출하지 말 것.
- API 키는 앱 전용 DataStore에 저장되고, 브리지 요청 시에만 전달된다.
  공용/배포용이라면 Android Keystore 기반 암호화를 추가할 것.
- 앱은 로컬 브리지 HTTP 통신을 위해 cleartext 트래픽을 허용한다.
  브리지를 원격 서버로 옮길 경우 HTTPS를 사용할 것.
- 브리지는 Claude Code의 내장 도구(Bash/Read/Write/Edit 등)를 `--tools ""`로 끄고,
  Blender MCP 도구만 허용한다. 텍스트 전용 Ergo에는 `look`도 금지한다.