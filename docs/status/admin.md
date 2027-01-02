# The admin: what works, what is open

The newest fact wins: correct a line instead of adding one below it.

## Works
- **2 Jan 2027: where a sticker comes from, and stopping a sender** (task 47). Stickers has a filter "Where from" and a label; one that a person sent in has "Stop this person", which asks first and can
  be undone. Their public stickers stay. 347 tests, style check and build; tried with made-up data at 360 px and normal width. A real sender was not stopped. The same change is on `main` of `stickerdock-admin`.
- **30 Dec, live on GitHub Pages** (`e537167`): Reports shows the time left and four answers, and a pack has "Remove everywhere" beside every sticker. Opened signed in: Reports
  and one pack, no error. Nothing was pressed; one real report from start to end is still to do. The database part, `20261230000001`, is live too.
- 25 Dec: 312 tests, type check, style check and build. A click on a field's title no longer presses its first button.
- 24 Dec: 13 pages at 13 screen sizes with made-up data, and every page opened on the live site while signed in.
- 9 Dec: only admins get in, and only people in the table `admins` are admins. Before that day anybody could write.

## Open
- **Public pack removal, community filter and editorial channels.** The pack editor has a confirmed action for one member.
  Packs can be filtered by who published them. Upload packs can create and choose a StickerDock channel. Admin tests, lint,
  type check and the production build passed. Their database changes are live since 30 Dec. Signed in, Upload packs, Packs and
  Reports load without a failed request. Neither button has been pressed on the live page.
- **Grade 20 good and 20 bad stickers** (owner, Grade page). They teach the sticker judge, which has never run.
- **Is everything running?** Overview warns in amber when no picture was collected for 36 hours or no pack came out for 48, with a link to look
  (31 Dec, `lib/health.test.ts`; only tested with made-up data, not live). Still open: nothing sends a message when something stops.
- "Start fresh" removes stickers but leaves their files in storage: the database has no rule that lets an admin delete them.
- Replace direct table writes with named actions, page by page: publish, hide and delete first (`tables_used_directly` in
  `contracts/admin-actions.json`).
- Long lists are read page by page with an offset, which skips or repeats rows while new ones arrive.
- Not shown: the daily review GPT writes, and which admin uploaded a pack.
- **"Take down" on an open sticker acts at once and for good**, with "Copyright" already chosen; it does not ask first.
- The rows `metadata`, `embeddings`, `editor`, `cloud_backup` and `harvest.stock` can't be seen or changed here, and the reactions of a themed pack
  can only be seen, not entered.
- Texts that are outdated or break the word rules: Focused creation shows a command. (The ones on Reports, Collect, Overview and the `replaced:`
  hide reason were corrected on 31 Dec, not live yet.)
- No page to ask for a pack drawn by AI. The factory can draw one; it is switched off.
