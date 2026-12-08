import express from 'express';
import crypto from 'node:crypto';
import { getRtdb, getMessaging } from '../services/firebaseAdmin.js';
import { requireAuth, requireAdmin } from '../middleware/auth.js';

const router = express.Router();

const DEFAULT_ELIGIBILITY = {
  globalEnabled: true,
  minFollowers: 1000,
  minViews: 10000,
  minWatchTimeMinutes: 600,
  minAccountAgeDays: 30,
  requireOriginalContent: true,
  requirePolicyCompliance: true,
  allowedCountries: ['IN', 'US', 'GB', 'CA', 'AU', 'SG'],
  minWithdrawalAmountInr: 500,
  creatorSharePercent: 55,
};

async function getEligibilityRules() {
  const snap = await getRtdb().ref('admin_settings/monetization').get();
  return { ...DEFAULT_ELIGIBILITY, ...(snap.val() || {}) };
}

function getMetricValue(metricKey, metrics) {
  switch (metricKey) {
    case 'followersCount':
      return Number(metrics.followersCount || 0);
    case 'totalViews':
      return Number(metrics.totalViews || 0);
    case 'totalWatchMinutes':
      return Number(metrics.totalWatchMinutes || 0);
    case 'accountAgeDays':
      return Number(metrics.accountAgeDays || 0);
    case 'postsCount':
      return Number(metrics.postsCount || 0);
    case 'reelsCount':
      return Number(metrics.reelsCount || 0);
    default:
      return Number(metrics[metricKey] || 0);
  }
}

function compareMetric(current, operator, target) {
  switch (String(operator || 'GTE').toUpperCase()) {
    case 'GTE':
    case '>=':
      return current >= target;
    case 'GT':
    case '>':
      return current > target;
    case 'LTE':
    case '<=':
      return current <= target;
    case 'LT':
    case '<':
      return current < target;
    case 'EQ':
    case '==':
      return current === target;
    default:
      return current >= target;
  }
}

function evaluateDynamicPrograms(programsObj, rulesByProgramObj, metrics, globalConfig) {
  const results = [];
  const programList = Object.values(programsObj || {}).filter((p) => p && p.enabled !== false);
  for (const program of programList) {
    const programCountries = Array.isArray(program.allowedCountries) && program.allowedCountries.length > 0
      ? program.allowedCountries
      : globalConfig.allowedCountries;
    const countryOk = programCountries.includes(metrics.country);
    const allowedAccountTypes = Array.isArray(program.allowedAccountTypes) && program.allowedAccountTypes.length > 0
      ? program.allowedAccountTypes
      : ['PERSONAL', 'CREATOR', 'BUSINESS'];
    const accountTypeOk = allowedAccountTypes.includes(metrics.accountType);

    const ruleEntries = Object.values(rulesByProgramObj?.[program.programId] || {}).filter(
      (r) => r && r.enabled !== false
    );
    const evaluatedRules = ruleEntries.map((rule) => {
      const currentValue = getMetricValue(rule.metricKey, metrics);
      const requiredValue = Number(rule.minValue ?? rule.threshold ?? 0);
      const cmp = rule.comparator || rule.operator || '>=';
      const passed = compareMetric(currentValue, cmp, requiredValue);
      return {
        ruleId: rule.ruleId,
        title: rule.title || rule.metricKey,
        metricKey: rule.metricKey,
        currentValue,
        requiredValue,
        passed,
      };
    });

    const combinator = String(program.operator || program.combinator || 'AND').toUpperCase();
    const rulesPassed =
      evaluatedRules.length === 0
        ? true
        : combinator === 'OR'
          ? evaluatedRules.some((r) => r.passed)
          : evaluatedRules.every((r) => r.passed);

    const eligible =
      Boolean(globalConfig.globalEnabled) &&
      Boolean(metrics.policyCompliant) &&
      countryOk &&
      accountTypeOk &&
      rulesPassed;

    results.push({
      programId: program.programId,
      name: program.name,
      combinator,
      eligible,
      rules: evaluatedRules,
    });
  }
  return results;
}

