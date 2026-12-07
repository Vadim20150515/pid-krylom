-- =============================================================
-- Під Крилом — схема бази даних Supabase
-- Як запустити: Supabase → SQL Editor → New query → вставити весь файл → Run
-- Файл можна запускати повторно: він нічого не ламає.
-- =============================================================

create extension if not exists pgcrypto with schema extensions;

-- ---------- Таблиці ----------

-- Профіль батька/матері (створюється автоматично при реєстрації)
create table if not exists public.profiles (
  id          uuid primary key references auth.users on delete cascade,
  name        text not null default '',
  role        text not null default 'dad' check (role in ('dad', 'mom')),
  created_at  timestamptz not null default now()
);

-- Дитина = один телефон дитини
create table if not exists public.children (
  id               uuid primary key default gen_random_uuid(),
  parent_id        uuid references auth.users on delete set null,
  name             text not null,
  device_model     text,
  pair_code        text unique,
  login_email      text unique,
  locked           boolean not null default false,
  daily_limit_min  int check (daily_limit_min is null or daily_limit_min > 0),
  night_enabled    boolean not null default false,
  night_start      time not null default '21:00',
  night_end        time not null default '07:00',
  usage_today_min  int not null default 0,
  protection_ok    boolean not null default false,
  last_seen        timestamptz,
  created_at       timestamptz not null default now()
);

-- Секрети телефону дитини. Ні батьки, ні дитина не читають їх напряму.
create table if not exists public.child_secrets (
  child_id       uuid primary key references public.children on delete cascade,
  device_token   text not null unique,
  password_hash  text
);

-- Додатки на телефоні дитини
create table if not exists public.child_apps (
  child_id        uuid not null references public.children on delete cascade,
  package         text not null,
  label           text not null,
  blocked         boolean not null default false,
  limit_min       int check (limit_min is null or limit_min > 0),
  used_today_min  int not null default 0,
  primary key (child_id, package)
);

-- Заборонені сайти
create table if not exists public.blocked_sites (
  child_id    uuid not null references public.children on delete cascade,
  domain      text not null,
  created_at  timestamptz not null default now(),
  primary key (child_id, domain)
);

-- Події для батьків (вхід на новому телефоні, вимкнений захист)
create table if not exists public.events (
  id          bigserial primary key,
  child_id    uuid not null references public.children on delete cascade,
  kind        text not null,
  message     text not null,
  created_at  timestamptz not null default now()
);

-- ---------- Захист рядків (RLS) ----------

alter table public.profiles      enable row level security;
alter table public.children      enable row level security;
alter table public.child_secrets enable row level security;  -- без політик = доступ закрито
alter table public.child_apps    enable row level security;
alter table public.blocked_sites enable row level security;
alter table public.events        enable row level security;

drop policy if exists "own profile" on public.profiles;
create policy "own profile" on public.profiles
  for all using (id = auth.uid()) with check (id = auth.uid());

drop policy if exists "own children" on public.children;
create policy "own children" on public.children
  for all using (parent_id = auth.uid()) with check (parent_id = auth.uid());

drop policy if exists "own child apps" on public.child_apps;
create policy "own child apps" on public.child_apps
  for all using (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()))
  with check (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()));

drop policy if exists "own child sites" on public.blocked_sites;
create policy "own child sites" on public.blocked_sites
  for all using (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()))
  with check (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()));

drop policy if exists "own child events" on public.events;
create policy "own child events" on public.events
  for select using (exists (select 1 from public.children c where c.id = child_id and c.parent_id = auth.uid()));

-- ---------- Профіль при реєстрації ----------

create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  insert into public.profiles (id, name, role)
  values (
    new.id,
    coalesce(new.raw_user_meta_data ->> 'name', ''),
    case when new.raw_user_meta_data ->> 'role' = 'mom' then 'mom' else 'dad' end
  )
  on conflict (id) do nothing;
  return new;
end $$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------- Функції для телефону дитини ----------

-- 1. Дитина обрала «Я дитина» і ввела ім'я: створюємо запис і код
create or replace function public.child_register(p_name text, p_device text)
returns json language plpgsql security definer set search_path = public, extensions as $$
declare
  v_id    uuid;
  v_code  text;
  v_token text := encode(gen_random_bytes(32), 'hex');
begin
  if coalesce(trim(p_name), '') = '' or length(p_name) > 40 then
    raise exception 'bad name';
  end if;
  loop
    v_code := lpad((floor(random() * 1000000))::int::text, 6, '0');
    exit when not exists (select 1 from public.children where pair_code = v_code);
  end loop;
  insert into public.children (name, device_model, pair_code)
  values (trim(p_name), left(p_device, 80), v_code)
  returning id into v_id;
  insert into public.child_secrets (child_id, device_token) values (v_id, v_token);
  return json_build_object('child_id', v_id, 'token', v_token, 'code', v_code);
end $$;

