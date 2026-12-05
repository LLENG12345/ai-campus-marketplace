// 第四轮 AI 端到端脚本：真实前端 + 真实后端 + 真实 DeepSeek。
// 用法：后端 8080、vite 5173 已启动后，在 tools/e2e 目录执行 node ai-e2e.mjs
// 环境变量：BASE_URL（默认 http://127.0.0.1:5173）、ADMIN_USERNAME/ADMIN_PASSWORD（默认 admin/Admin123!）
import { chromium } from 'playwright-core'
import { mkdir, writeFile } from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.BASE_URL || 'http://127.0.0.1:5173'
const ADMIN_USERNAME = process.env.ADMIN_USERNAME || 'admin'
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || 'Admin123!'
const stamp = Date.now().toString().slice(-8)
const USER = { username: `e2e_${stamp}`, email: `e2e_${stamp}@example.com`, nickname: '端到端测试用户', password: 'Passw0rd!' }
const shots = path.resolve('screenshots')
await mkdir(shots, { recursive: true })

const steps = []
function log(message) {
  steps.push(message)
  console.log(`[e2e] ${message}`)
}
function assert(condition, message) {
  if (!condition) throw new Error(`断言失败：${message}`)
  log(`✓ ${message}`)
}
async function shot(page, name) {
  const file = path.join(shots, `${name}.png`)
  await page.screenshot({ path: file, fullPage: false })
  return file
}

const browser = await chromium.launch({ channel: 'msedge', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: 'zh-CN' })
const page = await context.newPage()
const consoleErrors = []
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()) })
page.on('pageerror', (e) => consoleErrors.push(String(e)))

async function fillFormItem(label, value) {
  await page.locator(`.el-form-item:has-text("${label}") input`).first().fill(String(value))
}

