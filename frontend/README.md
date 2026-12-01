# 校园闲置前端

Vue 3 + JavaScript + Vite + Vue Router + Pinia + Axios + Element Plus。使用项目要求的 Node.js 版本，安装与启动：

```powershell
npm ci
npm run dev
```

访问 `http://127.0.0.1:5173`，`/api` 由 Vite 代理到 `http://127.0.0.1:8080`；后端与数据库须按根目录 README 启动。构建使用 `npm run build`。

页面与公共能力详见 [第一轮交接与验收](../docs/第一轮交接与验收.md)。API 不使用 Mock，身份保存在服务端 Session；不要用 localStorage 模拟用户或自行保存角色作为授权依据。新增接口复用 `src/api/http.js`，页面复用 `src/layouts/`。
