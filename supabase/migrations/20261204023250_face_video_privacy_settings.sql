-- Real privacy controls for A-Chat presence and message read receipts.
-- Defaults preserve the current behaviour for existing and new accounts.

create table if not exists public.face_video_privacy_settings (
    user_id uuid primary key references auth.users(id) on delete cascade,
    last_seen_visibility text not null default 'everyone'
        check (last_seen_visibility in ('everyone', 'friends', 'nobody')),
    read_receipts_enabled boolean not null default true,
    updated_at timestamptz not null default now()
);

alter table public.face_video_privacy_settings enable row level security;

revoke all on table public.face_video_privacy_settings from anon, authenticated;
grant select, insert, update on table public.face_video_privacy_settings to authenticated;

drop policy if exists face_video_privacy_settings_select_own
    on public.face_video_privacy_settings;
create policy face_video_privacy_settings_select_own
on public.face_video_privacy_settings
for select to authenticated
using (user_id = (select auth.uid()));

drop policy if exists face_video_privacy_settings_insert_own
    on public.face_video_privacy_settings;
create policy face_video_privacy_settings_insert_own
on public.face_video_privacy_settings
for insert to authenticated
with check (user_id = (select auth.uid()));

drop policy if exists face_video_privacy_settings_update_own
    on public.face_video_privacy_settings;
create policy face_video_privacy_settings_update_own
on public.face_video_privacy_settings
for update to authenticated
using (user_id = (select auth.uid()))
with check (user_id = (select auth.uid()));

insert into public.face_video_privacy_settings (user_id)
select p.id
from public.face_video_profiles p
on conflict (user_id) do nothing;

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
    from public.face_video_privacy_settings s
    where s.user_id = v_user_id;
end;
$function$;

revoke all on function public.face_video_get_privacy_settings() from public, anon;
grant execute on function public.face_video_get_privacy_settings() to authenticated;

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
    from public.face_video_privacy_settings s
    where s.user_id = v_user_id;
end;
$function$;

revoke all on function public.face_video_set_privacy_settings(text, boolean) from public, anon;
grant execute on function public.face_video_set_privacy_settings(text, boolean) to authenticated;

-- Called by the online-presence RLS policy. SECURITY DEFINER is necessary because
-- the viewer must inspect another user's privacy setting and friendship row.
create or replace function face_video_private.face_video_can_view_presence(
    p_target_user_id uuid
)
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
    select case
        when (select auth.uid()) is null then false
        when p_target_user_id = (select auth.uid()) then true
        else case coalesce(
            (
                select settings.last_seen_visibility
                from public.face_video_privacy_settings settings
                where settings.user_id = p_target_user_id
            ),
            'everyone'
        )
            when 'everyone' then true
            when 'friends' then exists (
                select 1
                from public.face_video_friendships friendship
                where friendship.status = 'accepted'
                  and (
                      (friendship.user_low = p_target_user_id
                       and friendship.user_high = (select auth.uid()))
                      or
                      (friendship.user_high = p_target_user_id
                       and friendship.user_low = (select auth.uid()))
                  )
            )
            else false
        end
    end;
$function$;

revoke all on function face_video_private.face_video_can_view_presence(uuid)
    from public, anon, authenticated;
grant execute on function face_video_private.face_video_can_view_presence(uuid)
    to authenticated;

drop policy if exists face_video_online_presence_read
    on public.face_video_online_presence;
create policy face_video_online_presence_read
on public.face_video_online_presence
for select to authenticated
using (
    user_id = (select auth.uid())
    or face_video_private.face_video_can_view_presence(user_id)
);

-- Stop the old global Realtime presence topic. Its channel-wide policy cannot
-- enforce per-user friend-only visibility; the app now uses the RLS-filtered
-- database heartbeat as the single source of online state.
drop policy if exists face_video_presence_read on realtime.messages;
drop policy if exists face_video_presence_write on realtime.messages;

-- A user who disables read receipts still clears their own unread counter,
-- and their messages remain marked as delivered, but read_at is not exposed.
create or replace function public.face_video_mark_chat_read(p_chat_id uuid)
returns void
language plpgsql
security invoker
set search_path = ''
as $function$
declare
    v_user_id uuid := (select auth.uid());
    v_read_receipts_enabled boolean;
begin
    if v_user_id is null then
        raise exception 'Authentication required';
    end if;

    if not face_video_private.face_video_is_chat_member(p_chat_id) then
        raise exception 'Chat membership required';
    end if;

    select coalesce(
        (
            select settings.read_receipts_enabled
            from public.face_video_privacy_settings settings
            where settings.user_id = v_user_id
        ),
        true
    )
    into v_read_receipts_enabled;

    insert into public.face_video_chat_read_state (chat_id, user_id, last_read_at)
    values (p_chat_id, v_user_id, now())
    on conflict (chat_id, user_id)
    do update set last_read_at = excluded.last_read_at;

    update public.face_video_message_receipts
       set delivered_at = coalesce(delivered_at, now()),
           read_at = case
               when v_read_receipts_enabled then coalesce(read_at, now())
               else read_at
           end
     where chat_id = p_chat_id
       and recipient_id = v_user_id
       and (
           delivered_at is null
           or (v_read_receipts_enabled and read_at is null)
       );
end;
$function$;

revoke all on function public.face_video_mark_chat_read(uuid) from public, anon;
grant execute on function public.face_video_mark_chat_read(uuid) to authenticated;

-- If a viewer disables read receipts, they no longer receive other people's
-- read receipts either. The recipient can still read their own receipt rows
-- to support delivery processing.
drop policy if exists face_video_receipts_select_participants
    on public.face_video_message_receipts;
create policy face_video_receipts_select_participants
on public.face_video_message_receipts
for select to authenticated
using (
    face_video_private.face_video_is_chat_member(chat_id)
    and (
        recipient_id = (select auth.uid())
        or (
            sender_id = (select auth.uid())
            and coalesce(
                (
                    select settings.read_receipts_enabled
                    from public.face_video_privacy_settings settings
                    where settings.user_id = (select auth.uid())
                ),
                true
            )
        )
    )
);
