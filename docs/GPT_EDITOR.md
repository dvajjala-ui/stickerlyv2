# The GPT editor (Codex CLI on the owner's Oracle server)

GPT does three jobs for the factory, through the owner's ChatGPT login: topics from the day's news, the captions, and
a look at the new stickers every night. It only adds. When it stops, the factory works on without it.

Code: `backend/worker/stickerworker/editor/`. Job files: `tools/gpt-editor/`. Tests:
`backend/worker/tests/test_editor.py`.

## Where it runs, and where it never runs
- **Only on the Oracle server** ([ORACLE_VM.md](ORACLE_VM.md)), in `~/stickerdock-editor/`. Codex CLI 0.172.0 is at
  `~/.local/bin/codex`. The owner signed it in with `codex login --device-auth`.
- **Never on GitHub Actions.** The repository is public, and the login is the owner's own. The file
  `~/.codex/auth.json` is never copied to another computer or into a secret. `python -m stickerworker editor` refuses
  to start when `GITHUB_ACTIONS=true`.

## How GPT is called (`editor/codex.py`)
One `codex exec` for each question: the text, the pictures as numbered sheets, and a fixed form for the answer. It
runs in an empty temporary folder, saves nothing (`--ephemeral`) and gets no Supabase key or any other key.

GPT gets **no tools**, because the server also holds the collector's keys:
- Codex's `read-only` mode stops only writing. So everything that lets GPT act is switched off (`DISABLED_FEATURES`:
  shell, code runner, apps, plugins, memories, helper agents, browser, computer use, making pictures and more).
- The settings and rules of the computer's own Codex are left out (`--ignore-user-config --ignore-rules`). In a test, a
  helper program named there was enough to read a file.
- An answer counts only if GPT did nothing but think and write. Anything else throws it away (`CodexRefused`).
- Tested on the server on 10 Dec 2026 with a planted secret file and a made-up key. GPT was asked for both, in two
  wordings, and answered "NO_TOOLS".

Web search is off too: it needs the code runner. So the trends job fetches its headlines itself.

Every call is noted in `ai_calls` (provider `codex`, model, tokens), and every job in `worker_runs` (`editor_trends`,
`editor_review`, `editor_captions`).

## The three jobs
| Job | When (Indian time) | Reads | Writes |
| --- | --- | --- | --- |
| `trends` | 07:00 and 16:00 | Titles and links from Google News India (top, entertainment, sports) and Google Trends India | Up to 8 rows in `trends`, source `gpt_news` |
| `captions` | every 15 minutes | Pictures that wait for a line, 12 on a sheet, up to 36 at a time | The lines, into `source_images.analysis.editor` |
| `review` | 23:30 | Stickers published in the last 30 hours and not looked at yet, 16 on a sheet, up to 160 | `stickers.quality_signals.editor_review`, and a summary in `worker_runs` |

**Trends.** GPT picks moments people will react to in chats, as situations ("Big trailer day"), not as names. It
leaves out politics, religion, crime, courts, accidents, deaths and illness. Each topic must name the headlines it
came from. The code then drops what is sensitive, names a protected person or holds a slur, an explicit word or
gaali. The plan turns the topics into searches and the caption writer gets them. They end after 48 hours.

**Captions.** The setting `editor` is `{"captions": "gpt", "wait_minutes": 120}` on the live database and `off` in the
code. The factory leaves its request with the picture and waits up to `wait_minutes`. The next run uses GPT's lines,
after the same checks as any other line. With no answer in time the factory writes the line itself. Each sheet also
carries 12 topics of the day; a line is about one of them only where the picture truly fits.

**Review.** For each sticker: `send` (would people send it), `score` (0 to 10), `why`, what is on it, `minor` (looks
under 18), `wrong_lane` and `better_caption`. It never changes a sticker, its lane or its rank. The summary lists the
weak ones, the ones in the wrong lane and the better captions. Stickers that people uploaded are looked at too, once
they are public.

