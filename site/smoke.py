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
    {"id": "s1", "caption": "kya baat hai", "kind": "static", "rating": "general", "category": "old_movies",
     "tags": ["wow"], "emojis": [], "file_path": "a.webp", "published_at": FRESH},
    {"id": "s2", "kind": "static", "rating": "general", "category": "reactions", "tags": [], "emojis": [],
     "file_path": "b.webp", "published_at": OLD, "reaction": "facepalm", "situation": "when the plan fails",
     "credit": {"site": "pinterest", "url": "https://example.org/pin/1", "editorial_channel": "StickerDock · <Chai>"}},
    {"id": "s3", "caption": "bas", "kind": "static", "rating": "general", "category": "reactions", "tags": [], "emojis": [],
     "file_path": "c.webp", "published_at": OLD, "credit": {"author": "<b>Asha</b>", "url": "javascript:alert(1)"}},
])

# The contrast of an element's text with the first solid background behind it, as WCAG counts it.
CONTRAST = """(selector) => {
  const parts = (c) => c.match(/[\\d.]+/g).map(Number);
  const light = (c) => { const [r, g, b] = parts(c).slice(0, 3).map(v => (v /= 255) <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4);
    return .2126 * r + .7152 * g + .0722 * b; };
  const el = document.querySelector(selector); let back = el;
  while (back && (parts(getComputedStyle(back).backgroundColor)[3] ?? 1) < 1) back = back.parentElement;
  const [a, b] = [light(getComputedStyle(el).color), light(back ? getComputedStyle(back).backgroundColor : "rgb(255,255,255)")];
  return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
}"""

def found(request):
    """What the platform's search answers here. "good morning" is in no field of any row: only the platform knows it."""
    q = json.loads(request.post_data)
    if "search_packs" in request.url:
        return [p for p in PACKS if q["q"] in p["title"].lower() and (q["include_adult"] or p["rating"] != "adult")]
    return {"good morning": [STICKERS[2], STICKERS[0]], "kya": [STICKERS[0]], "plan fails": [STICKERS[1]]}.get(q["q"], [])

def check_search(browser, route, base, failures):
    """4b) The platform's search is used, in its order; the last thing typed wins; without it the page's own text match."""
    pg = browser.new_page(); pg.route("**/*", route); sent = []
    pg.on("request", lambda r: sent.append(json.loads(r.post_data)) if "search_stickers_v2" in r.url else None)
    names = lambda: [el.inner_text() for el in pg.query_selector_all("figure.tile .cap")]
    def search(words, wait=450): pg.fill("#q", words); pg.wait_for_timeout(wait); return names()
    pg.goto(base, wait_until="networkidle"); pg.click("#tab-stickers"); pg.wait_for_timeout(300)
    if (got := search("good morning")) != ["bas", "kya baat hai"]: failures.append(f"search shows {got}, not the platform's results in order")
    if [(s["q"], s["include_adult"]) for s in sent] != [("good morning", False)]: failures.append(f"search asked {sent}")
    if pg.inner_text("#cats button[data-c=old_movies]").lower() != "old movies": failures.append("a category shows its underscore")
    pg.click("#cats button[data-c=reactions]"); pg.wait_for_timeout(200)
    if names() != ["bas"] or len(sent) != 1: failures.append("a category within the results asks again or loses them")
    pg.click("#cats button[data-c='']")
    if len(search("")) != 3: failures.append("an emptied search does not show everything again")
    # A slow answer to an earlier word must not replace the later one.
    pg.add_init_script("""{ const real = fetch; window.fetch = async (...a) => {
      if (String(a[1]?.body).includes("good morning")) await new Promise(r => setTimeout(r, 700)); return real(...a); }; }""")
    pg.reload(wait_until="networkidle"); search("good morning", 250)
    if (got := search("kya", 1000)) != ["kya baat hai"]: failures.append(f"a late answer replaced the newer search: {got}")
    pg.click("#tab-packs"); pg.wait_for_timeout(400)
    if pg.query_selector("figure.tile"): failures.append("the other tab still shows stickers after a search")
    pg.click("#tab-stickers"); pg.wait_for_timeout(400)
    pg.route("**/rpc/search_*", lambda r: r.fulfill(status=503, body=""))
    if (got := search("plan fails")) != ["facepalm"]: failures.append(f"without the platform's search the page finds {got}")
    pg.close()

