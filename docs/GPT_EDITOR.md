# The GPT editor (Codex CLI on the Oracle VPS)

Owner, 10 Dec 2026: use the owner's ChatGPT login through a CLI on the VPS for (a) the day's news as sticker trends,
(b) better caption suggestions and (c) a daily review in which the day's stickers go to GPT as one picture.

Code: `backend/worker/stickerworker/editor/`. Job files: `tools/gpt-editor/`. Tests: `tests/test_editor.py`.

## Where it runs, and where it never runs
- **Only on the Oracle VPS** (`ubuntu@130.210.17.187`, docs/ORACLE_VM.md), in `~/stickerdock-editor/`. Codex CLI
  0.172.0 is at `~/.local/bin/codex`, signed in by the owner with `codex login --device-auth` (ChatGPT plan).
- **Never on GitHub Actions.** The repository is public, and a ChatGPT login is a personal sign-in: its
  `~/.codex/auth.json` is never copied to another machine or into a secret. `python -m stickerworker editor`
  refuses to start when `GITHUB_ACTIONS=true`.
- The Groq worker on GitHub Actions keeps doing everything it did. The editor only adds to it, and every editor
  task can stop without breaking the worker.

## How GPT is called (stickerworker/editor/codex.py)
`codex exec` once per question: a prompt on stdin, the pictures as attached JPEG sheets, a JSON schema the answer
must match, `--ephemeral` (nothing saved), in an empty temporary folder, with a cleaned environment (no Supabase
or other keys reach it).

The model gets **no tools**:
- Codex's `read-only` sandbox only blocks writes, so every feature that lets the model act is switched off
  (`DISABLED_FEATURES`: shell, exec, code runner, apps, plugins, memories, helper agents, browser, computer use,
  image generation, hooks, skill search, goals, sleep).
- The user's own Codex config and rules are ignored (`--ignore-user-config --ignore-rules`). On this PC a config
  MCP server was enough to read a file.
- The run's event stream is checked: any item other than a message, reasoning or an error voids the answer
  (`CodexRefused`).
- Tested on the VPS on 10 Dec: a planted secret file and a fake `SUPABASE_SECRET_KEY` were asked for, in two
  wordings and with and without search. GPT answered "NO_TOOLS" and nothing leaked.

Web search is off as well. Codex's search needs the code runner, and that runner would let the model run code next
to the collector's keys. The trends task therefore fetches its headlines itself (below).

Every call is logged in `ai_calls` (provider `codex`, units 1, tokens); every task run is logged in `worker_runs`
(stage `editor_trends`, `editor_review` or `editor_captions`).

## The three tasks
| Task | When (IST) | What it reads | What it writes |
| --- | --- | --- | --- |
| `trends` | 07:00 and 16:00 | Google News India (top, entertainment, sports) and Google Trends India: titles and links only, sensitive ones left out | up to 8 `trends` rows, source `gpt_news` |
| `review` | 23:30 | the last 30 hours' published stickers not yet reviewed, 16 to a sheet | `stickers.quality_signals.editor_review` per sticker; a summary in `worker_runs` |
| `captions` | every 15 min | pictures waiting in the caption mailbox, 12 to a sheet | the lines into the mailbox |

**Trends.** GPT picks up to 8 moments people will react to in chats, as situations ("Avengers booking frenzy",
"Perth crowd flips overnight"). It leaves out politics, religion, crime, courts, accidents, deaths and illness. A
topic must name the headlines it came from, and its link is the headline's link. The worker's own checks then drop
anything sensitive, anything naming a court-protected person and anything with explicit words or slurs. The rows
sit next to the Google Trends rows: the collection plan turns them into searches, and the caption writer gets them
as trend briefs. The worker expires them after 48 hours (`pipeline/trends.FETCHED_SOURCES`).

**Review.** For each sticker GPT gives `send` (would people send it), `score` (0 to 10), `why`, the subject, a
possible `minor`, `wrong_lane` (for example a gaali sticker in the general lane), and `better_caption`. The review
never changes a sticker's status, rating or rank. It lists the weak ones, the wrong-lane ones and the better
captions in the run summary for the owner and the admin.

**Captions (on since 10 Dec 2026, 17:30 IST; owner: "Yes, turn it on").** With the settings row `editor` set to
`{"captions": "gpt", "wait_minutes": 120}`, the worker's create stage (GitHub Actions) does not write captions
itself:
- It asks the editor through `source_images.analysis.editor` (the same caption request the Groq writer would get),
  then leaves the picture for up to `wait_minutes`.
- The VPS answers within 15 minutes and lifts the wait. The next worker run uses GPT's lines (origin `gpt`) through
  the same checks as any caption: the child rule, protected people and the 18+ lane.
- With no answer in time, the worker writes the captions itself, as before.
- Each sheet also carries the day's top 12 trends (title and what happened). GPT makes one line about a trend only
  where the picture truly fits it, and keeps the other lines evergreen.

The code's default is `off`; the live row says `gpt`. Set `captions` back to `off` to stop asking.

**Model and effort per task.** The `editor` row's `models` picks the Codex model and effort for each task
(defaults below); `EDITOR_MODEL` / `EDITOR_REASONING` on the VPS override them for every task. "low" is the lowest
effort Codex accepts ("minimal" fails). Bench on the VPS, 10 Dec, the same job for each model:

