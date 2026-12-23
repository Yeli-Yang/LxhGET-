import './styles.css';
import { fetchManifest } from './api';
import { getProjectConfig } from './config';
import { renderApp } from './render';

const root = document.getElementById('app');
const config = getProjectConfig();

async function boot(): Promise<void> {
  if (!root) return;
  try {
    const manifest = await fetchManifest();
    renderApp(root, config, manifest, null, () => void boot());
  } catch (err) {
    const msg = err instanceof Error ? err.message : '加载数据时发生未知错误';
    renderApp(root, config, null, msg, () => void boot());
  }
}

void boot();
