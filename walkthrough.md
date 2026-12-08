# Meet Social Media — Security Audit & Walkthrough

## Security Summary

### Critical & High Severity Issues Identified & Remediated
1. **Unbounded Chat Media Storage Access (`supabase/storage_policies.sql`)**
   - *Vulnerability*: Policy `"Chat media sender read"` permitted `anon` and `authenticated` roles to read objects in `chat-media` directly whenever they knew or guessed paths.
   - *Remediation*: Dropped the overly broad `SELECT` policy so private buckets (`chat-media`, `identity-verification-docs`, and the new `payment-proofs` bucket) are readable solely through time-limited signed URLs minted server-side by `service_role`.
2. **Duplicate UTR Replay & Self-Approval in Manual UPI Flow (`supabase/migrations/20261207000000_stars_wallet_gifts_share_system.sql`)**
   - *Vulnerability Risk*: A user could attempt to submit the same UTR transaction ID across multiple packages/requests, or a malicious admin could credit their own wallet without secondary verification.
   - *Remediation*: Added normalized alphanumeric UTR validation (`^[A-Z0-9]{8,30}$`), a partial unique SQL index `idx_manual_payment_unique_active_utr` on `normalized_utr WHERE status IN ('PENDING', 'APPROVED')`, and an explicit self-approval block (`v_req.uid = p_admin_uid`) inside `SECURITY DEFINER` RPC `credit_approved_payment`.
3. **Race Conditions & Double-Spending on Virtual Gifts (`send_reel_gift` RPC)**
   - *Vulnerability Risk*: Concurrent client taps or retried HTTP calls could deduct Stars multiple times or create a negative balance.
   - *Remediation*: `send_reel_gift` enforces `UNIQUE(idempotency_key)` on `gift_transactions`, locks wallet rows with `FOR UPDATE`, rejects balances below `star_cost` (`INSUFFICIENT_STARS`), and atomically debits sender Stars and credits recipient Stars + creator gift revenue in a single PostgreSQL transaction.
4. **Client Trust vs Server Authority**
   - *Mitigation*: Zero secrets (`service_role`, `SUPABASE_ACCESS_TOKEN`, `ONESIGNAL_REST_API_KEY`, `FIREBASE_SERVICE_ACCOUNT_JSON`) exist in APK resources or RTDB. All privileged mutations verify the caller's Firebase ID token (`requireFirebaseUid` / `requireFirebaseAdmin` in `_shared/firebaseAuth.ts` and `backend/src/middleware/auth.js`).
   - *Google Play Policy & Permissions*: Media selection uses the Zero-Permission Android Photo Picker (`ActivityResultContracts.PickVisualMedia`); `allowManualUpiInApp` defaults cleanly with an explicit Play Billing disclosure banner so Play Store distribution remains compliant.

---

## PoC Verification Matrix

| Area | Attack Vector / Test Case | Enforcement Layer | Expected Outcome |
| --- | --- | --- | --- |
| **Manual UPI UTR Replay** | Submit identical `utrNumber` (`utr 99887766` then `UTR99887766`) while `PENDING` or `APPROVED` | PostgreSQL `idx_manual_payment_unique_active_utr` + `stars-wallet-api` | `409 Conflict`: duplicate active UTR rejected before insert |
| **Admin Self-Approval** | Compromised admin attempts `approve_manual_payment` on their own UID request | `credit_approved_payment` SQL RPC check | Raises `Self-approval of manual payment requests is prohibited` |
| **Private Payment Screenshots** | Unauthenticated `GET` against `payment-proofs/<uid>/<file>` | Supabase Storage private bucket (`public = false`) + RLS | `400/403` denied; admins receive 1-hour signed URLs only |
| **Reel Gift Double-Spend** | Rapidly tap gift button twice or replay with insufficient Stars | `UNIQUE(idempotency_key)` + `FOR UPDATE` row lock + Android debounce | Duplicate key returns `duplicate: true` without extra debit; insufficient Stars returns `402` |
| **Feed & Friends Crashes / Race Conditions** | Simultaneous Accept/Remove taps, null/invalid Firebase keys (`bad/path`), duplicate posts/requests | `isValidFirebaseKey`, `_processingFriendUids` mutex, `.distinctBy { ... }` guards | Operations debounced, malformed keys rejected cleanly, LazyColumn keys guaranteed unique |
| **Deep Link & Dynamic Share URLs** | Open `/p/{postId}`, `/r/{reelId}`, custom HTTPS domain, or deleted post ID | `AndroidManifest.xml`, `MeetNotificationRouter`, `PostDetailScreen` / `ReelDetailScreen` | Opens target post/reel directly or renders clean unavailable fallback card |

---

## Dual Package Configuration & Deployment Notes

- **Normal User APK**: `com.slstrms.meetsocial` (`BuildConfig.IS_ADMIN_APP = false`) — built with `gradle assembleDebug`.
- **Dedicated Admin APK**: `com.slstrms.meetsocial.admin` (`BuildConfig.IS_ADMIN_APP = true`) — built with `gradle assembleDebug -PMEET_ADMIN_MODE=true` and exported to `output/admin.apk`.
- **Live Supabase Rollout**: When running in an environment with your Supabase CLI and `SUPABASE_ACCESS_TOKEN`, run `bash supabase/deploy_and_verify.sh` after applying migrations in `supabase/migrations/` (`20261206000000_push_provider_system.sql` and `20261207000000_stars_wallet_gifts_share_system.sql`) and `supabase/storage_policies.sql`.
