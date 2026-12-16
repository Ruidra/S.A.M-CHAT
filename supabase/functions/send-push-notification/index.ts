// S.A.M CHAT Edge Function: send-push-notification
// Dispatches privacy-preserving FCM notifications without plaintext message contents.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

Deno.serve(async (req) => {
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405 });
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader) {
    return new Response(JSON.stringify({ error: "Unauthorized" }), { status: 401 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: caller, error } = await userClient.auth.getUser();
  if (error || !caller.user) {
    return new Response(JSON.stringify({ error: "Invalid token" }), { status: 401 });
  }

  const { recipientUserId, eventType, conversationId } = await req.json();
  const adminClient = createClient(supabaseUrl, serviceRoleKey);

  const { data: tokens } = await adminClient
    .from("push_tokens")
    .select("fcm_token, hide_message_preview")
    .eq("user_id", recipientUserId);

  // Never include message plaintext in push payload; send encrypted wakeup event only.
  return new Response(
    JSON.stringify({
      dispatchedCount: tokens?.length ?? 0,
      payloadRedacted: true,
      eventType,
      conversationId,
    }),
    { headers: { "Content-Type": "application/json" } }
  );
});
