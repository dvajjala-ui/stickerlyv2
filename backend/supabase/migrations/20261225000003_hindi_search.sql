-- Search in Hindi letters: "प्यार" finds what "pyaar" finds.
--
-- Stickers are described in Latin letters (Hinglish), so a search typed in Devanagari found nothing in the app or on the
-- website. Now the database also looks for the Hinglish spelling of the words. It changes functions only: no table, row,
-- setting or permission. A search without Devanagari letters gives exactly the same answer as before
-- (test/hindi-search.test.mjs compares the old and the new functions).
--
-- search_stickers_v2 and search_packs are the functions of 20261208000001 with one change: the words come from
-- search_terms(). They keep the owner's rights 20261225000002 gave them, and still read published rows only.
-- To undo: run the two functions of 20261208000001 again, then the "alter function" lines of 20261225000002.

-- The live server refuses pg_trgm's own setting below ("permission denied to set parameter") until pg_trgm has been used
-- in the same session. The local test database allows it either way.
do $$ begin perform public.show_trgm('a'); end $$;

-- ---------------------------------------------------------------- search_latin
-- The Hinglish spelling of the Devanagari words in a text; everything else stays as it is. A short list covers English
-- words written in Hindi letters and words whose usual spelling does not follow the rules; the rest goes by the letters.
create or replace function public.search_latin(q text) returns text
language plpgsql immutable parallel safe
set search_path = public, pg_temp
as $$
declare
  words constant jsonb := '{
    "नहीं": "nahi", "वाह": "wah", "विवाह": "vivah", "दिवाली": "diwali", "दीवाली": "diwali", "क्यों": "kyu",
    "में": "mein", "बहुत": "bahut", "पागल": "pagal", "नाराज़": "naraz", "नाराज": "naraz", "दिमाग": "dimag",
    "दिमाग़": "dimag", "परेशान": "pareshan", "हैरान": "hairan", "खतरनाक": "khatarnak", "मम्मी": "mummy",
    "माँ": "maa", "मां": "maa", "गुड": "good", "नाइट": "night", "हैप्पी": "happy", "बर्थडे": "birthday",
    "जन्मदिन": "birthday", "सुप्रभात": "good morning", "शुभरात्रि": "good night", "न्यू": "new", "ईयर": "year",
    "थैंक": "thank", "थैंक्स": "thanks", "थैंक्यू": "thank you", "धन्यवाद": "thank you", "यू": "you",
    "सॉरी": "sorry", "प्लीज़": "please", "प्लीज": "please", "ओके": "ok", "लव": "love", "बॉस": "boss",
    "ऑफिस": "office", "ऑफ़िस": "office", "मंडे": "monday", "सोमवार": "monday", "संडे": "sunday",
    "रविवार": "sunday", "क्रिकेट": "cricket", "पार्टी": "party", "चिल": "chill", "क्यूट": "cute",
    "स्कूल": "school", "फनी": "funny", "मीम": "meme", "मीम्स": "memes", "जिम": "gym", "कॉफी": "coffee",
    "कॉफ़ी": "coffee", "बॉलीवुड": "bollywood", "फिल्म": "film", "फ़िल्म": "film", "गर्लफ्रेंड": "girlfriend",
    "बॉयफ्रेंड": "boyfriend", "फ्रेंड": "friend", "क्रिसमस": "christmas", "डांस": "dance", "फोन": "phone",
    "फ़ोन": "phone", "व्हाट्सएप": "whatsapp"}';
  consonants constant jsonb := '{"क": "k", "ख": "kh", "ग": "g", "घ": "gh", "ङ": "n", "च": "ch", "छ": "chh", "ज": "j", "झ": "jh",
    "ञ": "n", "ट": "t", "ठ": "th", "ड": "d", "ढ": "dh", "ण": "n", "त": "t", "थ": "th", "द": "d", "ध": "dh", "न": "n",
    "प": "p", "फ": "ph", "ब": "b", "भ": "bh", "म": "m", "य": "y", "र": "r", "ल": "l", "ळ": "l", "व": "w", "श": "sh",
    "ष": "sh", "स": "s", "ह": "h"}';
  vowels constant jsonb := '{"अ": "a", "आ": "aa", "इ": "i", "ई": "ee", "उ": "u", "ऊ": "oo", "ऋ": "ri", "ए": "e", "ऐ": "ai",
    "ऍ": "e", "ओ": "o", "औ": "au", "ऑ": "o", "ा": "aa", "ि": "i", "ी": "ee", "ु": "u", "ू": "oo", "ृ": "ri", "े": "e",
    "ै": "ai", "ॅ": "e", "ो": "o", "ौ": "au", "ॉ": "o"}';
  word text;
  c text;
  before text;     -- everything between the Devanagari words
  heard text[];    -- one item per letter: its consonant ('' for a vowel standing alone)
  sung text[];     -- ... and its vowel: null = the unwritten "a", '' = none
  nasal boolean[]; -- ... and whether a nasal dot follows
  n int;
  latin text;
  result text := '';
  rest text;
