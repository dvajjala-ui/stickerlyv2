# Structure of the admin

A single page app that runs in the browser. No server of its own.

## Where things are
| Folder | What it does |
|---|---|
| `admin/src/pages/` | One file per page (below) |
| `admin/src/api/` | One file per kind of data. Each has a live version (`supabaseX`) and a made-up one (`demoX`); `index.ts` picks one at the start |
| `admin/src/api/demo/` | The made-up data for trying things out |
| `admin/src/lib/` | Rules without a screen: what may be published, pack rules, limits of settings, file checks, ZIP reading. Tests sit beside them |
| `admin/src/components/` | Parts used by several pages. `Layout.tsx` is the frame and the menu |
| `admin/src/styles.css` | The one stylesheet. The rules for sideways phones must stay last |
| `admin/README.md` | Every page and rule in detail |
| `docs/status/admin.md` | What works and what is open |
| `docs/CONTENT_POLICY.md` | What may never be published (a copy) |
| `contracts/admin-actions.json` | The actions and tables the panel may use |

## Pages
| Address | Page | For |
|---|---|---|
| `/` | Overview | What needs the owner, today's numbers, the last runs |
| `/sources` | Pictures | Pictures that came in |
| `/stickers`, `/grade` | Stickers, Grade | Look, edit, restore, take down; good or bad, one at a time |
| `/packs`, `/packs/:id` | Packs | Build and edit packs, look at packs people proposed |
| `/upload` | Upload packs | The owner's own packs and loose stickers |
| `/collect` | Collect | What to look for, how much a day |
| `/reports` | Reports | Restore, dismiss or take down |
| `/trends` | Trends | Topics of the day |
| `/settings` | Settings | Rules, limits, protected people |

## How a page works
Page → `api/` → the server, as the signed-in person → back through `lib/` for wording and rules → screen. A rule about what may be done belongs in `lib/`,
with a test, never in a page.

## Settings
`VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY` in `admin/.env.local`, both public. Without them the panel shows made-up data. Never put a server key here.

## Builds on GitHub
| File | When | Result |
|---|---|---|
| `admin.yml` | Every change to the code | Style check, tests, build |
| `pages.yml` | Every change to `main`, once `LIVE` is `on` | Publishes to GitHub Pages (free only for a public repository) |

A private repository can be hosted on Vercel: root directory `admin`, `vercel.json` is ready. The new address must be allowed in the sign-in settings.
