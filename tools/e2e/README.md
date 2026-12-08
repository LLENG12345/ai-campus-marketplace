# 第四轮 AI 浏览器端到端测试

用本机 Edge（playwright-core，无需下载浏览器）驱动真实前端 + 真实后端 + 真实 DeepSeek，覆盖 P5～P8 的用户可见行为。

## 前置条件

1. MySQL 8.4 跑在 `127.0.0.1:3317`，`marketplace_db` 已执行 `backend/database/001`～`008`。
2. 后端已启动（8080），`backend/config/application-local.properties` 里填了 DeepSeek 密钥并 `app.ai.enabled=true`，且开启管理员引导：
   `ADMIN_BOOTSTRAP_ENABLED=true ADMIN_USERNAME=admin ADMIN_PASSWORD=Admin123!`。
3. 前端 dev server 已启动（5173，`/api` 代理到 8080）。
4. 依赖：`npm install`（本目录只有 `playwright-core`）。

## 运行

```powershell
cd marketplace/tools/e2e
$env:PATH="D:\;"+$env:PATH        # 本机 node 在 D:\node.exe
node ai-e2e.mjs
```

可用环境变量：`BASE_URL`（默认 `http://127.0.0.1:5173`）、`ADMIN_USERNAME`、`ADMIN_PASSWORD`。

## 覆盖与断言

1. 注册新用户并登录。
2. 发布良性商品：AI 面板出现（`ai/status` enabled）→ 推荐分类并采用 → 生成描述预览并采用（断言文本替换、长度 ≥50）→ 手动风险预检为低/中风险 → 上传图片 → 上架成功跳转商品页。
3. 发布高风险商品：保存并上架时出现「内容风险提醒」二次确认 → 取消留在编辑页 → 再次确认「仍然上架」成功上架。
4. 管理端：`/admin/products` 出现「AI 风险」列，复核抽屉「AI 高风险复核(N)」列出该 HIGH 商品；`/admin/ai-logs` 至少 4 行且按类型筛选生效。
5. 截图与 `screenshots/result.json` 作为证据（脚本失败时会额外保存 `failure.png`）。

## 说明

- 脚本用真实 DeepSeek 调用（每次约 3 次），会产生少量费用；如需离线可把后端 `APP_AI_PROVIDER` 切到 `mock`，但断言中“高风险内容”依赖模型判断，建议保留真实调用。
- 新建商品上架时前端先创建草稿、再以 `productId` 调用风险预检，因此取消二次确认会留下一条草稿商品（不进入在售列表），便于管理端复核到 HIGH 记录。
