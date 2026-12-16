// S.A.M CHAT Edge Function: verify-invite-and-approve
// Validates invite code hashes or admin-approved phone numbers server-side using service_role.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input.trim().toUpperCase());
  const hashBuffer = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(hashBuffer))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

Deno.serve(async (req) => {
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405 });
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader) {
    return new Response(JSON.stringify({ error: "Missing authorization" }), { status: 401 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: userData, error: userErr } = await userClient.auth.getUser();
  if (userErr || !userData.user) {
    return new Response(JSON.stringify({ error: "Invalid session" }), { status: 401 });
  }

  const { inviteCode, phoneE164 } = await req.json();
  const adminClient = createClient(supabaseUrl, serviceRoleKey);

  // 1. Check allowlisted phone number
  if (phoneE164) {
    const { data: allowRow } = await adminClient
      .from("approved_numbers")
      .select("id")
      .eq("phone_e164", phoneE164)
      .eq("is_active", true)
      .maybeSingle();

    if (allowRow) {
      await adminClient
        .from("profiles")
        .update({ approval_status: "approved" })
        .eq("id", userData.user.id);
      await adminClient.from("security_events").insert({
        actor_user_id: userData.user.id,
        event_type: "allowlist_approval",
        metadata: { method: "approved_numbers" },
      });
      return new Response(JSON.stringify({ approved: true, method: "approved_number" }), {
        headers: { "Content-Type": "application/json" },
      });
    }
  }

  // 2. Check hashed invitation code
  if (!inviteCode || typeof inviteCode !== "string") {
    return new Response(JSON.stringify({ approved: false, reason: "invitation_required" }), {
      status: 403,
      headers: { "Content-Type": "application/json" },
    });
  }

  const codeHash = await sha256Hex(inviteCode);
  const { data: invite } = await adminClient
    .from("invitations")
    .select("*")
    .eq("code_hash", codeHash)
    .eq("status", "active")
    .is("revoked_at", null)
    .gt("expires_at", new Date().toISOString())
    .maybeSingle();

  if (!invite) {
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "invalid_invite_attempt",
      metadata: {},
    });
    return new Response(JSON.stringify({ approved: false, reason: "invalid_or_expired_invite" }), {
      status: 403,
      headers: { "Content-Type": "application/json" },
    });
  }

  await adminClient
    .from("invitations")
    .update({ status: "claimed", claimed_by: userData.user.id })
    .eq("id", invite.id);

  await adminClient
    .from("profiles")
    .update({ approval_status: "approved" })
    .eq("id", userData.user.id);

  await adminClient.from("security_events").insert({
    actor_user_id: userData.user.id,
    event_type: "invite_claimed",
    metadata: { invitation_id: invite.id },
  });

  return new Response(JSON.stringify({ approved: true, method: "invitation" }), {
    headers: { "Content-Type": "application/json" },
  });
});
