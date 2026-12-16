-- S.A.M CHAT Migration 0002: Production Email OTP Authentication, Approved Emails & Strict RLS
-- Preserves existing 0001 schema and existing users safely without data loss.

-- 1. PROFILES: Add email support, keep phone_e164 optional for backward compatibility
alter table public.profiles
  add column if not exists email text;

alter table public.profiles
  alter column phone_e164 drop not null;

-- Backfill email from auth.users for existing profiles
update public.profiles p
set email = lower(trim(u.email))
from auth.users u
where p.id = u.id
  and p.email is null
  and u.email is not null;

do $$
begin
  if not exists (
    select 1 from pg_constraint where conname = 'profiles_email_format_chk'
  ) then
    alter table public.profiles
      add constraint profiles_email_format_chk
      check (email is null or email ~* '^[^@\s]+@[^@\s]+\.[^@\s]+$');
  end if;
end $$;

create unique index if not exists idx_profiles_email_lower
  on public.profiles (lower(email))
  where email is not null;

create index if not exists idx_profiles_approval_role
  on public.profiles (approval_status, role);

-- Prevent non-admin users from escalating their own role or approval_status via PostgREST
create or replace function public.prevent_profile_privilege_escalation()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  if current_setting('role', true) = 'service_role' then
    return new;
  end if;

  if not public.is_admin(auth.uid()) then
    if new.role is distinct from old.role then
      raise exception 'Only administrators may modify account roles.';
    end if;
    if new.approval_status is distinct from old.approval_status then
      raise exception 'Only server authorization or administrators may modify approval_status.';
    end if;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_profiles_prevent_escalation on public.profiles;
create trigger trg_profiles_prevent_escalation
  before update on public.profiles
  for each row execute function public.prevent_profile_privilege_escalation();

-- 2. APPROVED EMAILS (Replaces legacy approved_numbers allowlist)
create table if not exists public.approved_emails (
  id uuid primary key default gen_random_uuid(),
  email text not null check (email ~* '^[^@\s]+@[^@\s]+\.[^@\s]+$'),
  note text default '',
  is_active boolean not null default true,
  added_by uuid references public.profiles(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create unique index if not exists idx_approved_emails_email_lower
  on public.approved_emails (lower(email));

create index if not exists idx_approved_emails_active
  on public.approved_emails (is_active)
  where is_active = true;

drop trigger if exists trg_approved_emails_updated on public.approved_emails;
create trigger trg_approved_emails_updated
  before update on public.approved_emails
  for each row execute function public.set_updated_at();

alter table public.approved_emails enable row level security;

drop policy if exists "approved_emails_admin_all" on public.approved_emails;
create policy "approved_emails_admin_all" on public.approved_emails
  for all
  using (public.is_admin(auth.uid()))
  with check (public.is_admin(auth.uid()));

comment on table public.approved_numbers is
  'Deprecated in migration 0002; retained read-compatible for legacy phone rows. Use public.approved_emails.';

-- 3. INVITATIONS: Support target_email and single-use atomic claiming
alter table public.invitations
  add column if not exists target_email text,
  add column if not exists claimed_at timestamptz;

do $$
begin
  if not exists (
    select 1 from pg_constraint where conname = 'invitations_target_email_format_chk'
  ) then
    alter table public.invitations
      add constraint invitations_target_email_format_chk
      check (target_email is null or target_email ~* '^[^@\s]+@[^@\s]+\.[^@\s]+$');
  end if;
end $$;

create index if not exists idx_invitations_target_email_lower
  on public.invitations (lower(target_email))
  where target_email is not null;

create index if not exists idx_invitations_active_hash
  on public.invitations (code_hash)
  where status = 'active' and revoked_at is null and claimed_by is null;

drop policy if exists "invitations_admin_all" on public.invitations;
create policy "invitations_admin_all" on public.invitations
  for all
  using (public.is_admin(auth.uid()))
  with check (public.is_admin(auth.uid()));

-- 4. SCOPED USERNAME SEARCH RPC: Require approved caller, never expose email or phone_e164
create or replace function public.search_user_by_username(query_username text)
returns table (
  id uuid,
  username text,
  display_name text,
  avatar_path text,
  is_online boolean
)
language sql
stable
security definer
set search_path = public
as $$
  select p.id, p.username, p.display_name, p.avatar_path, p.is_online
  from public.profiles p
  where public.is_approved_user(auth.uid())
    and p.approval_status = 'approved'
    and p.id <> auth.uid()
    and lower(p.username) = lower(trim(query_username))
    and not exists (
      select 1 from public.blocks b
      where (b.blocker_id = auth.uid() and b.blocked_id = p.id)
         or (b.blocker_id = p.id and b.blocked_id = auth.uid())
    );
$$;

-- 5. STRICT APPROVAL ENFORCEMENT ACROSS ALL PRIVATE DATA TABLES
-- Unapproved, pending, rejected, or suspended users cannot read/write chats, contacts, calls, or media.

-- Profiles: ensure self-update checks match auth.uid() and never bypass privilege trigger
drop policy if exists "profiles_update_self" on public.profiles;
create policy "profiles_update_self" on public.profiles
  for update using (id = auth.uid())
  with check (id = auth.uid());

-- Conversations & Members
drop policy if exists "conversations_member_select" on public.conversations;
create policy "conversations_member_select" on public.conversations
  for select using (
    public.is_approved_user(auth.uid())
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = conversations.id and cm.user_id = auth.uid()
    )
  );

drop policy if exists "conv_members_select" on public.conversation_members;
create policy "conv_members_select" on public.conversation_members
  for select using (
    public.is_approved_user(auth.uid())
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = conversation_members.conversation_id and cm.user_id = auth.uid()
    )
  );

