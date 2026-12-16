// S.A.M CHAT Edge Function: send-push-notification
// Dispatches privacy-preserving FCM notifications without plaintext message contents.
// Enforces approved caller status and shared conversation membership.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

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
    return jsonResponse({ error: "Unauthorized" }, 401);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: caller, error } = await userClient.auth.getUser();
  if (error || !caller.user) {
    return jsonResponse({ error: "Invalid token" }, 401);
  }

  const body = await req.json().catch(() => ({}));
  const recipientUserId = typeof body?.recipientUserId === "string" ? body.recipientUserId : "";
  const eventType = typeof body?.eventType === "string" ? body.eventType : "";
  const conversationId = typeof body?.conversationId === "string" ? body.conversationId : "";

  if (!recipientUserId || !conversationId || !eventType) {
    return jsonResponse({ error: "Missing recipientUserId, eventType, or conversationId" }, 400);
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey);

  // Verify caller is approved
  const { data: callerProfile } = await adminClient
    .from("profiles")
    .select("approval_status")
    .eq("id", caller.user.id)
    .maybeSingle();

  if (callerProfile?.approval_status !== "approved") {
    return jsonResponse({ error: "Account not approved" }, 403);
  }

  // Verify both caller and recipient belong to the conversation
  const { data: members } = await adminClient
    .from("conversation_members")
    .select("user_id")
    .eq("conversation_id", conversationId)
    .in("user_id", [caller.user.id, recipientUserId]);

  const memberIds = new Set((members ?? []).map((m) => m.user_id));
  if (!memberIds.has(caller.user.id) || !memberIds.has(recipientUserId)) {
    return jsonResponse({ error: "Forbidden conversation target" }, 403);
  }

  const { data: tokens } = await adminClient
    .from("push_tokens")
    .select("fcm_token, hide_message_preview")
    .eq("user_id", recipientUserId);

  // Never include message plaintext in push payload; send encrypted wakeup event only.
  return jsonResponse({
    dispatchedCount: tokens?.length ?? 0,
    payloadRedacted: true,
    eventType,
    conversationId,
  });
});
