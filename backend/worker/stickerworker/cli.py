"""Command line: `python -m stickerworker run|intake|pending`."""
from __future__ import annotations

import argparse
import json
import os
import sys
from dataclasses import asdict
from pathlib import Path
from typing import Any
from uuid import UUID

from .ai import AI, Budget, FakeAI, make_groq
from .ai.cloudflare_image import FluxClient
from .ai.embeddings import EmbeddingsClient
from .ai.metadata import MetadataClient, cloudflare_client
from .ai.sticker_judge import StickerJudge
from .config import Env
from .pipeline import source_search
from .pipeline.context import Context
from .pipeline.intake import intake_folder
from .pipeline.report import write_local_report
from .pipeline.runner import STAGES, run_stages
from .settings import parse_settings
from .store import DryRunStore, LocalStore, Store, StoreError, SupabaseStore
from .store.drive_references import DriveReferences
from .textutil import clean_text
from .timeutil import ist_day_start, utcnow
from .titles import TitleChecker


def _utf8_stdout() -> None:
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure:
            reconfigure(encoding="utf-8", errors="replace")


def load_dotenv(path: Path | None = None, environ: dict[str, str] | None = None) -> int:
    """Fills unset variables from the repository's .env (KEY=VALUE lines); real environment variables win."""
    target = os.environ if environ is None else environ
    file = path or Path(__file__).resolve().parents[3] / ".env"
    if not file.is_file():
        return 0
    loaded = 0
    for line in file.read_text(encoding="utf-8-sig").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key, value = key.strip(), value.split(" #", 1)[0].strip().strip('"').strip("'")
        if key and value and key not in target:
            target[key] = value
            loaded += 1
    return loaded


