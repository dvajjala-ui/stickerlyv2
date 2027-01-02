"""Builds one Git repository per service from this one, and the main one that stands above them (docs/SERVICE_SPLIT_PLAN.md).

    python tools/split/split.py <folder>              make every repository in <folder>; the main one is <folder> itself
    python tools/split/split.py <folder> --only app   make one
    python tools/split/split.py <folder> --env        also give each its own .env, with only its settings
    python tools/split/split.py <folder> --update     bring repositories made before to today's state; look at them, then commit there
    ... --update --only app --replace FILE            take the version from here for a file that was changed there

Nothing is uploaded, no GitHub repository is made. A repository that exists is never replaced. An update asks its GitHub copy for new commits and
leaves it alone if it is behind, has open changes, or holds work the update would undo: each repository keeps a record of what this tool wrote in
it, and a file that no longer matches was changed there. Only files Git tracks, or would track, are copied, so .env and other ignored files stay
out. Each repository starts with one commit: the history stays here.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from functools import cache
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HERE = "tools/split/"
COMMON = [".gitignore", ".gitattributes", "contracts/README.md", "contracts/RULES.md"]
CATALOGUE = ["contracts/catalogue.json", "contracts/catalogue.sample.json"]
FLOW = ".github/workflows/"
GITHUB = "https://github.com/dvajjala-ui/"
# In every repository this tool writes: file -> Git's id of what the tool put there. Committed with the files.
RECORD = ".split-record.json"
# In the message of the one commit the tool makes itself.
SPLIT_FROM = "Split from stickerlyv2 at"

# own: what the service's repository holds. borrowed: files another service owns, copied to build or test against.
# env: the settings its own .env.example names. extra: file in the new repository -> template here.
SERVICES: dict[str, dict] = {
    "app": {
        "guide": "app/AGENTS.md", "about": "StickerDock for Android and iPhone",
        "own": ["app", FLOW + "app.yml", FLOW + "ios.yml", FLOW + "release.yml", "docs/IOS.md", "docs/PLAY_STORE_LAUNCH.md",
                "docs/DESIGN_RULES.md", "docs/TEST_MATRIX.md", "docs/status/app.md", *(f"docs/research/{name}.md" for name in (
                    "ux-review-2026-12-09", "ux-study-2026-12-24", "stickerly-live-tour", "competitor-teardown", "usage-insights-and-wrapped",
                    "stickerly-library-import", "stickerly-reference-pull")), "docs/research/app-breakdowns", "docs/research/logo", "docs/research/reply-art",
                "tools/ci-signing.ps1", "tools/dev-env.ps1", "tools/dev-env.sh", "tools/dev_discover.py", "tools/device-facts.sh",
                "tools/droid.py", "tools/keyboard-check.sh", "tools/release.ps1", "tools/setup-dual.ps1"],
        "borrowed": CATALOGUE + ["contracts/account.json"],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY"]},
    "site": {
        "guide": "site/AGENTS.md", "about": "StickerDock's website",
        "own": ["site", FLOW + "site.yml", "docs/status/site.md"], "borrowed": CATALOGUE, "env": [], "extra": {FLOW + "pages.yml": "pages-site.yml"}},
    "admin": {
        "guide": "admin/AGENTS.md", "about": "StickerDock's admin panel",
        "own": ["admin", FLOW + "admin.yml", "docs/status/admin.md"],
        "borrowed": ["contracts/admin-actions.json", "backend/supabase/functions/intake/lib.ts", "docs/CONTENT_POLICY.md"],
        "env": [], "extra": {FLOW + "pages.yml": "pages-admin.yml"}},
    "database": {
        "guide": "backend/supabase/AGENTS.md", "about": "StickerDock's database",
        "own": ["backend/supabase/migrations", "backend/supabase/demo", "backend/supabase/migrate.py", "backend/supabase/test",
                FLOW + "schema.yml", "contracts/account.json", "contracts/admin-actions.json", *CATALOGUE, "tools/gmail-sender", "tools/db-backup",
                "tools/discover_smoke.py", "docs/GMAIL_SENDER.md", "docs/COMMUNITY_MODERATION.md", "docs/CONTENT_POLICY.md",
                "docs/LIVE_DATA.md", "docs/status/database.md", "docs/research/anonymous-accounts.md"],
        "borrowed": [],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "SUPABASE_DB_HOST", "SUPABASE_DB_PORT", "SUPABASE_DB_USER",
                "SUPABASE_DB_PASSWORD", "SUPABASE_DB_NAME"]},
    "backend": {
        "guide": "backend/supabase/functions/AGENTS.md", "about": "StickerDock's backend functions",
        "own": ["backend/supabase/functions", "backend/supabase/config.toml", FLOW + "functions.yml", "contracts/intake.json",
                "docs/status/backend.md"],
        "borrowed": [],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "INTAKE_TOKEN", "SUPABASE_ACCESS_TOKEN"]},
    "factory": {
        "guide": "backend/worker/AGENTS.md", "about": "StickerDock's sticker factory",
        "own": ["backend/worker", FLOW + "worker.yml", "tools/gpt-editor", "tools/feed_from_local.py", "docs/GPT_EDITOR.md",
                "docs/MODELS_AND_SOURCING.md", "docs/CONTENT_STRATEGY.md", "docs/AI_SERVICES_SETUP.md", "docs/STICKER_RULES.md",
                "docs/REACTION_PACK_PILOT.md", "docs/FRESH_START_PLAN.md", "docs/status/factory.md", *(f"docs/research/{name}.md" for name in (
                    "sourcing-and-selection", "cheap-vision-models", "free-ai-providers", "image-metadata-movies-and-songs",
                    "masked-gaali-and-implied-humour", "pack-curation-india", "sticker-quality-bottleneck", "trending-ai-stickers-poc",
                    "watermark-handling"))],
        "borrowed": CATALOGUE + ["contracts/intake.json", "backend/supabase/migrations", "docs/CONTENT_POLICY.md"],
        "env": ["SUPABASE_URL", "SUPABASE_SECRET_KEY", "GROQ_API_KEYS", "GROQ_VISION_MODEL", "GROQ_TEXT_MODEL", "GROQ_SAFETY_MODEL",
                "CLOUDFLARE_ACCOUNT_ID", "CLOUDFLARE_API_TOKEN"]},
}
# The main repository: documents that belong to no service alone. The rest of it is in main/ beside this file.
MAIN = {"own": [*(f"docs/{name}.md" for name in (
            "ARCHITECTURE", "GROWTH_AND_MONETIZATION", "INDEX", "KEYS", "OPERATIONS_AND_RELIABILITY", "PRODUCT", "SERVICE_SPLIT_PLAN", "STATUS", "TODO",
            "WORKLOG", "WORK_QUEUE")), *(f"docs/research/{name}.md" for name in (
            "audience-genz-genalpha-india",))],
        "borrowed": ["docs/CONTENT_POLICY.md"]}
# The collector's documents belong to its own repository, handNavigation, which this tool does not build (it was split long ago). They are named so a
# link to them points there, not at stickerlyv2.
COLLECTOR = ["docs/HANDNAVIGATE_PLAN.md", "docs/ORACLE_VM.md", "docs/status/collector.md", "docs/research/home-server-old-laptop.md", "tools/earn-sticker-topics.sh"]
COLLECTOR_DOCS_BRANCH = "stickerdock-docs"
# What stays in this repository only: it goes when this repository goes.
STAYS = ["tools/split", "tools/go-live.ps1", FLOW + "pages.yml", "AGENTS.md", "README.md", ".env.example"]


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
REFERENCE = re.compile(r"(?<![\w/.*-])(?:docs|tools|contracts|backend|admin|site|app)/[\w./-]+\.(?:md|py|ps1|sh|tsx?|sql|yml|json|kt|mjs)\b")
LINK = re.compile(r"\]\((?!https?:|mailto:|#)([^)\s#]+)(#[^)\s]*)?\)")


def git(*args: str, cwd: Path = ROOT) -> str:
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True, encoding="utf-8").stdout


@cache
def everything() -> tuple[str, ...]:
    """Every file here that Git tracks, or would track."""
    return tuple(f for f in git("ls-files", "-co", "--exclude-standard", "-z").split("\0") if f and (ROOT / f).is_file())


def files(paths: list[str]) -> list[str]:
    """Every file under the paths; a path with none is a mistake in the tables above."""
    found: list[str] = []
    for path in paths:
        here = [f for f in everything() if f == path or f.startswith(f"{path}/")]
        if not here:
            raise SystemExit(f"nothing to copy at {path}")
        found += here
    return sorted(set(found))


def homes() -> dict[str, str]:
    """The repository that owns each file of this one."""
    where = {f: f"stickerdock-{name}" for name, service in {**SERVICES, "main": MAIN}.items()
             for f in files(service["own"] + (["contracts/README.md", "contracts/RULES.md"] if name == "database" else []))}
    return where | dict.fromkeys(files(COLLECTOR), "handNavigation")


def nobodys(where: dict[str, str]) -> list[str]:
    """Files that no repository would get, as their folders. Each needs a line in the tables above, or has to go."""
    known = {*where, *files(STAYS), *files(COMMON), *(service["guide"] for service in SERVICES.values())}
    return sorted({f.rsplit("/", 1)[0] + "/" if "/" in f else f for f in everything() if f not in known})


def listing(folder: Path) -> list[str]:
    return sorted(p.relative_to(folder).as_posix() for p in folder.rglob("*") if p.is_file())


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
    text += ("\n\n## Working in this repository\nUse this service's guide, tests and local copies of `contracts/`. Keep changes in this repository. "
             "If the task needs another service to change, record the contract and the change its owner needs to make. "
             f"Use the [all-services workspace]({GITHUB}stickerdock-main) for work that spans repositories.")
    if skill_of(name):
        text += f" What lies behind the contract, in short, is in the skill\n`{skill_of(name)[0]}`. Load it only when a task needs it."
    if copies:
        text += "\n\nCopies, never edited here: " + ", ".join(f"`{p}`" for p in copies) + "."
    if name in ("app", "admin", "database", "factory"):
        text += f"\n\nA comment like `TODO 14` names a request of the owner by its number:\n{GITHUB}stickerdock-main/blob/main/docs/TODO.md"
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


def relink(name: str, target: Path, where: dict[str, str]) -> list[str]:
    """Turns links to documents another repository holds into web links. Returns the links that lead nowhere."""
    lost: list[str] = []
    for file in (target / f for f in listing(target) if f.endswith(".md")):
        text = file.read_text(encoding="utf-8")
        here = file.relative_to(target).parent.as_posix()

        def web(link: re.Match) -> str:
            path = os.path.normpath(f"{here}/{link[1]}").replace("\\", "/")
            if (target / path).exists():
                return link[0]
            if (ROOT / path).exists():
                owner = where.get(path, "stickerlyv2")
                branch = COLLECTOR_DOCS_BRANCH if owner == "handNavigation" else "main"
                return f"]({GITHUB}{owner}/blob/{branch}/{path}{link[2] or ''})"
            lost.append(f"{name}: {file.relative_to(target).as_posix()} links to {link[1]}")
            return link[0]
        if (new := LINK.sub(web, text)) != text:
            write(file, new)
    return lost


def say_whose(target: Path, where: dict[str, str], folder: str) -> None:
    """A document that names a file of another repository says which one: `stickerdock-factory/backend/worker/...`."""
    names = listing(target)

    def whole(mention: re.Match) -> str:
        path = mention[0]
        if any(n == path or n.endswith("/" + path) for n in names):
            return path
        there = [path] if path in where else [f for f in where if f.endswith("/" + path)]
        return f"{where[there[0]]}/{there[0]}" if len(there) == 1 else path
    for file in (target / n for n in names if n.endswith(".md") and n.startswith(folder)):
        text = file.read_text(encoding="utf-8")
        if (new := REFERENCE.sub(whole, text)) != text:
            write(file, new)


def loose_ends(name: str, target: Path) -> list[str]:
    """Mentions of project files this repository does not have. Applied migrations are left alone: they can't be edited."""
    names = git("ls-files", cwd=target).splitlines()
    found = []
    for file in names:
        if file.startswith("backend/supabase/migrations/") or file in ("contracts/README.md", ".gitignore", RECORD) or (name == "main" and file.startswith("tools/")):
            continue
        try:
            text = (target / file).read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        found += [f"{name}: {file} mentions {m}" for m in sorted(set(REFERENCE.findall(text)))
                  if "..." not in m and not m.startswith("tools/split/") and not (target / m).exists() and not any(n.endswith("/" + m) for n in names)]
    return found


