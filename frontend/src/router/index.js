import { createRouter, createWebHistory } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';

const LoginView = () => import('@/views/LoginView.vue');
const ExploreView = () => import('@/views/ExploreView.vue');
const PlayView = () => import('@/views/PlayView.vue');
const ChatView = () => import('@/views/ChatView.vue');
const ListsView = () => import('@/views/ListsView.vue');
const SettingsView = () => import('@/views/SettingsView.vue');
const ProfileView = () => import('@/views/ProfileView.vue');
const MemberProfileView = () => import('@/views/MemberProfileView.vue');
const AdminView = () => import('@/views/AdminView.vue');
const AdminLoginView = () => import('@/views/AdminLoginView.vue');

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/browse' },
    { path: '/login', name: 'login', component: LoginView },
    { path: '/browse', alias: ['/explore'], name: 'explore', component: ExploreView },
    { path: '/member/:id', name: 'member-profile', component: MemberProfileView, meta: { requiresAuth: true } },
    { path: '/play', name: 'play', component: PlayView, meta: { requiresAuth: true } },
    { path: '/chat/:partnerId?', name: 'chat', component: ChatView, meta: { requiresAuth: true } },
    { path: '/lists', name: 'lists', component: ListsView, meta: { requiresAuth: true } },
    { path: '/settings/:section?', name: 'settings', component: SettingsView, meta: { requiresAuth: true } },
    { path: '/profile', name: 'profile', component: ProfileView, meta: { requiresAuth: true } },
    { path: '/admin/login', name: 'admin-login', component: AdminLoginView, meta: { isAdminArea: true } },
    { path: '/admin', name: 'admin', component: AdminView, meta: { requiresAuth: true, requiresAdmin: true, isAdminArea: true } }
  ]
});

router.beforeEach(async (to) => {
  const auth = useAuthStore();
  if (auth.token && !auth.user) {
    await auth.fetchMe();
  }
  if (to.name === 'admin-login') {
    if (auth.isLoggedIn && auth.isAdmin) {
      return { name: 'admin' };
    }
    return;
  }
  if (to.meta.requiresAdmin) {
    if (!auth.isLoggedIn || !auth.isAdmin) {
      return { name: 'admin-login' };
    }
    return;
  }
  if (to.meta.requiresAuth && !auth.isLoggedIn) {
    return { name: 'login', query: to.fullPath && to.fullPath !== '/browse' ? { redirect: to.fullPath } : {} };
  }
  if (to.name === 'login' && auth.isLoggedIn) {
    return auth.isAdmin ? { name: 'admin' }
      : auth.needsFaceVerification ? { name: 'profile', query: { verify: 'required' } }
      : { name: 'explore' };
  }
  if (auth.needsFaceVerification && !['profile', 'settings', 'admin-login'].includes(to.name)) {
    const query = { verify: 'required' };
    if (to.fullPath && to.fullPath !== '/browse' && to.fullPath !== '/') {
      query.redirect = to.fullPath;
    }
    return { name: 'profile', query };
  }
});

export default router;
