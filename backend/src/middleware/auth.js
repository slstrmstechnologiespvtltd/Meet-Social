import { getFirebaseAdmin, getRtdb } from '../services/firebaseAdmin.js';

export async function requireAuth(req, res, next) {
  try {
    const header = req.headers.authorization || '';
    if (!header.startsWith('Bearer ')) {
      return res.status(401).json({ error: 'Missing Bearer token' });
    }
    const idToken = header.slice(7).trim();
    if (!idToken) {
      return res.status(401).json({ error: 'Empty ID token' });
    }
    const decoded = await getFirebaseAdmin().auth().verifyIdToken(idToken, true);
    req.user = decoded;
    return next();
  } catch (err) {
    return res.status(401).json({ error: 'Invalid or expired authentication token' });
  }
}

export async function requireAdmin(req, res, next) {
  try {
    if (!req.user) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const adminSnap = await getRtdb().ref(`admins/${req.user.uid}`).get();
    if (adminSnap.exists()) {
      req.adminRole = adminSnap.val()?.role || 'SUPER_ADMIN';
      return next();
    }
    const allowlistedEmails = [
      'slstrmstechnologies@gmail.com',
      ...(process.env.ADMIN_EMAILS || '').split(','),
    ]
      .map((e) => e.trim().toLowerCase())
      .filter(Boolean);
    if (
      req.user.email &&
      req.user.email_verified === true &&
      allowlistedEmails.includes(req.user.email.toLowerCase())
    ) {
      req.adminRole = 'SUPER_ADMIN';
      return next();
    }
    return res.status(403).json({ error: 'Administrator privileges required' });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to verify administrator privileges' });
  }
}
