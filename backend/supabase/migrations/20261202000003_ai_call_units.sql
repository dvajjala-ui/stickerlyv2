-- AI usage ledger: record the billed units per call (review P13). Additive: one defaulted column, existing rows
-- untouched. A vision request can carry several images (analyze batches up to images_per_request), and a batch that
-- fails normalization is still billed by the provider. The daily budget enforcer (ai_usage_since) now sums these
-- units instead of counting rows or analysed sources, which undercounted multi-image and normalize-failed calls and
-- let the daily vision cap be exceeded. Default 1 keeps legacy rows (one text request / one quality image) as before.

alter table public.ai_calls add column if not exists units int not null default 1;

comment on column public.ai_calls.units is
  'Billed budget units for this call: images for vision purposes (analyze, quality_judge), 1 per text request. Summed by ai_usage_since to seed the daily budget across processes.';