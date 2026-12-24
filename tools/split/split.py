"""Builds one Git repository per service from this one (docs/SERVICE_SPLIT_PLAN.md, step 6).

    python tools/split/split.py <folder>              make every repository in <folder>
    python tools/split/split.py <folder> --only app   make one
    python tools/split/split.py <folder> --env        also give each its own .env, with only its settings
    python tools/split/split.py <folder> --shared     copy contracts/ and the borrowed files into repositories made before

It works on this computer only: nothing is uploaded, no GitHub repository is made. A folder that exists is never replaced.
Only files Git tracks, or would track, are copied, so .env and other ignored files stay out. Each repository starts with one commit: the
history stays here. Folders keep their names, so a change can be carried over as a patch.
"""
from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HERE = "tools/split/"
COMMON = [".gitignore", ".gitattributes", "contracts/README.md", "contracts/RULES.md"]
CATALOGUE = ["contracts/catalogue.json", "contracts/catalogue.sample.json"]
FLOW = ".github/workflows/"

# own: what the service's repository holds. borrowed: files another service owns, copied to build or test against.
# env: the settings its own .env.example names. extra: file in the new repository -> template here.
SERVICES: dict[str, dict] = {
    "app": {
        "guide": "app/AGENTS.md", "about": "StickerDock for Android and iPhone",
        "own": ["app", FLOW + "app.yml", FLOW + "ios.yml", FLOW + "release.yml", "docs/IOS.md", "docs/PLAY_STORE_LAUNCH.md",
                "docs/flows/send-first-spec.md", "docs/research/ux-review-2026-12-09.md",
                "tools/ci-signing.ps1", "tools/dev-env.ps1", "tools/dev-env.sh", "tools/dev_discover.py", "tools/device-facts.sh",
                "tools/droid.py", "tools/keyboard-check.sh", "tools/release.ps1", "tools/setup-dual.ps1"],
        "borrowed": CATALOGUE + ["contracts/account.json"],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY"]},
    "site": {
        "guide": "site/AGENTS.md", "about": "StickerDock's website",
        "own": ["site", FLOW + "site.yml"], "borrowed": CATALOGUE, "env": [], "extra": {FLOW + "pages.yml": "pages-site.yml"}},
    "admin": {
        "guide": "admin/AGENTS.md", "about": "StickerDock's admin panel",
        "own": ["admin", FLOW + "admin.yml"],
        "borrowed": ["contracts/admin-actions.json", "backend/supabase/functions/intake/lib.ts", "docs/CONTENT_POLICY.md"],
        "env": [], "extra": {FLOW + "pages.yml": "pages-admin.yml"}},
    "database": {
        "guide": "backend/supabase/AGENTS.md", "about": "StickerDock's database",
        "own": ["backend/supabase/migrations", "backend/supabase/demo", "backend/supabase/migrate.py", "backend/supabase/test",
                FLOW + "schema.yml", "contracts/account.json", "contracts/admin-actions.json", *CATALOGUE, "tools/gmail-sender",
                "tools/discover_smoke.py", "docs/GMAIL_SENDER.md", "docs/COMMUNITY_MODERATION.md", "docs/CONTENT_POLICY.md"],
        "borrowed": [],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "SUPABASE_DB_HOST", "SUPABASE_DB_PORT", "SUPABASE_DB_USER",
                "SUPABASE_DB_PASSWORD", "SUPABASE_DB_NAME"]},
    "backend": {
        "guide": "backend/supabase/functions/AGENTS.md", "about": "StickerDock's backend functions",
        "own": ["backend/supabase/functions", "backend/supabase/config.toml", FLOW + "functions.yml", "contracts/intake.json"],
        "borrowed": [],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "INTAKE_TOKEN", "SUPABASE_ACCESS_TOKEN"]},
    "factory": {
        "guide": "backend/worker/AGENTS.md", "about": "StickerDock's sticker factory",
        "own": ["backend/worker", FLOW + "worker.yml", "tools/gpt-editor", "tools/feed_from_local.py", "docs/GPT_EDITOR.md",
                "docs/MODELS_AND_SOURCING.md", "docs/CONTENT_STRATEGY.md", "docs/AI_SERVICES_SETUP.md",
                "docs/ORACLE_VM.md", *(f"docs/research/{name}.md" for name in (
                    "sourcing-and-selection", "cheap-vision-models", "free-ai-providers", "image-metadata-movies-and-songs",
                    "masked-gaali-and-implied-humour", "pack-curation-india", "sticker-quality-bottleneck", "watermark-handling"))],
        "borrowed": CATALOGUE + ["contracts/intake.json", "backend/supabase/migrations", "docs/CONTENT_POLICY.md"],
        "env": ["SUPABASE_URL", "SUPABASE_SECRET_KEY", "GROQ_API_KEYS", "GROQ_VISION_MODEL", "GROQ_TEXT_MODEL", "GROQ_SAFETY_MODEL",
                "CLOUDFLARE_ACCOUNT_ID", "CLOUDFLARE_API_TOKEN"]},
}


