<script setup>
import { computed, onUnmounted, ref, watch } from 'vue';

const props = defineProps({
  src: String,
  mediaType: String,
  poster: String,
  name: String,
  eager: Boolean,
  thumbnail: { type: Boolean, default: false },
  controls: { type: Boolean, default: false },
  muted: { type: Boolean, default: true },
  autoplay: { type: Boolean, default: true },
  showBadge: { type: Boolean, default: false },
  fit: { type: String, default: 'cover' }
});

const failed = ref(null);
const thumbFallback = ref(null);
const videoEl = ref(null);

const isVideo = computed(() => {
  if (props.mediaType && props.mediaType.toUpperCase() === 'VIDEO') return true;
  if (!props.src) return false;
  const clean = props.src.split('?')[0].toLowerCase();
  return clean.endsWith('.mp4') || clean.endsWith('.webm') || clean.endsWith('.mov') || clean.endsWith('.m4v');
});

const effectiveImageSrc = computed(() => {
  if (!props.src) return '';
  if (props.thumbnail && thumbFallback.value !== props.src) {
    const clean = props.src.split('?')[0];
    if (clean.includes('/uploads/photos/') && clean.endsWith('.jpg') && !clean.endsWith('_thumb.jpg')) {
      return props.src.replace(/\.jpg(\?.*)?$/, '_thumb.jpg$1');
    }
  }
  return props.src;
});

function onImageError() {
  if (effectiveImageSrc.value !== props.src) {
    thumbFallback.value = props.src;
  } else {
    failed.value = props.src;
  }
}

let observer = null;
function detachObserver() {
  if (observer) {
    observer.disconnect();
    observer = null;
  }
}

watch(
  [videoEl, () => props.autoplay, () => props.controls],
  ([el, auto, ctrl]) => {
    detachObserver();
    if (!el || !auto || ctrl || typeof IntersectionObserver === 'undefined') return;
    observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            el.play?.().catch(() => {});
          } else {
            el.pause?.();
          }
        }
      },
      { threshold: 0.2 }
    );
    observer.observe(el);
  },
  { flush: 'post' }
);

onUnmounted(detachObserver);

const fitClass = computed(() => (props.fit === 'contain' ? 'object-contain' : 'object-cover'));
const initials = computed(() => (props.name || '').split(/\s+/).slice(0, 2).map(s => s[0]).join('').toUpperCase());
const colors = ['#8d5971', '#447e85', '#76689a', '#a35f4c'];
</script>

<template>
  <div v-if="src && src !== failed && isVideo" class="relative bg-slate-950 overflow-hidden">
    <video
      ref="videoEl"
      :src="src"
      :poster="poster || undefined"
      :controls="controls"
      :autoplay="autoplay && controls"
      :muted="muted"
      loop
      playsinline
      preload="metadata"
      @error="failed = src"
      class="block w-full h-full"
      :class="fitClass"
    />
  </div>
  <img
    v-else-if="src && src !== failed"
    :src="effectiveImageSrc"
    :alt="name || ''"
    @error="onImageError"
    :loading="eager ? 'eager' : 'lazy'"
    decoding="async"
    :class="fitClass"
  />
  <span
    v-else
    :style="{ backgroundColor: colors[(name?.charCodeAt(0) || 0) % colors.length] }"
    class="grid place-items-center font-semibold text-white bg-gradient-to-br from-white/25 to-transparent"
    role="img"
    :aria-label="name || '头像'"
  >
    {{ initials }}
  </span>
</template>
