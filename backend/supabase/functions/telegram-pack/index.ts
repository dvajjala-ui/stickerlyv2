// Supabase Edge Function: GET /functions/v1/telegram-pack?set=NAME          the pack's title and stickers
//                         GET /functions/v1/telegram-pack?set=NAME&file=ID  one of its stickers
//
// Lets the app bring a Telegram sticker pack into the person's own library. Telegram only gives files to a bot, and
// the bot's token must not be in the app, so this asks for it. The work is in ./lib.ts; see ./README.md.
//
// Env: TELEGRAM_BOT_TOKEN (set with `supabase secrets set`); SUPABASE_URL and the project's keys come from the platform.
// Never log the token, a key or an error from `fetch`: Telegram's addresses contain the token.

import { createHandler, publicKeys } from './lib.ts';

const env = (name: string) => Deno.env.get(name) ?? '';

/** The newer secret key when the project has one, else the older service key. */
function serverKey(): string {
  try {
    const keys = JSON.parse(env('SUPABASE_SECRET_KEYS') || '{}');
    const key = keys.default ?? Object.values(keys)[0];
    if (typeof key === 'string' && key) return key;
  } catch {
    // Not readable: use the older key.
  }
  return env('SUPABASE_SERVICE_ROLE_KEY');
}

/** public.take_telegram_request (migration 20261225000001). When it can't be asked, nothing is let through. */
async function allow(address: string): Promise<boolean> {
  const key = serverKey();
  const headers: Record<string, string> = { apikey: key, 'content-type': 'application/json' };
  // The newer keys are not JWTs: Supabase wants them in `apikey` only.
  if (!key.startsWith('sb_')) headers.authorization = `Bearer ${key}`;
  const response = await fetch(`${env('SUPABASE_URL')}/rest/v1/rpc/take_telegram_request`, {
    method: 'POST', headers, body: JSON.stringify({ p_address: address }), signal: AbortSignal.timeout(5_000),
  });
  if (!response.ok) {
    await response.body?.cancel();
    console.error(`telegram-pack: the request counter answered ${response.status}; is migration 20261225000001 applied?`);
    throw new Error('counter');
  }
  return (await response.json()) === true;
}

Deno.serve(createHandler({
  token: env('TELEGRAM_BOT_TOKEN').trim(),
  keys: publicKeys(env('SUPABASE_PUBLISHABLE_KEYS'), env('SUPABASE_ANON_KEY')),
  allow,
  fetch,
  log: (line) => console.error('telegram-pack:', line),
}));
