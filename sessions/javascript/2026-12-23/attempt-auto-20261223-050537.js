// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

'use strict';

class RetryError extends Error {
  constructor(message, attempts, cause) {
    super(message);
    this.name = 'RetryError';
    this.attempts = attempts;
    this.cause = cause;
  }
}

function sleep(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal && signal.aborted) return reject(signal.reason);
    const onAbort = () => { clearTimeout(t); reject(signal.reason); };
    const t = setTimeout(() => {
      if (signal) signal.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    if (signal) signal.addEventListener('abort', onAbort, { once: true });
  });
}

/**
 * Runs fn(attemptSignal, attempt) until it succeeds, retries are exhausted,
 * shouldRetry returns false, or the caller's signal aborts.
 */
async function retry(fn, opts = {}) {
  const {
    retries = 3,
    baseDelayMs = 100,
    maxDelayMs = 5000,
    timeoutMs = 0,
    shouldRetry = () => true,
    signal,
    random = Math.random,
    sleepFn = sleep,
  } = opts;

  let lastErr;
  for (let attempt = 1; attempt <= retries + 1; attempt++) {
    if (signal && signal.aborted) throw signal.reason;

    const ctrl = new AbortController();
    const onOuterAbort = () => ctrl.abort(signal.reason);
    if (signal) signal.addEventListener('abort', onOuterAbort, { once: true });
    let timer;
    try {
      const work = Promise.resolve().then(() => fn(ctrl.signal, attempt));
      if (timeoutMs > 0) {
        const timeout = new Promise((_, reject) => {
          timer = setTimeout(() => {
            const err = new Error(`attempt ${attempt} timed out after ${timeoutMs}ms`);
            err.name = 'TimeoutError';
            ctrl.abort(err);
            reject(err);
          }, timeoutMs);
        });
        return await Promise.race([work, timeout]);
      }
      return await work;
    } catch (err) {
      if (signal && signal.aborted) throw signal.reason;
      lastErr = err;
      if (attempt > retries || !shouldRetry(err, attempt)) {
        throw new RetryError(`failed after ${attempt} attempt(s): ${err.message}`, attempt, err);
      }
    } finally {
      clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onOuterAbort);
    }
    // full jitter: random in [0, min(max, base * 2^(attempt-1))]
    const cap = Math.min(maxDelayMs, baseDelayMs * 2 ** (attempt - 1));
    await sleepFn(Math.floor(random() * cap), signal);
  }
  throw new RetryError('unreachable', retries + 1, lastErr);
}

module.exports = { retry, RetryError };

// ---- demo / self-check ----
async function main() {
  const assert = require('assert');
  const delays = [];
  const fakeSleep = async (ms) => { delays.push(ms); };

  // 1. succeeds on 3rd attempt
  let calls = 0;
  const r = await retry(async () => {
    if (++calls < 3) throw Object.assign(new Error('503'), { status: 503 });
    return 'ok';
  }, { retries: 5, baseDelayMs: 100, random: () => 0.999, sleepFn: fakeSleep });
  assert.strictEqual(r, 'ok');
  assert.strictEqual(calls, 3);
  assert.deepStrictEqual(delays, [99, 199]);
  console.log('1. success after', calls, 'calls, delays', delays);

  // 2. non-retryable error stops immediately
  calls = 0;
  await assert.rejects(
    retry(async () => { calls++; throw Object.assign(new Error('400'), { status: 400 }); },
      { retries: 5, shouldRetry: (e) => e.status >= 500, sleepFn: fakeSleep }),
    (e) => e instanceof RetryError && e.attempts === 1 && e.cause.status === 400);
  assert.strictEqual(calls, 1);
  console.log('2. 400 not retried');

  // 3. exhausts retries
  calls = 0;
  await assert.rejects(
    retry(async () => { calls++; throw new Error('boom'); }, { retries: 2, sleepFn: fakeSleep }),
    (e) => e.attempts === 3);
  assert.strictEqual(calls, 3);
  console.log('3. exhausted after', calls, 'calls');

  // 4. per-attempt timeout aborts the attempt's signal
  let sawAbort = false;
  await assert.rejects(
    retry((sig) => new Promise((_, rej) => sig.addEventListener('abort', () => { sawAbort = true; rej(sig.reason); })),
      { retries: 0, timeoutMs: 20 }),
    (e) => e instanceof RetryError && e.cause.name === 'TimeoutError');
  assert.ok(sawAbort);
  console.log('4. timeout aborted attempt');

  // 5. caller abort during backoff
  const ac = new AbortController();
  const p = retry(async () => { throw new Error('x'); }, { retries: 3, baseDelayMs: 10000, random: () => 1, signal: ac.signal });
  setTimeout(() => ac.abort(new Error('cancelled')), 20);
  await assert.rejects(p, /cancelled/);
  console.log('5. caller abort honoured');
}

if (require.main === module) main().catch((e) => { console.error(e); process.exit(1); });
