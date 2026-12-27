create table if not exists public.cloud_sync (
    user_id uuid primary key references auth.users (id) on delete cascade,
    payload text not null
);

alter table public.cloud_sync enable row level security;
grant select, insert, update on public.cloud_sync to authenticated;

drop policy if exists "Users can read their own CloudStream profile" on public.cloud_sync;
drop policy if exists "Users can create their own CloudStream profile" on public.cloud_sync;
drop policy if exists "Users can update their own CloudStream profile" on public.cloud_sync;

create policy "Users can read their own CloudStream profile"
    on public.cloud_sync for select
    using (auth.uid() = user_id);

create policy "Users can create their own CloudStream profile"
    on public.cloud_sync for insert
    with check (auth.uid() = user_id);

create policy "Users can update their own CloudStream profile"
    on public.cloud_sync for update
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);
