-- Sign-in codes go out through the owner's own Gmail (owner, 23 Dec: "work on the script for auto gmail sending").
-- Supabase Auth calls this function instead of its mailer once Authentication > Hooks > Send Email points at it;
-- until then nothing uses it. It signs { to, code } and posts it to tools/gmail-sender/Code.gs, a Google Apps Script
-- web app that sends the email. The script's address and the signing secret live in Vault, never in Git.
-- pg_net posts after the transaction commits, so a slow Google reply never holds up a sign-in.
do $$ begin
  if exists (select 1 from pg_available_extensions where name = 'pg_net') then
    create extension if not exists pg_net;
  end if;
end $$;

-- One row per email, for the caps below. No address and no code is kept.
create table public.auth_email_sends (
  id bigint generated always as identity primary key,
  sent_at timestamptz not null default now(),
  request_id bigint
);
create index auth_email_sends_by_time on public.auth_email_sends(sent_at);
alter table public.auth_email_sends enable row level security;
revoke all on public.auth_email_sends from public, anon, authenticated;
grant select on public.auth_email_sends to service_role;

create function public.send_auth_email(event jsonb) returns jsonb
language plpgsql security definer set search_path = pg_catalog, extensions, public, pg_temp as $$
declare
  recipient text := event #>> '{user,email}';
  code text := event #>> '{email_data,token}';
  action text := event #>> '{email_data,email_action_type}';
  target text;
  secret text;
  payload text;
  request bigint;
begin
  -- Changing an address needs two different codes to two addresses. Nothing here uses it, so refuse it.
  if action is null or action not in ('signup', 'magiclink', 'recovery', 'invite', 'reauthentication') then
    return jsonb_build_object('error', jsonb_build_object('http_code', 400, 'message', 'This email is not supported.'));
  end if;
  if recipient is null or code is null or code !~ '^[0-9]{6,10}$' then
    return jsonb_build_object('error', jsonb_build_object('http_code', 400, 'message', 'No code to send.'));
  end if;
  select decrypted_secret into target from vault.decrypted_secrets where name = 'gmail_sender_url';
  select decrypted_secret into secret from vault.decrypted_secrets where name = 'gmail_sender_secret';
  if target is null or target !~ '^https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec$' or length(secret) < 32
     or secret is null then
    return jsonb_build_object('error', jsonb_build_object('http_code', 503, 'message', 'Sign-in email is not set up.'));
  end if;

  -- A personal Gmail may send to 100 people a day; stop before Google does, and slow a flood down.
  perform pg_advisory_xact_lock(hashtextextended('auth_email_sends', 0));
  delete from public.auth_email_sends where sent_at < now() - interval '7 days';
  if (select count(*) from public.auth_email_sends where sent_at > now() - interval '1 hour') >= 30
     or (select count(*) from public.auth_email_sends where sent_at > now() - interval '24 hours') >= 90 then
    return jsonb_build_object('error', jsonb_build_object('http_code', 429, 'message', 'Too many sign-in emails. Try again later.'));
  end if;

  payload := jsonb_build_object('to', recipient, 'code', code, 'at', floor(extract(epoch from clock_timestamp())),
                                'id', gen_random_uuid())::text;
  select net.http_post(
    url := target,
    body := jsonb_build_object('payload', payload,
      'sig', encode(hmac(convert_to(payload, 'UTF8'), convert_to(secret, 'UTF8'), 'sha256'), 'hex')),
    timeout_milliseconds := 20000
  ) into request;
  insert into public.auth_email_sends(request_id) values (request);
  return '{}'::jsonb;
end $$;
revoke all on function public.send_auth_email(jsonb) from public, anon, authenticated, service_role;
do $$ begin
  if exists (select 1 from pg_roles where rolname = 'supabase_auth_admin') then
    grant usage on schema public to supabase_auth_admin;
    grant execute on function public.send_auth_email(jsonb) to supabase_auth_admin;
  end if;
end $$;
