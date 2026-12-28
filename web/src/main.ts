import './styles.css';
import { fetchManifest, loadCachedManifest, manifestFingerprint } from './api';
import { getProjectConfig } from './config';
import { AppShell } from './render';

const root = document.getElementById('app');
const config = getProjectConfig();

if (root) {
  const cached = loadCachedManifest(config.project_id);
  let lastFingerprint = cached ? manifestFingerprint(cached) : null;
  let shell: AppShell;

  const load = async () => {
    try {
      const fresh = await fetchManifest(config.project_id);
      const nextFp = manifestFingerprint(fresh);
      if (nextFp !== lastFingerprint) {
        lastFingerprint = nextFp;
        shell.updateData(fresh, null);
      }
    } catch (err) {
      if (!cached) {
        const fallbackMsg = config.cadence === 'solar_terms' ? '加载节气画廊失败' : '加载作品画廊失败';
        const msg = err instanceof Error ? err.message : fallbackMsg;
        shell.updateData(null, msg);
      }
    }
  };

  shell = new AppShell(root, config, cached, null, () => void load(), !cached);
  void load();
}
