import { createApp } from 'vue';
import { createPinia } from 'pinia';
import router from './router';
import App from './App.vue';
import { useUiStore } from './stores/uiStore';
import './style.css';

const app = createApp(App);
const pinia = createPinia();
app.use(pinia);
app.use(router);
app.mount('#app');

// Auto-detect visitor language from IP on first entry (unless user manually chose one)
useUiStore(pinia).initLocaleByIp();

// The HTTP client reads localStorage. Never show one user's state with another user's token.
window.addEventListener('storage', event => {
  if (event.key === 'vf_jwt_token' && event.newValue !== event.oldValue) {
    window.location.replace('/');
  }
});
