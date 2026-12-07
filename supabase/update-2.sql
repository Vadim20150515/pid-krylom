-- =============================================================
-- Під Крилом — оновлення 2
-- Дозвіл на нові додатки, блокування на час, запити дитини,
-- вимкнення контролю за кодом від батьків.
-- Як запустити: Supabase → SQL Editor → New query → вставити весь файл → Run
-- =============================================================

alter table public.children   add column if not exists approve_installs boolean not null default false;
alter table public.children   add column if not exists locked_until     timestamptz;
alter table public.child_apps add column if not exists pending          boolean not null default false;

-- Запити дитини до батьків: новий додаток або вимкнення контролю
create table if not exists public.requests (
  id          bigserial primary key,
  child_id    uuid not null references public.children on delete cascade,
  kind        text not null check (kind in ('install', 'remove')),
  package     text,
  label       text,
  code        text not null,
  attempts    int  not null default 0,
  asked       boolean not null default false,
  message     text,
  status      text not null default 'pending' check (status in ('pending', 'approved', 'denied')),
  created_at  timestamptz not null default now()
);
create index if not exists requests_child_idx on public.requests (child_id, status);

alter table public.requests enable row level security;
drop policy if exists "own child requests" on public.requests;
create policy "own child requests" on public.requests
  for select using (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()));

-- Допоміжне: дитина за токеном телефону
create or replace function public._child_by_token(p_token text)
returns uuid language sql stable security definer set search_path = public as $$
  select child_id from public.child_secrets where device_token = p_token
$$;
revoke all on function public._child_by_token(text) from public, anon, authenticated;

create or replace function public._new_code()
returns text language sql volatile as $$
  select lpad((floor(random() * 1000000))::int::text, 6, '0')
$$;