def env_example(names: list[str]) -> str:
    lines = [line for line in (ROOT / ".env.example").read_text(encoding="utf-8").splitlines() if line.split("=", 1)[0] in names]
    missing = set(names) - {line.split("=", 1)[0] for line in lines}
    if missing:
        raise SystemExit(f".env.example lacks {sorted(missing)}")
    return "# Copy to .env (git-ignored) and fill in. Only what this service needs.\n" + "\n".join(lines) + "\n"


def service_files(name: str, target: Path) -> None:
    service = SERVICES[name]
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
    shutil.copyfile(ROOT / HERE / "structure" / f"{name}.md", target / "STRUCTURE.md")
    write(target / "docs/NEXT.md", (ROOT / HERE / "next" / f"{name}.md").read_text(encoding="utf-8"))
    if skill := skill_of(name):
        write(target / ".claude/skills" / skill[0] / "SKILL.md", skill[1])
    if name in LAUNCH:
        launch(target, {name: LAUNCH[name]})
    write(target / "README.md", f"# {service['about']}\n\nOpen this repository for work on this service. Its guide, tests and contracts live here.\n\n"
          "- [STRUCTURE.md](STRUCTURE.md) covers setup, tests and releases.\n"
          f"- [docs/status/{name}.md](docs/status/{name}.md): what works, what is open.\n"
          "- [Next work](docs/NEXT.md) lists this service's pending tasks.\n"
          "- [AGENTS.md](AGENTS.md): the rules for working on it, for people and for assistants.\n"
          "- [contracts/](contracts/README.md) describes what this service sends and receives.\n\n"
          f"For the full architecture and changes across repositories, open [stickerdock-main]({GITHUB}stickerdock-main).\n")
    if service["env"]:
        write(target / ".env.example", env_example(service["env"]))
    if name == "app":  # phones refuse a lower version number, and a new repository counts its commits from 1
        base = int((ROOT / "app/version-base.txt").read_text()) + int(git("rev-list", "--count", "HEAD"))
        write(target / "app/version-base.txt", f"{base}\n")


