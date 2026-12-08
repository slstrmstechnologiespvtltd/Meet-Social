import {
  buildCorsHeaders,
  getGoogleAccessToken,
  getSupabaseAdmin,
  HttpAuthError,
  jsonResponse,
  recordPushDeliveryLog,
  requireFirebaseAdmin,
  resolveOneSignalSecret,
  rtdbDelete,
  rtdbGet,
} from '../_shared/firebaseAuth.ts';

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: buildCorsHeaders(req) });
  }
  if (req.method !== 'POST') {
    return jsonResponse(req, 405, { error: 'Method not allowed' });
  }

  try {
    const supabase = getSupabaseAdmin();
    const adminUser = await requireFirebaseAdmin(req, supabase);
    const body = await req.json().catch(() => ({}));

    const targetUid = String(body?.targetUid || adminUser.uid).trim();
    const title = String(body?.title || 'Meet Social Media Test Push').trim().slice(0, 120);
    const messageBody = String(
      body?.body || `Verified test notification delivered at ${new Date().toISOString()}`
    )
      .trim()
      .slice(0, 280);
    const deepLink = String(body?.deepLink || 'meetsocial://notifications').trim();

    const { data: cfg, error: cfgErr } = await supabase
      .from('push_provider_config')
      .select('active_provider, onesignal_app_id')
      .eq('id', 1)
      .maybeSingle();

    if (cfgErr) {
      return jsonResponse(req, 500, { error: `Failed to read push provider config: ${cfgErr.message}` });
    }

    const activeProvider: 'FIREBASE' | 'ONESIGNAL' =
      cfg?.active_provider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';

    if (activeProvider === 'ONESIGNAL') {
      const appId = String(cfg?.onesignal_app_id || '').trim();
      const secret = await resolveOneSignalSecret(supabase);

      if (!appId || !secret.key) {
        const errMsg = !appId
          ? 'OneSignal App ID is not configured.'
          : 'ONESIGNAL_REST_API_KEY secret is not configured in Supabase Secrets.';
        await recordPushDeliveryLog(supabase, {
          provider: 'ONESIGNAL',
          targetUid,
          actorUid: adminUser.uid,
          type: 'TEST_PUSH',
          title,
          status: 'ERROR',
          deliveredCount: 0,
          failedCount: 1,
          error: errMsg,
        });
        return jsonResponse(req, 400, {
          ok: false,
          provider: 'ONESIGNAL',
          status: 'ERROR',
          delivered: 0,
          failed: 1,
          error: errMsg,
        });
      }

      const osResp = await fetch('https://api.onesignal.com/notifications', {
        method: 'POST',
        headers: {
          Authorization: `Key ${secret.key}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          app_id: appId,
          include_aliases: { external_id: [targetUid] },
          target_channel: 'push',
          headings: { en: title },
          contents: { en: messageBody },
          data: { type: 'TEST_PUSH', deepLink },
        }),
      });

      const osJson = await osResp.json().catch(() => ({}));
      const errorsText = osJson?.errors
        ? Array.isArray(osJson.errors)
          ? osJson.errors.join('; ')
          : JSON.stringify(osJson.errors)
        : !osResp.ok
          ? `OneSignal HTTP ${osResp.status}`
          : '';
      const ok = osResp.ok && !osJson?.errors && Boolean(osJson?.id);

      await recordPushDeliveryLog(supabase, {
        provider: 'ONESIGNAL',
        targetUid,
        actorUid: adminUser.uid,
        type: 'TEST_PUSH',
        title,
        status: ok ? 'SENT' : 'ERROR',
        deliveredCount: ok ? 1 : 0,
        failedCount: ok ? 0 : 1,
        error: errorsText,
      });

      if (!ok) {
        return jsonResponse(req, 502, {
          ok: false,
          provider: 'ONESIGNAL',
          status: 'ERROR',
          delivered: 0,
          failed: 1,
          error: errorsText || 'OneSignal did not confirm recipient delivery.',
        });
      }

      return jsonResponse(req, 200, {
        ok: true,
        provider: 'ONESIGNAL',
        status: 'SENT',
        delivered: 1,
        failed: 0,
        message: 'Test push dispatched via OneSignal.',
      });
    }

    // FIREBASE FCM HTTP v1 delivery
    const oauth = await getGoogleAccessToken();
    if (!oauth) {
      const errMsg =
        'FIREBASE_SERVICE_ACCOUNT_JSON secret is missing in Supabase Edge Function Secrets; cannot send server-side FCM test push.';
      await recordPushDeliveryLog(supabase, {
        provider: 'FIREBASE',
        targetUid,
        actorUid: adminUser.uid,
        type: 'TEST_PUSH',
        title,
        status: 'ERROR',
        deliveredCount: 0,
        failedCount: 1,
        error: errMsg,
      });
      return jsonResponse(req, 503, {
        ok: false,
        provider: 'FIREBASE',
        status: 'ERROR',
        delivered: 0,
        failed: 1,
        error: errMsg,
      });
    }

    const tokenMap = (await rtdbGet<Record<string, { token?: string }>>(`fcm_tokens/${targetUid}`)) || {};
    const entries = Object.entries(tokenMap).filter(([, v]) => Boolean(v?.token));

    if (entries.length === 0) {
      const errMsg = 'No registered Android FCM tokens found for this user. Launch Meet Social on a device first.';
      await recordPushDeliveryLog(supabase, {
        provider: 'FIREBASE',
        targetUid,
        actorUid: adminUser.uid,
        type: 'TEST_PUSH',
        title,
        status: 'ERROR',
        deliveredCount: 0,
        failedCount: 0,
        error: errMsg,
      });
      return jsonResponse(req, 400, {
        ok: false,
        provider: 'FIREBASE',
        status: 'ERROR',
        delivered: 0,
        failed: 0,
        error: errMsg,
      });
    }

    let delivered = 0;
    let failed = 0;
    let lastError = '';

    for (const [deviceId, entry] of entries) {
      const token = String(entry.token || '');
      const fcmResp = await fetch(
        `https://fcm.googleapis.com/v1/projects/${oauth.projectId}/messages:send`,
        {
          method: 'POST',
          headers: {
            Authorization: `Bearer ${oauth.token}`,
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({
            message: {
              token,
              notification: { title, body: messageBody },
              data: {
                type: 'TEST_PUSH',
                deepLink,
                title,
                body: messageBody,
              },
              android: {
                priority: 'HIGH',
                notification: { channel_id: 'meet_social_updates' },
              },
            },
          }),
        }
      );

      if (fcmResp.ok) {
        delivered += 1;
      } else {
        failed += 1;
        const errPayload = await fcmResp.json().catch(() => ({}));
        const code = errPayload?.error?.details?.[0]?.errorCode || errPayload?.error?.status || '';
        lastError = errPayload?.error?.message || `FCM HTTP ${fcmResp.status}`;
        if (code === 'UNREGISTERED' || code === 'NOT_FOUND') {
          await rtdbDelete(`fcm_tokens/${targetUid}/${deviceId}`).catch(() => false);
        }
      }
    }

    const ok = delivered > 0;
    await recordPushDeliveryLog(supabase, {
      provider: 'FIREBASE',
      targetUid,
      actorUid: adminUser.uid,
      type: 'TEST_PUSH',
      title,
      status: ok ? 'SENT' : 'ERROR',
      deliveredCount: delivered,
      failedCount: failed,
      error: ok ? '' : lastError || 'FCM rejected all device tokens',
    });

    if (!ok) {
      return jsonResponse(req, 502, {
        ok: false,
        provider: 'FIREBASE',
        status: 'ERROR',
        delivered,
        failed,
        error: lastError || 'FCM delivery failed for all device tokens.',
      });
    }

    return jsonResponse(req, 200, {
      ok: true,
      provider: 'FIREBASE',
      status: 'SENT',
      delivered,
      failed,
      message: `Test push delivered to ${delivered} device(s) via Firebase FCM.`,
    });
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return jsonResponse(req, err.status, { error: err.message });
    }
    return jsonResponse(req, 500, {
      error: err instanceof Error ? err.message : 'Unexpected send-test-push error',
    });
  }
});
