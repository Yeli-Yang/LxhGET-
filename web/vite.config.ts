import fs from 'node:fs';
import path from 'node:path';
import { defineConfig, type Plugin } from 'vite';

const configPath = path.resolve(__dirname, '../config/project.config.json');
const projectConfig = JSON.parse(fs.readFileSync(configPath, 'utf-8'));

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function injectProjectMetadataPlugin(config: {
  display_name?: string;
  tagline?: string;
}): Plugin {
  const title = escapeHtml(String(config.display_name ?? '').trim());
  const description = escapeHtml(String(config.tagline ?? config.display_name ?? '').trim());
  return {
    name: 'inject-project-metadata',
    transformIndexHtml(html: string) {
      let out = html;
      if (title) {
        out = out.replace(/<title>[^<]*<\/title>/i, () => `<title>${title}</title>`);
      }
      if (description) {
        out = out.replace(
          /<meta\s+name="description"\s+content="[^"]*"\s*\/?>/i,
          () => `<meta name="description" content="${description}" />`,
        );
      }
      return out;
    },
  };
}

export default defineConfig({
  plugins: [injectProjectMetadataPlugin(projectConfig)],
  define: {
    __PROJECT_CONFIG__: JSON.stringify(projectConfig),
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    target: 'es2020',
  },
});
