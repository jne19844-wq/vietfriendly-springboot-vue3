<script setup>
import { computed, ref } from 'vue';
import {
  Ellipsis, ImagePlus, Images, LoaderCircle,
  Plus, Star, Trash2, Video, X
} from 'lucide-vue-next';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';

const auth = useAuthStore();
const ui = useUiStore();
const photos = computed(() => auth.user.photos || []);
const limit = computed(() => auth.user.photoLimit);
const full = computed(() => limit.value != null && photos.value.length >= limit.value);
const pending = ref('');
const preview = ref(null);
const selected = ref(null);
const imageTypes = 'image/jpeg,image/png,image/webp';
const videoTypes = 'video/mp4,video/webm,video/quicktime';
const MAX_IMAGE_BYTES = 8 * 1024 * 1024;
const MAX_VIDEO_BYTES = 30 * 1024 * 1024;
const ALLOWED_IMAGE_MIME = new Set(['image/jpeg', 'image/jpg', 'image/png', 'image/webp']);
const ALLOWED_VIDEO_MIME = new Set(['video/mp4', 'video/webm', 'video/quicktime', 'video/x-m4v']);

// Keep one row of upload controls, even when only a single space is available.
const pickers = computed(() => {
  const space = 3 - photos.value.length % 3;
  if (space === 1 || limit.value - photos.value.length === 1) {
    return [{ label: '添加媒体', icon: Plus, accept: imageTypes + ',' + videoTypes,
      size: space === 1 ? 'col-span-2 aspect-square' : space === 2 ? 'col-span-4' : 'col-span-6 h-20' }];
  }
  const size = space === 2 ? 'col-span-2 aspect-square' : 'col-span-3 h-20';
  return [
    { label: '添加照片', icon: ImagePlus, accept: imageTypes, size },
    { label: '添加视频', icon: Video, accept: videoTypes, size }
  ];
});

async function updateAlbum(action, submit, success) {
  if (pending.value) return;
  pending.value = action;
  try {
    const updated = await submit();
    auth.applyOwnUser(updated);
    preview.value?.close();
    ui.notify(success, 'success');
  } catch (error) {
    if (error.code === 'PHOTO_LIMIT_REACHED' && !auth.isVip) ui.openPaywall(error.message);
    else ui.notify(error.message || '相册更新失败，请重试', 'error');
  } finally {
    pending.value = '';
  }
}

function uploadFile(event, picker) {
  const file = event.target.files?.[0];
  event.target.value = '';
  if (!file) return;
  const mime = (file.type || '').toLowerCase();
  const isAllowedImage = ALLOWED_IMAGE_MIME.has(mime) || /\.(jpe?g|png|webp)$/i.test(file.name);
  const isAllowedVideo = ALLOWED_VIDEO_MIME.has(mime) || /\.(mp4|webm|mov|m4v)$/i.test(file.name);

  if (!isAllowedImage && !isAllowedVideo) {
    ui.notify('仅支持 JPG / PNG / WebP 图片或 MP4 / WebM / MOV 视频格式', 'error');
    return;
  }

  const video = isAllowedVideo && !isAllowedImage;
  const maxBytes = video ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES;
  if (file.size > maxBytes) {
    const sizeMb = (file.size / (1024 * 1024)).toFixed(1);
    ui.notify(
      video
        ? `视频不能超过 30 MB（当前 ${sizeMb} MB）`
        : `照片不能超过 8 MB（当前 ${sizeMb} MB）`,
      'error'
    );
    return;
  }

  const data = new FormData();
  data.append('file', file);
  data.append('makePrimary', 'false');
  const endpoint = video ? '/media/upload-video' : '/media/upload-photo';
  updateAlbum(picker.label, () => http.post(endpoint, data), video ? '视频已添加' : '照片已添加');
}

function openPhoto(photo) {
  selected.value = photo;
  preview.value.showModal();
}

function changePrimary() {
  const path = '/profile/photos/' + selected.value.id + '/primary';
  updateAlbum('primary', () => http.put(path), '已设为主展示');
}

function deletePhoto() {
  if (!window.confirm('确定从相册中删除这项内容吗？')) return;
  const path = '/profile/photos/' + selected.value.id;
  updateAlbum('delete', () => http.delete(path), '已从相册删除');
}
</script>