def _print(data: Any) -> None:
    print(json.dumps(data, indent=2, ensure_ascii=False, default=str))


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="stickerworker", description="StickerDock v2 AI sticker factory worker")
    sub = parser.add_subparsers(dest="command", required=True)
    run = sub.add_parser("run", help="run pipeline stages")
    run.add_argument("--stage", choices=("all", *STAGES), default="all")
    run.add_argument("--limit", type=int, help="max sources per queue stage (default per stage)")
    run.add_argument("--dry-run", action="store_true", help="read only: record planned writes, use FakeAI")
    run.add_argument("--local", type=Path, metavar="DIR", help="offline run on a folder (SQLite + files in --out)")
    run.add_argument("--out", type=Path, help="output folder for --local and --dry-run (default backend/worker/out)")
    intake = sub.add_parser("intake", help="push a local folder into Supabase source_images")
    intake.add_argument("folder", type=Path)
    intake.add_argument("--site", default="upload", help="source site label, e.g. upload, pinterest, reddit")
    intake.add_argument("--collector", default="handnavigate")
    intake.add_argument("--topic", help="topic hint for every file (else sidecar topic_hint or file name)")
    intake.add_argument("--dry-run", action="store_true")
    creators = sub.add_parser("creator-intake", help="stage verified creator WebPs for the worker (service role)")
    creators.add_argument("--limit", type=int, default=10, metavar="1..50")
    owner = sub.add_parser("owner-intake", help="check and publish sticker packs uploaded in the admin (service role); "
                           "off until settings.owner_packs.enabled")
    owner.add_argument("--limit", type=int, default=10, metavar="1..100", help="most files this run")
    search = sub.add_parser("source-search", help="find public media candidates for editorial review")
    search.add_argument("topic")
    search.add_argument("--media", choices=("image", "video"), default="image")
    search.add_argument("--provider", choices=("all", "wikimedia", "openverse"), default="all")
    search.add_argument("--limit", type=int, default=8, help="results to request per provider (1–10)")
    stage = sub.add_parser("stage-commons", help="stage a selected Wikimedia Commons original in a local folder")
    stage.add_argument("title", help="exact Commons File: title from source-search")
    stage.add_argument("--out", type=Path, required=True, help="local inbox directory")
    stage.add_argument("--topic", default="", help="optional editorial topic hint")
    pending = sub.add_parser("pending", help="print queue counts (for CI gating)")
    pending.add_argument("--github-output", action="store_true", help="also write work=/media= to $GITHUB_OUTPUT")
    sub.add_parser("status", help="print a live pipeline snapshot (queue, published content, today's AI spend)")
    editor = sub.add_parser("editor", help="GPT editor tasks through the Codex CLI (the owner's VPS only)")
    editor.add_argument("task", choices=("trends", "review", "captions"))
    editor.add_argument("--limit", type=int, help="most stickers (review) or pictures (captions) this run")
    editor.add_argument("--dry-run", action="store_true", help="ask GPT and print the result, write nothing")
    meta = sub.add_parser("metadata", help="enrich pictures with search words via Gemini; needs GEMINI_API_KEY "
                          "and settings.metadata.enabled")
    meta.add_argument("--limit", type=int, help="most pictures this run (capped by settings.metadata.per_day)")
    meta.add_argument("--dry-run", action="store_true", help="ask the model and count, write nothing")
    film = sub.add_parser("film-backfill", help="show what published stickers would get from metadata already stored: "
                          "film, line, song, reaction, printed words (no AI calls)")
    film.add_argument("--dry-run", action="store_true", help="count only, write nothing (the default)")
    film.add_argument("--apply", action="store_true", help="write it; needs migration 20261224000005")
    film.add_argument("--limit", type=int, default=5000, help="most stickers this run")
    film.add_argument("--local", type=Path, metavar="DIR", help="an offline run's output folder instead of live")
    art = sub.add_parser("art-samples", help="draw AI sticker samples into a folder for the owner to judge; publishes "
                         "nothing; needs CLOUDFLARE_ACCOUNT_ID and CLOUDFLARE_API_TOKEN")
    art.add_argument("--count", type=int, default=5, metavar="1..20", help="how many pictures (about 110 neurons each)")
    art.add_argument("--out", type=Path, required=True, metavar="DIR", help="where the pictures and index.html go")
    art.add_argument("--kind", choices=("both", "trend", "restyle"), default="both")
    art.add_argument("--local", type=Path, metavar="DIR", help="an offline run's output folder instead of live")
    emb = sub.add_parser("embed", help="embed published captions via Gemini for near-duplicate search; "
                         "needs GEMINI_API_KEY and settings.embeddings.enabled")
    emb.add_argument("--limit", type=int, help="most captions this run (capped by settings.embeddings.per_day)")
    emb.add_argument("--dry-run", action="store_true", help="embed and count, write nothing")
    redo = sub.add_parser("remake", help="make live stickers again from their stored source: without words where the "
                          "picture needs none, without player controls or bars; the old one is hidden, never deleted")
    redo.add_argument("ids", nargs="*", metavar="STICKER_ID", help="these stickers (default: find them)")
    redo.add_argument("--limit", type=int, default=20, help="most stickers replaced in this run")
    redo.add_argument("--cutouts", action="store_true", help="look only at still cut-outs (needs rembg)")
    redo.add_argument("--dry-run", action="store_true", help="make them in the output folder only (the default)")
    redo.add_argument("--apply", action="store_true", help="publish the new ones and hide the old ones")
    redo.add_argument("--out", type=Path, help="where a dry run puts the new stickers (default backend/worker/out)")
    redo.add_argument("--local", type=Path, metavar="DIR", help="an offline run's output folder instead of live")
    safe = sub.add_parser("safety-check", help="published stickers whose stored reading now breaks a safety rule; "
                          "reports only, unless --hide names some of them")
    safe.add_argument("--hide", nargs="+", default=[], metavar="ID", help="hide these reported stickers (first 8 or "
                      "more characters of the id); an admin can restore them")
    safe.add_argument("--local", type=Path, metavar="DIR", help="an offline run's output folder instead of live")
    gaps = sub.add_parser("theme-gaps", help="read only: which reactions of each curated theme the published catalog "
                          "covers, which are missing, and which analysed sources could fill them")
    gaps.add_argument("--themes", type=Path, metavar="FILE",
                      help="a JSON list of pack themes to preview instead of settings.pack_themes (e.g. a pilot)")
    gaps.add_argument("--local", type=Path, metavar="DIR",
                      help="read an offline run's output folder (run --local ... --out DIR) instead of live")
    same = sub.add_parser("twins", help="read only: published stickers that show the same picture, cropped, resized or "
                          "captioned differently, in groups; downloads every sticker once")
    same.add_argument("--limit", type=int, default=5000, help="look at this many of the newest stickers")
    same.add_argument("--at-least", type=float, default=0.8, metavar="0.6..1",
                      help="share of the detail that must be the same (default 0.8)")
    same.add_argument("--local", type=Path, metavar="DIR", help="an offline run's output folder instead of live")
    return parser


