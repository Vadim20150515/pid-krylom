-- =============================================================
-- Під Крилом — оновлення 3: «Код батьків»
-- Батьки самі створюють свій код (4–8 цифр). Дитина вводить його,
-- щоб відкрити новий додаток або вимкнути батьківський контроль.
-- Як запустити: Supabase → SQL Editor → New query → вставити весь файл → Run
-- =============================================================

create table if not exists public.parent_secrets (
  parent_id  uuid primary key references auth.users on delete cascade,
  pin_hash   text not null,
  updated_at timestamptz not null default now()
);
alter table public.parent_secrets enable row level security;  -- без політик: прочитати не може ніхто

-- Батьки створюють або змінюють код
create or replace function public.parent_set_pin(p_pin text)
returns json language plpgsql security definer set search_path = public, extensions as $$
begin
  if auth.uid() is null then raise exception 'not signed in'; end if;
  if coalesce(p_pin, '') !~ '^[0-9]{4,8}$' then
    return json_build_object('error', 'bad_pin');
  end if;
  insert into public.parent_secrets (parent_id, pin_hash)
  values (auth.uid(), crypt(p_pin, gen_salt('bf')))
  on conflict (parent_id) do update set pin_hash = excluded.pin_hash, updated_at = now();
  return json_build_object('ok', true);
end $$;

create or replace function public.parent_has_pin()
returns boolean language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.parent_secrets where parent_id = auth.uid())
$$;

-- Перевірка коду батьків для дитини
create or replace function public._check_parent_pin(p_child uuid, p_pin text)
returns text language plpgsql stable security definer set search_path = public, extensions as $$
declare v_hash text;
begin
  select ps.pin_hash into v_hash
  from public.children c join public.parent_secrets ps on ps.parent_id = c.parent_id
  where c.id = p_child;
  if v_hash is null then return 'no_pin'; end if;
  if crypt(regexp_replace(coalesce(p_pin, ''), '\D', '', 'g'), v_hash) = v_hash then return 'ok'; end if;
  return 'wrong_code';
end $$;
revoke all on function public._check_parent_pin(uuid, text) from public, anon, authenticated;

-- Дитина вводить код батьків для нового додатку
create or replace function public.child_redeem(p_token text, p_package text, p_code text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id  uuid := public._child_by_token(p_token);
  v_req public.requests;
  v_res text;
begin
  if v_id is null then return json_build_object('error', 'unknown_device'); end if;
  select * into v_req from public.requests
  where child_id = v_id and kind = 'install' and package = p_package and status = 'pending'
  order by id desc limit 1;
  if not found then
    if exists (select 1 from public.child_apps where child_id = v_id and package = p_package and not pending and not blocked) then
      return json_build_object('ok', true);
    end if;
    return json_build_object('error', 'no_request');
  end if;
  if v_req.attempts >= 5 then return json_build_object('error', 'too_many'); end if;
  v_res := public._check_parent_pin(v_id, p_code);
  if v_res = 'no_pin' then return json_build_object('error', 'no_pin'); end if;
  if v_res <> 'ok' then
    update public.requests set attempts = attempts + 1 where id = v_req.id;
    return json_build_object('error', 'wrong_code');
  end if;
  update public.requests set status = 'approved' where id = v_req.id;
  update public.child_apps set pending = false, blocked = false where child_id = v_id and package = p_package;
  return json_build_object('ok', true);
end $$;

-- Дитина вводить код батьків, щоб вимкнути контроль
create or replace function public.child_confirm_removal(p_token text, p_code text)
returns json language plpgsql security definer set search_path = public as $$
declare
  v_id  uuid := public._child_by_token(p_token);
  v_req public.requests;
  v_res text;
begin
  if v_id is null then return json_build_object('ok', true, 'removed', true); end if;
  select * into v_req from public.requests
  where child_id = v_id and kind = 'remove' and status = 'pending' order by id desc limit 1;
  if not found then return json_build_object('error', 'no_request'); end if;
  if v_req.attempts >= 5 then return json_build_object('error', 'too_many'); end if;
  v_res := public._check_parent_pin(v_id, p_code);
  if v_res = 'no_pin' then return json_build_object('error', 'no_pin'); end if;
  if v_res <> 'ok' then
    update public.requests set attempts = attempts + 1 where id = v_req.id;
    return json_build_object('error', 'wrong_code');
  end if;
  delete from public.children where id = v_id;
  return json_build_object('ok', true, 'removed', true);
end $$;

revoke all on function public.parent_set_pin(text) from public;
revoke all on function public.parent_has_pin() from public;
grant execute on function public.parent_set_pin(text) to authenticated;
grant execute on function public.parent_has_pin() to authenticated;
grant execute on function public.child_redeem(text, text, text) to anon, authenticated;
grant execute on function public.child_confirm_removal(text, text) to anon, authenticated;

notify pgrst, 'reload schema';