def main_files(target: Path) -> None:
    copy(files(MAIN["own"] + MAIN["borrowed"] + [".gitattributes"]), target)
    pages = ROOT / HERE / "main"
    for name in listing(pages):
        text = (pages / name).read_text(encoding="utf-8")
        write(target / (".gitignore" if name == "gitignore" else name), text)
    shared = (ROOT / "AGENTS.md").read_text(encoding="utf-8")  # the owner's decisions and the fixed rules are the same everywhere
    write(target / "AGENTS.md", (pages / "AGENTS.md").read_text(encoding="utf-8") + shared[shared.index("## Owner decisions"):])
    launch(target, {name: (program, [a.replace("'site'+p", "'stickerdock-site/site'+p") if a != name else f"stickerdock-{name}/{name}" for a in arguments], port)
                    for name, (program, arguments, port) in LAUNCH.items()})


def launch(target: Path, programs: dict[str, tuple[str, list[str], int]]) -> None:
    write(target / ".claude/launch.json", json.dumps({"version": "0.0.1", "configurations": [
        {"name": name, "runtimeExecutable": program, "runtimeArgs": arguments, "port": port} for name, (program, arguments, port) in programs.items()]},
        indent=2) + "\n")


def build(name: str, target: Path, where: dict[str, str]) -> list[str]:
    """Writes every file of one repository into an empty folder. Returns its links that lead nowhere."""
    main_files(target) if name == "main" else service_files(name, target)
    write(target / "CLAUDE.md", "@AGENTS.md\n")
    lost = relink(name, target, where)
    say_whose(target, where, "" if name == "main" else "docs/")
    return lost