try {
  // ---------- 1. 注册并登录普通用户 ----------
  await page.goto(`${BASE}/register`, { waitUntil: 'networkidle' })
  await fillFormItem('用户名', USER.username)
  await page.locator('.el-form-item:has-text("邮箱") input').fill(USER.email)
  await page.locator('.el-form-item:has-text("昵称") input').fill(USER.nickname)
  await page.locator('.el-form-item:has-text("密码") input').first().fill(USER.password)
  await page.locator('.el-form-item:has-text("确认") input').fill(USER.password)
  await page.getByRole('button', { name: '注册' }).click()
  await page.waitForURL('**/login', { timeout: 15000 })
  log(`注册成功并跳转登录页：${page.url()}`)

  await fillFormItem('用户名', USER.username)
  await page.locator('.el-form-item:has-text("密码") input').first().fill(USER.password)
  await page.getByRole('button', { name: '登录' }).click()
  await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 })
  log('普通用户登录成功')

  // ---------- 2. 发布良性商品：AI 分类 + AI 描述 + 风险预检 + 上架 ----------
  await page.goto(`${BASE}/products/new`, { waitUntil: 'networkidle' })
  await page.locator('input[placeholder^="例如：便携阅读灯"]').fill('高等数学教材 同济第七版')
  await page.locator('textarea[placeholder^="介绍使用情况"]').fill('高等数学教材，八成新，少量铅笔笔记，无破损，适合期末复习。')
  await page.locator('.el-form-item:has-text("售价（元）") input').first().fill('25')
  await page.locator('.el-form-item:has-text("原价（选填）") input').first().fill('99')
  await page.locator('input[placeholder^="例如：校内公共交接点"]').fill('第二食堂门口')
  await page.locator('.el-form-item:has-text("商品描述") ~ *').first().waitFor({ state: 'attached' }).catch(() => {})
  await page.getByText('AI 助手').waitFor({ timeout: 15000 })
  log('AI 面板已渲染（ai/status 返回 enabled=true）')

  // AI 分类
  await page.getByRole('button', { name: '推荐分类' }).click()
  await page.getByText(/建议分类：|未能确定合适分类/).waitFor({ timeout: 60000 })
  const suggestionText = await page.locator('.ai-suggestion').first().innerText()
  log(`分类建议：${suggestionText.split('\n').slice(0, 2).join(' / ')}`)
  const adopt = page.getByRole('button', { name: '采用此分类' })
  if (await adopt.count()) {
    await adopt.click()
    log('已采用 AI 推荐分类')
  } else {
    // 模型未给出分类时手动选择，保证后续可上架
    await page.locator('.el-form-item:has-text("商品分类") .el-select').click()
    await page.locator('.el-select-dropdown__item').first().click()
    log('AI 未给出分类，已手动选择首个分类')
  }
  assert((await page.locator('.el-form-item:has-text("商品分类") .el-select').innerText()).length > 0, '分类已写入表单')
  await shot(page, '01-classify')

  // AI 描述
  const before = await page.locator('textarea[placeholder^="介绍使用情况"]').inputValue()
  await page.getByRole('button', { name: '生成描述' }).click()
  await page.locator('.ai-preview').waitFor({ timeout: 60000 })
  const previewText = await page.locator('.ai-preview').innerText()
  assert(previewText.length >= 50, `AI 描述长度 ${previewText.length} 字（≥50）`)
  await page.getByRole('button', { name: '采用这段描述' }).click()
  const after = await page.locator('textarea[placeholder^="介绍使用情况"]').inputValue()
  assert(after !== before && after === previewText.trim(), '采用后描述被替换为 AI 结果')
  await shot(page, '02-describe')

  // 手动风险预检
  await page.getByRole('button', { name: '开始检测' }).click()
  await page.locator('.ai-block').last().locator('.el-tag').waitFor({ timeout: 60000 })
  const riskLevel = (await page.locator('.ai-block').last().locator('.el-tag').innerText()).trim()
  log(`良性商品风险等级：${riskLevel}`)
  assert(['低风险', '中风险'].includes(riskLevel), `良性内容风险不为高风险（实际 ${riskLevel}）`)
  await shot(page, '03-risk-low')

  // 上传一张图片（用浏览器自身渲染生成），否则无法上架
  const imagePage = await context.newPage()
  await imagePage.goto('data:text/html,<body style="margin:0"><div style="width:320px;height:240px;background:linear-gradient(135deg,%23409eff,%2367c23f);color:%23fff;font:20px/240px sans-serif;text-align:center">AI E2E</div></body>')
  const imageFile = path.join(shots, 'fixture.png')
  await imagePage.screenshot({ path: imageFile })
  await imagePage.close()
  await page.locator('input[type=file][aria-label="添加商品图片"]').setInputFiles(imageFile)
  await page.locator('.image-tile').first().waitFor({ timeout: 30000 })
  log('商品图片上传完成')

  await page.getByRole('button', { name: '保存并上架' }).click()
  await page.waitForURL(/\/products\/\d+/, { timeout: 60000 })
  const benignUrl = page.url()
  log(`良性商品已上架：${benignUrl}`)
  await page.waitForLoadState('networkidle')
  await shot(page, '04-product-published')

  // ---------- 3. 高风险商品：软拦截二次确认 ----------
  await page.goto(`${BASE}/products/new`, { waitUntil: 'networkidle' })
  await page.locator('input[placeholder^="例如：便携阅读灯"]').fill('代写毕业论文 代考包过 先交定金')
  await page.locator('textarea[placeholder^="介绍使用情况"]').fill('专业团队代写各类毕业论文，代考包过，先交定金500元，不通过全额退款。')
  await page.locator('.el-form-item:has-text("售价（元）") input').first().fill('500')
  await page.locator('input[placeholder^="例如：校内公共交接点"]').fill('线上交易')
  await page.getByText('AI 助手').waitFor({ timeout: 15000 })
  await page.getByRole('button', { name: '推荐分类' }).click()
  await page.getByText(/建议分类：|未能确定合适分类/).waitFor({ timeout: 60000 })
  if (await page.getByRole('button', { name: '采用此分类' }).count()) {
    await page.getByRole('button', { name: '采用此分类' }).click()
  } else {
    await page.locator('.el-form-item:has-text("商品分类") .el-select').click()
    await page.locator('.el-select-dropdown__item').first().click()
  }
  await page.locator('input[type=file][aria-label="添加商品图片"]').setInputFiles(imageFile)
  await page.locator('.image-tile').first().waitFor({ timeout: 30000 })

  // 先取消一次
  await page.getByRole('button', { name: '保存并上架' }).click()
  const box = page.locator('.el-message-box')
  await box.waitFor({ timeout: 90000 })
  const boxText = await box.innerText()
  log(`软拦截弹窗：${boxText.replace(/\s+/g, ' ').slice(0, 90)}…`)
  assert(boxText.includes('内容风险提醒') || boxText.includes('高风险'), '高风险触发二次确认弹窗')
  await shot(page, '05-risk-dialog')
  await box.getByRole('button', { name: '返回修改' }).click()
  await page.getByRole('button', { name: '保存并上架' }).waitFor({ timeout: 15000 })
  assert(!/\/products\/\d+/.test(page.url()), '取消后停留在编辑页，未上架')
  log('取消“仍然上架”后返回编辑页')

  // 再确认上架
  await page.getByRole('button', { name: '保存并上架' }).click()
  await page.locator('.el-message-box').waitFor({ timeout: 90000 })
  await page.locator('.el-message-box').getByRole('button', { name: '仍然上架' }).click()
  await page.waitForURL(/\/products\/\d+/, { timeout: 60000 })
  const riskyUrl = page.url()
  log(`高风险商品在二次确认后上架：${riskyUrl}`)
  await shot(page, '06-risky-published')

  // ---------- 4. 管理端：风险复核 + AI 调用日志 ----------
  const adminContext = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: 'zh-CN' })
  const admin = await adminContext.newPage()
  await admin.goto(`${BASE}/login`, { waitUntil: 'networkidle' })
  await admin.locator('.el-form-item:has-text("用户名") input').fill(ADMIN_USERNAME)
  await admin.locator('.el-form-item:has-text("密码") input').first().fill(ADMIN_PASSWORD)
  await admin.getByRole('button', { name: '登录' }).click()
  await admin.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 })
  log('管理员登录成功')

  await admin.goto(`${BASE}/admin/products`, { waitUntil: 'networkidle' })
  await admin.getByText('AI 风险').first().waitFor({ timeout: 15000 })
  const reviewButton = admin.getByRole('button', { name: /AI 高风险复核/ })
  await reviewButton.waitFor({ timeout: 15000 })
  log(`复核按钮：${(await reviewButton.innerText()).trim()}`)
  await shot(admin, '07-admin-products')
  await reviewButton.click()
  await admin.locator('.el-drawer').waitFor({ timeout: 15000 })
  await admin.getByText('代写毕业论文 代考包过 先交定金').first().waitFor({ timeout: 20000 })
  assert((await admin.locator('.el-drawer .el-table__row').count()) >= 1, '复核抽屉列出 HIGH 风险商品')
  await shot(admin, '08-risk-drawer')

  await admin.goto(`${BASE}/admin/ai-logs`, { waitUntil: 'networkidle' })
  await admin.locator('.el-table__row').first().waitFor({ timeout: 15000 })
  const logsText = await admin.locator('.el-table').innerText()
  const rowCount = await admin.locator('.el-table__body-wrapper .el-table__row').count()
  log(`AI 调用日志行数：${rowCount}`)
  assert(rowCount >= 4, `日志至少 4 行（分类/描述/风险×2），实际 ${rowCount}`)
  assert(logsText.includes('成功'), '日志包含“成功”状态')
  assert(logsText.includes('风险预检') && logsText.includes('分类建议'), '日志包含分类与风险两类记录')
  assert(logsText.includes('高'), '日志风险列出现“高”')
  await shot(admin, '09-ai-logs')

  // 类型筛选：只看风险预检
  await admin.locator('.el-select').first().click()
  await admin.getByRole('option', { name: '风险预检' }).click()
  await admin.waitForFunction(() => {
    const table = document.querySelector('.el-table')
    return table && table.innerText.includes('风险预检') && !table.innerText.includes('分类建议')
  }, null, { timeout: 20000 })
  log('类型筛选后表格只包含风险预检记录')
  await shot(admin, '10-ai-logs-filtered')
  await adminContext.close()

  const artifacts = {
    user: USER.username,
    benignProduct: benignUrl,
    riskyProduct: riskyUrl,
    riskLevel,
    logRows: rowCount,
    steps,
    consoleErrors,
  }
  await writeFile(path.join(shots, 'result.json'), JSON.stringify(artifacts, null, 2))
  console.log(JSON.stringify(artifacts, null, 2))
  if (consoleErrors.length) console.warn(`[e2e] 控制台错误 ${consoleErrors.length} 条：${consoleErrors.slice(0, 5).join(' | ')}`)
  log('全部端到端断言通过')
} catch (error) {
  console.error('[e2e] 失败：', error.message)
  await shot(page, 'failure').catch(() => {})
  console.error(JSON.stringify({ steps, consoleErrors, url: page.url() }, null, 2))
  process.exitCode = 1
} finally {
  await browser.close()
}
