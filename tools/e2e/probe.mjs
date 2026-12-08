import { chromium } from 'playwright-core'

const browser = await chromium.launch({ channel: 'msedge', headless: true })
const page = await browser.newPage()
await page.goto('https://example.com', { waitUntil: 'domcontentloaded' })
console.log('title=' + (await page.title()))
await browser.close()
