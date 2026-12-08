import 'dotenv/config';
import express from 'express';
import cors from 'cors';
import helmet from 'helmet';
import rateLimit from 'express-rate-limit';
import monetizationRouter from './routes/monetization.js';
import paymentsRouter from './routes/payments.js';
import liveAndAdsRouter from './routes/liveAndAds.js';
import adminAndStorageRouter from './routes/adminAndStorage.js';
import feedAndCommunityRouter from './routes/feedAndCommunity.js';
import limitsAndUpdatesRouter from './routes/limitsAndUpdates.js';
import verificationRouter from './routes/verification.js';
import reelsAndTelemetryRouter from './routes/reelsAndTelemetry.js';
import starsAndGiftsRouter from './routes/starsAndGifts.js';
import { metricsMiddleware } from './services/cacheService.js';

const app = express();
const PORT = process.env.PORT || 8081;

app.use(helmet());

const allowedOrigins = (process.env.ALLOWED_ORIGINS || 'http://localhost:5173')
  .split(',')
  .map((o) => o.trim())
  .filter(Boolean);

app.use(
  cors({
    origin(origin, callback) {
      if (!origin || allowedOrigins.includes(origin)) {
        return callback(null, true);
      }
      return callback(new Error('Origin not allowed by CORS'));
    },
    credentials: true,
  })
);

app.use(
  rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 300,
    standardHeaders: true,
    legacyHeaders: false,
  })
);

// Raw body needed on Razorpay webhook before JSON parser
app.use('/api/payments/webhook', express.raw({ type: 'application/json' }));
app.use(express.json({ limit: '50mb' }));
app.use(metricsMiddleware);

app.get('/health', (_req, res) => {
  res.json({ status: 'ok', service: 'meet-social-backend' });
});

app.use('/api/monetization', monetizationRouter);
app.use('/api/payments', paymentsRouter);
app.use('/api', liveAndAdsRouter);
app.use('/api', adminAndStorageRouter);
app.use('/api', feedAndCommunityRouter);
app.use('/api', limitsAndUpdatesRouter);
app.use('/api', verificationRouter);
app.use('/api', reelsAndTelemetryRouter);
app.use('/api', starsAndGiftsRouter);

app.listen(PORT, () => {
  console.log(`Meet Social Backend running on port ${PORT}`);
});
