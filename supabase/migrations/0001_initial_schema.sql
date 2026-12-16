-- S.A.M CHAT PostgreSQL / Supabase Initial Schema & Row Level Security
-- Zero plaintext private messages are stored on the backend.

create extension if not exists "pgcrypto";

-- Helper: updated_at trigger
create or replace function public.set_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

-- 1. PROFILES
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text unique not null check (char_length(username) between 3 and 32 and username ~ '^[a-z0-9_]+$'),
  display_name text not null check (char_length(display_name) between 1 and 64),
  phone_e164 text unique not null,
  avatar_path text,
  bio text default '',
  approval_status text not null default 'pending' check (approval_status in ('pending', 'approved', 'rejected', 'suspended')),
  role text not null default 'member' check (role in ('member', 'admin')),
  is_online boolean not null default false,
  last_seen_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_profiles_updated before update on public.profiles
  for each row execute function public.set_updated_at();

-- Helper: Server-side admin check
create or replace function public.is_admin(uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1 from public.profiles
    where id = uid and role = 'admin' and approval_status = 'approved'
  );
$$;

-- Helper: Approved member check
create or replace function public.is_approved_user(uid uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1 from public.profiles
    where id = uid and approval_status = 'approved'
  );
$$;

-- 2. APPROVED NUMBERS (Admin-managed allowlist)
create table if not exists public.approved_numbers (
  id uuid primary key default gen_random_uuid(),
  phone_e164 text unique not null,
  note text default '',
  is_active boolean not null default true,
  added_by uuid references public.profiles(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_approved_numbers_updated before update on public.approved_numbers
  for each row execute function public.set_updated_at();

-- 3. INVITATIONS (Hashed codes, expiration, revocation)
create table if not exists public.invitations (
  id uuid primary key default gen_random_uuid(),
  code_hash text unique not null,
  code_hint text not null,
  target_phone_e164 text,
  created_by uuid not null references public.profiles(id) on delete cascade,
  claimed_by uuid references public.profiles(id) on delete set null,
  expires_at timestamptz not null,
  revoked_at timestamptz,
  status text not null default 'active' check (status in ('active', 'claimed', 'revoked', 'expired')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_invitations_updated before update on public.invitations
  for each row execute function public.set_updated_at();

-- 4. DEVICES
create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_name text not null,
  platform text not null default 'android',
  keystore_backed boolean not null default true,
  last_active_at timestamptz not null default now(),
  revoked_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_devices_user on public.devices(user_id);
create trigger trg_devices_updated before update on public.devices
  for each row execute function public.set_updated_at();

-- 5. IDENTITY KEYS (Public keys only — private keys NEVER leave device Keystore)
create table if not exists public.identity_keys (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  key_algorithm text not null default 'ECDH-P256-AES256GCM',
  public_key_b64 text not null,
  key_fingerprint text not null,
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (user_id, device_id)
);
create trigger trg_identity_keys_updated before update on public.identity_keys
  for each row execute function public.set_updated_at();

-- 6. PREKEYS (Signed ephemeral one-time / medium-term public prekeys)
create table if not exists public.prekeys (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  key_id bigint not null,
  public_prekey_b64 text not null,
  signature_b64 text not null,
  consumed_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (device_id, key_id)
);
create index if not exists idx_prekeys_unconsumed on public.prekeys(user_id, device_id) where consumed_at is null;
create trigger trg_prekeys_updated before update on public.prekeys
  for each row execute function public.set_updated_at();

-- 7. CONVERSATIONS
create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  type text not null check (type in ('direct', 'group')),
  title text,
  avatar_path text,
  created_by uuid not null references public.profiles(id) on delete restrict,
  last_message_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_conversations_updated before update on public.conversations
  for each row execute function public.set_updated_at();

-- 8. CONVERSATION MEMBERS
create table if not exists public.conversation_members (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  role text not null default 'member' check (role in ('admin', 'member')),
  is_pinned boolean not null default false,
  is_muted boolean not null default false,
  is_archived boolean not null default false,
  cleared_at timestamptz,
  joined_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (conversation_id, user_id)
);
create index if not exists idx_conv_members_user on public.conversation_members(user_id);
create trigger trg_conv_members_updated before update on public.conversation_members
  for each row execute function public.set_updated_at();

-- 9. MESSAGES (Ciphertext only — no plaintext column)
create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references public.profiles(id) on delete cascade,
  sender_device_id uuid references public.devices(id) on delete set null,
  reply_to_id uuid references public.messages(id) on delete set null,
  message_type text not null default 'text' check (message_type in ('text', 'image', 'video', 'document', 'voice', 'system')),
  protocol_version text not null default 'SAM-E2EE-v1',
  ciphertext_b64 text not null,
  iv_b64 text not null,
  ephemeral_pub_b64 text not null,
  reactions_json jsonb not null default '{}'::jsonb,
  edited_at timestamptz,
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_messages_conv_created on public.messages(conversation_id, created_at desc);
create trigger trg_messages_updated before update on public.messages
  for each row execute function public.set_updated_at();

-- 10. MESSAGE RECEIPTS
create table if not exists public.message_receipts (
  id uuid primary key default gen_random_uuid(),
  message_id uuid not null references public.messages(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  status text not null check (status in ('sent', 'delivered', 'read')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (message_id, user_id)
);
create trigger trg_receipts_updated before update on public.message_receipts
  for each row execute function public.set_updated_at();

-- 11. ATTACHMENTS (Encrypted media blobs in Supabase Storage)
create table if not exists public.attachments (
  id uuid primary key default gen_random_uuid(),
  message_id uuid not null references public.messages(id) on delete cascade,
  uploader_id uuid not null references public.profiles(id) on delete cascade,
  storage_bucket text not null default 'encrypted-media',
  storage_path text not null,
  mime_type text not null,
  byte_size bigint not null check (byte_size > 0 and byte_size <= 52428800),
  encrypted_file_key_b64 text not null,
  file_iv_b64 text not null,
  ciphertext_sha256 text not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_attachments_updated before update on public.attachments
  for each row execute function public.set_updated_at();

-- 12. CALLS (WebRTC signaling & call history)
create table if not exists public.calls (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid references public.conversations(id) on delete set null,
  caller_id uuid not null references public.profiles(id) on delete cascade,
  callee_id uuid not null references public.profiles(id) on delete cascade,
  call_type text not null check (call_type in ('voice', 'video')),
  status text not null default 'ringing' check (status in ('ringing', 'active', 'ended', 'missed', 'rejected')),
  sdp_offer text,
  sdp_answer text,
  duration_seconds integer not null default 0,
  started_at timestamptz not null default now(),
  ended_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_calls_participants on public.calls(caller_id, callee_id, started_at desc);
create trigger trg_calls_updated before update on public.calls
  for each row execute function public.set_updated_at();

-- 13. FRIEND REQUESTS
create table if not exists public.friend_requests (
  id uuid primary key default gen_random_uuid(),
  from_user_id uuid not null references public.profiles(id) on delete cascade,
  to_user_id uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'pending' check (status in ('pending', 'accepted', 'rejected')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (from_user_id <> to_user_id),
  unique (from_user_id, to_user_id)
);
create trigger trg_friend_requests_updated before update on public.friend_requests
  for each row execute function public.set_updated_at();

-- 14. FRIENDS
create table if not exists public.friends (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  friend_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (user_id <> friend_id),
  unique (user_id, friend_id)
);
create trigger trg_friends_updated before update on public.friends
  for each row execute function public.set_updated_at();

-- 15. BLOCKS
create table if not exists public.blocks (
  id uuid primary key default gen_random_uuid(),
  blocker_id uuid not null references public.profiles(id) on delete cascade,
  blocked_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (blocker_id <> blocked_id),
  unique (blocker_id, blocked_id)
);
create trigger trg_blocks_updated before update on public.blocks
  for each row execute function public.set_updated_at();

-- 16. PUSH TOKENS (FCM tokens, preview hidden by default)
create table if not exists public.push_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_id uuid not null references public.devices(id) on delete cascade,
  fcm_token text unique not null,
  hide_message_preview boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger trg_push_tokens_updated before update on public.push_tokens
  for each row execute function public.set_updated_at();

-- 17. SECURITY EVENTS (Admin audit log)
create table if not exists public.security_events (
  id uuid primary key default gen_random_uuid(),
  actor_user_id uuid references public.profiles(id) on delete set null,
  event_type text not null,
  metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

-- SCOPED USERNAME SEARCH RPC (Does not expose phone numbers!)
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
  where p.approval_status = 'approved'
    and p.id <> auth.uid()
    and lower(p.username) = lower(trim(query_username))
    and not exists (
      select 1 from public.blocks b
      where (b.blocker_id = auth.uid() and b.blocked_id = p.id)
         or (b.blocker_id = p.id and b.blocked_id = auth.uid())
    );
$$;

-- ENABLE ROW LEVEL SECURITY ON ALL TABLES
alter table public.profiles enable row level security;
alter table public.approved_numbers enable row level security;
alter table public.invitations enable row level security;
alter table public.devices enable row level security;
alter table public.identity_keys enable row level security;
alter table public.prekeys enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.message_receipts enable row level security;
alter table public.attachments enable row level security;
alter table public.calls enable row level security;
alter table public.friend_requests enable row level security;
alter table public.friends enable row level security;
alter table public.blocks enable row level security;
alter table public.push_tokens enable row level security;
alter table public.security_events enable row level security;

-- RLS POLICIES
-- Profiles: users read/update own profile; friends read limited profile; admins manage approval/role
create policy "profiles_select_self_or_friend_or_admin" on public.profiles
  for select using (
    id = auth.uid()
    or public.is_admin(auth.uid())
    or exists (
      select 1 from public.friends f
      where (f.user_id = auth.uid() and f.friend_id = profiles.id)
    )
    or exists (
      select 1 from public.conversation_members cm1
      join public.conversation_members cm2 on cm1.conversation_id = cm2.conversation_id
      where cm1.user_id = auth.uid() and cm2.user_id = profiles.id
    )
  );

create policy "profiles_insert_self" on public.profiles
  for insert with check (id = auth.uid() and approval_status = 'pending' and role = 'member');

create policy "profiles_update_self" on public.profiles
  for update using (id = auth.uid())
  with check (id = auth.uid());

create policy "profiles_admin_update" on public.profiles
  for update using (public.is_admin(auth.uid()));

-- Approved numbers & invitations: admin only
create policy "approved_numbers_admin_all" on public.approved_numbers
  for all using (public.is_admin(auth.uid()));

create policy "invitations_admin_all" on public.invitations
  for all using (public.is_admin(auth.uid()));

-- Devices & push tokens: own user + admin metadata view for devices
create policy "devices_own_all" on public.devices
  for all using (user_id = auth.uid());

create policy "devices_admin_select" on public.devices
  for select using (public.is_admin(auth.uid()));

create policy "push_tokens_own_all" on public.push_tokens
  for all using (user_id = auth.uid());

-- Identity keys & prekeys: approved users can read public keys, own user writes
create policy "identity_keys_select_approved" on public.identity_keys
  for select using (public.is_approved_user(auth.uid()));

create policy "identity_keys_own_write" on public.identity_keys
  for all using (user_id = auth.uid());

create policy "prekeys_select_approved" on public.prekeys
  for select using (public.is_approved_user(auth.uid()));

create policy "prekeys_own_write" on public.prekeys
  for all using (user_id = auth.uid());

-- Conversations & Members: strictly participants only (even admins cannot read private conversations they are not in)
create policy "conversations_member_select" on public.conversations
  for select using (
    exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = conversations.id and cm.user_id = auth.uid()
    )
  );

create policy "conversations_approved_insert" on public.conversations
  for insert with check (public.is_approved_user(auth.uid()) and created_by = auth.uid());

create policy "conv_members_select" on public.conversation_members
  for select using (
    exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = conversation_members.conversation_id and cm.user_id = auth.uid()
    )
  );

create policy "conv_members_admin_or_creator_insert" on public.conversation_members
  for insert with check (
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
  );

create policy "conv_members_self_update_or_delete" on public.conversation_members
  for update using (user_id = auth.uid());

create policy "conv_members_delete" on public.conversation_members
  for delete using (
    user_id = auth.uid()
    or exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = conversation_members.conversation_id
        and cm.user_id = auth.uid()
        and cm.role = 'admin'
    )
  );

-- Messages: strictly conversation members only; admins have NO global override
create policy "messages_member_select" on public.messages
  for select using (
    exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = messages.conversation_id and cm.user_id = auth.uid()
    )
  );

create policy "messages_member_insert" on public.messages
  for insert with check (
    sender_id = auth.uid()
    and public.is_approved_user(auth.uid())
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = messages.conversation_id and cm.user_id = auth.uid()
    )
  );

create policy "messages_sender_update" on public.messages
  for update using (sender_id = auth.uid());

-- Receipts & Attachments
create policy "receipts_member_all" on public.message_receipts
  for all using (
    user_id = auth.uid()
    or exists (
      select 1 from public.messages m
      join public.conversation_members cm on cm.conversation_id = m.conversation_id
      where m.id = message_receipts.message_id and cm.user_id = auth.uid()
    )
  );

create policy "attachments_member_select" on public.attachments
  for select using (
    exists (
      select 1 from public.messages m
      join public.conversation_members cm on cm.conversation_id = m.conversation_id
      where m.id = attachments.message_id and cm.user_id = auth.uid()
    )
  );

create policy "attachments_uploader_insert" on public.attachments
  for insert with check (uploader_id = auth.uid());

-- Calls: caller or callee only
create policy "calls_participant_all" on public.calls
  for all using (caller_id = auth.uid() or callee_id = auth.uid());

-- Friend requests, friends, blocks
create policy "friend_requests_participant" on public.friend_requests
  for all using (from_user_id = auth.uid() or to_user_id = auth.uid());

create policy "friends_own" on public.friends
  for all using (user_id = auth.uid());

create policy "blocks_own" on public.blocks
  for all using (blocker_id = auth.uid());

-- Security events: admin read, service role writes
create policy "security_events_admin_select" on public.security_events
  for select using (public.is_admin(auth.uid()));

-- STORAGE BUCKETS & POLICIES
insert into storage.buckets (id, name, public)
values ('encrypted-media', 'encrypted-media', false), ('avatars', 'avatars', false)
on conflict (id) do nothing;

create policy "encrypted_media_authenticated_upload" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'encrypted-media' and auth.uid()::text = (storage.foldername(name))[1]);

create policy "encrypted_media_authenticated_read" on storage.objects
  for select to authenticated
  using (bucket_id = 'encrypted-media');