def stage(target: Path, names: list[str]) -> None:
    subprocess.run(["git", "add", "-A", "-f", "--pathspec-from-file=-", "--pathspec-file-nul"], cwd=target, check=True, capture_output=True,
                   input="\0".join(names).encode())
    # Windows keeps no "may be run" mark, and app.yml starts ./gradlew directly.
    for line in git("ls-files", "-s").splitlines():
        if line.startswith("100755") and (target / line.split("\t", 1)[1]).is_file():
            git("update-index", "--chmod=+x", line.split("\t", 1)[1], cwd=target)


def ids(folder: Path, store: Path) -> dict[str, str]:
    """The id Git would give each file in a folder. `store` is a scratch Git directory beside it."""
    for args in (["init", "-q"], ["--work-tree", str(folder), "add", "-A", "-f"]):
        git("--git-dir", str(store), *args, cwd=folder)
    listed = git("--git-dir", str(store), "ls-files", "-s", "-z", cwd=folder)
    return {name: meta.split()[1] for meta, name in (entry.split("\t", 1) for entry in listed.split("\0") if entry)}


def committed(target: Path, commit: str) -> dict[str, str]:
    listed = git("ls-tree", "-r", "-z", commit, cwd=target)
    return {name: meta.split()[2] for meta, name in (entry.split("\t", 1) for entry in listed.split("\0") if entry)}


