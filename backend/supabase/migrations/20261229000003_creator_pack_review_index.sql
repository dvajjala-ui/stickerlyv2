-- The admin filters packs by linked creator reviews before paginating.
create index if not exists creator_pack_reviews_pack_idx on public.creator_pack_reviews (pack_id)
  where pack_id is not null;
