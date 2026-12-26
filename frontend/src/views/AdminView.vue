<script setup>
import { ref, computed, onMounted, watch } from 'vue';
import { useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { HOMETOWN_COUNTRIES } from '@/constants/countries';
import MemberPhoto from '@/components/MemberPhoto.vue';
import MessageRulesForm from '@/components/MessageRulesForm.vue';
import http from '@/api/http';
import {
  LayoutDashboard,
  Users,
  Images,
  ScanFace,
  ShieldAlert,
  Megaphone,
  CreditCard,
  ClipboardList,
  Sliders,
  ShieldCheck,
  Crown,
  BadgeCheck,
  Ban,
  CheckCircle,
  RotateCcw,
  RefreshCw,
  Search,
  LogOut,
  ExternalLink,
  Trash2,
  Menu,
  X,
  ChevronLeft,
  ChevronRight,
  DollarSign,
  AlertTriangle,
  Download,
  KeyRound,
  Zap,
  Eye,
  MessageSquareWarning,
  MessagesSquare,
  UserPlus,
  Lock,
  Send,
  Plus,
  Pencil,
  Activity
} from 'lucide-vue-next';

const router = useRouter();
const auth = useAuthStore();
const ui = useUiStore();

const activeSection = ref('overview');
const mobileNavOpen = ref(false);

// Loading flags
const loadingDashboard = ref(false);
const loadingUsers = ref(false);
const loadingMedia = ref(false);
const loadingVerifications = ref(false);
const loadingRiskMsgs = ref(false);
const loadingComms = ref(false);
const loadingSubs = ref(false);
const loadingAudit = ref(false);
const loadingAdmins = ref(false);
const busyId = ref(null);

// Overview & Rules
const dashboard = ref(null);
const ruleForm = ref({
  freeSafeRounds: 5,
  freePhotoLimit: 3,
  vipPhotoLimit: 50,
  customRiskKeywords: '',
  requireFaceVerification: true,
  faceVerificationGraceHours: 24
});

// Users CRM + Bulk Selection + Create Modal + Slide-over Detail/Edit Drawer
const userFilters = ref({
  keyword: '',
  status: 'ALL',
  tier: 'ALL',
  verified: 'ALL',
  gender: 'ALL',
  city: 'ALL',
  page: 0,
  size: 12
});
const userPage = ref({ content: [], page: 0, size: 12, totalElements: 0, totalPages: 0 });
const selectedUserIds = ref([]);
const createModalOpen = ref(false);
const createForm = ref({
  email: '',
  username: '',
  nickname: '',
  password: '',
  gender: 'FEMALE',
  identityTag: 'LOCAL',
  city: 'Ho Chi Minh City',
  hometownCity: '越南',
  birthDate: '1997-06-15',
  bio: '',
  isVip: false,
  faceVerified: false
});

const inspectedUser = ref(null);
const loadingUserDetail = ref(false);
const editingProfile = ref(false);
const editProfileForm = ref({});
const vipGrantDays = ref(30);
const resetPwdInput = ref('');

// Media Moderation
const mediaFilters = ref({ mediaType: 'ALL', status: 'ALL', page: 0, size: 16 });
const mediaPage = ref({ content: [], page: 0, size: 16, totalElements: 0, totalPages: 0 });

// Biometric Verification Logs
const verificationLogs = ref([]);

// Trust & Safety (Reports + Risk Messages + Full Conversation Viewer)
const safetyTab = ref('reports');
const reportFilter = ref('OPEN');
const riskMsgScope = ref('RISK_ONLY');
const riskMsgKeyword = ref('');
const riskMessages = ref([]);
const inspectedConv = ref(null);
const loadingConv = ref(false);

// Announcements & Broadcast Messaging
const announcements = ref([]);
const annForm = ref({ title: '', content: '', level: 'INFO', active: true });
const broadcastForm = ref({ audience: 'ALL', city: 'Ho Chi Minh City', targetUserId: '', content: '' });
const sendingBroadcast = ref(false);

// Finance (Subscriptions + Payment Transactions)
const financeTab = ref('subscriptions');
const subscriptionsData = ref({ totalRevenueUsd: 0, count: 0, items: [], transactions: [] });

// Audit Logs
const auditKeyword = ref('');
const auditLogs = ref([]);

// Admin Staff & Security
const adminList = ref([]);
const newAdminForm = ref({ email: '', nickname: '', password: '' });
const ownPwdForm = ref({ currentPassword: '', newPassword: '' });

const navItems = computed(() => [
  { id: 'overview', label: '数据概览', icon: LayoutDashboard },
  { id: 'users', label: '会员管理', icon: Users, badge: dashboard.value?.metrics?.totalMembers },
  { id: 'media', label: '相册与视频审核', icon: Images, badge: dashboard.value?.metrics?.totalPhotos },
  { id: 'verifications', label: '活体实名记录', icon: ScanFace, badge: dashboard.value?.metrics?.verifiedProfiles },
  {
    id: 'safety',
    label: '举报与私信风控',
    icon: ShieldAlert,
    badge: (dashboard.value?.metrics?.openReports || 0) + (dashboard.value?.metrics?.riskMessages || 0),
    danger: (dashboard.value?.metrics?.openReports || 0) > 0
  },
  { id: 'comms', label: '公告与群发通知', icon: Megaphone, badge: dashboard.value?.metrics?.activeAnnouncements },
  { id: 'finance', label: '财务与订单', icon: CreditCard, badge: dashboard.value?.metrics?.totalSubscriptions },
  { id: 'audit', label: '操作审计日志', icon: ClipboardList },
  { id: 'settings', label: '规则与管理员', icon: Sliders }
]);

const sectionTitle = computed(() => navItems.value.find((i) => i.id === activeSection.value)?.label || '数据概览');

const filteredReports = computed(() => {
  const list = dashboard.value?.reports || [];
  if (reportFilter.value === 'OPEN') return list.filter((r) => r.status === 'OPEN');
  if (reportFilter.value === 'RESOLVED') return list.filter((r) => r.status !== 'OPEN');
  return list;
});

const trendMax = computed(() => {
  const list = dashboard.value?.trend7d || [];
  let max = 1;
  for (const item of list) {
    max = Math.max(max, Number(item.registrations || 0), Number(item.messages || 0));
  }
  return max;
});

const allCurrentUsersSelected = computed(() =>
  userPage.value.content.length > 0 &&
  userPage.value.content.every((u) => selectedUserIds.value.includes(u.id))
);

function toggleSelectAllUsers() {
  if (allCurrentUsersSelected.value) {
    selectedUserIds.value = [];
  } else {
    selectedUserIds.value = userPage.value.content.map((u) => u.id);
  }
}

function toggleSelectUser(id) {
  if (selectedUserIds.value.includes(id)) {
    selectedUserIds.value = selectedUserIds.value.filter((x) => x !== id);
  } else {
    selectedUserIds.value = [...selectedUserIds.value, id];
  }
}

function formatDateTime(val) {
  if (!val) return '-';
  const d = new Date(val);
  if (Number.isNaN(d.getTime())) return String(val).slice(0, 16).replace('T', ' ');
  return d.toISOString().slice(0, 16).replace('T', ' ');
}

function formatUsd(val) {
  return `$${Number(val || 0).toFixed(2)}`;
}

function pct(count, total) {
  if (!total) return 0;
  return Math.min(100, Math.round((Number(count || 0) / Number(total)) * 100));
}

function exportCsv(filename, headers, rows) {
  const escape = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const lines = [headers.map(escape).join(','), ...rows.map((r) => r.map(escape).join(','))];
  const blob = new Blob(['\uFEFF' + lines.join('\n')], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

function exportUsersCsv() {
  exportCsv(
    `vietfriendly-members-${new Date().toISOString().slice(0, 10)}.csv`,
    ['ID', '邮箱', '用户名', '昵称', '性别', '城市', '户籍国家', '等级', '蓝标', '状态', '注册时间'],
    userPage.value.content.map((u) => [
      u.id, u.email, u.username, u.nickname, u.gender, u.city, u.hometownCity || '',
      u.isVip ? 'VIP' : 'FREE', u.faceVerified ? '是' : '否', u.status, formatDateTime(u.createdAt)
    ])
  );
}

function exportOrdersCsv() {
  exportCsv(
    `vietfriendly-orders-${new Date().toISOString().slice(0, 10)}.csv`,
    ['订单号', '会员昵称', '邮箱', '套餐', '渠道', '金额(USD)', '状态', '开始时间', '结束时间'],
    subscriptionsData.value.items.map((s) => [
      s.id, s.nickname, s.email, s.planId, s.channel, s.amountUsd, s.status,
      formatDateTime(s.startsAt), formatDateTime(s.endsAt)
    ])
  );
}

function exportAuditCsv() {
  exportCsv(
    `vietfriendly-audit-${new Date().toISOString().slice(0, 10)}.csv`,
    ['ID', '操作管理员', '操作类型', '对象类型', '对象ID', '摘要', '时间'],
    auditLogs.value.map((l) => [l.id, l.adminEmail, l.actionType, l.targetType, l.targetId || '', l.summary, formatDateTime(l.createdAt)])
  );
}

// --- Data Loaders ---
async function loadDashboard() {
  loadingDashboard.value = true;
  try {
    const data = await http.get('/admin/dashboard');
    dashboard.value = data;
    ruleForm.value = {
      freeSafeRounds: data.rules.freeSafeRounds ?? 5,
      freePhotoLimit: data.rules.freePhotoLimit ?? 3,
      vipPhotoLimit: data.rules.vipPhotoLimit ?? 50,
      customRiskKeywords: data.rules.customRiskKeywords ?? '',
      requireFaceVerification: data.rules.requireFaceVerification !== false,
      faceVerificationGraceHours: data.rules.faceVerificationGraceHours ?? 24
    };
  } catch (err) {
    ui.notify(err.message || '加载管理看板失败', 'error');
  } finally {
    loadingDashboard.value = false;
  }
}

async function loadUsers(resetPage = false) {
  if (resetPage) userFilters.value.page = 0;
  selectedUserIds.value = [];
  loadingUsers.value = true;
  try {
    userPage.value = await http.get('/admin/users', {
      params: {
        keyword: userFilters.value.keyword || undefined,
        status: userFilters.value.status,
        tier: userFilters.value.tier,
        verified: userFilters.value.verified,
        gender: userFilters.value.gender,
        city: userFilters.value.city,
        page: userFilters.value.page,
        size: userFilters.value.size
      }
    });
  } catch (err) {
    ui.notify(err.message || '加载会员列表失败', 'error');
  } finally {
    loadingUsers.value = false;
  }
}

async function openUserInspector(userId) {
  loadingUserDetail.value = true;
  editingProfile.value = false;
  resetPwdInput.value = '';
  try {
    const detail = await http.get(`/admin/users/${userId}`);
    inspectedUser.value = detail;
    editProfileForm.value = {
      nickname: detail.nickname || '',
      city: detail.city || 'Ho Chi Minh City',
      district: detail.district || '',
      hometownCity: detail.hometownCity || '中国',
      gender: detail.gender || 'MALE',
      seeking: detail.seeking || 'FEMALE',
      identityTag: detail.identityTag || 'LOCAL',
      occupation: detail.occupation || '',
      bio: detail.bio || ''
    };
  } catch (err) {
    ui.notify(err.message || '加载会员详情失败', 'error');
  } finally {
    loadingUserDetail.value = false;
  }
}

async function saveEditedProfile() {
  if (!inspectedUser.value) return;
  busyId.value = inspectedUser.value.id;
  try {
    const updated = await http.put(`/admin/users/${inspectedUser.value.id}`, editProfileForm.value);
    inspectedUser.value = updated;
    editingProfile.value = false;
    ui.notify('会员基础资料已更新', 'success');
    await loadUsers();
  } catch (err) {
    ui.notify(err.message || '资料更新失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function submitCreateMember() {
  try {
    await http.post('/admin/users', createForm.value);
    ui.notify(`已成功新建会员 ${createForm.value.nickname || createForm.value.username}`, 'success');
    createModalOpen.value = false;
    createForm.value = {
      email: '', username: '', nickname: '', password: '',
      gender: 'FEMALE', identityTag: 'LOCAL', city: 'Ho Chi Minh City',
      hometownCity: '越南', birthDate: '1997-06-15', bio: '', isVip: false, faceVerified: false
    };
    await Promise.all([loadUsers(true), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '创建会员失败', 'error');
  }
}

async function runBatchAction(action) {
  if (!selectedUserIds.value.length) return;
  const labelMap = {
    BAN: '批量封禁',
    UNBAN: '批量解封',
    GRANT_VIP_30: '批量赠送 30 天 VIP',
    DELETE: '批量彻底删除'
  };
  if (!window.confirm(`确认对已勾选的 ${selectedUserIds.value.length} 位会员执行「${labelMap[action]}」？`)) return;
  try {
    const res = await http.post('/admin/users/batch', { action, userIds: selectedUserIds.value });
    ui.notify(`批量操作完成，共影响 ${res.affected} 位会员`, 'success');
    selectedUserIds.value = [];
    await Promise.all([loadUsers(), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '批量操作失败', 'error');
  }
}

async function loadMedia(resetPage = false) {
  if (resetPage) mediaFilters.value.page = 0;
  loadingMedia.value = true;
  try {
    mediaPage.value = await http.get('/admin/media', { params: mediaFilters.value });
  } catch (err) {
    ui.notify(err.message || '加载媒体列表失败', 'error');
  } finally {
    loadingMedia.value = false;
  }
}

async function loadVerifications() {
  loadingVerifications.value = true;
  try {
    verificationLogs.value = await http.get('/admin/verifications');
  } catch (err) {
    ui.notify(err.message || '加载实名记录失败', 'error');
  } finally {
    loadingVerifications.value = false;
  }
}

async function loadRiskMessages() {
  loadingRiskMsgs.value = true;
  try {
    riskMessages.value = await http.get('/admin/risk-messages', {
      params: { scope: riskMsgScope.value, keyword: riskMsgKeyword.value || undefined }
    });
  } catch (err) {
    ui.notify(err.message || '加载风控私信失败', 'error');
  } finally {
    loadingRiskMsgs.value = false;
  }
}

async function openConversationModal(conversationId) {
  loadingConv.value = true;
  inspectedConv.value = { conversationId, messages: [] };
  try {
    inspectedConv.value = await http.get(`/admin/conversations/${conversationId}/messages`);
  } catch (err) {
    ui.notify(err.message || '加载完整会话失败', 'error');
    inspectedConv.value = null;
  } finally {
    loadingConv.value = false;
  }
}

async function loadAnnouncements() {
  loadingComms.value = true;
  try {
    announcements.value = await http.get('/admin/announcements');
  } catch (err) {
    ui.notify(err.message || '加载公告失败', 'error');
  } finally {
    loadingComms.value = false;
  }
}

async function createAnnouncement() {
  try {
    await http.post('/admin/announcements', annForm.value);
    ui.notify('平台公告已发布并同步到前台首页', 'success');
    annForm.value = { title: '', content: '', level: 'INFO', active: true };
    await Promise.all([loadAnnouncements(), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '发布公告失败', 'error');
  }
}

async function toggleAnnouncement(ann) {
  try {
    await http.put(`/admin/announcements/${ann.id}`, { active: !ann.active });
    ui.notify(!ann.active ? '公告已上线展示' : '公告已下线', 'success');
    await Promise.all([loadAnnouncements(), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  }
}

async function deleteAnnouncement(id) {
  if (!window.confirm('确认删除该公告？')) return;
  try {
    await http.delete(`/admin/announcements/${id}`);
    ui.notify('公告已删除', 'info');
    await Promise.all([loadAnnouncements(), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '删除失败', 'error');
  }
}

async function sendBroadcast() {
  if (!broadcastForm.value.content.trim()) return;
  if (!window.confirm('确认向目标人群发送官方站内私信？')) return;
  sendingBroadcast.value = true;
  try {
    const res = await http.post('/admin/broadcast-message', broadcastForm.value);
    ui.notify(`官方私信发送成功，已直达 ${res.delivered} 位用户的收件箱！`, 'success');
    broadcastForm.value.content = '';
    await loadDashboard();
  } catch (err) {
    ui.notify(err.message || '群发失败', 'error');
  } finally {
    sendingBroadcast.value = false;
  }
}

async function loadFinance() {
  loadingSubs.value = true;
  try {
    subscriptionsData.value = await http.get('/admin/subscriptions');
  } catch (err) {
    ui.notify(err.message || '加载财务数据失败', 'error');
  } finally {
    loadingSubs.value = false;
  }
}

async function loadAuditLogs() {
  loadingAudit.value = true;
  try {
    auditLogs.value = await http.get('/admin/audit-logs', {
      params: { keyword: auditKeyword.value || undefined }
    });
  } catch (err) {
    ui.notify(err.message || '加载审计日志失败', 'error');
  } finally {
    loadingAudit.value = false;
  }
}

async function loadAdmins() {
  loadingAdmins.value = true;
  try {
    adminList.value = await http.get('/admin/admins');
  } catch (err) {
    ui.notify(err.message || '加载管理员列表失败', 'error');
  } finally {
    loadingAdmins.value = false;
  }
}

async function refreshCurrent() {
  await loadDashboard();
  if (activeSection.value === 'users') await loadUsers();
  else if (activeSection.value === 'media') await loadMedia();
  else if (activeSection.value === 'verifications') await loadVerifications();
  else if (activeSection.value === 'safety' && safetyTab.value === 'messages') await loadRiskMessages();
  else if (activeSection.value === 'comms') await loadAnnouncements();
  else if (activeSection.value === 'finance') await loadFinance();
  else if (activeSection.value === 'audit') await loadAuditLogs();
  else if (activeSection.value === 'settings') await loadAdmins();
}

function selectSection(id) {
  activeSection.value = id;
  mobileNavOpen.value = false;
}

// --- Governance Mutations ---
async function toggleBan(userId, currentStatus, label = '') {
  const isBanned = currentStatus === 'BANNED';
  if (!window.confirm(isBanned ? `确认解封账号 ${label || '#' + userId}？` : `确认封禁账号 ${label || '#' + userId}？`)) return;
  busyId.value = userId;
  try {
    await http.post(`/admin/users/${userId}/${isBanned ? 'unban' : 'ban'}`);
    ui.notify(isBanned ? '账号已解封' : '账号已封禁', 'success');
    await Promise.all([loadDashboard(), activeSection.value === 'users' ? loadUsers() : Promise.resolve()]);
    if (inspectedUser.value?.id === userId) await openUserInspector(userId);
    if (activeSection.value === 'safety' && safetyTab.value === 'messages') await loadRiskMessages();
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function setVip(userId, days, label = '') {
  if (!window.confirm(days <= 0 ? `确认将 ${label} 降级为免费会员？` : `确认为 ${label} 开通/延长 ${days} 天 VIP？`)) return;
  busyId.value = userId;
  try {
    await http.post(`/admin/users/${userId}/vip`, { days });
    ui.notify(days <= 0 ? '已调整为免费会员' : `已成功发放 ${days} 天 VIP`, 'success');
    await Promise.all([loadDashboard(), loadUsers()]);
    if (inspectedUser.value?.id === userId) await openUserInspector(userId);
  } catch (err) {
    ui.notify(err.message || 'VIP 调整失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function grantBoost(userId, minutes) {
  busyId.value = userId;
  try {
    await http.post(`/admin/users/${userId}/boost`, { minutes });
    ui.notify(minutes > 0 ? `已赠送 ${Math.round(minutes / 60)} 小时主页置顶曝光` : '已取消置顶', 'success');
    await loadUsers();
    if (inspectedUser.value?.id === userId) await openUserInspector(userId);
  } catch (err) {
    ui.notify(err.message || '置顶设置失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function toggleVerify(userId, nextVerified) {
  busyId.value = userId;
  try {
    await http.post(`/admin/users/${userId}/verify`, { verified: nextVerified });
    ui.notify(nextVerified ? '已点亮蓝标实名认证' : '已撤销蓝标认证', 'success');
    await loadDashboard();
    if (activeSection.value === 'users') await loadUsers();
    if (activeSection.value === 'verifications') await loadVerifications();
    if (inspectedUser.value?.id === userId) await openUserInspector(userId);
  } catch (err) {
    ui.notify(err.message || '蓝标状态更新失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function resetUserPassword(userId) {
  if (resetPwdInput.value.trim().length < 6) {
    ui.notify('新密码长度至少 6 位', 'error');
    return;
  }
  if (!window.confirm(`确认重置账号 #${userId} 的登录密码？`)) return;
  busyId.value = userId;
  try {
    await http.post(`/admin/users/${userId}/reset-password`, { newPassword: resetPwdInput.value.trim() });
    resetPwdInput.value = '';
    ui.notify('用户密码已重置生效', 'success');
  } catch (err) {
    ui.notify(err.message || '重置密码失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function deleteUserRow(row) {
  if (!window.confirm(`高危操作：确认彻底删除账号 #${row.id} ${row.nickname} (${row.email}) 及所有照片与聊天记录？`)) return;
  busyId.value = row.id;
  try {
    await http.delete(`/admin/users/${row.id}`);
    ui.notify(`已彻底删除账号 #${row.id}`, 'success');
    if (inspectedUser.value?.id === row.id) inspectedUser.value = null;
    await Promise.all([loadDashboard(), loadUsers()]);
  } catch (err) {
    ui.notify(err.message || '删除失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function moderatePhoto(photoId, status) {
  busyId.value = photoId;
  try {
    await http.post(`/admin/media/${photoId}/moderate`, { status });
    ui.notify(status === 'APPROVED' ? '已审核通过' : '已标记驳回', 'success');
    await loadMedia();
  } catch (err) {
    ui.notify(err.message || '审核失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function deletePhoto(photoId) {
  if (!window.confirm('确认强制下架并删除这张图片/视频？（如为第一展示将自动切图并撤销蓝标）')) return;
  busyId.value = photoId;
  try {
    await http.delete(`/admin/media/${photoId}`);
    ui.notify('违规媒体已下架删除', 'success');
    await Promise.all([loadMedia(), loadDashboard()]);
    if (inspectedUser.value) await openUserInspector(inspectedUser.value.id);
  } catch (err) {
    ui.notify(err.message || '下架失败', 'error');
  } finally {
    busyId.value = null;
  }
}

async function resolveReport(reportId, action) {
  if (action === 'BAN' && !window.confirm('确认封禁该高危账号并关闭这条举报工单？')) return;
  try {
    await http.post(`/admin/reports/${reportId}/resolve`, { action });
    ui.notify(action === 'BAN' ? '已封禁该高危账号并结案' : '已驳回工单', 'success');
    await loadDashboard();
  } catch (err) {
    ui.notify(err.message || '处理工单失败', 'error');
  }
}

async function deleteRiskMessage(messageId) {
  if (!window.confirm('确认彻底删除这条违规私信记录？')) return;
  try {
    await http.delete(`/admin/messages/${messageId}`);
    ui.notify('违规消息已删除', 'success');
    await Promise.all([loadRiskMessages(), loadDashboard()]);
  } catch (err) {
    ui.notify(err.message || '删除消息失败', 'error');
  }
}

async function saveRules() {
  try {
    await http.put('/admin/rules', ruleForm.value);
    ui.notify('相册与风控设置已保存', 'success');
    await loadDashboard();
  } catch (err) {
    ui.notify(err.message || '保存规则失败', 'error');
  }
}

async function createSubAdmin() {
  try {
    await http.post('/admin/admins', newAdminForm.value);
    ui.notify(`子管理员 ${newAdminForm.value.email} 创建成功`, 'success');
    newAdminForm.value = { email: '', nickname: '', password: '' };
    await loadAdmins();
  } catch (err) {
    ui.notify(err.message || '创建管理员失败', 'error');
  }
}

async function toggleAdminStatus(a) {
  if (!window.confirm(a.status === 'ACTIVE' ? `确认停用子管理员 ${a.email}？` : `确认恢复启用子管理员 ${a.email}？`)) return;
  try {
    await http.post(`/admin/admins/${a.id}/toggle-status`);
    ui.notify('管理员状态已更新', 'success');
    await loadAdmins();
  } catch (err) {
    ui.notify(err.message || '更新失败', 'error');
  }
}

async function deleteAdminRow(a) {
  if (!window.confirm(`确认删除子管理员 ${a.email}？`)) return;
  try {
    await http.delete(`/admin/admins/${a.id}`);
    ui.notify('已删除子管理员', 'info');
    await loadAdmins();
  } catch (err) {
    ui.notify(err.message || '删除失败', 'error');
  }
}

async function changeOwnPassword() {
  try {
    await http.post('/admin/change-password', ownPwdForm.value);
    ownPwdForm.value = { currentPassword: '', newPassword: '' };
    ui.notify('管理员密码已更新，下次请使用新密码登录', 'success');
  } catch (err) {
    ui.notify(err.message || '修改密码失败', 'error');
  }
}

function logoutAdmin() {
  auth.logout();
  router.replace('/admin/login');
}

watch(activeSection, (sec) => {
  if (sec === 'users' && !userPage.value.content.length) loadUsers();
  if (sec === 'media' && !mediaPage.value.content.length) loadMedia();
  if (sec === 'verifications') loadVerifications();
  if (sec === 'safety' && safetyTab.value === 'messages') loadRiskMessages();
  if (sec === 'comms') loadAnnouncements();
  if (sec === 'finance') loadFinance();
  if (sec === 'audit') loadAuditLogs();
  if (sec === 'settings') loadAdmins();
});

watch(safetyTab, (tab) => {
  if (tab === 'messages') loadRiskMessages();
});

onMounted(loadDashboard);
</script>

<template>
  <div class="min-h-screen bg-slate-100 text-slate-900 flex">
    <div v-if="mobileNavOpen" @click="mobileNavOpen = false" class="fixed inset-0 z-40 bg-slate-950/60 lg:hidden"></div>

    <!-- Left Enterprise Dark Sidebar -->
    <aside
      class="fixed lg:sticky top-0 left-0 z-50 h-screen w-64 bg-slate-950 text-slate-200 flex flex-col border-r border-slate-800 transition-transform duration-200 shrink-0"
      :class="mobileNavOpen ? 'translate-x-0' : '-translate-x-full lg:translate-x-0'"
    >
      <div class="h-16 px-5 border-b border-slate-800 flex items-center justify-between">
        <div class="flex items-center gap-2.5 min-w-0">
          <div class="w-8 h-8 rounded-lg bg-indigo-600 text-white grid place-items-center shrink-0">
            <ShieldCheck class="w-4 h-4" />
          </div>
          <div class="min-w-0">
            <div class="text-sm font-extrabold text-white truncate">VietFriendly</div>
            <div class="text-[10px] font-semibold text-indigo-300 uppercase tracking-wider">Enterprise Admin</div>
          </div>
        </div>
        <button @click="mobileNavOpen = false" class="lg:hidden p-1 text-slate-400 hover:text-white">
          <X class="w-5 h-5" />
        </button>
      </div>

      <nav class="flex-1 p-3 space-y-1 overflow-y-auto">
        <div class="px-3 pt-2 pb-1 text-[10px] font-bold uppercase tracking-wider text-slate-500">运营与风控中心</div>
        <button
          v-for="item in navItems"
          :key="item.id"
          type="button"
          @click="selectSection(item.id)"
          class="w-full flex items-center justify-between gap-2 px-3 py-2.5 rounded-xl text-sm font-semibold transition"
          :class="activeSection === item.id
            ? 'bg-indigo-600 text-white shadow-sm'
            : 'text-slate-300 hover:bg-slate-900 hover:text-white'"
        >
          <span class="flex items-center gap-2.5 min-w-0">
            <component :is="item.icon" class="w-4 h-4 shrink-0" />
            <span class="truncate">{{ item.label }}</span>
          </span>
          <span
            v-if="item.badge !== undefined && item.badge !== null"
            class="px-2 py-0.5 rounded-full text-[11px] font-bold"
            :class="item.danger
              ? 'bg-rose-500 text-white'
              : (activeSection === item.id ? 'bg-indigo-500 text-white' : 'bg-slate-800 text-slate-300')"
          >
            {{ item.badge }}
          </span>
        </button>
      </nav>

      <div class="p-3 border-t border-slate-800 space-y-2">
        <a href="/browse" target="_blank" rel="noopener" class="w-full flex items-center justify-between px-3 py-2 rounded-xl text-xs font-semibold text-slate-300 hover:bg-slate-900 hover:text-white transition">
          <span>打开前台用户站</span><ExternalLink class="w-3.5 h-3.5" />
        </a>
        <div class="px-3 py-2 rounded-xl bg-slate-900 border border-slate-800 flex items-center justify-between gap-2">
          <div class="min-w-0">
            <div class="text-xs font-bold text-white truncate">{{ auth.user?.nickname || 'Admin' }}</div>
            <div class="text-[11px] text-slate-400 truncate">{{ auth.user?.email }}</div>
          </div>
          <button type="button" @click="logoutAdmin" title="安全退出管理后台" class="p-1.5 rounded-lg text-slate-400 hover:text-rose-400 hover:bg-slate-800 transition shrink-0">
            <LogOut class="w-4 h-4" />
          </button>
        </div>
      </div>
    </aside>

    <!-- Main Right Workspace -->
    <div class="flex-1 min-w-0 flex flex-col">
      <header class="sticky top-0 z-30 h-16 bg-white border-b border-slate-200 px-4 sm:px-6 flex items-center justify-between gap-3">
        <div class="flex items-center gap-3 min-w-0">
          <button type="button" @click="mobileNavOpen = true" aria-label="打开菜单" class="lg:hidden p-2 -ml-2 rounded-lg text-slate-600 hover:bg-slate-100">
            <Menu class="w-5 h-5" />
          </button>
          <div class="min-w-0">
            <div class="text-[11px] font-semibold text-slate-400">管理后台 / {{ sectionTitle }}</div>
            <h1 class="text-base sm:text-lg font-extrabold text-slate-900 truncate">{{ sectionTitle }}</h1>
          </div>
        </div>
        <button type="button" @click="refreshCurrent" class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700">
          <RefreshCw class="w-3.5 h-3.5" :class="{ 'animate-spin': loadingDashboard || loadingUsers || loadingMedia || loadingAudit }" />
          刷新数据
        </button>
      </header>

      <main class="flex-1 p-4 sm:p-6 max-w-7xl w-full mx-auto space-y-6">
        <div v-if="!dashboard && loadingDashboard" class="bg-white rounded-2xl border border-slate-200 p-16 text-center text-sm text-slate-500">
          正在加载控制台数据…
        </div>

        <!-- ==================== 1. OVERVIEW ==================== -->
        <template v-else-if="activeSection === 'overview' && dashboard">
          <div class="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <div class="bg-white p-4 sm:p-5 rounded-2xl border border-slate-200">
              <div class="flex items-center justify-between text-xs font-semibold text-slate-500"><span>注册会员总数</span><Users class="w-4 h-4 text-indigo-500" /></div>
              <div class="text-2xl font-extrabold text-slate-900 mt-2">{{ dashboard.metrics.totalMembers }}</div>
              <div class="text-[11px] text-emerald-600 font-semibold mt-1">24h 新增 +{{ dashboard.metrics.newToday || 0 }} · 在线 {{ dashboard.metrics.onlineNow || 0 }}</div>
            </div>
            <div class="bg-white p-4 sm:p-5 rounded-2xl border border-slate-200">
              <div class="flex items-center justify-between text-xs font-semibold text-slate-500"><span>有效 VIP 会员</span><Crown class="w-4 h-4 text-amber-500" /></div>
              <div class="text-2xl font-extrabold text-amber-600 mt-2">{{ dashboard.metrics.vipMembers }}</div>
              <div class="text-[11px] text-slate-400 mt-1">付费转化 {{ dashboard.metrics.paywallConversions }} 单 · 蓝标 {{ dashboard.metrics.verifiedProfiles }} 人</div>
            </div>
            <div class="bg-white p-4 sm:p-5 rounded-2xl border border-slate-200">
              <div class="flex items-center justify-between text-xs font-semibold text-slate-500"><span>累计订单营收</span><DollarSign class="w-4 h-4 text-emerald-500" /></div>
              <div class="text-2xl font-extrabold text-emerald-600 mt-2">{{ formatUsd(dashboard.metrics.totalRevenueUsd) }}</div>
              <div class="text-[11px] text-slate-400 mt-1">共 {{ dashboard.metrics.totalSubscriptions }} 笔订单 · 媒体 {{ dashboard.metrics.totalPhotos }} 项</div>
            </div>
            <div class="bg-white p-4 sm:p-5 rounded-2xl border border-slate-200">
              <div class="flex items-center justify-between text-xs font-semibold text-slate-500"><span>待处理风控项</span><AlertTriangle class="w-4 h-4 text-rose-500" /></div>
              <div class="text-2xl font-extrabold text-rose-600 mt-2">{{ (dashboard.metrics.openReports || 0) + (dashboard.metrics.riskMessages || 0) }}</div>
              <div class="text-[11px] text-slate-400 mt-1">举报 {{ dashboard.metrics.openReports || 0 }} · 高危消息 {{ dashboard.metrics.riskMessages || 0 }} · 封禁 {{ dashboard.metrics.bannedMembers || 0 }}</div>
            </div>
          </div>

          <!-- 7-Day Trend + System Health -->
          <div class="grid grid-cols-1 lg:grid-cols-12 gap-4">
            <div class="lg:col-span-8 bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
              <div class="flex items-center justify-between">
                <h2 class="text-sm font-extrabold text-slate-900">近 7 天新增会员与消息活跃趋势</h2>
                <div class="flex items-center gap-3 text-[11px] font-semibold">
                  <span class="inline-flex items-center gap-1 text-indigo-600"><span class="w-2.5 h-2.5 rounded-xs bg-indigo-500"></span>新增会员</span>
                  <span class="inline-flex items-center gap-1 text-emerald-600"><span class="w-2.5 h-2.5 rounded-xs bg-emerald-500"></span>私信消息</span>
                </div>
              </div>
              <div class="grid grid-cols-7 gap-2 items-end h-36 pt-4">
                <div v-for="day in dashboard.trend7d || []" :key="day.date" class="flex flex-col items-center gap-1.5 h-full justify-end">
                  <div class="w-full flex items-end justify-center gap-1 flex-1">
                    <div :title="`新增会员 ${day.registrations}`" class="w-3 sm:w-4 rounded-t bg-indigo-500 transition-all" :style="{ height: Math.max(6, Math.round((day.registrations / trendMax) * 100)) + '%' }"></div>
                    <div :title="`私信消息 ${day.messages}`" class="w-3 sm:w-4 rounded-t bg-emerald-500 transition-all" :style="{ height: Math.max(6, Math.round((day.messages / trendMax) * 100)) + '%' }"></div>
                  </div>
                  <div class="text-[10px] font-mono text-slate-500">{{ day.date }}</div>
                </div>
              </div>
            </div>

            <div class="lg:col-span-4 bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-1.5"><Activity class="w-4 h-4 text-emerald-600" /> 系统运行健康监控</h2>
              <div class="space-y-2.5 text-xs">
                <div class="flex justify-between py-1.5 border-b border-slate-100"><span class="text-slate-500">JVM 堆内存使用</span><strong class="tabular-nums">{{ dashboard.systemHealth?.heapUsedMb }} MB / {{ dashboard.systemHealth?.heapMaxMb }} MB</strong></div>
                <div class="flex justify-between py-1.5 border-b border-slate-100"><span class="text-slate-500">运行时长</span><strong>{{ dashboard.systemHealth?.uptimeMinutes }} 分钟</strong></div>
                <div class="flex justify-between py-1.5 border-b border-slate-100"><span class="text-slate-500">活跃会话对总数</span><strong>{{ dashboard.systemHealth?.conversations }} 组</strong></div>
                <div class="flex justify-between py-1.5 border-b border-slate-100"><span class="text-slate-500">全站累计私信</span><strong>{{ dashboard.metrics.totalMessages }} 条</strong></div>
                <div class="flex justify-between py-1.5"><span class="text-slate-500">管理员操作审计</span><strong>{{ dashboard.systemHealth?.auditLogs }} 条</strong></div>
              </div>
            </div>
          </div>

          <!-- Distribution Charts -->
          <div class="grid grid-cols-1 lg:grid-cols-3 gap-4">
            <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h2 class="text-sm font-extrabold text-slate-900">所在城市分布</h2>
              <div v-for="item in dashboard.distributions?.cities || []" :key="item.label" class="space-y-1">
                <div class="flex justify-between text-xs"><span class="font-semibold text-slate-700">{{ item.label }}</span><span class="text-slate-500 tabular-nums">{{ item.count }} 人 ({{ pct(item.count, dashboard.metrics.totalMembers) }}%)</span></div>
                <div class="h-2 rounded-full bg-slate-100 overflow-hidden"><div class="h-full rounded-full bg-indigo-500" :style="{ width: pct(item.count, dashboard.metrics.totalMembers) + '%' }"></div></div>
              </div>
            </div>
            <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h2 class="text-sm font-extrabold text-slate-900">户籍国家分布</h2>
              <div v-for="item in dashboard.distributions?.countries || []" :key="item.label" class="space-y-1">
                <div class="flex justify-between text-xs"><span class="font-semibold text-slate-700">{{ item.label }}</span><span class="text-slate-500 tabular-nums">{{ item.count }} 人 ({{ pct(item.count, dashboard.metrics.totalMembers) }}%)</span></div>
                <div class="h-2 rounded-full bg-slate-100 overflow-hidden"><div class="h-full rounded-full bg-emerald-500" :style="{ width: pct(item.count, dashboard.metrics.totalMembers) + '%' }"></div></div>
              </div>
            </div>
            <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h2 class="text-sm font-extrabold text-slate-900">性别比例与实时风控</h2>
              <div v-for="item in dashboard.distributions?.genders || []" :key="item.label" class="space-y-1">
                <div class="flex justify-between text-xs"><span class="font-semibold text-slate-700">{{ item.label === 'FEMALE' ? '女性 (Female)' : item.label === 'MALE' ? '男性 (Male)' : item.label }}</span><span class="text-slate-500 tabular-nums">{{ item.count }} 人 ({{ pct(item.count, dashboard.metrics.totalMembers) }}%)</span></div>
                <div class="h-2 rounded-full bg-slate-100 overflow-hidden"><div class="h-full rounded-full" :class="item.label === 'FEMALE' ? 'bg-rose-500' : 'bg-sky-500'" :style="{ width: pct(item.count, dashboard.metrics.totalMembers) + '%' }"></div></div>
              </div>
              <div class="pt-2 border-t border-slate-100 grid grid-cols-2 gap-2 text-xs">
                <div class="p-2.5 rounded-xl bg-amber-50 text-amber-900"><span class="text-[10px] block text-amber-700">冷却拦截</span><strong>{{ dashboard.metrics.cooldownHits }} 次</strong></div>
                <div class="p-2.5 rounded-xl bg-rose-50 text-rose-900"><span class="text-[10px] block text-rose-700">防 Zalo 导流</span><strong>{{ dashboard.metrics.zaloInterceptions }} 次</strong></div>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 2. MEMBER MANAGEMENT ==================== -->
        <template v-else-if="activeSection === 'users'">
          <div class="bg-white rounded-2xl border border-slate-200 p-4 space-y-4">
            <form @submit.prevent="loadUsers(true)" class="flex flex-wrap items-center gap-2">
              <div class="relative flex-1 min-w-[200px]">
                <Search class="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input v-model.trim="userFilters.keyword" type="text" placeholder="搜索邮箱 / 用户名 / 昵称 / 城市 / 国家…" class="w-full h-9 pl-9 pr-3 rounded-xl border border-slate-200 bg-slate-50 focus:bg-white text-xs sm:text-sm" />
              </div>
              <select v-model="userFilters.gender" @change="loadUsers(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                <option value="ALL">全部性别</option><option value="FEMALE">女性</option><option value="MALE">男性</option>
              </select>
              <select v-model="userFilters.city" @change="loadUsers(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                <option value="ALL">全部城市</option><option value="Ho Chi Minh City">胡志明市</option><option value="Hanoi">河内</option><option value="Da Nang">岘港</option>
              </select>
              <select v-model="userFilters.status" @change="loadUsers(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                <option value="ALL">全部状态</option><option value="ACTIVE">正常</option><option value="BANNED">已封禁</option>
              </select>
              <select v-model="userFilters.tier" @change="loadUsers(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                <option value="ALL">全部等级</option><option value="VIP">VIP</option><option value="FREE">免费</option>
              </select>
              <button type="submit" class="h-9 px-4 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold">查询</button>
              <button type="button" @click="createModalOpen = true" class="h-9 px-3.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold inline-flex items-center gap-1"><Plus class="w-3.5 h-3.5" /> 新建会员</button>
              <button type="button" @click="exportUsersCsv" class="h-9 px-3 rounded-xl border border-slate-200 hover:bg-slate-50 text-slate-700 text-xs font-bold inline-flex items-center gap-1"><Download class="w-3.5 h-3.5" /> CSV</button>
            </form>

            <!-- Bulk Action Toolbar -->
            <div v-if="selectedUserIds.length" class="rounded-xl bg-indigo-50 border border-indigo-200 px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
              <span class="font-bold text-indigo-900">已勾选 {{ selectedUserIds.length }} 位会员</span>
              <div class="flex flex-wrap items-center gap-1.5">
                <button type="button" @click="runBatchAction('GRANT_VIP_30')" class="px-2.5 py-1 rounded-lg bg-amber-500 text-white font-bold">批量赠30天VIP</button>
                <button type="button" @click="runBatchAction('BAN')" class="px-2.5 py-1 rounded-lg bg-rose-600 text-white font-bold">批量封禁</button>
                <button type="button" @click="runBatchAction('UNBAN')" class="px-2.5 py-1 rounded-lg bg-emerald-600 text-white font-bold">批量解封</button>
                <button type="button" @click="runBatchAction('DELETE')" class="px-2.5 py-1 rounded-lg bg-slate-900 text-white font-bold">批量删除</button>
                <button type="button" @click="selectedUserIds = []" class="px-2 py-1 text-slate-500 hover:text-slate-800">取消</button>
              </div>
            </div>

            <div class="overflow-x-auto border border-slate-200 rounded-xl">
              <table class="w-full text-left border-collapse text-xs">
                <thead class="bg-slate-50 text-slate-500 border-b border-slate-200">
                  <tr>
                    <th class="py-3 px-3 w-8"><input type="checkbox" :checked="allCurrentUsersSelected" @change="toggleSelectAllUsers" class="accent-indigo-600" /></th>
                    <th class="py-3 px-3 font-bold">ID / 会员</th>
                    <th class="py-3 px-3 font-bold">地区 / 户籍</th>
                    <th class="py-3 px-3 font-bold">权益与认证</th>
                    <th class="py-3 px-3 font-bold">状态</th>
                    <th class="py-3 px-3 font-bold">注册时间</th>
                    <th class="py-3 px-3.5 font-bold text-right">操作</th>
                  </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                  <tr v-if="loadingUsers"><td colspan="7" class="py-12 text-center text-slate-400">正在加载会员列表…</td></tr>
                  <tr v-else-if="!userPage.content.length"><td colspan="7" class="py-12 text-center text-slate-400">无匹配会员</td></tr>
                  <tr v-for="row in userPage.content" :key="row.id" class="hover:bg-slate-50/70">
                    <td class="py-3 px-3"><input type="checkbox" :checked="selectedUserIds.includes(row.id)" @change="toggleSelectUser(row.id)" class="accent-indigo-600" /></td>
                    <td class="py-3 px-3">
                      <div class="flex items-center gap-2.5">
                        <div class="w-9 h-9 rounded-xl overflow-hidden bg-slate-100 border border-slate-200 shrink-0">
                          <MemberPhoto :src="row.avatarUrl" :name="row.nickname" class="w-full h-full text-xs" />
                        </div>
                        <div class="min-w-0">
                          <button type="button" @click="openUserInspector(row.id)" class="font-bold text-slate-900 hover:text-indigo-600 text-left flex items-center gap-1">
                            <span>#{{ row.id }} {{ row.nickname }}</span>
                            <span class="text-slate-400 font-normal">@{{ row.username }}</span>
                          </button>
                          <div class="text-[11px] text-slate-500 truncate max-w-[200px]">{{ row.email }}</div>
                        </div>
                      </div>
                    </td>
                    <td class="py-3 px-3"><div class="font-semibold text-slate-700">{{ row.city }}</div><div class="text-[11px] text-slate-400">{{ row.hometownCity || '-' }} · {{ row.gender }}</div></td>
                    <td class="py-3 px-3">
                      <div class="flex flex-wrap items-center gap-1">
                        <span class="px-2 py-0.5 rounded-full font-bold text-[10px]" :class="row.isVip ? 'bg-amber-100 text-amber-800' : 'bg-slate-100 text-slate-600'">{{ row.isVip ? 'VIP' : 'FREE' }}</span>
                        <span v-if="row.isBoosted" class="px-2 py-0.5 rounded-full bg-purple-100 text-purple-800 font-bold text-[10px]">置顶</span>
                        <span v-if="row.faceVerified" class="px-2 py-0.5 rounded-full bg-sky-100 text-sky-800 font-bold text-[10px]">蓝标</span>
                      </div>
                    </td>
                    <td class="py-3 px-3">
                      <span class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full font-bold text-[10px]" :class="row.status === 'ACTIVE' ? 'bg-emerald-100 text-emerald-800' : 'bg-rose-100 text-rose-800'">
                        <span class="w-1.5 h-1.5 rounded-full" :class="row.status === 'ACTIVE' ? 'bg-emerald-500' : 'bg-rose-500'"></span>{{ row.status }}
                      </span>
                    </td>
                    <td class="py-3 px-3 text-slate-500 tabular-nums">{{ formatDateTime(row.createdAt) }}</td>
                    <td class="py-3 px-3.5 text-right">
                      <div class="inline-flex items-center justify-end gap-1 flex-wrap">
                        <button type="button" @click="openUserInspector(row.id)" class="px-2.5 py-1 rounded-lg border border-indigo-200 bg-indigo-50 text-indigo-700 hover:bg-indigo-100 text-[11px] font-bold inline-flex items-center gap-1"><Eye class="w-3 h-3" /> 管理</button>
                        <button type="button" :disabled="busyId === row.id" @click="toggleBan(row.id, row.status, row.nickname)" class="px-2.5 py-1 rounded-lg text-[11px] font-bold text-white" :class="row.status === 'BANNED' ? 'bg-emerald-600' : 'bg-rose-600'">{{ row.status === 'BANNED' ? '解封' : '封禁' }}</button>
                        <button type="button" :disabled="busyId === row.id" @click="deleteUserRow(row)" title="彻底删除" class="p-1.5 rounded-lg border border-slate-200 text-slate-400 hover:text-rose-600 hover:border-rose-300"><Trash2 class="w-3.5 h-3.5" /></button>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div class="flex items-center justify-between text-xs text-slate-500">
              <span>共 {{ userPage.totalElements }} 位会员 · 第 {{ userPage.page + 1 }} / {{ Math.max(1, userPage.totalPages) }} 页</span>
              <div class="flex items-center gap-1.5">
                <button type="button" :disabled="userPage.page <= 0" @click="userFilters.page = userPage.page - 1; loadUsers()" class="px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white disabled:opacity-40 inline-flex items-center gap-1 font-bold"><ChevronLeft class="w-3.5 h-3.5" /> 上一页</button>
                <button type="button" :disabled="userPage.page + 1 >= userPage.totalPages" @click="userFilters.page = userPage.page + 1; loadUsers()" class="px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white disabled:opacity-40 inline-flex items-center gap-1 font-bold">下一页 <ChevronRight class="w-3.5 h-3.5" /></button>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 3. MEDIA MODERATION ==================== -->
        <template v-else-if="activeSection === 'media'">
          <div class="bg-white rounded-2xl border border-slate-200 p-4 space-y-4">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <select v-model="mediaFilters.mediaType" @change="loadMedia(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                  <option value="ALL">全部类型（图片+视频）</option><option value="IMAGE">仅图片</option><option value="VIDEO">仅视频</option>
                </select>
                <select v-model="mediaFilters.status" @change="loadMedia(true)" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                  <option value="ALL">全部状态</option><option value="APPROVED">已通过</option><option value="PENDING">待审核</option><option value="REJECTED">已驳回</option>
                </select>
              </div>
              <span class="text-xs text-slate-500">共 {{ mediaPage.totalElements }} 项媒体</span>
            </div>
            <div v-if="loadingMedia" class="py-12 text-center text-sm text-slate-400">正在加载媒体墙…</div>
            <div v-else-if="!mediaPage.content.length" class="py-12 text-center text-sm text-slate-400">暂无符合条件的媒体</div>
            <div v-else class="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-4">
              <div v-for="ph in mediaPage.content" :key="ph.id" class="rounded-2xl border border-slate-200 overflow-hidden bg-white flex flex-col">
                <div class="relative aspect-square bg-slate-900">
                  <MemberPhoto :src="ph.url" :media-type="ph.mediaType" :poster="ph.posterUrl" :controls="ph.mediaType === 'VIDEO'" :name="ph.nickname" show-badge class="w-full h-full" />
                  <span v-if="ph.primaryPhoto" class="absolute top-2 left-2 px-2 py-0.5 rounded-full bg-indigo-600 text-white text-[10px] font-bold">第一展示</span>
                  <span class="absolute bottom-2 right-2 px-2 py-0.5 rounded-full text-[10px] font-bold" :class="ph.moderationStatus === 'APPROVED' ? 'bg-emerald-600 text-white' : ph.moderationStatus === 'REJECTED' ? 'bg-rose-600 text-white' : 'bg-amber-500 text-white'">{{ ph.moderationStatus }}</span>
                </div>
                <div class="p-3 space-y-2 flex-1 flex flex-col justify-between">
                  <div>
                    <button type="button" @click="openUserInspector(ph.userId)" class="text-xs font-bold text-slate-900 hover:text-indigo-600 truncate block w-full text-left">{{ ph.nickname }} (@{{ ph.username }})</button>
                    <div class="text-[10px] text-slate-400 mt-0.5">{{ formatDateTime(ph.createdAt) }}</div>
                  </div>
                  <div class="grid grid-cols-3 gap-1 pt-1">
                    <button type="button" :disabled="busyId === ph.id" @click="moderatePhoto(ph.id, 'APPROVED')" class="py-1 rounded-lg bg-emerald-50 hover:bg-emerald-100 text-emerald-700 text-[11px] font-bold">通过</button>
                    <button type="button" :disabled="busyId === ph.id" @click="moderatePhoto(ph.id, 'REJECTED')" class="py-1 rounded-lg bg-amber-50 hover:bg-amber-100 text-amber-800 text-[11px] font-bold">驳回</button>
                    <button type="button" :disabled="busyId === ph.id" @click="deletePhoto(ph.id)" class="py-1 rounded-lg bg-rose-50 hover:bg-rose-600 text-rose-700 hover:text-white text-[11px] font-bold">下架</button>
                  </div>
                </div>
              </div>
            </div>
            <div v-if="mediaPage.totalPages > 1" class="flex items-center justify-between text-xs text-slate-500 pt-2">
              <span>第 {{ mediaPage.page + 1 }} / {{ mediaPage.totalPages }} 页</span>
              <div class="flex gap-1.5">
                <button type="button" :disabled="mediaPage.page <= 0" @click="mediaFilters.page = mediaPage.page - 1; loadMedia()" class="px-3 py-1.5 rounded-lg border border-slate-200 disabled:opacity-40 font-bold">上一页</button>
                <button type="button" :disabled="mediaPage.page + 1 >= mediaPage.totalPages" @click="mediaFilters.page = mediaPage.page + 1; loadMedia()" class="px-3 py-1.5 rounded-lg border border-slate-200 disabled:opacity-40 font-bold">下一页</button>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 4. FACE VERIFICATION LOGS ==================== -->
        <template v-else-if="activeSection === 'verifications'">
          <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
            <h2 class="text-sm font-extrabold text-slate-900">活体自拍比对审计记录（最近 100 条）</h2>
            <div v-if="loadingVerifications" class="py-12 text-center text-sm text-slate-400">正在加载…</div>
            <div v-else-if="!verificationLogs.length" class="py-12 text-center text-sm text-slate-400">暂无摄像头实拍核验记录</div>
            <div v-else class="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div v-for="log in verificationLogs" :key="log.id" class="p-4 rounded-2xl border border-slate-200 flex items-center gap-4">
                <div class="flex items-center gap-2 shrink-0">
                  <img :src="log.selfieUrl" alt="自拍" class="w-16 h-16 rounded-xl object-cover border border-slate-200 bg-slate-100" />
                  <img v-if="log.primaryPhotoUrl" :src="log.primaryPhotoUrl" alt="主图" class="w-16 h-16 rounded-xl object-cover border border-slate-200 bg-slate-100" />
                </div>
                <div class="min-w-0 flex-1 space-y-1">
                  <div class="flex items-center justify-between gap-2">
                    <button type="button" @click="openUserInspector(log.userId)" class="font-bold text-sm text-slate-900 hover:text-indigo-600 truncate">{{ log.nickname }} (@{{ log.username }})</button>
                    <span class="px-2 py-0.5 rounded-full text-[10px] font-bold" :class="log.passed ? 'bg-emerald-100 text-emerald-800' : 'bg-rose-100 text-rose-800'">{{ log.passed ? '自动通过' : '未通过' }}</span>
                  </div>
                  <div class="text-xs text-slate-500">活体分 {{ Number(log.livenessScore).toFixed(2) }} · 相似度 {{ Number(log.similarityScore).toFixed(2) }}</div>
                  <div class="flex items-center justify-between pt-1">
                    <span class="text-[11px] text-slate-400">{{ formatDateTime(log.createdAt) }}</span>
                    <button type="button" @click="toggleVerify(log.userId, !log.currentFaceVerified)" class="px-2.5 py-1 rounded-lg text-[11px] font-bold border" :class="log.currentFaceVerified ? 'border-slate-200 text-slate-600' : 'border-sky-300 bg-sky-50 text-sky-800'">{{ log.currentFaceVerified ? '撤销蓝标' : '人工授予蓝标' }}</button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 5. SAFETY: REPORTS & RISK MESSAGES ==================== -->
        <template v-else-if="activeSection === 'safety' && dashboard">
          <div class="flex items-center gap-2">
            <button type="button" @click="safetyTab = 'reports'" class="px-4 py-2 rounded-xl text-xs font-bold border transition" :class="safetyTab === 'reports' ? 'bg-indigo-600 border-indigo-600 text-white' : 'bg-white border-slate-200 text-slate-600'">举报工单审核 ({{ dashboard.reports?.length || 0 }})</button>
            <button type="button" @click="safetyTab = 'messages'" class="px-4 py-2 rounded-xl text-xs font-bold border transition inline-flex items-center gap-1.5" :class="safetyTab === 'messages' ? 'bg-indigo-600 border-indigo-600 text-white' : 'bg-white border-slate-200 text-slate-600'"><MessageSquareWarning class="w-3.5 h-3.5" /> 私信风控巡检</button>
          </div>

          <div v-if="safetyTab === 'reports'" class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h2 class="font-extrabold text-slate-900 text-sm">反诈骗与举报审核队列 ({{ filteredReports.length }})</h2>
              <div class="flex items-center gap-1 bg-slate-100 p-1 rounded-xl text-xs font-bold">
                <button v-for="tab in [['OPEN','待处理'],['ALL','全部'],['RESOLVED','已处理']]" :key="tab[0]" type="button" @click="reportFilter = tab[0]" class="px-3 py-1 rounded-lg" :class="reportFilter === tab[0] ? 'bg-white text-indigo-600 shadow-xs' : 'text-slate-600'">{{ tab[1] }}</button>
              </div>
            </div>
            <div v-if="!filteredReports.length" class="py-12 text-center text-sm text-slate-400">当前筛选下暂无举报工单</div>
            <div v-else class="divide-y divide-slate-100">
              <div v-for="rep in filteredReports" :key="rep.id" class="py-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div class="space-y-1 min-w-0 [overflow-wrap:anywhere]">
                  <div class="flex flex-wrap items-center gap-2">
                    <span class="px-2 py-0.5 rounded bg-rose-100 text-rose-800 text-xs font-extrabold">{{ rep.category }}</span>
                    <button type="button" @click="openUserInspector(rep.reportedUserId)" class="font-bold text-sm text-slate-900 hover:text-indigo-600">{{ rep.reportedNickname }} (@{{ rep.reportedUsername }})</button>
                    <span class="text-xs px-2 py-0.5 rounded-full font-semibold" :class="rep.status === 'OPEN' ? 'bg-amber-100 text-amber-800' : 'bg-slate-100 text-slate-500'">工单: {{ rep.status }} · 账号: {{ rep.reportedUserStatus }}</span>
                  </div>
                  <p class="text-xs text-slate-600">{{ rep.details }}</p>
                </div>
                <div class="flex items-center gap-2 shrink-0">
                  <template v-if="rep.status === 'OPEN'">
                    <button type="button" @click="resolveReport(rep.id, 'BAN')" class="px-3 py-1.5 rounded-xl bg-rose-600 text-white text-xs font-bold inline-flex items-center gap-1"><Ban class="w-3.5 h-3.5" /> 封禁账号</button>
                    <button type="button" @click="resolveReport(rep.id, 'DISMISS')" class="px-3 py-1.5 rounded-xl border border-slate-200 text-slate-600 text-xs font-bold inline-flex items-center gap-1"><CheckCircle class="w-3.5 h-3.5" /> 驳回</button>
                  </template>
                  <button v-else-if="rep.reportedUserStatus === 'BANNED'" type="button" @click="toggleBan(rep.reportedUserId, 'BANNED', rep.reportedNickname)" class="px-3 py-1.5 rounded-xl border border-emerald-300 bg-emerald-50 text-emerald-800 text-xs font-bold inline-flex items-center gap-1"><RotateCcw class="w-3.5 h-3.5" /> 解封</button>
                </div>
              </div>
            </div>
          </div>

          <div v-else class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
            <form @submit.prevent="loadRiskMessages" class="flex flex-wrap items-center gap-2">
              <select v-model="riskMsgScope" @change="loadRiskMessages" class="h-9 px-2.5 rounded-xl border border-slate-200 bg-white text-xs font-semibold">
                <option value="RISK_ONLY">仅命中高危词库消息</option><option value="ALL">最近 100 条全站私信</option>
              </select>
              <input v-model.trim="riskMsgKeyword" type="text" placeholder="搜索私信关键词 / 风险标签…" class="flex-1 min-w-[200px] h-9 px-3 rounded-xl border border-slate-200 text-xs" />
              <button type="submit" class="h-9 px-4 rounded-xl bg-indigo-600 text-white text-xs font-bold">检索</button>
            </form>
            <div v-if="loadingRiskMsgs" class="py-12 text-center text-sm text-slate-400">正在加载消息审计日志…</div>
            <div v-else-if="!riskMessages.length" class="py-12 text-center text-sm text-slate-400">暂无匹配消息记录</div>
            <div v-else class="divide-y divide-slate-100">
              <div v-for="m in riskMessages" :key="m.id" class="py-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div class="space-y-1 min-w-0 [overflow-wrap:anywhere]">
                  <div class="flex flex-wrap items-center gap-2 text-xs">
                    <span v-if="m.riskFlag" class="px-2 py-0.5 rounded bg-rose-100 text-rose-800 font-extrabold">{{ m.riskFlag }}</span>
                    <span v-else class="px-2 py-0.5 rounded bg-slate-100 text-slate-600 font-semibold">NORMAL</span>
                    <button type="button" @click="openUserInspector(m.senderId)" class="font-bold text-slate-900 hover:text-indigo-600">{{ m.senderNickname }}</button>
                    <span class="text-slate-400">→ {{ m.receiverNickname }}</span>
                    <span class="text-[11px] text-slate-400">{{ formatDateTime(m.createdAt) }}</span>
                  </div>
                  <p class="text-xs text-slate-700 bg-slate-50 px-3 py-2 rounded-xl border border-slate-100">{{ m.content }}</p>
                </div>
                <div class="flex items-center gap-1.5 shrink-0 flex-wrap">
                  <button type="button" @click="openConversationModal(m.conversationId)" class="px-2.5 py-1.5 rounded-lg border border-indigo-200 bg-indigo-50 text-indigo-700 text-xs font-bold inline-flex items-center gap-1"><MessagesSquare class="w-3.5 h-3.5" /> 完整对话</button>
                  <button v-if="m.senderStatus !== 'BANNED'" type="button" @click="toggleBan(m.senderId, m.senderStatus, m.senderNickname)" class="px-2.5 py-1.5 rounded-lg bg-rose-600 text-white text-xs font-bold">封禁发送者</button>
                  <button type="button" @click="deleteRiskMessage(m.id)" class="px-2.5 py-1.5 rounded-lg border border-slate-200 text-slate-600 hover:text-rose-600 text-xs font-bold">删消息</button>
                </div>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 6. ANNOUNCEMENTS & BROADCAST ==================== -->
        <template v-else-if="activeSection === 'comms'">
          <div class="grid grid-cols-1 lg:grid-cols-2 gap-5">
            <!-- Publish Platform Banner Announcement -->
            <form @submit.prevent="createAnnouncement" class="bg-white rounded-2xl border border-slate-200 p-5 space-y-3.5">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-2"><Megaphone class="w-4 h-4 text-indigo-600" /> 发布前台首页横幅公告</h2>
              <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                <input v-model.trim="annForm.title" required placeholder="公告标题（如 防诈安全提醒）" class="sm:col-span-2 h-9 px-3 rounded-xl border border-slate-300 text-xs" />
                <select v-model="annForm.level" class="h-9 px-2.5 rounded-xl border border-slate-300 bg-white text-xs font-semibold">
                  <option value="INFO">普通通知 (蓝)</option>
                  <option value="PROMO">活动推广 (黄)</option>
                  <option value="WARNING">安全预警 (红)</option>
                </select>
              </div>
              <textarea v-model.trim="annForm.content" required rows="3" placeholder="公告正文（发布后所有访问首页的会员与访客将立即看到）" class="w-full p-3 rounded-xl border border-slate-300 text-xs"></textarea>
              <button type="submit" class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold">发布公告上线</button>
            </form>

            <!-- Official Broadcast Direct Message -->
            <form @submit.prevent="sendBroadcast" class="bg-white rounded-2xl border border-slate-200 p-5 space-y-3.5">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-2"><Send class="w-4 h-4 text-emerald-600" /> 官方定向 / 群发站内私信</h2>
              <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                <select v-model="broadcastForm.audience" class="h-9 px-2.5 rounded-xl border border-slate-300 bg-white text-xs font-semibold">
                  <option value="ALL">全站所有活跃会员</option>
                  <option value="VIP">仅 VIP 付费会员</option>
                  <option value="FREE">仅免费层会员</option>
                  <option value="CITY">按所在城市筛选</option>
                  <option value="SINGLE">指定单个会员 ID</option>
                </select>
                <select v-if="broadcastForm.audience === 'CITY'" v-model="broadcastForm.city" class="h-9 px-2.5 rounded-xl border border-slate-300 bg-white text-xs font-semibold">
                  <option value="Ho Chi Minh City">胡志明市</option><option value="Hanoi">河内</option><option value="Da Nang">岘港</option>
                </select>
                <input v-else-if="broadcastForm.audience === 'SINGLE'" v-model.trim="broadcastForm.targetUserId" type="number" required placeholder="输入会员 ID（如 32）" class="h-9 px-3 rounded-xl border border-slate-300 text-xs" />
              </div>
              <textarea v-model.trim="broadcastForm.content" required rows="3" placeholder="输入官方通知内容，将自动带【官方通知】前缀直达对方私信收件箱…" class="w-full p-3 rounded-xl border border-slate-300 text-xs"></textarea>
              <button type="submit" :disabled="sendingBroadcast" class="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white text-xs font-bold">
                {{ sendingBroadcast ? '正在触达发送…' : '立即发送官方私信' }}
              </button>
            </form>

            <!-- Existing Announcements List -->
            <div class="lg:col-span-2 bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <h2 class="text-sm font-extrabold text-slate-900">历史公告列表 ({{ announcements.length }})</h2>
              <div v-if="loadingComms" class="py-8 text-center text-xs text-slate-400">加载中…</div>
              <div v-else-if="!announcements.length" class="py-8 text-center text-xs text-slate-400">暂未发布任何公告</div>
              <div v-else class="divide-y divide-slate-100">
                <div v-for="ann in announcements" :key="ann.id" class="py-3 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div class="space-y-1 min-w-0">
                    <div class="flex flex-wrap items-center gap-2 text-xs">
                      <span class="px-2 py-0.5 rounded-full font-bold text-[10px]" :class="ann.level === 'WARNING' ? 'bg-rose-100 text-rose-800' : ann.level === 'PROMO' ? 'bg-amber-100 text-amber-800' : 'bg-sky-100 text-sky-800'">{{ ann.level }}</span>
                      <span class="font-bold text-slate-900">{{ ann.title }}</span>
                      <span class="px-2 py-0.5 rounded-full text-[10px] font-bold" :class="ann.active ? 'bg-emerald-100 text-emerald-800' : 'bg-slate-100 text-slate-500'">{{ ann.active ? '展示中' : '已下线' }}</span>
                      <span class="text-[11px] text-slate-400">{{ formatDateTime(ann.createdAt) }}</span>
                    </div>
                    <p class="text-xs text-slate-600">{{ ann.content }}</p>
                  </div>
                  <div class="flex items-center gap-1.5 shrink-0">
                    <button type="button" @click="toggleAnnouncement(ann)" class="px-2.5 py-1 rounded-lg border border-slate-200 text-xs font-bold text-slate-700 hover:bg-slate-50">{{ ann.active ? '下线' : '上线' }}</button>
                    <button type="button" @click="deleteAnnouncement(ann.id)" class="px-2.5 py-1 rounded-lg border border-rose-200 text-xs font-bold text-rose-600 hover:bg-rose-50">删除</button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </template>

        <!-- ==================== 7. FINANCE ==================== -->
        <template v-else-if="activeSection === 'finance'">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-2">
              <button type="button" @click="financeTab = 'subscriptions'" class="px-4 py-2 rounded-xl text-xs font-bold border" :class="financeTab === 'subscriptions' ? 'bg-indigo-600 border-indigo-600 text-white' : 'bg-white border-slate-200 text-slate-600'">订阅订单台账 ({{ subscriptionsData.count }})</button>
              <button type="button" @click="financeTab = 'transactions'" class="px-4 py-2 rounded-xl text-xs font-bold border" :class="financeTab === 'transactions' ? 'bg-indigo-600 border-indigo-600 text-white' : 'bg-white border-slate-200 text-slate-600'">支付回调流水 ({{ subscriptionsData.transactions?.length || 0 }})</button>
            </div>
            <button v-if="financeTab === 'subscriptions'" type="button" @click="exportOrdersCsv" class="px-3 py-2 rounded-xl bg-white border border-slate-200 hover:bg-slate-50 text-xs font-bold inline-flex items-center gap-1"><Download class="w-3.5 h-3.5" /> 导出订单 CSV</button>
          </div>
          <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
            <div class="text-xs text-slate-500">累计成交 <strong class="text-slate-900">{{ subscriptionsData.count }}</strong> 笔 · 累计总营收 <strong class="text-emerald-600 text-sm">{{ formatUsd(subscriptionsData.totalRevenueUsd) }}</strong></div>
            <div v-if="financeTab === 'subscriptions'" class="overflow-x-auto border border-slate-200 rounded-xl">
              <table class="w-full text-left border-collapse text-xs">
                <thead class="bg-slate-50 text-slate-500 border-b border-slate-200">
                  <tr><th class="py-3 px-3.5 font-bold">订单号</th><th class="py-3 px-3 font-bold">会员</th><th class="py-3 px-3 font-bold">套餐 / 渠道</th><th class="py-3 px-3 font-bold">金额</th><th class="py-3 px-3 font-bold">状态</th><th class="py-3 px-3.5 font-bold">有效期</th></tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                  <tr v-if="!subscriptionsData.items.length"><td colspan="6" class="py-12 text-center text-slate-400">暂无订单</td></tr>
                  <tr v-for="sub in subscriptionsData.items" :key="sub.id" class="hover:bg-slate-50/70">
                    <td class="py-3 px-3.5 font-mono text-slate-500">#{{ sub.id }}</td>
                    <td class="py-3 px-3"><div class="font-bold text-slate-900">{{ sub.nickname }}</div><div class="text-[11px] text-slate-400">{{ sub.email }}</div></td>
                    <td class="py-3 px-3"><span class="font-bold text-indigo-700">{{ sub.planId }}</span> <span class="text-slate-400">({{ sub.channel }})</span></td>
                    <td class="py-3 px-3 font-extrabold text-emerald-700 tabular-nums">{{ formatUsd(sub.amountUsd) }}</td>
                    <td class="py-3 px-3"><span class="px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 text-[10px] font-bold">{{ sub.status }}</span></td>
                    <td class="py-3 px-3.5 text-slate-500 tabular-nums">{{ formatDateTime(sub.startsAt) }} ~ {{ formatDateTime(sub.endsAt) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="overflow-x-auto border border-slate-200 rounded-xl">
              <table class="w-full text-left border-collapse text-xs">
                <thead class="bg-slate-50 text-slate-500 border-b border-slate-200">
                  <tr><th class="py-3 px-3.5 font-bold">外部事件 ID</th><th class="py-3 px-3 font-bold">会员</th><th class="py-3 px-3 font-bold">套餐 / 渠道</th><th class="py-3 px-3 font-bold">金额</th><th class="py-3 px-3 font-bold">状态</th><th class="py-3 px-3.5 font-bold">回调时间</th></tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                  <tr v-if="!subscriptionsData.transactions?.length"><td colspan="6" class="py-12 text-center text-slate-400">暂无支付网关回调记录</td></tr>
                  <tr v-for="tx in subscriptionsData.transactions || []" :key="tx.id" class="hover:bg-slate-50/70">
                    <td class="py-3 px-3.5 font-mono text-[11px] text-slate-600">{{ tx.externalEventId }}</td>
                    <td class="py-3 px-3 font-bold text-slate-800">{{ tx.nickname }} <span class="text-slate-400 font-normal">{{ tx.email }}</span></td>
                    <td class="py-3 px-3">{{ tx.planId }} ({{ tx.channel }})</td>
                    <td class="py-3 px-3 font-bold text-emerald-700">{{ formatUsd(tx.amountUsd) }}</td>
                    <td class="py-3 px-3"><span class="px-2 py-0.5 rounded-full bg-indigo-100 text-indigo-800 text-[10px] font-bold">{{ tx.status }}</span></td>
                    <td class="py-3 px-3.5 text-slate-500 tabular-nums">{{ formatDateTime(tx.createdAt) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </template>

        <!-- ==================== 8. AUDIT LOGS ==================== -->
        <template v-else-if="activeSection === 'audit'">
          <div class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
            <form @submit.prevent="loadAuditLogs" class="flex flex-wrap items-center gap-2">
              <input v-model.trim="auditKeyword" type="text" placeholder="搜索操作管理员 / 动作类型 / 摘要…" class="flex-1 min-w-[200px] h-9 px-3 rounded-xl border border-slate-200 text-xs" />
              <button type="submit" class="h-9 px-4 rounded-xl bg-indigo-600 text-white text-xs font-bold">查询</button>
              <button type="button" @click="exportAuditCsv" class="h-9 px-3 rounded-xl border border-slate-200 text-xs font-bold inline-flex items-center gap-1"><Download class="w-3.5 h-3.5" /> 导出 CSV</button>
            </form>
            <div class="overflow-x-auto border border-slate-200 rounded-xl">
              <table class="w-full text-left border-collapse text-xs">
                <thead class="bg-slate-50 text-slate-500 border-b border-slate-200">
                  <tr>
                    <th class="py-2.5 px-3.5 font-bold">时间</th>
                    <th class="py-2.5 px-3 font-bold">操作管理员</th>
                    <th class="py-2.5 px-3 font-bold">动作</th>
                    <th class="py-2.5 px-3 font-bold">对象</th>
                    <th class="py-2.5 px-3.5 font-bold">详情摘要</th>
                  </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                  <tr v-if="loadingAudit"><td colspan="5" class="py-12 text-center text-slate-400">正在加载审计日志…</td></tr>
                  <tr v-else-if="!auditLogs.length"><td colspan="5" class="py-12 text-center text-slate-400">暂无管理员操作记录（任意封禁/改规则/群发等操作均会自动留痕）</td></tr>
                  <tr v-for="log in auditLogs" :key="log.id" class="hover:bg-slate-50/70">
                    <td class="py-2.5 px-3.5 text-slate-500 tabular-nums whitespace-nowrap">{{ formatDateTime(log.createdAt) }}</td>
                    <td class="py-2.5 px-3 font-semibold text-slate-800">{{ log.adminEmail }}</td>
                    <td class="py-2.5 px-3"><span class="px-2 py-0.5 rounded bg-indigo-50 text-indigo-700 font-mono text-[10px] font-bold">{{ log.actionType }}</span></td>
                    <td class="py-2.5 px-3 text-slate-500">{{ log.targetType }} {{ log.targetId ? '#' + log.targetId : '' }}</td>
                    <td class="py-2.5 px-3.5 text-slate-700">{{ log.summary }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </template>

        <!-- ==================== 9. RULES & ADMIN SECURITY ==================== -->
        <template v-else-if="activeSection === 'settings' && dashboard">
          <div class="grid grid-cols-1 lg:grid-cols-2 gap-5">
            <MessageRulesForm class="lg:col-span-2" :rules="dashboard.rules" @saved="dashboard.rules = $event" />
            <form @submit.prevent="saveRules" class="min-w-0 bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-2"><Sliders class="w-4 h-4 text-indigo-600" /> 相册与风控设置</h2>
              <div class="grid grid-cols-2 gap-3">
                <div>
                  <label class="block text-xs font-bold text-slate-700 mb-1">防外导 Zalo 互动轮数</label>
                  <input v-model.number="ruleForm.freeSafeRounds" type="number" min="0" max="50" class="w-full h-9 px-3 rounded-xl border border-slate-300 text-xs" />
                </div>
                <div class="grid grid-cols-2 gap-2">
                  <div>
                    <label class="block text-xs font-bold text-slate-700 mb-1">免费相册数</label>
                    <input v-model.number="ruleForm.freePhotoLimit" type="number" min="1" max="20" class="w-full h-9 px-2.5 rounded-xl border border-slate-300 text-xs" />
                  </div>
                  <div>
                    <label class="block text-xs font-bold text-slate-700 mb-1">VIP 相册数</label>
                    <input v-model.number="ruleForm.vipPhotoLimit" type="number" min="5" max="200" class="w-full h-9 px-2.5 rounded-xl border border-slate-300 text-xs" />
                  </div>
                </div>
              </div>
              <div class="rounded-xl border border-amber-200 bg-amber-50/70 px-3.5 py-3 space-y-2.5">
                <div class="flex items-center justify-between gap-3">
                  <div>
                    <div class="text-xs font-extrabold text-amber-950">强制真人自拍认证</div>
                    <p class="mt-0.5 text-[11px] text-amber-900/80">开启后，新注册普通账号必须在规定时间内上传主照片并完成真人认证，逾期将锁定除个人资料外的全部功能。</p>
                  </div>
                  <label class="inline-flex items-center cursor-pointer shrink-0">
                    <input v-model="ruleForm.requireFaceVerification" type="checkbox" class="sr-only peer" />
                    <span class="relative h-6 w-11 rounded-full bg-slate-300 transition peer-checked:bg-emerald-600 after:content-[''] after:absolute after:left-0.5 after:top-0.5 after:h-5 after:w-5 after:rounded-full after:bg-white after:shadow after:transition-transform peer-checked:after:translate-x-5"></span>
                  </label>
                </div>
                <div v-if="ruleForm.requireFaceVerification" class="pt-2 border-t border-amber-200/80 flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <label class="block text-xs font-bold text-amber-950">注册后认证宽限时长（小时）</label>
                    <p class="text-[11px] text-amber-900/75">填 <strong class="font-bold">0</strong> 表示注册/登录后立即强制锁定；填 1~720 表示宽限期内显示倒计时并可正常使用，超时后强制锁定。</p>
                  </div>
                  <div class="flex items-center gap-1.5 shrink-0">
                    <button
                      v-for="preset in [0, 1, 24, 72]"
                      :key="preset"
                      type="button"
                      @click="ruleForm.faceVerificationGraceHours = preset"
                      class="px-2 py-1 rounded-lg text-[11px] font-bold border transition"
                      :class="ruleForm.faceVerificationGraceHours === preset
                        ? 'bg-amber-600 text-white border-amber-600'
                        : 'bg-white text-amber-900 border-amber-200 hover:bg-amber-100'"
                    >
                      {{ preset === 0 ? '立即' : `${preset}h` }}
                    </button>
                    <input
                      v-model.number="ruleForm.faceVerificationGraceHours"
                      type="number"
                      min="0"
                      max="720"
                      class="w-20 h-8 px-2 rounded-lg border border-amber-300 bg-white text-xs font-bold text-slate-900 tabular-nums"
                    />
                    <span class="text-[11px] font-bold text-amber-900">小时</span>
                  </div>
                </div>
              </div>
              <div>
                <label class="block text-xs font-bold text-slate-700 mb-1">自定义高危反诈敏感词（逗号分隔，命中立即触发私信预警）</label>
                <textarea v-model="ruleForm.customRiskKeywords" rows="2" placeholder="例如：杀猪盘, USDT, 代充, 转账红包, 刷单" class="w-full p-2.5 rounded-xl border border-slate-300 text-xs"></textarea>
              </div>
              <button type="submit" class="px-5 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold">保存相册与风控设置</button>
            </form>

            <form @submit.prevent="changeOwnPassword" class="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-2"><Lock class="w-4 h-4 text-rose-600" /> 修改当前管理员密码</h2>
              <div class="space-y-3">
                <div><label class="block text-xs font-bold text-slate-700 mb-1">当前密码</label><input v-model="ownPwdForm.currentPassword" type="password" required class="w-full h-10 px-3 rounded-xl border border-slate-300 text-sm" /></div>
                <div><label class="block text-xs font-bold text-slate-700 mb-1">新密码（至少 6 位）</label><input v-model="ownPwdForm.newPassword" type="password" required minlength="6" class="w-full h-10 px-3 rounded-xl border border-slate-300 text-sm" /></div>
              </div>
              <button type="submit" class="px-5 py-2.5 rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-xs font-bold">确认修改密码</button>
            </form>

            <div class="lg:col-span-2 bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
              <h2 class="text-sm font-extrabold text-slate-900 flex items-center gap-2"><UserPlus class="w-4 h-4 text-emerald-600" /> 管理员团队管理</h2>
              <form @submit.prevent="createSubAdmin" class="grid grid-cols-1 sm:grid-cols-4 gap-2.5">
                <input v-model.trim="newAdminForm.email" type="email" required placeholder="新管理员邮箱" class="h-9 px-3 rounded-xl border border-slate-300 text-xs" />
                <input v-model.trim="newAdminForm.nickname" type="text" required placeholder="姓名 / 昵称（如 风控专员）" class="h-9 px-3 rounded-xl border border-slate-300 text-xs" />
                <input v-model="newAdminForm.password" type="password" required minlength="6" placeholder="初始密码（≥6位）" class="h-9 px-3 rounded-xl border border-slate-300 text-xs" />
                <button type="submit" class="h-9 px-4 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold">新增子管理员</button>
              </form>
              <div class="overflow-x-auto border border-slate-200 rounded-xl">
                <table class="w-full text-left border-collapse text-xs">
                  <thead class="bg-slate-50 text-slate-500 border-b border-slate-200">
                    <tr><th class="py-2.5 px-3.5 font-bold">ID</th><th class="py-2.5 px-3 font-bold">昵称</th><th class="py-2.5 px-3 font-bold">邮箱</th><th class="py-2.5 px-3 font-bold">状态</th><th class="py-2.5 px-3 font-bold">创建时间</th><th class="py-2.5 px-3.5 font-bold text-right">操作</th></tr>
                  </thead>
                  <tbody class="divide-y divide-slate-100">
                    <tr v-for="a in adminList" :key="a.id">
                      <td class="py-2.5 px-3.5 font-mono text-slate-500">#{{ a.id }}</td>
                      <td class="py-2.5 px-3 font-bold text-slate-900">{{ a.nickname }}</td>
                      <td class="py-2.5 px-3 text-slate-600">{{ a.email }}</td>
                      <td class="py-2.5 px-3"><span class="px-2 py-0.5 rounded-full text-[10px] font-bold" :class="a.status === 'ACTIVE' ? 'bg-emerald-100 text-emerald-800' : 'bg-rose-100 text-rose-800'">{{ a.status }}</span></td>
                      <td class="py-2.5 px-3 text-slate-500">{{ formatDateTime(a.createdAt) }}</td>
                      <td class="py-2.5 px-3.5 text-right">
                        <span v-if="a.id === auth.user?.id" class="text-[11px] text-slate-400">当前登录</span>
                        <div v-else class="inline-flex items-center gap-1.5">
                          <button type="button" @click="toggleAdminStatus(a)" class="px-2.5 py-1 rounded-lg border border-slate-200 text-[11px] font-bold">{{ a.status === 'ACTIVE' ? '停用' : '启用' }}</button>
                          <button type="button" @click="deleteAdminRow(a)" class="px-2.5 py-1 rounded-lg border border-rose-200 text-rose-600 text-[11px] font-bold">删除</button>
                        </div>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </template>
      </main>
    </div>

    <!-- ==================== CREATE MEMBER MODAL ==================== -->
    <div v-if="createModalOpen" @click.self="createModalOpen = false" class="fixed inset-0 z-50 bg-slate-950/60 flex items-center justify-center p-4">
      <form @submit.prevent="submitCreateMember" class="bg-white rounded-3xl max-w-lg w-full p-6 shadow-2xl space-y-4 max-h-[90dvh] overflow-y-auto text-xs">
        <div class="flex items-center justify-between">
          <h3 class="text-base font-extrabold text-slate-900">后台新建会员账号</h3>
          <button type="button" @click="createModalOpen = false" class="p-1 text-slate-400 hover:text-slate-700"><X class="w-5 h-5" /></button>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <div><label class="block font-bold text-slate-600 mb-1">邮箱 *</label><input v-model.trim="createForm.email" type="email" required class="w-full h-9 px-3 rounded-xl border border-slate-300" /></div>
          <div><label class="block font-bold text-slate-600 mb-1">登录密码 (≥6位) *</label><input v-model="createForm.password" type="password" required minlength="6" class="w-full h-9 px-3 rounded-xl border border-slate-300" /></div>
          <div><label class="block font-bold text-slate-600 mb-1">唯一用户名 *</label><input v-model.trim="createForm.username" required class="w-full h-9 px-3 rounded-xl border border-slate-300" /></div>
          <div><label class="block font-bold text-slate-600 mb-1">展示昵称 *</label><input v-model.trim="createForm.nickname" required class="w-full h-9 px-3 rounded-xl border border-slate-300" /></div>
          <div>
            <label class="block font-bold text-slate-600 mb-1">性别</label>
            <select v-model="createForm.gender" class="w-full h-9 px-2.5 rounded-xl border border-slate-300 bg-white"><option value="FEMALE">女性</option><option value="MALE">男性</option></select>
          </div>
          <div><label class="block font-bold text-slate-600 mb-1">生日</label><input v-model="createForm.birthDate" type="date" class="w-full h-9 px-2.5 rounded-xl border border-slate-300" /></div>
          <div>
            <label class="block font-bold text-slate-600 mb-1">所在城市</label>
            <select v-model="createForm.city" class="w-full h-9 px-2.5 rounded-xl border border-slate-300 bg-white"><option value="Ho Chi Minh City">胡志明市</option><option value="Hanoi">河内</option><option value="Da Nang">岘港</option></select>
          </div>
          <div>
            <label class="block font-bold text-slate-600 mb-1">户籍国家</label>
            <select v-model="createForm.hometownCity" class="w-full h-9 px-2.5 rounded-xl border border-slate-300 bg-white">
              <option v-for="c in HOMETOWN_COUNTRIES" :key="c.value" :value="c.value">{{ c.label }}</option>
            </select>
          </div>
        </div>
        <div><label class="block font-bold text-slate-600 mb-1">自我简介</label><textarea v-model="createForm.bio" rows="2" class="w-full p-2.5 rounded-xl border border-slate-300"></textarea></div>
        <div class="flex items-center gap-4">
          <label class="inline-flex items-center gap-1.5 font-semibold"><input v-model="createForm.isVip" type="checkbox" class="accent-indigo-600" /> 初始赠送 30 天 VIP</label>
          <label class="inline-flex items-center gap-1.5 font-semibold"><input v-model="createForm.faceVerified" type="checkbox" class="accent-indigo-600" /> 直接点亮蓝标</label>
        </div>
        <div class="flex justify-end gap-2 pt-2">
          <button type="button" @click="createModalOpen = false" class="px-4 py-2 rounded-xl border border-slate-200 font-bold text-slate-600">取消</button>
          <button type="submit" class="px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white font-bold">确认创建</button>
        </div>
      </form>
    </div>

    <!-- ==================== CONVERSATION CONTEXT MODAL ==================== -->
    <div v-if="inspectedConv" @click.self="inspectedConv = null" class="fixed inset-0 z-50 bg-slate-950/60 flex items-center justify-center p-4">
      <div class="bg-white rounded-3xl max-w-xl w-full max-h-[82dvh] flex flex-col overflow-hidden shadow-2xl">
        <div class="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
          <div>
            <h3 class="font-extrabold text-sm text-slate-900">完整私信会话上下文 (#{{ inspectedConv.conversationId }})</h3>
            <p class="text-[11px] text-slate-500">{{ inspectedConv.userA }} ↔ {{ inspectedConv.userB }} · 互动 {{ inspectedConv.mutualRounds }} 轮</p>
          </div>
          <button type="button" @click="inspectedConv = null" class="p-1 text-slate-400 hover:text-slate-700"><X class="w-5 h-5" /></button>
        </div>
        <div v-if="loadingConv" class="p-12 text-center text-xs text-slate-400">正在加载会话记录…</div>
        <div v-else class="flex-1 overflow-y-auto p-4 space-y-2.5 bg-slate-50 text-xs">
          <div v-for="msg in inspectedConv.messages" :key="msg.id" class="p-3 rounded-2xl bg-white border" :class="msg.riskFlag ? 'border-rose-300 bg-rose-50/40' : 'border-slate-200'">
            <div class="flex items-center justify-between text-[11px] mb-1">
              <span class="font-bold text-slate-800">{{ msg.senderNickname }} <span v-if="msg.riskFlag" class="ml-1 px-1.5 py-0.5 rounded bg-rose-100 text-rose-700 font-extrabold">{{ msg.riskFlag }}</span></span>
              <span class="text-slate-400">{{ formatDateTime(msg.createdAt) }}</span>
            </div>
            <p class="text-slate-700 leading-relaxed">{{ msg.content }}</p>
          </div>
        </div>
      </div>
    </div>

    <!-- ==================== SLIDE-OVER MEMBER INSPECTOR & EDITOR DRAWER ==================== -->
    <div v-if="inspectedUser || loadingUserDetail" @click.self="inspectedUser = null" class="fixed inset-0 z-50 bg-slate-950/60 flex justify-end">
      <div class="w-full max-w-lg bg-white h-full shadow-2xl flex flex-col overflow-hidden">
        <div class="h-14 px-5 border-b border-slate-200 flex items-center justify-between shrink-0">
          <h3 class="font-extrabold text-sm text-slate-900">会员治理与资料编辑</h3>
          <button type="button" @click="inspectedUser = null" class="p-1.5 rounded-lg hover:bg-slate-100 text-slate-500"><X class="w-5 h-5" /></button>
        </div>

        <div v-if="loadingUserDetail" class="p-12 text-center text-sm text-slate-400">正在加载会员档案…</div>
        <div v-else-if="inspectedUser" class="flex-1 overflow-y-auto p-5 space-y-5 text-xs">
          <div class="flex items-center gap-3.5">
            <div class="w-16 h-16 rounded-2xl overflow-hidden border border-slate-200 shrink-0">
              <MemberPhoto :src="inspectedUser.avatarUrl" :name="inspectedUser.nickname" class="w-full h-full" />
            </div>
            <div class="min-w-0 flex-1">
              <div class="text-base font-extrabold text-slate-900 flex items-center gap-1.5">
                <span>#{{ inspectedUser.id }} {{ inspectedUser.nickname }}</span>
                <BadgeCheck v-if="inspectedUser.faceVerified" class="w-4 h-4 text-sky-500" />
              </div>
              <div class="text-slate-500">@{{ inspectedUser.username }} · {{ inspectedUser.email }}</div>
              <div class="mt-1.5 flex flex-wrap gap-1.5">
                <span class="px-2 py-0.5 rounded-full font-bold text-[10px]" :class="inspectedUser.status === 'ACTIVE' ? 'bg-emerald-100 text-emerald-800' : 'bg-rose-100 text-rose-800'">{{ inspectedUser.status }}</span>
                <span class="px-2 py-0.5 rounded-full font-bold text-[10px]" :class="inspectedUser.isVip ? 'bg-amber-100 text-amber-800' : 'bg-slate-100 text-slate-600'">{{ inspectedUser.isVip ? 'VIP 至 ' + formatDateTime(inspectedUser.vipExpiresAt) : 'FREE' }}</span>
                <span class="px-2 py-0.5 rounded-full bg-slate-100 text-slate-600 font-bold text-[10px]">发信 {{ inspectedUser.sentMessagesCount }} 条</span>
              </div>
            </div>
          </div>

          <!-- Profile Info OR Inline Edit Form -->
          <div class="bg-slate-50 rounded-2xl p-3.5 border border-slate-100 space-y-3">
            <div class="flex items-center justify-between">
              <span class="font-bold text-slate-800">基础资料</span>
              <button type="button" @click="editingProfile = !editingProfile" class="inline-flex items-center gap-1 text-indigo-600 font-bold hover:underline">
                <Pencil class="w-3 h-3" /> {{ editingProfile ? '取消编辑' : '编辑资料' }}
              </button>
            </div>

            <form v-if="editingProfile" @submit.prevent="saveEditedProfile" class="space-y-2.5">
              <div class="grid grid-cols-2 gap-2">
                <div><label class="text-[11px] text-slate-500">昵称</label><input v-model="editProfileForm.nickname" required class="w-full h-8 px-2.5 rounded-lg border border-slate-300 bg-white" /></div>
                <div>
                  <label class="text-[11px] text-slate-500">城市</label>
                  <select v-model="editProfileForm.city" class="w-full h-8 px-2 rounded-lg border border-slate-300 bg-white"><option value="Ho Chi Minh City">胡志明市</option><option value="Hanoi">河内</option><option value="Da Nang">岘港</option></select>
                </div>
                <div>
                  <label class="text-[11px] text-slate-500">户籍国家</label>
                  <select v-model="editProfileForm.hometownCity" class="w-full h-8 px-2 rounded-lg border border-slate-300 bg-white">
                    <option v-for="c in HOMETOWN_COUNTRIES" :key="c.value" :value="c.value">{{ c.label }}</option>
                  </select>
                </div>
                <div><label class="text-[11px] text-slate-500">职业</label><input v-model="editProfileForm.occupation" class="w-full h-8 px-2.5 rounded-lg border border-slate-300 bg-white" /></div>
              </div>
              <div><label class="text-[11px] text-slate-500">简介</label><textarea v-model="editProfileForm.bio" rows="2" class="w-full p-2 rounded-lg border border-slate-300 bg-white"></textarea></div>
              <button type="submit" class="px-4 py-1.5 rounded-lg bg-indigo-600 text-white font-bold">保存资料修改</button>
            </form>

            <div v-else class="grid grid-cols-2 gap-2">
              <div><span class="text-slate-400">所在城市：</span><strong>{{ inspectedUser.city }}</strong></div>
              <div><span class="text-slate-400">户籍国家：</span><strong>{{ inspectedUser.hometownCity || '-' }}</strong></div>
              <div><span class="text-slate-400">性别 / 想聊：</span><strong>{{ inspectedUser.gender }} → {{ inspectedUser.seeking }}</strong></div>
              <div><span class="text-slate-400">手机核验：</span><strong>{{ inspectedUser.phoneVerified ? inspectedUser.phoneVn : '未绑定' }}</strong></div>
              <div class="col-span-2"><span class="text-slate-400">个人简介：</span><span>{{ inspectedUser.bio || '无' }}</span></div>
            </div>
          </div>

          <div class="space-y-3 border-t border-slate-100 pt-4">
            <div class="font-bold text-slate-800">权益与状态调整</div>
            <div class="flex flex-wrap items-center gap-2">
              <select v-model.number="vipGrantDays" class="h-9 px-2.5 rounded-xl border border-slate-200 text-xs font-semibold">
                <option :value="7">7 天 VIP</option><option :value="30">30 天 VIP</option><option :value="90">90 天 VIP</option><option :value="365">365 天 VIP</option>
              </select>
              <button type="button" @click="setVip(inspectedUser.id, vipGrantDays, inspectedUser.nickname)" class="h-9 px-3 rounded-xl bg-amber-500 text-white font-bold">发放 VIP</button>
              <button v-if="inspectedUser.isVip" type="button" @click="setVip(inspectedUser.id, 0, inspectedUser.nickname)" class="h-9 px-3 rounded-xl border border-slate-200 text-slate-700 font-bold">降免费</button>
              <button type="button" @click="grantBoost(inspectedUser.id, 1440)" class="h-9 px-3 rounded-xl bg-purple-600 text-white font-bold inline-flex items-center gap-1"><Zap class="w-3.5 h-3.5" /> 赠24h置顶</button>
              <button type="button" @click="toggleVerify(inspectedUser.id, !inspectedUser.faceVerified)" class="h-9 px-3 rounded-xl border border-sky-300 bg-sky-50 text-sky-800 font-bold">{{ inspectedUser.faceVerified ? '撤销蓝标' : '点亮蓝标' }}</button>
            </div>

            <div class="flex items-center gap-2 pt-1">
              <input v-model="resetPwdInput" type="text" placeholder="输入新密码（≥6位）重置该用户密码" class="flex-1 h-9 px-3 rounded-xl border border-slate-300 text-xs" />
              <button type="button" @click="resetUserPassword(inspectedUser.id)" class="h-9 px-3.5 rounded-xl bg-slate-900 text-white font-bold inline-flex items-center gap-1"><KeyRound class="w-3.5 h-3.5" /> 重置密码</button>
            </div>

            <div class="flex items-center gap-2 pt-1">
              <button type="button" @click="toggleBan(inspectedUser.id, inspectedUser.status, inspectedUser.nickname)" class="flex-1 h-9 rounded-xl font-bold text-white" :class="inspectedUser.status === 'BANNED' ? 'bg-emerald-600' : 'bg-rose-600'">{{ inspectedUser.status === 'BANNED' ? '解封该账号' : '立即封禁账号' }}</button>
              <button type="button" @click="deleteUserRow(inspectedUser)" class="h-9 px-4 rounded-xl border border-rose-300 text-rose-700 hover:bg-rose-50 font-bold">彻底删除</button>
            </div>
          </div>

          <div class="space-y-2 border-t border-slate-100 pt-4">
            <div class="font-bold text-slate-800">TA 的相册与视频 ({{ inspectedUser.photos?.length || 0 }})</div>
            <div v-if="!inspectedUser.photos?.length" class="text-slate-400">暂未上传任何媒体</div>
            <div v-else class="grid grid-cols-3 gap-2">
              <div v-for="ph in inspectedUser.photos" :key="ph.id" class="relative aspect-square rounded-xl overflow-hidden border border-slate-200 bg-slate-900">
                <MemberPhoto :src="ph.url" :media-type="ph.mediaType" :name="inspectedUser.nickname" show-badge class="w-full h-full" />
                <button type="button" @click="deletePhoto(ph.id)" title="强制下架" class="absolute top-1 right-1 p-1 rounded-lg bg-black/70 hover:bg-rose-600 text-white"><Trash2 class="w-3 h-3" /></button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
