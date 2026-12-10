"""One call to OpenAI's Codex command-line tool (`codex exec`) on the owner's ChatGPT login, locked down.

The login is the owner's ChatGPT account (`codex login` on the VPS, stored in ~/.codex/auth.json). OpenAI calls an API
key the right way to automate Codex and documents the ChatGPT login for automation as an advanced route that draws on
the plan's limits, so every call batches a sheet of pictures (10 Dec 2026 probes: 18,000 to 67,000 tokens a call).

Codex's "read-only" sandbox only stops writes: in a test on 10 Dec the model read a planted secret file through its
shell, and with the shell off it read it again through an MCP server from the user's config. The VPS also holds the
collector's Supabase key, so a picture or a web page that tells the model to read files must find no way to do it:
- every Codex tool is switched off (shell, exec, MCP via the ignored user config and rules, ChatGPT apps, plugins,
  memories, sub-agents, browser, computer use, image generation), except web search for trends;
- the process gets a clean environment (no Supabase or other keys) and an empty working folder;
- every event of the run is checked: a run in which the model used any other tool gives no answer (CodexRefused).
With these flags the same test answered "NO_TOOLS" on Windows and on the VPS (docs/GPT_EDITOR.md).
"""
from __future__ import annotations

import contextlib
import json
import os
import shutil
import subprocess
import tempfile
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

# Codex features that give the model a way to act (`codex features list`, Codex CLI 0.172.0). Switching off
# "view_image" makes `codex exec` end silently with no answer (10 Dec), and attached images do not need it. The model
# still lists a code runner ("exec", from code_mode_host) and helper agents among its tools; on the VPS both failed to
# start, and any use of them would show as an event item and void the answer.
DISABLED_FEATURES = ("shell_tool", "unified_exec", "code_mode_host", "apps", "plugins", "memories", "multi_agent",
                     "browser_use", "computer_use", "image_generation", "hooks", "skill_search", "tool_suggest",
                     "goals", "sleep_tool")
# Event items a locked-down run may produce; any other item (command_execution, mcp_tool_call, file_change, ...) means
# the model reached a tool, and the answer is thrown away.
ANSWER_ITEMS = frozenset({"agent_message", "reasoning", "todo_list", "error"})
SEARCH_ITEMS = frozenset({"web_search"})
# Environment variables passed through: enough to find the program and the login, nothing else. Windows needs its own
# profile variables to find ~/.codex when the job is tried on the owner's PC.
KEEP_ENV = ("HOME", "PATH", "LANG", "LC_ALL", "LC_CTYPE", "TMPDIR", "CODEX_HOME", "SYSTEMROOT", "SYSTEMDRIVE",
            "USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP", "PATHEXT", "COMSPEC")
PROVIDER = "codex"  # ai_calls.provider; the editor's purposes never count against the Groq budgets


class CodexError(RuntimeError):
    """No answer from Codex. Messages carry a short reason, never a prompt, an answer or a token."""


class CodexUnavailable(CodexError):
    """Try again later: not installed, not signed in, a usage limit, a timeout or a failed run."""


class CodexRefused(CodexError):
    """The run used a tool it must not use, or its answer was not the JSON asked for: the answer is not used."""


@dataclass(frozen=True)
class CodexResult:
    data: Any
    seconds: float
    input_tokens: int | None = None
    output_tokens: int | None = None
    searches: int = 0


def clean_env(environ: Mapping[str, str] | None = None) -> dict[str, str]:
    source = os.environ if environ is None else environ
    return {name: source[name] for name in KEEP_ENV if source.get(name)}


def read_events(stdout: str) -> list[dict[str, Any]]:
    events = []
    for line in stdout.splitlines():
        line = line.strip()
        if not line.startswith("{"):
            continue
        with contextlib.suppress(ValueError):
            event = json.loads(line)
            if isinstance(event, dict):
                events.append(event)
    return events


def item_types(events: Sequence[Mapping[str, Any]]) -> list[str]:
    types = []
    for event in events:
        item = event.get("item")
        if str(event.get("type", "")).startswith("item.") and isinstance(item, Mapping):
            types.append(str(item.get("type") or "unknown"))
    return types


def usage_of(events: Sequence[Mapping[str, Any]]) -> tuple[int | None, int | None]:
    for event in reversed(events):
        usage = event.get("usage") if event.get("type") == "turn.completed" else None
        if isinstance(usage, Mapping):
            tokens_in, tokens_out = usage.get("input_tokens"), usage.get("output_tokens")
            return (tokens_in if isinstance(tokens_in, int) else None,
                    tokens_out if isinstance(tokens_out, int) else None)
    return None, None


