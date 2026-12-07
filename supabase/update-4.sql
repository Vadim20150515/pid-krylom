-- =============================================================
-- Під Крилом — оновлення 4
-- «Попросити ще часу» (для телефону або додатку), запит на новий
-- додаток ДО встановлення, відповіді батьків дитині.
-- Як запустити: Supabase → SQL Editor → New query → вставити весь файл → Run
-- =============================================================

alter table public.children   add column if not exists free_until    timestamptz;  -- додатковий час для всього телефону
alter table public.children   add column if not exists install_until timestamptz;  -- до цього часу можна встановлювати
alter table public.child_apps add column if not exists free_until    timestamptz;  -- додатковий час для додатку
alter table public.requests   add column if not exists minutes       int;
alter table public.requests   add column if not exists child_seen    boolean not null default false;
alter table public.requests   add column if not exists resolved_at   timestamptz;

alter table public.requests drop constraint if exists requests_kind_check;
alter table public.requests add constraint requests_kind_check check (kind in ('install', 'remove', 'time', 'store'));

-- ---------- Застосувати схвалений запит ----------
create or replace function public._apply_request(p_req public.requests, p_approve boolean)
returns void language plpgsql security definer set search_path = public as $$
begin
  update public.requests
  set status = case when p_approve then 'approved' else 'denied' end, resolved_at = now()
  where id = p_req.id;

  if p_req.kind = 'install' then
    update public.child_apps set pending = false, blocked = not p_approve
    where child_id = p_req.child_id and package = p_req.package;
  elsif p_req.kind = 'time' and p_approve then
    if p_req.package is null then
      update public.children
      set free_until = greatest(coalesce(free_until, now()), now()) + make_interval(mins => coalesce(p_req.minutes, 15))
      where id = p_req.child_id;
    else
      update public.child_apps
      set free_until = greatest(coalesce(free_until, now()), now()) + make_interval(mins => coalesce(p_req.minutes, 15))
      where child_id = p_req.child_id and package = p_req.package;
    end if;
  elsif p_req.kind = 'store' and p_approve then
    update public.children set install_until = now() + interval '30 minutes' where id = p_req.child_id;
  end if;
end $$;
revoke all on function public._apply_request(public.requests, boolean) from public, anon, authenticated;

-- ---------- Батьки: дозволити / відхилити ----------
create or replace function public.parent_resolve_request(p_id bigint, p_approve boolean)
returns json language plpgsql security definer set search_path = public as $$
declare v_req public.requests;
begin
  select r.* into v_req from public.requests r join public.children c on c.id = r.child_id
  where r.id = p_id and c.parent_id = auth.uid() and r.status = 'pending';
  if not found then return json_build_object('error', 'not_found'); end if;

  if v_req.kind = 'remove' then
    if p_approve then
      delete from public.children where id = v_req.child_id;
    else
      update public.requests set status = 'denied', resolved_at = now() where id = p_id;
    end if;
  else
    perform public._apply_request(v_req, p_approve);
  end if;
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: попросити ще часу ----------
-- p_package = null — для всього телефону
create or replace function public.child_request_time(p_token text, p_package text, p_label text, p_minutes int, p_message text)
returns json language plpgsql security definer set search_path = public as $$
declare v_id uuid := public._child_by_token(p_token);
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  if coalesce(p_minutes, 0) not between 5 and 240 then return json_build_object('error', 'bad_minutes'); end if;
  update public.requests
  set minutes = p_minutes, message = left(nullif(trim(p_message), ''), 300), label = left(p_label, 100), asked = true, created_at = now()
  where child_id = v_id and kind = 'time' and status = 'pending' and package is not distinct from nullif(p_package, '');
  if not found then
    insert into public.requests (child_id, kind, package, label, minutes, message, code, asked)
    values (v_id, 'time', nullif(p_package, ''), left(p_label, 100), p_minutes,
            left(nullif(trim(p_message), ''), 300), public._new_code(), true);
  end if;
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: попросити дозволу встановити новий додаток ----------
create or replace function public.child_request_store(p_token text, p_name text, p_message text)
returns json language plpgsql security definer set search_path = public as $$
declare v_id uuid := public._child_by_token(p_token);
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  if coalesce(trim(p_name), '') = '' then return json_build_object('error', 'no_name'); end if;
  insert into public.requests (child_id, kind, label, message, code, asked)
  values (v_id, 'store', left(trim(p_name), 100), left(nullif(trim(p_message), ''), 300), public._new_code(), true);
  return json_build_object('ok', true);
end $$;

