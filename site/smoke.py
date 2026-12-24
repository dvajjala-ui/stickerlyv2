"""Headless smoke test for the StickerDock storefront: real browser, no JS errors, UI reacts.
Serves site/ locally and stubs the Supabase REST calls so the test is offline and deterministic."""
import base64, http.server, re, socketserver, threading, sys, json
from datetime import datetime, timedelta, timezone
from pathlib import Path
from playwright.sync_api import sync_playwright

SITE = Path(__file__).resolve().parent

# The page's NEW badge means "published in the last 48 hours", so the fixtures must be dated relative to
# the run. Fixed dates silently aged out and failed the NEW-badge check months after they were written.
def iso(hours_ago: float) -> str:
    return (datetime.now(timezone.utc) - timedelta(hours=hours_ago)).isoformat(timespec="seconds")

FRESH, OLD = iso(2), iso(24 * 400)

# 1x1 transparent PNG, so stubbed sticker images decode instead of failing as broken JSON.
PIXEL = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")

class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=str(SITE), **k)
    def log_message(self, *a): pass

def serve():
    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.TCPServer(("127.0.0.1", 0), Handler)
    port = httpd.server_address[1]
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd, port

# What the platform answers: contracts/catalogue.json. A row here has every field of the contract and no other, and the
# page may ask for nothing the contract does not name (check 0).
CONTRACT = json.loads((SITE.parent / "contracts" / "catalogue.json").read_text(encoding="utf-8"))

def rows(view, given):
    fields = CONTRACT["views"][view]
    for row in given:
        unknown = set(row) - set(fields)
        if unknown: raise SystemExit(f"{view} has no {sorted(unknown)} in the contract")
    return [{**dict.fromkeys(fields), **row} for row in given]

PACKS = rows("discover_packs", [
    {"id": "p1", "title": "Monday Mood", "description": "office memes", "kind": "static", "rating": "general",
     "category": "office", "sticker_count": 5, "cover_path": "x.webp", "updated_at": FRESH},
    {"id": "p2", "title": "Adult Laughs", "description": "savage", "kind": "static", "rating": "adult",
     "category": "dark", "sticker_count": 4, "cover_path": "y.webp", "updated_at": OLD},
])
STICKERS = rows("discover_stickers", [
    {"id": "s1", "caption": "kya baat hai", "kind": "static", "rating": "general", "category": "reactions",
     "tags": ["wow"], "emojis": [], "file_path": "a.webp", "published_at": FRESH},
])