def record(target: Path, wrote: dict[str, str]) -> None:
    write(target / RECORD, json.dumps(wrote, indent=0, sort_keys=True) + "\n")


def written(target: Path, head: dict[str, str]) -> tuple[dict[str, str], str]:
    """What the tool last wrote there, and the commit that holds it. A repository made before there was a record has its first commit."""
    if RECORD in head:
        return json.loads(git("show", f"HEAD:{RECORD}", cwd=target)), git("log", "-1", "--format=%H", "--", RECORD, cwd=target).strip()
    first = git("log", "--max-parents=0", f"--grep={SPLIT_FROM}", "--format=%H", cwd=target).split()
    return (committed(target, first[0]), first[0]) if first else ({}, "")


def behind(target: Path) -> str:
    """Why this copy is not the newest one, or nothing. Asks the repository's remote, and sends nothing to it."""
    if git("remote", cwd=target).strip():
        quiet = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "GCM_INTERACTIVE": "never"}
        try:
            subprocess.run(["git", "fetch", "-q", "--all"], cwd=target, check=True, capture_output=True, env=quiet, timeout=120)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            return "could not ask its GitHub copy for new commits. Try again when it answers."
    for branch in ("@{u}", "refs/remotes/origin/main", "refs/heads/main"):
        try:
            newer = git("rev-list", "--count", f"HEAD..{branch}", cwd=target).strip()
        except subprocess.CalledProcessError:  # there is no such branch
            continue
        if newer != "0":
            return f"is behind {branch.replace('@{u}', 'its GitHub copy')} by {newer} commits. Switch to main and pull there first."
    return ""


def few(lines: list[str]) -> list[str]:
    return [f"  {line}" for line in lines[:20]] + ([f"  and {len(lines) - 20} more"] if len(lines) > 20 else [])


def refusal(name: str, target: Path, files: list[str], since: str) -> list[str]:
    """Says which files were changed in the other repository, by which commits, and what to do."""
    log = git("-c", "core.quotepath=off", "log", "--no-renames", "--name-only", "--date=short", "--format=%x01%H%x02%h %ad %s%x02%b%x02", cwd=target)
    commits = []
    for entry in log.split("\x01")[1:]:
        full, line, body, names = entry.split("\x02")
        if SPLIT_FROM not in body and set(files) & set(names.split("\n")):
            commits.append(line)
        if full == since:
            break
    return [f"{name}: NOTHING was changed. {len(files)} files there are not as this tool left them, and an update would undo that work:", *few(files),
            *(["Commits there that changed them:", *few(commits)] if commits else []),
            f"What to do: bring that work into stickerlyv2 first and run --update again, or leave this repository out and work in it. "
            f"For a file you have compared and want from here: --update --only {name} --replace FILE"]


