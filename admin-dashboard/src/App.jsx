import React, { useEffect, useState } from 'react';
import { onAuthStateChanged, signInWithPopup, signOut } from 'firebase/auth';
import { ref, onValue, update, remove, push, set } from 'firebase/database';
import {
  Users, ShieldAlert, DollarSign, Megaphone, Settings,
  LogOut, CheckCircle2, XCircle, Ban, BadgeCheck, Radio,
  Sliders, Activity, Building2, Trash2, Database, Sparkles, ShieldCheck
} from 'lucide-react';
import { auth, db, googleProvider, isConfigured, BACKEND_URL } from './firebase';
import PlatformPanels from './PlatformPanels';

const TABS = [
  { id: 'overview', label: 'Overview', icon: Radio },
  { id: 'users', label: 'Users', icon: Users },
  { id: 'kyc', label: 'KYC & 4 Badges', icon: ShieldCheck },
  { id: 'limits', label: 'Daily Limits', icon: Sliders },
  { id: 'storage', label: 'Storage Config', icon: Database },
  { id: 'experience', label: 'Splash, Onboarding & APK', icon: Sparkles },
  { id: 'notices', label: 'Notices & Sponsored', icon: Megaphone },
  { id: 'communities', label: 'Pages, Biz & Groups', icon: Building2 },
  { id: 'content', label: 'Content & Reports', icon: ShieldAlert },
  { id: 'rules', label: 'Monetization Rules', icon: Sliders },
  { id: 'monetization', label: 'Payouts', icon: DollarSign },
  { id: 'ads', label: 'Advertising', icon: Megaphone },
  { id: 'metrics', label: 'Monitoring & Audit', icon: Activity },
  { id: 'pushhealth', label: 'Push, Reels & Health', icon: Radio },
  { id: 'system', label: 'System Settings', icon: Settings },
];