begin
  -- Letters with a dot below exist as one sign or as two; NFC writes them as two. Joiners only change the looks.
  rest := replace(replace(normalize(q, NFC), chr(8205), ''), chr(8204), '');
  rest := replace(rest, 'ज्ञ', 'ग्य');  -- said gy: gyaan
  rest := translate(rest, '०१२३४५६७८९।॥', '0123456789  ');
  loop
    word := substring(rest from '[ऀ-ॿ]+');
    exit when word is null;
    before := split_part(rest, word, 1);
    rest := substr(rest, char_length(before) + char_length(word) + 1);
    if words ? word then
      latin := words ->> word;
    else
      heard := '{}'; sung := '{}'; nasal := '{}'; n := 0;
      foreach c in array regexp_split_to_array(word, '') loop
        if consonants ? c then
          n := n + 1; heard[n] := consonants ->> c; sung[n] := null; nasal[n] := false;
        elsif c = '़' and n > 0 then
          heard[n] := case heard[n] when 'j' then 'z' when 'ph' then 'f' else heard[n] end;
        elsif c = '्' and n > 0 then
          sung[n] := '';
        elsif c in ('ं', 'ँ') and n > 0 then
          nasal[n] := true;
        elsif vowels ? c then
          if ascii(c) between 2308 and 2324 or n = 0 then  -- a vowel letter (U+0904 to U+0914), not a sign
            n := n + 1; heard[n] := ''; nasal[n] := false;
          end if;
          sung[n] := vowels ->> c;
        end if;
      end loop;
      -- The unwritten "a" is silent at the end of a word (not after two joined consonants ending in y, r or w: mitra)
      -- and between two sounded letters (karna, not karana), but not after a nasal (zindagi).
      for i in reverse n..1 loop
        if sung[i] is null then
          if i = n and i > 1 and not nasal[i] then
            sung[i] := case when sung[i - 1] = '' and heard[i] in ('y', 'r', 'w') then 'a' else '' end;
          elsif i > 1 and i < n and not nasal[i] and not nasal[i - 1] and coalesce(sung[i - 1], 'a') <> '' and coalesce(sung[i + 1], 'a') <> '' then
            sung[i] := '';
          else
            sung[i] := 'a';
          end if;
        end if;
      end loop;
      latin := '';
      for i in 1..n loop
        if heard[i] = 'w' and (sung[i] in ('i', 'ee', 'e', 'ai') or (i = n and sung[i] = '')) then
          heard[i] := 'v';
        end if;
        latin := latin || heard[i] || sung[i] || case
          when not nasal[i] or (i = n and sung[i] = 'ee') then ''  -- nahi, kahi
          when i < n and heard[i + 1] ~ '^[pbm]' then 'm' else 'n' end;
      end loop;
      -- As people type it: bhai, chai, nahi, gussa, billi; khana with one long vowel written; achha, baccha.
      latin := regexp_replace(latin, 'aa(ee|y)$', 'ai');
      latin := regexp_replace(latin, 'ee$', 'i');
      latin := regexp_replace(latin, 'oo$', 'u');
      if latin ~ '[^a]aa$' then
        latin := regexp_replace(regexp_replace(latin, 'aa$', 'a'), '([^a])aa', '\1a', 'g');
      end if;
      latin := replace(replace(latin, 'chchh', 'chh'), 'chch', 'cch');
    end if;
    result := result || before || latin;
  end loop;
  return result || rest;
end $$;

-- ---------------------------------------------------------------- search_terms
-- What to look for: the words as typed and, if they hold Hindi letters, their Hinglish spelling. Nothing for a blank
-- search or one over 80 characters. `plain` has no LIKE wildcards or escape character: they are dropped, never interpreted.
create or replace function public.search_terms(q text) returns table (term text, plain text)
language sql immutable parallel safe rows 2
set search_path = public, pg_temp
as $$
  select t.term, btrim(replace(replace(replace(t.term, E'\\', ''), '%', ''), '_', ''))
  from (select btrim(q) as term
        union
        select btrim(public.search_latin(q)) where q ~ '[ऀ-ॿ]') t
  where char_length(btrim(q)) between 1 and 80 and t.term <> '';
$$;

