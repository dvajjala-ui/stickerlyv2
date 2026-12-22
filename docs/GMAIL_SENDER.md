# Sign-in codes from your own Gmail

Supabase's built-in mailer sends 2 emails an hour, and its email has a link where the app asks for a code. This
replaces it with a Google Apps Script in the owner's Google account.

1. The app or admin asks Supabase for a code.
2. Supabase Auth calls `public.send_auth_email` (migration `20261223000004`), which signs the address and code.
3. pg_net posts that to the script (`tools/gmail-sender/Code.gs`), which checks the signature and sends the email.

No Gmail password is stored. The script can only send email; it cannot read the mailbox. Limits: 30 an hour and 90 a
day (a personal Gmail allows 100). The code is sent alone, with no link.

## Set up (owner: steps 2 to 4, about 3 minutes)

1. `backend/worker/.venv/Scripts/python tools/gmail-sender/setup.py prepare` writes `tools/gmail-sender/ready/Code.gs`.
   It holds the signing secret: never commit or share it.
2. Signed in to the Gmail that should send the codes, open https://script.google.com, make a **New project**, and
   replace everything in it with that file. Save.
3. Choose **authorise** in the function list, press **Run**, and allow "Send email as you". Google warns that the app
   is unverified because it is your own: **Advanced**, then **Go to (project name)**.
4. **Deploy → New deployment → Web app**, Execute as **Me**, Who has access **Anyone**, **Deploy**. Copy the address
   ending in `/exec`. "Anyone" is needed because Supabase has no Google account; the signature keeps others out.
5. Apply the migration (`python -m stickerworker migrate`), then `setup.py connect <address>`.
6. Supabase → Authentication → Hooks → **Send Email** → Postgres → `public.send_auth_email`. **Do this last:** from
   then on every sign-in email, the admin's too, goes through the script.

## If codes stop arriving

- `setup.py check <address>` asks the script how many emails it has left today.
- A send that fails inside Google is not reported to the app: Google answers 302 either way. Look in the script's
  **Executions** list.
- To go back to Supabase's mailer, turn the hook off. If the admin's session has ended, do that from the dashboard.