def make(name: str, target: Path, where: dict[str, str], env: bool) -> list[str]:
    if (target / ".git").exists() or (name != "main" and target.exists()):
        raise SystemExit(f"{target} exists already. Nothing was changed there; use --update, or choose another folder.")
    with tempfile.TemporaryDirectory() as box:
        lost = build(name, fresh := Path(box) / name, where)
        record(fresh, ids(fresh, Path(box) / "ids"))
        names = listing(fresh)
        if taken := [f for f in names if (target / f).exists()]:
            raise SystemExit(f"{target} already holds {', '.join(taken)}. Nothing was changed there.")
        shutil.copytree(fresh, target, dirs_exist_ok=True)
    said = []
    if env and name != "main" and SERVICES[name]["env"]:
        said.append(f"{name}: .env made; still empty: {fill_env(SERVICES[name]['env'], target)}")
    git("init", "-q", "-b", "main", cwd=target)
    stage(target, names)
    for key in ("user.name", "user.email"):
        git("config", key, git("config", key).strip(), cwd=target)
    about = "StickerDock, all services at once" if name == "main" else SERVICES[name]["about"]
    git("commit", "-q", "-m", f"{about}: its own repository\n\n{SPLIT_FROM} {git('rev-parse', '--short', 'HEAD').strip()}; the history stays there.", cwd=target)
    return [*said, f"{name}: {target} ({len(names)} files)", *lost, *loose_ends(name, target)]


def update(name: str, target: Path, where: dict[str, str], replace: tuple[str, ...] = ()) -> list[str]:
    """Brings a repository made before to today's state. The changes wait there, staged, for a look and a commit."""
    if not (target / ".git").exists():
        return [f"{name}: not there, skipped"]
    if git("status", "--porcelain", "--untracked-files=all", cwd=target).strip():
        return [f"{name}: has open changes, left as it is"]
    if why := behind(target):
        return [f"{name}: {why} Nothing was changed."]
    head = committed(target, "HEAD")
    base, since = written(target, head)
    with tempfile.TemporaryDirectory() as box:
        lost = build(name, fresh := Path(box) / name, where)
        ours = ids(fresh, Path(box) / "ids")
        theirs = dict(head)
        for file in ours:  # a file Git ignores there is in no commit, and is theirs all the same
            if file not in theirs and (target / file).is_file():
                theirs[file] = git("hash-object", f"--path={file}", file, cwd=target).strip()
        # Changed there: neither what the tool wrote nor what it would write now. A file only they have is not among these: it stays.
        changed = sorted(f for f in {*base, *ours} - {RECORD} if theirs.get(f) not in (base.get(f), ours.get(f)))
        if blocked := [f for f in changed if f not in replace]:
            return refusal(name, target, blocked, since)
        for file in ours:
            if not (target / file).is_file() or (target / file).read_bytes() != (fresh / file).read_bytes():
                (target / file).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(fresh / file, target / file)
    for file in sorted(set(head) - set(ours) - {RECORD}):
        if head[file] == base.get(file):  # the tool put it there, nobody touched it, and it is not here now
            (target / file).unlink()
        else:
            lost.append(f"{name}: {file} exists only there and was kept")
    record(target, ours)
    stage(target, sorted({*head, *ours, RECORD}))
    return [f"{name}: {git('diff', '--cached', '--shortstat', cwd=target).strip() or 'already the same'}", *lost, *loose_ends(name, target)]


def main() -> int:
    parser = argparse.ArgumentParser(description="One Git repository per service, and the main one.")
    parser.add_argument("folder", type=Path)
    parser.add_argument("--only", choices=[*SERVICES, "main"])
    parser.add_argument("--update", action="store_true", help="bring repositories made before to today's state, without committing there")
    parser.add_argument("--replace", action="append", default=[], metavar="FILE",
                        help="with --update and --only: take the version from here for this file, though it was changed there. Never deletes it")
    parser.add_argument("--env", action="store_true", help="also fill each new repository's git-ignored .env with its own settings from the one here")
    args = parser.parse_args()
    if args.replace and not (args.update and args.only):
        parser.error("--replace needs --update and --only, so that it names one repository")
    folder = args.folder.resolve()
    if folder == ROOT or ROOT in folder.parents:
        raise SystemExit("Choose a folder outside this repository.")
    where = homes()

    def one(name: str) -> list[str]:
        target = folder if name == "main" else folder / f"stickerdock-{name}"
        return update(name, target, where, tuple(args.replace)) if args.update else make(name, target, where, args.env)
    with ThreadPoolExecutor() as pool:
        for said in pool.map(one, [args.only] if args.only else [*SERVICES, "main"]):
            print("\n".join(said))
    print("\n".join(f"no repository gets {path}" for path in nobodys(where)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