# The address the site is published at (.github/workflows/pages.yml), for canonical links, social tags and the sitemap.
ADDRESS = "https://dvajjala-ui.github.io/stickerlyv2/"
PAGES = ("index.html", "about.html", "support.html", "privacy.html", "terms.html")
# Said once, not true today: packs come when a theme has enough stickers, and a cloned WhatsApp is paused.
NOT_TRUE = ("every day", "daily", "clone", "dual-messenger", "checked for quality", "no need to reload")

def check_pages(browser, route, base, failures):
    """11) What a search engine, a screen reader and a keyboard meet on every page; no file from anybody else's server."""
    root = base.rsplit("/", 1)[0] + "/"
    sitemap = (SITE / "sitemap.xml").read_text(encoding="utf-8") if (SITE / "sitemap.xml").exists() else ""
    robots = (SITE / "robots.txt").read_text(encoding="utf-8") if (SITE / "robots.txt").exists() else ""
    if ADDRESS + "sitemap.xml" not in robots: failures.append("robots.txt does not name the sitemap")
    for name in PAGES:
        url = ADDRESS + ("" if name == "index.html" else name)
        pg = browser.new_page(); pg.route("**/*", route); away = []
        pg.on("request", lambda r: away.append(r.url) if not r.url.startswith((root, "data:")) and "supabase.co" not in r.url else None)
        pg.goto(root + name, wait_until="networkidle"); pg.wait_for_timeout(150)
        if away: failures.append(f"{name}: loads from another server: {away[0]}")
        attr = lambda selector, a="content": pg.get_attribute(selector, a) if pg.query_selector(selector) else None
        if attr("link[rel=canonical]", "href") != url: failures.append(f"{name}: canonical address missing or wrong")
        if attr("meta[property='og:url']") != url: failures.append(f"{name}: og:url missing or wrong")
        if attr("meta[property='og:image']") != ADDRESS + "og.png": failures.append(f"{name}: og:image is not a full address")
        for tag in ("meta[name=description]", "meta[property='og:title']", "meta[property='og:description']", "meta[property='og:type']"):
            if not attr(tag): failures.append(f"{name}: no {tag}")
        if f"<loc>{url}</loc>" not in sitemap: failures.append(f"{name}: not in sitemap.xml")
        levels = pg.eval_on_selector_all("h1, h2, h3, h4", "els => els.filter(e => e.getClientRects().length).map(e => +e.tagName[1])")
        if levels[:1] != [1] or any(b > a + 1 for a, b in zip(levels, levels[1:])): failures.append(f"{name}: headings out of order {levels}")
        said = (pg.inner_text("body") + " " + pg.title() + " " + (attr("meta[name=description]") or "")).lower()
        for words in NOT_TRUE:
            if words in said and name not in ("privacy.html", "terms.html"): failures.append(f"{name}: says {words!r}")
        # The legal pages' own words are the owner's to change.
        if "\u2014" in said and name not in ("privacy.html", "terms.html"): failures.append(f"{name}: has a long dash")
        pg.close()
    if "daily" in (SITE / "manifest.webmanifest").read_text(encoding="utf-8"): failures.append("the manifest promises daily packs")

