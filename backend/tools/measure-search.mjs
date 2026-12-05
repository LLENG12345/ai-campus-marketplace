// Read-only API timing. Does not create, clear, or migrate any database.
// Run from backend: SEARCH_BASE_URL=http://127.0.0.1:8088 node tools/measure-search.mjs
import { mkdir, writeFile } from 'node:fs/promises'
import assert from 'node:assert/strict'

const base = process.env.SEARCH_BASE_URL || 'http://127.0.0.1:8080'
const samples = Number(process.env.SEARCH_SAMPLES || 30)
const warmup = Number(process.env.SEARCH_WARMUP || 5)
const parallel = Number(process.env.SEARCH_CONCURRENCY || 4)
assert.ok(Number.isInteger(samples) && samples > 0 && samples <= 1000)
assert.ok(Number.isInteger(warmup) && warmup >= 0 && warmup <= 100)
assert.ok(Number.isInteger(parallel) && parallel >= 1 && parallel <= 16)
const definitions = {
  latest: {},
  price: { minPrice: '50', maxPrice: '300', sort: 'PRICE_ASC' },
  combination: { keyword: '阅读灯', categoryId: process.env.SEARCH_CATEGORY_ID || '3',
    minPrice: '50', maxPrice: '1500', condition: 'GOOD', sort: 'PRICE_DESC' },
  deepPage: { page: '100' },
}
const result = { base, samples, warmup, pageSize: 20, comparison: 'current only; no claimed improvement ratio', cases: {} }
function summarize(rawMs, errors, count, elapsedMs) {
  const ordered = [...rawMs].sort((a, b) => a - b)
  return { requests: count, successes: rawMs.length, errors, errorRate: errors / count,
    medianMs: ordered[Math.floor(ordered.length / 2)] ?? null,
    p95Ms: ordered[Math.ceil(ordered.length * 0.95) - 1] ?? null,
    elapsedMs, rawMs }
}
for (const [name, params] of Object.entries(definitions)) {
  const requestParams = { page: '1', size: '20', ...params }
  const url = new URL('/api/products?' + new URLSearchParams(requestParams), base)
  let total, records
  async function request() {
    const response = await fetch(url, { signal: AbortSignal.timeout(30000) })
    assert.equal(response.status, 200); const body = await response.json(); assert.equal(body.code, 0)
    total = body.data.total; records = body.data.records.length
  }
  for (let i = 0; i < warmup; i++) await request()
  const measurements = {}
  for (const concurrency of [...new Set([1, parallel])]) {
    const rawMs = []; let next = 0, errors = 0; const started = performance.now()
    await Promise.all(Array.from({ length: concurrency }, async () => {
      while (next++ < samples) { const start = performance.now(); try { await request(); rawMs.push(performance.now() - start) } catch { errors++ } }
    }))
    measurements[concurrency] = summarize(rawMs, errors, samples, performance.now() - started)
  }
  result.cases[name] = { params: requestParams, total, records, measurements }
}
const output = process.env.SEARCH_OUTPUT || 'target/search-api-performance.json'
await mkdir((await import('node:path')).dirname(output), { recursive: true })
await writeFile(output, JSON.stringify(result, null, 2))
console.log(JSON.stringify(result, null, 2))
assert.ok(Object.values(result.cases).every(c => Object.values(c.measurements).every(m => m.errors === 0)), 'Measured request errors recorded')
