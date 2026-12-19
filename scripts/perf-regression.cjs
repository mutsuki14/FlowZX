// npm run build:main && node scripts/perf-regression.cjs > baseline.json
// After another build, pass baseline.json to fail on a sustained >35% slowdown.
const { readFileSync } = require('node:fs');
const assert = require('node:assert/strict');
const { aggregateConnections } = require('../dist/main/main/services/connections-aggregate');
const { SubscriptionService } = require('../dist/main/main/services/SubscriptionService');
const baseline = process.argv[2] && JSON.parse(readFileSync(process.argv[2], 'utf8'));
const report = { node: process.version, medianMs: {} };
function measure(key, fn) {
  for (let i = 0; i < 5; i++) fn();
  const times = Array.from({ length: 21 }, () => {
    const start = performance.now();
    fn();
    return performance.now() - start;
  }).sort((a, b) => a - b);
  const median = times[10];
  report.medianMs[key] = Number(median.toFixed(3));
  if (baseline) {
    const prior = baseline.medianMs[key];
    assert(Number.isFinite(prior), `Missing baseline for ${key}`);
    const change = 100 * (median / prior - 1);
    if (change > 10) {
      const level = change > 20 ? 'warning' : 'notice';
      const prefix = process.env.GITHUB_ACTIONS ? `::${level}::` : '';
      console.error(
        `${prefix}${key}: +${change.toFixed(1)}% (${prior} to ${median.toFixed(3)} ms)`
      );
    }
    if (median > Math.max(1.35 * prior, prior + 1)) {
      console.error(`${key}: ${prior} -> ${median.toFixed(3)} ms`);
      process.exitCode = 1;
    }
  }
}
const entries = Array.from({ length: 20000 }, (_, i) => ({
  metadata: { host: `h${i % 7500}.test` },
  chains: [`o${i % 7}`],
}));
measure('aggregate20k', () => aggregateConnections(entries, 0));
for (const size of [1000, 5000, 10000]) {
  for (const duplicate of [false, true]) {
    const old = Array.from({ length: size }, (_, i) => ({
      name: `node${i}`,
      id: String(i),
      address: duplicate ? 'x.test' : `${i}.test`,
      protocol: 'http',
      port: 80,
    }));
    const next = old.map((s) => ({ ...s, id: `new-${s.id}` })).reverse();
    measure(`reconcile-${duplicate ? 'collision' : 'unique'}-${size}`, () => {
      const result = SubscriptionService.reconcileServers(old, next, 'now');
      assert.equal(result.contentChanged, false);
      assert.equal(result.servers[0].id, String(size - 1));
    });
  }
}
console.log(JSON.stringify(report, null, 2));