def _supabase(env: Env) -> SupabaseStore | None:
    if not env.has_supabase:
        print("SUPABASE_URL and SUPABASE_SECRET_KEY are required (in .env or the environment), or use --local DIR.",
              file=sys.stderr)
        return None
    drive_mode = os.environ.get("REFERENCE_DRIVE_MODE", "off").strip().lower()
    if drive_mode not in {"off", "read", "write"}:
        raise StoreError("REFERENCE_DRIVE_MODE must be off, read or write")
    drive = DriveReferences(os.environ) if drive_mode != "off" else None
    return SupabaseStore(env.supabase_url, env.supabase_key, reference_drive=drive,
                         write_references_to_drive=drive_mode == "write")


def _ai(env: Env, store: Store, settings_rows: dict[str, Any], *, local: bool, dry_run: bool) -> AI | None:
    if dry_run:
        return FakeAI()  # a dry run never spends AI budget
    if env.has_groq:
        settings = parse_settings(settings_rows)
        budget = Budget({"vision": settings.budgets.vision_per_day, "text": settings.budgets.text_per_day},
                        store.ai_usage_since(ist_day_start(utcnow())))
        return make_groq(env, budget, store.log_ai_call)
    if local:
        return FakeAI(store.log_ai_call)
    print("notice: GROQ_API_KEYS not set; analyze is skipped and captions fall back to stored ideas.",
          file=sys.stderr)
    return None


def _judge(env: Env, store: Store, per_run: int, *, offline: bool) -> StickerJudge | None:
    """The sticker judge, when its key is set. Never offline or in a dry run: it is a real, metered service."""
    if offline or not env.has_judge:
        return None
    return StickerJudge(env.judge_key, base_url=env.judge_base_url, model=env.judge_model, per_run=per_run,
                        ledger=store.log_ai_call)


def _metadata(env: Env, store: Store, settings: Any, *, offline: bool) -> MetadataClient | None:
    """The primary picture-metadata client (Gemini), when its key is set and the stage is on. A metered service."""
    if offline or not env.has_gemini or not settings.metadata.enabled:
        return None
    return MetadataClient(env.gemini_key, base_url=env.gemini_base_url, model=env.gemini_model,
                          per_run=settings.metadata.per_day, ledger=store.log_ai_call)


def _metadata_fallback(env: Env, store: Store, settings: Any, *, offline: bool) -> MetadataClient | None:
    """Cloudflare Workers AI, the metadata fallback when Gemini is unavailable. Only when the stage is on."""
    if offline or not env.has_cloudflare or not settings.metadata.enabled:
        return None
    return cloudflare_client(env.cloudflare_account_id, env.cloudflare_api_token, model=env.cloudflare_vision_model,
                             per_run=settings.metadata.per_day, ledger=store.log_ai_call)


