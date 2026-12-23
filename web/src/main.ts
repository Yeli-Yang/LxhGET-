import './styles.css';
import { fetchManifest } from './api';
import { getProjectConfig } from './config';
import { AppShell } from './render';

const root = document.getElementById('app');
const config = getProjectConfig();

if (root) {
  let shell: AppShell;
  const load = async () => {
    try {
      const manifest = await fetchManifest();
      shell.updateData(manifest, null);
    } catch (err) {
      const msg = err instanceof Error ? err.message : '加载节气画廊失败';
      shell.updateData(null, msg);
    }
  };
  shell = new AppShell(root, config, null, null, () => void load());
  void load();
}