# Changes made only in the new repository, as (file, text here, text there). Nothing is published from a new repository until its
# variable LIVE is "on": until then the old one is the live one, and two of them would overwrite each other. Mac time is also ten
# times as dear in a private repository.
WAIT = "    # Waits until this repository has taken over: Settings -> Actions -> Variables -> LIVE = on.\n    if: vars.LIVE == 'on'\n"
EDITS: dict[str, list[tuple[str, str, str]]] = {
    "app": [
        (FLOW + "release.yml", "  android:\n    runs-on", "  android:\n" + WAIT + "    runs-on"),
        (FLOW + "release.yml", "  ios:\n    runs-on", "  ios:\n" + WAIT + "    runs-on"),
        (FLOW + "release.yml", "https://${{ github.repository_owner }}.github.io/${{ github.event.repository.name }}/",
         "https://${{ github.repository_owner }}.github.io/stickerlyv2/"),
        (FLOW + "release.yml", " · admin at [${SITE}admin/](${SITE}admin/)", ""),
        (FLOW + "ios.yml", "  build:\n    runs-on", "  build:\n" + WAIT.replace("if: ", "if: github.event_name == 'workflow_dispatch' || ") + "    runs-on"),
        ("tools/ci-signing.ps1", "/stickerlyv2\"", "/stickerdock-app\""),
    ],
}
# A plain file server for the website's preview, on this computer only. Node, because Windows' own `python` is often a placeholder.
SERVE = ("const h=require('http'),f=require('fs'),t={html:'text/html',css:'text/css',js:'text/javascript',svg:'image/svg+xml',png:'image/png',"
         "webmanifest:'application/manifest+json'};h.createServer((q,r)=>{let p=new URL(q.url,'http://x').pathname;if(p.endsWith('/'))p+='index.html';"
         "f.readFile('site'+p,(e,b)=>{r.writeHead(e?404:200,{'content-type':t[p.split('.').pop()]||'application/octet-stream'});r.end(e?'':b)})})"
         ".listen(8080,'127.0.0.1')")
# What "run it" means where there is something to look at.
LAUNCH = {"admin": ("npm", ["--prefix", "admin", "run", "dev", "--", "--port", "5179", "--strictPort"], 5179),
          "site": ("node", ["-e", SERVE], 8080)}
# How each side proves it keeps its contract.
PROOF = {"app": "`ContractTest.kt`", "site": "`site/smoke.py`", "admin": "`contract.test.ts`", "factory": "`test_contract.py`",
         "database": "`public-access.test.mjs`", "backend": "`intake-contract.test.mjs`"}
REFERENCE = re.compile(r"(?<![\w/.*])(?:docs|tools|contracts|backend|admin|site|app)/[\w./-]+\.(?:md|py|ps1|sh|tsx?|sql|yml|json|kt|mjs)\b")


def git(*args: str, cwd: Path = ROOT) -> str:
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True, encoding="utf-8").stdout


def files(paths: list[str]) -> list[str]:
    """Every tracked or trackable file under the paths; a path with none is a mistake in the table above."""
    found: list[str] = []
    for path in paths:
        here = [f for f in git("ls-files", "-co", "--exclude-standard", "-z", "--", path).split("\0") if f and (ROOT / f).is_file()]
        if not here:
            raise SystemExit(f"nothing to copy at {path}")
        found += here
    return sorted(set(found))


def copy(names: list[str], target: Path) -> None:
    for name in names:
        out = target / name
        out.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / name, out)


def write(file: Path, text: str) -> None:
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(text, encoding="utf-8", newline="\n")