router.get('/eligibility', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const rtdb = getRtdb();
    const [rules, userSnap, followersSnap, creatorSnap, reelsSnap, postsSnap, programsSnap, dynamicRulesSnap] =
      await Promise.all([
        getEligibilityRules(),
        rtdb.ref(`users/${uid}`).get(),
        rtdb.ref(`followers/${uid}`).get(),
        rtdb.ref(`creator_accounts/${uid}`).get(),
        rtdb.ref('reels').orderByChild('authorId').equalTo(uid).get(),
        rtdb.ref('posts').orderByChild('authorId').equalTo(uid).get(),
        rtdb.ref('monetization_programs').get(),
        rtdb.ref('monetization_rules').get(),
      ]);

    const user = userSnap.val() || {};
    const followersCount = followersSnap.exists() ? followersSnap.numChildren() : 0;
    let totalViews = 0;
    let totalWatchMinutes = 0;
    reelsSnap.forEach((child) => {
      const r = child.val() || {};
      totalViews += Number(r.views || 0);
      totalWatchMinutes += Number(r.watchTimeMinutes || 0);
    });
    const reelsCount = reelsSnap.exists() ? reelsSnap.numChildren() : 0;
    const postsCount = postsSnap.exists() ? postsSnap.numChildren() : 0;

    const createdAtMs = Number(user.createdAt || Date.now());
    const accountAgeDays = Math.floor((Date.now() - createdAtMs) / (1000 * 60 * 60 * 24));
    const policyCompliant = user.status !== 'SUSPENDED' && user.status !== 'BANNED';
    const country = user.countryCode || 'IN';
    const accountType = user.accountType || 'CREATOR';

    const metrics = {
      followersCount,
      totalViews,
      totalWatchMinutes,
      accountAgeDays,
      postsCount,
      reelsCount,
      policyCompliant,
      country,
      accountType,
    };

    const programEvaluations = evaluateDynamicPrograms(
      programsSnap.val(),
      dynamicRulesSnap.val(),
      metrics,
      rules
    );

    const legacyEligible =
      Boolean(rules.globalEnabled) &&
      followersCount >= rules.minFollowers &&
      totalViews >= rules.minViews &&
      totalWatchMinutes >= rules.minWatchTimeMinutes &&
      accountAgeDays >= rules.minAccountAgeDays &&
      policyCompliant &&
      rules.allowedCountries.includes(country);

    const eligible =
      programEvaluations.length > 0
        ? programEvaluations.some((p) => p.eligible)
        : legacyEligible;

    const creatorData = creatorSnap.val() || {
      uid,
      monetizationEnabled: false,
      availableBalance: 0,
      pendingBalance: 0,
      withdrawnBalance: 0,
      lifetimeEarnings: 0,
    };

    return res.json({
      rules,
      metrics,
      eligible,
      programEvaluations,
      creatorAccount: creatorData,
    });
  } catch (err) {
    return res.status(500).json({ error: 'Unable to compute creator eligibility' });
  }
});

router.post('/programs', requireAuth, requireAdmin, async (req, res) => {
  try {
    const rtdb = getRtdb();
    const { programId, name, description, enabled = true, combinator = 'AND', revenueSharePercent = 55, allowedCountries = ['IN', 'US'], allowedAccountTypes = ['CREATOR', 'BUSINESS'] } = req.body || {};
    if (!name) return res.status(400).json({ error: 'Program name is required' });
    const ref = programId ? rtdb.ref(`monetization_programs/${programId}`) : rtdb.ref('monetization_programs').push();
    const payload = {
      programId: ref.key,
      name: String(name),
      description: String(description || ''),
      enabled: Boolean(enabled),
      combinator: combinator === 'OR' ? 'OR' : 'AND',
      revenueSharePercent: Number(revenueSharePercent || 55),
      allowedCountries,
      allowedAccountTypes,
      updatedAt: Date.now(),
    };
    await ref.set(payload);
    return res.json(payload);
  } catch {
    return res.status(500).json({ error: 'Failed to save monetization program' });
  }
});

