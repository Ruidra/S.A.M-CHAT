// S.A.M CHAT Edge Function: admin-invites
// Admin-only server endpoint for creating/revoking email-bound invitations,
// managing approved_emails allowlist entries, and updating member approval status.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input.trim().toUpperCase());
  const hashBuffer = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(hashBuffer))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function generateInviteCode(): string {
  const bytes = new Uint8Array(4);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, "0").toUpperCase())
    .join("");
  return `SAM-${hex.slice(0, 4)}-${hex.slice(4, 8)}`;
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
    return jsonResponse({ error: "Missing authorization" }, 401);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: caller, error: authErr } = await userClient.auth.getUser();
  if (authErr || !caller.user) {
    return jsonResponse({ error: "Invalid session" }, 401);
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey);
  const { data: callerProfile } = await adminClient
    .from("profiles")
    .select("id, role, approval_status")
    .eq("id", caller.user.id)
    .maybeSingle();

  if (!callerProfile || callerProfile.role !== "admin" || callerProfile.approval_status !== "approved") {
    await adminClient.from("security_events").insert({
      actor_user_id: caller.user.id,
      event_type: "unauthorized_admin_call",
      metadata: { endpoint: "admin-invites" },
    });
    return jsonResponse({ error: "Forbidden: administrator privileges required" }, 403);
  }

  const body = await req.json().catch(() => ({}));
  const action = typeof body?.action === "string" ? body.action : "";

  if (action === "create_invite") {
    const rawTarget = typeof body?.targetEmail === "string" ? body.targetEmail.trim().toLowerCase() : "";
    if (rawTarget && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(rawTarget)) {
      return jsonResponse({ error: "Invalid targetEmail format" }, 400);
    }
    const hoursValid = typeof body?.expiresInHours === "number" && body.expiresInHours > 0
      ? Math.min(body.expiresInHours, 24 * 30)
      : 72;

    const code = generateInviteCode();
    const codeHash = await sha256Hex(code);
    const expiresAt = new Date(Date.now() + hoursValid * 3600 * 1000).toISOString();

    const { data: inserted, error: insertErr } = await adminClient
      .from("invitations")
      .insert({
        code_hash: codeHash,
        code_hint: `${code.slice(0, 8)}****`,
        target_email: rawTarget || null,
        created_by: caller.user.id,
        expires_at: expiresAt,
        status: "active",
      })
      .select("id, code_hint, target_email, expires_at, status")
      .single();

    if (insertErr) {
      return jsonResponse({ error: insertErr.message }, 400);
    }

    await adminClient.from("security_events").insert({
      actor_user_id: caller.user.id,
      event_type: "invite_created",
      metadata: { invitation_id: inserted.id, has_target_email: Boolean(rawTarget) },
    });

    return jsonResponse({
      invitation: inserted,
      inviteCode: code,
    });
  }

  if (action === "revoke_invite") {
    const invitationId = typeof body?.invitationId === "string" ? body.invitationId : "";
    if (!invitationId) {
      return jsonResponse({ error: "Missing invitationId" }, 400);
    }
    const { error: revokeErr } = await adminClient
      .from("invitations")
      .update({ status: "revoked", revoked_at: new Date().toISOString() })
      .eq("id", invitationId)
      .eq("status", "active");

    if (revokeErr) {
      return jsonResponse({ error: revokeErr.message }, 400);
    }
    await adminClient.from("security_events").insert({
      actor_user_id: caller.user.id,
      event_type: "invite_revoked",
      metadata: { invitation_id: invitationId },
    });
    return jsonResponse({ revoked: true });
  }

  if (action === "add_approved_email") {
    const email = typeof body?.email === "string" ? body.email.trim().toLowerCase() : "";
    const note = typeof body?.note === "string" ? body.note.trim().slice(0, 120) : "";
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
      return jsonResponse({ error: "Valid email address required" }, 400);
    }

    const { data, error: upsertErr } = await adminClient
      .from("approved_emails")
      .upsert(
        { email, note, is_active: true, added_by: caller.user.id },
        { onConflict: "email" }
      )
      .select("id, email, note, is_active")
      .single();

    if (upsertErr) {
      return jsonResponse({ error: upsertErr.message }, 400);
    }
    return jsonResponse({ approvedEmail: data });
  }

  if (action === "update_approval_status") {
    const targetUserId = typeof body?.targetUserId === "string" ? body.targetUserId : "";
    const status = typeof body?.status === "string" ? body.status : "";
    if (!targetUserId || !["approved", "rejected", "suspended", "pending"].includes(status)) {
      return jsonResponse({ error: "Invalid targetUserId or status" }, 400);
    }
    const { error: updErr } = await adminClient
      .from("profiles")
      .update({ approval_status: status })
      .eq("id", targetUserId);
    if (updErr) {
      return jsonResponse({ error: updErr.message }, 400);
    }
    return jsonResponse({ updated: true, status });
  }

  return jsonResponse({ error: "Unsupported action" }, 400);
});
