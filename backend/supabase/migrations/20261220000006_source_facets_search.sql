-- Index the descriptive catalog facets the metadata stage now reads (owner, 20 Dec): reaction, subject, region and
-- the content labels (innuendo, romantic, flirty, profanity, savage, dark). These describe the picture for the admin
-- catalog and its collections; they never change what may be published. Eligibility still comes only from the safety
-- flags (nsfw, minors, real_person) and the worker's policy — this migration touches search text alone.
create or replace function public.source_search_text() returns trigger
language plpgsql as $$
begin
  new.search_text := concat_ws(' ', new.description, array_to_string(new.tags, ' '), array_to_string(new.mood, ' '),
    new.category, new.kind, new.ocr_text, new.topic_hint, new.site, new.public_figure,
    new.author, new.license, new.collector, new.language,
    left(new.analysis->>'topic', 300), left(new.analysis->>'template', 300),
    left(new.analysis->>'reply_context', 500), left(new.analysis->>'text', 500),
    left(new.analysis#>>'{metadata,occasion}', 300), left(new.analysis#>>'{metadata,situation}', 500),
    left(new.analysis#>>'{metadata,template}', 300), left(new.analysis#>>'{metadata,search_words}', 1500),
    left(new.analysis#>>'{metadata,reaction}', 60), left(new.analysis#>>'{metadata,region}', 40),
    left(new.analysis#>>'{metadata,subject}', 300), left(new.analysis#>>'{metadata,content_labels}', 300));
  return new;
end $$;

-- Reindex existing records through the same trigger used on future writes.
update public.source_images set search_text = search_text;
