# S.A.M CHAT Production Build & Supabase Email Auth Setup Guide

## 1. Prerequisites
1. Install **Android Studio** (Ladybug or newer) with Android SDK 36 and JDK 17+.
2. Create a **Supabase** project and apply migrations in order:
   - `supabase/migrations/0001_initial_schema.sql`
   - `supabase/migrations/0002_email_auth_migration.sql`
3. Deploy all Edge Functions:
   ```bash
   supabase functions deploy verify-invite-and-approve
   supabase functions deploy admin-invites
   supabase functions deploy send-push-notification
   ```
4. Enable **Supabase Realtime** Broadcast on your project for WebRTC offer/answer and ICE signaling.

## 2. Required Supabase Auth & Email Settings (Production)
1. In **Supabase Dashboard -> Authentication -> Providers -> Email**:
   - Enable **Email** provider.
   - Ensure **Email OTP** (6-digit code) is enabled in your Email Auth template (`{{ .Token }}`) so `POST /auth/v1/otp` delivers a 6-digit OTP token verified via `POST /auth/v1/verify` (`type: "email"`).
   - Configure a production **Custom SMTP** provider (e.g., Resend, Postmark, SES, SendGrid) under **Project Settings -> Authentication -> SMTP Settings** so OTP emails are reliably delivered without Supabase's low built-in rate limits.
2. In **Supabase Dashboard -> Authentication -> Rate Limits / Security**:
   - Keep OTP expiry at 600s (10 minutes) or stricter.
   - Confirm RLS is enabled on all `public.*` tables and `storage.objects`.
3. Bootstrap the first administrator:
   - Insert your verified admin email into `public.approved_emails` and promote your initial admin profile via SQL Editor (`update public.profiles set role = 'admin', approval_status = 'approved' where email = 'you@domain.com';`).

## 3. Environment Secrets (AI Studio Secrets Panel or Local `.env`)
Configure via the **AI Studio Secrets panel** (never commit `.env` or embed `service_role` keys in the APK):
- `SUPABASE_URL`: Your Supabase project HTTPS URL (`https://<ref>.supabase.co`)
- `SUPABASE_ANON_KEY`: Your Supabase public anon/publishable key (enforced by PostgreSQL RLS)

*Note: No TURN server credentials are required. Calling uses `stun:stun.l.google.com:19302` for best-effort direct peer-to-peer NAT traversal.*

## 4. Building Debug & Production Release APKs
- **Application ID**: `com.samchat.android`
- **Debug APK** (`ALLOW_DEV_OTP_BYPASS = true`, `BuildConfig.DEBUG = true`):
  ```bash
  ./gradlew assembleDebug
  ```
- **Production Release APK / Bundle** (`ALLOW_DEV_OTP_BYPASS = false`, `BuildConfig.DEBUG = false`, signed with release keystore):
  ```bash
  ./gradlew assembleRelease
  ```
