import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import UserLayout from '@/layouts/UserLayout.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      component: UserLayout,
      children: [
        { path: 'messages', component: () => import('@/views/MessagesView.vue'), meta: { auth: true, title: '私信' } },
        { path: 'messages/:id', component: () => import('@/views/MessagesView.vue'), meta: { auth: true, title: '私信对话' } },
        { path: 'products', component: () => import('@/views/BrowseView.vue'), meta: { title: '全部商品' } },
        { path: 'products/new', component: () => import('@/views/ProductEditorView.vue'), meta: { auth: true, title: '发布商品' } },
        { path: 'products/:id/edit', component: () => import('@/views/ProductEditorView.vue'), meta: { auth: true, title: '编辑商品' } },
        { path: 'products/:id', component: () => import('@/views/ProductDetailView.vue'), meta: { title: '商品详情' } },
        { path: 'my/products', component: () => import('@/views/MyProductsView.vue'), meta: { auth: true, title: '我的发布' } },
        {
          path: '',
          name: 'home',
          component: () => import('@/views/HomeView.vue'),
          meta: { title: '首页' },
        },
        {
          path: 'login',
          name: 'login',
          component: () => import('@/views/LoginView.vue'),
          meta: { title: '登录' },
        },
        {
          path: 'register',
          name: 'register',
          component: () => import('@/views/RegisterView.vue'),
          meta: { title: '注册' },
        },
        {
          path: 'profile',
          name: 'profile',
          component: () => import('@/views/ProfileView.vue'),
          meta: { auth: true, title: '个人中心' },
        },
        {
          path: ':pathMatch(.*)*',
          component: () => import('@/views/NotFoundView.vue'),
          meta: { title: '页面不存在' },
        },
      ],
    },
    {
      path: '/admin',
      component: () => import('@/layouts/AdminLayout.vue'),
      meta: { auth: true, admin: true },
      children: [
        { path: '', redirect: '/admin/users' },
        { path: 'products', component: () => import('@/views/AdminProductsView.vue'), meta: { title: '商品管理' } },
        { path: 'categories', component: () => import('@/views/AdminCategoriesView.vue'), meta: { title: '商品分类' } },
        {
          path: 'users',
          name: 'admin-users',
          component: () => import('@/views/AdminUsersView.vue'),
          meta: { title: '用户管理' },
        },
        {
          path: 'operation-logs',
          name: 'admin-logs',
          component: () => import('@/views/AdminLogsView.vue'),
          meta: { title: '管理操作日志' },
        },
      ],
    },
  ],
})
router.beforeEach(async (to) => {
  const auth = useAuthStore()
  try {
    await auth.restore()
  } catch {
    /* Keep public pages available if the server is temporarily offline. */
  }
  if (to.meta.auth && !auth.user) return { name: 'login', query: { redirect: to.fullPath } }
  if (to.meta.admin && !auth.isAdmin) return { name: 'profile' }
  document.title = `${to.meta.title || '校园闲置'} · 校园闲置`
})
window.addEventListener('auth-expired', () => {
  if (router.currentRoute.value.meta.auth) {
    router.replace({ name: 'login', query: { redirect: router.currentRoute.value.fullPath } })
  }
})
export default router
