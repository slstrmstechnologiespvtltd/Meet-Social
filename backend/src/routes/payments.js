import express from 'express';
import crypto from 'node:crypto';
import Razorpay from 'razorpay';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth } from '../middleware/auth.js';

const router = express.Router();

function getRazorpayClient() {
  const key_id = process.env.RAZORPAY_KEY_ID;
  const key_secret = process.env.RAZORPAY_KEY_SECRET;
  if (!key_id || !key_secret) return null;
  return new Razorpay({ key_id, key_secret });
}

// Create server-side Razorpay order (never trust client amounts blindly)
router.post('/create-order', requireAuth, async (req, res) => {
  try {
    const client = getRazorpayClient();
    if (!client) {
      return res.status(503).json({
        error: 'Payment gateway credentials are not configured on the backend server',
      });
    }
    const { purpose, targetId, amountInr } = req.body;
    if (!['VIRTUAL_GIFT', 'CREATOR_SUBSCRIPTION', 'AD_CAMPAIGN'].includes(purpose)) {
      return res.status(400).json({ error: 'Unsupported payment purpose' });
    }
    if (typeof amountInr !== 'number' || amountInr < 1 || amountInr > 500000) {
      return res.status(400).json({ error: 'Invalid payment amount' });
    }

    const order = await client.orders.create({
      amount: Math.round(amountInr * 100),
      currency: 'INR',
      receipt: `meet_${Date.now()}_${req.user.uid.slice(0, 8)}`,
      notes: {
        buyerUid: req.user.uid,
        purpose,
        targetId: String(targetId || ''),
      },
    });

    return res.status(201).json({
      orderId: order.id,
      amountPaise: order.amount,
      currency: order.currency,
      keyId: process.env.RAZORPAY_KEY_ID,
    });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to create Razorpay order' });
  }
});

// Verify payment signature and record immutable ledger entries
router.post('/verify', requireAuth, async (req, res) => {
  try {
    const keySecret = process.env.RAZORPAY_KEY_SECRET;
    if (!keySecret) {
      return res.status(503).json({ error: 'Razorpay secret not configured' });
    }
    const {
      razorpay_order_id,
      razorpay_payment_id,
      razorpay_signature,
      purpose,
      creatorUid,
      itemId,
      amountInr,
    } = req.body;

    if (!razorpay_order_id || !razorpay_payment_id || !razorpay_signature) {
      return res.status(400).json({ error: 'Missing payment verification parameters' });
    }

    const expectedSig = crypto
      .createHmac('sha256', keySecret)
      .update(`${razorpay_order_id}|${razorpay_payment_id}`)
      .digest('hex');

    if (
      razorpay_signature.length !== expectedSig.length ||
      !crypto.timingSafeEqual(Buffer.from(razorpay_signature), Buffer.from(expectedSig))
    ) {
      return res.status(400).json({ error: 'Payment signature verification failed' });
    }

    const rtdb = getRtdb();
    const now = Date.now();

    if (purpose === 'VIRTUAL_GIFT' && creatorUid) {
      const creatorShare = Number((amountInr * 0.7).toFixed(2));
      const txId = razorpay_payment_id;
      await rtdb.ref(`gift_transactions/${txId}`).set({
        transactionId: txId,
        senderUid: req.user.uid,
        creatorUid,
        giftId: itemId || 'rose',
        grossAmountInr: amountInr,
        creatorShareInr: creatorShare,
        orderId: razorpay_order_id,
        status: 'VERIFIED',
        createdAt: now,
      });
      await rtdb.ref(`creator_accounts/${creatorUid}`).transaction((acct) => {
        const next = acct || {
          uid: creatorUid,
          monetizationEnabled: true,
          availableBalance: 0,
          pendingBalance: 0,
          withdrawnBalance: 0,
          lifetimeEarnings: 0,
        };
        next.availableBalance = Number(((next.availableBalance || 0) + creatorShare).toFixed(2));
        next.lifetimeEarnings = Number(((next.lifetimeEarnings || 0) + creatorShare).toFixed(2));
        next.updatedAt = now;
        return next;
      });
    } else if (purpose === 'CREATOR_SUBSCRIPTION' && creatorUid) {
      const subRef = rtdb.ref(`subscriptions/${req.user.uid}`).push();
      await subRef.set({
        subscriptionId: subRef.key,
        subscriberUid: req.user.uid,
        creatorUid,
        amountInr,
        orderId: razorpay_order_id,
        paymentId: razorpay_payment_id,
        status: 'ACTIVE',
        expiresAt: now + 30 * 24 * 60 * 60 * 1000,
        createdAt: now,
      });
    }

    return res.json({ verified: true, paymentId: razorpay_payment_id });
  } catch (err) {
    return res.status(500).json({ error: 'Payment verification failed' });
  }
});

// Razorpay asynchronous webhook
router.post('/webhook', express.raw({ type: 'application/json' }), async (req, res) => {
  try {
    const webhookSecret = process.env.RAZORPAY_WEBHOOK_SECRET;
    if (!webhookSecret) {
      return res.status(503).json({ error: 'Webhook secret not configured' });
    }
    const sig = String(req.headers['x-razorpay-signature'] || '');
    const rawBody = Buffer.isBuffer(req.body) ? req.body : Buffer.from(JSON.stringify(req.body));
    const expected = crypto.createHmac('sha256', webhookSecret).update(rawBody).digest('hex');

    if (sig.length !== expected.length || !crypto.timingSafeEqual(Buffer.from(sig), Buffer.from(expected))) {
      return res.status(400).json({ error: 'Invalid webhook signature' });
    }
    return res.json({ received: true });
  } catch (err) {
    return res.status(500).json({ error: 'Webhook error' });
  }
});

export default router;