def check_use(browser, route, base, failures):
    """12) Text contrast of 4.5:1, a chosen category that shows, a pack that takes and gives back the keyboard."""
    for scheme in ("light", "dark"):
        ctx = browser.new_context(color_scheme=scheme); pg = ctx.new_page(); pg.route("**/*", route)
        pg.goto(base, wait_until="networkidle"); pg.wait_for_timeout(200)
        spots = [".hero .btn", ".nav a", ".tagline", ".tabs button[aria-selected=false], .tabs button[aria-pressed=false]",
                 ".cats button[aria-pressed=true]", ".cats button[aria-pressed=false]", ".pack p", ".pack .chip", ".chip.new",
                 ".why p", ".step .n", "footer #foot"]
        def measure(list_):
            for spot in list_:
                if not pg.query_selector(spot): failures.append(f"{scheme}: {spot} is missing"); continue
                if (seen := pg.evaluate(CONTRAST, spot)) < 4.5: failures.append(f"{scheme}: {spot} has {seen:.2f}:1")
        measure(spots)
        pg.click(".pack"); pg.wait_for_timeout(300)
        if not pg.evaluate("!!document.activeElement.closest('.sheet')"): failures.append("an opened pack does not get the keyboard")
        measure([".sheet .note", ".sheet .btn.open", ".sheet .credit", ".sheet .report", ".sheet .chip.volt, .sheet .chip"])
        for _ in range(30):
            pg.keyboard.press("Tab")
            if not pg.evaluate("document.activeElement === document.body || !!document.activeElement.closest('.sheet')"):
                failures.append("the keyboard leaves an open pack"); break
        pg.keyboard.press("Escape"); pg.wait_for_timeout(150)
        if not pg.evaluate("document.activeElement.matches('.pack')"): failures.append("closing a pack loses the keyboard's place")
        pg.click("#tab-stickers"); pg.wait_for_timeout(300)
        pg.click("#cats button[data-c=reactions]"); pg.wait_for_timeout(200)
        if pg.get_attribute("#cats button[data-c=reactions]", "aria-pressed") != "true": failures.append("the chosen category is not marked")
        if pg.eval_on_selector_all("main img", "els => els.some(e => !e.getAttribute('width') || !e.getAttribute('height'))"):
            failures.append("a picture has no width and height")
        pg.focus("#q")
        if pg.evaluate("getComputedStyle(document.querySelector('.search')).outlineStyle") == "none": failures.append("the search field shows no focus")
        ctx.close()

