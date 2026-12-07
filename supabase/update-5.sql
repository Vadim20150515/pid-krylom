-- =============================================================
-- Під Крилом — оновлення 5
-- Шкільний час, «Завжди дозволені» додатки, ліміт по днях тижня,
-- заряд батареї телефону дитини.
-- Як запустити: Supabase → SQL Editor → New query → вставити весь файл → Run
-- =============================================================

alter table public.children add column if not exists school_enabled     boolean not null default false;
alter table public.children add column if not exists school_start       time    not null default '08:30';
alter table public.children add column if not exists school_end         time    not null default '14:00';
alter table public.children add column if not exists school_days        int[]   not null default '{1,2,3,4,5}';
alter table public.children add column if not exists school_breaks      jsonb   not null default '[]';
alter table public.children add column if not exists weekly_limits      jsonb;          -- {"1":120,...,"7":240}; null — однаковий ліміт
alter table public.children add column if not exists unlimited_at_night boolean not null default false;
alter table public.children add column if not exists battery            int;
alter table public.children add column if not exists charging           boolean;
alter table public.child_apps add column if not exists unlimited        boolean not null default false;

-- Звіт телефону з батареєю (стара версія без батареї теж працює)
create or replace function public.child_report(p_token text, p_usage_today int, p_apps jsonb, p_protection_ok boolean,
                                               p_battery int, p_charging boolean)
returns json language plpgsql security definer set search_path = public as $$
declare v_res json;
begin
  v_res := public.child_report(p_token, p_usage_today, p_apps, p_protection_ok);
  update public.children
  set battery = case when p_battery between 0 and 100 then p_battery end, charging = p_charging
  where id = public._child_by_token(p_token);
  return v_res;
end $$;

-- Правила для телефону: + шкільний час, ліміти по днях, «завжди дозволені»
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
    'weekly_limits', v_child.weekly_limits,
    'night_enabled', v_child.night_enabled,
    'night_start', to_char(v_child.night_start, 'HH24:MI'),
    'night_end', to_char(v_child.night_end, 'HH24:MI'),
    'unlimited_at_night', v_child.unlimited_at_night,
    'school_enabled', v_child.school_enabled,
    'school_start', to_char(v_child.school_start, 'HH24:MI'),
    'school_end', to_char(v_child.school_end, 'HH24:MI'),
    'school_days', to_json(v_child.school_days),
    'school_breaks', v_child.school_breaks,
    'approve_installs', v_child.approve_installs,
    'apps', coalesce((
      select json_agg(json_build_object(
        'package', a.package, 'label', a.label, 'blocked', a.blocked,
        'pending', a.pending, 'limit_min', a.limit_min, 'unlimited', a.unlimited,
        'free_until_ms', case when a.free_until > now() then (extract(epoch from a.free_until) * 1000)::bigint end))
      from public.child_apps a
      where a.child_id = v_child.id and (a.blocked or a.pending or a.limit_min is not null or a.unlimited)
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

revoke all on function public.child_report(text, int, jsonb, boolean, int, boolean) from public;
grant execute on function public.child_report(text, int, jsonb, boolean, int, boolean) to anon, authenticated;
grant execute on function public.child_poll(text) to anon, authenticated;

notify pgrst, 'reload schema';
