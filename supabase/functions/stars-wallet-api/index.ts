import {
  buildCorsHeaders,
  getSupabaseAdmin,
  HttpAuthError,
  jsonResponse,
  requireFirebaseAdmin,
  rtdbGet,
  rtdbPost,
  rtdbPut,
  verifyFirebaseIdToken,
} from '../_shared/firebaseAuth.ts';

function normalizeDomainUrl(raw: string): string {
  const trimmed = String(raw || '').trim().replace(/\/+$/, '');
  if (!trimmed) return 'https://meetsocial.app';
  const withScheme = /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;
  let parsed: URL;
  try {
    parsed = new URL(withScheme);
  } catch {
    throw new HttpAuthError(400, 'Invalid share base domain URL.');
  }
  if (parsed.protocol !== 'https:') {
    throw new HttpAuthError(400, 'Share domain must use https://.');
  }
  if (!parsed.hostname || parsed.hostname.length < 3 || !parsed.hostname.includes('.')) {
    throw new HttpAuthError(400, 'Share domain hostname is invalid.');
  }
  return `https://${parsed.hostname.toLowerCase()}${parsed.port ? `:${parsed.port}` : ''}`;
}

function normalizeUtr(raw: string): string {
  return String(raw || '').trim().toUpperCase().replace(/\s+/g, '');
}

async function createSignedProofUrl(
  supabase: ReturnType<typeof getSupabaseAdmin>,
  storagePath: string
): Promise<string> {
  if (!storagePath || !storagePath.includes('/')) return '';
  const { data } = await supabase.storage
    .from('payment-proofs')
    .createSignedUrl(storagePath, 60 * 15);
  return data?.signedUrl || '';
}

