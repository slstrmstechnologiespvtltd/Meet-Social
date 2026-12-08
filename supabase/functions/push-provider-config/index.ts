import {
  buildCorsHeaders,
  getFirebaseServiceAccount,
  getSupabaseAdmin,
  HttpAuthError,
  jsonResponse,
  requireFirebaseAdmin,
  resolveOneSignalSecret,
  rtdbPost,
  rtdbPut,
  storeOneSignalSecret,
} from '../_shared/firebaseAuth.ts';

interface PushLogRow {
  id: string;
  provider: string;
  target_uid: string;
  type: string;
  status: string;
  delivered_count: number;
  failed_count: number;
  error: string | null;
  created_at: string;
}

interface PushConfigRow {
  active_provider: string;
  firebase_enabled: boolean;
  onesignal_enabled: boolean;
  onesignal_app_id: string;
  updated_by_uid?: string;
  updated_by_email?: string;
  updated_at: string;
}

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: buildCorsHeaders(req) });
  }

  try {
    const supabase = getSupabaseAdmin();
    const adminUser = await requireFirebaseAdmin(req, supabase);

    if (req.method === 'GET') {
      const [{ data: cfg, error: cfgErr }, { data: logs }, secretStatus] = await Promise.all([
        supabase
          .from('push_provider_config')
          .select('active_provider, firebase_enabled, onesignal_enabled, onesignal_app_id, updated_by_uid, updated_by_email, updated_at')
          .eq('id', 1)
          .maybeSingle(),
        supabase
          .from('push_delivery_logs')
          .select('id, provider, target_uid, type, status, delivered_count, failed_count, error, created_at')
          .order('created_at', { ascending: false })
          .limit(25),
        resolveOneSignalSecret(supabase),
      ]);

      if (cfgErr) {
        return jsonResponse(req, 500, { error: `Database error: ${cfgErr.message}` });
      }

      const typedCfg = cfg as PushConfigRow | null;
      const typedLogs = (logs || []) as PushLogRow[];
      const activeProvider = typedCfg?.active_provider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';
      const updatedAtMs = typedCfg?.updated_at ? new Date(typedCfg.updated_at).getTime() : 0;

      return jsonResponse(req, 200, {
        ok: true,
        activeProvider,
        firebaseEnabled: typedCfg?.firebase_enabled ?? activeProvider === 'FIREBASE',
        oneSignalEnabled: typedCfg?.onesignal_enabled ?? activeProvider === 'ONESIGNAL',
        oneSignalAppId: typedCfg?.onesignal_app_id || '',
        hasOneSignalSecret: secretStatus.key.length > 0,
        oneSignalSecretSource: secretStatus.source,
        hasFirebaseServiceAccount: getFirebaseServiceAccount() !== null,
        updatedByUid: typedCfg?.updated_by_uid || '',
        updatedByEmail: typedCfg?.updated_by_email || '',
        updatedAt: updatedAtMs,
        logs: typedLogs.map((l: PushLogRow) => ({
          id: l.id,
          provider: l.provider,
          targetUid: l.target_uid,
          type: l.type,
          status: l.status,
          deliveredCount: l.delivered_count,
          failedCount: l.failed_count,
          error: l.error || '',
          createdAt: new Date(l.created_at).getTime(),
        })),
      });
    }

    if (req.method === 'POST') {
      const body = await req.json().catch(() => ({}));
      const rawProvider = String(body?.activeProvider || 'FIREBASE').trim().toUpperCase();
      if (rawProvider !== 'FIREBASE' && rawProvider !== 'ONESIGNAL') {
        return jsonResponse(req, 400, {
          error: 'Invalid activeProvider. Expected FIREBASE or ONESIGNAL.',
        });
      }

      let cleanAppId = typeof body?.oneSignalAppId === 'string' ? body.oneSignalAppId.trim() : '';
      if (body?.oneSignalAppId === undefined) {
        const { data: existingCfg } = await supabase
          .from('push_provider_config')
          .select('onesignal_app_id')
          .eq('id', 1)
          .maybeSingle();
        cleanAppId = String(existingCfg?.onesignal_app_id || '').trim();
      }
      const incomingSecret = String(body?.oneSignalRestApiKey || '').trim();

      let secretInfo = await resolveOneSignalSecret(supabase);
      if (incomingSecret.length > 0) {
        if (incomingSecret.length < 12) {
          return jsonResponse(req, 400, {
            error: 'OneSignal REST API Key looks invalid or too short.',
          });
        }
        const savedSource = await storeOneSignalSecret(supabase, incomingSecret, adminUser.uid);
        secretInfo = { key: incomingSecret, source: savedSource };
      }

      if (rawProvider === 'ONESIGNAL') {
        if (!cleanAppId) {
          return jsonResponse(req, 400, {
            error: 'OneSignal App ID is required before activating OneSignal.',
          });
        }
        if (!secretInfo.key) {
          return jsonResponse(req, 400, {
            error: 'ONESIGNAL_REST_API_KEY is not configured in Supabase Secrets. Set the secret or enter the REST API key to activate OneSignal.',
          });
        }
      }

      const nowIso = new Date().toISOString();
      const nowMs = Date.now();
      const { data: savedRow, error: saveErr } = await supabase
        .from('push_provider_config')
        .upsert(
          {
            id: 1,
            active_provider: rawProvider,
            onesignal_app_id: cleanAppId,
            updated_by_uid: adminUser.uid,
            updated_by_email: adminUser.email,
            updated_at: nowIso,
          },
          { onConflict: 'id' }
        )
        .select('active_provider, firebase_enabled, onesignal_enabled, onesignal_app_id, updated_at')
        .single();

      if (saveErr || !savedRow) {
        return jsonResponse(req, 500, {
          error: `Failed to persist push provider config: ${saveErr?.message || 'Empty response'}`,
        });
      }

      // Mirror strictly non-secret fields to Firebase RTDB for live listeners & Cloud Functions
      await rtdbPut('push_provider_config', {
        activeProvider: rawProvider,
        firebaseEnabled: rawProvider === 'FIREBASE',
        oneSignalEnabled: rawProvider === 'ONESIGNAL',
        oneSignalAppId: cleanAppId,
        updatedAt: nowMs,
        updatedBy: adminUser.uid,
      }).catch(() => false);

      await rtdbPost('admin_audit_logs', {
        adminUid: adminUser.uid,
        action: 'PUSH_PROVIDER_UPDATE',
        targetPath: 'push_provider_config',
        details: `Active push provider changed to ${rawProvider} via Supabase Edge Function`,
        createdAt: nowMs,
      }).catch(() => false);

      return jsonResponse(req, 200, {
        ok: true,
        saved: true,
        activeProvider: savedRow.active_provider,
        firebaseEnabled: savedRow.firebase_enabled,
        oneSignalEnabled: savedRow.onesignal_enabled,
        oneSignalAppId: savedRow.onesignal_app_id,
        hasOneSignalSecret: secretInfo.key.length > 0,
        oneSignalSecretSource: secretInfo.source,
        hasFirebaseServiceAccount: getFirebaseServiceAccount() !== null,
        updatedAt: nowMs,
        message:
          rawProvider === 'ONESIGNAL'
            ? 'OneSignal Fallback activated (Firebase FCM disabled).'
            : 'Firebase FCM activated (OneSignal disabled).',
      });
    }

    return jsonResponse(req, 405, { error: 'Method not allowed' });
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return jsonResponse(req, err.status, { error: err.message });
    }
    return jsonResponse(req, 500, {
      error: err instanceof Error ? err.message : 'Unexpected push-provider-config error',
    });
  }
});