-- 2. Телефон дитини кожні ~15 с забирає правила
create or replace function public.child_poll(p_token text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_child public.children;
  v_parent public.profiles;
begin
  select c.* into v_child
  from public.children c join public.child_secrets s on s.child_id = c.id
  where s.device_token = p_token;
  if not found then
    return json_build_object('error', 'unknown_device');
  end if;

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
    'locked', v_child.locked,
    'daily_limit_min', v_child.daily_limit_min,
    'night_enabled', v_child.night_enabled,
    'night_start', to_char(v_child.night_start, 'HH24:MI'),
    'night_end', to_char(v_child.night_end, 'HH24:MI'),
    'apps', coalesce((
      select json_agg(json_build_object('package', a.package, 'blocked', a.blocked, 'limit_min', a.limit_min))
      from public.child_apps a
      where a.child_id = v_child.id and (a.blocked or a.limit_min is not null)
    ), '[]'::json),
    'sites', coalesce((
      select json_agg(b.domain) from public.blocked_sites b where b.child_id = v_child.id
    ), '[]'::json)
  );
end $$;

-- 3. Телефон дитини надсилає список додатків і час використання
-- p_apps = [{"package":"com.zhiliaoapp.musically","label":"TikTok","used":42}, ...]
create or replace function public.child_report(p_token text, p_usage_today int, p_apps jsonb, p_protection_ok boolean)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id uuid;
  v_was_ok boolean;
begin
  select s.child_id, c.protection_ok into v_id, v_was_ok
  from public.child_secrets s join public.children c on c.id = s.child_id
  where s.device_token = p_token;
  if v_id is null then
    return json_build_object('error', 'unknown_device');
  end if;

  if jsonb_typeof(p_apps) = 'array' and jsonb_array_length(p_apps) between 1 and 1000 then
    insert into public.child_apps (child_id, package, label, used_today_min)
    select v_id, left(x ->> 'package', 200), left(coalesce(x ->> 'label', x ->> 'package'), 100),
           greatest(0, coalesce((x ->> 'used')::int, 0))
    from jsonb_array_elements(p_apps) x
    where coalesce(x ->> 'package', '') <> ''
    on conflict (child_id, package)
    do update set label = excluded.label, used_today_min = excluded.used_today_min;

    delete from public.child_apps a
    where a.child_id = v_id
      and not exists (select 1 from jsonb_array_elements(p_apps) x where x ->> 'package' = a.package);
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

-- 4. Дитина входить зі своїм email і паролем (наприклад, на новому телефоні)
create or replace function public.child_login(p_email text, p_password text, p_device text)
returns json language plpgsql security definer set search_path = public, extensions as $$
declare
  v_id    uuid;
  v_token text := encode(gen_random_bytes(32), 'hex');
begin
  select c.id into v_id
  from public.children c join public.child_secrets s on s.child_id = c.id
  where c.login_email = lower(trim(p_email))
    and s.password_hash is not null
    and s.password_hash = crypt(p_password, s.password_hash);
  if v_id is null then
    return json_build_object('error', 'wrong_login');
  end if;

  update public.child_secrets set device_token = v_token where child_id = v_id;
  update public.children set device_model = left(p_device, 80), last_seen = now() where id = v_id;
  insert into public.events (child_id, kind, message)
  values (v_id, 'new_device', 'Дитина увійшла на пристрої: ' || coalesce(left(p_device, 80), 'невідомий'));

  return json_build_object('child_id', v_id, 'token', v_token);
end $$;

-- ---------- Функції для батьків ----------

-- 5. Батько вводить код з телефону дитини
create or replace function public.parent_claim(p_code text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_child public.children;
begin
  if auth.uid() is null then
    raise exception 'not signed in';
  end if;
  update public.children
  set parent_id = auth.uid(), pair_code = null
  where pair_code = regexp_replace(p_code, '\D', '', 'g')
    and parent_id is null
    and created_at > now() - interval '2 days'
  returning * into v_child;
  if not found then
    return json_build_object('error', 'wrong_code');
  end if;
  return json_build_object('child_id', v_child.id, 'name', v_child.name);
end $$;

-- 6. Батько створює або змінює email і пароль дитини
create or replace function public.parent_set_child_login(p_child uuid, p_email text, p_password text)
returns json language plpgsql security definer set search_path = public, extensions as $$
begin
  if not exists (select 1 from public.children where id = p_child and parent_id = auth.uid()) then
    return json_build_object('error', 'not_your_child');
  end if;
  if length(coalesce(p_password, '')) < 6 then
    return json_build_object('error', 'short_password');
  end if;
  if exists (select 1 from public.children where login_email = lower(trim(p_email)) and id <> p_child) then
    return json_build_object('error', 'email_taken');
  end if;
  update public.children set login_email = lower(trim(p_email)) where id = p_child;
  update public.child_secrets set password_hash = crypt(p_password, gen_salt('bf')) where child_id = p_child;
  return json_build_object('ok', true);
end $$;

-- ---------- Доступи до функцій ----------

revoke all on function public.child_register(text, text)                    from public;
revoke all on function public.child_poll(text)                              from public;
revoke all on function public.child_report(text, int, jsonb, boolean)       from public;
revoke all on function public.child_login(text, text, text)                 from public;
revoke all on function public.parent_claim(text)                            from public;
revoke all on function public.parent_set_child_login(uuid, text, text)      from public;

grant execute on function public.child_register(text, text)               to anon, authenticated;
grant execute on function public.child_poll(text)                         to anon, authenticated;
grant execute on function public.child_report(text, int, jsonb, boolean)  to anon, authenticated;
grant execute on function public.child_login(text, text, text)            to anon, authenticated;
grant execute on function public.parent_claim(text)                       to authenticated;
grant execute on function public.parent_set_child_login(uuid, text, text) to authenticated;