def _artist(env: Env, store: Store, settings: Any, *, offline: bool) -> FluxClient | None:
    """The image model of the art stage (pipeline/art.py), when its keys are set and the owner turned a kind on."""
    if offline or not env.has_cloudflare or not (settings.art.restyle or settings.art.trending):
        return None
    return _flux(env, store)


def _flux(env: Env, store: Store) -> FluxClient:
    return FluxClient(env.cloudflare_account_id, env.cloudflare_api_token, model=env.cloudflare_image_model,
                      ledger=store.log_ai_call)


def _titles(env: Env, store: Store, settings: Any, *, offline: bool) -> TitleChecker | None:
    """The Wikidata title check (titles.py), when the owner turned it on. Free, no key."""
    if offline or not settings.film.wikidata:
        return None
    return TitleChecker(store, contact=env.wikidata_contact, log=lambda message: print(message, file=sys.stderr))


def cmd_run(args: argparse.Namespace, env: Env) -> int:
    out = Path(args.out or env.out_dir)
    base: Store | None
    if args.local:
        if not args.local.is_dir():
            print(f"--local: not a folder: {args.local}", file=sys.stderr)
            return 2
        base = LocalStore(out)
    else:
        base = _supabase(env)
        if base is None:
            return 2
    rows = base.load_settings()
    store: Store = DryRunStore(base, out / "dry-run") if args.dry_run else base
    settings = parse_settings(rows)
    ctx = Context(store=store, settings=settings, env=env,
                  ai=_ai(env, base, rows, local=bool(args.local), dry_run=args.dry_run), dry_run=args.dry_run,
                  judge=_judge(env, base, settings.quality.judge_per_run, offline=bool(args.local) or args.dry_run),
                  metadata=_metadata(env, base, settings, offline=bool(args.local) or args.dry_run),
                  metadata_fallback=_metadata_fallback(env, base, settings, offline=bool(args.local) or args.dry_run),
                  titles=_titles(env, base, settings, offline=bool(args.local) or args.dry_run),
                  artist=_artist(env, base, settings, offline=bool(args.local) or args.dry_run),
                  embedder=_embedder(env, base, settings, offline=bool(args.local) or args.dry_run))
    report: dict[str, Any] = {"store": store.kind, "ai": getattr(ctx.ai, "provider", None)}
    if args.local:
        report["intake"] = intake_folder(ctx.store, args.local, site="local", collector="local",
                                         dry_run=args.dry_run)
    ok, results = run_stages(ctx, args.stage, args.limit, offline=bool(args.local), local=bool(args.local))
    report.update(results)
    if isinstance(store, DryRunStore):
        report["planned_writes"] = store.summary()
    if isinstance(base, LocalStore) and not args.dry_run:
        report["local"] = write_local_report(base, out)
    _print(report)
    return 0 if ok else 1


def cmd_intake(args: argparse.Namespace, env: Env) -> int:
    store = _supabase(env)
    if store is None:
        return 2
    _print(intake_folder(store, args.folder, site=args.site, collector=args.collector, topic=args.topic,
                         dry_run=args.dry_run))
    return 0


def status_summary(store: Store, now: Any = None) -> dict[str, Any]:
    """A plain operator snapshot of the pipeline: queue, published content and today's AI spend."""
    from .timeutil import ist_day_start, utcnow
    moment = now or utcnow()
    packs = store.packs()
    stickers = store.sticker_counts()
    return {
        "sources_pending": store.pending_counts(),
        "stickers": stickers,
        "stickers_published": stickers.get("published", 0),
        "stickers_held": stickers.get("held", 0),  # made by older runs only: nothing is held since 2026-12-09
        "stickers_hidden": stickers.get("hidden", 0),  # hidden by reports or for quality (stickers.hidden_reason)
        "packs_total": len(packs),
        "packs_published": sum(1 for p in packs if p.get("status") == "published"),
        "ai_today": store.ai_usage_since(ist_day_start(moment)),
    }


