const MAX_CACHE_ENTRIES = 2000;
const memoryCache = new Map();

const telemetry = {
  startedAt: Date.now(),
  requestCount: 0,
  errorCount: 0,
  activeConnections: 0,
  totalResponseTimeMs: 0,
  totalFeedLoadTimeMs: 0,
  feedLoadSamples: 0,
  totalDbLatencyMs: 0,
  dbLatencySamples: 0,
  cacheHits: 0,
  cacheMisses: 0,
};

function pruneCacheIfNeeded() {
  if (memoryCache.size <= MAX_CACHE_ENTRIES) return;
  const now = Date.now();
  for (const [key, entry] of memoryCache.entries()) {
    if (entry.expiresAt <= now) {
      memoryCache.delete(key);
    }
  }
  while (memoryCache.size > MAX_CACHE_ENTRIES) {
    const oldestKey = memoryCache.keys().next().value;
    if (!oldestKey) break;
    memoryCache.delete(oldestKey);
  }
}

export function isRedisConfigured() {
  return Boolean(
    (process.env.REDIS_REST_URL && process.env.REDIS_REST_TOKEN) ||
      process.env.REDIS_URL
  );
}

export async function getCachedValue(key) {
  const local = memoryCache.get(key);
  if (local && local.expiresAt > Date.now()) {
    telemetry.cacheHits += 1;
    // Refresh insertion order for LRU behavior
    memoryCache.delete(key);
    memoryCache.set(key, local);
    return local.value;
  }
  if (local) {
    memoryCache.delete(key);
  }

  // Optional Upstash / Redis REST adapter when configured
  const restUrl = (process.env.REDIS_REST_URL || '').trim().replace(/\/+$/, '');
  const restToken = (process.env.REDIS_REST_TOKEN || '').trim();
  if (restUrl && restToken) {
    try {
      const resp = await fetch(`${restUrl}/get/${encodeURIComponent(key)}`, {
        headers: { Authorization: `Bearer ${restToken}` },
      });
      if (resp.ok) {
        const json = await resp.json();
        if (json?.result) {
          const parsed = JSON.parse(json.result);
          memoryCache.set(key, { value: parsed, expiresAt: Date.now() + 30_000 });
          telemetry.cacheHits += 1;
          return parsed;
        }
      }
    } catch {
      // Fallback gracefully to cache miss
    }
  }

  telemetry.cacheMisses += 1;
  return null;
}

export async function setCachedValue(key, value, ttlMs = 30_000) {
  pruneCacheIfNeeded();
  memoryCache.set(key, { value, expiresAt: Date.now() + ttlMs });

  const restUrl = (process.env.REDIS_REST_URL || '').trim().replace(/\/+$/, '');
  const restToken = (process.env.REDIS_REST_TOKEN || '').trim();
  if (restUrl && restToken) {
    try {
      const ttlSeconds = Math.max(5, Math.ceil(ttlMs / 1000));
      await fetch(`${restUrl}/set/${encodeURIComponent(key)}?EX=${ttlSeconds}`, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${restToken}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(value),
      });
    } catch {
      // Non-fatal cache replication error
    }
  }
}

export function invalidateCachePrefix(prefix) {
  for (const key of memoryCache.keys()) {
    if (key.startsWith(prefix)) {
      memoryCache.delete(key);
    }
  }
}

export async function clearAllCache() {
  const count = memoryCache.size;
  memoryCache.clear();
  const restUrl = (process.env.REDIS_REST_URL || '').trim().replace(/\/+$/, '');
  const restToken = (process.env.REDIS_REST_TOKEN || '').trim();
  if (restUrl && restToken) {
    try {
      await fetch(`${restUrl}/flushdb`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${restToken}` },
      });
    } catch {
      // Ignore optional Redis flush failure
    }
  }
  return { clearedEntries: count };
}

export function recordFeedMetric(durationMs) {
  telemetry.feedLoadSamples += 1;
  telemetry.totalFeedLoadTimeMs += Math.max(0, Number(durationMs) || 0);
}

export function recordDbLatency(durationMs) {
  telemetry.dbLatencySamples += 1;
  telemetry.totalDbLatencyMs += Math.max(0, Number(durationMs) || 0);
}

export function metricsMiddleware(req, res, next) {
  const start = Date.now();
  telemetry.activeConnections += 1;
  telemetry.requestCount += 1;

  let finished = false;
  const finalize = () => {
    if (finished) return;
    finished = true;
    telemetry.activeConnections = Math.max(0, telemetry.activeConnections - 1);
    const elapsed = Date.now() - start;
    telemetry.totalResponseTimeMs += elapsed;
    if (res.statusCode >= 500) {
      telemetry.errorCount += 1;
    }
  };

  res.on('finish', finalize);
  res.on('close', finalize);
  next();
}

export function getMetricsSnapshot() {
  const avgResponse =
    telemetry.requestCount > 0
      ? Math.round(telemetry.totalResponseTimeMs / telemetry.requestCount)
      : 0;
  const avgFeedLoad =
    telemetry.feedLoadSamples > 0
      ? Math.round(telemetry.totalFeedLoadTimeMs / telemetry.feedLoadSamples)
      : 0;
  const avgDbLatency =
    telemetry.dbLatencySamples > 0
      ? Math.round(telemetry.totalDbLatencyMs / telemetry.dbLatencySamples)
      : 0;
  const totalCacheReads = telemetry.cacheHits + telemetry.cacheMisses;
  const cacheHitRatio =
    totalCacheReads > 0
      ? Number(((telemetry.cacheHits / totalCacheReads) * 100).toFixed(1))
      : 0;
  const errorRate =
    telemetry.requestCount > 0
      ? Number(((telemetry.errorCount / telemetry.requestCount) * 100).toFixed(2))
      : 0;
  const memMb = Number((process.memoryUsage().rss / (1024 * 1024)).toFixed(1));

  return {
    apiResponseTimeMs: avgResponse,
    feedLoadTimeMs: avgFeedLoad,
    dbLatencyMs: avgDbLatency,
    activeConnections: telemetry.activeConnections,
    errorRatePercent: errorRate,
    cacheHitRatioPercent: cacheHitRatio,
    cacheEntries: memoryCache.size,
    redisEnabled: isRedisConfigured(),
    uptimeSeconds: Math.floor((Date.now() - telemetry.startedAt) / 1000),
    requestCount: telemetry.requestCount,
    storageUsageMb: memMb,
  };
}
