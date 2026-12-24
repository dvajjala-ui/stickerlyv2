"""Builds one Git repository per service from this one (docs/SERVICE_SPLIT_PLAN.md, step 6).

    python tools/split/split.py <folder>              make every repository in <folder>
    python tools/split/split.py <folder> --only app   make one
    python tools/split/split.py <folder> --shared     copy contracts/ and the borrowed files into repositories made before

It works on this computer only: nothing is uploaded, no GitHub repository is made. A folder that exists is never replaced.
Only files Git tracks, or would track, are copied, so .env and other ignored files stay out. Each repository starts with one commit: the
history stays here. Folders keep their names, so a change can be carried over as a patch.
"""
from __future__ import annotations

import argparse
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
    "platform": {
        "guide": "backend/supabase/AGENTS.md", "about": "StickerDock's database, sign-in and functions",
        "own": ["backend/supabase", FLOW + "schema.yml", "contracts", "tools/gmail-sender", "tools/discover_smoke.py", "docs/GMAIL_SENDER.md",
                "docs/COMMUNITY_MODERATION.md", "docs/CONTENT_POLICY.md"],
        "borrowed": [],
        "env": ["SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "SUPABASE_DB_HOST", "SUPABASE_DB_PORT", "SUPABASE_DB_USER",
                "SUPABASE_DB_PASSWORD", "SUPABASE_DB_NAME", "INTAKE_TOKEN", "SUPABASE_ACCESS_TOKEN"]},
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
    borrowed = service["borrowed"]
    if borrowed:
        text += ("\n\n## Borrowed files\nThe platform or the factory owns these. They are copies: change them there first, then copy them here.\n"
                 + "\n".join(f"- `{p}`" for p in ["contracts/", *(p for p in borrowed if not p.startswith("contracts/"))]))
    rules = (ROOT / "contracts/RULES.md").read_text(encoding="utf-8").replace("\n## ", "\n### ").replace("# Rules every", "## Rules every", 1)
    return (f"{text}\n\n{rules.rstrip()}\n\n## The other services\n"
            "They live in their own repositories: app, site, admin, platform, factory, and the collector. If a task needs one of them, say what "
            "has to change there and in which contract. Don't rebuild it here.\n")


def env_example(names: list[str]) -> str:
    lines = [line for line in (ROOT / ".env.example").read_text(encoding="utf-8").splitlines() if line.split("=", 1)[0] in names]
    missing = set(names) - {line.split("=", 1)[0] for line in lines}
    if missing:
        raise SystemExit(f".env.example lacks {sorted(missing)}")
    return "# Copy to .env (git-ignored) and fill in. Only what this service needs.\n" + "\n".join(lines) + "\n"


def make(name: str, target: Path) -> None:
    service = SERVICES[name]
    if target.exists():
        raise SystemExit(f"{target} exists already. Nothing was changed; choose another folder or remove it yourself.")
    names = files(service["own"] + service["borrowed"] + COMMON)
    copy([f for f in names if f != service["guide"]], target)
    for out, template in service.get("extra", {}).items():
        shutil.copyfile(ROOT / HERE / template, target / out)
    write(target / "AGENTS.md", guide(name, service))
    write(target / "README.md", f"# {service['about']}\n\nOne service of StickerDock. Start with [AGENTS.md](AGENTS.md): its job, what it may know of the "
          "others, and how to check it.\nWhat passes between the services is in [contracts/](contracts/README.md).\n")
    if service["env"]:
        write(target / ".env.example", env_example(service["env"]))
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


def refresh(name: str, target: Path) -> None:
    service = SERVICES[name]
    if not (target / ".git").exists():
        print(f"{name}: not there, skipped")
        return
    copy(files(service["borrowed"] + ["contracts/README.md", "contracts/RULES.md"]), target)
    print(f"{name}: {git('status', '--short', cwd=target).strip() or 'already the same'}")


def main() -> int:
    parser = argparse.ArgumentParser(description="One Git repository per service.")
    parser.add_argument("folder", type=Path)
    parser.add_argument("--only", choices=SERVICES)
    parser.add_argument("--shared", action="store_true", help="only copy contracts and borrowed files into repositories made before")
    args = parser.parse_args()
    folder = args.folder.resolve()
    if folder == ROOT or ROOT in folder.parents:
        raise SystemExit("Choose a folder outside this repository.")
    for name in [args.only] if args.only else SERVICES:
        (refresh if args.shared else make)(name, folder / f"stickerdock-{name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
