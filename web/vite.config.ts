import fs from 'node:fs';
import path from 'node:path';
import { defineConfig } from 'vite';

const configPath = path.resolve(__dirname, '../config/project.config.json');
const projectConfig = JSON.parse(fs.readFileSync(configPath, 'utf-8'));

export default defineConfig({
  define: {
    __PROJECT_CONFIG__: JSON.stringify(projectConfig),
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    target: 'es2020',
  },
});
