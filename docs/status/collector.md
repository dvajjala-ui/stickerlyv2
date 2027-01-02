# The collector and its server: what works, what is open

The newest fact wins: correct a line instead of adding one below it. The code is in its own repository, `handNavigation`; the server is described in
[ORACLE_VM.md](../ORACLE_VM.md).

## Works
- Two jobs a day, 09:00 and 10:45 Indian time, 20 pictures each from Pinterest on a random proven topic. Last seen running: 25 Dec, 05:15 UTC.
- 9 Dec: on the GIF topics it brings the moving file of a pin (GIF or MP4).
- 25 Dec: it reads the factory's copy of a picture when its own is gone. Tested, not yet on the server.
- 10 Dec: on the same server, GPT finds news topics twice a day, writes captions and reviews the day's stickers.

## Open
- **The server's key file is missing on this PC** (owner): `handnavigate_oracle_20261105` belongs in `C:\Users\dvajj\.ssh`. Everything below that touches the
  server waits for it.
- **Verify the update on the server.** On 29 Dec a read-only count found 1,571 matching copies, 403 MB. The last collector write was at
  10:47 IST that day. The running version and fallback are still unverified, so the files stay in place. See [reference storage](../REFERENCE_STORAGE_PLAN.md).
- **Better topics.** The branch `stickerdock-topic-yield` (8 Dec) picks topics by how many of their pictures became stickers. It is not in `main`, and nobody knows
  whether the server runs it.
- **Nobody fetches the factory's orders.** The factory writes what it wants into `collection_queue` (88 waiting on 25 Dec). The collector's bridge can
  fetch jobs (`service/bridge.cjs`), but the server runs two fixed Pinterest jobs a day instead. Design: [HANDNAVIGATE_PLAN.md](../HANDNAVIGATE_PLAN.md).
- `deploy/free-vm/earn-topics.sh` on the server still checks four old photo topics. Use `tools/earn-sticker-topics.sh`.
- **Its own key.** It uses the database's server key, and the GPT editor on the same server reads that key from the collector's `.env`. The editor
  should get its own file and its own Linux user.
- A warning when Pinterest asks a person to sign in again, or when nothing was collected for 36 hours.
- The server's address changes when it is stopped and started: reserve it in the Oracle console. Oracle may stop a free server that sits idle for
  7 days; then press Start under Compute, Instances.
- Railway's `daily-collector` finds an empty queue and collects nothing. Switch it off?
- An old laptop as a second server is researched, nothing is done ([research/home-server-old-laptop.md](../research/home-server-old-laptop.md)).
