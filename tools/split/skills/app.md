---
name: backend
description: How the backend behind the app works, in short. Use only for a task that touches the network - Discover, reports, likes, sync, backup or sending stickers in.
---
# The backend, as far as the app needs it

**Stack:** a hosted Supabase project. Postgres read as REST (`/rest/v1`), functions called as `/rest/v1/rpc/<name>`, sign-in (`/auth/v1`) and file
storage (`/storage/v1`). The app talks to it with plain HTTPS and the public key. There is no server of our own to deploy or debug here.

**What it answers** is all in `contracts/catalogue.json` (public) and `contracts/account.json` (one person's own data).

## How things happen
- **Discover:** a sticker or pack appears once it is published and disappears when it is hidden or taken down. A saved copy on the
  phone stays the person's own. Pictures come from the public `stickers` bucket at `file_path`; `sha256` tells if the person has one already.
- **Reports:** `report_content` is sent once, never repeated by itself; if it fails, say so. Reports from enough different people hide an item.
- **Likes, sync, backup, sending in:** the phone signs in without a name or email (sending in: or by email code), then calls `account.json`'s actions.
- **A sticker somebody sends in** is not public at once. It is checked elsewhere, some hours later. `my_submissions` says how it went. The app
  shows that answer and never predicts it.

## When it goes wrong
- No network: everything except Discover, sync, online backup and sending stickers in keeps working.
- 401 or an expired sign-in: renew once, then say so. 429 or 5xx: keep what the person did and try again later.
- An unknown field or value: ignore it. A missing optional field: show the sticker without it.

## If the app needs something new
Write down the field or action, its type and why, as a change to the contract. It is added there first. Don't work around it by reading a table
or by guessing how stickers are made.