def failure_reason(events: Sequence[Mapping[str, Any]], stderr: str, code: int) -> str:
    """A short, key-free reason for a failed run: login, usage_limit or exit_<code>."""
    messages = [stderr]
    for event in events:
        if event.get("type") == "error":
            messages.append(str(event.get("message") or ""))
        error = event.get("error")
        if event.get("type") == "turn.failed" and isinstance(error, Mapping):
            messages.append(str(error.get("message") or ""))
    text = " ".join(messages).lower()
    if any(word in text for word in ("usage limit", "rate limit", "429", "quota")):
        return "usage_limit"
    if any(word in text for word in ("not logged in", "401", "unauthorized", "log in", "login")):
        return "login"
    return f"exit_{code}"


Runner = Callable[..., "subprocess.CompletedProcess[str]"]


@dataclass
class CodexRunner:
    binary: str = "codex"
    model: str = ""  # "" = Codex's own default for the signed-in account
    reasoning: str = "low"
    timeout_s: float = 300.0
    ledger: Callable[[dict[str, Any]], None] | None = None
    run: Runner = field(default=subprocess.run, repr=False)
    clock: Callable[[], float] = field(default=time.monotonic, repr=False)
    calls: int = 0

    def command(self, *, workdir: Path, schema: Path, answer: Path, images: Sequence[Path],
                search: bool) -> list[str]:
        command = [shutil.which(self.binary) or self.binary]
        if search:
            command.append("--search")  # a global flag: it goes before the subcommand
        command += ["exec", "--skip-git-repo-check", "--ephemeral", "--ignore-user-config", "--ignore-rules",
                    "-s", "read-only", "-C", str(workdir), "-c", f'model_reasoning_effort="{self.reasoning}"']
        for feature in DISABLED_FEATURES:
            command += ["--disable", feature]
        if self.model:
            command += ["-m", self.model]
        command += ["--output-schema", str(schema), "-o", str(answer), "--json"]
        for image in images:
            command += ["-i", str(image)]
        return command

    def _log(self, purpose: str, started: float, *, ok: bool, status: int | None, error: str | None,
             units: int, tokens: tuple[int | None, int | None] = (None, None)) -> None:
        if self.ledger is None:
            return
        row = {"provider": PROVIDER, "model": self.model or "codex-default", "key_slot": 0, "purpose": purpose,
               "ok": ok, "status": status, "units": units, "latency_ms": int((self.clock() - started) * 1000),
               "error": error, "input_tokens": tokens[0], "output_tokens": tokens[1]}
        with contextlib.suppress(Exception):  # the ledger must never break a call
            self.ledger(row)

    def ask(self, purpose: str, prompt: str, schema: Mapping[str, Any], *, images: Sequence[bytes] = (),
            search: bool = False) -> CodexResult:
        """One `codex exec` run: the prompt on stdin, JPEG sheets attached, the answer held to `schema`."""
        self.calls += 1
        units = max(1, len(images))
        with tempfile.TemporaryDirectory(prefix="stickerdock-editor-") as folder:
            base = Path(folder)
            workdir = base / "work"
            workdir.mkdir()
            schema_path, answer = base / "schema.json", base / "answer.json"
            schema_path.write_text(json.dumps(schema), encoding="utf-8")
            paths = []
            for index, data in enumerate(images, start=1):
                path = base / f"sheet-{index}.jpg"
                path.write_bytes(data)
                paths.append(path)
            command = self.command(workdir=workdir, schema=schema_path, answer=answer, images=paths, search=search)
            started = self.clock()
            try:
                done = self.run(command, input=prompt, capture_output=True, text=True, encoding="utf-8",
                                errors="replace", timeout=self.timeout_s, env=clean_env(), cwd=str(workdir))
            except FileNotFoundError:
                self._log(purpose, started, ok=False, status=None, error="not_installed", units=units)
                raise CodexUnavailable("not_installed") from None
            except subprocess.TimeoutExpired:
                self._log(purpose, started, ok=False, status=None, error="timeout", units=units)
                raise CodexUnavailable("timeout") from None
            events = read_events(done.stdout or "")
            tokens = usage_of(events)
            allowed = ANSWER_ITEMS | (SEARCH_ITEMS if search else frozenset())
            used = sorted({kind for kind in item_types(events) if kind not in allowed})
            if used:
                self._log(purpose, started, ok=False, status=done.returncode, error="used_tools", units=units,
                          tokens=tokens)
                raise CodexRefused("used_tools:" + ",".join(used))
            if done.returncode != 0:
                reason = failure_reason(events, done.stderr or "", done.returncode)
                self._log(purpose, started, ok=False, status=done.returncode, error=reason, units=units,
                          tokens=tokens)
                raise CodexUnavailable(reason)
            text = answer.read_text(encoding="utf-8") if answer.is_file() else ""
        seconds = self.clock() - started
        try:
            data = json.loads(text)
        except ValueError:
            self._log(purpose, started, ok=False, status=0, error="answer_not_json", units=units, tokens=tokens)
            raise CodexRefused("answer_not_json") from None
        self._log(purpose, started, ok=True, status=0, error=None, units=units, tokens=tokens)
        searches = sum(1 for kind in item_types(events) if kind in SEARCH_ITEMS)
        return CodexResult(data, round(seconds, 1), tokens[0], tokens[1], searches)
