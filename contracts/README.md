# Contracts

What passes between StickerDock's services. A service knows its own code and these files, and nothing else about the others.

| File | Between | Says |
|---|---|---|
| `catalogue.json` | database → app, website | Every field and call for published stickers and packs |
| `catalogue.sample.json` | the same | Invented rows in that shape, to run and test without the live system |
| `account.json` | app ↔ database | A person's own likes, sync, backup and submitted stickers |
| `intake.json` | collector → backend → factory | What a collected picture must bring with it |
| `admin-actions.json` | admin → database | Named admin actions, and the tables the admin still uses directly |
| `RULES.md` | everyone | The content and safety rules every service keeps |

A repository may hold only the files it needs. The backend is not live yet, so today the collector writes into the database itself.

**The database service owns this folder, and the backend owns `intake.json`.** To change something: first in the owner's repository, with
its tests; then in the services that use it. Adding a field or a call is safe. Removing or renaming one breaks app versions people already
have, so add the new one beside it instead.

Each service has a test that fails when it and its contract disagree: database `public-access.test.mjs`, backend `intake-contract.test.mjs`,
app `ContractTest.kt`, website `smoke.py`, admin `contract.test.ts`, factory `test_contract.py`.
