#!/usr/bin/env python3
"""Prompt3D 로컬 브리지.

안드로이드 앱 -> (localhost HTTP) -> Claude Code headless + Blender MCP -> STL
Claude Code의 LLM 호출은 사용자의 CoralBricks 키로 inference.coralbricks.ai를 사용한다.
"""
import json
import os
import re
import signal
import subprocess
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

ROOT = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT / "out"
AGENT_DIR = ROOT / "agent"
SESSIONS_FILE = Path(__file__).resolve().parent / "sessions.json"
MCP_CONFIG = Path(__file__).resolve().parent / "mcp.json"
CLAUDE_BIN = os.environ.get("CLAUDE_BIN", "/root/.local/bin/claude")
DEFAULT_MODEL = os.environ.get("CORALBRICKS_MODEL", "amazon-ergo-1.0-value")
THUMB_MODEL = os.environ.get("CORALBRICKS_THUMB_MODEL", "deepseek-v4.1-flash-value")
PORT = int(os.environ.get("PROMPT3D_BRIDGE_PORT", "8787"))
CLAUDE_TIMEOUT = int(os.environ.get("PROMPT3D_CLAUDE_TIMEOUT", "1800"))
THUMB_TIMEOUT = int(os.environ.get("PROMPT3D_THUMB_TIMEOUT", "420"))
LOG_FILE = Path(__file__).resolve().parent / "bridge-events.log"


def log_event(obj):
    try:
        with LOG_FILE.open("a") as f:
            f.write(json.dumps({"ts": int(time.time()), **obj}, ensure_ascii=False) + "\n")
    except Exception:
        pass

SYSTEM_PROMPT = (
    "You are a 3D modeling agent controlling the user's Blender through MCP tools. "
    "Create or modify a 3D-printable model from the user's request. "
    "Work in millimeters and keep the mesh watertight "
    "(single connected component, no boundary edges). "
    "Export the final model as binary STL to the exact file path given in the user message "
    "(use bpy.ops.wm.stl_export with global_scale=1.0 and export_selected_objects=True "
    "on the final object). "
    "If the session folder already has a model, modify it rather than starting over. "
    "You are text-only: do not use the look tool or any image input. "
    "Reply briefly in Korean."
)

THUMB_PROMPT = (
    "최종 STL 파일 하나만으로 썸네일 이미지를 렌더링하세요.\n"
    "- 최종 STL 경로: {model_path}\n"
    "- 기존 Blender 씬의 다른 모델이 렌더에 섞이면 안 됩니다. "
    "execute_blender_code로 새 임시 씬을 만들고, 그 씬에서 최종 STL만 import하세요. "
    "기존 씬의 오브젝트는 수정하거나 삭제하지 마세요.\n"
    "- 임시 씬에서 카메라와 조명을 만들고 import한 모델 전체가 잘 보이게 프레임을 맞추세요.\n"
    "- 해상도는 512x512 정도로 하고, 배경은 밝은 회색으로 하세요.\n"
    "- bpy.ops.render.render(write_still=True)로 정확한 경로에 저장하세요: {path}\n"
    "- 저장 후 look 도구로 결과를 확인하세요. 기존 모델과 겹쳐 보이면 "
    "임시 씬에 최종 STL만 남기고 다시 렌더링하세요.\n"
    "- 렌더 후 임시 씬을 삭제하고 원래 씬으로 복귀하세요.\n"
    "- 답변은 짧게 한국어로 하세요."
)

_lock = threading.Lock()
_sessions = {}
if SESSIONS_FILE.exists():
    try:
        _sessions = json.loads(SESSIONS_FILE.read_text())
    except Exception:
        _sessions = {}


def save_sessions():
    try:
        SESSIONS_FILE.write_text(json.dumps(_sessions))
    except Exception:
        pass


def valid_id(value):
    return bool(value) and re.fullmatch(r"[A-Za-z0-9_-]{1,80}", value) is not None