-- Only the search functions call these two, with their owner's rights.
revoke all on function public.search_latin(text), public.search_terms(text) from public, anon, authenticated;

-- ---------------------------------------------------------------- the two searches
create or replace function public.search_stickers_v2(
  q text, include_adult boolean default false, p_category text default null, p_kind text default null,
  max_rows int default 60, p_offset int default 0)
returns setof public.discover_stickers
language sql stable security definer
set search_path = public, pg_temp
set pg_trgm.strict_word_similarity_threshold = 0.35
as $$
  select d.*
  from (
    -- one row per sticker, whichever spelling found it
    select t.id, t.published_at, bool_or(t.direct is true) as direct, max(t.score) filter (where t.direct) as score,
           max(t.near_score) as near_score
    from (
        select s.id, s.published_at,
               (to_tsvector('simple', coalesce(s.search_text, '')) @@ plainto_tsquery('simple', a.term)
                  or s.search_text % a.term
                  or (a.plain <> '' and s.search_text ilike '%' || a.plain || '%')) as direct,
               (char_length(a.term) >= 4 and a.term <<% s.search_text) as near,
               greatest(similarity(coalesce(s.search_text, ''), a.term),
                        ts_rank(to_tsvector('simple', coalesce(s.search_text, '')), plainto_tsquery('simple', a.term))) as score,
               strict_word_similarity(a.term, coalesce(s.search_text, '')) as near_score
        from public.search_terms(q) a
        join public.stickers s on s.status = 'published' and (include_adult is true or s.rating = 'general')
        where (nullif(btrim(p_category), '') is null or s.category = lower(btrim(p_category)))
          and (nullif(btrim(p_kind), '') is null or s.kind = lower(btrim(p_kind)))
    ) t
    where t.direct or t.near
    group by t.id, t.published_at
  ) h
  join public.discover_stickers d on d.id = h.id
  order by (h.direct is true) desc,
           case when h.direct is true then h.score else h.near_score end desc,
           h.published_at desc nulls last, h.id
  limit least(greatest(coalesce(max_rows, 60), 1), 200)
  offset least(greatest(coalesce(p_offset, 0), 0), 2000);
$$;

create or replace function public.search_packs(
  q text, include_adult boolean default false, p_category text default null, p_kind text default null,
  max_rows int default 40)
returns setof public.discover_packs
language sql stable security definer
set search_path = public, pg_temp
set pg_trgm.strict_word_similarity_threshold = 0.35
as $$
  with sticker_hits as materialized (
    select distinct s.id, s.rating
    from public.search_terms(q) a
    join public.stickers s on s.status = 'published' and (include_adult is true or s.rating = 'general')
    where (to_tsvector('simple', coalesce(s.search_text, '')) @@ plainto_tsquery('simple', a.term)
           or s.search_text % a.term
           or (a.plain <> '' and s.search_text ilike '%' || a.plain || '%')
           or (char_length(a.term) >= 4 and a.term <<% s.search_text))
  ),
  member_hits as materialized (
    select i.pack_id, h.rating, count(*) as n
    from sticker_hits h
    join public.pack_items i on i.sticker_id = h.id
    group by i.pack_id, h.rating
  )
  select d.*
  from (
    select p.id, p.updated_at,
           bool_or(to_tsvector('simple', p.title) @@ plainto_tsquery('simple', a.term)
              or (a.plain <> '' and p.title ilike '%' || a.plain || '%')) as title_hit,
           bool_or(p.title % a.term or (char_length(a.term) >= 4 and a.term <<% p.title)) as title_near,
           bool_or(to_tsvector('simple', coalesce(p.description, '')) @@ plainto_tsquery('simple', a.term)
              or (a.plain <> '' and coalesce(p.description, '') ilike '%' || a.plain || '%')) as text_hit,
           max(similarity(p.title, a.term)) as title_score,
           max(coalesce(m.n, 0)) as members
    from public.search_terms(q) a
    join public.packs p on p.status = 'published' and (include_adult is true or p.rating = 'general')
    left join member_hits m on m.pack_id = p.id and m.rating = p.rating
    where (nullif(btrim(p_category), '') is null or p.category = lower(btrim(p_category)))
      and (nullif(btrim(p_kind), '') is null or p.kind = lower(btrim(p_kind)))
    group by p.id, p.updated_at
  ) h
  join public.discover_packs d on d.id = h.id
  where h.title_hit or h.title_near or h.text_hit or h.members > 0
  order by case when h.title_hit then 0 when h.title_near then 1 when h.text_hit then 2 else 3 end,
           h.title_score desc, h.members desc, h.updated_at desc, h.id
  limit least(greatest(coalesce(max_rows, 40), 1), 200);
$$;