def cmd_status(env: Env) -> int:
    store = _supabase(env)
    if store is None:
        return 2
    _print(status_summary(store))
    return 0


def cmd_editor(args: argparse.Namespace, env: Env) -> int:
    """One GPT editor task (stickerworker/editor/). Never on GitHub Actions: it signs in with the owner's ChatGPT
    login, which OpenAI says must not be used for automation in a public repository."""
    from .editor import captions as editor_captions
    from .editor import review as editor_review
    from .editor import trends as editor_trends
    from .editor.codex import CodexError, CodexRunner
    from .editor.context import EditorContext

    if os.environ.get("GITHUB_ACTIONS") == "true":
        print("error: the GPT editor runs on the owner's VPS, never on GitHub Actions", file=sys.stderr)
        return 2
    store = _supabase(env)
    if store is None:
        return 2
    settings = parse_settings(store.load_settings())
    chosen = settings.editor.models[args.task]  # the settings row picks the model; EDITOR_MODEL overrides it
    runner = CodexRunner(binary=os.environ.get("EDITOR_CODEX_BIN", "codex"),
                         model=os.environ.get("EDITOR_MODEL", "").strip() or chosen.model,
                         reasoning=os.environ.get("EDITOR_REASONING", "").strip() or chosen.effort,
                         ledger=None if args.dry_run else store.log_ai_call)
    ctx = EditorContext(store=store, codex=runner, settings=settings, protected=store.protected_people(),
                        dry_run=args.dry_run)
    if args.task == "captions" and not args.dry_run and not store.editor_requests(1):
        _print({"waiting": 0})  # the 15-minute timer: no run row when no picture waits
        return 0
    stage = f"editor_{args.task}"
    run_id = None if args.dry_run else store.start_run(stage)
    ok = True
    try:
        if args.task == "trends":
            summary = editor_trends.run(ctx)
        elif args.task == "review":
            summary = editor_review.run(ctx, args.limit or editor_review.LIMIT)
        else:
            summary = editor_captions.run(ctx, args.limit or editor_captions.LIMIT)
        ok = "stopped" not in summary
    except CodexError as error:
        summary, ok = {"error": str(error)}, False
    summary["codex_calls"] = runner.calls
    if not args.dry_run:
        store.finish_run(run_id, ok, summary)
    _print(summary)
    return 0 if ok else 1


def cmd_metadata(args: argparse.Namespace, env: Env) -> int:
    """Enrich collected pictures with search words and a safety second opinion (pipeline/metadata.py). On GitHub
    Actions too (Gemini is a normal API key, not the ChatGPT login)."""
    from .pipeline import metadata as metadata_stage
    store = _supabase(env)
    if store is None:
        return 2
    settings = parse_settings(store.load_settings())
    if not (env.has_gemini or env.has_cloudflare):
        print("error: set GEMINI_API_KEY and/or CLOUDFLARE_ACCOUNT_ID+CLOUDFLARE_API_TOKEN", file=sys.stderr)
        return 2
    if not settings.metadata.enabled:
        print("error: settings.metadata.enabled is false; turn it on first", file=sys.stderr)
        return 2
    ctx = Context(store=store, settings=settings, env=env,
                  metadata=_metadata(env, store, settings, offline=False),
                  metadata_fallback=_metadata_fallback(env, store, settings, offline=False),
                  titles=_titles(env, store, settings, offline=args.dry_run), dry_run=args.dry_run)
    run_id = None if args.dry_run else store.start_run("metadata")
    summary = metadata_stage.run(ctx, args.limit or metadata_stage.PER_RUN)
    ok = "stopped" not in summary
    if not args.dry_run:
        store.finish_run(run_id, ok, summary)
    _print(summary)
    return 0 if ok else 1


