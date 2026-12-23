-- A limit on the `telegram-pack` Edge Function (paste a Telegram link, the pack comes into the phone's own library).
-- The app's key is public, so without one anybody could use the owner's Telegram bot and the project's traffic freely.
--
-- One pack of 120 stickers is 121 requests. An address may make 1500 an hour (many Indian phones share one address
-- behind their network), and everybody together 15000. Like reporter_key and sticker_uses this keeps a hash of the
-- address that changes every day, never the address, and rows are deleted after a day. What was asked for is not kept.

create table if not exists public.telegram_requests (
  hour timestamptz not null,
  who text not null,   -- the hash, or 'all' for everybody together
  n integer not null default 1,
  primary key (hour, who)
);
alter table public.telegram_requests enable row level security;
-- No policies and no grants: only the function below reads or writes it.
revoke all on public.telegram_requests from public, anon, authenticated;

-- Counts one request and says whether it may go on. Called by the Edge Function with the service key only: a phone
-- that could call it could use up somebody else's hour.
create or replace function public.take_telegram_request(p_address text)
returns boolean
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  this_hour timestamptz := date_trunc('hour', now());
  key text;
  mine integer;
  everyone integer;
begin
  key := encode(sha256(convert_to((select s.salt from public.moderation_secret s where s.id) || '|telegram|'
    || current_date::text || '|' || lower(coalesce(nullif(trim(p_address), ''), 'unknown')), 'UTF8')), 'hex');
  insert into public.telegram_requests as t (hour, who) values (this_hour, key)
    on conflict (hour, who) do update set n = t.n + 1 returning t.n into mine;
  if mine > 1500 then
    return false; -- not counted for everybody: one address must not use up everybody's hour
  end if;
  if mine = 1 then
    delete from public.telegram_requests where hour < now() - interval '1 day';
  end if;
  insert into public.telegram_requests as t (hour, who) values (this_hour, 'all')
    on conflict (hour, who) do update set n = t.n + 1 returning t.n into everyone;
  return everyone <= 15000;
end $$;
revoke all on function public.take_telegram_request(text) from public, anon, authenticated;
grant execute on function public.take_telegram_request(text) to service_role;