<template>
  <section class="hoian-card album p-4 sm:rounded-3xl sm:p-5" aria-labelledby="album-heading">
    <header class="mb-3.5 flex items-center justify-between gap-2">
      <h2 id="album-heading" class="flex items-center gap-2 text-base font-bold text-ink">
        <Images class="h-5 w-5 text-jade" />我的相册
      </h2>
      <span class="rounded-full bg-mint px-3 py-1 text-xs font-semibold tabular-nums text-jade">
        {{ photos.length }}<template v-if="limit != null"> / {{ limit }}</template>
      </span>
    </header>

    <div class="grid grid-cols-6 gap-2.5 sm:gap-3">
      <button v-for="(photo, i) in photos" :key="photo.id" type="button" :disabled="!!pending"
        class="group relative col-span-2 aspect-square overflow-hidden rounded-xl bg-paper"
        :aria-label="'查看' + (photo.isPrimary ? '主展示' : '相册第 ' + (i + 1) + ' 项')" @click="openPhoto(photo)">
        <MemberPhoto :src="photo.url" :media-type="photo.mediaType" :poster="photo.posterUrl"
          :name="auth.user.nickname" :autoplay="false" class="h-full w-full object-cover transition group-hover:scale-105" />
        <span v-if="photo.isPrimary" class="absolute inset-x-0 bottom-0 flex items-center gap-1 bg-gradient-to-t from-black/70 to-transparent px-2 pb-2 pt-5 text-[11px] font-bold text-white">
          <Star class="h-3 w-3 fill-current text-amber-200" />主展示
        </span>
        <span v-if="photos.length > 1 || photo.mediaType === 'VIDEO'" class="absolute right-1.5 top-1.5 grid h-6 w-6 place-items-center rounded-full bg-black/45 text-white">
          <Video v-if="photo.mediaType === 'VIDEO'" class="h-3.5 w-3.5" />
          <Ellipsis v-else class="h-4 w-4" />
        </span>
      </button>
      <template v-if="!full">
        <label v-for="picker in pickers" :key="picker.label"
          :class="[picker.size, pending ? 'cursor-wait opacity-60' : 'cursor-pointer hover:border-jade hover:bg-mint']"
          class="flex min-h-16 min-w-0 flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-jade/35 bg-mint/40 text-xs font-semibold text-jade transition focus-within:ring-2 focus-within:ring-jade">
          <input class="sr-only" type="file" :accept="picker.accept" :disabled="!!pending"
            :aria-label="picker.label" @change="uploadFile($event, picker)" />
          <LoaderCircle v-if="pending === picker.label" class="h-6 w-6 animate-spin" />
          <component v-else :is="picker.icon" class="h-6 w-6" :stroke-width="1.65" />
          {{ pending === picker.label ? '上传中…' : picker.label }}
        </label>
      </template>
    </div>

    <p v-if="full" class="mt-3 text-xs leading-5 text-muted">
      相册已满，点击缩略图可更换主展示或删除。
      <button v-if="!auth.isVip" type="button" class="font-bold text-jade" @click="ui.openPaywall('升级 VIP 可增加相册容量')">增加容量</button>
    </p>

    <dialog ref="preview" @close="selected = null" @click.self="preview.close()" aria-label="相册预览"
      class="m-auto max-h-[88dvh] w-[min(92vw,440px)] rounded-2xl bg-cream p-0 text-ink shadow-xl backdrop:bg-black/55">
      <div v-if="selected" class="p-4">
        <header class="mb-3 flex items-center justify-between">
          <strong>{{ selected.isPrimary ? '主展示' : '相册预览' }}</strong>
          <button type="button" class="letter-action" aria-label="关闭预览" autofocus @click="preview.close()"><X class="h-5 w-5" /></button>
        </header>
        <div class="h-[min(50dvh,420px)] overflow-hidden rounded-xl bg-paper">
          <MemberPhoto :src="selected.url" :media-type="selected.mediaType" :poster="selected.posterUrl"
            :name="auth.user.nickname" controls :autoplay="false" :muted="false" fit="contain" class="h-full w-full" />
        </div>
        <p v-if="auth.user.isFaceVerified && photos.length > 1" class="mt-3 text-xs text-muted">更换主展示后，需重新完成真人认证。</p>
        <div v-if="photos.length > 1" class="mt-3 flex items-center justify-between gap-2">
          <button type="button" @click="deletePhoto" :disabled="!!pending" class="letter-action px-3 text-rose-700"><Trash2 class="h-4 w-4" />删除</button>
          <button v-if="!selected.isPrimary" type="button" @click="changePrimary" :disabled="!!pending" class="letter-primary">
            <Star class="h-4 w-4" />设为主展示
          </button>
        </div>
      </div>
    </dialog>
  </section>
</template>