async function syncWalletToRtdb(
  supabase: ReturnType<typeof getSupabaseAdmin>,
  uid: string
) {
  if (!uid) return;
  const { data: wallet } = await supabase
    .from('stars_wallets')
    .select('uid, balance_stars, total_purchased_stars, total_gifted_stars, total_received_stars, updated_at')
    .eq('uid', uid)
    .maybeSingle();
  if (!wallet) return;
  await rtdbPut(`stars_wallets/${uid}`, {
    uid,
    balanceStars: wallet.balance_stars,
    totalPurchasedStars: wallet.total_purchased_stars,
    totalGiftedStars: wallet.total_gifted_stars,
    totalReceivedStars: wallet.total_received_stars,
    updatedAt: new Date(wallet.updated_at).getTime(),
  }).catch(() => false);
}

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: buildCorsHeaders(req) });
  }

  try {
    const supabase = getSupabaseAdmin();
    const user = await verifyFirebaseIdToken(req);

    if (req.method === 'GET') {
      const url = new URL(req.url);
      const includeAdmin = url.searchParams.get('admin') === '1';

      if (includeAdmin) {
        await requireFirebaseAdmin(req, supabase);
      }

      const [
        shareRes,
        packagesRes,
        giftsRes,
        paymentSettingsRes,
        walletRes,
        txRes,
        myReqRes,
        giftHistRes,
      ] = await Promise.all([
        supabase.from('platform_share_config').select('*').eq('id', 1).maybeSingle(),
        supabase.from('star_packages').select('*').order('sort_order', { ascending: true }),
        supabase.from('virtual_gifts').select('*').order('sort_order', { ascending: true }),
        supabase.from('manual_payment_settings').select('*').eq('id', 1).maybeSingle(),
        supabase.from('stars_wallets').select('*').eq('uid', user.uid).maybeSingle(),
        supabase
          .from('star_transactions')
          .select('*')
          .eq('uid', user.uid)
          .order('created_at', { ascending: false })
          .limit(40),
        supabase
          .from('manual_payment_requests')
          .select('*')
          .eq('uid', user.uid)
          .order('created_at', { ascending: false })
          .limit(25),
        supabase
          .from('gift_transactions')
          .select('*')
          .or(`sender_uid.eq.${user.uid},recipient_uid.eq.${user.uid}`)
          .order('created_at', { ascending: false })
          .limit(40),
      ]);

      let adminRequests: Record<string, unknown>[] = [];
      let adminGifts: Record<string, unknown>[] = [];
      if (includeAdmin) {
        const [{ data: allReqs }, { data: allGifts }] = await Promise.all([
          supabase
            .from('manual_payment_requests')
            .select('*')
            .order('created_at', { ascending: false })
            .limit(60),
          supabase
            .from('gift_transactions')
            .select('*')
            .order('created_at', { ascending: false })
            .limit(60),
        ]);
        adminRequests = await Promise.all(
          (allReqs || []).map(async (r) => ({
            ...r,
            proof_signed_url: await createSignedProofUrl(supabase, String(r.proof_storage_path || '')),
          }))
        );
        adminGifts = allGifts || [];
      }

      return jsonResponse(req, 200, {
        ok: true,
        shareConfig: shareRes.data || { id: 1, base_domain: 'https://meetsocial.app', sharing_enabled: true },
        starPackages: packagesRes.data || [],
        virtualGifts: giftsRes.data || [],
        paymentSettings: paymentSettingsRes.data || {
          id: 1,
          upi_id: '',
          payee_name: 'Meet Social Media',
          qr_code_url: '',
          instructions: '',
          manual_upi_enabled: true,
          allow_manual_upi_in_app: true,
        },
        wallet: walletRes.data || {
          uid: user.uid,
          balance_stars: 0,
          total_purchased_stars: 0,
          total_gifted_stars: 0,
          total_received_stars: 0,
        },
        transactions: txRes.data || [],
        paymentRequests: myReqRes.data || [],
        giftTransactions: giftHistRes.data || [],
        ...(includeAdmin ? { adminPaymentRequests: adminRequests, adminGiftTransactions: adminGifts } : {}),
      });
    }

    if (req.method === 'POST') {
      const body = await req.json().catch(() => ({}));
      const action = String(body?.action || '').trim();

      if (action === 'create_proof_upload_url') {
        const mimeType = String(body?.mimeType || 'image/jpeg').trim().toLowerCase();
        const allowedMimes = new Set(['image/jpeg', 'image/png', 'image/webp']);
        if (!allowedMimes.has(mimeType)) {
          return jsonResponse(req, 400, { error: 'Unsupported proof image format. Use JPG, PNG, or WEBP.' });
        }
        const ext = mimeType === 'image/png' ? 'png' : mimeType === 'image/webp' ? 'webp' : 'jpg';
        const objectPath = `${user.uid}/proof_${Date.now()}_${crypto.randomUUID().slice(0, 8)}.${ext}`;
        const { data, error } = await supabase.storage
          .from('payment-proofs')
          .createSignedUploadUrl(objectPath);
        if (error || !data) {
          return jsonResponse(req, 500, { error: error?.message || 'Could not create signed proof upload URL.' });
        }
        return jsonResponse(req, 200, {
          ok: true,
          storagePath: objectPath,
          signedUrl: data.signedUrl,
          token: data.token,
        });
      }

      if (action === 'submit_manual_payment') {
        const packageId = String(body?.packageId || '').trim();
        const rawUtr = normalizeUtr(body?.utrNumber || '');
        const proofPath = String(body?.proofStoragePath || '').trim();
        const note = String(body?.note || '').trim().slice(0, 200);

        if (!packageId) return jsonResponse(req, 400, { error: 'Select a valid Star package.' });
        if (!/^[A-Z0-9]{8,30}$/.test(rawUtr)) {
          return jsonResponse(req, 400, { error: 'Enter a valid alphanumeric UTR / Transaction ID (8-30 chars).' });
        }
        if (!proofPath.startsWith(`${user.uid}/`)) {
          return jsonResponse(req, 403, { error: 'Invalid payment proof storage path.' });
        }

        const [{ data: settings }, { data: pkg }] = await Promise.all([
          supabase.from('manual_payment_settings').select('*').eq('id', 1).maybeSingle(),
          supabase.from('star_packages').select('*').eq('id', packageId).eq('active', true).maybeSingle(),
        ]);

        if (settings && !settings.manual_upi_enabled) {
          return jsonResponse(req, 400, { error: 'Manual UPI payments are currently disabled by admin.' });
        }
        if (!pkg) {
          return jsonResponse(req, 404, { error: 'Selected Star package is no longer active.' });
        }

        const totalStars = Number(pkg.stars_amount) + Number(pkg.bonus_stars || 0);
        const userName =
          String(body?.userName || '').trim() ||
          String((await rtdbGet(`users/${user.uid}/fullName`)) || 'Meet User');

        const { data: inserted, error: insertErr } = await supabase
          .from('manual_payment_requests')
          .insert({
            uid: user.uid,
            user_name: userName,
            package_id: pkg.id,
            package_title: pkg.title,
            stars_credited: totalStars,
            amount_inr: pkg.price_inr,
            utr_number: rawUtr,
            normalized_utr: rawUtr,
            proof_storage_path: proofPath,
            note,
            status: 'PENDING',
          })
          .select('*')
          .single();

        if (insertErr) {
          const msg = insertErr.message.includes('idx_manual_payment_unique_active_utr')
            ? 'This UTR / Transaction ID has already been submitted.'
            : insertErr.message;
          return jsonResponse(req, 409, { error: msg });
        }

        await rtdbPut(`manual_payment_requests/${inserted.id}`, {
          requestId: inserted.id,
          uid: user.uid,
          userName,
          packageId: pkg.id,
          packageTitle: pkg.title,
          starsCredited: totalStars,
          amountInr: Number(pkg.price_inr),
          utrNumber: rawUtr,
          proofStoragePath: proofPath,
          note,
          status: 'PENDING',
          createdAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, {
          ok: true,
          request: inserted,
          message: 'Payment proof submitted for admin verification.',
        });
      }

      if (action === 'send_reel_gift') {
        const reelId = String(body?.reelId || '').trim();
        const giftId = String(body?.giftId || '').trim();
        const idempotencyKey = String(body?.idempotencyKey || '').trim();
        if (!reelId || !giftId || !idempotencyKey) {
          return jsonResponse(req, 400, { error: 'reelId, giftId, and idempotencyKey are required.' });
        }

        const reelData = await rtdbGet<{ authorId?: string; authorName?: string }>(`reels/${reelId}`);
        const recipientUid = String(reelData?.authorId || body?.recipientUid || '').trim();
        if (!recipientUid) {
          return jsonResponse(req, 404, { error: 'Reel creator could not be resolved.' });
        }
        if (recipientUid === user.uid) {
          return jsonResponse(req, 400, { error: 'You cannot send a gift to your own Reel.' });
        }

        const senderName =
          String(body?.senderName || '').trim() ||
          String((await rtdbGet(`users/${user.uid}/fullName`)) || 'Fan');
        const recipientName =
          String(reelData?.authorName || '').trim() ||
          String((await rtdbGet(`users/${recipientUid}/fullName`)) || 'Creator');

        const { data: rpcRows, error: rpcErr } = await supabase.rpc('send_reel_gift', {
          p_idempotency_key: idempotencyKey,
          p_sender_uid: user.uid,
          p_sender_name: senderName,
          p_recipient_uid: recipientUid,
          p_recipient_name: recipientName,
          p_reel_id: reelId,
          p_gift_id: giftId,
        });

        if (rpcErr || !Array.isArray(rpcRows) || rpcRows.length === 0) {
          const rawMsg = rpcErr?.message || 'Failed to send gift';
          const status = rawMsg.includes('INSUFFICIENT_STARS') ? 402 : 400;
          return jsonResponse(req, status, { error: rawMsg });
        }

        const row = rpcRows[0];
        await Promise.all([
          syncWalletToRtdb(supabase, user.uid),
          syncWalletToRtdb(supabase, recipientUid),
          rtdbPut(`gift_transactions/${row.gift_tx_id}`, {
            transactionId: row.gift_tx_id,
            reelId,
            senderUid: user.uid,
            senderName,
            recipientUid,
            recipientName,
            giftId,
            giftName: row.gift_name,
            giftEmoji: row.gift_emoji,
            starCost: row.star_cost,
            creatorShareInr: Number(row.creator_share_inr || 0),
            createdAt: Date.now(),
          }).catch(() => false),
        ]);

        if (!row.duplicate) {
          await rtdbPost(`notifications/${recipientUid}`, {
            actorUid: user.uid,
            type: 'GIFT_RECEIVED',
            title: `${row.gift_emoji} New Reel Gift!`,
            body: `${senderName} sent you ${row.gift_name} (${row.star_cost} Stars).`,
            deepLink: `https://meetsocial.app/r/${encodeURIComponent(reelId)}`,
            read: false,
            createdAt: Date.now(),
          }).catch(() => false);
        }

        return jsonResponse(req, 200, {
          ok: true,
          duplicate: row.duplicate,
          transactionId: row.gift_tx_id,
          senderBalanceStars: row.sender_new_balance,
          starCost: row.star_cost,
          giftName: row.gift_name,
          giftEmoji: row.gift_emoji,
          message: `Sent ${row.gift_emoji} ${row.gift_name}!`,
        });
      }

      // Admin actions below
      const adminUser = await requireFirebaseAdmin(req, supabase);

      if (action === 'update_share_config') {
        const baseDomain = normalizeDomainUrl(String(body?.baseDomain || 'https://meetsocial.app'));
        const sharingEnabled = body?.sharingEnabled !== false;
        const fingerprints = Array.isArray(body?.androidSha256Fingerprints)
          ? body.androidSha256Fingerprints.map((s: unknown) => String(s || '').trim()).filter(Boolean)
          : undefined;

        const { data: saved, error: saveErr } = await supabase
          .from('platform_share_config')
          .upsert(
            {
              id: 1,
              base_domain: baseDomain,
              sharing_enabled: sharingEnabled,
              ...(fingerprints ? { android_sha256_fingerprints: fingerprints } : {}),
              updated_by_uid: adminUser.uid,
              updated_at: new Date().toISOString(),
            },
            { onConflict: 'id' }
          )
          .select('*')
          .single();
        if (saveErr) return jsonResponse(req, 500, { error: saveErr.message });

        await rtdbPut('share_config', {
          baseDomain,
          sharingEnabled,
          updatedByUid: adminUser.uid,
          updatedAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, shareConfig: saved, message: 'Share URL config saved.' });
      }

      if (action === 'update_payment_settings') {
        const upiId = String(body?.upiId || '').trim();
        const payeeName = String(body?.payeeName || 'Meet Social Media').trim();
        const qrCodeUrl = String(body?.qrCodeUrl || '').trim();
        const instructions = String(body?.instructions || '').trim();
        const manualUpiEnabled = body?.manualUpiEnabled !== false;
        const allowManualUpiInApp = body?.allowManualUpiInApp !== false;

        if (manualUpiEnabled && (!upiId || !upiId.includes('@'))) {
          return jsonResponse(req, 400, { error: 'Enter a valid UPI ID (example@upi) before enabling manual payments.' });
        }

        const { data: saved, error: saveErr } = await supabase
          .from('manual_payment_settings')
          .upsert(
            {
              id: 1,
              upi_id: upiId,
              payee_name: payeeName,
              qr_code_url: qrCodeUrl,
              instructions,
              manual_upi_enabled: manualUpiEnabled,
              allow_manual_upi_in_app: allowManualUpiInApp,
              updated_by_uid: adminUser.uid,
              updated_at: new Date().toISOString(),
            },
            { onConflict: 'id' }
          )
          .select('*')
          .single();
        if (saveErr) return jsonResponse(req, 500, { error: saveErr.message });

        await rtdbPut('manual_payment_settings', {
          upiId,
          payeeName,
          qrCodeUrl,
          instructions,
          manualUpiEnabled,
          allowManualUpiInApp,
          updatedAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, paymentSettings: saved, message: 'Manual payment settings updated.' });
      }

      if (action === 'upsert_star_package') {
        const id = String(body?.id || `pack_${Date.now()}`).trim();
        const title = String(body?.title || '').trim();
        const starsAmount = Number(body?.starsAmount || 0);
        const bonusStars = Number(body?.bonusStars || 0);
        const priceInr = Number(body?.priceInr || 0);
        const badgeLabel = String(body?.badgeLabel || '').trim();
        const active = body?.active !== false;
        if (!title || starsAmount <= 0 || priceInr <= 0) {
          return jsonResponse(req, 400, { error: 'Valid package title, stars amount, and INR price are required.' });
        }
        const { data: saved, error: err } = await supabase
          .from('star_packages')
          .upsert({
            id,
            title,
            stars_amount: Math.floor(starsAmount),
            bonus_stars: Math.max(0, Math.floor(bonusStars)),
            price_inr: priceInr,
            badge_label: badgeLabel,
            active,
            updated_at: new Date().toISOString(),
          })
          .select('*')
          .single();
        if (err) return jsonResponse(req, 500, { error: err.message });

        await rtdbPut(`star_packages/${id}`, {
          packageId: id,
          title,
          starsAmount: Math.floor(starsAmount),
          bonusStars: Math.max(0, Math.floor(bonusStars)),
          priceInr,
          badgeLabel,
          active,
          updatedAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, package: saved, message: 'Star package saved.' });
      }

      if (action === 'upsert_virtual_gift') {
        const id = String(body?.id || `gift_${Date.now()}`).trim();
        const name = String(body?.name || '').trim();
        const emoji = String(body?.emoji || '🎁').trim();
        const iconUrl = String(body?.iconUrl || '').trim();
        const starCost = Number(body?.starCost || 0);
        const animationType = String(body?.animationType || 'PULSE').trim();
        const active = body?.active !== false;
        if (!name || starCost <= 0) {
          return jsonResponse(req, 400, { error: 'Gift name and positive Star cost are required.' });
        }
        const { data: saved, error: err } = await supabase
          .from('virtual_gifts')
          .upsert({
            id,
            name,
            emoji,
            icon_url: iconUrl,
            star_cost: Math.floor(starCost),
            animation_type: animationType,
            active,
            updated_at: new Date().toISOString(),
          })
          .select('*')
          .single();
        if (err) return jsonResponse(req, 500, { error: err.message });

        await rtdbPut(`virtual_gifts/${id}`, {
          giftId: id,
          name,
          emoji,
          iconUrl,
          starCost: Math.floor(starCost),
          coinCost: Math.floor(starCost),
          valueInr: Math.floor(starCost),
          animationType,
          active,
          updatedAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, gift: saved, message: 'Virtual gift saved.' });
      }

      if (action === 'approve_manual_payment') {
        const requestId = String(body?.requestId || '').trim();
        if (!requestId) return jsonResponse(req, 400, { error: 'requestId required.' });

        const { data: rows, error: rpcErr } = await supabase.rpc('credit_approved_payment', {
          p_request_id: requestId,
          p_admin_uid: adminUser.uid,
        });
        if (rpcErr || !Array.isArray(rows) || rows.length === 0) {
          return jsonResponse(req, 400, { error: rpcErr?.message || 'Approval failed.' });
        }
        const row = rows[0];
        await syncWalletToRtdb(supabase, row.target_uid);
        await rtdbPut(`manual_payment_requests/${requestId}/status`, 'APPROVED').catch(() => false);
        await rtdbPost(`notifications/${row.target_uid}`, {
          actorUid: adminUser.uid,
          type: 'PAYMENT_UPDATE',
          title: '⭐ Stars Credited!',
          body: `Your ${row.package_title} payment was approved (+${row.stars_added} Stars).`,
          deepLink: 'meetsocial://wallet',
          read: false,
          createdAt: Date.now(),
        }).catch(() => false);
        await rtdbPost('admin_audit_logs', {
          adminUid: adminUser.uid,
          action: 'MANUAL_PAYMENT_APPROVED',
          targetPath: `manual_payment_requests/${requestId}`,
          details: `Credited +${row.stars_added} Stars to ${row.target_uid}`,
          createdAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, {
          ok: true,
          creditedStars: row.stars_added,
          newBalance: row.new_balance,
          message: `Approved +${row.stars_added} Stars`,
        });
      }

      if (action === 'reject_manual_payment') {
        const requestId = String(body?.requestId || '').trim();
        const reason = String(body?.reason || '').trim();
        if (!requestId || !reason) {
          return jsonResponse(req, 400, { error: 'requestId and rejection reason are required.' });
        }
        const { data: rows, error: rpcErr } = await supabase.rpc('reject_manual_payment', {
          p_request_id: requestId,
          p_admin_uid: adminUser.uid,
          p_reason: reason,
        });
        if (rpcErr || !Array.isArray(rows) || rows.length === 0) {
          return jsonResponse(req, 400, { error: rpcErr?.message || 'Rejection failed.' });
        }
        const row = rows[0];
        await rtdbPut(`manual_payment_requests/${requestId}/status`, 'REJECTED').catch(() => false);
        await rtdbPut(`manual_payment_requests/${requestId}/rejectionReason`, row.rejection_reason).catch(() => false);
        await rtdbPost(`notifications/${row.target_uid}`, {
          actorUid: adminUser.uid,
          type: 'PAYMENT_UPDATE',
          title: 'Payment Request Rejected',
          body: `${row.package_title}: ${row.rejection_reason}`,
          deepLink: 'meetsocial://wallet',
          read: false,
          createdAt: Date.now(),
        }).catch(() => false);
        await rtdbPost('admin_audit_logs', {
          adminUid: adminUser.uid,
          action: 'MANUAL_PAYMENT_REJECTED',
          targetPath: `manual_payment_requests/${requestId}`,
          details: `Rejected request for ${row.target_uid}: ${row.rejection_reason}`,
          createdAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, message: 'Payment request rejected.' });
      }

      if (action === 'admin_adjust_stars') {
        const targetUid = String(body?.targetUid || '').trim();
        const delta = Number(body?.delta || 0);
        const reason = String(body?.reason || '').trim();
        if (!targetUid || !Number.isFinite(delta) || delta === 0) {
          return jsonResponse(req, 400, { error: 'targetUid and non-zero delta required.' });
        }
        const { data: rows, error: rpcErr } = await supabase.rpc('admin_adjust_stars', {
          p_target_uid: targetUid,
          p_delta: Math.trunc(delta),
          p_reason: reason,
          p_admin_uid: adminUser.uid,
        });
        if (rpcErr || !Array.isArray(rows) || rows.length === 0) {
          return jsonResponse(req, 400, { error: rpcErr?.message || 'Adjustment failed.' });
        }
        const row = rows[0];
        await syncWalletToRtdb(supabase, targetUid);
        await rtdbPost('admin_audit_logs', {
          adminUid: adminUser.uid,
          action: 'ADMIN_STARS_ADJUST',
          targetPath: `stars_wallets/${targetUid}`,
          details: `Adjusted Stars by ${row.stars_delta}: ${reason || 'Manual adjustment'}`,
          createdAt: Date.now(),
        }).catch(() => false);

        return jsonResponse(req, 200, { ok: true, newBalance: row.new_balance, message: 'Stars wallet updated.' });
      }

      return jsonResponse(req, 400, { error: `Unknown action: ${action}` });
    }

    return jsonResponse(req, 405, { error: 'Method not allowed' });
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return jsonResponse(req, err.status, { error: err.message });
    }
    return jsonResponse(req, 500, {
      error: err instanceof Error ? err.message : 'Unexpected stars-wallet-api error',
    });
  }
});
