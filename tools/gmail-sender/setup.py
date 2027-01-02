"""Connects a deployed tools/gmail-sender/Code.gs. Run from the repository root. connect needs: pip install "psycopg[binary]"

  python tools/gmail-sender/setup.py connect URL
      Gives the new script its signing key (once), checks it, then saves the address and key in the live Vault.
  ... setup.py check URL     Asks the deployed script how many emails are left today. Sends no email.

The key is made here and kept in ready/, which Git ignores. See docs/GMAIL_SENDER.md.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import time
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
READY = HERE / "ready"
URL = re.compile(r"https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec")


def signing_key(ready: Path = READY) -> str:
    ready.mkdir(exist_ok=True)
    file = ready / "secret.txt"
    if not file.exists():
        file.write_text(secrets.token_hex(32), encoding="utf-8")
    return file.read_text(encoding="utf-8").strip()


def envelope(secret: str, message: dict) -> bytes:
    payload = json.dumps(message)
    sig = hmac.new(secret.encode(), payload.encode(), hashlib.sha256).hexdigest()
    return json.dumps({"payload": payload, "sig": sig}).encode()


def post(url: str, body: bytes) -> dict:
    if not URL.fullmatch(url):
        raise SystemExit("That is not a deployed web app address (https://script.google.com/macros/s/.../exec).")
    request = urllib.request.Request(url, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=40) as response:  # Google answers through one redirect
        text = response.read().decode("utf-8", "replace")
    try:
        return json.loads(text)
    except ValueError:
        raise SystemExit("Google showed a web page, not an answer: is Code.gs deployed, with access set to Anyone?") from None


def check(url: str, secret: str) -> dict:
    return post(url, envelope(secret, {"ping": True, "at": int(time.time())}))


def claim(url: str, secret: str) -> None:
    """Give a new script its key. "claimed" is fine when it is ours: the check that follows proves it."""
    answer = post(url, json.dumps({"claim": secret}).encode())
    if answer.get("ok") is not True and answer.get("error") != "claimed":
        raise SystemExit(f"The script did not take the key: {answer}")


def connect(url: str, secret: str) -> None:
    import psycopg

    sys.path.insert(0, str(HERE.parents[1] / "backend" / "supabase"))
    try:
        from migrate import connection_settings, with_dotenv
    finally:
        sys.path.pop(0)

    with psycopg.connect(**connection_settings(with_dotenv(dict(os.environ)))) as conn:
        for name, value in (("gmail_sender_url", url), ("gmail_sender_secret", secret)):
            row = conn.execute("select id from vault.secrets where name = %s", (name,)).fetchone()
            if row:
                conn.execute("select vault.update_secret(%s, %s)", (row[0], value))
            else:
                conn.execute("select vault.create_secret(%s, %s)", (value, name))


def main(args: list[str]) -> int:
    if len(args) == 2 and args[0] in ("check", "connect"):
        secret = signing_key()
        if args[0] == "connect":
            claim(args[1], secret)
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