def run_process(cmd, cwd, env, timeout):
    """하위 프로세스를 별도 프로세스 그룹으로 실행하고, 시간 초과 시 그룹째 종료한다."""
    proc = subprocess.Popen(
        cmd,
        cwd=cwd,
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        start_new_session=True,
    )
    try:
        stdout, stderr = proc.communicate(timeout=timeout)
        return proc, stdout, stderr, False
    except subprocess.TimeoutExpired:
        try:
            os.killpg(proc.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        try:
            stdout, stderr = proc.communicate(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()
            stdout, stderr = proc.communicate()
        return proc, stdout, stderr, True


def parse_claude_json(stdout):
    """Claude Code가 JSON 앞에 붙이는 경고 줄을 무시하고 결과 JSON을 읽는다."""
    for line in reversed(stdout.splitlines()):
        line = line.strip()
        if line.startswith("{"):
            try:
                return json.loads(line)
            except Exception:
                pass
    idx = stdout.rfind("\n{")
    if idx >= 0:
        return json.loads(stdout[idx + 1:])
    return json.loads(stdout)


def validate_api(api_key, model):
    """Claude Code 실행 전에 키/모델이 CoralBricks에서 유효한지 확인한다."""
    payload = json.dumps({
        "model": model,
        "max_tokens": 1,
        "messages": [{"role": "user", "content": "hi"}],
    }).encode("utf-8")
    req = urllib.request.Request(
        "https://inference.coralbricks.ai/v1/messages",
        data=payload,
        method="POST",
        headers={
            "x-api-key": api_key,
            "anthropic-version": "2023-06-01",
            "content-type": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            resp.read()
        return None
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "replace")
        return f"CoralBricks API 오류 {e.code}: {body[:400]}"
    except Exception as e:
        return f"CoralBricks 연결 실패: {e}"


def make_thumbnail(session_id, api_key, model_path):
    """DeepSeek value(이미지 입력 가능)로 최종 STL만 따로 렌더/확인한다."""
    thumb_path = OUT_DIR / session_id / "thumb.png"
    try:
        thumb_path.unlink()
    except FileNotFoundError:
        pass
    except OSError as e:
        log_event({
            "session": session_id,
            "event": "thumb_cleanup_error",
            "detail": str(e),
        })
        return False

    env = dict(os.environ)
    env.pop("ANTHROPIC_API_KEY", None)
    env["ANTHROPIC_BASE_URL"] = "https://inference.coralbricks.ai"
    env["ANTHROPIC_AUTH_TOKEN"] = api_key
    env["ANTHROPIC_MODEL"] = THUMB_MODEL
    env["ANTHROPIC_SMALL_FAST_MODEL"] = THUMB_MODEL
    env["CLAUDE_CODE_MAX_CONTEXT_TOKENS"] = "1048576"
    cmd = [
        CLAUDE_BIN,
        "-p",
        THUMB_PROMPT.format(path=thumb_path, model_path=model_path),
        "--output-format",
        "json",
        "--mcp-config",
        str(MCP_CONFIG),
        "--tools",
        "",
        "--allowedTools",
        "mcp__blender__*",
    ]
    proc, stdout, stderr, timed_out = run_process(
        cmd, str(AGENT_DIR), env, THUMB_TIMEOUT
    )
    if timed_out:
        log_event({"session": session_id, "event": "thumb_timeout"})
        return False
    if proc.returncode != 0:
        log_event({
            "session": session_id,
            "event": "thumb_exit",
            "code": proc.returncode,
            "stdout": stdout[-800:],
            "stderr": stderr[-800:],
        })
        return False
    fresh = thumb_path.exists()
    log_event({
        "session": session_id,
        "event": "thumb_done",
        "exists": thumb_path.exists(),
        "fresh": fresh,
    })
    return fresh


def run_claude(prompt, session_id, api_key, model):
    validation_error = validate_api(api_key, model)
    if validation_error:
        log_event({
            "session": session_id,
            "event": "validate_error",
            "model": model,
            "detail": validation_error,
        })
        return {"reply": validation_error, "error": True}

    work = OUT_DIR / session_id
    work.mkdir(parents=True, exist_ok=True)
    model_path = work / "model.stl"
    full_prompt = (
        f"작업 폴더: {work}\n"
        f"결과 STL 경로: {model_path}\n"
        f"사용자 요청: {prompt}\n"
        "위 경로에 최종 STL을 저장하고, 기존 모델이 있으면 이어서 수정하세요."
    )

    env = dict(os.environ)
    env.pop("ANTHROPIC_API_KEY", None)
    env["ANTHROPIC_BASE_URL"] = "https://inference.coralbricks.ai"
    env["ANTHROPIC_AUTH_TOKEN"] = api_key
    env["ANTHROPIC_MODEL"] = model
    env["ANTHROPIC_SMALL_FAST_MODEL"] = model
    env["CLAUDE_CODE_MAX_CONTEXT_TOKENS"] = "1048576"

    cmd = [
        CLAUDE_BIN,
        "-p",
        full_prompt,
        "--output-format",
        "json",
        "--mcp-config",
        str(MCP_CONFIG),
        "--append-system-prompt",
        SYSTEM_PROMPT,
        "--tools",
        "",
        "--disallowedTools",
        "mcp__blender__look",
        "--allowedTools",
        "mcp__blender__*",
    ]
    claude_session = _sessions.get(session_id)
    if claude_session:
        cmd += ["--resume", claude_session]

    proc, stdout, stderr, timed_out = run_process(
        cmd, str(AGENT_DIR), env, CLAUDE_TIMEOUT
    )
    if timed_out:
        log_event({"session": session_id, "event": "timeout"})
        return {
            "reply": f"모델 생성 시간이 {CLAUDE_TIMEOUT // 60}분을 초과했습니다.",
            "error": True,
        }

    if proc.returncode != 0:
        log_event({
            "session": session_id,
            "event": "exit",
            "code": proc.returncode,
            "stdout": stdout[-1500:],
            "stderr": stderr[-1500:],
        })
        detail = stderr.strip() or stdout.strip()
        return {
            "reply": f"Claude Code 실행 실패: {detail[-800:]}",
            "error": True,
        }

    try:
        data = parse_claude_json(stdout)
    except Exception:
        log_event({
            "session": session_id,
            "event": "parse_error",
            "stdout": stdout[-1000:],
        })
        return {
            "reply": f"응답 파싱 실패: {stdout[-500:]}",
            "error": True,
        }

    if data.get("session_id"):
        _sessions[session_id] = data["session_id"]
        save_sessions()

    reply = data.get("result") or data.get("message") or "완료했습니다."
    result = {"reply": reply, "error": bool(data.get("is_error"))}
    log_event({
        "session": session_id,
        "event": "result",
        "model": model,
        "error": result["error"],
        "reply": reply[:500],
        "has_model": model_path.exists(),
    })
    if model_path.exists():
        result["model_url"] = (
            f"/model?session={session_id}&file=model.stl"
            f"&ts={int(model_path.stat().st_mtime)}"
        )
        if make_thumbnail(session_id, api_key, model_path):
            thumb_path = OUT_DIR / session_id / "thumb.png"
            result["thumbnail_url"] = (
                f"/model?session={session_id}&file=thumb.png"
                f"&ts={int(thumb_path.stat().st_mtime)}"
            )
    return result


class Handler(BaseHTTPRequestHandler):
    server_version = "Prompt3DBridge/1.0"

    def log_message(self, fmt, *args):
        pass

    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urlparse(self.path)
        if parsed.path == "/health":
            self._json(200, {"ok": True})
            return
        if parsed.path == "/model":
            query = parse_qs(parsed.query)
            session_id = query.get("session", [""])[0]
            name = query.get("file", [""])[0]
            if not valid_id(session_id) or name not in ("model.stl", "thumb.png"):
                self._json(400, {"error": "bad request"})
                return
            path = OUT_DIR / session_id / name
            if not path.exists():
                self._json(404, {"error": "not found"})
                return
            data = path.read_bytes()
            self.send_response(200)
            content_type = "image/png" if name.endswith(".png") else "application/octet-stream"
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        self._json(404, {"error": "not found"})

    def do_POST(self):
        parsed = urlparse(self.path)
        if parsed.path != "/chat":
            self._json(404, {"error": "not found"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            payload = json.loads(self.rfile.read(length) or b"{}")
        except Exception:
            self._json(400, {"error": "invalid json"})
            return

        prompt = str(payload.get("prompt", "")).strip()
        session_id = str(payload.get("session_id", "")).strip()
        api_key = str(payload.get("api_key", "")).strip()
        model = str(payload.get("model", "")).strip() or DEFAULT_MODEL

        if not prompt or not valid_id(session_id) or not api_key:
            self._json(400, {"error": "prompt, session_id, api_key required"})
            return

        with _lock:
            result = run_claude(prompt, session_id, api_key, model)
        self._json(200, result)


if __name__ == "__main__":
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    AGENT_DIR.mkdir(parents=True, exist_ok=True)
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print(f"Prompt3D bridge on http://127.0.0.1:{PORT}", flush=True)
    server.serve_forever()