# Supabase account sync

The app uses Supabase Auth email/password accounts and the `cloud_sync` table for
per-user settings. No Firebase project or service-role key is needed.

1. Enable Email auth in the Supabase project's Authentication settings. Email
   confirmation can remain enabled; users must verify before signing in.
2. Run [`supabase/schema.sql`](../supabase/schema.sql) in the Supabase SQL
   editor. Row-level security is required: each signed-in user may access only
   their own profile.
3. Add the project URL and anon/publishable key to the ignored `local.properties`:

   ```properties
   supabase.url=https://YOUR_PROJECT_REF.supabase.co
   supabase.anonKey=YOUR_SUPABASE_PUBLISHABLE_KEY
   ```

   The same values can be provided as `SUPABASE_URL` and `SUPABASE_ANON_KEY`
   environment variables for CI builds. Never use a `service_role` key in the
   Android app.
4. Build and launch the app. Open **Settings → Accounts → Cloud account sync**,
   create or sign in to an account, then choose whether to upload this device or
   restore the cloud profile. The choice is shown again each time to prevent an
   accidental overwrite.

The profile contains transferable app settings and data-store values, custom
repository URLs, and installed online plugin identifiers. On restore, online
plugins are downloaded again from their repositories. Local plugin binaries,
known credential/token fields and setting keys that identify passwords or
secrets, download contents, and device-specific storage paths are excluded.

On Android TV, keep CloudStream open and choose **Link account from phone** in
the Accounts settings to display a temporary pairing code. On a phone or tablet
signed into the same Supabase account and local network, choose **Link account
to TV** and enter that code and the account password. The phone sends the
credentials over an ephemeral ECDH/AES-GCM encrypted local connection so the TV
can create its own Supabase session; the TV stores its refresh token encrypted
with Android Keystore. The TV then offers the same upload/restore choice.
Use a trusted local network when linking devices.

The **Watch on TV** button on a title page discovers CloudStream TVs on the
same local network using Android NSD/mDNS. The selected TV opens the title and
starts its latest episode. Both devices must be on the same network, and
CloudStream must be running on the TV.