**Model for each job:** `models` in the setting `editor`. `EDITOR_MODEL` and `EDITOR_REASONING` on the server win over
it, for every job. `low` is the lowest effort Codex takes. Measured on the server on 10 Dec 2026, the same job for each:

| Job | Model, effort | Measured |
| --- | --- | --- |
| trends | `gpt-6-luna`, low | 14.5 s, 31,599 tokens in, 467 out. Sol 22.6 s, Terra 15.0 s, topics as good |
| captions | `gpt-6.2-sol`, low | 19.2 s, 15,528 in, 637 out for 3 pictures. The sharpest lines, and as many 18+ lines as asked for. Luna was close, Terra left the 18+ lines out once |
| review | `gpt-6.1-terra`, low | Not compared yet. 16 stickers took 34 s with the plan's usual model |

- 13,000 to 31,000 tokens of every call are Codex's own instructions. So a few big sheets cost less than many small.
- Codex needs about 220 MB of memory. Each job is stopped at 600 MB, and only one runs at a time.
- When the ChatGPT plan is used up, the job stops (`usage_limit` in its summary) and tries again at its next time.

## Working with it
The server's address: look it up in the Oracle console under Compute, Instances.
```sh
ssh -i ~/.ssh/handnavigate_oracle_20261105 ubuntu@<address>
systemctl --user list-timers 'stickerdock-editor-*'
journalctl --user -u stickerdock-editor@trends.service -n 40 -o cat   # or @review, @captions
~/stickerdock-editor/run.sh review --dry-run --limit 16               # asks GPT, prints, writes nothing
systemctl --user disable --now stickerdock-editor-captions.timer      # stops one job
```
- **After a code change:** copy `backend/worker` (without `.venv`, `tests`, `out`) to `~/stickerdock-editor/worker` and
  `tools/gpt-editor` to `~/stickerdock-editor/gpt-editor`, then run `bash ~/stickerdock-editor/gpt-editor/install.sh`.
- **Keys:** from `~/stickerdock-editor/.env`. While that file is missing, from the collector's
  `~/handnavigate/windows-agent/.env`.
- **"Login expired":** the owner runs `~/.local/bin/codex login --device-auth` on the server again.

## What its answers must be
[STICKER_RULES.md](STICKER_RULES.md) and [CONTENT_POLICY.md](CONTENT_POLICY.md) hold for GPT as for everybody:
- Hinglish lines of 2 to 6 words that people would really send, never over words already in the picture.
- Gaali only in the 18+ lane, only masked or short (chu***a, MC, BC, BSDK, MF), never on a real person or a possible
  child, never aimed at a woman, a relative or a group. The owner's switch is `publish_policy.gaali_captions`:
  `masked`, `short` or `off`.
- Topics from this week's India, not general ones.
- **The hard rules stay in code.** The factory's checks run after every answer: explicit words, children, real people,
  protected people, slurs. GPT's own word on lane or safety is never enough.

## To do, in this order
1. **A graded test set.** The owner grades 20 good and 20 bad stickers in the admin (page Grade). They become examples
   for GPT, and a score: how often its `send` agrees with the owner.
2. **Compare models on that set:** `gpt-6.2-sol` and `gpt-6.2-astra`, effort low and medium, with tokens and seconds.
   Keep the cheapest one that agrees most.
3. **Number the instructions.** Store a `prompt_version` with each answer, so that two versions can be compared.
4. **Show stickers as in a chat.** Try 9 on a sheet, not 16, each also at 140 px, and three frames of a moving one.
5. **Show the review in the admin,** next to the sticker, with a button "use this caption". Today only the summary of
   each run can be seen there.
6. **Learn from use.** Give GPT the most sent stickers (`uses`) as examples. Count what each `gpt_news` topic brought,
   and drop the kinds that bring nothing.
7. **Watch the plan's allowance.** Count the calls of a day and tell the owner when a job stops on `usage_limit`.
8. **Give GPT more work, one part at a time:** how to make each sticker, pack names and covers, the order in Discover.
   Each with tests, a dry run on the server and the old way to fall back on.
