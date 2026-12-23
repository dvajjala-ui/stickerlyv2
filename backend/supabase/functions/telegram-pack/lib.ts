/**
 * The `telegram-pack` Edge Function without its environment: web-standard globals only, no Deno and no imports, so
 * ../../test/telegram-pack.test.mjs runs it under Node with a stand-in for Telegram.
 *
 * Telegram's file links contain the bot token. So nothing Telegram or `fetch` says is ever passed on or logged as it
 * came: a failed `fetch` in Deno names the whole address in its message.
 */

/** Telegram's own limits are 512 KB (still), 256 KB (video) and 64 KB (.tgs); the app takes up to 1 MB. */
export const MAX_FILE_BYTES = 1_000_000;
const MAX_JSON_BYTES = 2_000_000;
/** "Other sticker sets can have up to 120 stickers" (Bot API, addStickerToSet); a little room for change. */
export const MAX_STICKERS = 200;
const TIMEOUT_MS = 12_000;
/** A pack's list is kept this long, so its 120 file requests don't ask Telegram for the list 120 times. */
const SET_TTL_MS = 5 * 60_000;
const MAX_SETS = 50;

const SET_NAME = /^[A-Za-z0-9_]{1,64}$/;
const FILE_ID = /^[A-Za-z0-9_-]{1,64}$/;
const FILE_PATH = /^[A-Za-z0-9_-]+(?:\/[A-Za-z0-9_-]+)*(?:\.[A-Za-z0-9]+)?$/;
const TOKEN = /^[0-9]{5,20}:[A-Za-z0-9_-]{20,100}$/;

export type Kind = 'still' | 'video' | 'tgs';
const MIME: Record<Kind, string> = { still: 'image/webp', video: 'video/webm', tgs: 'application/x-tgsticker' };

interface Entry { id: string; kind: Kind; emoji: string; size: number | null; fileId: string }
interface Pack { name: string; title: string; stickers: Entry[] }

export interface Config {
  /** TELEGRAM_BOT_TOKEN; empty until the owner has made the bot. */
  token: string;
  /** The project's public keys (publishable and the older anon key). */
  keys: string[];
  /** Counts one request from this address; false when its hour is used up. */
  allow: (address: string) => Promise<boolean>;
  fetch: typeof fetch;
  now?: () => number;
  /** Gets fixed sentences only. */
  log?: (line: string) => void;
}

/** An answer that is not a success; [status] and [code] are all the caller learns. */
class Refusal extends Error {
  status: number;
  code: string;
  constructor(status: number, code: string) {
    super(code);
    this.status = status;
    this.code = code;
  }
}

const unavailable = () => new Refusal(502, 'telegram_unavailable');

function json(status: number, body: unknown, cache = 'no-store'): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': cache },
  });
}

/** SUPABASE_PUBLISHABLE_KEYS is a JSON dictionary (name → key), SUPABASE_ANON_KEY the older single key. */
export function publicKeys(dictionary: string | undefined, anon: string | undefined): string[] {
  let named: unknown[] = [];
  try {
    const parsed = JSON.parse(dictionary || '{}');
    if (parsed && typeof parsed === 'object') named = Object.values(parsed);
  } catch {
    // Not readable: the older key may still do.
  }
  return [...named, anon].filter((k): k is string => typeof k === 'string' && k.length >= 16);
}

/** The caller's address as Supabase's gateway passes it on; the same order as public.reporter_key. */
export function callerAddress(headers: Headers): string {
  return headers.get('cf-connecting-ip')?.trim() || headers.get('x-forwarded-for')?.split(',')[0].trim() ||
    headers.get('x-real-ip')?.trim() || '';
}

/** What the bytes really are; null for anything but the three sticker formats. */
export function sniff(b: Uint8Array): Kind | null {
  const text = (from: number, to: number) => String.fromCharCode(...b.subarray(from, to));
  if (text(0, 4) === 'RIFF' && text(8, 12) === 'WEBP') return 'still';
  if (b[0] === 0x1a && b[1] === 0x45 && b[2] === 0xdf && b[3] === 0xa3) return 'video';
  if (b[0] === 0x1f && b[1] === 0x8b) return 'tgs';
  return null;
}

/** The body, or null as soon as it is over [max] bytes. */
async function readCapped(response: Response, max: number): Promise<Uint8Array | null> {
  if (Number(response.headers.get('content-length') ?? 0) > max) {
    await response.body?.cancel();
    return null;
  }
  const reader = response.body?.getReader();
  if (!reader) return new Uint8Array();
  const parts: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    if (size > max) {
      await reader.cancel();
      return null;
    }
    parts.push(value);
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const part of parts) {
    out.set(part, at);
    at += part.length;
  }
  return out;
}