def guide(name: str, service: dict) -> str:
    text = (ROOT / service["guide"]).read_text(encoding="utf-8").rstrip()
    copies = [p for p in service["borrowed"] if not p.startswith("contracts/")]
    text += ("\n\n## Your border\nEverything outside this repository is reached only through `contracts/`. If a task needs a change out there, write down "
             "what the contract\nshould say and stop: don't rebuild it here, and don't guess how it works inside.")
    if skill_of(name):
        text += f" What lies behind the contract, in short, is in the skill\n`{skill_of(name)[0]}`. Load it only when a task needs it."
    if copies:
        text += "\n\nCopies, never edited here: " + ", ".join(f"`{p}`" for p in copies) + "."
    rules = (ROOT / "contracts/RULES.md").read_text(encoding="utf-8").replace("\n## ", "\n### ").replace("# Rules every", "## Rules every", 1)
    return f"{text}\n\n{rules.rstrip()}\n"


def skill_of(name: str) -> tuple[str, str] | None:
    """A service's short note on what is behind its contract, read on demand: (name, text)."""
    file = ROOT / HERE / "skills" / f"{name}.md"
    if not file.is_file():
        return None
    text = file.read_text(encoding="utf-8")
    return text.split("name: ", 1)[1].split("\n", 1)[0].strip(), text


def contracts_readme(name: str, target: Path) -> str:
    """The contracts this service has, and nothing about the others."""
    text = (ROOT / "contracts/README.md").read_text(encoding="utf-8")
    rows = [line for line in text.splitlines() if line.startswith("| `") and (target / "contracts" / line.split("`")[1]).is_file()]
    owner = name in ("database", "backend")
    own = ("**This service owns them** (`RULES.md` is shared by all). Change one together with its test, and only by adding: older app versions still "
           "use what is there." if owner else
           "**These are copies.** To change something, ask the service that owns it first. Adding a field is safe; removing or renaming one is not.")
    return ("# Contracts\n\nWhat this service promises or may use. Nothing else is known here about the world outside.\n\n"
            "| File | Between | Says |\n|---|---|---|\n" + "\n".join(rows) + f"\n\n{own}\n{PROOF[name]} fails when this service and its contract disagree.\n")


def fill_env(names: list[str], target: Path) -> str:
    """Copies this service's own settings, and no others, from the .env here into the new git-ignored one. Prints names only."""
    here = {line.split("=", 1)[0]: line for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines() if "=" in line and not line.startswith("#")}
    write(target / ".env", "\n".join(here.get(n, f"{n}=") for n in names) + "\n")
    return ", ".join(n for n in names if here.get(n, "").split("=", 1)[-1].strip() == "") or "none"


def ignore(target: Path) -> str:
    """.gitignore without the lines, and their comments, about folders this service does not have."""
    out: list[str] = []
    for line in (ROOT / ".gitignore").read_text(encoding="utf-8").splitlines():
        parts = line.lstrip("!").split("/")
        elsewhere = parts[0] in ("app", "admin", "site", "backend", "docs", "tools") and (
            parts[0] == "docs" or not (target / parts[0]).is_dir() or (parts[0] in ("backend", "tools") and not (target / parts[0] / parts[1]).exists()))
        if not elsewhere:
            out.append(line)
            continue
        while out and out[-1].startswith("#"):
            out.pop()
    return re.sub(r"\n{3,}", "\n\n", "\n".join(out)).strip() + "\n"


def loose_ends(name: str, target: Path) -> list[str]:
    """Mentions of project files this repository does not have. Applied migrations are left alone: they can't be edited."""
    names = git("ls-files", cwd=target).splitlines()
    found = []
    for file in names:
        if file.startswith("backend/supabase/migrations/") or file in ("contracts/README.md", ".gitignore"):
            continue
        try:
            text = (target / file).read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        found += [f"{name}: {file} mentions {m}" for m in sorted(set(REFERENCE.findall(text)))
                  if not (target / m).exists() and not any(n.endswith("/" + m) for n in names)]
    return found


def env_example(names: list[str]) -> str:
    lines = [line for line in (ROOT / ".env.example").read_text(encoding="utf-8").splitlines() if line.split("=", 1)[0] in names]
    missing = set(names) - {line.split("=", 1)[0] for line in lines}
    if missing:
        raise SystemExit(f".env.example lacks {sorted(missing)}")
    return "# Copy to .env (git-ignored) and fill in. Only what this service needs.\n" + "\n".join(lines) + "\n"