def cmd_film_backfill(args: argparse.Namespace, env: Env) -> int:
    """Fill published stickers from metadata already stored (pipeline/details.py). Counts only unless --apply."""
    from .pipeline import details

    if args.apply and args.dry_run:
        print("film-backfill: choose --dry-run or --apply", file=sys.stderr)
        return 2
    if args.limit < 1:
        print("film-backfill: --limit must be 1 or more", file=sys.stderr)
        return 2
    store: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if store is None:
        return 2
    settings = parse_settings(store.load_settings())
    if args.apply and not settings.film.fields:
        print("error: settings.film.fields is off; apply migration 20261224000005 first", file=sys.stderr)
        return 2
    ctx = Context(store=store, settings=settings, env=env, dry_run=not args.apply)
    _print({"dry_run": not args.apply, **details.fill(ctx, args.limit, dry_run=not args.apply)})
    return 0


def _embedder(env: Env, store: Store, settings: Any, *, offline: bool) -> EmbeddingsClient | None:
    """The caption-embeddings client (Gemini), when its key is set and the stage is on. A metered service."""
    if offline or not env.has_gemini or not settings.embeddings.enabled:
        return None
    return EmbeddingsClient(env.gemini_key, base_url=env.gemini_base_url, model=env.gemini_embed_model,
                            per_run=settings.embeddings.per_day, ledger=store.log_ai_call)


def cmd_embed(args: argparse.Namespace, env: Env) -> int:
    """Embed published captions for near-duplicate search (pipeline/embed.py). Gemini key, runs on GitHub Actions."""
    from .pipeline import embed as embed_stage
    store = _supabase(env)
    if store is None:
        return 2
    settings = parse_settings(store.load_settings())
    if not env.has_gemini:
        print("error: set GEMINI_API_KEY", file=sys.stderr)
        return 2
    if not settings.embeddings.enabled:
        print("error: settings.embeddings.enabled is false; turn it on first", file=sys.stderr)
        return 2
    ctx = Context(store=store, settings=settings, env=env,
                  embedder=_embedder(env, store, settings, offline=False), dry_run=args.dry_run)
    run_id = None if args.dry_run else store.start_run("embed")
    summary = embed_stage.run(ctx, args.limit or embed_stage.PER_RUN)
    ok = "stopped" not in summary
    if not args.dry_run:
        store.finish_run(run_id, ok, summary)
    _print(summary)
    return 0 if ok else 1


def cmd_art_samples(args: argparse.Namespace, env: Env) -> int:
    """Pictures for the owner to judge before settings.art is switched on (pipeline/art.samples). The only thing
    written outside --out is the usage ledger, so the samples count against the free neurons of the day."""
    from .pipeline import art, artrules

    if not 1 <= args.count <= art.SAMPLES_MAX:
        print(f"art-samples: --count must be between 1 and {art.SAMPLES_MAX}", file=sys.stderr)
        return 2
    if not env.has_cloudflare:
        print("error: set CLOUDFLARE_ACCOUNT_ID and CLOUDFLARE_API_TOKEN", file=sys.stderr)
        return 2
    store: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if store is None:
        return 2
    rows = store.load_settings()
    ctx = Context(store=store, settings=parse_settings(rows), env=env, artist=_flux(env, store),
                  ai=_ai(env, store, rows, local=False, dry_run=False))
    kinds = (artrules.TREND, artrules.RESTYLE) if args.kind == "both" else (args.kind,)
    summary = art.samples(ctx, args.count, args.out, kinds)
    _print(summary)
    return 0 if summary.get("made") else 1


def cmd_owner_intake(args: argparse.Namespace, env: Env) -> int:
    """Read, judge and publish the owner's uploaded packs (owner_intake.py), before the pipeline stages."""
    from .owner_intake import ingest_owner_packs

    if not 1 <= args.limit <= 100:
        print("owner-intake: --limit must be between 1 and 100", file=sys.stderr)
        return 2
    store = _supabase(env)
    if store is None:
        return 2
    rows = store.load_settings()
    ai = _ai(env, store, rows, local=False, dry_run=False)
    ctx = Context(store=store, settings=parse_settings(rows), env=env, ai=ai)
    summary = ingest_owner_packs(ctx, rows.get("owner_packs"), args.limit)
    _print(summary)
    return 1 if summary.get("errors") else 0


