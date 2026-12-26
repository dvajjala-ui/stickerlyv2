# The backend: what works, what is open

The newest fact wins: correct a line instead of adding one below it.

## Works
- 25 Dec: 23 tests, 0 failed. `intake` checks its token, the size, the real file type, takedowns and copies.
- The function that read a pack from a Telegram link is gone (owner, 25 Dec). It was never live. Telegram's files still come in as a ZIP, in the app.

## Open
- **`intake` is not on the live system** (checked 25 Dec: not found). The collector writes with the server key instead. Putting it live needs
  `INTAKE_TOKEN` as a Supabase secret, a Supabase access token on the PC, and the owner's yes. Then the collector can get this token
  in place of the server key.
