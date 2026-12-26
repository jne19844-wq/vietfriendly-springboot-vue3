import { resolve } from 'node:path';
import { createServer, build } from 'vite';

const root = resolve(import.meta.dirname, '..');
process.chdir(root);
process.env.VITE_API_TARGET = 'http://127.0.0.1:8080';
process.env.VITE_WS_TARGET = 'ws://127.0.0.1:8080';
// Load the project's ESM config natively in the restricted Windows environment.
const { default: config } = await import('../vite.config.js');
config.configFile = false;
config.server = { ...config.server, host: process.env.VITE_HOST || '0.0.0.0', strictPort: true };
// Use Vite's browser-aware resolver for relative imports, without esbuild's
// directory walk above the workspace. This preserves package.json browser maps.
let resolveDependency;
config.plugins.push({
  name: 'local-browser-resolver',
  configResolved(vite) {
    resolveDependency = vite.createResolver({ asSrc: false, scan: true });
  }
});
config.optimizeDeps = {
  esbuildOptions: {
    plugins: [{
      name: 'vite-browser-paths',
      setup(ctx) {
        ctx.onResolve({ filter: /^\.{1,2}\// }, async ({ path, importer }) => {
          if (!importer) return;
          const file = await resolveDependency(path, importer);
          if (file) return { path: resolve(file) };
        });
      }
    }]
  }
};
if (process.argv.includes('--build')) {
  await build(config);
} else {
  const server = await createServer(config);
  await server.listen();
  server.printUrls();
}
