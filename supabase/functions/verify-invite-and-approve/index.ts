// S.A.M CHAT Edge Function: verify-invite-and-approve
// Validates invite code hashes or admin-approved emails server-side.
// SECURITY: Derives the user's verified email strictly from the authenticated Supabase JWT/user
// and never trusts any email supplied in the client request body.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input.trim().toUpperCase());
  const hashBuffer = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(hashBuffer))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

Deno.serve(async (req) => {
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405);
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader || !authHeader.startsWith("Bearer ")) {
    return jsonResponse({ error: "Missing authorization bearer token" }, 401);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: userData, error: userErr } = await userClient.auth.getUser();
  if (userErr || !userData.user) {
    return jsonResponse({ error: "Invalid or expired session" }, 401);
  }

  // Strictly derive verified email from Supabase Auth user record — never trust client payload.
  const verifiedEmail = userData.user.email?.trim().toLowerCase();
  const emailConfirmedAt = userData.user.email_confirmed_at;
  if (!verifiedEmail || !emailConfirmedAt) {
    return jsonResponse(
      { approved: false, reason: "verified_email_required" },
      403
    );
  }

  const body = await req.json().catch(() => ({}));
  const inviteCode = typeof body?.inviteCode === "string" ? body.inviteCode.trim() : "";

  const adminClient = createClient(supabaseUrl, serviceRoleKey);

  // Check existing profile status (block suspended/rejected users from self-reapproval)
  const { data: existingProfile } = await adminClient
    .from("profiles")
    .select("id, approval_status")
    .eq("id", userData.user.id)
    .maybeSingle();

  if (existingProfile?.approval_status === "suspended" || existingProfile?.approval_status === "rejected") {
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "blocked_approval_attempt",
      metadata: { status: existingProfile.approval_status },
    });
    return jsonResponse({ approved: false, reason: "account_not_eligible" }, 403);
  }

  if (existingProfile?.approval_status === "approved") {
    return jsonResponse({ approved: true, method: "existing_approval", email: verifiedEmail });
  }

  // Ensure a profile row exists or update approval safely
  const approveUserProfile = async () => {
    if (existingProfile) {
      await adminClient
        .from("profiles")
        .update({ approval_status: "approved", email: verifiedEmail })
        .eq("id", userData.user.id);
    } else {
      const fallbackUsername = `sam_${userData.user.id.replace(/-/g, "").slice(0, 12)}`;
      await adminClient.from("profiles").insert({
        id: userData.user.id,
        username: fallbackUsername,
        display_name: verifiedEmail.split("@")[0].slice(0, 64) || "Member",
        email: verifiedEmail,
        approval_status: "approved",
        role: "member",
      });
    }
  };

  // 1. Check admin-managed approved_emails allowlist using server-verified email
  const { data: allowRow } = await adminClient
    .from("approved_emails")
    .select("id")
    .ilike("email", verifiedEmail)
    .eq("is_active", true)
    .maybeSingle();

  if (allowRow) {
    await approveUserProfile();
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "allowlist_approval",
      metadata: { method: "approved_emails" },
    });
    return jsonResponse({ approved: true, method: "approved_email", email: verifiedEmail });
  }

  // 2. Check hashed single-use invitation code
  if (!inviteCode) {
    return jsonResponse({ approved: false, reason: "invitation_required" }, 403);
  }

  const codeHash = await sha256Hex(inviteCode);
  const { data: invite } = await adminClient
    .from("invitations")
    .select("*")
    .eq("code_hash", codeHash)
    .eq("status", "active")
    .is("revoked_at", null)
    .is("claimed_by", null)
    .gt("expires_at", new Date().toISOString())
    .maybeSingle();

  if (!invite) {
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "invalid_invite_attempt",
      metadata: {},
    });
    return jsonResponse({ approved: false, reason: "invalid_or_expired_invite" }, 403);
  }

  // Enforce target_email binding if this invitation was issued for a specific email
  if (invite.target_email && invite.target_email.trim().toLowerCase() !== verifiedEmail) {
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "invite_email_mismatch",
      metadata: { invitation_id: invite.id },
    });
    return jsonResponse({ approved: false, reason: "invitation_email_mismatch" }, 403);
  }

  // Atomically claim the invitation to prevent concurrent reuse
  const { data: claimedInvite, error: claimErr } = await adminClient
    .from("invitations")
    .update({
      status: "claimed",
      claimed_by: userData.user.id,
      claimed_at: new Date().toISOString(),
    })
    .eq("id", invite.id)
    .eq("status", "active")
    .is("claimed_by", null)
    .select("id")
    .maybeSingle();

  if (claimErr || !claimedInvite) {
    await adminClient.from("security_events").insert({
      actor_user_id: userData.user.id,
      event_type: "invite_reuse_blocked",
      metadata: { invitation_id: invite.id },
    });
    return jsonResponse({ approved: false, reason: "invitation_already_used" }, 403);
  }

  await approveUserProfile();

  await adminClient.from("security_events").insert({
    actor_user_id: userData.user.id,
    event_type: "invite_claimed",
    metadata: { invitation_id: invite.id },
  });

  return jsonResponse({ approved: true, method: "invitation", email: verifiedEmail });
});
