-- TODO 20 (F): the owner grades finished stickers good or bad in the admin ("target 3 in 5 good"). The grades are the
-- examples the sticker judge is measured against (and later shown), and the daily share of good stickers. Additive:
-- a table of its own, so grading never touches a sticker row, its pack versions or what phones sync.
create table public.sticker_grades (
  sticker_id uuid primary key references public.stickers(id) on delete cascade,
  grade text not null check (grade in ('good','bad')),
  note text check (note is null or char_length(note) <= 300),
  graded_by uuid references auth.users(id) on delete set null default auth.uid(),
  graded_at timestamptz not null default now()
);
create index sticker_grades_at on public.sticker_grades(graded_at desc);
alter table public.sticker_grades enable row level security;
revoke all on public.sticker_grades from public, anon;
create policy "admins manage grades" on public.sticker_grades for all to authenticated
  using (public.is_admin()) with check (public.is_admin());