def cmd_remake(args: argparse.Namespace, env: Env) -> int:
    """Replace live stickers with ones made by today's rules (pipeline/remake.py). A dry run writes only previews."""
    from .pipeline import remake

    if args.apply and args.dry_run:
        print("remake: choose --dry-run or --apply", file=sys.stderr)
        return 2
    if args.limit < 1:
        print("remake: --limit must be 1 or more", file=sys.stderr)
        return 2
    try:
        ids = [str(UUID(value)) for value in args.ids]
    except ValueError:
        print("remake: give whole sticker ids", file=sys.stderr)
        return 2
    base: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if base is None:
        return 2
    rows = base.load_settings()
    settings = parse_settings(rows)
    preview = Path(args.out or env.out_dir) / "remake"
    store: Store = base if args.apply else DryRunStore(base, preview)
    offline = bool(args.local) or not args.apply
    ctx = Context(store=store, settings=settings, env=env, dry_run=not args.apply,
                  ai=_ai(env, base, rows, local=bool(args.local), dry_run=not args.apply),
                  judge=_judge(env, base, settings.quality.judge_per_run, offline=offline))
    run_id = store.start_run("remake")
    summary = remake.run(ctx, ids, args.limit, cutouts=args.cutouts)
    store.finish_run(run_id, True, summary)
    _print({"dry_run": not args.apply, **({} if args.apply else {"previews": str(preview / "stickers")}), **summary})
    return 0


def cmd_safety_check(args: argparse.Namespace, env: Env) -> int:
    from .pipeline import metadata as metadata_stage

    store: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if store is None:
        return 2
    ctx = Context(store=store, settings=parse_settings(store.load_settings()), env=env)
    _print(metadata_stage.safety_check(ctx, args.hide))
    return 0


def cmd_theme_gaps(args: argparse.Namespace, env: Env) -> int:
    """Read-only coverage of the curated reaction themes over the real catalog (pipeline/theme_gaps.py)."""
    from .pipeline import theme_gaps

    store: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if store is None:
        return 2
    rows = store.load_settings()
    if args.themes:
        rows = {**rows, "pack_themes": json.loads(args.themes.read_text(encoding="utf-8"))}
    settings = parse_settings(rows)
    themes = [t for t in settings.pack_themes if t.reactions]
    if not themes:
        print("theme-gaps: no pack theme with reaction slots (settings.pack_themes or --themes)", file=sys.stderr)
        return 2
    coverage = theme_gaps.current_coverage(store, themes, settings.packs.max_size)
    open_gaps = theme_gaps.gaps(themes, coverage)
    pool = store.peek_sources("analyzed", theme_gaps.POOL, by_score=True) if open_gaps else []
    fills = theme_gaps.gap_sources(pool, open_gaps, len(open_gaps))
    _print({
        "themes": [c.to_json() for c in coverage],
        "missing": sum(len(c.missing) for c in coverage),
        "fillable_now": [{"theme": g.theme, "kind": g.kind, "reaction": g.reaction, "source_id": r.get("id")}
                         for g, r in fills],
        "note": "nothing was written; create_focus.gaps makes the fillable sources first",
    })
    return 0


def cmd_twins(args: argparse.Namespace, env: Env) -> int:
    """Published stickers that are the same picture (pipeline/twins.report). For the owner to decide; writes nothing."""
    from .pipeline import twins

    if args.limit < 1 or not 0.6 <= args.at_least <= 1:
        print("twins: --limit must be 1 or more and --at-least between 0.6 and 1", file=sys.stderr)
        return 2
    store: Store | None = LocalStore(args.local) if args.local else _supabase(env)
    if store is None:
        return 2
    ctx = Context(store=store, settings=parse_settings(store.load_settings()), env=env, dry_run=True)
    _print({**twins.report(ctx, args.limit, args.at_least), "note": "nothing was written"})
    return 0