router.post('/rules/:programId', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { programId } = req.params;
    const { ruleId, title, metricKey, operator = 'GTE', threshold = 0, enabled = true } = req.body || {};
    if (!title || !metricKey) {
      return res.status(400).json({ error: 'title and metricKey are required' });
    }
    const rtdb = getRtdb();
    const ref = ruleId
      ? rtdb.ref(`monetization_rules/${programId}/${ruleId}`)
      : rtdb.ref(`monetization_rules/${programId}`).push();
    const payload = {
      ruleId: ref.key,
      programId,
      title: String(title),
      metricKey: String(metricKey),
      operator: String(operator),
      threshold: Number(threshold || 0),
      enabled: Boolean(enabled),
      updatedAt: Date.now(),
    };
    await ref.set(payload);
    return res.json(payload);
  } catch {
    return res.status(500).json({ error: 'Failed to save monetization rule' });
  }
});

router.delete('/rules/:programId/:ruleId', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { programId, ruleId } = req.params;
    await getRtdb().ref(`monetization_rules/${programId}/${ruleId}`).remove();
    return res.json({ deleted: true });
  } catch {
    return res.status(500).json({ error: 'Failed to delete monetization rule' });
  }
});

// Verified Ad Network Callback ONLY (HMAC verified — never fake revenue from client)
router.post('/ad-callback', async (req, res) => {
  try {
    const secret = process.env.AD_NETWORK_CALLBACK_SECRET;
    if (!secret) {
      return res.status(503).json({ error: 'Ad callback secret not configured on server' });
    }
    const sig = String(req.headers['x-ad-signature'] || '');
    const expected = crypto
      .createHmac('sha256', secret)
      .update(JSON.stringify(req.body))
      .digest('hex');

    if (
      sig.length !== expected.length ||
      !crypto.timingSafeEqual(Buffer.from(sig), Buffer.from(expected))
    ) {
      return res.status(401).json({ error: 'Invalid ad network signature' });
    }

    const { creatorUid, sourceType, grossAmountInr, externalEventId, contentId } = req.body;
    if (!creatorUid || !sourceType || typeof grossAmountInr !== 'number' || grossAmountInr <= 0 || !externalEventId) {
      return res.status(400).json({ error: 'Invalid verified ad callback payload' });
    }

    const rtdb = getRtdb();
    const rules = await getEligibilityRules();
    const creatorSnap = await rtdb.ref(`creator_accounts/${creatorUid}`).get();
    if (!creatorSnap.exists() || !creatorSnap.val()?.monetizationEnabled) {
      return res.status(403).json({ error: 'Creator account is not approved for monetization' });
    }

    // Idempotency check by externalEventId
    const txRef = rtdb.ref(`creator_earnings/${creatorUid}/${externalEventId}`);
    const existingTx = await txRef.get();
    if (existingTx.exists()) {
      return res.json({ status: 'already_processed', transactionId: externalEventId });
    }

    const creatorShare = Number(((grossAmountInr * rules.creatorSharePercent) / 100).toFixed(2));
    const platformShare = Number((grossAmountInr - creatorShare).toFixed(2));
    const now = Date.now();

    await txRef.set({
      transactionId: externalEventId,
      uid: creatorUid,
      sourceType,
      contentId: contentId || null,
      grossAmountInr,
      creatorAmountInr: creatorShare,
      platformAmountInr: platformShare,
      status: 'VERIFIED',
      createdAt: now,
    });

    await rtdb.ref(`creator_accounts/${creatorUid}`).transaction((current) => {
      const acct = current || {
        uid: creatorUid,
        monetizationEnabled: true,
        availableBalance: 0,
        pendingBalance: 0,
        withdrawnBalance: 0,
        lifetimeEarnings: 0,
      };
      acct.availableBalance = Number(((acct.availableBalance || 0) + creatorShare).toFixed(2));
      acct.lifetimeEarnings = Number(((acct.lifetimeEarnings || 0) + creatorShare).toFixed(2));
      acct.updatedAt = now;
      return acct;
    });

    return res.json({ status: 'credited', creatorShare, platformShare });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to process verified ad callback' });
  }
});

