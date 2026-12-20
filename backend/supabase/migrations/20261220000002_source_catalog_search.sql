-- Extend the existing admin-only search field, so the same indexes and filters
-- cover editorial context, language and provenance as well as the original tags.
create or replace function public.source_search_text() returns trigger
language plpgsql as $$
begin
  new.search_text := concat_ws(' ', new.description, array_to_string(new.tags, ' '), array_to_string(new.mood, ' '),
    new.category, new.kind, new.ocr_text, new.topic_hint, new.site, new.public_figure,
    new.author, new.license, new.collector, new.language,
    left(new.analysis->>'topic', 300), left(new.analysis->>'template', 300),
    left(new.analysis->>'reply_context', 500), left(new.analysis->>'text', 500),
    left(new.analysis#>>'{metadata,occasion}', 300), left(new.analysis#>>'{metadata,situation}', 500),
    left(new.analysis#>>'{metadata,template}', 300), left(new.analysis#>>'{metadata,search_words}', 1500));
  return new;
end $$;

-- Reindex existing records through the same trigger used on future writes.
update public.source_images set search_text = search_text;
