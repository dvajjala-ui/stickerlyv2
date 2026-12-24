# Sign-in codes from your own Gmail

Supabase's built-in mailer sends 2 emails an hour, and its email has a link where the app asks for a code. This
replaces it with a Google Apps Script in the owner's Google account.

1. The app or admin asks Supabase for a code.
2. Supabase Auth calls `public.send_auth_email` (migration `20261223000004`), which signs the address and code.
3. pg_net posts that to the script (`tools/gmail-sender/Code.gs`), which checks the signature and sends the email.

No Gmail password is stored. The script can only send email; it cannot read the mailbox. Limits: 30 an hour and 90 a
day (a personal Gmail allows 100). The code is sent alone, with no link.

## Set up

1. Signed in to the Gmail that should send the codes, open https://script.google.com, make a **New project**, and
   replace everything in it with `tools/gmail-sender/Code.gs`. Save. The code holds no secret.
2. **Deploy → New deployment → Web app**, Execute as **Me**, Who has access **Anyone**, **Deploy**, and allow "Send
   email as you". Google warns that the app is unverified because it is your own: **Advanced**, then **Go to (project
   name)**. "Anyone" is needed because Supabase has no Google account; the signature keeps others out.
3. Apply the migration (`python backend/supabase/migrate.py`), then straight away `setup.py connect <address>` with the
   address ending in `/exec`. It makes the signing key, gives it to the script once and saves both in Vault. If it
   says the check failed with `signature`, somebody else claimed the script first: delete it and start again.
4. Supabase → Authentication → Hooks → **Send Email** → Postgres → `public.send_auth_email`. **Do this last:** from
   then on every sign-in email, the admin's too, goes through the script.
5. Supabase → Authentication → Rate Limits → emails: **30** an hour. Its default of 2 also applies to our sender (seen
   live: the third email was refused with 429 until this was raised).

## If codes stop arriving

- `setup.py check <address>` asks the script how many emails it has left today.
- A send that fails inside Google is not reported to the app: Google answers 302 either way. Look in the script's
  **Executions** list.
- To go back to Supabase's mailer, turn the hook off. If the admin's session has ended, do that from the dashboard.