router.post('/withdrawals/request', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const { amountInr, method, accountDetails } = req.body;
    const rules = await getEligibilityRules();

    if (typeof amountInr !== 'number' || amountInr < rules.minWithdrawalAmountInr) {
      return res.status(400).json({
        error: `Minimum withdrawal is INR ${rules.minWithdrawalAmountInr}`,
      });
    }
    if (!['UPI', 'BANK_TRANSFER'].includes(method)) {
      return res.status(400).json({ error: 'Invalid payout method' });
    }
    if (!accountDetails || typeof accountDetails !== 'object') {
      return res.status(400).json({ error: 'Payout destination details required' });
    }

    const rtdb = getRtdb();
    const acctRef = rtdb.ref(`creator_accounts/${uid}`);
    let deducted = false;

    await acctRef.transaction((current) => {
      if (!current || !current.monetizationEnabled) return current;
      if ((current.availableBalance || 0) < amountInr) return current;
      deducted = true;
      current.availableBalance = Number((current.availableBalance - amountInr).toFixed(2));
      current.pendingBalance = Number(((current.pendingBalance || 0) + amountInr).toFixed(2));
      current.updatedAt = Date.now();
      return current;
    });

    if (!deducted) {
      return res.status(400).json({ error: 'Insufficient available balance or monetization disabled' });
    }

    const withdrawalRef = rtdb.ref(`withdrawals/${uid}`).push();
    const withdrawalId = withdrawalRef.key;
    const record = {
      withdrawalId,
      uid,
      amountInr,
      method,
      maskedDestination:
        method === 'UPI'
          ? String(accountDetails.upiId || '').slice(0, 64)
          : `****${String(accountDetails.accountNumber || '').slice(-4)}`,
      status: 'PENDING_ADMIN_APPROVAL',
      createdAt: Date.now(),
    };
    await withdrawalRef.set(record);

    return res.status(201).json(record);
  } catch (err) {
    return res.status(500).json({ error: 'Withdrawal request failed' });
  }
});

router.post('/withdrawals/:uid/:withdrawalId/review', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { uid, withdrawalId } = req.params;
    const { action, receiptRef, rejectionReason } = req.body;
    if (!['APPROVE', 'REJECT'].includes(action)) {
      return res.status(400).json({ error: 'Action must be APPROVE or REJECT' });
    }
    const rtdb = getRtdb();
    const wRef = rtdb.ref(`withdrawals/${uid}/${withdrawalId}`);
    const snap = await wRef.get();
    if (!snap.exists()) {
      return res.status(404).json({ error: 'Withdrawal record not found' });
    }
    const record = snap.val();
    if (record.status !== 'PENDING_ADMIN_APPROVAL') {
      return res.status(409).json({ error: 'Withdrawal already processed' });
    }

    const now = Date.now();
    if (action === 'APPROVE') {
      if (!receiptRef) {
        return res.status(400).json({ error: 'Verified payout receipt reference required to approve' });
      }
      await wRef.update({
        status: 'PAID_VERIFIED',
        receiptRef: String(receiptRef),
        reviewedBy: req.user.uid,
        reviewedAt: now,
      });
      await rtdb.ref(`creator_accounts/${uid}`).transaction((acct) => {
        if (!acct) return acct;
        acct.pendingBalance = Math.max(0, Number(((acct.pendingBalance || 0) - record.amountInr).toFixed(2)));
        acct.withdrawnBalance = Number(((acct.withdrawnBalance || 0) + record.amountInr).toFixed(2));
        acct.updatedAt = now;
        return acct;
      });
    } else {
      await wRef.update({
        status: 'REJECTED',
        rejectionReason: String(rejectionReason || 'Verification criteria not met'),
        reviewedBy: req.user.uid,
        reviewedAt: now,
      });
      await rtdb.ref(`creator_accounts/${uid}`).transaction((acct) => {
        if (!acct) return acct;
        acct.pendingBalance = Math.max(0, Number(((acct.pendingBalance || 0) - record.amountInr).toFixed(2)));
        acct.availableBalance = Number(((acct.availableBalance || 0) + record.amountInr).toFixed(2));
        acct.updatedAt = now;
        return acct;
      });
    }

    // Send notification record
    const notifRef = rtdb.ref(`notifications/${uid}`).push();
    await notifRef.set({
      notificationId: notifRef.key,
      type: 'PAYMENT_UPDATE',
      title: action === 'APPROVE' ? 'Payout Completed' : 'Withdrawal Rejected',
      body:
        action === 'APPROVE'
          ? `Your payout of INR ${record.amountInr} has been settled.`
          : `Withdrawal rejected: ${rejectionReason || 'Contact support'}`,
      read: false,
      createdAt: now,
    });

    return res.json({ status: 'updated', action });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to process withdrawal review' });
  }
});

export default router;
