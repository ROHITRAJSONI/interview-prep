// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

'use strict';

/**
 * debounce(fn, wait, { leading = false, trailing = true, maxWait })
 * Returns a debounced function with cancel(), flush(), pending().
 */
function debounce(fn, wait, options = {}) {
  const { leading = false, trailing = true, maxWait } = options;
  const useMax = typeof maxWait === 'number';
  let timer = null;
  let lastArgs = null;
  let lastThis;
  let result;
  let firstCallTime = 0; // start of current burst (for maxWait)

  function invoke() {
    const args = lastArgs;
    const ctx = lastThis;
    lastArgs = lastThis = null;
    result = fn.apply(ctx, args);
    return result;
  }

  function onTimer() {
    timer = null;
    if (trailing && lastArgs) invoke();
    else lastArgs = lastThis = null;
  }

  function debounced(...args) {
    const now = Date.now();
    const startingBurst = timer === null;
    lastArgs = args;
    lastThis = this;
    if (startingBurst) firstCallTime = now;

    if (timer !== null) clearTimeout(timer);

    let delay = wait;
    if (useMax) delay = Math.min(wait, Math.max(0, maxWait - (now - firstCallTime)));

    if (startingBurst && leading) {
      timer = setTimeout(onTimer, delay);
      invoke(); // lastArgs cleared, so trailing will not double-fire a single call
      return result;
    }
    timer = setTimeout(onTimer, delay);
    return result;
  }

  debounced.cancel = () => {
    if (timer !== null) clearTimeout(timer);
    timer = null;
    lastArgs = lastThis = null;
  };
  debounced.flush = () => {
    if (timer === null) return result;
    clearTimeout(timer);
    timer = null;
    if (trailing && lastArgs) invoke();
    else lastArgs = lastThis = null;
    return result;
  };
  debounced.pending = () => timer !== null;
  return debounced;
}

module.exports = { debounce };

if (require.main === module) {
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  (async () => {
    const log = [];
    const d = debounce((x) => log.push(x), 50);
    d(1); d(2); d(3);
    await sleep(100);
    console.log('trailing:', log); // [3]

    const l = [];
    const dl = debounce((x) => l.push(x), 50, { leading: true, trailing: false });
    dl('a'); dl('b'); dl('c');
    await sleep(100);
    dl('d');
    console.log('leading:', l); // [a, d]

    const both = [];
    const db = debounce((x) => both.push(x), 50, { leading: true });
    db(1); db(2); db(3);
    await sleep(100);
    console.log('both:', both); // [1, 3]

    const single = [];
    const ds = debounce((x) => single.push(x), 50, { leading: true });
    ds('only');
    await sleep(100);
    console.log('single call, leading+trailing:', single); // ['only']

    const m = [];
    const dm = debounce((x) => m.push(x), 50, { maxWait: 120 });
    for (let i = 1; i <= 8; i++) { dm(i); await sleep(30); }
    await sleep(100);
    console.log('maxWait:', m.length >= 2 ? 'fired during burst' : 'FAIL', m);

    const c = [];
    const dc = debounce((x) => c.push(x), 50);
    dc('x'); dc.cancel(); await sleep(80);
    dc('y'); dc.flush();
    console.log('cancel/flush:', c); // [y]
  })();
}
