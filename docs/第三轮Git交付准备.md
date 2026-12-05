# 第三轮 Git 交付准备（仅建议，本次不执行）

当前原分支feature/round3-search-favorites，第二轮基线HEAD为702dd2265c119cc1f7247d02c3b1f7d1b7e5349c。本轮全部累计修改保留在工作区，未commit、push或合并。最终源码包和累计补丁覆盖搜索收藏、交易、违规管理及本次审查修复，不能只提交最后一批。

## 应进入Git与独立归档

纳入Git：backend/src及测试、004～006、backend/tools、frontend/src及tools、CI配置、README、工作日志、最终交接/接口/状态图/ADR/权限/性能/历史数据说明和精简验证摘要。001～003相对第二轮没有Git差异；001～006与本次审查开始的工作副本逐字节一致。Windows原检出CRLF与Git存储LF存在正常换行规范化差别，不把它表述为工作文件和Git blob原始哈希相等；最终校验分别记录原字节哈希及规范化后内容一致。

不纳入Git：真实配置和任何密码/账号JSON、模型密钥、MySQL数据目录、图片运行存储、node_modules、target、dist、本机运行脚本、日志、JUnit原始XML、大型截图、源码压缩包和验收zip。大型产物位于独立outputs交付目录。现有docs/evidence各批精简JSON/计划记录作为过程证据保留，不新增大型二进制截图或日志。

累计差异敏感扫描确认无真实凭证、个人绝对路径或新增IDE配置；完整源码保留基线原有的通用推荐编辑器文件，不将其误算为本轮新增。完整文件清单、逐文件哈希、扫描结论、Git统计在最终包package-validation.json及changed-files-cumulative.txt中；人工提交前仍应再次审阅。

## 建议提交划分

后端ProductService已经依赖共享交易组件，不能简单按搜索/交易拆开整文件提交而留下无法编译的中间状态。建议三个可审查提交：

1. 后端全部业务、004～006、测试及性能/一致性工具，保持商品/交易/历史/审计依赖完整。message：`feat: complete round 3 search favorites and transactional trades`。
2. 前端搜索收藏、交易、管理、个人入口、异步修复和浏览器回归工具。message：`feat: complete marketplace trade and admin interfaces`。
3. CI及最终规范、性能、P0报告、交接文档和精简证据。message：`docs: finalize round 3 P0 verification and handover`。

以下命令仅供**人工确认后**参考；当前工作区已经包含补丁，不要再次应用累计补丁：

```powershell
git status --short
git diff --check
git diff --stat 702dd2265c119cc1f7247d02c3b1f7d1b7e5349c
git add backend/src backend/tools backend/database/004_favorites_and_search.sql backend/database/005_trades_and_history.sql backend/database/006_trade_history_and_reservation_guards.sql
git diff --cached --check
git diff --cached --stat
git commit -m "feat: complete round 3 search favorites and transactional trades"
git add frontend/src frontend/tools
git diff --cached --check
git commit -m "feat: complete marketplace trade and admin interfaces"
git add .github/workflows/round1.yml README.md docs 工作日志.md
git diff --cached --check
git commit -m "docs: finalize round 3 P0 verification and handover"
git status --short
git push -u origin feature/round3-search-favorites
gh pr create --base main --head feature/round3-search-favorites --title "完成第三轮搜索收藏、完整交易与P0验收" --body-file docs/第三轮PR说明.md
```

执行前按最终清单逐项核对暂存内容，不能盲目git add .，不能直接推送main。远端main若发生变化，先另行审查再决定同步方案，不在当前未提交工作区直接pull/rebase覆盖成果。PR创建后必须实际等待远端CI结果，不能把本地通过写成远端通过；本次没有执行上述commit/push/PR命令。