export function createHandler(config: Config): (req: Request) => Promise<Response> {
  const now = config.now ?? Date.now;
  const log = config.log ?? (() => undefined);
  const packs = new Map<string, { at: number; pack: Promise<Pack> }>();

  /** GET with a time limit that also covers the body. Never says why it failed: the reason would name the token. */
  async function get(url: string, max: number): Promise<{ status: number; bytes: Uint8Array | null }> {
    try {
      const response = await config.fetch(url, { signal: AbortSignal.timeout(TIMEOUT_MS), redirect: 'error' });
      return { status: response.status, bytes: await readCapped(response, max) };
    } catch {
      log('Telegram did not answer');
      throw unavailable();
    }
  }

  async function bot(method: string, args: Record<string, string>): Promise<Record<string, unknown>> {
    const url = `https://api.telegram.org/bot${config.token}/${method}?${new URLSearchParams(args)}`;
    const { bytes } = await get(url, MAX_JSON_BYTES);
    let answer: { ok?: boolean; error_code?: number; result?: unknown } | null = null;
    try {
      answer = JSON.parse(new TextDecoder().decode(bytes ?? new Uint8Array()));
    } catch {
      // Handled below, like any answer that is not Telegram's.
    }
    if (answer?.ok === true && answer.result && typeof answer.result === 'object') {
      return answer.result as Record<string, unknown>;
    }
    switch (answer?.error_code) {
      case 400:
        throw new Refusal(404, 'not_found');
      case 401:
      case 404: // what Telegram says to a token it doesn't know
        log('Telegram refuses TELEGRAM_BOT_TOKEN');
        throw new Refusal(503, 'not_configured');
      case 429:
        log('Telegram asks the bot to slow down');
        throw new Refusal(429, 'busy');
      default:
        log(`${method} failed`);
        throw unavailable();
    }
  }

  async function loadPack(name: string): Promise<Pack> {
    const set = await bot('getStickerSet', { name });
    // Custom emoji are 100 px and masks are made to lie on a face: neither is a sticker WhatsApp can use.
    if (set.sticker_type !== 'regular') throw new Refusal(422, 'not_stickers');
    const stickers: Entry[] = [];
    for (const raw of Array.isArray(set.stickers) ? set.stickers.slice(0, MAX_STICKERS) : []) {
      const s = raw as Record<string, unknown>;
      if (typeof s.file_id !== 'string' || typeof s.file_unique_id !== 'string' || !FILE_ID.test(s.file_unique_id)) continue;
      stickers.push({
        id: s.file_unique_id,
        kind: s.is_video === true ? 'video' : s.is_animated === true ? 'tgs' : 'still',
        emoji: typeof s.emoji === 'string' ? s.emoji.slice(0, 32) : '',
        size: typeof s.file_size === 'number' ? s.file_size : null,
        fileId: s.file_id,
      });
    }
    return {
      name: typeof set.name === 'string' && SET_NAME.test(set.name) ? set.name : name,
      title: typeof set.title === 'string' ? set.title.slice(0, 128) : name,
      stickers,
    };
  }

  function pack(name: string): Promise<Pack> {
    const key = name.toLowerCase();
    const known = packs.get(key);
    if (known && now() - known.at < SET_TTL_MS) return known.pack;
    packs.delete(key);
    while (packs.size >= MAX_SETS) packs.delete(packs.keys().next().value!);
    const entry = { at: now(), pack: loadPack(name) };
    packs.set(key, entry);
    entry.pack.catch(() => { if (packs.get(key) === entry) packs.delete(key); });
    return entry.pack;
  }

  async function file(name: string, id: string): Promise<Response> {
    const sticker = (await pack(name)).stickers.find((s) => s.id === id);
    if (!sticker) throw new Refusal(404, 'not_found');
    if ((sticker.size ?? 0) > MAX_FILE_BYTES) throw new Refusal(413, 'too_large');
    const path = (await bot('getFile', { file_id: sticker.fileId })).file_path;
    if (typeof path !== 'string' || !FILE_PATH.test(path)) throw unavailable();
    const { status, bytes } = await get(`https://api.telegram.org/file/bot${config.token}/${path}`, MAX_FILE_BYTES);
    if (status !== 200) throw unavailable();
    if (!bytes) throw new Refusal(413, 'too_large');
    if (sniff(bytes) !== sticker.kind) throw unavailable();
    return new Response(bytes as BodyInit, {
      headers: {
        'content-type': MIME[sticker.kind],
        'cache-control': 'private, max-age=3600',
        'x-content-type-options': 'nosniff',
      },
    });
  }

  async function handle(req: Request): Promise<Response> {
    if (req.method !== 'GET') throw new Refusal(405, 'method_not_allowed');
    if (!config.keys.includes(req.headers.get('apikey') ?? '')) throw new Refusal(401, 'unauthorized');
    if (!TOKEN.test(config.token)) throw new Refusal(503, 'not_configured');
    const query = new URL(req.url).searchParams;
    const name = query.get('set') ?? '';
    const id = query.get('file');
    if (!SET_NAME.test(name) || (id !== null && !FILE_ID.test(id))) throw new Refusal(400, 'bad_request');
    if (!(await config.allow(callerAddress(req.headers)))) throw new Refusal(429, 'busy');
    if (id !== null) return await file(name, id);
    const { title, stickers, name: real } = await pack(name);
    const shown = stickers.map(({ id, kind, emoji, size }) => ({ id, kind, emoji, size }));
    return json(200, { name: real, title, stickers: shown }, 'private, max-age=300');
  }

  return async (req) => {
    try {
      return await handle(req);
    } catch (e) {
      if (e instanceof Refusal) return json(e.status, { error: e.code });
      log('failed');
      return json(500, { error: 'server_error' });
    }
  };
}