drop policy if exists "conv_members_admin_or_creator_insert" on public.conversation_members;
create policy "conv_members_admin_or_creator_insert" on public.conversation_members
  for insert with check (
    public.is_approved_user(auth.uid())
    and (
      user_id = auth.uid()
      or exists (
        select 1 from public.conversation_members cm
        where cm.conversation_id = conversation_members.conversation_id
          and cm.user_id = auth.uid()
          and cm.role = 'admin'
      )
      or exists (
        select 1 from public.conversations c
        where c.id = conversation_members.conversation_id and c.created_by = auth.uid()
      )
    )
  );

drop policy if exists "conv_members_self_update_or_delete" on public.conversation_members;
create policy "conv_members_self_update_or_delete" on public.conversation_members
  for update using (public.is_approved_user(auth.uid()) and user_id = auth.uid());

drop policy if exists "conv_members_delete" on public.conversation_members;
create policy "conv_members_delete" on public.conversation_members
  for delete using (
    public.is_approved_user(auth.uid())
    and (
      user_id = auth.uid()
      or exists (
        select 1 from public.conversation_members cm
        where cm.conversation_id = conversation_members.conversation_id
          and cm.user_id = auth.uid()
          and cm.role = 'admin'
      )
    )
  );

-- Messages
drop policy if exists "messages_member_select" on public.messages;
create policy "messages_member_select" on public.messages
  for select using (
    public.is_approved_user(auth.uid())
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = messages.conversation_id and cm.user_id = auth.uid()
    )
  );

drop policy if exists "messages_sender_update" on public.messages;
create policy "messages_sender_update" on public.messages
  for update using (public.is_approved_user(auth.uid()) and sender_id = auth.uid());

-- Receipts & Attachments
drop policy if exists "receipts_member_all" on public.message_receipts;
create policy "receipts_member_all" on public.message_receipts
  for all using (
    public.is_approved_user(auth.uid())
    and (
      user_id = auth.uid()
      or exists (
        select 1 from public.messages m
        join public.conversation_members cm on cm.conversation_id = m.conversation_id
        where m.id = message_receipts.message_id and cm.user_id = auth.uid()
      )
    )
  );

drop policy if exists "attachments_member_select" on public.attachments;
create policy "attachments_member_select" on public.attachments
  for select using (
    public.is_approved_user(auth.uid())
    and exists (
      select 1 from public.messages m
      join public.conversation_members cm on cm.conversation_id = m.conversation_id
      where m.id = attachments.message_id and cm.user_id = auth.uid()
    )
  );

drop policy if exists "attachments_uploader_insert" on public.attachments;
create policy "attachments_uploader_insert" on public.attachments
  for insert with check (public.is_approved_user(auth.uid()) and uploader_id = auth.uid());

-- Calls, Friend Requests, Friends, Blocks, Devices, Push Tokens
drop policy if exists "calls_participant_all" on public.calls;
create policy "calls_participant_all" on public.calls
  for all using (
    public.is_approved_user(auth.uid())
    and (caller_id = auth.uid() or callee_id = auth.uid())
  )
  with check (
    public.is_approved_user(auth.uid())
    and caller_id = auth.uid()
  );

drop policy if exists "friend_requests_participant" on public.friend_requests;
create policy "friend_requests_participant" on public.friend_requests
  for all using (
    public.is_approved_user(auth.uid())
    and (from_user_id = auth.uid() or to_user_id = auth.uid())
  )
  with check (
    public.is_approved_user(auth.uid())
    and (from_user_id = auth.uid() or to_user_id = auth.uid())
  );

drop policy if exists "friends_own" on public.friends;
create policy "friends_own" on public.friends
  for all using (public.is_approved_user(auth.uid()) and user_id = auth.uid())
  with check (public.is_approved_user(auth.uid()) and user_id = auth.uid());

drop policy if exists "blocks_own" on public.blocks;
create policy "blocks_own" on public.blocks
  for all using (public.is_approved_user(auth.uid()) and blocker_id = auth.uid())
  with check (public.is_approved_user(auth.uid()) and blocker_id = auth.uid());

drop policy if exists "devices_own_all" on public.devices;
create policy "devices_own_all" on public.devices
  for all using (public.is_approved_user(auth.uid()) and user_id = auth.uid())
  with check (public.is_approved_user(auth.uid()) and user_id = auth.uid());

drop policy if exists "push_tokens_own_all" on public.push_tokens;
create policy "push_tokens_own_all" on public.push_tokens
  for all using (public.is_approved_user(auth.uid()) and user_id = auth.uid())
  with check (public.is_approved_user(auth.uid()) and user_id = auth.uid());

-- Storage policies: restrict encrypted-media access to approved users & conversation attachments
drop policy if exists "encrypted_media_authenticated_upload" on storage.objects;
create policy "encrypted_media_authenticated_upload" on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'encrypted-media'
    and public.is_approved_user(auth.uid())
    and auth.uid()::text = (storage.foldername(name))[1]
  );

drop policy if exists "encrypted_media_authenticated_read" on storage.objects;
create policy "encrypted_media_authenticated_read" on storage.objects
  for select to authenticated
  using (
    bucket_id = 'encrypted-media'
    and public.is_approved_user(auth.uid())
    and (
      auth.uid()::text = (storage.foldername(name))[1]
      or exists (
        select 1 from public.attachments a
        join public.messages m on m.id = a.message_id
        join public.conversation_members cm on cm.conversation_id = m.conversation_id
        where a.storage_path = name and cm.user_id = auth.uid()
      )
    )
  );