-- ---------- Дитина: код батьків замість очікування ----------
-- p_kind: 'time' (з p_package або null і p_minutes) або 'store' (p_label — назва додатку)
create or replace function public.child_pin_grant(p_token text, p_kind text, p_package text, p_label text, p_minutes int, p_pin text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id  uuid := public._child_by_token(p_token);
  v_req public.requests;
  v_res text;
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  if p_kind not in ('time', 'store') then return json_build_object('error', 'bad_kind'); end if;

  -- Шукаємо або створюємо запит (на ньому рахуються спроби)
  select * into v_req from public.requests
  where child_id = v_id and kind = p_kind and status = 'pending'
    and (p_kind = 'store' or package is not distinct from nullif(p_package, ''))
  order by id desc limit 1;
  if not found then
    insert into public.requests (child_id, kind, package, label, minutes, code)
    values (v_id, p_kind, nullif(p_package, ''), left(coalesce(p_label, ''), 100), coalesce(p_minutes, 15), public._new_code())
    returning * into v_req;
  end if;
  if v_req.attempts >= 5 then return json_build_object('error', 'too_many'); end if;

  v_res := public._check_parent_pin(v_id, p_pin);
  if v_res = 'no_pin' then return json_build_object('error', 'no_pin'); end if;
  if v_res <> 'ok' then
    update public.requests set attempts = attempts + 1 where id = v_req.id;
    return json_build_object('error', 'wrong_code');
  end if;

  if p_minutes is not null then v_req.minutes := p_minutes; end if;
  update public.requests set minutes = v_req.minutes, child_seen = true where id = v_req.id;
  perform public._apply_request(v_req, true);
  return json_build_object('ok', true);
end $$;

-- ---------- Звіт телефону: у «вікні встановлення» нові додатки не чекають ----------
create or replace function public.child_report(p_token text, p_usage_today int, p_apps jsonb, p_protection_ok boolean)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id       uuid;
  v_was_ok   boolean;
  v_approve  boolean;
  v_first    boolean;
begin
  select s.child_id, c.protection_ok,
         c.approve_installs and not coalesce(c.install_until > now(), false)
    into v_id, v_was_ok, v_approve
  from public.child_secrets s join public.children c on c.id = s.child_id
  where s.device_token = p_token;
  if v_id is null then
    return json_build_object('error', 'unknown_device');
  end if;

  if jsonb_typeof(p_apps) = 'array' and jsonb_array_length(p_apps) between 1 and 1000 then
    v_first := not exists (select 1 from public.child_apps where child_id = v_id);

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

-- ---------- Правила для телефону: + вільний час, вікно встановлення, відповіді ----------
create or replace function public.child_poll(p_token text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_child   public.children;
  v_parent  public.profiles;
  v_locked  boolean;
  v_answers json;
begin
  select c.* into v_child
  from public.children c join public.child_secrets s on s.child_id = c.id
  where s.device_token = p_token;
  if not found then
    return json_build_object('error', 'unknown_device');
  end if;

  if v_child.locked and v_child.locked_until is not null and v_child.locked_until <= now() then
    update public.children set locked = false, locked_until = null where id = v_child.id;
    v_child.locked := false;
    v_child.locked_until := null;
  end if;
  v_locked := v_child.locked;

  update public.children set last_seen = now() where id = v_child.id;
  select * into v_parent from public.profiles where id = v_child.parent_id;

  -- Відповіді батьків, які дитина ще не бачила
  select coalesce(json_agg(json_build_object('kind', r.kind, 'label', r.label, 'package', r.package,
                                             'minutes', r.minutes, 'approved', r.status = 'approved')), '[]'::json)
    into v_answers
  from public.requests r
  where r.child_id = v_child.id and r.status <> 'pending' and not r.child_seen and r.kind <> 'remove';
  update public.requests set child_seen = true
  where child_id = v_child.id and status <> 'pending' and not child_seen;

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
    'free_until_ms', case when v_child.free_until > now() then (extract(epoch from v_child.free_until) * 1000)::bigint end,
    'install_until_ms', case when v_child.install_until > now() then (extract(epoch from v_child.install_until) * 1000)::bigint end,
    'daily_limit_min', v_child.daily_limit_min,
    'night_enabled', v_child.night_enabled,
    'night_start', to_char(v_child.night_start, 'HH24:MI'),
    'night_end', to_char(v_child.night_end, 'HH24:MI'),
    'approve_installs', v_child.approve_installs,
    'apps', coalesce((
      select json_agg(json_build_object(
        'package', a.package, 'label', a.label, 'blocked', a.blocked,
        'pending', a.pending, 'limit_min', a.limit_min,
        'free_until_ms', case when a.free_until > now() then (extract(epoch from a.free_until) * 1000)::bigint end))
      from public.child_apps a
      where a.child_id = v_child.id and (a.blocked or a.pending or a.limit_min is not null)
    ), '[]'::json),
    'sites', coalesce((
      select json_agg(b.domain) from public.blocked_sites b where b.child_id = v_child.id
    ), '[]'::json),
    'remove_requested', exists (
      select 1 from public.requests r where r.child_id = v_child.id and r.kind = 'remove' and r.status = 'pending'
    ),
    'pending_time', exists (
      select 1 from public.requests r where r.child_id = v_child.id and r.kind = 'time' and r.status = 'pending' and r.asked
    ),
    'answers', v_answers
  );
end $$;

revoke all on function public.child_request_time(text, text, text, int, text)          from public;
revoke all on function public.child_request_store(text, text, text)                     from public;
revoke all on function public.child_pin_grant(text, text, text, text, int, text)       from public;
grant execute on function public.child_request_time(text, text, text, int, text)       to anon, authenticated;
grant execute on function public.child_request_store(text, text, text)                  to anon, authenticated;
grant execute on function public.child_pin_grant(text, text, text, text, int, text)    to anon, authenticated;
grant execute on function public.child_poll(text)                                       to anon, authenticated;
grant execute on function public.child_report(text, int, jsonb, boolean)                to anon, authenticated;
grant execute on function public.parent_resolve_request(bigint, boolean)                to authenticated;

notify pgrst, 'reload schema';
