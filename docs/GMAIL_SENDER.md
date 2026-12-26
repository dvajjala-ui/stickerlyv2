# Sign-in codes from your own Gmail

Supabase's built-in mailer sends 2 emails an hour (Dec 2026), and its email has a link where the app and the admin ask
for a code. So a Google Apps Script in the owner's Google account sends the codes, live since 23 Dec 2026.

1. The app or admin asks Supabase for a code.
2. Supabase Auth calls `public.send_auth_email` (migration `20261223000004`), which signs the address and code.
3. pg_net posts that to the script (`tools/gmail-sender/Code.gs`), which checks the signature and sends the email.

No Gmail password is stored. The script can only send email; it cannot read the mailbox. Limits: 30 an hour and 90 a
day (a personal Gmail allows 100, Dec 2026). The code is sent alone, with no link.

## Set up

The live project is set up. This is for another Google account or a new project.

1. Signed in to the Gmail that should send the codes, open https://script.google.com, make a **New project**, and
   replace everything in it with `tools/gmail-sender/Code.gs`. Save. The code holds no secret.
2. **Deploy → New deployment → Web app**, Execute as **Me**, Who has access **Anyone**, **Deploy**, and allow "Send
   email as you". Google warns that the app is unverified because it is your own: **Advanced**, then **Go to (project
   name)**. "Anyone" is needed because Supabase has no Google account; the signature keeps others out.
3. Apply the migrations (`python backend/supabase/migrate.py`), then straight away
   `python tools/gmail-sender/setup.py connect <address>`, with the address ending in `/exec`. It makes the signing
   key, gives it to the script once and checks it. If it says `signature`, somebody else claimed the script first:
   delete it and start again.
4. **The same command should save both in Vault, but stops with an error** (25 Dec 2026). Do it in Supabase's SQL
   editor, for `gmail_sender_url` (the address) and `gmail_sender_secret` (the key, in
   `tools/gmail-sender/ready/secret.txt`), and delete the queries afterwards. A new name:
   `select vault.create_secret('<value>', '<name>');`. A name that exists:
   `select vault.update_secret(id, '<value>') from vault.secrets where name = '<name>';`
5. Supabase → Authentication → Hooks → **Send Email** → Postgres → `public.send_auth_email`. **Only after step 4:**
   from then on every sign-in email, the admin's too, goes through the script.
6. Supabase → Authentication → Rate Limits → emails: **30** an hour. Its default of 2 also applies to our sender: on
   23 Dec 2026 the third email was refused with 429.

## If codes stop arriving

- `python tools/gmail-sender/setup.py check <address>` asks the script how many emails it has left today. It needs the
  key in `tools/gmail-sender/ready/`, which is not in Git. Without that file the command makes a new, wrong key and the script
  answers `signature`. Put the right key back (Supabase Vault, `gmail_sender_secret`) into `secret.txt` in that folder; do not delete the script.
- A send that fails inside Google is not reported to the app: Google answers 302 either way. Look in the script's
  **Executions** list.
- To go back to Supabase's mailer, turn the hook off in Supabase.
