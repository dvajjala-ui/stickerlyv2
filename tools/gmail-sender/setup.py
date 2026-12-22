"""Sets up tools/gmail-sender/Code.gs. Run with the worker's Python from the repository root:

  backend/worker/.venv/Scripts/python tools/gmail-sender/setup.py prepare
      Writes ready/Code.gs with a fresh signing secret, to paste into script.google.com. Touches nothing online.
  ... setup.py check URL     Asks the deployed script how many emails are left today. Sends no email.
  ... setup.py connect URL   Runs check, then saves the address and secret in the live project's Vault.

ready/ holds the secret and is ignored by Git. See docs/GMAIL_SENDER.md.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import re
import secrets
import sys
import time
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
READY = HERE / "ready"
URL = re.compile(r"https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec")


def prepare(ready: Path = READY) -> Path:
    ready.mkdir(exist_ok=True)
    key = ready / "secret.txt"
    if not key.exists():  # keep one secret, so preparing twice does not break a deployed script
        key.write_text(secrets.token_hex(32), encoding="utf-8")
    out = ready / "Code.gs"
    source = (HERE / "Code.gs").read_text(encoding="utf-8")
    out.write_text(source.replace("'__SECRET__'", f"'{key.read_text(encoding='utf-8').strip()}'"), encoding="utf-8")
    return out


def envelope(secret: str, message: dict) -> bytes:
    payload = json.dumps(message)
    sig = hmac.new(secret.encode(), payload.encode(), hashlib.sha256).hexdigest()
    return json.dumps({"payload": payload, "sig": sig}).encode()


def check(url: str, secret: str) -> dict:
    if not URL.fullmatch(url):
        raise SystemExit("That is not a deployed web app address (https://script.google.com/macros/s/.../exec).")
    body = envelope(secret, {"ping": True, "at": int(time.time())})
    request = urllib.request.Request(url, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=40) as response:  # Google answers through one redirect
        text = response.read().decode("utf-8", "replace")
    try:
        return json.loads(text)
    except ValueError:
        raise SystemExit("Google showed a web page instead of an answer. Deploy it with access set to Anyone.") from None


def connect(url: str, secret: str) -> None:
    import psycopg

    from stickerworker.cli import load_dotenv
    from stickerworker.migrate import connection_settings

    load_dotenv()
    with psycopg.connect(**connection_settings()) as conn:
        for name, value in (("gmail_sender_url", url), ("gmail_sender_secret", secret)):
            row = conn.execute("select id from vault.secrets where name = %s", (name,)).fetchone()
            if row:
                conn.execute("select vault.update_secret(%s, %s)", (row[0], value))
            else:
                conn.execute("select vault.create_secret(%s, %s)", (value, name))


def main(args: list[str]) -> int:
    if args == ["prepare"]:
        print(f"Ready to paste: {prepare()}")
        return 0
    if len(args) == 2 and args[0] in ("check", "connect"):
        secret = (READY / "secret.txt").read_text(encoding="utf-8").strip()
        answer = check(args[1], secret)
        print(json.dumps(answer))
        if answer.get("ok") is not True:
            return 1
        if args[0] == "connect":
            connect(args[1], secret)
            print("Saved in Vault.")
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
