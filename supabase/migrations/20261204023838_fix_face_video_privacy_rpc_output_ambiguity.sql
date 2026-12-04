create or replace function public.face_video_get_privacy_settings()
returns table (
    user_id uuid,
    last_seen_visibility text,
    read_receipts_enabled boolean,
    updated_at timestamptz
)
language plpgsql
security invoker
set search_path = ''
as $function$
declare
    v_user_id uuid := (select auth.uid());
begin
    if v_user_id is null then
        raise exception 'Authentication required';
    end if;

    insert into public.face_video_privacy_settings (user_id)
    values (v_user_id)
    on conflict on constraint face_video_privacy_settings_pkey do nothing;

    return query
    select s.user_id, s.last_seen_visibility, s.read_receipts_enabled, s.updated_at
    from public.face_video_privacy_settings as s
    where s.user_id = v_user_id;
end;
$function$;

create or replace function public.face_video_set_privacy_settings(
    p_last_seen_visibility text,
    p_read_receipts_enabled boolean
)
returns table (
    user_id uuid,
    last_seen_visibility text,
    read_receipts_enabled boolean,
    updated_at timestamptz
)
language plpgsql
security invoker
set search_path = ''
as $function$
declare
    v_user_id uuid := (select auth.uid());
begin
    if v_user_id is null then
        raise exception 'Authentication required';
    end if;

    if p_last_seen_visibility is null
       or p_last_seen_visibility not in ('everyone', 'friends', 'nobody') then
        raise exception 'Invalid last-seen visibility';
    end if;

    if p_read_receipts_enabled is null then
        raise exception 'Read-receipts setting is required';
    end if;

    insert into public.face_video_privacy_settings (
        user_id, last_seen_visibility, read_receipts_enabled, updated_at
    )
    values (
        v_user_id, p_last_seen_visibility, p_read_receipts_enabled, now()
    )
    on conflict on constraint face_video_privacy_settings_pkey do update
       set last_seen_visibility = excluded.last_seen_visibility,
           read_receipts_enabled = excluded.read_receipts_enabled,
           updated_at = now();

    return query
    select s.user_id, s.last_seen_visibility, s.read_receipts_enabled, s.updated_at
    from public.face_video_privacy_settings as s
    where s.user_id = v_user_id;
end;
$function$;

revoke all on function public.face_video_get_privacy_settings() from public, anon;
grant execute on function public.face_video_get_privacy_settings() to authenticated;
revoke all on function public.face_video_set_privacy_settings(text, boolean) from public, anon;
grant execute on function public.face_video_set_privacy_settings(text, boolean) to authenticated;