def cmd_pending(args: argparse.Namespace, env: Env) -> int:
    counts = {"new": 0, "screened": 0, "analyzed": 0}
    if env.has_supabase:
        store = SupabaseStore(env.supabase_url, env.supabase_key)
        counts = store.pending_counts()
    work = any(counts.values())
    media = counts.get("new", 0) > 0 or counts.get("analyzed", 0) > 0
    _print({**counts, "work": work, "media": media})
    target = os.environ.get("GITHUB_OUTPUT")
    if args.github_output and target:
        with open(target, "a", encoding="utf-8") as handle:
            handle.write(f"work={str(work).lower()}\nmedia={str(media).lower()}\n")
    return 0


def cmd_source_search(args: argparse.Namespace) -> int:
    topic = clean_text(args.topic, 120)
    if not topic or not 1 <= args.limit <= 10:
        raise source_search.SourceSearchError("supply a topic and a limit between 1 and 10")
    providers = []
    if args.provider in ("all", "wikimedia"):
        providers.append("wikimedia")
    if args.provider in ("all", "openverse") and args.media == "image":
        providers.append("openverse")
    if not providers:
        raise source_search.SourceSearchError("select Wikimedia for video file searches")
    sources: dict[str, Any] = {}
    with source_search.client() as http:
        for provider in providers:
            try:
                if provider == "wikimedia":
                    found = source_search.search_commons(http, topic, args.media, args.limit)
                else:
                    found = source_search.search_openverse(http, topic, args.limit)
                sources[provider] = {"candidates": [asdict(candidate) for candidate in found]}
            except source_search.SourceSearchError as error:
                sources[provider] = {"error": str(error)}
    _print({"topic": topic, "media": args.media, "sources": sources})
    return 0 if any("candidates" in outcome for outcome in sources.values()) else 1


def main(argv: list[str] | None = None) -> int:
    _utf8_stdout()
    args = build_parser().parse_args(argv)
    if not os.environ.get("STICKERWORKER_NO_DOTENV"):
        load_dotenv()
    env = Env.from_environ()
    try:
        if args.command == "run":
            return cmd_run(args, env)
        if args.command == "intake":
            return cmd_intake(args, env)
        if args.command == "creator-intake":
            from .creator_intake import ingest_submissions

            if not 1 <= args.limit <= 50:
                print("creator-intake: --limit must be between 1 and 50", file=sys.stderr)
                return 2
            store = _supabase(env)
            if store is None:
                return 2
            result = ingest_submissions(store, limit=args.limit)
            _print(result)
            return 1 if result["errors"] else 0
        if args.command == "owner-intake":
            return cmd_owner_intake(args, env)
        if args.command == "source-search":
            return cmd_source_search(args)
        if args.command == "stage-commons":
            with source_search.client() as http:
                candidate, path = source_search.stage_commons(http, args.title, args.out, args.topic)
            _print({"source": asdict(candidate), "local_file": str(path)})
            return 0
        if args.command == "status":
            return cmd_status(env)
        if args.command == "editor":
            return cmd_editor(args, env)
        if args.command == "metadata":
            return cmd_metadata(args, env)
        if args.command == "film-backfill":
            return cmd_film_backfill(args, env)
        if args.command == "art-samples":
            return cmd_art_samples(args, env)
        if args.command == "embed":
            return cmd_embed(args, env)
        if args.command == "twins":
            return cmd_twins(args, env)
        if args.command == "remake":
            return cmd_remake(args, env)
        if args.command == "safety-check":
            return cmd_safety_check(args, env)
        if args.command == "theme-gaps":
            return cmd_theme_gaps(args, env)
        return cmd_pending(args, env)
    except (StoreError, FileNotFoundError, RuntimeError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 2
