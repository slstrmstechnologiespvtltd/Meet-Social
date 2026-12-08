import {
  buildCorsHeaders,
  HttpAuthError,
  jsonResponse,
  rtdbDelete,
  rtdbGet,
  rtdbPut,
  verifyFirebaseIdToken,
} from '../_shared/firebaseAuth.ts';

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: buildCorsHeaders(req) });
  }

  try {
    const user = await verifyFirebaseIdToken(req);

    if (req.method === 'POST') {
      const body = await req.json().catch(() => ({}));
      const action = String(body?.action || '').trim();

      if (action === 'toggle_reel_like') {
        const reelId = String(body?.reelId || '').trim();
        if (!reelId || /[.#$\[\]/]/.test(reelId)) {
          return jsonResponse(req, 400, { error: 'Valid reelId is required.' });
        }

        const existing = await rtdbGet(`reel_likes/${reelId}/${user.uid}`);
        const shouldLike = body?.liked !== undefined ? Boolean(body.liked) : !existing;

        if (shouldLike) {
          await rtdbPut(`reel_likes/${reelId}/${user.uid}`, Date.now());
        } else {
          await rtdbDelete(`reel_likes/${reelId}/${user.uid}`);
        }

        const likesMap = (await rtdbGet<Record<string, unknown>>(`reel_likes/${reelId}`)) || {};
        const count = Object.keys(likesMap).length;
        await rtdbPut(`reels/${reelId}/likesCount`, count);

        return jsonResponse(req, 200, {
          ok: true,
          reelId,
          liked: shouldLike,
          likesCount: count,
        });
      }

      if (action === 'sync_friend_counts') {
        const peerUid = String(body?.peerUid || '').trim();
        if (!peerUid || /[.#$\[\]/]/.test(peerUid)) {
          return jsonResponse(req, 400, { error: 'Valid peerUid is required.' });
        }

        const [myFriendsMap, peerFriendsMap] = await Promise.all([
          rtdbGet<Record<string, unknown>>(`friends/${user.uid}`),
          rtdbGet<Record<string, unknown>>(`friends/${peerUid}`),
        ]);

        const myCount = Object.keys(myFriendsMap || {}).length;
        const peerCount = Object.keys(peerFriendsMap || {}).length;

        await Promise.all([
          rtdbPut(`users/${user.uid}/friendsCount`, myCount),
          rtdbPut(`users/${peerUid}/friendsCount`, peerCount),
        ]);

        return jsonResponse(req, 200, {
          ok: true,
          myFriendsCount: myCount,
          peerFriendsCount: peerCount,
        });
      }

      return jsonResponse(req, 400, { error: `Unknown action: ${action}` });
    }

    return jsonResponse(req, 405, { error: 'Method not allowed' });
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return jsonResponse(req, err.status, { error: err.message });
    }
    return jsonResponse(req, 500, {
      error: err instanceof Error ? err.message : 'Unexpected reels-interact error',
    });
  }
});
