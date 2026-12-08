import express from 'express';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth, requireAdmin } from '../middleware/auth.js';

const router = express.Router();

// Track verified ad impression/click
router.post('/ads/:adId/event', requireAuth, async (req, res) => {
  try {
    const { adId } = req.params;
    const { eventType } = req.body;
    if (!['IMPRESSION', 'CLICK'].includes(eventType)) {
      return res.status(400).json({ error: 'Invalid ad event type' });
    }
    const rtdb = getRtdb();
    const field = eventType === 'IMPRESSION' ? 'impressions' : 'clicks';
    await rtdb.ref(`advertisements/${adId}/${field}`).transaction((val) => (val || 0) + 1);
    return res.json({ recorded: true });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to record ad event' });
  }
});

// Admin approve/reject advertiser campaign
router.post('/ads/campaigns/:campaignId/review', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { campaignId } = req.params;
    const { approved, reason } = req.body;
    const rtdb = getRtdb();
    await rtdb.ref(`ad_campaigns/${campaignId}`).update({
      status: approved ? 'ACTIVE' : 'REJECTED',
      rejectionReason: approved ? null : String(reason || 'Policy review'),
      reviewedBy: req.user.uid,
      reviewedAt: Date.now(),
    });
    return res.json({ status: approved ? 'ACTIVE' : 'REJECTED' });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to review campaign' });
  }
});

export default router;