-- ---------- Телефон дитини: правила ----------
create or replace function public.child_poll(p_token text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_child  public.children;
  v_parent public.profiles;
  v_locked boolean;
begin
  select c.* into v_child
  from public.children c join public.child_secrets s on s.child_id = c.id
  where s.device_token = p_token;
  if not found then
    return json_build_object('error', 'unknown_device');
  end if;

  -- Блокування на час закінчилося — знімаємо
  if v_child.locked and v_child.locked_until is not null and v_child.locked_until <= now() then
    update public.children set locked = false, locked_until = null where id = v_child.id;
    v_child.locked := false;
    v_child.locked_until := null;
  end if;
  v_locked := v_child.locked;

  update public.children set last_seen = now() where id = v_child.id;
  select * into v_parent from public.profiles where id = v_child.parent_id;

  return json_build_object(
    'child_id', v_child.id,
    'name', v_child.name,
    'code', v_child.pair_code,
    'linked', v_child.parent_id is not null,
    'parent_name', v_parent.name,
    'parent_role', v_parent.role,
    'has_login', v_child.login_email is not null,
    'locked', v_locked,
    'locked_until_ms', case when v_locked and v_child.locked_until is not null
                            then (extract(epoch from v_child.locked_until) * 1000)::bigint end,
    'daily_limit_min', v_child.daily_limit_min,
    'night_enabled', v_child.night_enabled,
    'night_start', to_char(v_child.night_start, 'HH24:MI'),
    'night_end', to_char(v_child.night_end, 'HH24:MI'),
    'approve_installs', v_child.approve_installs,
    'apps', coalesce((
      select json_agg(json_build_object(
        'package', a.package, 'label', a.label, 'blocked', a.blocked,
        'pending', a.pending, 'limit_min', a.limit_min))
      from public.child_apps a
      where a.child_id = v_child.id and (a.blocked or a.pending or a.limit_min is not null)
    ), '[]'::json),
    'sites', coalesce((
      select json_agg(b.domain) from public.blocked_sites b where b.child_id = v_child.id
    ), '[]'::json),
    'remove_requested', exists (
      select 1 from public.requests r where r.child_id = v_child.id and r.kind = 'remove' and r.status = 'pending'
    )
  );
end $$;

-- ---------- Телефон дитини: звіт (нові додатки чекають дозволу) ----------
create or replace function public.child_report(p_token text, p_usage_today int, p_apps jsonb, p_protection_ok boolean)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id       uuid;
  v_was_ok   boolean;
  v_approve  boolean;
  v_first    boolean;
begin
  select s.child_id, c.protection_ok, c.approve_installs into v_id, v_was_ok, v_approve
  from public.child_secrets s join public.children c on c.id = s.child_id
  where s.device_token = p_token;
  if v_id is null then
    return json_build_object('error', 'unknown_device');
  end if;

  if jsonb_typeof(p_apps) = 'array' and jsonb_array_length(p_apps) between 1 and 1000 then
    v_first := not exists (select 1 from public.child_apps where child_id = v_id);

    -- Нові додатки (яких ще не було) при увімкненому «питати дозволу»
    if v_approve and not v_first then
      insert into public.requests (child_id, kind, package, label, code)
      select v_id, 'install', left(x ->> 'package', 200),
             left(coalesce(x ->> 'label', x ->> 'package'), 100), public._new_code()
      from jsonb_array_elements(p_apps) x
      where coalesce(x ->> 'package', '') <> ''
        and not exists (select 1 from public.child_apps a where a.child_id = v_id and a.package = x ->> 'package')
        and not exists (select 1 from public.requests r where r.child_id = v_id and r.kind = 'install'
                          and r.package = x ->> 'package' and r.status = 'pending');
    end if;

    insert into public.child_apps (child_id, package, label, used_today_min, pending)
    select v_id, left(x ->> 'package', 200), left(coalesce(x ->> 'label', x ->> 'package'), 100),
           greatest(0, coalesce((x ->> 'used')::int, 0)),
           v_approve and not v_first
    from jsonb_array_elements(p_apps) x
    where coalesce(x ->> 'package', '') <> ''
    on conflict (child_id, package)
    do update set label = excluded.label, used_today_min = excluded.used_today_min;

    delete from public.child_apps a
    where a.child_id = v_id
      and not exists (select 1 from jsonb_array_elements(p_apps) x where x ->> 'package' = a.package);
    -- Додаток видалили — його запит більше не потрібен
    delete from public.requests r
    where r.child_id = v_id and r.kind = 'install' and r.status = 'pending'
      and not exists (select 1 from jsonb_array_elements(p_apps) x where x ->> 'package' = r.package);
  end if;

  update public.children
  set usage_today_min = greatest(0, coalesce(p_usage_today, 0)),
      protection_ok = coalesce(p_protection_ok, false),
      last_seen = now()
  where id = v_id;

  if v_was_ok and not coalesce(p_protection_ok, false) then
    insert into public.events (child_id, kind, message)
    values (v_id, 'protection_off', 'На телефоні дитини вимкнено захист «Під Крилом»');
  end if;

  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: «Спитати в повідомленні» ----------
create or replace function public.child_ask(p_token text, p_package text, p_message text)
returns json language plpgsql security definer set search_path = public as $$
declare v_id uuid := public._child_by_token(p_token);
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  update public.requests
  set asked = true, message = left(nullif(trim(p_message), ''), 300)
  where child_id = v_id and kind = 'install' and package = p_package and status = 'pending';
  if not found then return json_build_object('error', 'no_request'); end if;
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: «Ввести код» для нового додатку ----------
create or replace function public.child_redeem(p_token text, p_package text, p_code text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id  uuid := public._child_by_token(p_token);
  v_req public.requests;
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  select * into v_req from public.requests
  where child_id = v_id and kind = 'install' and package = p_package and status = 'pending'
  order by id desc limit 1;
  if not found then
    -- Можливо, батьки вже дозволили
    if exists (select 1 from public.child_apps where child_id = v_id and package = p_package and not pending and not blocked) then
      return json_build_object('ok', true);
    end if;
    return json_build_object('error', 'no_request');
  end if;
  if v_req.attempts >= 5 then
    return json_build_object('error', 'too_many');
  end if;
  if v_req.code <> regexp_replace(coalesce(p_code, ''), '\D', '', 'g') then
    update public.requests set attempts = attempts + 1 where id = v_req.id;
    return json_build_object('error', 'wrong_code');
  end if;
  update public.requests set status = 'approved' where id = v_req.id;
  update public.child_apps set pending = false, blocked = false where child_id = v_id and package = p_package;
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: просить вимкнути контроль ----------
create or replace function public.child_request_removal(p_token text)
returns json language plpgsql security definer set search_path = public as $$
declare v_id uuid := public._child_by_token(p_token);
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  if not exists (select 1 from public.requests where child_id = v_id and kind = 'remove' and status = 'pending') then
    insert into public.requests (child_id, kind, code, asked) values (v_id, 'remove', public._new_code(), true);
  end if;
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: вводить код від батьків і вимикає контроль ----------
create or replace function public.child_confirm_removal(p_token text, p_code text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id  uuid := public._child_by_token(p_token);
  v_req public.requests;
begin
  if v_id is null then return json_build_object('ok', true, 'removed', true); end if;
  select * into v_req from public.requests
  where child_id = v_id and kind = 'remove' and status = 'pending' order by id desc limit 1;
  if not found then return json_build_object('error', 'no_request'); end if;
  if v_req.attempts >= 5 then return json_build_object('error', 'too_many'); end if;
  if v_req.code <> regexp_replace(coalesce(p_code, ''), '\D', '', 'g') then
    update public.requests set attempts = attempts + 1 where id = v_req.id;
    return json_build_object('error', 'wrong_code');
  end if;
  delete from public.children where id = v_id;  -- разом з усіма правилами й даними
  return json_build_object('ok', true, 'removed', true);
end $$;

-- ---------- Батьки: дозволити / заборонити запит ----------
create or replace function public.parent_resolve_request(p_id bigint, p_approve boolean)
returns json language plpgsql security definer set search_path = public as $$
declare v_req public.requests;
begin
  select r.* into v_req from public.requests r join public.children c on c.id = r.child_id
  where r.id = p_id and c.parent_id = auth.uid() and r.status = 'pending';
  if not found then return json_build_object('error', 'not_found'); end if;

  if v_req.kind = 'install' then
    update public.requests set status = case when p_approve then 'approved' else 'denied' end where id = p_id;
    update public.child_apps set pending = false, blocked = not p_approve
    where child_id = v_req.child_id and package = v_req.package;
  else
    if p_approve then
      delete from public.children where id = v_req.child_id;
    else
      update public.requests set status = 'denied' where id = p_id;
    end if;
  end if;
  return json_build_object('ok', true);
end $$;

-- ---------- Доступи ----------
revoke all on function public.child_poll(text)                           from public;
revoke all on function public.child_report(text, int, jsonb, boolean)    from public;
revoke all on function public.child_ask(text, text, text)                from public;
revoke all on function public.child_redeem(text, text, text)             from public;
revoke all on function public.child_request_removal(text)                from public;
revoke all on function public.child_confirm_removal(text, text)          from public;
revoke all on function public.parent_resolve_request(bigint, boolean)    from public;

grant execute on function public.child_poll(text)                        to anon, authenticated;
grant execute on function public.child_report(text, int, jsonb, boolean) to anon, authenticated;
grant execute on function public.child_ask(text, text, text)             to anon, authenticated;
grant execute on function public.child_redeem(text, text, text)          to anon, authenticated;
grant execute on function public.child_request_removal(text)             to anon, authenticated;
grant execute on function public.child_confirm_removal(text, text)       to anon, authenticated;
grant execute on function public.parent_resolve_request(bigint, boolean) to authenticated;

-- Оновити кеш API, щоб нові колонки одразу стали доступні
notify pgrst, 'reload schema';
