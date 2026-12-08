import React, { useEffect, useState } from 'react';
import { ref, onValue, set, push, remove } from 'firebase/database';

const BADGES = ['BLUE', 'GOLD', 'BUSINESS', 'OFFICIAL'];
const TIERS = ['NORMAL', 'VERIFIED', 'CREATOR', 'PREMIUM', 'BUSINESS'];

export default function PlatformPanels({ tab, db, user, callBackend }) {
  const [supaCfg, setSupaCfg] = useState({ projectUrl: '', publishableKey: '', healthStatus: 'UNKNOWN' });
  const [serviceRoleInput, setServiceRoleInput] = useState('');
  const [storageTestResult, setStorageTestResult] = useState(null);

  const [selectedTier, setSelectedTier] = useState('NORMAL');
  const [globalLimits, setGlobalLimits] = useState({});
  const [limitForm, setLimitForm] = useState({
    unlimited: false, limitsEnabled: true, dailyPosts: 10, dailyImagePosts: 8,
    dailyVideoPosts: 4, dailyReels: 5, dailyStories: 12, maxImagesPerPost: 6, maxMediaUploadSizeMb: 120,
  });
  const [limitTargetUid, setLimitTargetUid] = useState('');

  const [splash, setSplash] = useState({
    enabled: true, animationEnabled: true, appName: 'Meet Social Media',
    tagline: 'Connect. Share. Inspire.', logoUrl: '', backgroundHex: '#0A192F',
    gradientEndHex: '#0866FF', animationType: 'ZOOM', animationSpeed: 1.0, showLoadingIndicator: true, minDurationMs: 1600,
  });
  const [onboarding, setOnboarding] = useState({ enabled: true, slides: [] });

  const [appUpdate, setAppUpdate] = useState({
    enabled: false, latestVersionCode: 2, latestVersionName: '1.1.0', minSupportedVersionCode: 1,
    forceUpdate: false, title: 'Meet Social Media Update Available', changelog: '', downloadUrl: '', sha256Checksum: '',
  });
  const [notifyUpdatePush, setNotifyUpdatePush] = useState(true);

  const [kycApps, setKycApps] = useState([]);
  const [kycPreviews, setKycPreviews] = useState({});
  const [kycReason, setKycReason] = useState('');

  const [notices, setNotices] = useState([]);
  const [noticeDraft, setNoticeDraft] = useState({ title: '', message: '', category: 'ANNOUNCEMENT', linkUrl: '', pinned: false });
  const [sponsoredList, setSponsoredList] = useState([]);
  const [spDraft, setSpDraft] = useState({ sponsorName: '', title: '', body: '', mediaUrl: '', destinationUrl: '', ctaLabel: 'Learn More' });

  const [pushCfg, setPushCfg] = useState({
    activeProvider: 'FIREBASE',
    firebaseEnabled: true,
    oneSignalEnabled: false,
    oneSignalAppId: '',
    oneSignalRestApiKey: '',
    hasOneSignalSecret: false,
    hasFirebaseServiceAccount: false,
  });
  const [pushLogs, setPushLogs] = useState([]);
  const [edgePushLogs, setEdgePushLogs] = useState([]);
  const [edgePushLoaded, setEdgePushLoaded] = useState(false);
  const [pushLoading, setPushLoading] = useState(false);
  const [pushSaving, setPushSaving] = useState(false);
  const [pushTesting, setPushTesting] = useState(false);
  const [pushFeedback, setPushFeedback] = useState(null);
  const [reelRules, setReelRules] = useState({ minWatchMs: 3000, cooldownHours: 12, rateLimitPerMinute: 20 });
  const [perfLogs, setPerfLogs] = useState([]);
  const [crashLogs, setCrashLogs] = useState([]);

  useEffect(() => {
    if (!db) return;
    const unsubs = [
      onValue(ref(db, 'supabase_config_public'), (s) => s.val() && setSupaCfg(s.val())),
      onValue(ref(db, 'global_limits'), (s) => setGlobalLimits(s.val() || {})),
      onValue(ref(db, 'splash_config'), (s) => s.val() && setSplash((prev) => ({ ...prev, ...s.val() }))),
      onValue(ref(db, 'onboarding_config'), (s) => s.val() && setOnboarding(s.val())),
      onValue(ref(db, 'app_update_config'), (s) => s.val() && setAppUpdate((prev) => ({ ...prev, ...s.val() }))),
      onValue(ref(db, 'verification_requests'), (s) => {
        const list = Object.entries(s.val() || {}).map(([uid, v]) => ({ uid, ...v }));
        list.sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
        setKycApps(list);
      }),
      onValue(ref(db, 'admin_notices'), (s) => setNotices(Object.entries(s.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'sponsored_posts'), (s) => setSponsoredList(Object.entries(s.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'push_provider_config'), (s) => s.val() && setPushCfg((prev) => ({ ...prev, ...s.val() }))),
      onValue(ref(db, 'push_delivery_logs'), (s) => {
        const list = Object.entries(s.val() || {}).map(([id, v]) => ({ id, ...v }));
        list.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
        setPushLogs(list.slice(0, 25));
      }),
      onValue(ref(db, 'reel_view_settings'), (s) => s.val() && setReelRules((prev) => ({ ...prev, ...s.val() }))),
      onValue(ref(db, 'performance_metrics'), (s) => {
        const list = Object.entries(s.val() || {}).map(([id, v]) => ({ id, ...v }));
        list.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
        setPerfLogs(list.slice(0, 25));
      }),
      onValue(ref(db, 'crash_reports'), (s) => {
        const list = Object.entries(s.val() || {}).map(([id, v]) => ({ id, ...v }));
        list.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
        setCrashLogs(list.slice(0, 25));
      }),
    ];
    return () => unsubs.forEach((u) => u());
  }, [db]);

  useEffect(() => {
    if (globalLimits[selectedTier]) {
      setLimitForm((prev) => ({ ...prev, ...globalLimits[selectedTier] }));
    }
  }, [selectedTier, globalLimits]);

  function resolveSupabaseConfig() {
    const rawUrl = String(supaCfg?.projectUrl || import.meta.env.VITE_SUPABASE_URL || '').trim().replace(/\/+$/, '');
    const rawKey = String(supaCfg?.publishableKey || import.meta.env.VITE_SUPABASE_ANON_KEY || '').trim();
    const validKey = rawKey && !rawKey.startsWith('YOUR_') ? rawKey : '';
    return { url: rawUrl, key: validKey };
  }

  async function callSupabasePushFunction(fnName, method = 'GET', payload = null) {
    const { url, key } = resolveSupabaseConfig();
    if (!url.startsWith('https://')) {
      throw new Error('Supabase Project URL is not configured.');
    }
    if (!user) {
      throw new Error('Admin sign-in is required.');
    }
    const idToken = await user.getIdToken();
    const headers = {
      'x-firebase-auth': `Bearer ${idToken}`,
      ...(key ? { apikey: key } : {}),
      ...(method !== 'GET' ? { 'Content-Type': 'application/json' } : {}),
    };
    const res = await fetch(`${url}/functions/v1/${fnName}`, {
      method,
      headers,
      ...(method !== 'GET' ? { body: JSON.stringify(payload || {}) } : {}),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data?.ok === false) {
      if (res.status === 404) {
        throw new Error(`Supabase Edge Function '${fnName}' is not deployed yet.`);
      }
      throw new Error(data?.error || data?.message || `Edge Function returned HTTP ${res.status}`);
    }
    return data;
  }

  async function loadPushProviderFromEdge(silent = false) {
    if (!user) return;
    const { url } = resolveSupabaseConfig();
    if (!url.startsWith('https://')) return;
    if (!silent) setPushLoading(true);
    try {
      const data = await callSupabasePushFunction('push-provider-config', 'GET');
      setEdgePushLoaded(true);
      setPushCfg((prev) => ({
        ...prev,
        activeProvider: data.activeProvider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE',
        firebaseEnabled: Boolean(data.firebaseEnabled),
        oneSignalEnabled: Boolean(data.oneSignalEnabled),
        oneSignalAppId: data.oneSignalAppId || '',
        hasOneSignalSecret: Boolean(data.hasOneSignalSecret),
        oneSignalSecretSource: data.oneSignalSecretSource || 'NONE',
        hasFirebaseServiceAccount: Boolean(data.hasFirebaseServiceAccount),
      }));
      if (Array.isArray(data.logs)) {
        setEdgePushLogs(data.logs);
      }
      if (!silent) setPushFeedback((prev) => (prev?.isError ? null : prev));
    } catch (err) {
      if (!silent) {
        setEdgePushLoaded(false);
        setPushFeedback({ isError: true, message: err.message || 'Failed to load push settings' });
      }
    } finally {
      if (!silent) setPushLoading(false);
    }
  }

  useEffect(() => {
    if (tab === 'pushhealth' && user) {
      loadPushProviderFromEdge(false);
    }
  }, [tab, user?.uid, supaCfg?.projectUrl]);

  async function handleSavePushProvider() {
    setPushSaving(true);
    setPushFeedback(null);
    const activeProvider = pushCfg.activeProvider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';
    const oneSignalAppId = String(pushCfg.oneSignalAppId || '').trim();
    const oneSignalRestApiKey = String(pushCfg.oneSignalRestApiKey || '').trim();
    try {
      const { url } = resolveSupabaseConfig();
      if (url.startsWith('https://')) {
        const res = await callSupabasePushFunction('push-provider-config', 'POST', {
          activeProvider,
          oneSignalAppId,
          ...(oneSignalRestApiKey ? { oneSignalRestApiKey } : {}),
        });
        if (!res?.ok || !res?.saved) {
          throw new Error(res?.error || 'Backend did not confirm push provider update.');
        }
        setEdgePushLoaded(true);
        setPushCfg((prev) => ({
          ...prev,
          activeProvider: res.activeProvider,
          firebaseEnabled: Boolean(res.firebaseEnabled),
          oneSignalEnabled: Boolean(res.oneSignalEnabled),
          oneSignalAppId: res.oneSignalAppId || '',
          hasOneSignalSecret: Boolean(res.hasOneSignalSecret),
          oneSignalSecretSource: res.oneSignalSecretSource || 'NONE',
          hasFirebaseServiceAccount: Boolean(res.hasFirebaseServiceAccount),
          oneSignalRestApiKey: '',
        }));
        setPushFeedback({ isError: false, message: res.message || `Push provider saved (${res.activeProvider})` });
        loadPushProviderFromEdge(true);
      } else {
        const res = await callBackend('/api/admin/push/config', {
          activeProvider,
          oneSignalAppId,
          oneSignalRestApiKey,
        });
        if (!res) throw new Error('Failed to update push provider settings');
        setPushCfg((prev) => ({ ...prev, oneSignalRestApiKey: '' }));
        setPushFeedback({ isError: false, message: `Push provider saved (${activeProvider})` });
      }
    } catch (err) {
      setPushFeedback({ isError: true, message: err.message || 'Failed to save push provider settings' });
    } finally {
      setPushSaving(false);
    }
  }

  async function handleSendTestPush() {
    setPushTesting(true);
    setPushFeedback(null);
    try {
      const { url } = resolveSupabaseConfig();
      if (url.startsWith('https://')) {
        const res = await callSupabasePushFunction('send-test-push', 'POST', {
          targetUid: user?.uid || '',
        });
        if (!res?.ok || res?.status !== 'SENT') {
          throw new Error(res?.error || 'Test push delivery was not confirmed.');
        }
        setPushFeedback({
          isError: false,
          message: res.message || `Test push delivered (${res.provider}: ${res.delivered})`,
        });
        loadPushProviderFromEdge(true);
      } else {
        const r = await callBackend('/api/admin/push/test', {});
        if (!r) throw new Error('Test push failed');
        setPushFeedback({
          isError: false,
          message: `Provider=${r.provider} Delivered=${r.delivered} Failed=${r.failed}`,
        });
      }
    } catch (err) {
      setPushFeedback({ isError: true, message: err.message || 'Test push failed' });
      loadPushProviderFromEdge(true);
    } finally {
      setPushTesting(false);
    }
  }

  async function handleApkFileUpload(e) {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = async () => {
      const base64 = String(reader.result || '').split(',')[1] || '';
      const res = await callBackend('/api/admin/app-update/upload-apk', { fileName: file.name, base64Data: base64 });
      if (res?.downloadUrl) {
        setAppUpdate((u) => ({
          ...u,
          downloadUrl: res.downloadUrl,
          sha256Checksum: res.sha256Checksum || '',
          apkSizeLabel: `${(res.sizeBytes / (1024 * 1024)).toFixed(1)} MB`,
        }));
      }
    };
    reader.readAsDataURL(file);
  }

  async function loadSignedPreview(uid, objectPath, key) {
    if (!objectPath) return;
    const res = await callBackend('/api/storage/signed-url', { bucket: 'identity-verification-docs', objectPath });
    if (res?.signedUrl) {
      setKycPreviews((p) => ({ ...p, [`${uid}_${key}`]: res.signedUrl }));
    }
  }

  if (tab === 'storage') {
    return (
      <div style={{ background: '#fff', padding: 20, borderRadius: 14, maxWidth: 680, display: 'grid', gap: 12 }}>
        <h2 style={{ margin: 0 }}>Settings &rarr; Storage Configuration (Supabase)</h2>
        <div>Status: <strong>{supaCfg.healthStatus || 'UNKNOWN'}</strong></div>
        <input placeholder="Supabase Project URL" value={supaCfg.projectUrl || ''} onChange={(e) => setSupaCfg({ ...supaCfg, projectUrl: e.target.value })} style={{ padding: 10 }} />
        <input placeholder="Supabase Publishable / Anon Key" value={supaCfg.publishableKey || ''} onChange={(e) => setSupaCfg({ ...supaCfg, publishableKey: e.target.value })} style={{ padding: 10 }} />
        <input placeholder="Server Service Role Key (Optional, stored server-side only)" value={serviceRoleInput} onChange={(e) => setServiceRoleInput(e.target.value)} style={{ padding: 10 }} />
        <div style={{ display: 'flex', gap: 10 }}>
          <button onClick={async () => setStorageTestResult(await callBackend('/api/admin/storage/test', { projectUrl: supaCfg.projectUrl, publishableKey: supaCfg.publishableKey }))}>Test Connection</button>
          <button style={{ background: '#0866FF', color: '#fff', border: 0, padding: '8px 16px', borderRadius: 8 }} onClick={() => callBackend('/api/admin/storage/config', { projectUrl: supaCfg.projectUrl, publishableKey: supaCfg.publishableKey, serviceRoleKey: serviceRoleInput })}>Save & Sync Remotely</button>
        </div>
        {storageTestResult && <pre style={{ background: '#f8fafc', padding: 10, fontSize: 12 }}>{JSON.stringify(storageTestResult, null, 2)}</pre>}
      </div>
    );
  }

  if (tab === 'limits') {
    return (
      <div style={{ background: '#fff', padding: 20, borderRadius: 14, maxWidth: 720, display: 'grid', gap: 12 }}>
        <h2 style={{ margin: 0 }}>User Daily Posting Limits & Limit Builder</h2>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          {TIERS.map((t) => (
            <button key={t} onClick={() => setSelectedTier(t)} style={{ padding: '6px 12px', background: selectedTier === t ? '#0866FF' : '#eee', color: selectedTier === t ? '#fff' : '#000', border: 0, borderRadius: 8 }}>{t}</button>
          ))}
        </div>
        <input placeholder="Optional Target User UID override (blank = tier default)" value={limitTargetUid} onChange={(e) => setLimitTargetUid(e.target.value)} style={{ padding: 8 }} />
        <label><input type="checkbox" checked={Boolean(limitForm.limitsEnabled)} onChange={(e) => setLimitForm({ ...limitForm, limitsEnabled: e.target.checked })} /> Enable Limits</label>
        <label><input type="checkbox" checked={Boolean(limitForm.unlimited)} onChange={(e) => setLimitForm({ ...limitForm, unlimited: e.target.checked })} /> Unlimited Posting</label>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 10 }}>
          <label>Posts/day <input type="number" value={limitForm.dailyPosts ?? 10} onChange={(e) => setLimitForm({ ...limitForm, dailyPosts: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          <label>Image Posts/day <input type="number" value={limitForm.dailyImagePosts ?? 8} onChange={(e) => setLimitForm({ ...limitForm, dailyImagePosts: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          <label>Video Posts/day <input type="number" value={limitForm.dailyVideoPosts ?? 4} onChange={(e) => setLimitForm({ ...limitForm, dailyVideoPosts: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          <label>Reels/day <input type="number" value={limitForm.dailyReels ?? 5} onChange={(e) => setLimitForm({ ...limitForm, dailyReels: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          <label>Stories/day <input type="number" value={limitForm.dailyStories ?? 12} onChange={(e) => setLimitForm({ ...limitForm, dailyStories: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          <label>Max Images/Post <input type="number" value={limitForm.maxImagesPerPost ?? 6} onChange={(e) => setLimitForm({ ...limitForm, maxImagesPerPost: Number(e.target.value) })} style={{ width: '100%' }} /></label>
        </div>
        <button style={{ background: '#0866FF', color: '#fff', border: 0, padding: '10px 16px', borderRadius: 8 }} onClick={() => callBackend('/api/admin/limits', { tier: selectedTier, targetUid: limitTargetUid.trim() || null, config: limitForm })}>Save Limits</button>
      </div>
    );
  }

  if (tab === 'experience') {
    const slides = onboarding.slides || [];
    return (
      <div style={{ display: 'grid', gap: 20, maxWidth: 760 }}>
        <div style={{ background: '#fff', padding: 20, borderRadius: 14, display: 'grid', gap: 10 }}>
          <h2 style={{ margin: 0 }}>Remote Splash Screen Settings</h2>
          <label><input type="checkbox" checked={Boolean(splash.enabled)} onChange={(e) => setSplash({ ...splash, enabled: e.target.checked })} /> Splash Enabled</label>
          <input placeholder="App Name" value={splash.appName || ''} onChange={(e) => setSplash({ ...splash, appName: e.target.value })} style={{ padding: 8 }} />
          <input placeholder="Tagline" value={splash.tagline || ''} onChange={(e) => setSplash({ ...splash, tagline: e.target.value })} style={{ padding: 8 }} />
          <input placeholder="Logo URL" value={splash.logoUrl || ''} onChange={(e) => setSplash({ ...splash, logoUrl: e.target.value })} style={{ padding: 8 }} />
          <div style={{ display: 'flex', gap: 8 }}>
            <input placeholder="Bg Color Hex" value={splash.backgroundHex || '#0A192F'} onChange={(e) => setSplash({ ...splash, backgroundHex: e.target.value })} style={{ padding: 8, flex: 1 }} />
            <select value={splash.animationType || 'ZOOM'} onChange={(e) => setSplash({ ...splash, animationType: e.target.value })} style={{ padding: 8 }}>
              <option value="ZOOM">ZOOM</option>
              <option value="FADE">FADE</option>
              <option value="ROTATION">ROTATION</option>
              <option value="LOTTIE_PULSE">LOTTIE_PULSE</option>
            </select>
          </div>
          <button onClick={() => set(ref(db, 'splash_config'), { ...splash, updatedAt: Date.now() })}>Save Splash Settings</button>
        </div>

        <div style={{ background: '#fff', padding: 20, borderRadius: 14, display: 'grid', gap: 10 }}>
          <h2 style={{ margin: 0 }}>Onboarding Slides Editor ({slides.length})</h2>
          <label><input type="checkbox" checked={onboarding.enabled !== false} onChange={(e) => setOnboarding({ ...onboarding, enabled: e.target.checked })} /> Enable Onboarding</label>
          {slides.map((s, idx) => (
            <div key={s.id || idx} style={{ display: 'flex', gap: 8 }}>
              <input value={s.title || ''} onChange={(e) => setOnboarding({ ...onboarding, slides: slides.map((item, i) => i === idx ? { ...item, title: e.target.value } : item) })} style={{ flex: 1, padding: 8 }} />
              <input value={s.description || ''} onChange={(e) => setOnboarding({ ...onboarding, slides: slides.map((item, i) => i === idx ? { ...item, description: e.target.value } : item) })} style={{ flex: 2, padding: 8 }} />
              <button onClick={() => setOnboarding({ ...onboarding, slides: slides.filter((_, i) => i !== idx) })}>Delete</button>
            </div>
          ))}
          <div style={{ display: 'flex', gap: 8 }}>
            <button onClick={() => setOnboarding({ ...onboarding, slides: [...slides, { id: `slide_${Date.now()}`, order: slides.length + 1, title: 'New Slide', description: 'Describe feature...', accentHex: '#0866FF' }] })}>+ Add Slide</button>
            <button onClick={() => set(ref(db, 'onboarding_config'), { ...onboarding, updatedAt: Date.now() })}>Save Onboarding</button>
          </div>
        </div>

        <div style={{ background: '#fff', padding: 20, borderRadius: 14, display: 'grid', gap: 10 }}>
          <h2 style={{ margin: 0 }}>App Management &rarr; Version Control & APK Update</h2>
          <label><input type="checkbox" checked={Boolean(appUpdate.enabled)} onChange={(e) => setAppUpdate({ ...appUpdate, enabled: e.target.checked })} /> Update Prompt Enabled</label>
          <label><input type="checkbox" checked={Boolean(appUpdate.forceUpdate)} onChange={(e) => setAppUpdate({ ...appUpdate, forceUpdate: e.target.checked })} /> Force Update</label>
          <div style={{ display: 'flex', gap: 8 }}>
            <input type="number" placeholder="Version Code" value={appUpdate.latestVersionCode || 1} onChange={(e) => setAppUpdate({ ...appUpdate, latestVersionCode: Number(e.target.value) })} style={{ padding: 8 }} />
            <input placeholder="Version Name" value={appUpdate.latestVersionName || ''} onChange={(e) => setAppUpdate({ ...appUpdate, latestVersionName: e.target.value })} style={{ padding: 8 }} />
          </div>
          <label>Upload Signed APK: <input type="file" accept=".apk" onChange={handleApkFileUpload} /></label>
          <input placeholder="HTTPS Download URL" value={appUpdate.downloadUrl || ''} onChange={(e) => setAppUpdate({ ...appUpdate, downloadUrl: e.target.value })} style={{ padding: 8 }} />
          <input placeholder="SHA-256 Checksum" value={appUpdate.sha256Checksum || ''} onChange={(e) => setAppUpdate({ ...appUpdate, sha256Checksum: e.target.value })} style={{ padding: 8 }} />
          <textarea placeholder="What's new / changelog..." value={appUpdate.changelog || ''} onChange={(e) => setAppUpdate({ ...appUpdate, changelog: e.target.value })} rows={3} style={{ padding: 8 }} />
          <label><input type="checkbox" checked={notifyUpdatePush} onChange={(e) => setNotifyUpdatePush(e.target.checked)} /> Send FCM Update Alert</label>
          <button style={{ background: '#0866FF', color: '#fff', border: 0, padding: '10px 16px', borderRadius: 8 }} onClick={() => callBackend('/api/admin/app-update/publish', { ...appUpdate, notifyUsers: notifyUpdatePush })}>Publish Version</button>
        </div>
      </div>
    );
  }

  if (tab === 'kyc') {
    return (
      <div style={{ display: 'grid', gap: 14 }}>
        <h2>Verification Management (5-Step KYC & 4 Badges)</h2>
        <input placeholder="Decision reason / feedback for applicant..." value={kycReason} onChange={(e) => setKycReason(e.target.value)} style={{ padding: 8, maxWidth: 480 }} />
        {kycApps.map((a) => (
          <div key={a.uid} style={{ background: '#fff', padding: 16, borderRadius: 12, display: 'grid', gap: 8 }}>
            <div><strong>{a.legalFullName || a.fullName || a.uid}</strong> ({a.status}) &mdash; Requested: <strong>{a.requestedBadgeType || 'BLUE'}</strong></div>
            <div style={{ fontSize: 13, color: '#65676B' }}>{a.country} | DOB: {a.dateOfBirth} | Doc: {a.documentType}</div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              {a.documentFrontPath && <button onClick={() => loadSignedPreview(a.uid, a.documentFrontPath, 'doc')}>View Private ID Doc</button>}
              {a.selfiePath && <button onClick={() => loadSignedPreview(a.uid, a.selfiePath, 'selfie')}>View Live Selfie</button>}
            </div>
            {(kycPreviews[`${a.uid}_doc`] || kycPreviews[`${a.uid}_selfie`]) && (
              <div style={{ display: 'flex', gap: 12 }}>
                {kycPreviews[`${a.uid}_doc`] && <img src={kycPreviews[`${a.uid}_doc`]} alt="ID" style={{ height: 120, borderRadius: 8 }} />}
                {kycPreviews[`${a.uid}_selfie`] && <img src={kycPreviews[`${a.uid}_selfie`]} alt="Selfie" style={{ height: 120, borderRadius: 8 }} />}
              </div>
            )}
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              {BADGES.map((b) => (
                <button key={b} onClick={() => callBackend('/api/verification/review', { uid: a.uid, action: 'APPROVE', badgeType: b, reason: kycReason })}>Approve {b}</button>
              ))}
              <button onClick={() => callBackend('/api/verification/review', { uid: a.uid, action: 'REQUEST_ADDITIONAL_INFO', reason: kycReason })}>Request Info</button>
              <button onClick={() => callBackend('/api/verification/review', { uid: a.uid, action: 'REJECT', reason: kycReason })}>Reject</button>
              <button onClick={() => callBackend('/api/verification/review', { uid: a.uid, action: 'REVOKE', reason: kycReason })}>Revoke</button>
            </div>
          </div>
        ))}
      </div>
    );
  }

  if (tab === 'notices') {
    return (
      <div style={{ display: 'grid', gap: 18, maxWidth: 760 }}>
        <div style={{ background: '#fff', padding: 18, borderRadius: 12, display: 'grid', gap: 8 }}>
          <h2 style={{ margin: 0 }}>Admin Notices & FCM Announcements</h2>
          <input placeholder="Notice Title" value={noticeDraft.title} onChange={(e) => setNoticeDraft({ ...noticeDraft, title: e.target.value })} style={{ padding: 8 }} />
          <textarea placeholder="Message" value={noticeDraft.message} onChange={(e) => setNoticeDraft({ ...noticeDraft, message: e.target.value })} rows={2} style={{ padding: 8 }} />
          <label><input type="checkbox" checked={noticeDraft.pinned} onChange={(e) => setNoticeDraft({ ...noticeDraft, pinned: e.target.checked })} /> Pin to Top of Feed</label>
          <div style={{ display: 'flex', gap: 8 }}>
            <button onClick={() => {
              const nRef = push(ref(db, 'admin_notices'));
              set(nRef, { noticeId: nRef.key, ...noticeDraft, enabled: true, priority: 10, createdAt: Date.now() });
              setNoticeDraft({ title: '', message: '', category: 'ANNOUNCEMENT', linkUrl: '', pinned: false });
            }}>Publish Notice</button>
            <button onClick={() => callBackend('/api/admin/notifications/broadcast', { title: noticeDraft.title, body: noticeDraft.message, type: 'ADMIN_ANNOUNCEMENT' })}>Broadcast FCM Push</button>
          </div>
          {notices.map((n) => (
            <div key={n.id} style={{ display: 'flex', justifyContent: 'space-between', padding: 6, background: '#f8fafc' }}>
              <span>{n.title} (impressions: {n.impressions || 0})</span>
              <button onClick={() => remove(ref(db, `admin_notices/${n.id}`))}>Delete</button>
            </div>
          ))}
        </div>

        <div style={{ background: '#fff', padding: 18, borderRadius: 12, display: 'grid', gap: 8 }}>
          <h2 style={{ margin: 0 }}>Sponsored Feed Posts</h2>
          <input placeholder="Sponsor Brand Name" value={spDraft.sponsorName} onChange={(e) => setSpDraft({ ...spDraft, sponsorName: e.target.value })} style={{ padding: 8 }} />
          <input placeholder="Headline" value={spDraft.title} onChange={(e) => setSpDraft({ ...spDraft, title: e.target.value })} style={{ padding: 8 }} />
          <textarea placeholder="Body copy" value={spDraft.body} onChange={(e) => setSpDraft({ ...spDraft, body: e.target.value })} rows={2} style={{ padding: 8 }} />
          <input placeholder="Media URL" value={spDraft.mediaUrl} onChange={(e) => setSpDraft({ ...spDraft, mediaUrl: e.target.value })} style={{ padding: 8 }} />
          <input placeholder="CTA Link" value={spDraft.destinationUrl} onChange={(e) => setSpDraft({ ...spDraft, destinationUrl: e.target.value })} style={{ padding: 8 }} />
          <button onClick={() => {
            const sRef = push(ref(db, 'sponsored_posts'));
            set(sRef, { sponsoredId: sRef.key, ...spDraft, active: true, category: 'BUSINESS', priority: 5, createdAt: Date.now() });
            setSpDraft({ sponsorName: '', title: '', body: '', mediaUrl: '', destinationUrl: '', ctaLabel: 'Learn More' });
          }}>Publish Sponsored Post</button>
          {sponsoredList.map((sp) => (
            <div key={sp.id} style={{ display: 'flex', justifyContent: 'space-between', padding: 6, background: '#f8fafc' }}>
              <span>{sp.sponsorName}: {sp.title} (impressions: {sp.impressions || 0})</span>
              <button onClick={() => remove(ref(db, `sponsored_posts/${sp.id}`))}>Delete</button>
            </div>
          ))}
        </div>
      </div>
    );
  }

  if (tab === 'pushhealth') {
    const mergedPushLogs = [...edgePushLogs, ...pushLogs]
      .filter((item, idx, arr) => {
        const key = item.id || `${item.provider}_${item.createdAt}_${item.status}`;
        return arr.findIndex((x) => (x.id || `${x.provider}_${x.createdAt}_${x.status}`) === key) === idx;
      })
      .sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0))
      .slice(0, 20);

    return (
      <div style={{ display: 'grid', gap: 18, maxWidth: 820 }}>
        <div style={{ background: '#fff', padding: 18, borderRadius: 12, display: 'grid', gap: 10 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <h2 style={{ margin: 0 }}>Push Notification Provider (Single Active Provider)</h2>
            <button onClick={() => loadPushProviderFromEdge(false)} disabled={pushLoading || pushSaving || pushTesting}>
              {pushLoading ? 'Loading...' : 'Refresh'}
            </button>
          </div>
          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', fontSize: 12 }}>
            <span style={{ background: '#E7F3FF', color: '#0866FF', padding: '4px 10px', borderRadius: 999, fontWeight: 600 }}>
              Active: {pushCfg.activeProvider === 'ONESIGNAL' ? 'OneSignal (FCM Off)' : 'Firebase FCM (OneSignal Off)'}
            </span>
            <span style={{
              background: pushLoading || !edgePushLoaded ? '#F3F4F6' : (pushCfg.hasOneSignalSecret ? '#ECFDF5' : '#FEF2F2'),
              color: pushLoading || !edgePushLoaded ? '#374151' : (pushCfg.hasOneSignalSecret ? '#065F46' : '#991B1B'),
              padding: '4px 10px',
              borderRadius: 999,
              fontWeight: 600,
            }}>
              OneSignal REST Secret: {pushLoading ? 'Checking...' : !edgePushLoaded ? 'Edge Offline' : pushCfg.hasOneSignalSecret ? `Configured (${pushCfg.oneSignalSecretSource === 'SUPABASE_SECRET' ? 'Secret' : 'Vault'})` : 'Not Set'}
            </span>
          </div>
          <div style={{ display: 'flex', gap: 10 }}>
            {['FIREBASE', 'ONESIGNAL'].map((prov) => (
              <button
                key={prov}
                disabled={pushSaving || pushTesting}
                onClick={() => setPushCfg({ ...pushCfg, activeProvider: prov })}
                style={{
                  padding: '8px 16px', borderRadius: 8, border: 0, cursor: 'pointer',
                  background: pushCfg.activeProvider === prov ? '#0866FF' : '#eee',
                  color: pushCfg.activeProvider === prov ? '#fff' : '#000',
                }}
              >
                {prov === 'FIREBASE' ? 'Firebase FCM (Primary)' : 'OneSignal (Fallback)'}
              </button>
            ))}
          </div>
          <input placeholder="OneSignal App ID" value={pushCfg.oneSignalAppId || ''} onChange={(e) => setPushCfg({ ...pushCfg, oneSignalAppId: e.target.value })} style={{ padding: 8 }} />
          <input type="password" placeholder={pushCfg.hasOneSignalSecret ? 'Rotate OneSignal REST API Key (optional, stored in Supabase Secrets)' : 'OneSignal REST API Key (stored in Supabase Secrets)'} value={pushCfg.oneSignalRestApiKey || ''} onChange={(e) => setPushCfg({ ...pushCfg, oneSignalRestApiKey: e.target.value })} style={{ padding: 8 }} />
          {pushFeedback && (
            <div style={{
              padding: 10,
              borderRadius: 8,
              fontSize: 13,
              background: pushFeedback.isError ? '#FEF2F2' : '#ECFDF5',
              color: pushFeedback.isError ? '#991B1B' : '#065F46',
              border: `1px solid ${pushFeedback.isError ? '#FECACA' : '#A7F3D0'}`,
            }}>
              {pushFeedback.message}
            </div>
          )}
          <div style={{ display: 'flex', gap: 10 }}>
            <button disabled={pushSaving || pushTesting} style={{ background: '#0866FF', color: '#fff', border: 0, padding: '8px 16px', borderRadius: 8, cursor: 'pointer' }} onClick={handleSavePushProvider}>
              {pushSaving ? 'Saving...' : 'Save Push Provider'}
            </button>
            <button disabled={pushSaving || pushTesting} onClick={handleSendTestPush} style={{ cursor: 'pointer' }}>
              {pushTesting ? 'Sending...' : 'Send Test Push'}
            </button>
          </div>
          <div style={{ fontSize: 13, color: '#65676B' }}>Recent Push Delivery Logs ({mergedPushLogs.length})</div>
          {mergedPushLogs.map((l) => (
            <div key={l.id || `${l.provider}_${l.createdAt}`} style={{ background: l.status === 'ERROR' ? '#FEF2F2' : '#f8fafc', padding: 8, borderRadius: 8, fontSize: 12 }}>
              <strong>{l.provider}</strong> • {l.type} • {l.status}
              {(l.deliveredCount || l.failedCount) ? ` (Delivered: ${l.deliveredCount || 0}, Failed: ${l.failedCount || 0})` : ''}
              {l.error ? ` — ${l.error}` : ''}
            </div>
          ))}
        </div>

        <div style={{ background: '#fff', padding: 18, borderRadius: 12, display: 'grid', gap: 10 }}>
          <h2 style={{ margin: 0 }}>Validated Reel View Rules</h2>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 10 }}>
            <label>Min Watch (ms) <input type="number" value={reelRules.minWatchMs ?? 3000} onChange={(e) => setReelRules({ ...reelRules, minWatchMs: Number(e.target.value) })} style={{ width: '100%' }} /></label>
            <label>Cooldown (hours) <input type="number" value={reelRules.cooldownHours ?? 12} onChange={(e) => setReelRules({ ...reelRules, cooldownHours: Number(e.target.value) })} style={{ width: '100%' }} /></label>
            <label>Rate limit / min <input type="number" value={reelRules.rateLimitPerMinute ?? 20} onChange={(e) => setReelRules({ ...reelRules, rateLimitPerMinute: Number(e.target.value) })} style={{ width: '100%' }} /></label>
          </div>
          <button style={{ background: '#0866FF', color: '#fff', border: 0, padding: '8px 16px', borderRadius: 8, width: 'fit-content' }} onClick={() => callBackend('/api/admin/reels/view-settings', reelRules)}>Save Reel Rules</button>
        </div>

        <div style={{ background: '#fff', padding: 18, borderRadius: 12, display: 'grid', gap: 8 }}>
          <h2 style={{ margin: 0 }}>Sanitized Crash Reports ({crashLogs.length}) & Telemetry ({perfLogs.length})</h2>
          {crashLogs.slice(0, 8).map((c) => (
            <div key={c.id} style={{ background: '#fef2f2', padding: 8, borderRadius: 8, fontSize: 12 }}>
              <strong>{c.exceptionType}</strong> ({c.screen}) — {c.message}
            </div>
          ))}
          {perfLogs.slice(0, 8).map((m) => (
            <div key={m.id} style={{ background: '#f8fafc', padding: 8, borderRadius: 8, fontSize: 12 }}>
              <strong>{m.category}</strong> • {m.name} • {m.durationMs}ms ({m.success ? 'OK' : 'FAIL'}) {m.detail}
            </div>
          ))}
        </div>
      </div>
    );
  }

  return null;
}