export default function App() {
  const [user, setUser] = useState(null);
  const [tab, setTab] = useState('overview');
  const [overview, setOverview] = useState(null);
  const [serverMetrics, setServerMetrics] = useState(null);
  const [authError, setAuthError] = useState('');
  const [usersList, setUsersList] = useState([]);
  const [postsList, setPostsList] = useState([]);
  const [reportsList, setReportsList] = useState([]);
  const [withdrawals, setWithdrawals] = useState([]);
  const [campaigns, setCampaigns] = useState([]);
  const [pagesList, setPagesList] = useState([]);
  const [businessesList, setBusinessesList] = useState([]);
  const [groupsList, setGroupsList] = useState([]);
  const [eventsList, setEventsList] = useState([]);
  const [programs, setPrograms] = useState([]);
  const [rulesByProg, setRulesByProg] = useState({});
  const [globalMonetization, setGlobalMonetization] = useState(true);
  const [auditLogs, setAuditLogs] = useState([]);
  const [maintenanceMode, setMaintenanceMode] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  const [searchTerm, setSearchTerm] = useState('');

  const [newProgName, setNewProgName] = useState('');
  const [newProgOp, setNewProgOp] = useState('AND');
  const [newProgShare, setNewProgShare] = useState('55');
  const [ruleProgId, setRuleProgId] = useState('');
  const [ruleTitle, setRuleTitle] = useState('');
  const [ruleMetric, setRuleMetric] = useState('followersCount');
  const [ruleMin, setRuleMin] = useState('1000');

  useEffect(() => {
    if (!auth) return;
    return onAuthStateChanged(auth, async (u) => {
      setUser(u);
      setAuthError('');
      if (u) {
        try {
          const token = await u.getIdToken();
          const res = await fetch(`${BACKEND_URL}/api/admin/overview`, {
            headers: { Authorization: `Bearer ${token}` },
          });
          if (!res.ok) {
            setAuthError('Access denied: Your account does not have Administrator privileges.');
            return;
          }
          setOverview(await res.json());
        } catch {
          setAuthError('Unable to reach Backend API to verify admin authorization.');
        }
      }
    });
  }, []);

  useEffect(() => {
    if (!db || !user || authError) return;
    const unsubs = [
      onValue(ref(db, 'users'), (snap) => setUsersList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'posts'), (snap) => setPostsList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'reports'), (snap) => setReportsList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'pages'), (snap) => setPagesList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'businesses'), (snap) => setBusinessesList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'groups'), (snap) => setGroupsList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'events'), (snap) => setEventsList(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'monetization_programs'), (snap) => setPrograms(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'monetization_rules'), (snap) => setRulesByProg(snap.val() || {})),
      onValue(ref(db, 'admin_settings/monetization/globalEnabled'), (snap) => {
        setGlobalMonetization(snap.val() !== false);
      }),
      onValue(ref(db, 'admin_audit_logs'), (snap) => {
        const list = Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v }));
        list.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
        setAuditLogs(list.slice(0, 50));
      }),
      onValue(ref(db, 'withdrawals'), (snap) => {
        const flat = [];
        Object.entries(snap.val() || {}).forEach(([uid, items]) => {
          Object.entries(items || {}).forEach(([wid, w]) => flat.push({ uid, wid, ...w }));
        });
        setWithdrawals(flat);
      }),
      onValue(ref(db, 'ad_campaigns'), (snap) => setCampaigns(Object.entries(snap.val() || {}).map(([id, v]) => ({ id, ...v })))),
      onValue(ref(db, 'admin_settings/system'), (snap) => {
        const val = snap.val() || {};
        setMaintenanceMode(Boolean(val.maintenanceMode));
        setAnnouncement(val.announcement || '');
      }),
    ];
    return () => unsubs.forEach((u) => u());
  }, [user, authError]);

  async function callBackend(path, body = {}, method = 'POST') {
    const token = await user.getIdToken();
    const res = await fetch(`${BACKEND_URL}${path}`, {
      method,
      headers: {
        Authorization: `Bearer ${token}`,
        ...(method !== 'GET' ? { 'Content-Type': 'application/json' } : {}),
      },
      ...(method !== 'GET' ? { body: JSON.stringify(body) } : {}),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      alert(data.error || 'Operation failed');
      return null;
    }
    return data;
  }

  async function refreshMetrics() {
    const data = await callBackend('/api/admin/metrics', {}, 'GET');
    if (data) setServerMetrics(data);
  }

  if (!isConfigured) {
    return (
      <div style={{ maxWidth: 560, margin: '80px auto', background: '#fff', padding: 32, borderRadius: 16 }}>
        <h1 style={{ color: '#0866FF', marginTop: 0 }}>Meet Social Media Admin</h1>
        <p>Configure <code>admin-dashboard/.env</code> from <code>.env.example</code> with your Firebase Web config and Backend API URL to sign in.</p>
      </div>
    );
  }

  if (!user) {
    return (
      <div style={{ maxWidth: 440, margin: '100px auto', background: '#fff', padding: 32, borderRadius: 16, textAlign: 'center' }}>
        <h1 style={{ color: '#0866FF', marginBottom: 8 }}>Meet Social Admin</h1>
        <p style={{ color: '#65676B', marginBottom: 24 }}>Authorized Administrators Only</p>
        <button
          onClick={() => signInWithPopup(auth, googleProvider)}
          style={{ background: '#0866FF', color: '#fff', border: 0, padding: '12px 24px', borderRadius: 10, fontWeight: 600, cursor: 'pointer' }}
        >
          Sign in with Google
        </button>
      </div>
    );
  }

  if (authError) {
    return (
      <div style={{ maxWidth: 480, margin: '80px auto', background: '#fff', padding: 32, borderRadius: 16 }}>
        <h2 style={{ color: '#EF4444' }}>Authorization Required</h2>
        <p>{authError}</p>
        <button onClick={() => signOut(auth)} style={{ padding: '10px 18px', borderRadius: 8, cursor: 'pointer' }}>Sign Out</button>
      </div>
    );
  }

  const filteredUsers = usersList.filter((u) =>
    `${u.fullName || ''} ${u.username || ''}`.toLowerCase().includes(searchTerm.toLowerCase())
  );

  return (
    <div style={{ display: 'flex', minHeight: '100vh' }}>
      <aside style={{ width: 255, background: '#fff', borderRight: '1px solid #e4e6eb', padding: 20, display: 'flex', flexDirection: 'column', gap: 6 }}>
        <div style={{ fontSize: 22, fontWeight: 800, color: '#0866FF', marginBottom: 14 }}>meet admin</div>
        {TABS.map((t) => {
          const Icon = t.icon;
          const active = tab === t.id;
          return (
            <button
              key={t.id}
              onClick={() => { setTab(t.id); if (t.id === 'metrics') refreshMetrics(); }}
              style={{
                display: 'flex', alignItems: 'center', gap: 10, padding: '10px 12px',
                borderRadius: 10, border: 0, cursor: 'pointer', textAlign: 'left',
                background: active ? '#E7F3FF' : 'transparent',
                color: active ? '#0866FF' : '#1c1e21', fontWeight: active ? 700 : 500,
              }}
            >
              <Icon size={18} />
              <span>{t.label}</span>
            </button>
          );
        })}
        <div style={{ marginTop: 'auto' }}>
          <button
            onClick={() => signOut(auth)}
            style={{ display: 'flex', alignItems: 'center', gap: 8, width: '100%', padding: 10, borderRadius: 10, border: '1px solid #e4e6eb', background: '#fff', cursor: 'pointer' }}
          >
            <LogOut size={16} /> Sign Out
          </button>
        </div>
      </aside>

      <main style={{ flex: 1, padding: 28 }}>
        <PlatformPanels tab={tab} db={db} user={user} callBackend={callBackend} />
        {tab === 'overview' && (
          <div>
            <h2>Platform Overview</h2>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 16 }}>
              {Object.entries(overview || {}).map(([k, v]) => (
                <div key={k} style={{ background: '#fff', padding: 20, borderRadius: 14 }}>
                  <div style={{ fontSize: 12, color: '#65676B', textTransform: 'uppercase' }}>{k}</div>
                  <div style={{ fontSize: 28, fontWeight: 800, color: '#0866FF', marginTop: 6 }}>{String(v)}</div>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'users' && (
          <div>
            <h2>User Management ({filteredUsers.length})</h2>
            <input
              placeholder="Search users by name or @username..."
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              style={{ padding: 10, width: 320, borderRadius: 8, border: '1px solid #ccc', marginBottom: 16 }}
            />
            <div style={{ display: 'grid', gap: 10 }}>
              {filteredUsers.map((u) => (
                <div key={u.id} style={{ background: '#fff', padding: 14, borderRadius: 12, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <div>
                    <strong>{u.fullName}</strong> <span style={{ color: '#65676B' }}>@{u.username}</span>
                    <div style={{ fontSize: 12, color: '#65676B' }}>Status: {u.status || 'ACTIVE'} | Verified: {String(Boolean(u.verified))}</div>
                  </div>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button onClick={() => callBackend(`/api/admin/users/${u.id}/status`, { verified: !u.verified })}><BadgeCheck size={16} /> Verify</button>
                    <button onClick={() => callBackend(`/api/admin/users/${u.id}/status`, { status: u.status === 'SUSPENDED' ? 'ACTIVE' : 'SUSPENDED' })}><Ban size={16} /> Toggle Suspend</button>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'communities' && (
          <div style={{ display: 'grid', gap: 20 }}>
            <h2>Pages ({pagesList.length}), Businesses ({businessesList.length}), Groups ({groupsList.length}) & Events ({eventsList.length})</h2>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
              <h3>Pages</h3>
              {pagesList.map((p) => (
                <div key={p.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '8px 0', borderBottom: '1px solid #f0f2f5' }}>
                  <span><strong>{p.name}</strong> ({p.category}) — Verified: {String(Boolean(p.verified))}</span>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button onClick={() => update(ref(db, `pages/${p.id}`), { verified: !p.verified })}>Toggle Verify</button>
                    <button onClick={() => remove(ref(db, `pages/${p.id}`))}>Remove</button>
                  </div>
                </div>
              ))}
            </div>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
              <h3>Businesses</h3>
              {businessesList.map((b) => (
                <div key={b.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '8px 0', borderBottom: '1px solid #f0f2f5' }}>
                  <span><strong>{b.name}</strong> ({b.category}) — Verified: {String(Boolean(b.verified))}</span>
                  <button onClick={() => update(ref(db, `businesses/${b.id}`), { verified: !b.verified })}>Toggle Verify</button>
                </div>
              ))}
            </div>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
              <h3>Groups & Events</h3>
              {groupsList.map((g) => (
                <div key={g.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '8px 0', borderBottom: '1px solid #f0f2f5' }}>
                  <span>Group: <strong>{g.name}</strong> ({g.privacy})</span>
                  <button onClick={() => remove(ref(db, `groups/${g.id}`))}>Remove</button>
                </div>
              ))}
              {eventsList.map((ev) => (
                <div key={ev.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '8px 0', borderBottom: '1px solid #f0f2f5' }}>
                  <span>Event: <strong>{ev.title}</strong> ({ev.eventDate})</span>
                  <button onClick={() => remove(ref(db, `events/${ev.id}`))}>Remove</button>
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'rules' && (
          <div style={{ display: 'grid', gap: 18 }}>
            <h2>Monetization Rules & Eligibility Builder</h2>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
              <label style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                <input
                  type="checkbox"
                  checked={globalMonetization}
                  onChange={(e) => set(ref(db, 'admin_settings/monetization/globalEnabled'), e.target.checked)}
                />
                <strong>Global Monetization Enabled</strong>
              </label>
            </div>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12, display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <input placeholder="New program name..." value={newProgName} onChange={(e) => setNewProgName(e.target.value)} style={{ padding: 8 }} />
              <select value={newProgOp} onChange={(e) => setNewProgOp(e.target.value)} style={{ padding: 8 }}>
                <option value="AND">AND (All Rules)</option>
                <option value="OR">OR (Any Rule)</option>
              </select>
              <input placeholder="Share %" value={newProgShare} onChange={(e) => setNewProgShare(e.target.value)} style={{ padding: 8, width: 90 }} />
              <button
                onClick={() => {
                  if (!newProgName.trim()) return;
                  const newRef = push(ref(db, 'monetization_programs'));
                  set(newRef, {
                    programId: newRef.key,
                    name: newProgName.trim(),
                    methodType: 'REELS_ADS',
                    enabled: true,
                    operator: newProgOp,
                    creatorSharePercent: Number(newProgShare) || 55,
                    minWithdrawalInr: 500,
                    updatedAt: Date.now(),
                  });
                  setNewProgName('');
                }}
                style={{ background: '#0866FF', color: '#fff', border: 0, padding: '8px 16px', borderRadius: 8, cursor: 'pointer' }}
              >
                Add Program
              </button>
            </div>
            {programs.map((p) => {
              const progRules = Object.values(rulesByProg[p.id] || {});
              return (
                <div key={p.id} style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <strong>{p.name} ({p.operator || 'AND'} • {p.creatorSharePercent || 55}%)</strong>
                    <button onClick={() => setRuleProgId(p.id)}>+ Add Rule</button>
                  </div>
                  <div style={{ marginTop: 10, display: 'grid', gap: 6 }}>
                    {progRules.map((r) => (
                      <div key={r.ruleId} style={{ display: 'flex', justifyContent: 'space-between', background: '#f8fafc', padding: 8, borderRadius: 8 }}>
                        <span>{r.title}: {r.metricKey} {r.comparator || '>='} {r.minValue ?? r.threshold}</span>
                        <button onClick={() => remove(ref(db, `monetization_rules/${p.id}/${r.ruleId}`))}><Trash2 size={14} /></button>
                      </div>
                    ))}
                  </div>
                </div>
              );
            })}
            {ruleProgId && (
              <div style={{ background: '#fff', padding: 16, borderRadius: 12, display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <input placeholder="Rule title" value={ruleTitle} onChange={(e) => setRuleTitle(e.target.value)} style={{ padding: 8 }} />
                <select value={ruleMetric} onChange={(e) => setRuleMetric(e.target.value)} style={{ padding: 8 }}>
                  <option value="followersCount">followersCount</option>
                  <option value="totalViews">totalViews</option>
                  <option value="totalWatchMinutes">totalWatchMinutes</option>
                  <option value="accountAgeDays">accountAgeDays</option>
                  <option value="postsCount">postsCount</option>
                </select>
                <input placeholder="Min value" value={ruleMin} onChange={(e) => setRuleMin(e.target.value)} style={{ padding: 8, width: 100 }} />
                <button
                  onClick={() => {
                    const rRef = push(ref(db, `monetization_rules/${ruleProgId}`));
                    set(rRef, {
                      ruleId: rRef.key,
                      programId: ruleProgId,
                      title: ruleTitle || ruleMetric,
                      metricKey: ruleMetric,
                      comparator: '>=',
                      minValue: Number(ruleMin) || 0,
                      enabled: true,
                      updatedAt: Date.now(),
                    });
                    setRuleTitle('');
                    setRuleProgId('');
                  }}
                >
                  Save Rule
                </button>
              </div>
            )}
          </div>
        )}

        {tab === 'content' && (
          <div>
            <h2>Content & Reports ({reportsList.length} reports)</h2>
            {reportsList.map((r) => (
              <div key={r.id} style={{ background: '#fff', padding: 14, borderRadius: 12, marginBottom: 10, display: 'flex', justifyContent: 'space-between' }}>
                <div><strong>{r.targetType}</strong>: {r.targetId} — {r.reason}</div>
                <button onClick={() => remove(ref(db, `reports/${r.id}`))}>Dismiss</button>
              </div>
            ))}
            <h3>Recent Posts ({postsList.length})</h3>
            {postsList.slice(0, 20).map((p) => (
              <div key={p.id} style={{ background: '#fff', padding: 14, borderRadius: 12, marginBottom: 10, display: 'flex', justifyContent: 'space-between' }}>
                <div><strong>{p.authorName}</strong>: {(p.text || '').slice(0, 120)}</div>
                <button onClick={() => remove(ref(db, `posts/${p.id}`))}>Remove Post</button>
              </div>
            ))}
          </div>
        )}

        {tab === 'monetization' && (
          <div>
            <h2>Withdrawal Requests ({withdrawals.length})</h2>
            {withdrawals.map((w) => (
              <div key={w.wid} style={{ background: '#fff', padding: 14, borderRadius: 12, marginBottom: 10, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <div><strong>INR {w.amountInr}</strong> via {w.method} ({w.maskedDestination}) — <span>{w.status}</span></div>
                {w.status === 'PENDING_ADMIN_APPROVAL' && (
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button onClick={() => callBackend(`/api/monetization/withdrawals/${w.uid}/${w.wid}/review`, { action: 'APPROVE', receiptRef: `TXN_${Date.now()}` })}><CheckCircle2 size={16} /> Approve</button>
                    <button onClick={() => callBackend(`/api/monetization/withdrawals/${w.uid}/${w.wid}/review`, { action: 'REJECT', rejectionReason: 'Compliance review' })}><XCircle size={16} /> Reject</button>
                  </div>
                )}
              </div>
            ))}
          </div>
        )}

        {tab === 'ads' && (
          <div>
            <h2>Advertising Campaigns ({campaigns.length})</h2>
            {campaigns.map((c) => (
              <div key={c.id} style={{ background: '#fff', padding: 14, borderRadius: 12, marginBottom: 10, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <div><strong>{c.title}</strong> — Budget INR {c.totalBudgetInr} ({c.status})</div>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button onClick={() => callBackend(`/api/ads/campaigns/${c.id}/review`, { approved: true })}>Approve</button>
                  <button onClick={() => callBackend(`/api/ads/campaigns/${c.id}/review`, { approved: false, reason: 'Policy violation' })}>Reject</button>
                </div>
              </div>
            ))}
          </div>
        )}

        {tab === 'metrics' && (
          <div style={{ display: 'grid', gap: 16 }}>
            <div style={{ display: 'flex', gap: 10, alignItems: 'center' }}>
              <h2 style={{ margin: 0 }}>Server, Cache & Load Monitoring</h2>
              <button onClick={refreshMetrics}>Refresh</button>
              <button onClick={() => callBackend('/api/admin/metrics/cache-clear', {})}>Clear Feed Cache</button>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 12 }}>
              {Object.entries(serverMetrics || {}).map(([k, v]) => (
                <div key={k} style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
                  <div style={{ fontSize: 12, color: '#65676B' }}>{k}</div>
                  <div style={{ fontSize: 22, fontWeight: 700, color: '#0866FF' }}>{String(v)}</div>
                </div>
              ))}
            </div>
            <div style={{ background: '#fff', padding: 16, borderRadius: 12 }}>
              <h3>Recent Admin Audit Logs ({auditLogs.length})</h3>
              {auditLogs.map((l) => (
                <div key={l.id} style={{ padding: '6px 0', borderBottom: '1px solid #f0f2f5', fontSize: 13 }}>
                  <strong>{l.action}</strong> — {l.targetPath || l.target} ({l.details})
                </div>
              ))}
            </div>
          </div>
        )}

        {tab === 'system' && (
          <div style={{ background: '#fff', padding: 20, borderRadius: 14, maxWidth: 540 }}>
            <h2>System Settings</h2>
            <label style={{ display: 'flex', alignItems: 'center', gap: 10, marginBottom: 16 }}>
              <input type="checkbox" checked={maintenanceMode} onChange={(e) => setMaintenanceMode(e.target.checked)} />
              Maintenance Mode
            </label>
            <textarea
              rows={3}
              value={announcement}
              onChange={(e) => setAnnouncement(e.target.value)}
              placeholder="Platform-wide announcement..."
              style={{ width: '100%', padding: 10, borderRadius: 8, marginBottom: 12 }}
            />
            <button
              onClick={() => update(ref(db, 'admin_settings/system'), { maintenanceMode, announcement, updatedAt: Date.now() })}
              style={{ background: '#0866FF', color: '#fff', border: 0, padding: '10px 20px', borderRadius: 8, cursor: 'pointer' }}
            >
              Save System Settings
            </button>
          </div>
        )}
      </main>
    </div>
  );
}