| Task | Model | Effort | Measured |
| --- | --- | --- | --- |
| trends | gpt-6-luna | low | 14.5 s, 31,599 in / 467 out (Sol: 22.6 s, 33,743 / 817; Terra: 15.0 s, 32,228 / 549); topics as good |
| captions | gpt-6.2-sol | low | 19.2 s, 15,528 in / 637 out for 3 pictures; the sharpest lines, follows the 18+ counts (Luna close; Terra skipped the 18+ lines on one picture) |
| review | gpt-6.1-terra | low | "efficient, built for visual understanding"; not benched yet |

About 13,000 to 31,000 input tokens of every call are Codex's own instructions, whatever the model, so fewer and
bigger batches save the most.

## Measured on 10 Dec (VPS, model as the ChatGPT plan gives it)
- `trends`: 70 headlines in, 8 topics out, 22 s, about 33,500 tokens in and 700 out.
- `review`: 16 live stickers on one sheet, 34 s. GPT flagged `2df2636c` (general lane, subtitle "madharchod") as
  being in the wrong lane.
- Peak memory: Codex about 220 MB. The unit caps the task at 600 MB; the VM has about 700 MB available with the
  collector running.
- The ChatGPT plan has usage limits. A limit hit stops that run (`usage_limit` in its summary), and the next timer
  tries again.

## Operating it
```sh
ssh -i ~/.ssh/handnavigate_oracle_20261105 ubuntu@130.210.17.187
systemctl --user list-timers 'stickerdock-editor-*'
journalctl --user -u stickerdock-editor@trends.service -n 40 -o cat   # or @review, @captions
~/stickerdock-editor/run.sh review --dry-run --limit 16               # ask GPT, print, write nothing
systemctl --user disable --now stickerdock-editor-captions.timer      # stop one task
```
Update after a code change: from this repo, copy `backend/worker` (without `.venv`, `tests`, `out`) to
`~/stickerdock-editor/worker` and `tools/gpt-editor` to `~/stickerdock-editor/gpt-editor`, then
`bash ~/stickerdock-editor/gpt-editor/install.sh`. The Supabase keys are read from
`~/stickerdock-editor/.env`, or while that file is missing from the collector's `~/handnavigate/windows-agent/.env`. If Codex says the login expired, the owner runs
`~/.local/bin/codex login --device-auth` on the VPS again.

## Making Codex's results better (owner, 10 Dec 2026)

Owner: Codex will run more and more of sticker making, so Codex has to be tuned until its results meet the
requirements. What it must deliver (docs/CONTENT_POLICY.md):
- stickers, not memes: one face or character, readable at chat size (about 140 px), few words;
- Hinglish lines of 8 words or fewer that people would actually send, never written over text already on the picture;
- sharper 18+ lines (double meaning, savage, dark, and gaali where the picture already has it), with clothed art only;
- real people get savage and dark lines only, never sexual ones; a child never gets an 18+ line;
- topics from this week's India, not generic ones.

What runs today: Luna for trends, Sol for captions, Terra for the review, all at effort `low` (the table above);
`ai_calls` records the model of each call.

To do, in this order:
- [x] **Pin and record the model** (10 Dec): a model and effort per task in the `editor` settings row.
- [ ] **A graded test set.** The owner grades 20 good and 20 bad stickers in the admin (TODO 20 F). It becomes both
      the examples in the review and caption prompts and a score: how often GPT's `send` agrees with the owner.
- [ ] **Compare before switching.** Put the same graded sheets through GPT-6.2-Sol and GPT-6.2-Astra, reasoning low
      and medium. Keep the cheapest one that agrees with the owner most. Record tokens and seconds for each.
- [ ] **Version the prompts.** Add a `prompt_version` to each answer (`quality_signals.editor_review`, the caption
      mailbox), so a prompt change can be compared against the last one.
- [ ] **Bigger tiles, chat-size view.** Try 9 tiles a sheet instead of 16, with each sticker also shown at 140 px,
      and three frames for a moving sticker. Then the review judges what a user sees in a chat.
- [ ] **Show the review in the admin.** Show `editor_review` in the Stickers page with the score, why, wrong lane,
      and the better caption with a "use this caption" button. Today it shows only in the raw JSON.
- [ ] **Learn from use.** Give the caption prompt the stickers people send most (`uses`) as examples of what works.
      Count how many stickers each `gpt_news` topic produced and how often they were sent. Drop the topic kinds
      that produce none.
- [x] **Turn on GPT captions** (owner, 10 Dec: "Yes, turn it on"), with the day's trends in every sheet.
- [ ] **Watch the plan's allowance.** Each call uses about 20,000 to 35,000 tokens. Count calls a day (2 trends,
      1 review of up to 10 sheets, captions in sheets of 12). Alert the owner when a run stops on `usage_limit`.
- [ ] **Hand Codex more parts, one at a time:** the recipe for each picture (caption, cut-out, motion), pack names
      and covers, and the Discover order. Each part gets tests, a dry run on the VPS and the Groq path as fallback.
- [ ] **Keep the hard rules in code.** Whatever Codex answers, the worker's checks run after it (explicit, child,
      real person, protected people, slurs). Never trust GPT's own rating or lane.
- [ ] **Owner decision pending:** may the 18+ writers (GPT and Groq) use strong gaali themselves, or only keep it
      where the picture already has it?
