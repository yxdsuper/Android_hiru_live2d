# Hiru Admin

Hiru 管理后台，基于 **Vue 3 + Element Plus**。

## 技术栈

- 框架: Vue 3
- UI: Element Plus
- 路由: Vue Router
- 状态管理: Pinia
- HTTP: Axios
- 构建: Vite

## 开发

```bash
# 安装依赖
npm install

# 启动开发服务器
npm run dev
```

开发服务器启动在 `http://localhost:3000`，API 请求会代理到后端 `http://localhost:8000`。

## 构建

```bash
npm run build
```

产物在 `dist/` 目录，可以直接部署到 Nginx。
