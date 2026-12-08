import express from 'express';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth, requireAdmin } from '../middleware/auth.js';
import { sendNotificationToUid } from './adminAndStorage.js';

const router = express.Router();

const BADGE_TYPES = ['BLUE', 'GOLD', 'BUSINESS', 'OFFICIAL'];

// 5-Step KYC Verification Submit (stores private bucket paths, never public links)
router.post('/verification/submit', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const {
      legalFullName,
      dateOfBirth,
      country,
      address,
      publicProfileName,
      requestedBadgeType = 'BLUE',
      documentType = 'NATIONAL_ID',
      documentFrontPath,
      documentBackPath = '',
      selfiePath,
      livenessChallenge = 'HEAD_TURN_AND_SMILE',
      biometricConsentAccepted = false,
      notes = '',
    } = req.body || {};

    if (!legalFullName || !dateOfBirth || !country || !address || !documentFrontPath || !selfiePath) {
      return res.status(400).json({
        error: 'Legal name, DOB, country, address, identity document, and live selfie are required.',
      });
    }
    if (biometricConsentAccepted !== true) {
      return res.status(400).json({
        error: 'Explicit consent for live selfie identity verification is required.',
      });
    }
    if (!documentFrontPath.startsWith(`${uid}/`) || !selfiePath.startsWith(`${uid}/`)) {
      return res.status(400).json({ error: 'Verification documents must belong to applicant uid.' });
    }
    const cleanBadge = BADGE_TYPES.includes(String(requestedBadgeType).toUpperCase())
      ? String(requestedBadgeType).toUpperCase()
      : 'BLUE';

    const rtdb = getRtdb();
    const now = Date.now();
    const payload = {
      uid,
      legalFullName: String(legalFullName).trim().slice(0, 120),
      dateOfBirth: String(dateOfBirth).trim().slice(0, 20),
      country: String(country).trim().slice(0, 80),
      address: String(address).trim().slice(0, 250),
      publicProfileName: String(publicProfileName || legalFullName).trim().slice(0, 80),
      requestedBadgeType: cleanBadge,
      documentType: String(documentType),
      documentFrontPath: String(documentFrontPath),
      documentBackPath: String(documentBackPath || ''),
      selfiePath: String(selfiePath),
      livenessChallenge: String(livenessChallenge),
      biometricConsentAccepted: true,
      biometricTemplateStored: false,
      notes: String(notes || '').slice(0, 500),
      status: 'UNDER_REVIEW',
      submittedAt: now,
      updatedAt: now,
      rejectionReason: '',
      adminFeedback: '',
    };

    await rtdb.ref(`verification_requests/${uid}`).set(payload);

    await sendNotificationToUid(rtdb, uid, 'system', {
      type: 'VERIFICATION_STATUS',
      title: 'Verification Request Received',
      body: `Your ${cleanBadge} identity verification request is now under review.`,
      deepLink: 'meetsocial://verification',
    }).catch(() => {});

    return res.json({ submitted: true, application: payload });
  } catch {
    return res.status(500).json({ error: 'Failed to submit verification application' });
  }
});

// Admin Verification Review: Approve with Badge Category, Reject, Request Info, or Revoke
router.post('/verification/review', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { uid, action, badgeType = 'BLUE', reason = '' } = req.body || {};
    if (!uid || !['APPROVE', 'REJECT', 'REQUEST_ADDITIONAL_INFO', 'REVOKE'].includes(action)) {
      return res.status(400).json({ error: 'Valid target uid and review action are required' });
    }

    const rtdb = getRtdb();
    const now = Date.now();
    const cleanBadge = BADGE_TYPES.includes(String(badgeType).toUpperCase())
      ? String(badgeType).toUpperCase()
      : 'BLUE';

    if (action === 'APPROVE') {
      await Promise.all([
        rtdb.ref(`verification_requests/${uid}`).update({
          status: 'APPROVED',
          approvedBadgeType: cleanBadge,
          reviewedBy: req.user.uid,
          reviewedAt: now,
          rejectionReason: '',
          adminFeedback: String(reason || ''),
          updatedAt: now,
        }),
        rtdb.ref(`verification_badges/${uid}`).set({
          uid,
          badgeType: cleanBadge,
          active: true,
          grantedBy: req.user.uid,
          grantedAt: now,
          notes: String(reason || ''),
        }),
        rtdb.ref(`users/${uid}`).update({
          verified: true,
          badgeType: cleanBadge,
        }),
      ]);
      await sendNotificationToUid(rtdb, uid, req.user.uid, {
        type: 'BADGE_UPDATE',
        title: `${cleanBadge} Verification Approved`,
        body: 'Congratulations! Your Meet Social Media verification badge is now active.',
        deepLink: 'meetsocial://profile',
      }).catch(() => {});
    } else if (action === 'REJECT') {
      await rtdb.ref(`verification_requests/${uid}`).update({
        status: 'REJECTED',
        rejectionReason: String(reason || 'Document check did not meet verification requirements.'),
        reviewedBy: req.user.uid,
        reviewedAt: now,
        updatedAt: now,
      });
      await sendNotificationToUid(rtdb, uid, req.user.uid, {
        type: 'VERIFICATION_STATUS',
        title: 'Verification Update',
        body: String(reason || 'Your verification request was not approved. You may review and resubmit.'),
        deepLink: 'meetsocial://verification',
      }).catch(() => {});
    } else if (action === 'REQUEST_ADDITIONAL_INFO') {
      await rtdb.ref(`verification_requests/${uid}`).update({
        status: 'ADDITIONAL_INFO_REQUIRED',
        adminFeedback: String(reason || 'Please upload a clearer photo of your ID document and selfie.'),
        reviewedBy: req.user.uid,
        reviewedAt: now,
        updatedAt: now,
      });
      await sendNotificationToUid(rtdb, uid, req.user.uid, {
        type: 'VERIFICATION_STATUS',
        title: 'Additional Verification Info Needed',
        body: String(reason || 'Please provide updated verification documents.'),
        deepLink: 'meetsocial://verification',
      }).catch(() => {});
    } else if (action === 'REVOKE') {
      await Promise.all([
        rtdb.ref(`verification_badges/${uid}`).remove(),
        rtdb.ref(`users/${uid}`).update({ verified: false, badgeType: 'NONE' }),
        rtdb.ref(`verification_requests/${uid}`).update({
          status: 'REVOKED',
          rejectionReason: String(reason || 'Badge revoked by administrator'),
          reviewedBy: req.user.uid,
          reviewedAt: now,
          updatedAt: now,
        }),
      ]);
      await sendNotificationToUid(rtdb, uid, req.user.uid, {
        type: 'BADGE_UPDATE',
        title: 'Verification Badge Updated',
        body: String(reason || 'Your verification badge has been removed by an administrator.'),
        deepLink: 'meetsocial://profile',
      }).catch(() => {});
    }

    await rtdb.ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: `VERIFICATION_${action}`,
      targetPath: `verification_requests/${uid}`,
      details: `${action} badge=${cleanBadge} reason=${String(reason || '')}`,
      createdAt: now,
    });

    return res.json({ updated: true, action, uid, badgeType: cleanBadge });
  } catch {
    return res.status(500).json({ error: 'Failed to process verification review' });
  }
});

export default router;
