# The admin: what works, what is open

The newest fact wins: correct a line instead of adding one below it.

## Works
- **30 Dec, live on GitHub Pages** (`e537167`): Reports shows the time left and four answers, and a pack has "Remove everywhere" beside every sticker. Opened signed in: Reports
  and one pack, no error. Nothing was pressed; one real report from start to end is still to do. The database part, `20261230000001`, is live too.
- 25 Dec: 312 tests, type check, style check and build. A click on a field's title no longer presses its first button.
- 24 Dec: 13 pages at 13 screen sizes with made-up data, and every page opened on the live site while signed in.
- 9 Dec: only admins get in, and only people in the table `admins` are admins. Before that day anybody could write.

## Open
- **"Remove from public pack" and the channel buttons fail on the live admin** until the database has `20261229000001` to `3` (not live on 30 Dec; the owner's yes).
- **Public pack removal, community filter and editorial channels.** The pack editor has a confirmed action for one member.
  Packs can be filtered by who published them. Upload packs can create and choose a StickerDock channel. Admin tests, lint,
  type check and the production build passed. The new database changes are open on the live project.
- **Grade 20 good and 20 bad stickers** (owner, Grade page). They teach the sticker judge, which has never run.
- **Is everything running?** Overview shows the last factory runs, but not that collecting stopped (warn after 36 hours) or that no pack came out
  (after 48). Nothing sends a message when something stops. Rule: plain words, green or amber, and the one thing to do. No logs, no code.
- "Start fresh" removes stickers but leaves their files in storage: the database has no rule that lets an admin delete them.
- Replace direct table writes with named actions, page by page: publish, hide and delete first (`tables_used_directly` in
  `contracts/admin-actions.json`).
- Long lists are read page by page with an offset, which skips or repeats rows while new ones arrive.
- Not shown: the daily review GPT writes, and which admin uploaded a pack.
- **A click on the "Providers" title on Collect still switches the first provider on or off** (the Field there wraps checkboxes, which the fix of
  25 Dec did not cover): the Works line above does not hold everywhere.
- **"Take down" on an open sticker acts at once and for good**, with "Copyright" already chosen; it does not ask first.
- The rows `metadata`, `embeddings`, `editor`, `cloud_backup` and `harvest.stock` can't be seen or changed here, and the reactions of a themed pack
  can only be seen, not entered.
- Texts that are outdated or break the word rules: Focused creation shows a command, Reports says people report "in the app" only, Collect says
  HandNavigate runs on the PC and to keep the plan off (it runs on the server, on), Overview shows "technical detail", a `replaced:` hide reason has no plain words.
- No page to ask for a pack drawn by AI. The factory can draw one; it is switched off.