def main():
    httpd, port = serve()
    base = f"http://127.0.0.1:{port}/index.html"
    errors, failures, asked = [], [], set()
    with sync_playwright() as p:
        browser = p.chromium.launch()
        page = browser.new_page()
        page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)
        page.on("pageerror", lambda e: errors.append(f"pageerror: {e}"))

        def route(r):
            u = r.request.url
            name = re.search(r"/rest/v1/(?:rpc/)?([a-z0-9_]+)", u)
            if name: asked.add(name[1])
            if "/rest/v1/discover_packs" in u: r.fulfill(status=200, content_type="application/json", body=json.dumps(PACKS))
            elif "/rest/v1/discover_stickers" in u: r.fulfill(status=200, content_type="application/json", body=json.dumps(STICKERS))
            elif "/rest/v1/rpc/discover_pack_stickers" in u: r.fulfill(status=200, content_type="application/json", body=json.dumps(STICKERS))
            # The restyle added a Google Fonts stylesheet. Stubbing it as JSON makes Chromium log
            # "Refused to apply style ... MIME type" as a console error, which fails this test, so stub it as CSS.
            elif "fonts.googleapis.com" in u: r.fulfill(status=200, content_type="text/css", body="")
            elif "fonts.gstatic.com" in u: r.fulfill(status=200, content_type="font/woff2", body="")
            elif "/storage/v1/object/public/" in u: r.fulfill(status=200, content_type="image/png", body=PIXEL)
            elif "supabase.co" in u: r.fulfill(status=200, content_type="application/json", body="[]")
            else: r.continue_()
        page.route("**/*", route)

        page.goto(base, wait_until="networkidle")
        page.wait_for_timeout(400)

        # 1) Packs render (general only by default; adult hidden)
        cards = page.query_selector_all(".pack")
        if len(cards) != 1: failures.append(f"expected 1 general pack, got {len(cards)}")
        # 2) NEW badge present on the fresh pack
        if page.query_selector(".chip.new") is None: failures.append("NEW badge missing on fresh pack")
        # 3) 18+ toggle reveals the adult pack
        page.click("label.adult"); page.wait_for_timeout(200)
        if len(page.query_selector_all(".pack")) != 2: failures.append("18+ toggle did not reveal adult pack")
        page.click("label.adult"); page.wait_for_timeout(150)
        # 4) Search filters
        page.fill("#q", "monday"); page.wait_for_timeout(300)
        if len(page.query_selector_all(".pack")) != 1: failures.append("search did not filter to 1")
        page.fill("#q", "zzzznomatch"); page.wait_for_timeout(300)
        if page.query_selector(".state") is None: failures.append("no empty-state on no-match search")
        page.fill("#q", ""); page.wait_for_timeout(250)
        # 5) Open a pack -> sheet + URL deep link + copy button
        page.click(".pack"); page.wait_for_timeout(300)
        if page.query_selector(".sheet") is None: failures.append("pack sheet did not open")
        if "pack=p1" not in page.url: failures.append(f"deep link not set: {page.url}")
        if page.query_selector(".sheet .copy") is None: failures.append("copy-link button missing")
        opn = page.query_selector(".sheet a.open")
        if opn is None or not (opn.get_attribute("href") or "").startswith("stickerdock://pack/"):
            failures.append("open-in-app link missing or not the stickerdock:// scheme")
        get = page.query_selector(".sheet a.get")
        if get is None or ".apk" not in (get.get_attribute("href") or ""):
            failures.append("get-the-app link missing or not an APK")
        # Report: a mail link when site/contact.js sets an address, else the terms' takedown section (use the app).
        email = page.evaluate("(window.StickerDockContact || {}).email || ''")
        rep = page.query_selector(".sheet a.report")
        want = "mailto:" + email if email else "terms.html#report"
        if rep is None or not (rep.get_attribute("href") or "").startswith(want):
            failures.append(f"report link missing or not {want!r}")
        page.click(".sheet .close"); page.wait_for_timeout(200)  # close before interacting with the page again
        if page.query_selector(".sheet") is not None: failures.append("sheet did not close")
        # 6) Stickers tab
        page.click("#tab-stickers"); page.wait_for_timeout(300)
        if len(page.query_selector_all("figure.tile")) < 1: failures.append("stickers tab rendered none")
        # 6b) Theme toggle sets data-theme and persists across reload
        page.click("#theme"); page.wait_for_timeout(150)
        theme = page.evaluate("document.documentElement.getAttribute('data-theme')")
        if theme not in ("dark", "light"): failures.append(f"theme toggle did not set data-theme: {theme}")
        page.reload(wait_until="networkidle"); page.wait_for_timeout(250)
        if page.evaluate("document.documentElement.getAttribute('data-theme')") != theme:
            failures.append("theme choice did not persist across reload")
        # 7) Deep-link load: fresh page at ?pack=p1 opens the sheet
        page2 = browser.new_page(); page2.route("**/*", route)
        page2.goto(base + "?pack=p1", wait_until="networkidle"); page2.wait_for_timeout(500)
        if page2.query_selector(".sheet") is None: failures.append("?pack= deep link did not open sheet on load")
        # 8) Content pages load with no JS errors and a heading, and link back home
        for name in ("privacy.html", "support.html", "about.html", "terms.html"):
            pg = browser.new_page(); pg.route("**/*", route)
            pg.goto(f"http://127.0.0.1:{port}/{name}", wait_until="networkidle"); pg.wait_for_timeout(150)
            if pg.query_selector("h1") is None: failures.append(f"{name}: no <h1>")
            if pg.query_selector('a[href="index.html"]') is None: failures.append(f"{name}: no link home")
            if name != "about.html":  # every contact spot comes from site/contact.js: a mail link, or the in-app fallback
                spot = pg.query_selector("[data-contact]")
                text = spot.inner_text() if spot else ""
                link = pg.query_selector("[data-contact] a[href^='mailto:']")
                if spot is None or "Report button in the app" not in text:
                    failures.append(f"{name}: contact spot missing or without the in-app Report fallback")
                elif bool(email) != (link is not None):
                    failures.append(f"{name}: contact link does not match site/contact.js")
            pg.close()
        # 9) Phones and tablets, upright and sideways: nothing off the side, and the sheet's buttons can be read
        for w, h in ((320, 568), (390, 844), (844, 390), (768, 1024), (1024, 768)):
            pg = browser.new_page(viewport={"width": w, "height": h}); pg.route("**/*", route)
            pg.goto(base, wait_until="networkidle"); pg.wait_for_timeout(200)
            wide = pg.evaluate("document.documentElement.scrollWidth - document.documentElement.clientWidth")
            if wide > 0: failures.append(f"{w}x{h}: the page is {wide}px too wide")
            pg.click(".pack"); pg.wait_for_timeout(200)
            if pg.evaluate("getComputedStyle(document.querySelector('.sheet a.get')).color === getComputedStyle(document.querySelector('.headline')).color"):
                failures.append(f"{w}x{h}: 'Get the app' has the dark header's text colour on the light sheet")
            pg.keyboard.press("Escape"); pg.wait_for_timeout(100)
            if pg.query_selector(".sheet") is not None: failures.append(f"{w}x{h}: Escape did not close the sheet")
            pg.close()
        # 10) An iPhone can't install the Android file, so it is not offered one
        ctx = browser.new_context(user_agent="Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15")
        pg = ctx.new_page(); pg.route("**/*", route)
        pg.goto(base + "?pack=p1", wait_until="networkidle"); pg.wait_for_timeout(300)
        if pg.query_selector(".sheet a.open") is None or pg.query_selector(".sheet a[href$='.apk']") is not None:
            failures.append("an iPhone is offered the Android download, or has no Open button")
        ctx.close()
        browser.close()
    # 0) The page asked the platform only for what the contract names
    outside = asked - set(CONTRACT["views"]) - set(CONTRACT["functions"])
    if outside or not asked: failures.append(f"asked for something the contract does not name: {sorted(outside)}")
    httpd.shutdown()
    hard = [e for e in errors if "favicon" not in e.lower()]
    print("CONSOLE ERRORS:", hard if hard else "none")
    print("FAILURES:", failures if failures else "none")
    sys.exit(1 if (hard or failures) else 0)

main()