def make(name: str, target: Path, env: bool = False) -> None:
    service = SERVICES[name]
    if target.exists():
        raise SystemExit(f"{target} exists already. Nothing was changed; choose another folder or remove it yourself.")
    names = files(service["own"] + service["borrowed"] + COMMON)
    copy([f for f in names if f != service["guide"]], target)
    for out, template in service.get("extra", {}).items():
        shutil.copyfile(ROOT / HERE / template, target / out)
    for file, old, new in EDITS.get(name, []):
        text = (target / file).read_text(encoding="utf-8")
        if text.count(old) != 1:
            raise SystemExit(f"{file}: expected this once: {old!r}")
        write(target / file, text.replace(old, new))
    write(target / ".gitignore", ignore(target))
    write(target / "contracts/README.md", contracts_readme(name, target))
    write(target / "AGENTS.md", guide(name, service))
    write(target / "CLAUDE.md", "@AGENTS.md\n")
    shutil.copyfile(ROOT / HERE / "structure" / f"{name}.md", target / "STRUCTURE.md")
    if skill := skill_of(name):
        write(target / ".claude/skills" / skill[0] / "SKILL.md", skill[1])
    if name in LAUNCH:
        program, arguments, port = LAUNCH[name]
        write(target / ".claude/launch.json", json.dumps({"version": "0.0.1", "configurations": [
            {"name": name, "runtimeExecutable": program, "runtimeArgs": arguments, "port": port}]}, indent=2) + "\n")
    write(target / "README.md", f"# {service['about']}\n\n- [STRUCTURE.md](STRUCTURE.md): what it does, where everything is, how to set it up and release it.\n"
          "- [AGENTS.md](AGENTS.md): the rules for working on it, for people and for assistants.\n"
          "- [contracts/](contracts/README.md): what it promises, or may use, outside this repository.\n")
    if service["env"]:
        write(target / ".env.example", env_example(service["env"]))
        if env:
            print(f"{name}: .env made; still empty: {fill_env(service['env'], target)}")
    if name == "app":  # phones refuse a lower version number, and a new repository counts its commits from 1
        base = int((ROOT / "app/version-base.txt").read_text()) + int(git("rev-list", "--count", "HEAD"))
        write(target / "app/version-base.txt", f"{base}\n")
    git("init", "-q", "-b", "main", cwd=target)
    git("add", "-A", cwd=target)
    # Windows keeps no "may be run" mark, and app.yml starts ./gradlew directly.
    runnable = [line.split("\t", 1)[1] for line in git("ls-files", "-s").splitlines() if line.startswith("100755")]
    for file in runnable:
        if (target / file).is_file():
            git("update-index", "--chmod=+x", file, cwd=target)
    for key in ("user.name", "user.email"):
        git("config", key, git("config", key).strip(), cwd=target)
    git("commit", "-q", "-m", f"{service['about']}: its own repository\n\nSplit from stickerlyv2 at {git('rev-parse', '--short', 'HEAD').strip()}; the history stays there.", cwd=target)
    count = len(git("ls-files", cwd=target).split())
    print(f"{name}: {target} ({count} files)")
    print("\n".join(loose_ends(name, target)))


def refresh(name: str, target: Path) -> None:
    service = SERVICES[name]
    if not (target / ".git").exists():
        print(f"{name}: not there, skipped")
        return
    copy(files(service["borrowed"] + ["contracts/RULES.md"]), target)
    write(target / "contracts/README.md", contracts_readme(name, target))
    print(f"{name}: {git('status', '--short', cwd=target).strip() or 'already the same'}")


def main() -> int:
    parser = argparse.ArgumentParser(description="One Git repository per service.")
    parser.add_argument("folder", type=Path)
    parser.add_argument("--only", choices=SERVICES)
    parser.add_argument("--shared", action="store_true", help="only copy contracts and borrowed files into repositories made before")
    parser.add_argument("--env", action="store_true", help="also fill each new repository's git-ignored .env with its own settings from the one here")
    args = parser.parse_args()
    folder = args.folder.resolve()
    if folder == ROOT or ROOT in folder.parents:
        raise SystemExit("Choose a folder outside this repository.")
    for name in [args.only] if args.only else SERVICES:
        target = folder / f"stickerdock-{name}"
        refresh(name, target) if args.shared else make(name, target, args.env)
    return 0


if __name__ == "__main__":
    sys.exit(main())