def main():
    httpd, port = serve()
    base = f"http://127.0.0.1:{port}/index.html"
    errors, failures, asked, reports = [], [], set(), []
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
            elif "/rest/v1/rpc/search_" in u: r.fulfill(status=200, content_type="application/json", body=json.dumps(found(r.request)))
            elif "/storage/v1/object/public/" in u: r.fulfill(status=200, content_type="image/png", body=PIXEL)
            elif "/rest/v1/rpc/report_content" in u:
                reports.append(json.loads(r.request.post_data))
                if len(reports) == 1: r.abort()  # the first try meets a dead connection
                else: r.fulfill(status=204)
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
        # 3) The 18+ switch asks for the age first, and only a yes reveals the adult pack and its category
        dark = "#cats button[data-c=dark]"
        if page.query_selector(dark): failures.append("a category only 18+ packs have is shown without 18+")
        for answer, shown in ((".no", 1), (".yes", 2)):
            page.click("label.adult"); page.wait_for_timeout(150)
            if len(page.query_selector_all(".pack")) != 1: failures.append("18+ is shown before the age question is answered")
            page.click("#age " + answer); page.wait_for_timeout(150)
            if (len(page.query_selector_all(".pack")), page.is_checked("#adult")) != (shown, shown == 2):
                failures.append(f"18+ is wrong after {answer}")
        if page.query_selector(dark) is None: failures.append("the 18+ packs' category is missing with 18+ on")
        page.click("label.adult"); page.wait_for_timeout(150)
        if len(page.query_selector_all(".pack")) != 1: failures.append("18+ cannot be turned off")
        # 4) Search filters
        page.fill("#q", "monday"); page.wait_for_timeout(300)
        if len(page.query_selector_all(".pack")) != 1: failures.append("search did not filter to 1")
        page.fill("#q", "zzzznomatch"); page.wait_for_timeout(300)
        if page.query_selector(".state") is None: failures.append("no empty-state on no-match search")
        page.fill("#q", ""); page.wait_for_timeout(250)
        check_search(browser, route, base, failures)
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
        email = page.evaluate("(window.StickerDockContact || {}).email || ''")
        # 5a) Report a pack from its sheet: a reason is needed, a failed try says so and can be repeated, and Escape
        # closes the question but not the pack behind it
        page.click(".sheet .note .report")
        if "pack" not in page.inner_text("#ask-title"): failures.append("the report question does not name the pack")
        page.click("#ask .send"); page.wait_for_timeout(150)
        if reports: failures.append("a report without a reason was sent")
        page.check("#ask input[value=copyright]"); page.fill("#ask-more", " my photo ")
        page.click("#ask .send"); page.wait_for_timeout(200)
        if "Couldn't send" not in page.inner_text("#ask .said"): failures.append("a report that failed does not say so")
        page.click("#ask .send"); page.wait_for_timeout(200)
        if "Thanks" not in page.inner_text("#ask .said"): failures.append("a report that was sent does not say so")
        page.keyboard.press("Escape"); page.wait_for_timeout(100)
        if page.query_selector("#ask[open]") or page.query_selector(".sheet") is None:
            failures.append("Escape did not close only the report question")
        # 5b) ... and one sticker inside the pack
        page.click(".sheet figure.tile .report"); page.check("#ask input[value=person]"); page.click("#ask .send"); page.wait_for_timeout(200)
        if [tuple(x.values()) for x in reports[1:]] != [("pack", "p1", "copyright", "my photo"), ("sticker", "s1", "person", "")]:
            failures.append(f"reports sent: {reports}")
        if any(set(x) != set(CONTRACT["functions"]["report_content"]["args"]) for x in reports):
            failures.append("a report does not have the contract's fields")
        page.click("#ask .shut")
        page.click(".sheet .close"); page.wait_for_timeout(200)  # close before interacting with the page again
        if page.query_selector(".sheet") is not None: failures.append("sheet did not close")
        # 6) Stickers tab
        page.click("#tab-stickers"); page.wait_for_timeout(300)
        tiles = page.query_selector_all("figure.tile")
        if len(tiles) != 3: failures.append(f"stickers tab rendered {len(tiles)} of 3")
        else:
            # 6a) No words on the picture: its reaction is the label. The credit is shown, and only a web address is a link
            said, by = tiles[1].inner_text().lower(), tiles[2].query_selector(".credit")
            if "facepalm" not in said or "from pinterest" not in said: failures.append(f"wordless sticker shows {said!r}")
            if (tiles[1].query_selector("img").get_attribute("alt") or "") != "facepalm: when the plan fails":
                failures.append("wordless sticker's picture is not described")
            if tiles[1].query_selector("a.credit[href='https://example.org/pin/1']") is None: failures.append("credit does not link to its source")
            channel = tiles[1].query_selector(".editorial")
            if channel is None or channel.inner_text() != "StickerDock · <Chai>": failures.append("editorial byline is missing or unsafe")
            if by is None or by.inner_text() != "By <b>Asha</b>" or by.get_attribute("href"): failures.append("a credit's name or link is not safe")
            page.fill("#q", "plan fails"); page.wait_for_timeout(300)
            if len(page.query_selector_all("figure.tile")) != 1: failures.append("search does not read what a sticker says without words")
            page.fill("#q", ""); page.wait_for_timeout(250)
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
        # 7b) A shared link to an 18+ pack asks too, also when an older visit left the switch on without an answer
        page3 = browser.new_page(); page3.route("**/*", route); pictures = []
        page3.route("**/rpc/discover_pack_stickers*", lambda r: r.fulfill(status=200, content_type="application/json",
            body=json.dumps([{**STICKERS[0], "rating": "adult", "file_path": "adult.webp"}])))
        page3.on("request", lambda q: pictures.append(q.url) if "adult.webp" in q.url else None)
        page3.add_init_script("if (!localStorage.getItem('sd-adult')) localStorage.setItem('sd-adult', '1')")
        page3.goto(base + "?pack=p2", wait_until="networkidle"); page3.wait_for_timeout(300)
        if pictures or page3.query_selector(".sheet figure.tile") or page3.query_selector(".sheet .agegate") is None:
            failures.append("a shared link shows an 18+ pack without asking the age")
        else:
            page3.click(".sheet .agegate"); page3.wait_for_timeout(300)
            if page3.query_selector(".sheet figure.tile") is None: failures.append("the 18+ pack does not open after the answer")
            page3.reload(wait_until="networkidle"); page3.wait_for_timeout(300)
            if page3.query_selector(".sheet figure.tile") is None: failures.append("the 18+ answer is not remembered")
        page3.close()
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
            pg.click(".sheet .note .report"); box = pg.locator("#ask").bounding_box()
            if box["x"] < 0 or box["y"] < 0 or box["x"] + box["width"] > w or box["y"] + box["height"] > h:
                failures.append(f"{w}x{h}: the report question does not fit")
            pg.click("#ask .shut")
            if pg.evaluate("getComputedStyle(document.querySelector('.sheet a.get')).color === getComputedStyle(document.querySelector('.headline')).color"):
                failures.append(f"{w}x{h}: 'Get the app' has the dark header's text colour on the light sheet")
            pg.keyboard.press("Escape"); pg.wait_for_timeout(100)
            if pg.query_selector(".sheet") is not None: failures.append(f"{w}x{h}: Escape did not close the sheet")
            pg.close()
        # 9b) Every page's header can be read in light and in dark, as the phone asks and as the visitor chose
        for scheme in ("light", "dark"):
            ctx = browser.new_context(color_scheme=scheme)
            for name, spots in (("index.html", (".headline", ".tagline", ".brand", ".nav a", ".hero .btn.ghost", ".hero .btn")),
                                *((n, (".topbar .brand", "h1")) for n in ("privacy.html", "support.html", "about.html", "terms.html"))):
                pg = ctx.new_page(); pg.route("**/*", route)
                pg.goto(f"http://127.0.0.1:{port}/{name}", wait_until="networkidle")
                for chosen in (None, "light", "dark"):
                    if chosen: pg.evaluate("(t) => document.documentElement.setAttribute('data-theme', t)", chosen)
                    for spot in spots:
                        seen = pg.evaluate(CONTRAST, spot)
                        if seen < 3: failures.append(f"{name} {scheme}/{chosen}: {spot} cannot be read ({seen:.1f}:1)")
                pg.close()
            ctx.close()
        # 9c) More stickers than one answer holds are all shown
        many = [{**STICKERS[0], "id": f"m{n}"} for n in range(1001)]
        pg = browser.new_page(); pg.route("**/*", route)
        pg.route("**/rest/v1/discover_stickers*", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps(
            many[int(re.search(r"offset=(\d+)", r.request.url)[1]):][:1000])))
        pg.goto(base, wait_until="networkidle"); pg.click("#tab-stickers"); pg.wait_for_timeout(1500)
        if len(pg.query_selector_all("figure.tile")) != 1001: failures.append("stickers past the first 1000 are missing")
        pg.close()
        # 10) An iPhone can't install the Android file, so it is not offered one
        ctx = browser.new_context(user_agent="Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15")
        pg = ctx.new_page(); pg.route("**/*", route)
        pg.goto(base + "?pack=p1", wait_until="networkidle"); pg.wait_for_timeout(300)
        if pg.query_selector(".sheet a.open") is None or pg.query_selector(".sheet a[href$='.apk']") is not None:
            failures.append("an iPhone is offered the Android download, or has no Open button")
        ctx.close()
        check_pages(browser, route, base, failures)
        check_use(browser, route, base, failures)
        browser.close()
    # 0) The page asked the platform only for what the contract names
    outside = asked - set(CONTRACT["views"]) - set(CONTRACT["functions"])
    if outside or not asked: failures.append(f"asked for something the contract does not name: {sorted(outside)}")
    httpd.shutdown()
    hard = [e for e in errors if "favicon" not in e.lower() and "net::ERR_FAILED" not in e]  # the aborted report
    print("CONSOLE ERRORS:", hard if hard else "none")
    print("FAILURES:", failures if failures else "none")
    sys.exit(1 if (hard or failures) else 0)

main()
