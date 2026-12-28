import './styles.css';
import {
  fetchManifest,
  fetchOptionalAppRelease,
  loadCachedAppRelease,
  loadCachedManifest,
  manifestFingerprint,
  mergeAppRelease,
} from './api';
import { getProjectConfig } from './config';
import { AppShell } from './render';

const root = document.getElementById('app');
const config = getProjectConfig();

if (root) {
  const cachedManifest = loadCachedManifest(config.project_id);
  const cached = cachedManifest
    ? mergeAppRelease(cachedManifest, loadCachedAppRelease(config.project_id))
    : null;
  let lastFingerprint = cached ? manifestFingerprint(cached) : null;
  let shell: AppShell;

  const load = async () => {
    try {
      const [manifest, releaseRes] = await Promise.all([
        fetchManifest(config.project_id),
        fetchOptionalAppRelease(config.project_id),
      ]);
      const fresh = mergeAppRelease(manifest, releaseRes);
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
